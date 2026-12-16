package no.nav.melosys.service.sak

import no.nav.melosys.domain.Behandling
import no.nav.melosys.domain.Bostedsland
import no.nav.melosys.domain.arkiv.DokumentReferanse
import no.nav.melosys.domain.eessi.BucType
import no.nav.melosys.domain.kodeverk.Land_iso2
import no.nav.melosys.domain.kodeverk.Landkoder
import no.nav.melosys.domain.kodeverk.Saksstatuser
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsresultattyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstema
import no.nav.melosys.exception.FunksjonellException
import no.nav.melosys.integrasjon.joark.HentJournalposterTilknyttetSakRequest
import no.nav.melosys.integrasjon.joark.JoarkFasade
import no.nav.melosys.saksflytapi.ProsessinstansService
import no.nav.melosys.service.LandvelgerService
import no.nav.melosys.service.avklartefakta.AvklarteVirksomheterService
import no.nav.melosys.service.avklartefakta.AvklartefaktaService
import no.nav.melosys.service.behandling.BehandlingsresultatService
import no.nav.melosys.service.dokument.ArbeidsstedGrunnlag
import no.nav.melosys.service.dokument.brev.datagrunnlag.AvklarteVirksomheterGrunnlag
import no.nav.melosys.service.dokument.sed.EessiService
import no.nav.melosys.service.kontroll.regler.PersonRegler
import no.nav.melosys.service.oppgave.OppgaveService
import no.nav.melosys.service.persondata.PersondataFasade
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class VideresendSoknadService(
    private val eessiService: EessiService,
    private val fagsakService: FagsakService,
    private val behandlingsresultatService: BehandlingsresultatService,
    private val joarkFasade: JoarkFasade,
    private val landvelgerService: LandvelgerService,
    private val oppgaveService: OppgaveService,
    private val persondataFasade: PersondataFasade,
    private val prosessinstansService: ProsessinstansService,
    private val avklartefaktaService: AvklartefaktaService,
    private val avklarteVirksomheterService: AvklarteVirksomheterService
) {
    private val log = LoggerFactory.getLogger(VideresendSoknadService::class.java)

    @Transactional
    fun videresend(
        saksnummer: String,
        mottakerinstitusjon: String?,
        fritekst: String?,
        vedleggReferanser: Set<DokumentReferanse>,
        ytterligereInformasjonSed: String?,
        a008Formaal: String?
    ) {
        val fagsak = fagsakService.hentFagsak(saksnummer)
        val behandling = fagsak.hentAktivBehandlingIkkeÅrsavregning()
        log.info("Videresender søknad for sak: {} behandling: {}", saksnummer, behandling.id)

        val bostedsland = valider(behandling, landvelgerService.hentBostedsland(behandling))
        joarkFasade.validerDokumenterTilhørerSakOgHarTilgang(
            HentJournalposterTilknyttetSakRequest(fagsak.gsakSaksnummer, fagsak.saksnummer), vedleggReferanser
        )

        fagsakService.avsluttFagsakOgBehandling(fagsak, Saksstatuser.VIDERESENDT, SkjemaSaksstatusSynk.SYNKRONISER)
        behandlingsresultatService.oppdaterBehandlingsresultattype(behandling.id, Behandlingsresultattyper.HENLEGGELSE)

        val avklarteEessiMottakere = eessiService.validerOgAvklarMottakerInstitusjonerForBuc(
            setOfNotNull(mottakerinstitusjon), listOf(Land_iso2.valueOf(bostedsland.landkode())), BucType.LA_BUC_03
        )
        prosessinstansService.opprettProsessinstansVideresendSoknad(
            behandling, avklarteEessiMottakere.firstOrNull(), fritekst, vedleggReferanser, ytterligereInformasjonSed, a008Formaal
        )
        oppgaveService.ferdigstillOppgaveMedBehandlingID(behandling.id)
    }

    private fun valider(behandling: Behandling, bostedsland: Bostedsland?): Bostedsland {
        if (behandling.tema != Behandlingstema.ARBEID_FLERE_LAND) {
            throw FunksjonellException("Behandling ${behandling.id} har ikke behandlingstema 'ARBEID_FLERE_LAND' og kan ikke videresendes")
        }
        if (bostedsland == null) {
            throw FunksjonellException("Bostedsland ikke avklart for behandling ${behandling.id}")
        }
        if (bostedsland.landkodeobjekt == Landkoder.NO) {
            throw FunksjonellException("Kan ikke videresende søknad tilknyttet behandling ${behandling.id} til Norge")
        }
        val persondata = persondataFasade.hentPerson(behandling.fagsak.hentBrukersAktørID())
        val opplysninger = behandling.hentMottatteOpplysninger().mottatteOpplysningerData
        if (!PersonRegler.harRegistrertAdresse(persondata, opplysninger)) {
            throw FunksjonellException("Behandlingen mangler adresse!")
        }

        val grunnlag = ArbeidsstedGrunnlag(
            avklartefaktaService.hentMaritimeAvklartfaktaEtterSubjekt(behandling.id),
            AvklarteVirksomheterGrunnlag(behandling, avklarteVirksomheterService),
            opplysninger
        )
        grunnlag.hentArbeidssteder().forEachIndexed { index, arbeidssted ->
            if (arbeidssted.landkode.isNullOrBlank()) {
                throw FunksjonellException("Fyll ut land for arbeidssted ${index + 1} før du videresender søknaden.")
            }
        }
        return bostedsland
    }
}
