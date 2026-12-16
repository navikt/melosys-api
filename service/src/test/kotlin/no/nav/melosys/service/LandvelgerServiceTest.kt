package no.nav.melosys.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.verify
import no.nav.melosys.domain.*
import no.nav.melosys.domain.adresse.StrukturertAdresse
import no.nav.melosys.domain.dokument.medlemskap.Periode
import no.nav.melosys.domain.eessi.SedType
import no.nav.melosys.domain.kodeverk.InnvilgelsesResultat
import no.nav.melosys.domain.kodeverk.Land_iso2
import no.nav.melosys.domain.kodeverk.Landkoder
import no.nav.melosys.domain.kodeverk.Saksstatuser
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsresultattyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstema
import no.nav.melosys.domain.kodeverk.lovvalgsbestemmelser.Lovvalgbestemmelser_883_2004
import no.nav.melosys.domain.kodeverk.lovvalgsbestemmelser.Tilleggsbestemmelser_883_2004
import no.nav.melosys.domain.mottatteopplysninger.Soeknad
import no.nav.melosys.domain.mottatteopplysninger.data.ForetakUtland
import no.nav.melosys.domain.mottatteopplysninger.data.arbeidssteder.FysiskArbeidssted
import no.nav.melosys.domain.mottatteopplysninger.mottatteOpplysningerForTest
import no.nav.melosys.domain.mottatteopplysninger.soeknadForTest
import no.nav.melosys.exception.FunksjonellException
import no.nav.melosys.service.avklartefakta.AvklartefaktaService
import no.nav.melosys.service.behandling.BehandlingsresultatService
import no.nav.melosys.service.mottatteopplysninger.MottatteOpplysningerService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.LocalDate
import java.util.*

@ExtendWith(MockKExtension::class)
class LandvelgerServiceTest {

    @MockK
    private lateinit var avklartefaktaService: AvklartefaktaService

    @MockK
    private lateinit var behandlingsresultatService: BehandlingsresultatService

    @MockK
    private lateinit var mottatteOpplysningerService: MottatteOpplysningerService

    private val behandlingID = 1L

    private lateinit var søknad: Soeknad
    private lateinit var lovvalgsperiode: Lovvalgsperiode
    private lateinit var anmodningsperiode: Anmodningsperiode
    private lateinit var landvelgerService: LandvelgerService
    private lateinit var behandling: Behandling

    private val søknadsland = Land_iso2.DE
    private val avklartArbeidsland = Land_iso2.DK
    private val oppgittbostedsland = Land_iso2.SE
    private val avklartBostedsland = Bostedsland(Landkoder.FI)
    private val territorialfarvannLand = Land_iso2.GB

    @BeforeEach
    fun setUp() {
        søknad = soeknadForTest {
            oppholdUtland("NO")
            bostedAdresse(landkode = oppgittbostedsland.kode)
            maritimtArbeid {
                territorialfarvannLandkode = territorialfarvannLand.kode
            }
        }

        lovvalgsperiode = lovvalgsperiodeForTest {
            innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
            bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART12_1
        }

        anmodningsperiode = anmodningsperiodeForTest {
            unntakFraBestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART12_1
        }

        behandling = lagBehandlingMedSedDokument()

        landvelgerService = LandvelgerService(avklartefaktaService, behandlingsresultatService, mottatteOpplysningerService)

        every { avklartefaktaService.hentAlleAvklarteArbeidsland(any()) } returns mutableSetOf()
        every { avklartefaktaService.hentLandkoderMedMarginaltArbeid(any()) } returns mutableSetOf()
        every { avklartefaktaService.hentBostedland(any()) } returns Optional.empty()
    }

    private fun lagBehandlingsresultat(periode: PeriodeOmLovvalg): Behandlingsresultat {
        val behandlingsresultat = Behandlingsresultat.forTest {
            behandling { id = behandlingID }
            id = behandlingID
            when (periode) {
                is Lovvalgsperiode -> lovvalgsperioder.add(periode)
                is Anmodningsperiode -> anmodningsperioder.add(periode)
            }
        }

        every { behandlingsresultatService.hentBehandlingsresultat(behandlingID) } returns behandlingsresultat
        return behandlingsresultat
    }

