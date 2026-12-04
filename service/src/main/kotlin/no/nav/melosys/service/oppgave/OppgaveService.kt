package no.nav.melosys.service.oppgave

import io.getunleash.Unleash
import jakarta.annotation.Nullable
import mu.KotlinLogging
import no.nav.melosys.domain.Behandling
import no.nav.melosys.domain.Tema
import no.nav.melosys.domain.kodeverk.Oppgavetyper
import no.nav.melosys.domain.kodeverk.Sakstyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstema
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstyper
import no.nav.melosys.domain.mottatteopplysninger.MottatteOpplysningerData
import no.nav.melosys.domain.oppgave.Oppgave
import no.nav.melosys.domain.util.MottatteOpplysningerUtils
import no.nav.melosys.exception.IkkeFunnetException
import no.nav.melosys.featuretoggle.ToggleName
import no.nav.melosys.exception.TekniskException
import no.nav.melosys.integrasjon.ereg.EregFasade
import no.nav.melosys.integrasjon.oppgave.OppgaveFasade
import no.nav.melosys.integrasjon.oppgave.OppgaveOppdatering
import no.nav.melosys.service.behandling.BehandlingService
import no.nav.melosys.service.behandling.BehandlingsresultatService
import no.nav.melosys.service.behandling.UtledMottaksdato
import no.nav.melosys.service.felles.dto.SoeknadslandDto
import no.nav.melosys.service.mottatteopplysninger.MottatteOpplysningerService
import no.nav.melosys.service.oppgave.OppgaveFactory.Companion.lagJournalføringsoppgave
import no.nav.melosys.service.oppgave.dto.*
import no.nav.melosys.service.persondata.PersondataFasade
import no.nav.melosys.service.sak.FagsakService
import no.nav.melosys.service.saksopplysninger.SaksopplysningerService
import org.apache.commons.lang3.StringUtils
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.*

