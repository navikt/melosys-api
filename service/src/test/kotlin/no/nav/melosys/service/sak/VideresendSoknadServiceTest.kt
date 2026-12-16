package no.nav.melosys.service.sak

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.string.shouldContain
import io.mockk.Called
import io.mockk.every
import io.mockk.impl.annotations.RelaxedMockK
import io.mockk.junit5.MockKExtension
import io.mockk.verify
import no.nav.melosys.domain.Behandling
import no.nav.melosys.domain.Bostedsland
import no.nav.melosys.domain.Fagsak
import no.nav.melosys.domain.arkiv.DokumentReferanse
import no.nav.melosys.domain.avklartefakta.AvklartVirksomhet
import no.nav.melosys.domain.eessi.BucType
import no.nav.melosys.domain.kodeverk.Land_iso2
import no.nav.melosys.domain.kodeverk.Landkoder
import no.nav.melosys.domain.kodeverk.Saksstatuser
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsresultattyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstema
import no.nav.melosys.domain.mottatteopplysninger.MottatteOpplysningerData
import no.nav.melosys.domain.mottatteopplysninger.data.ForetakUtland
import no.nav.melosys.domain.mottatteopplysninger.data.arbeidssteder.FysiskArbeidssted
import no.nav.melosys.domain.mottatteopplysninger.data.arbeidssteder.LuftfartBase
import no.nav.melosys.domain.mottatteopplysninger.data.arbeidssteder.MaritimtArbeid
import no.nav.melosys.exception.FunksjonellException
import no.nav.melosys.integrasjon.joark.JoarkFasade
import no.nav.melosys.saksflytapi.ProsessinstansService
import no.nav.melosys.service.LandvelgerService
import no.nav.melosys.service.SaksbehandlingDataFactory
import no.nav.melosys.service.avklartefakta.AvklartMaritimtArbeid
import no.nav.melosys.service.avklartefakta.AvklarteVirksomheterService
import no.nav.melosys.service.avklartefakta.AvklartefaktaService
import no.nav.melosys.service.behandling.BehandlingsresultatService
import no.nav.melosys.service.dokument.sed.EessiService
import no.nav.melosys.service.oppgave.OppgaveService
import no.nav.melosys.service.persondata.PersondataFasade
import no.nav.melosys.service.persondata.PersonopplysningerObjectFactory
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullAndEmptySource
import org.junit.jupiter.params.provider.ValueSource

@ExtendWith(MockKExtension::class)
class VideresendSoknadServiceTest {

    @RelaxedMockK
    lateinit var behandlingsresultatService: BehandlingsresultatService

    @RelaxedMockK
    lateinit var eessiService: EessiService

    @RelaxedMockK
    lateinit var fagsakService: FagsakService

    @RelaxedMockK
    lateinit var joarkFasade: JoarkFasade

    @RelaxedMockK
    lateinit var landvelgerService: LandvelgerService

    @RelaxedMockK
    lateinit var oppgaveService: OppgaveService

    @RelaxedMockK
    lateinit var persondataFasade: PersondataFasade

    @RelaxedMockK
    lateinit var prosessinstansService: ProsessinstansService

    @RelaxedMockK
    lateinit var avklartefaktaService: AvklartefaktaService

    @RelaxedMockK
    lateinit var avklarteVirksomheterService: AvklarteVirksomheterService

    private lateinit var videresendSoknadService: VideresendSoknadService
    private lateinit var bostedsland: Bostedsland
    private lateinit var fagsak: Fagsak
    private lateinit var mottatteOpplysningerData: MottatteOpplysningerData
    private lateinit var behandling: Behandling

    @BeforeEach
    fun setup() {
        videresendSoknadService = VideresendSoknadService(
            eessiService,
            fagsakService,
            behandlingsresultatService,
            joarkFasade,
            landvelgerService,
            oppgaveService,
            persondataFasade,
            prosessinstansService,
            avklartefaktaService,
            avklarteVirksomheterService
        )

        bostedsland = Bostedsland(Landkoder.ES)
        fagsak = SaksbehandlingDataFactory.lagFagsak()
        mottatteOpplysningerData = MottatteOpplysningerData()
        behandling = SaksbehandlingDataFactory.lagBehandling(mottatteOpplysningerData)

        behandling.fagsak = fagsak
        fagsak.leggTilBehandling(behandling)

        every { fagsakService.hentFagsak(SAKSNUMMER) } returns fagsak
        every { avklarteVirksomheterService.hentUtenlandskeVirksomheter(behandling) } returns emptyList()
    }