    private fun leggTilAlleAvklartArbeidsland(landkoder: Collection<Land_iso2>) {
        for (landkode in landkoder) {
            søknad.soeknadsland.landkoder = søknad.soeknadsland.landkoder + landkode.kode
        }
        every { avklartefaktaService.hentAlleAvklarteArbeidsland(any()) } returns landkoder.toHashSet()
    }

    @Test
    fun `hentArbeidsland utenAvklartArbeidsland girSøknadsland`() {
        mockMottatteOpplysninger()
        søknad.soeknadsland.landkoder = søknad.soeknadsland.landkoder + søknadsland.kode


        val land = landvelgerService.hentArbeidsland(behandlingID).beskrivelse


        land shouldBe søknadsland.beskrivelse
    }

    @Test
    fun `hentArbeidslandSomTekst ettArbeidsland girLandnavn`() {
        lagBehandlingsresultat(lovvalgsperiode)
        leggTilAlleAvklartArbeidsland(setOf(Land_iso2.SE))


        landvelgerService.hentArbeidslandSomTekst(behandlingID) shouldBe "Sverige"
    }

    @Test
    fun `hentArbeidslandSomTekst toArbeidsland girLandnavnMedOg`() {
        lagBehandlingsresultat(lovvalgsperiode)
        leggTilAlleAvklartArbeidsland(listOf(Land_iso2.SE, Land_iso2.DK))


        landvelgerService.hentArbeidslandSomTekst(behandlingID) shouldBe "Danmark og Sverige"
    }

    @Test
    fun `hentArbeidslandSomTekst flereArbeidsland girAlfabetiskListeUtenMarginaltArbeid`() {
        lagBehandlingsresultat(lovvalgsperiode)
        leggTilAlleAvklartArbeidsland(listOf(Land_iso2.SE, Land_iso2.AT, Land_iso2.DK, Land_iso2.FI))
        every { avklartefaktaService.hentLandkoderMedMarginaltArbeid(any()) } returns setOf(Land_iso2.DK)


        landvelgerService.hentArbeidslandSomTekst(behandlingID) shouldBe "Finland, Sverige og Østerrike"
    }

    @Test
    fun `hentArbeidslandSomTekst ingenArbeidslandUtenMarginaltArbeid kasterFeil`() {
        lagBehandlingsresultat(lovvalgsperiode)
        leggTilAlleAvklartArbeidsland(setOf(Land_iso2.DK))
        every { avklartefaktaService.hentLandkoderMedMarginaltArbeid(any()) } returns setOf(Land_iso2.DK)


        shouldThrow<FunksjonellException> { landvelgerService.hentArbeidslandSomTekst(behandlingID) }
    }

    @Test
    fun `hentAlleArbeidsland medAvklartArbeidsland girAvklartArbeidsland`() {
        lagBehandlingsresultat(lovvalgsperiode)
        leggTilAlleAvklartArbeidsland(setOf(avklartArbeidsland))


        val land = landvelgerService.hentAlleArbeidslandUtenMarginaltArbeid(behandlingID)


        land shouldContainExactly listOf(avklartArbeidsland)
    }

    @Test
    fun `hentAlleArbeidsland medAvklartArbeidslandOgSøknadsland girAlleUnikeArbeidsland`() {
        mockMottatteOpplysninger()
        lagBehandlingsresultat(lovvalgsperiode)
        every { avklartefaktaService.hentAlleAvklarteArbeidsland(any()) } returns setOf(Land_iso2.DK, Land_iso2.NO)
        søknad.soeknadsland.landkoder = listOf(Landkoder.DK.kode, Landkoder.SE.kode)
        lovvalgsperiode.bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART13_1A


        val arbeidsland = landvelgerService.hentAlleArbeidslandUtenMarginaltArbeid(behandlingID)


        arbeidsland shouldContainExactlyInAnyOrder listOf(Land_iso2.NO, Land_iso2.DK, Land_iso2.SE)
        arbeidsland.count { it == Land_iso2.DK } shouldBe 1
    }