@Service
class OppgaveService(
    private val behandlingService: BehandlingService,
    private val behandlingsresultatService: BehandlingsresultatService,
    private val fagsakService: FagsakService,
    private val oppgaveFasade: OppgaveFasade,
    private val saksopplysningerService: SaksopplysningerService,
    private val mottatteOpplysningerService: MottatteOpplysningerService,
    private val persondataFasade: PersondataFasade,
    private val eregFasade: EregFasade,
    private val utledMottaksdato: UtledMottaksdato,
    private val oppgaveFactory: OppgaveFactory,
    private val unleash: Unleash
) {
    private val log = KotlinLogging.logger {}

    @Transactional(readOnly = true)
    fun hentOppgaverMedAnsvarlig(ansvarligID: String): List<OppgaveDto> =
        oppgaveFasade.finnOppgaverMedAnsvarlig(ansvarligID).tilDtoer()

    fun ferdigstillOppgave(oppgaveID: String) {
        log.info("Ferdigstiller oppgave {}", oppgaveID)
        oppgaveFasade.ferdigstillOppgave(oppgaveID)
    }

    fun ferdigstillOppgaveMedBehandlingID(behandlingID: Long) {
        val behandling = behandlingService.hentBehandling(behandlingID)
        val oppgave = finnBehandlingsoppgaveForBehandlingID(behandlingID)
        if (oppgave != null) {
            ferdigstillOppgave(oppgave.oppgaveId)
        } else {
            log.warn("Finner ingen oppgave for behandling $behandlingID, med oppgaveid ${behandling.oppgaveId}")
        }
    }

    fun leggTilbakeBehandlingsoppgaveMedSaksnummer(fagSaksnummer: String) {
        val oppgave = hentÅpenBehandlingsoppgaveMedFagsaksnummer(fagSaksnummer)
        oppgaveFasade.leggTilbakeOppgave(oppgave.oppgaveId)
    }

    fun finnSisteAvsluttetBehandlingsoppgaveMedFagsaksnummer(saksnummer: String): Oppgave? =
        oppgaveFasade.finnAvsluttetBehandlingsoppgaverMedSaksnummer(saksnummer)
            .filter { filtrerUtAvgiftsoppgaver(it) }
            .maxByOrNull { it.opprettetTidspunkt }

    @Transactional(readOnly = true)
    fun finnBehandlingsoppgaveForBehandlingID(behandlingID: Long): Oppgave? {
        val behandling = behandlingService.hentBehandling(behandlingID)
        val oppgaver = oppgaveFasade.finnÅpneBehandlingsoppgaverMedSaksnummer(behandling.fagsak.saksnummer)

        return oppgaver.firstOrNull { it.oppgaveId == behandling.oppgaveId }
    }

    fun finnÅpenBehandlingsoppgaveMedFagsaksnummer(saksnummer: String): Optional<Oppgave> {
        val oppgaver = oppgaveFasade.finnÅpneBehandlingsoppgaverMedSaksnummer(saksnummer)
            .filter { filtrerUtAvgiftsoppgaver(it) }
        return if (oppgaver.isNotEmpty()) {
            if (oppgaver.size > 1) {
                throw TekniskException("Det finnes flere aktive behandlingsoppgaver for sak $saksnummer")
            }
            Optional.of(oppgaver[0])
        } else {
            Optional.empty()
        }
    }

    fun finnÅpenBehandlingsoppgaveIkkeÅrsavregningMedFagsaksnummer(saksnummer: String): Optional<Oppgave> {
        val oppgaver = finnÅpneBehandlingsoppgaverMedFagsaksnummer(saksnummer)
            .filterNot { it.erÅrsavregning() }
        return when (oppgaver.size) {
            0 -> Optional.empty()
            1 -> Optional.of(oppgaver.first())
            else -> throw TekniskException("Det finnes flere aktive behandlingsoppgaver for sak $saksnummer")
        }
    }

    fun finnÅpneBehandlingsoppgaverMedFagsaksnummer(saksnummer: String): List<Oppgave> {
        return oppgaveFasade.finnÅpneBehandlingsoppgaverMedSaksnummer(saksnummer)
            .filter { filtrerUtAvgiftsoppgaver(it) }
    }

    fun hentÅpenBehandlingsoppgaveMedFagsaksnummer(saksnummer: String): Oppgave =
        finnÅpenBehandlingsoppgaveMedFagsaksnummer(saksnummer).orElseThrow { IkkeFunnetException("Finner ingen åpen oppgave med saksnummer $saksnummer") }

    fun hentOppgaveMedOppgaveID(oppgaveID: String): Oppgave = oppgaveFasade.hentOppgave(oppgaveID)

    fun hentSistAktiveBehandling(saksnummer: String): Behandling = fagsakService.hentFagsak(saksnummer).hentSistAktivBehandlingIkkeÅrsavregning()

    @Transactional
    fun opprettEllerGjenbrukBehandlingsoppgave(
        behandling: Behandling,
        @Nullable journalpostID: String? = null,
        @Nullable aktørID: String? = null,
        @Nullable tilordnetRessurs: String? = null,
        @Nullable orgnr: String? = null
    ) = opprettEllerGjenbrukBehandlingsoppgave(behandling, journalpostID, aktørID, tilordnetRessurs, orgnr, leggTilNøkkelord = false)

    // Ikke @JvmOverloads: Java-kallere ville truffet en generert overload som mockk-verify i Kotlin-tester ikke matcher
    @Transactional
    fun opprettEllerGjenbrukBehandlingsoppgave(
        behandling: Behandling,
        journalpostID: String?,
        aktørID: String?,
        tilordnetRessurs: String?,
        orgnr: String?,
        leggTilNøkkelord: Boolean
    ) {
        val eksisterendeOppgave = hentEksisterendeOppgaveSomIkkeErTilknyttetBehandling(behandling)

        if (eksisterendeOppgave == null || !eksisterendeOppgave.erAktiv() || kreverNyOppgave(behandling.type)) {
            lagBehandlingsoppgave(behandling, tilordnetRessurs, journalpostID, aktørID, orgnr, leggTilNøkkelord)
        } else {
            if (behandling.oppgaveId == null) {
                // Last behandlingen på nytt for å unngå optimistisk låsefeil (stale object)
                val freshBehandling = behandlingService.hentBehandling(behandling.id)
                freshBehandling.oppgaveId = eksisterendeOppgave.oppgaveId
                behandlingService.lagre(freshBehandling)
            }
            if (tilordnetRessurs != eksisterendeOppgave.tilordnetRessurs) {
                oppdaterOppgave(eksisterendeOppgave.oppgaveId, OppgaveOppdatering.builder().tilordnetRessurs(tilordnetRessurs).build())
                log.info("Oppgave oppdatert med ny tilordnetRessurs, for behandling ${behandling.id}")
            }
            if (leggTilNøkkelord) leggTilNøkkelordForUtsendtArbeidstaker(behandling, eksisterendeOppgave.oppgaveId)
        }
    }

    fun lagBehandlingsoppgave(behandling: Behandling): Oppgave.Builder =
        lagBehandlingsoppgaveBuilder(behandling, finnGjelderÅrForÅrsavregning(behandling))

    // Tar inn ferdig utledet gjelderÅr slik at create-/oppdater-flytene kan beregne året én gang
    // og dele det mellom beskrivelsen og nøkkelordet (finnÅrsavregningAar er en DB-spørring).
    private fun lagBehandlingsoppgaveBuilder(behandling: Behandling, gjelderÅr: String?): Oppgave.Builder =
        oppgaveFactory.lagBehandlingsoppgave(behandling, utledMottaksdato.getMottaksdato(behandling), gjelderÅr)
        { behandlingService.hentBehandlingMedSaksopplysninger(behandling.id).finnSedDokument().orElse(null) }

    // Type-sjekken må dekke alle mappingsrader med Beskrivelsefelt.GJELDER_ÅR —
    // håndheves av OppgaveGosysMappingTest `beskrivelsefelt GJELDER_ÅR skal kun brukes for behandlingstype ÅRSAVREGNING`
    private fun finnGjelderÅrForÅrsavregning(behandling: Behandling): String? =
        if (behandling.type == Behandlingstyper.ÅRSAVREGNING) {
            behandlingsresultatService.finnÅrsavregningAar(behandling.id)?.toString()
        } else {
            null
        }

    fun opprettJournalføringsoppgave(journalpostID: String, aktørID: String?) {
        val oppgaveID = opprettOppgave(lagJournalføringsoppgave(journalpostID).setAktørId(aktørID).build())
        log.info("Journalføringsoppgave {} opprettet for journalpost {}", oppgaveID, journalpostID)
    }

    fun opprettOppgave(oppgave: Oppgave): String {
        log.info("Starter med å opprette oppgave med journalpostId {}", oppgave.journalpostId)
        return oppgaveFasade.opprettOppgave(oppgave)
    }

    fun oppdaterOppgave(oppgaveID: String, oppgaveOppdatering: OppgaveOppdatering?) = oppgaveFasade.oppdaterOppgave(oppgaveID, oppgaveOppdatering)

    fun oppdaterOppgave(oppgaveID: String, behandling: Behandling) {
        val gjelderÅr = finnGjelderÅrForÅrsavregning(behandling)
        val behandlingsoppgave = lagBehandlingsoppgaveBuilder(behandling, gjelderÅr).build()
        oppdaterOppgave(
            oppgaveID,
            OppgaveOppdatering.builder().behandlingstema(behandlingsoppgave.behandlingstema).tema(behandlingsoppgave.tema)
                .oppgavetype(behandlingsoppgave.oppgavetype).fristFerdigstillelse(
                    behandling.utledBehandlingsfrist(
                        utledMottaksdato.getMottaksdato(behandling)
                    )
                ).beskrivelse(behandlingsoppgave.beskrivelse).build()
        )
        leggTilNøkkelordForÅrsavregning(behandling, behandlingsoppgave, oppgaveID, gjelderÅr)
    }

    // Nøkkelord finnes kun i Oppgave-API v2 (beta) og settes derfor i et separat kall etter
    // v1-opprettelse og -oppdatering av oppgaven (kalles fra både lagBehandlingsoppgave og oppdaterOppgave).
    // Skal aldri blokkere selve oppgaven — året ligger også i beskrivelsen (MELOSYS-8123).
    //
    // Settes kun på «Behandle årsavregning»-oppgaver (tema Trygdeavgift + oppgavetype BEH_ARSAVREG) der
    // året er kjent (MELOSYS-8159):
    //  - Årsavregning av EU/EØS- og trygdeavtale-yrkesaktive blir manuelle BEH_SAK_MK-oppgaver som ikke skal merkes.
    //  - Ved manuell opprettelse (journalføring / opprett behandling) settes året senere i flyten, så
    //    gjelderÅr er null her og nøkkelordet skal da ikke settes. De automatiske flytene
    //    (skattehendelse, ikke-skattepliktige-jobb, opprettelse etter vedtak for tidligere år) har året satt før
    //    oppgaven opprettes, og merkes.
    // gjelderÅr sendes inn ferdig utledet av kalleren slik at finnÅrsavregningAar ikke kjøres på nytt.
    private fun leggTilNøkkelordForÅrsavregning(behandling: Behandling, oppgave: Oppgave, oppgaveID: String, gjelderÅr: String?) {
        if (!unleash.isEnabled(ToggleName.MELOSYS_OPPGAVE_NØKKELORD)) return
        if (oppgave.tema != Tema.TRY || !oppgave.erÅrsavregning()) return
        if (gjelderÅr == null) return
        try {
            oppgaveFasade.leggTilNøkkelord(oppgaveID, setOf("Årsavregning $gjelderÅr"))
        } catch (e: Exception) {
            log.warn(e) { "Kunne ikke sette nøkkelord på oppgave $oppgaveID for behandling ${behandling.id}" }
        }
    }

    private fun leggTilNøkkelordForUtsendtArbeidstaker(behandling: Behandling, oppgaveID: String) {
        if (behandling.fagsak.type != Sakstyper.EU_EOS) return
        val nøkkelord = when (behandling.tema) {
            Behandlingstema.UTSENDT_ARBEIDSTAKER -> NØKKELORD_UTSENDT_ARBEIDSTAKER
            Behandlingstema.ARBEID_TJENESTEPERSON_ELLER_FLY -> NØKKELORD_STATSANSATT
            else -> return
        }

        try {
            oppgaveFasade.leggTilNøkkelord(oppgaveID, setOf(nøkkelord))
        } catch (e: Exception) {
            log.warn(e) { "Kunne ikke sette nøkkelord på oppgave $oppgaveID for behandling ${behandling.id}" }
        }
    }

    // Beskrivelsen legges over eksisterende beskrivelse i oppgaven, så år-teksten beholdes (MELOSYS-8378).
    fun oppdaterOppgaveVedIkkeSendtInnhentingsbrev(behandlingID: Long, årsak: ÅrsakIkkeSendtInnhentingsbrev) {
        val behandling = behandlingService.hentBehandling(behandlingID)
        val saksnummer = behandling.fagsak.saksnummer
        val oppgaveID = behandling.oppgaveId
            ?: throw TekniskException("Behandling $behandlingID i sak $saksnummer mangler oppgave, kan ikke oppdatere med at innhentingsbrev ikke er sendt")

        oppdaterOppgave(oppgaveID, OppgaveOppdatering.builder().beskrivelse(årsak.beskrivelse).saksnummer(saksnummer).build())
        log.info { "Oppgave $oppgaveID for sak $saksnummer, behandling $behandlingID oppdatert med at innhentingsbrev ikke er sendt ($årsak)" }

        if (!unleash.isEnabled(ToggleName.MELOSYS_OPPGAVE_NØKKELORD)) return
        try {
            oppgaveFasade.leggTilNøkkelord(oppgaveID, setOf(NØKKELORD_INNHENT_INNTEKT))
        } catch (e: Exception) {
            log.warn(e) { "Kunne ikke sette nøkkelord på oppgave $oppgaveID for sak $saksnummer, behandling $behandlingID" }
        }
    }

    fun oppdaterOppgaveMedSaksnummer(fagSaksnummer: String, oppgaveOppdatering: OppgaveOppdatering) =
        finnÅpenBehandlingsoppgaveMedFagsaksnummer(fagSaksnummer).ifPresentOrElse({ oppg: Oppgave ->
            oppdaterOppgave(
                oppg.oppgaveId,
                oppgaveOppdatering
            )
        }) {
            log.warn(
                "Sak {} har ingen åpne oppgaver å oppdatere.",
                fagSaksnummer
            )
        }

    fun tildelOppgave(oppgaveID: String, saksbehandler: String?) =
        oppgaveFasade.oppdaterOppgave(oppgaveID, OppgaveOppdatering.builder().tilordnetRessurs(saksbehandler).build())

    fun tildelOppgaveHvisEierEr(oppgaveID: String, saksbehandler: String, forventetEier: String?): String? =
        oppgaveFasade.tildelOppgaveHvisEierEr(oppgaveID, saksbehandler, forventetEier)

    fun opprettOppgaveForSak(saksnummer: String) {
        log.info("Oppretter ny oppgave for saksnummer {}", saksnummer)
        val fagsak = fagsakService.hentFagsak(saksnummer)
        val behandling = fagsak.hentSistAktivBehandlingIkkeÅrsavregning()
        val oppgave = finnSisteAvsluttetBehandlingsoppgaveMedFagsaksnummer(saksnummer)
        val tilordnetRessurs = oppgave?.tilordnetRessurs

        opprettEllerGjenbrukBehandlingsoppgave(
            behandling, behandling.initierendeJournalpostId, fagsak.hentBrukersAktørID(), tilordnetRessurs, null
        )
    }

    @Transactional
    fun saksbehandlerErTilordnetOppgaveForBehandling(saksbehandler: String, behandlingID: Long): Boolean =
        finnBehandlingsoppgaveForBehandlingID(behandlingID)?.tilordnetRessurs == saksbehandler

    private fun kreverNyOppgave(behandlingsType: Behandlingstyper): Boolean = behandlingsType == Behandlingstyper.ÅRSAVREGNING

    private fun lagBehandlingsoppgave(
        behandling: Behandling, tilordnetRessurs: String?, journalpostID: String?,
        aktørID: String?, orgnr: String?, leggTilNøkkelord: Boolean
    ) {
        val gjelderÅr = finnGjelderÅrForÅrsavregning(behandling)
        val oppgave =
            lagBehandlingsoppgaveBuilder(behandling, gjelderÅr)
                .setTilordnetRessurs(tilordnetRessurs)
                .setJournalpostId(journalpostID)
                .setAktørId(aktørID)
                .setOrgnr(orgnr).setSaksnummer(behandling.fagsak.saksnummer)
                .build()

        val oppgaveID =
            if (StringUtils.isNotEmpty(aktørID) && harBeskyttelsesbehov(behandling.id)) {
                oppgaveFasade.opprettSensitivOppgave(oppgave)
            } else {
                oppgaveFasade.opprettOppgave(oppgave)
            }

        settOppgaveIdPåBehandling(behandling, oppgaveID)
        log.info("Opprettet oppgave $oppgaveID for behandling ${behandling.id}")
        leggTilNøkkelordForÅrsavregning(behandling, oppgave, oppgaveID, gjelderÅr)
        if (leggTilNøkkelord) leggTilNøkkelordForUtsendtArbeidstaker(behandling, oppgaveID)
    }

    private fun hentEksisterendeOppgaveSomIkkeErTilknyttetBehandling(behandling: Behandling): Oppgave? {
        val eksisterendeOppgave = if (behandling.oppgaveId != null) {
            oppgaveFasade.hentOppgave(behandling.oppgaveId)
        } else {
            val fagsak = behandling.fagsak

            val åpneOppgave = finnÅpneBehandlingsoppgaverMedFagsaksnummer(behandling.fagsak.saksnummer).filterNot { oppgave ->
                fagsak.behandlinger.any {
                    it.oppgaveId == oppgave.oppgaveId
                }
            }
            if (åpneOppgave.size > 1) {
                throw TekniskException("Det finnes flere aktive behandlingsoppgaver for sak ${behandling.fagsak.saksnummer}")
            }

            return åpneOppgave.firstOrNull()
        }

        return eksisterendeOppgave
    }

    private fun settOppgaveIdPåBehandling(behandling: Behandling, oppgaveId: String) {
        // Last behandlingen på nytt for å unngå optimistisk låsefeil (stale object)
        val freshBehandling = behandlingService.hentBehandling(behandling.id)
        freshBehandling.oppgaveId = oppgaveId
        behandlingService.lagre(freshBehandling)
    }

    private fun Collection<Oppgave>.tilDtoer(): List<OppgaveDto> = this.mapNotNull { tilOppgaveDtoHåndterException(it) }

    @Nullable
    private fun tilOppgaveDtoHåndterException(oppgave: Oppgave): OppgaveDto? =
        try {
            tilOppgaveDto(oppgave)
        } catch (e: Exception) {
            log.warn("Kan ikke mappe oppgave ${oppgave.oppgaveId}", e)
            null
        }

    private fun tilOppgaveDto(oppgave: Oppgave): OppgaveDto =
        if (oppgave.erJournalFøring()) {
            lagJournalføringsoppgaveDto(oppgave)
        } else if (oppgave.erBehandling()
            || oppgave.erVurderDokument()
            || oppgave.erSedBehandling()
            || oppgave.erVurderHenvendelse()
            || oppgave.erManglendeInnbetalingBehandling()
            || oppgave.erÅrsavregning()) {
            lagBehandlingsoppgaveDto(oppgave)
        } else {
            throw TekniskException("Oppgavetype ${oppgave.oppgavetype} støttes ikke")
        }

    private fun lagJournalføringsoppgaveDto(oppgave: Oppgave): JournalfoeringsoppgaveDto = JournalfoeringsoppgaveDto(
        aktivTil = oppgave.fristFerdigstillelse,
        ansvarligID = oppgave.tilordnetRessurs,
        oppgaveID = oppgave.oppgaveId,
        prioritet = oppgave.prioritet,
        navn = hentNavn(oppgave),
        hovedpartIdent = hentHovedpartIdent(oppgave),
        versjon = oppgave.versjon,
        journalpostID = oppgave.journalpostId
    )

    private fun lagBehandlingsoppgaveDto(oppgave: Oppgave): BehandlingsoppgaveDto {
        val fagsak = fagsakService.hentFagsak(oppgave.saksnummer)
        var tilknyttetBehandling = fagsak.behandlinger.firstOrNull { it.oppgaveId == oppgave.oppgaveId }
        if (tilknyttetBehandling == null) {
            val sistAktivBehandling = checkNotNull(fagsak.hentAktivBehandling()) { "Finner ingen aktiv behandling for oppgave ${oppgave.oppgaveId}" }
            tilknyttetBehandling = sistAktivBehandling
        }
        val orgnr = fagsak.finnVirksomhetsOrgnr()

        return BehandlingsoppgaveDto(
            aktivTil = oppgave.fristFerdigstillelse,
            ansvarligID = oppgave.tilordnetRessurs,
            oppgaveID = oppgave.oppgaveId,
            prioritet = oppgave.prioritet,
            navn = hentNavn(oppgave),
            hovedpartIdent = hentHovedpartIdent(oppgave),
            versjon = oppgave.versjon,
            behandling = mapBehandling(tilknyttetBehandling),
            saksnummer = fagsak.saksnummer,
            sakstype = fagsak.type,
            sakstema = fagsak.tema,
            land = hentLand(orgnr, tilknyttetBehandling.id),
            periode = hentPeriode(orgnr, tilknyttetBehandling.id),
            oppgaveBeskrivelse = oppgave.beskrivelse,
            sisteNotat = hentSisteBehandlingsNotat(tilknyttetBehandling),
        )
    }

    private fun filtrerUtAvgiftsoppgaver(oppgave: Oppgave): Boolean = !(Tema.TRY == oppgave.tema && Oppgavetyper.VUR == oppgave.oppgavetype)

    private fun hentSisteBehandlingsNotat(behandling: Behandling): String? =
        behandling.behandlingsnotater.maxByOrNull { it.registrertDato }?.tekst

    private fun hentNavn(oppgave: Oppgave): String {
        if (oppgave.aktørId != null) {
            val fnr = persondataFasade.finnFolkeregisterident(oppgave.aktørId).orElse(null)
            if (StringUtils.isNotEmpty(fnr)) {
                return persondataFasade.hentSammensattNavn(fnr)
            }
        }
        if (oppgave.orgnr != null) {
            return eregFasade.hentOrganisasjonNavn(oppgave.orgnr)
        }
        return UKJENT
    }

    private fun hentHovedpartIdent(oppgave: Oppgave): String {
        if (oppgave.aktørId != null) {
            val fnr = persondataFasade.finnFolkeregisterident(oppgave.aktørId).orElse(null)
            if (StringUtils.isNotEmpty(fnr)) {
                return fnr
            }
        }
        if (oppgave.orgnr != null) {
            return oppgave.orgnr
        }
        return UKJENT
    }

    private fun hentLand(orgnr: String?, sistAktivBehandlingID: Long): SoeknadslandDto? {
        if (orgnr != null) return null

        val sedopplysninger = saksopplysningerService.finnSedOpplysninger(sistAktivBehandlingID)
        if (sedopplysninger.isPresent)
            return SoeknadslandDto.av(sedopplysninger.get().lovvalgslandKode)

        //I EØS pensjonist har vi ikke dataer på SED eller mottatteopplysninger. Må derfor hente det fra behandlingsresultat.
        val behandling = behandlingService.hentBehandling(sistAktivBehandlingID)
        if (behandling.erEøsPensjonist()){
            val behandlingsresultat = behandlingsresultatService.hentBehandlingsresultat(behandling.id)
            behandlingsresultat.helseutgiftDekkesPerioder.firstOrNull()?.let {
                return SoeknadslandDto(listOf(it.bostedLandkode.kode), false)
            }
        }

        val mottatteOpplysninger = mottatteOpplysningerService.finnMottatteOpplysninger(sistAktivBehandlingID)
        if (mottatteOpplysninger.isPresent)
            return SoeknadslandDto.av(MottatteOpplysningerUtils.hentLand(mottatteOpplysninger.get().mottatteOpplysningerData))

        return null
    }

    private fun hentPeriode(orgnr: String?, sistAktivBehandlingID: Long): PeriodeDto? {
        if (orgnr != null) return null

        val sedopplysninger = saksopplysningerService.finnSedOpplysninger(sistAktivBehandlingID)
        if (sedopplysninger.isPresent)
            return PeriodeDto(sedopplysninger.get().hentLovvalgsperiode().fom, sedopplysninger.get().hentLovvalgsperiode().tom)

        val mottatteOpplysninger = mottatteOpplysningerService.finnMottatteOpplysninger(sistAktivBehandlingID)
        if (mottatteOpplysninger.isPresent)
            return mapPeriode(mottatteOpplysninger.get().mottatteOpplysningerData)

        return null
    }

    private fun mapBehandling(behandling: Behandling): BehandlingDto = BehandlingDto(
        behandling.id,
        behandling.type,
        behandling.tema,
        behandling.status,
        // FIXME: Feltet og endepunktet fjernes fra JSON-schema
        false,
        behandling.registrertDato,
        behandling.endretDato,
        behandling.dokumentasjonSvarfristDato
    )

    private fun harBeskyttelsesbehov(behandlingID: Long): Boolean {
        val brukersAktørID = getBrukersAktørID(behandlingID)
        if (persondataFasade.harStrengtFortroligAdresse(brukersAktørID)) {
            return true
        }
        val behandling = behandlingService.hentBehandlingMedSaksopplysninger(behandlingID)
        if (behandling.mottatteOpplysninger == null) {
            return false
        }
        for (fnr in behandling.mottatteOpplysninger!!.mottatteOpplysningerData.hentFnrMedfølgendeBarn()) {
            if (persondataFasade.harStrengtFortroligAdresse(fnr)) {
                return true
            }
        }
        return false
    }

    private fun getBrukersAktørID(behandlingID: Long): String {
        // Om behandlingService.hentBehandlingMedSaksopplysninger benyttes behandling ikke har saksopplysninger
        // feiler getFagsak().hentBrukersAktørID() med LazyInitializationException: could not initialize proxy
        // https://jira.adeo.no/browse/MELOSYS-5871
        val behandling = behandlingService.hentBehandling(behandlingID)
        return behandling.fagsak.hentBrukersAktørID()
    }

    companion object {
        private const val UKJENT = "UKJENT"
        private const val NØKKELORD_UTSENDT_ARBEIDSTAKER = "Utsendt arbeidstaker"
        private const val NØKKELORD_STATSANSATT = "Statsansatt"
        private const val NØKKELORD_INNHENT_INNTEKT = "Innhent inntekt"
        private fun mapPeriode(mottatteOpplysningerData: MottatteOpplysningerData): PeriodeDto {
            val periode = MottatteOpplysningerUtils.hentPeriode(mottatteOpplysningerData) ?: return PeriodeDto(
                null,
                null
            )
            return PeriodeDto(periode.getFom(), periode.getTom())
        }
    }
}
