package no.nav.melosys.service.avgift.aarsavregning.skattepliktig

import mu.KotlinLogging
import no.nav.melosys.domain.Behandling
import no.nav.melosys.domain.Fagsak
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsaarsaktyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsstatus
import no.nav.melosys.exception.FunksjonellException
import no.nav.melosys.integrasjon.skattehendelser.SkattehendelserClient
import no.nav.melosys.integrasjon.skattehendelser.Skattepliktig
import no.nav.melosys.integrasjon.skattehendelser.ÅrFilter
import no.nav.melosys.saksflytapi.ProsessinstansService
import no.nav.melosys.saksflytapi.domain.ProsessStatus
import no.nav.melosys.saksflytapi.domain.ProsessSteg
import no.nav.melosys.saksflytapi.domain.ProsessType
import no.nav.melosys.saksflytapi.domain.Prosessinstans
import no.nav.melosys.service.avgift.aarsavregning.SkattepliktigAarsavregningOpprettelseService
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.UnexpectedRollbackException
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.time.Duration.Companion.nanoseconds

private val log = KotlinLogging.logger { }

private val OSLO: ZoneId = ZoneId.of("Europe/Oslo")

private val FØDSELSNUMMER_ELLER_AKTØRID = Regex("""\d{11,}""")

/** Lesende oppfølging av en kjøring av nattjobben. Kalles bare fra `/admin/`, som bruker systemtoken. */
@Component
class SkattepliktigeÅrsavregningOppfølging(
    private val skattehendelserClient: SkattehendelserClient,
    private val opprettelseService: SkattepliktigAarsavregningOpprettelseService,
    private val prosessinstansService: ProsessinstansService,
    transactionManager: PlatformTransactionManager,
) {
    // Én transaksjon per person, så kallet mot melosys-skattehendelser ikke holder en databasetilkobling.
    private val lesetransaksjon = TransactionTemplate(transactionManager).apply { isReadOnly = true }

    fun hentOppfølging(
        gjelderÅr: Int,
        publisertEtter: LocalDateTime,
        publisertFoer: LocalDateTime? = null,
        fraPersonId: Long? = null,
    ): SkattehendelseOppfølging {
        if (publisertFoer != null && !publisertFoer.isAfter(publisertEtter)) {
            throw FunksjonellException("publisertFoer ($publisertFoer) må være etter publisertEtter ($publisertEtter)")
        }

        val startet = System.nanoTime()
        val personer = skattehendelserClient
            .hentSkattepliktige(gjelderÅr, ÅrFilter.INNTEKTSAAR, publisertEtter)
            .skattepliktige
            .filter { publisertFoer == null || it.sisteHendelseTid.isBefore(publisertFoer) }
            .sortedBy { it.personId }
        val gjenstående = personer.filter { fraPersonId == null || it.personId > fraPersonId }
        val side = gjenstående.take(MAKS_PERSONER_PER_SIDE)

        val starttid = publisertEtter.atZone(OSLO).toInstant()
        val rader = enRadPerSak(side.flatMap { vurderPerson(it, gjelderÅr, starttid) })

        val varighetMs = (System.nanoTime() - startet).nanoseconds.inWholeMilliseconds
        log.info {
            "Oppfølging av skattehendelser for $gjelderÅr: ${side.size} av ${personer.size} personer " +
                "fra personId=$fraPersonId, ${rader.size} rader, $varighetMs ms"
        }

        return SkattehendelseOppfølging(
            gjelderAar = gjelderÅr,
            publisertEtter = publisertEtter,
            publisertFoer = publisertFoer,
            fraPersonId = fraPersonId,
            nestePersonId = if (gjenstående.size > side.size) side.last().personId else null,
            antallPersonerTotalt = personer.size,
            antallPersoner = side.size,
            antallPerUtfall = OppfølgingUtfall.entries.associateWith { utfall -> rader.count { it.utfall == utfall } },
            varighetMs = varighetMs,
            rader = rader,
        )
    }

    // To identer kan gi samme sak, for eksempel etter bytte fra dnr til fnr. En feil skal ikke skjules.
    private fun enRadPerSak(rader: List<SakOppfølging>): List<SakOppfølging> {
        val gjeldende = rader
            .groupBy { it.saksnummer }
            .mapValues { (_, forSak) -> forSak.firstOrNull { it.utfall == OppfølgingUtfall.FEIL_I_OPPSLAG } ?: forSak.first() }
        return rader.filter { it.saksnummer == null || it === gjeldende[it.saksnummer] }
    }

    private fun vurderPerson(person: Skattepliktig, år: Int, starttid: Instant): List<SakOppfølging> {
        val rader = mutableListOf<SakOppfølging>()
        return try {
            lesetransaksjon.executeWithoutResult {
                val saker = opprettelseService.finnSakerMedTrygdeavgift(person.identifikator, år) { fagsak, e ->
                    rader += feiletRad(person.personId, år, fagsak.saksnummer, e)
                }
                if (saker.isEmpty() && rader.isEmpty()) {
                    rader += SakOppfølging(person.personId, år, saksnummer = null, utfall = OppfølgingUtfall.INGEN_SAK_MED_AVGIFT)
                }
                saker.mapTo(rader) { vurderSak(it, person.personId, år, starttid) }
            }
            rader
        } catch (e: UnexpectedRollbackException) {
            // En fanget feil i et repository gjør transaksjonen rollback-only. Lesingen har ingenting
            // å rulle tilbake, og saken som feilet har allerede sin rad.
            rader
        } catch (e: Exception) {
            listOf(feiletRad(person.personId, år, saksnummer = null, e))
        }
    }

    private fun vurderSak(fagsak: Fagsak, personId: Long, år: Int, starttid: Instant): SakOppfølging =
        try {
            val forÅret = opprettelseService.finnÅrsavregningerForÅr(fagsak, år)
            val nye = forÅret.filter {
                it.behandlingsårsak?.type == Behandlingsaarsaktyper.MELDING_FRA_SKATT && it.registrertDato.isAfter(starttid)
            }
            // Flere aktive for året får konsumenten til å kaste på neste hendelse, også når noen av dem er nye.
            val aktive = forÅret.filter { it.erAktiv() }
            if (aktive.size > 1) {
                return SakOppfølging(
                    personId = personId,
                    gjelderAar = år,
                    saksnummer = fagsak.saksnummer,
                    utfall = OppfølgingUtfall.FEIL_I_OPPSLAG,
                    behandlingId = aktive.maxBy { it.registrertDato }.id,
                    antallNyeForAaret = nye.size,
                    feilmelding = "Flere aktive årsavregninger funnet for sak: ${fagsak.saksnummer} og år: $år",
                )
            }
            val åpen = if (nye.isEmpty()) aktive.singleOrNull() else null
            val aktuell = nye.maxByOrNull { it.registrertDato } ?: åpen
            // Uten ny eller åpen vises den siste for året, men prosess og brev sier ikke noe om denne kjøringen.
            val behandling = aktuell ?: forÅret.maxByOrNull { it.registrertDato }
            val prosesser = aktuell?.let {
                prosessinstansService.hentProsessinstanser(it.id, listOf(ProsessType.OPPRETT_NY_BEHANDLING_AARSAVREGNING, ProsessType.OPPRETT_OG_DISTRIBUER_BREV))
            }.orEmpty()
            val opprettelse = prosesser
                .filter { it.type == ProsessType.OPPRETT_NY_BEHANDLING_AARSAVREGNING }
                .maxByOrNull { it.registrertDato }

            SakOppfølging(
                personId = personId,
                gjelderAar = år,
                saksnummer = fagsak.saksnummer,
                utfall = utfall(nye, åpen, starttid),
                behandlingId = behandling?.id,
                behandlingStatus = behandling?.status?.name,
                prosessStatus = opprettelse?.status?.name,
                sistFullfortSteg = opprettelse?.sistFullførtSteg?.name,
                brev = aktuell?.let { brevstatus(prosesser.filter { p -> p.type == ProsessType.OPPRETT_OG_DISTRIBUER_BREV }) },
                antallNyeForAaret = nye.size,
                hadAvsluttetFraFoer = forÅret.any { it.erAvsluttet() && !it.endretDato.isAfter(starttid) },
            )
        } catch (e: Exception) {
            feiletRad(personId, år, fagsak.saksnummer, e)
        }

    private fun utfall(nye: List<Behandling>, åpen: Behandling?, starttid: Instant): OppfølgingUtfall = when {
        nye.isNotEmpty() -> OppfølgingUtfall.NY_AARSAVREGNING
        åpen == null -> OppfølgingUtfall.MANGLER
        åpen.status == Behandlingsstatus.VURDER_DOKUMENT && åpen.endretDato.isAfter(starttid) -> OppfølgingUtfall.AAPEN_VURDER_DOKUMENT
        åpen.status == Behandlingsstatus.VURDER_DOKUMENT || åpen.status == Behandlingsstatus.OPPRETTET -> OppfølgingUtfall.AAPEN_UENDRET
        else -> OppfølgingUtfall.AAPEN_ANNEN_STATUS
    }

    private fun brevstatus(brevprosesser: List<Prosessinstans>): BrevStatus = when {
        brevprosesser.isEmpty() -> BrevStatus.INGEN_PROSESS
        // FERDIG uten siste steg er ikke distribuert, for eksempel hvis prosessen er avsluttet for hånd.
        brevprosesser.any { it.status == ProsessStatus.FEILET || (it.status == ProsessStatus.FERDIG && it.sistFullførtSteg != ProsessSteg.DISTRIBUER_JOURNALPOST) } -> BrevStatus.FEILET
        brevprosesser.any { it.status != ProsessStatus.FERDIG } -> BrevStatus.PAAGAAR
        else -> BrevStatus.DISTRIBUERT
    }

    private fun feiletRad(personId: Long, år: Int, saksnummer: String?, e: Exception): SakOppfølging {
        log.warn(e) { "Oppslag feilet ved oppfølging av skattehendelser: personId=$personId, sak=$saksnummer, år=$år" }
        return SakOppfølging(
            personId = personId,
            gjelderAar = år,
            saksnummer = saksnummer,
            utfall = OppfølgingUtfall.FEIL_I_OPPSLAG,
            // Svaret skal ikke inneholde fødselsnummer, heller ikke via en feilmelding.
            feilmelding = (e.message ?: e.javaClass.simpleName).replace(FØDSELSNUMMER_ELLER_AKTØRID, "***"),
        )
    }

    companion object {
        // Kallet er synkront. Målingene bak tallet står i PR-teksten.
        const val MAKS_PERSONER_PER_SIDE = 400
    }
}