    @Test
    fun `hentAlleArbeidsland noenMedMarginaltArbeid girKunArbeidslandMedVesentligVirksomhet`() {
        lagBehandlingsresultat(lovvalgsperiode)
        leggTilAlleAvklartArbeidsland(listOf(Land_iso2.DK, Land_iso2.SE))
        every { avklartefaktaService.hentLandkoderMedMarginaltArbeid(any()) } returns setOf(Land_iso2.SE)


        val arbeidsland = landvelgerService.hentAlleArbeidslandUtenMarginaltArbeid(behandlingID)


        arbeidsland shouldContainExactlyInAnyOrder listOf(Land_iso2.DK)
    }

    @Test
    fun `hentAlleArbeidsland medArtikkel11_4_2AvklartArbeidslandOgSøknadsland girKunArbeidsland`() {
        lagBehandlingsresultat(lovvalgsperiode)
        every { avklartefaktaService.hentAlleAvklarteArbeidsland(any()) } returns setOf(Land_iso2.DK, Land_iso2.NO)
        søknad.soeknadsland.landkoder = listOf(Landkoder.DK.kode, Landkoder.SE.kode)
        lovvalgsperiode.bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_4_2


        val arbeidsland = landvelgerService.hentAlleArbeidslandUtenMarginaltArbeid(behandlingID)


        arbeidsland shouldContainExactlyInAnyOrder listOf(Land_iso2.NO, Land_iso2.DK)
    }

    @Test
    fun `hentAlleArbeidsland returnererLovvalgslandKode nårBehandlingErAnmodningOmUnntak`() {
        mockMottatteOpplysninger()
        behandling.tema = Behandlingstema.ANMODNING_OM_UNNTAK_HOVEDREGEL


        val arbeidsland = landvelgerService.hentAlleArbeidsland(behandlingID)


        arbeidsland shouldContainExactly listOf(Land_iso2.BE)
    }

    @Test
    fun `hentAlleArbeidsland returnererSøknadslandskoder dersomSøknadslandHarLandkoder`() {
        lagBehandlingsresultat(lovvalgsperiode)
        every { avklartefaktaService.hentAlleAvklarteArbeidsland(any()) } returns setOf(Land_iso2.DK, Land_iso2.NO)
        søknad.soeknadsland.landkoder = listOf(Landkoder.DK.kode, Landkoder.SE.kode)
        behandling.tema = Behandlingstema.ANMODNING_OM_UNNTAK_HOVEDREGEL


        val arbeidsland = landvelgerService.hentAlleArbeidslandUtenMarginaltArbeid(behandlingID)


        arbeidsland shouldContainExactlyInAnyOrder listOf(Land_iso2.NO, Land_iso2.DK)
    }

    @Test
    fun `hentUtenlandskTrygdemyndighetsland medArt121 girSøknadsland`() {
        mockMottatteOpplysninger()
        lagBehandlingsresultat(lovvalgsperiode)
        søknad.soeknadsland.landkoder = søknad.soeknadsland.landkoder + søknadsland.kode


        val land = landvelgerService.hentUtenlandskTrygdemyndighetsland(behandlingID)


        land shouldContainExactly listOf(søknadsland)
    }

    @Test
    fun `hentUtenlandskTrygdemyndighetsland medArt121AvklartArbeidsland girAvklartArbeidsland`() {
        mockMottatteOpplysninger()
        lagBehandlingsresultat(lovvalgsperiode)
        leggTilAlleAvklartArbeidsland(listOf(avklartArbeidsland))


        val land = landvelgerService.hentUtenlandskTrygdemyndighetsland(behandlingID)


        land shouldContainExactly listOf(avklartArbeidsland)
    }