    @Test
    fun `henlegg og videresend bostedsland spania er søknad prosessinstans blir opprettet`() {
        mottatteOpplysningerData.arbeidPaaLand.fysiskeArbeidssteder = listOf(FysiskArbeidssted().apply { adresse.landkode = "ES" })
        behandling.tema = Behandlingstema.ARBEID_FLERE_LAND
        val validerteMottakere = setOf("ES:mottakerID123")
        every { landvelgerService.hentBostedsland(behandling) } returns bostedsland
        every {
            eessiService.validerOgAvklarMottakerInstitusjonerForBuc(
                any(),
                eq(listOf(Land_iso2.ES)),
                eq(BucType.LA_BUC_03)
            )
        } returns validerteMottakere
        every { persondataFasade.hentPerson(any()) } returns PersonopplysningerObjectFactory.lagPersonopplysninger()
        val dokumentReferanse = DokumentReferanse("jpID", "dokID")

        videresendSoknadService.videresend(SAKSNUMMER, "", "fritekst", setOf(dokumentReferanse), "ytterligereInfo", "arbeid_flere_land")

        verify { fagsakService.avsluttFagsakOgBehandling(fagsak, Saksstatuser.VIDERESENDT, SkjemaSaksstatusSynk.SYNKRONISER) }
        verify {
            prosessinstansService.opprettProsessinstansVideresendSoknad(
                behandling,
                validerteMottakere.first(),
                "fritekst",
                setOf(dokumentReferanse),
                "ytterligereInfo",
                "arbeid_flere_land"
            )
        }
        verify { oppgaveService.ferdigstillOppgaveMedBehandlingID(behandling.id) }
        verify { behandlingsresultatService.oppdaterBehandlingsresultattype(behandling.id, Behandlingsresultattyper.HENLEGGELSE) }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = [" "])
    fun `manglende land på hjemmebase stopper videresending`(land: String?) {
        mottatteOpplysningerData.arbeidPaaLand.fysiskeArbeidssteder = listOf(FysiskArbeidssted().apply { adresse.landkode = "ES" })
        mottatteOpplysningerData.luftfartBaser = listOf(LuftfartBase(hjemmebaseLand = land))

        forventAvvistVideresending("hjemmebase 1")
    }

    @Test
    fun `manglende avklart arbeidsland for skip stopper videresending`() {
        mottatteOpplysningerData.maritimtArbeid = listOf(MaritimtArbeid().apply {
            enhetNavn = "Testskip"
            flaggLandkode = "ES"
        })
        every { avklartefaktaService.hentMaritimeAvklartfaktaEtterSubjekt(behandling.id) } returns
            mapOf("Testskip" to AvklartMaritimtArbeid("Testskip", emptyList()))

        forventAvvistVideresending("maritimt arbeidssted 1")
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `manglende land for utenlandsk foretak stopper videresending selv med gyldig arbeidssted`(selvstendig: Boolean) {
        mottatteOpplysningerData.arbeidPaaLand.fysiskeArbeidssteder = listOf(FysiskArbeidssted().apply { adresse.landkode = "ES" })
        val foretak = ForetakUtland().apply { selvstendigNæringsvirksomhet = selvstendig }
        every { avklarteVirksomheterService.hentUtenlandskeVirksomheter(behandling) } returns listOf(AvklartVirksomhet(foretak))

        forventAvvistVideresending(if (selvstendig) "utenlandsk selvstendig virksomhet 1" else "utenlandsk arbeidsgiver 1")
    }

    private fun forventAvvistVideresending(felt: String) {
        behandling.tema = Behandlingstema.ARBEID_FLERE_LAND
        every { landvelgerService.hentBostedsland(behandling) } returns bostedsland
        every { persondataFasade.hentPerson(any()) } returns PersonopplysningerObjectFactory.lagPersonopplysninger()

        val feil = shouldThrow<FunksjonellException> {
            videresendSoknadService.videresend(SAKSNUMMER, null, null, emptySet(), null, null)
        }

        feil.message shouldContain "Fyll ut land for $felt"
        verify(exactly = 0) { fagsakService.avsluttFagsakOgBehandling(any(), any(), any()) }
        verify { listOf(prosessinstansService, behandlingsresultatService, oppgaveService, eessiService, joarkFasade) wasNot Called }
    }

    @Test
    fun `henlegg og videresend ikke søknad kaster exception`() {
        every { landvelgerService.hentBostedsland(behandling) } returns bostedsland
        behandling.tema = Behandlingstema.REGISTRERING_UNNTAK_NORSK_TRYGD_UTSTASJONERING

        val exception = shouldThrow<FunksjonellException> {
            videresendSoknadService.videresend(SAKSNUMMER, "", "", emptySet(), null, null)
        }
        exception.message shouldContain "har ikke behandlingstema 'ARBEID_FLERE_LAND' og kan ikke videresendes"
    }

    @Test
    fun `henlegg og videresend bostedsland norge er søknad kaster exception`() {
        every { landvelgerService.hentBostedsland(behandling) } returns Bostedsland(Landkoder.NO)
        behandling.tema = Behandlingstema.ARBEID_FLERE_LAND

        val exception = shouldThrow<FunksjonellException> {
            videresendSoknadService.videresend(SAKSNUMMER, "", "", emptySet(), null, null)
        }
        exception.message shouldContain "til Norge"
    }

    @Test
    fun `henlegg og videresend bostedsland ikke avklart er søknad kaster exception`() {
        every { landvelgerService.hentBostedsland(behandling) } returns null
        behandling.tema = Behandlingstema.ARBEID_FLERE_LAND

        val exception = shouldThrow<FunksjonellException> {
            videresendSoknadService.videresend(SAKSNUMMER, "", "", emptySet(), null, null)
        }
        exception.message shouldContain "Bostedsland ikke avklart"
    }

    @Test
    fun `henlegg og videresend ingen adresse kaster exception`() {
        every { landvelgerService.hentBostedsland(behandling) } returns bostedsland
        behandling.tema = Behandlingstema.ARBEID_FLERE_LAND
        every { persondataFasade.hentPerson(any()) } returns PersonopplysningerObjectFactory.lagPersonopplysningerUtenAdresser()

        val exception = shouldThrow<FunksjonellException> {
            videresendSoknadService.videresend(SAKSNUMMER, "", "", emptySet(), null, null)
        }
        exception.message shouldContain "mangler adresse"
    }

    companion object {
        private const val SAKSNUMMER = "MEL-123"
    }
}