enum class OppfølgingUtfall {
    NY_AARSAVREGNING,
    AAPEN_VURDER_DOKUMENT,
    AAPEN_UENDRET,
    AAPEN_ANNEN_STATUS,
    MANGLER,
    FEIL_I_OPPSLAG,
    INGEN_SAK_MED_AVGIFT,
}

enum class BrevStatus {
    DISTRIBUERT,
    FEILET,
    PAAGAAR,
    INGEN_PROSESS,
}

/** `antallPersoner`, `antallPerUtfall` og `rader` gjelder denne siden. `antallPersonerTotalt` gjelder alle sidene. */
data class SkattehendelseOppfølging(
    val gjelderAar: Int,
    val publisertEtter: LocalDateTime,
    val publisertFoer: LocalDateTime?,
    val fraPersonId: Long?,
    /** Sendes som `fraPersonId` for neste side. Null på siste side. */
    val nestePersonId: Long?,
    val antallPersonerTotalt: Int,
    val antallPersoner: Int,
    val antallPerUtfall: Map<OppfølgingUtfall, Int>,
    val varighetMs: Long,
    val rader: List<SakOppfølging>,
)

/**
 * `brev` er null uten ny eller åpen årsavregning for året. Prosessfeltene er også null når prosessen
 * mangler. På en rad med [OppfølgingUtfall.FEIL_I_OPPSLAG] er bare `feilmelding` satt, unntatt når saken har
 * flere aktive årsavregninger for året: da viser `behandlingId` den nyeste av dem, og `antallNyeForAaret` er satt.
 */
data class SakOppfølging(
    val personId: Long,
    val gjelderAar: Int,
    /** Null når raden gjelder hele personen: [OppfølgingUtfall.INGEN_SAK_MED_AVGIFT], eller oppslaget på personen feilet. */
    val saksnummer: String?,
    val utfall: OppfølgingUtfall,
    val behandlingId: Long? = null,
    val behandlingStatus: String? = null,
    val prosessStatus: String? = null,
    val sistFullfortSteg: String? = null,
    val brev: BrevStatus? = null,
    /** Over 1 betyr flere årsavregninger fra skattehendelser for samme år. */
    val antallNyeForAaret: Int = 0,
    val hadAvsluttetFraFoer: Boolean = false,
    val feilmelding: String? = null,
)