    @Test
    fun `hentUtenlandskTrygdemyndighetsland medArt122 girSøknadsland`() {
        mockMottatteOpplysninger()
        lagBehandlingsresultat(lovvalgsperiode)
        lovvalgsperiode.bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART12_2
        søknad.soeknadsland.landkoder = søknad.soeknadsland.landkoder + søknadsland.kode


        val land = landvelgerService.hentUtenlandskTrygdemyndighetsland(behandlingID)


        land shouldContainExactly listOf(søknadsland)
    }

    @Test
    fun `hentUtenlandskTrygdemyndighetsland medArt161 girSøknadsland`() {
        mockMottatteOpplysninger()
        val resultat = lagBehandlingsresultat(anmodningsperiode)
        resultat.type = Behandlingsresultattyper.ANMODNING_OM_UNNTAK
        søknad.soeknadsland.landkoder = søknad.soeknadsland.landkoder + søknadsland.kode


        val land = landvelgerService.hentUtenlandskTrygdemyndighetsland(behandlingID)


        land shouldContainExactly listOf(søknadsland)
    }

    @Test
    fun `hentUtenlandskTrygdemyndighetsland medArt1142 girSøknadsland`() {
        mockMottatteOpplysninger()
        lagBehandlingsresultat(lovvalgsperiode)
        lovvalgsperiode.bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_4_2
        søknad.soeknadsland.landkoder = søknad.soeknadsland.landkoder + søknadsland.kode


        val land = landvelgerService.hentUtenlandskTrygdemyndighetsland(behandlingID)


        land shouldContainExactly listOf(søknadsland)
    }

    @Test
    fun `hentUtenlandskTrygdemyndighetsland medArt113A girOppgittBostedsland`() {
        mockMottatteOpplysninger()
        lagBehandlingsresultat(lovvalgsperiode)
        lovvalgsperiode.bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A
        lovvalgsperiode.tilleggsbestemmelse = Tilleggsbestemmelser_883_2004.FO_883_2004_ART11_4_1


        val land = landvelgerService.hentUtenlandskTrygdemyndighetsland(behandlingID)


        land shouldContainExactly listOf(oppgittbostedsland)
    }

    @Test
    fun `hentUtenlandskTrygdemyndighetsland medArt113AOgAvklartBosted overstyrerOppgittBosted`() {
        mockMottatteOpplysninger()
        lagBehandlingsresultat(lovvalgsperiode)
        lovvalgsperiode.bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A
        lovvalgsperiode.tilleggsbestemmelse = Tilleggsbestemmelser_883_2004.FO_883_2004_ART11_4_1
        every { avklartefaktaService.hentBostedland(any()) } returns Optional.of(avklartBostedsland)


        val land = landvelgerService.hentUtenlandskTrygdemyndighetsland(behandlingID)


        land shouldContainExactly listOf(Land_iso2.valueOf(avklartBostedsland.landkode))
    }

    @Test
    fun `hentUtenlandskTrygdemyndighetsland medArt113AUtenOppgittEllerAvkartBostedsland girTomListe`() {
        mockMottatteOpplysninger()
        lagBehandlingsresultat(lovvalgsperiode)
        lovvalgsperiode.bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A
        lovvalgsperiode.tilleggsbestemmelse = Tilleggsbestemmelser_883_2004.FO_883_2004_ART11_4_1
        søknad.bosted.oppgittAdresse.landkode = null
        every { avklartefaktaService.hentBostedland(any()) } returns Optional.empty()


        val land = landvelgerService.hentUtenlandskTrygdemyndighetsland(behandlingID)


        land shouldBe emptyList()
    }

    @Test
    fun `hentUtenlandskTrygdemyndighetsland medArt13BostedsadresseIkkeNorge`() {
        mockMottatteOpplysninger()
        lagBehandlingsresultat(lovvalgsperiode)
        lovvalgsperiode.bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART13_1A
        every { avklartefaktaService.hentAlleAvklarteArbeidsland(any()) } returns hashSetOf(avklartArbeidsland)
        søknad.soeknadsland.landkoder = søknad.soeknadsland.landkoder + søknadsland.kode


        val land = landvelgerService.hentUtenlandskTrygdemyndighetsland(behandlingID)


        land shouldContainExactlyInAnyOrder listOf(søknadsland, avklartArbeidsland)
    }

    @Test
    fun `hentUtenlandskTrygdemyndighetsland medArt13BostedsadresseNorge girSøknadsland`() {
        mockMottatteOpplysninger()
        lagBehandlingsresultat(lovvalgsperiode)
        lovvalgsperiode.bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART13_1A
        søknad.bosted.oppgittAdresse.landkode = Landkoder.NO.kode
        søknad.soeknadsland.landkoder = søknad.soeknadsland.landkoder + søknadsland.kode


        val land = landvelgerService.hentUtenlandskTrygdemyndighetsland(behandlingID)


        land shouldContainExactly listOf(søknadsland)
    }

    @Test
    fun `hentUtenlandskTrygdemyndighetsland medArt13Videresending`() {
        mockMottatteOpplysninger()
        val behandlingsresultat = Behandlingsresultat.forTest {
            behandling {
                fagsak { status = Saksstatuser.VIDERESENDT }
            }
            id = behandlingID
        }
        søknad.foretakUtland = listOf(lagForetakUtland(Landkoder.FR))
        every { behandlingsresultatService.hentBehandlingsresultat(any()) } returns behandlingsresultat
        every { avklartefaktaService.hentBostedland(any()) } returns Optional.of(Bostedsland(Landkoder.DE))
        søknad.soeknadsland.landkoder = listOf(Landkoder.DE.kode, Landkoder.FR.kode)


        val land = landvelgerService.hentUtenlandskTrygdemyndighetsland(behandlingID)


        land shouldContainExactly listOf(søknadsland)
    }

    @Test
    fun `hentUtenlandskTrygdemyndighetsland artikkel13IngenArbeidssted forventLand`() {
        mockMottatteOpplysninger()
        lagBehandlingsresultat(lovvalgsperiode)
        lovvalgsperiode.bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART13_1A

        søknad.soeknadsland.landkoder = listOf(Landkoder.SE.toString(), Landkoder.DK.toString(), Landkoder.NO.toString())


        val utenlandskeTrygdemyndighetsland = landvelgerService.hentUtenlandskTrygdemyndighetsland(behandlingID)


        utenlandskeTrygdemyndighetsland shouldHaveSize 2
        utenlandskeTrygdemyndighetsland shouldContainExactlyInAnyOrder listOf(Land_iso2.SE, Land_iso2.DK)

        verify { behandlingsresultatService.hentBehandlingsresultat(behandlingID) }
        verify(exactly = 3) { mottatteOpplysningerService.hentMottatteOpplysninger(behandlingID) }
    }

    @Test
    fun `hentUtenlandskTrygdemyndighetsland artikkel13MedArbeidssted forventLand`() {
        mockMottatteOpplysninger()
        lagBehandlingsresultat(lovvalgsperiode)
        lovvalgsperiode.bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART13_1A

        søknad.arbeidPaaLand.fysiskeArbeidssteder = listOf(lagFysiskArbeidssted())
        søknad.foretakUtland = listOf(lagForetakUtland(Landkoder.ES))
        søknad.soeknadsland.landkoder = listOf(Landkoder.SE.toString(), Landkoder.DK.toString(), Landkoder.NO.toString())


        val utenlandskeTrygdemyndighetsland = landvelgerService.hentUtenlandskTrygdemyndighetsland(behandlingID)


        utenlandskeTrygdemyndighetsland shouldHaveSize 2
        utenlandskeTrygdemyndighetsland shouldContainExactlyInAnyOrder listOf(Land_iso2.SE, Land_iso2.DK)

        verify { behandlingsresultatService.hentBehandlingsresultat(behandlingID) }
        verify(exactly = 3) { mottatteOpplysningerService.hentMottatteOpplysninger(behandlingID) }
    }

    @Test
    fun `hentUtenlandskTrygdemyndighetsland artikkel13MedArbeidsstedOgMarginaltArbeid forventLand`() {
        mockMottatteOpplysninger()
        lagBehandlingsresultat(lovvalgsperiode)
        lovvalgsperiode.bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART13_1A

        søknad.arbeidPaaLand.fysiskeArbeidssteder = listOf(lagFysiskArbeidssted())
        søknad.foretakUtland = listOf(lagForetakUtland(Landkoder.ES))
        søknad.soeknadsland.landkoder = listOf(Landkoder.SE.toString(), Landkoder.DK.toString(), Landkoder.NO.toString())

        every { avklartefaktaService.hentLandkoderMedMarginaltArbeid(behandlingID) } returns setOf(Land_iso2.DK, Land_iso2.ES)


        val utenlandskeTrygdemyndighetsland = landvelgerService.hentUtenlandskTrygdemyndighetsland(behandlingID)


        utenlandskeTrygdemyndighetsland shouldHaveSize 2
        utenlandskeTrygdemyndighetsland shouldContainExactlyInAnyOrder listOf(Land_iso2.SE, Land_iso2.ES)

        verify { behandlingsresultatService.hentBehandlingsresultat(behandlingID) }
        verify(exactly = 3) { mottatteOpplysningerService.hentMottatteOpplysninger(behandlingID) }
    }

    @Test
    fun `hentUtenlandskTrygdemyndighetsland artikkel11_5DanmarkValgtAvSaksbehandler forventEttLandDanmark`() {
        lagBehandlingsresultat(lovvalgsperiode)
        lovvalgsperiode.bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A
        lovvalgsperiode.tilleggsbestemmelse = Tilleggsbestemmelser_883_2004.FO_883_2004_ART11_5

        every { avklartefaktaService.hentInformertMyndighet(behandlingID) } returns Optional.of(Land_iso2.DK)


        val utenlandskeTrygdemyndighetsland = landvelgerService.hentUtenlandskTrygdemyndighetsland(behandlingID)


        utenlandskeTrygdemyndighetsland shouldContainExactly listOf(Land_iso2.DK)
    }

    @Test
    fun `hentUtenlandskTrygdemyndighetsland artikkel11_5SaksbehandlerIkkeValgLand forventTomListe`() {
        lagBehandlingsresultat(lovvalgsperiode)
        lovvalgsperiode.bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A
        lovvalgsperiode.tilleggsbestemmelse = Tilleggsbestemmelser_883_2004.FO_883_2004_ART11_5

        every { avklartefaktaService.hentInformertMyndighet(behandlingID) } returns Optional.empty()


        val utenlandskeTrygdemyndighetsland = landvelgerService.hentUtenlandskTrygdemyndighetsland(behandlingID)


        utenlandskeTrygdemyndighetsland shouldHaveSize 0
    }

    private fun lagUtenlandskAdresse(landkode: Landkoder): StrukturertAdresse =
        StrukturertAdresse().apply {
            this.landkode = landkode.toString()
        }

    private fun lagFysiskArbeidssted(): FysiskArbeidssted =
        FysiskArbeidssted(null, lagUtenlandskAdresse(Landkoder.DE))

    private fun lagForetakUtland(landkode: Landkoder): ForetakUtland =
        ForetakUtland().apply {
            adresse = lagUtenlandskAdresse(landkode)
        }

    private fun mockMottatteOpplysninger() {
        val mottatteOpplysninger = mottatteOpplysningerForTest {
            mottatteOpplysningerData = søknad
        }
        mottatteOpplysninger.behandling = this@LandvelgerServiceTest.behandling
        every { mottatteOpplysningerService.hentMottatteOpplysninger(behandlingID) } returns mottatteOpplysninger
    }

    private fun lagBehandlingMedSedDokument(): Behandling = Behandling.forTest {
        fagsak { medBruker(); medGsakSaksnummer() }
        tema = Behandlingstema.ARBEID_FLERE_LAND
        saksopplysning {
            type = SaksopplysningType.SEDOPPL
            sedDokument {
                sedType = SedType.A001
                unntakFraLovvalgslandKode = Landkoder.BE
                lovvalgsperiode(LocalDate.now(), LocalDate.now().plusMonths(1))
            }
        }
    }
}
