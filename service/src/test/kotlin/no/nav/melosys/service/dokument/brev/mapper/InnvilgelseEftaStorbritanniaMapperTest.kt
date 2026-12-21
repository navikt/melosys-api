package no.nav.melosys.service.dokument.brev.mapper

import io.getunleash.FakeUnleash
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import no.nav.melosys.domain.*
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel
import no.nav.melosys.domain.avgift.Penger
import no.nav.melosys.domain.avgift.Trygdeavgiftsperiode
import no.nav.melosys.domain.avgift.forTest
import no.nav.melosys.domain.avgift.skatteforholdForTest
import no.nav.melosys.domain.avklartefakta.AvklartYrkesgruppeType
import no.nav.melosys.domain.brev.InnvilgelseEftaStorbritanniaBrevbestilling
import no.nav.melosys.domain.dokument.felles.Land
import no.nav.melosys.domain.dokument.person.adresse.Bostedsadresse
import no.nav.melosys.domain.dokument.personDokumentForTest
import no.nav.melosys.domain.kodeverk.*
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstema
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstyper
import no.nav.melosys.domain.kodeverk.lovvalgsbestemmelser.Lovvalgbestemmelser_883_2004
import no.nav.melosys.domain.kodeverk.lovvalgsbestemmelser.Lovvalgbestemmelser_konv_efta_storbritannia
import no.nav.melosys.domain.mottatteopplysninger.MottatteOpplysningerData
import no.nav.melosys.domain.mottatteopplysninger.data.Periode
import no.nav.melosys.domain.mottatteopplysninger.data.Soeknadsland
import no.nav.melosys.domain.person.Persondata
import no.nav.melosys.featuretoggle.ToggleName
import no.nav.melosys.integrasjon.dokgen.dto.TrygdeavgiftsgrunnlagVedlegg
import no.nav.melosys.integrasjon.trygdeavgift.dto.MinstebeløpResponse
import no.nav.melosys.service.LandvelgerService
import no.nav.melosys.service.avgift.MinstebeløpService
import no.nav.melosys.service.avgift.TrygdeavgiftMottakerService
import no.nav.melosys.service.avgift.TrygdeavgiftsberegningService
import no.nav.melosys.service.avklartefakta.AvklarteVirksomheterService
import no.nav.melosys.service.avklartefakta.AvklartefaktaService
import no.nav.melosys.service.behandling.VilkaarsresultatService
import no.nav.melosys.service.dokument.brev.BrevDataTestUtils
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.math.BigDecimal
import java.time.LocalDate


@ExtendWith(MockKExtension::class)
internal class InnvilgelseEftaStorbritanniaMapperTest {

    @MockK
    private lateinit var mockDokgenMapperDatahenter: DokgenMapperDatahenter

    @MockK
    private lateinit var mockVilkaarsresultatService: VilkaarsresultatService

    @MockK
    private lateinit var mockVirksomheterService: AvklarteVirksomheterService

    @MockK
    private lateinit var mockAvklartefaktaService: AvklartefaktaService

    @MockK
    private lateinit var mockLandvelgerService: LandvelgerService

    @MockK
    private lateinit var mockTrygdeavgiftMottakerService: TrygdeavgiftMottakerService

    @MockK
    private lateinit var mockTrygdeavgiftsberegningService: TrygdeavgiftsberegningService

    @MockK
    private lateinit var mockMinstebeløpService: MinstebeløpService

    @MockK
    private lateinit var mockTrygdeavgiftsgrunnlagVedleggMapper: TrygdeavgiftsgrunnlagVedleggMapper

    private val fakeUnleash = FakeUnleash().apply {
        enable(ToggleName.MELOSYS_FAKTURERINGSKOMPONENTEN_IKKE_TIDLIGERE_PERIODER)
    }

    private val innvilgelseEftaStorbritanniaMapper by lazy {
        InnvilgelseEftaStorbritanniaMapper(
            mockVilkaarsresultatService,
            mockDokgenMapperDatahenter,
            mockVirksomheterService,
            mockAvklartefaktaService,
            mockLandvelgerService,
            mockTrygdeavgiftMottakerService,
            mockTrygdeavgiftsberegningService,
            mockMinstebeløpService,
            mockTrygdeavgiftsgrunnlagVedleggMapper,
            fakeUnleash,
        )
    }

    @Test
    fun `Innvilgelse efta Storbritannia brevbestilling, arbeid kun norge`() {
        val behandling = lagBehandling { type = Behandlingstyper.FØRSTEGANG }
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns lagBehandlingsresultat(
            Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A,
            behandling
        )
        every {
            mockVilkaarsresultatService.harVilkaar(
                ofType(), listOf(
                    Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP
                )
            )
        } returns true
        every { mockVilkaarsresultatService.finnVilkaarsresultat(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns null
        every { mockVilkaarsresultatService.oppfyllerVilkaar(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns true

        every { mockVirksomheterService.hentAlleNorskeVirksomheter(ofType()) } returns listOf(BrevDataTestUtils.lagNorskVirksomhet())
        every { mockVirksomheterService.hentUtenlandskeVirksomheter(ofType()) } returns listOf(BrevDataTestUtils.lagUtenlandskVirksomhet())
        every { mockLandvelgerService.hentBostedsland(ofType()) } returns Bostedsland("NO")

        val brevbestilling =
            InnvilgelseEftaStorbritanniaBrevbestilling.Builder()
                .medBehandling(behandling)
                .medPersonDokument(personDokumentForTest { sammensattNavn = "Hei Test" })
                .medPersonMottaker(personDokumentForTest {
                    sammensattNavn = "Hei Test"
                    bostedsadresse = Bostedsadresse(land = Land.av("NOR"))
                })
                .build()

        innvilgelseEftaStorbritanniaMapper.mapInnvilgelseEftaStorbritannia(brevbestilling).run {
            navnVirksomheter.shouldBe(listOf("Bedrift AS", "Bedrift Utenlandsk AS"))
            behandlingstype.shouldBe(Behandlingstyper.FØRSTEGANG)
            erArtikkel11_3_a_eller_13_3_a_arbeid_norge?.shouldBeTrue()
            erArtikkel13_3_a_eller_13_4?.shouldBeFalse()
            erArtikkel14_1_eller_14_2?.shouldBeFalse()
            erArtikkel16_1_eller_16_3?.shouldBeFalse()
            erArtikkel18_1?.shouldBeFalse()
            bosted.shouldBe("Norge")
            lovvalgsbestemmelse.shouldBe(Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A.name)
        }
    }

    @Test
    fun `Innvilgelse efta Storbritannia brevbestilling`() {
        val behandling = lagBehandling { type = Behandlingstyper.FØRSTEGANG }
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns lagBehandlingsresultat(
            Lovvalgbestemmelser_konv_efta_storbritannia.KONV_EFTA_STORBRITANNIA_ART18_1,
            behandling
        )
        every {
            mockVilkaarsresultatService.harVilkaar(
                ofType(), listOf(
                    Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP
                )
            )
        } returns true
        every { mockVilkaarsresultatService.finnVilkaarsresultat(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns null
        every { mockVilkaarsresultatService.oppfyllerVilkaar(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns true

        every { mockVirksomheterService.hentAlleNorskeVirksomheter(ofType()) } returns listOf(BrevDataTestUtils.lagNorskVirksomhet())
        every { mockVirksomheterService.hentUtenlandskeVirksomheter(ofType()) } returns listOf(BrevDataTestUtils.lagUtenlandskVirksomhet())
        every { mockLandvelgerService.hentBostedsland(ofType()) } returns Bostedsland("GB")

        val brevbestilling =
            InnvilgelseEftaStorbritanniaBrevbestilling.Builder()
                .medBehandling(behandling)
                .medPersonDokument(personDokumentForTest { sammensattNavn = "Hei Test" })
                .medPersonMottaker(personDokumentForTest {
                    sammensattNavn = "Hei Test"
                    bostedsadresse = Bostedsadresse(land = Land.av("GBR"))
                })
                .build()

        innvilgelseEftaStorbritanniaMapper.mapInnvilgelseEftaStorbritannia(brevbestilling).run {
            navnVirksomheter.shouldBe(listOf("Bedrift AS", "Bedrift Utenlandsk AS"))
            behandlingstype.shouldBe(Behandlingstyper.FØRSTEGANG)
            erArtikkel13_3_a_eller_13_4?.shouldBeFalse()
            erArtikkel14_1_eller_14_2?.shouldBeFalse()
            erArtikkel16_1_eller_16_3?.shouldBeFalse()
            erArtikkel18_1?.shouldBeTrue()
            bosted.shouldBe("Storbritannia")
            lovvalgsbestemmelse.shouldBe(Lovvalgbestemmelser_konv_efta_storbritannia.KONV_EFTA_STORBRITANNIA_ART18_1.name)
        }
    }

    @Test
    fun `Innvilgelse efta Storbritannia brevbestilling - flere arbeidsland med Artikkel 11_3_a`() {
        every { mockVilkaarsresultatService.harVilkaar(ofType(), listOf(Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP)) } returns true
        every { mockVilkaarsresultatService.finnVilkaarsresultat(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns null
        every { mockVilkaarsresultatService.oppfyllerVilkaar(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns true
        every { mockVirksomheterService.hentAlleNorskeVirksomheter(ofType()) } returns listOf(BrevDataTestUtils.lagNorskVirksomhet())
        every { mockVirksomheterService.hentUtenlandskeVirksomheter(ofType()) } returns listOf(BrevDataTestUtils.lagUtenlandskVirksomhet())
        every { mockLandvelgerService.hentBostedsland(ofType()) } returns Bostedsland("SE")

        val behandling = lagBehandling { type = Behandlingstyper.FØRSTEGANG }
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns lagBehandlingsresultat(
            Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A,
            behandling
        )

        val brevbestilling = InnvilgelseEftaStorbritanniaBrevbestilling.Builder()
            .medBehandling(behandling)
            .medPersonDokument(personDokumentForTest { sammensattNavn = "Test Person" })
            .medPersonMottaker(personDokumentForTest {
                sammensattNavn = "Test Person"
                bostedsadresse = Bostedsadresse(land = Land.av("SWE"))
            })
            .build()

        innvilgelseEftaStorbritanniaMapper.mapInnvilgelseEftaStorbritannia(brevbestilling).run {
            erArtikkel11_3_a_og_flereArbeidsland!!.shouldBeTrue()
            sedAvsenderland shouldBe "Sverige"
        }
    }

    @Test
    fun `Innvilgelse efta Storbritannia brevbestilling - ett arbeidsland med Artikkel 11_3_a`() {
        every { mockVilkaarsresultatService.harVilkaar(ofType(), listOf(Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP)) } returns true
        every { mockVilkaarsresultatService.finnVilkaarsresultat(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns null
        every { mockVilkaarsresultatService.oppfyllerVilkaar(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns true
        every { mockVirksomheterService.hentAlleNorskeVirksomheter(ofType()) } returns listOf(BrevDataTestUtils.lagNorskVirksomhet())
        every { mockVirksomheterService.hentUtenlandskeVirksomheter(ofType()) } returns listOf(BrevDataTestUtils.lagUtenlandskVirksomhet())
        every { mockLandvelgerService.hentBostedsland(ofType()) } returns Bostedsland("SE")

        val behandling = lagBehandling {
            type = Behandlingstyper.FØRSTEGANG
            landkoder = listOf(Landkoder.SE.kode)
        }
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns lagBehandlingsresultat(
            Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A,
            behandling
        )

        val brevbestilling = InnvilgelseEftaStorbritanniaBrevbestilling.Builder()
            .medBehandling(behandling)
            .medPersonDokument(personDokumentForTest { sammensattNavn = "Test Person" })
            .medPersonMottaker(personDokumentForTest {
                sammensattNavn = "Test Person"
                bostedsadresse = Bostedsadresse(land = Land.av("SWE"))
            })
            .build()

        innvilgelseEftaStorbritanniaMapper.mapInnvilgelseEftaStorbritannia(brevbestilling).run {
            erArtikkel11_3_a_og_flereArbeidsland!!.shouldBeFalse()
            sedAvsenderland shouldBe "Sverige"
        }
    }

    @Test
    fun `Innvilgelse efta Storbritannia brevbestilling - uten SED dokument`() {
        every { mockVilkaarsresultatService.harVilkaar(ofType(), listOf(Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP)) } returns true
        every { mockVilkaarsresultatService.finnVilkaarsresultat(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns null
        every { mockVilkaarsresultatService.oppfyllerVilkaar(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns true
        every { mockVirksomheterService.hentAlleNorskeVirksomheter(ofType()) } returns listOf(BrevDataTestUtils.lagNorskVirksomhet())
        every { mockVirksomheterService.hentUtenlandskeVirksomheter(ofType()) } returns listOf(BrevDataTestUtils.lagUtenlandskVirksomhet())
        every { mockLandvelgerService.hentBostedsland(ofType()) } returns Bostedsland("SE")

        val behandling = lagBehandling {
            type = Behandlingstyper.FØRSTEGANG
            inkluderSed = false
            landkoder = listOf(Landkoder.SE.kode)
        }
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns lagBehandlingsresultat(
            Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A,
            behandling
        )

        val brevbestilling = InnvilgelseEftaStorbritanniaBrevbestilling.Builder()
            .medBehandling(behandling)
            .medPersonDokument(personDokumentForTest { sammensattNavn = "Test Person" })
            .medPersonMottaker(personDokumentForTest {
                sammensattNavn = "Test Person"
                bostedsadresse = Bostedsadresse(land = Land.av("SWE"))
            })
            .build()

        innvilgelseEftaStorbritanniaMapper.mapInnvilgelseEftaStorbritannia(brevbestilling).run {
            erArtikkel11_3_a_og_flereArbeidsland!!.shouldBeFalse()
            sedAvsenderland shouldBe null
        }
    }

    @Test
    fun `Innvilgelse efta Storbritannia brevbestilling - er11_3_a_eller_13_a_arbeid_norge med arbeid i Norge og Norge utpekt`() {
        every { mockVilkaarsresultatService.harVilkaar(ofType(), listOf(Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP)) } returns true
        every { mockVilkaarsresultatService.finnVilkaarsresultat(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns null
        every { mockVilkaarsresultatService.oppfyllerVilkaar(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns true
        every { mockVirksomheterService.hentAlleNorskeVirksomheter(ofType()) } returns listOf(BrevDataTestUtils.lagNorskVirksomhet())
        every { mockVirksomheterService.hentUtenlandskeVirksomheter(ofType()) } returns listOf(BrevDataTestUtils.lagUtenlandskVirksomhet())
        every { mockLandvelgerService.hentBostedsland(ofType()) } returns Bostedsland("NO")

        val behandling = lagBehandling {
            landkoder = listOf(Landkoder.NO.kode)
            tema = Behandlingstema.BESLUTNING_LOVVALG_NORGE
            type = Behandlingstyper.FØRSTEGANG
        }
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns lagBehandlingsresultat(
            Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A,
            behandling
        )

        val brevbestilling = InnvilgelseEftaStorbritanniaBrevbestilling.Builder()
            .medBehandling(behandling)
            .medPersonDokument(personDokumentForTest { sammensattNavn = "Test Person" })
            .medPersonMottaker(personDokumentForTest {
                sammensattNavn = "Test Person"
                bostedsadresse = Bostedsadresse(land = Land.av("NOR"))
            })
            .build()

        innvilgelseEftaStorbritanniaMapper.mapInnvilgelseEftaStorbritannia(brevbestilling).run {
            erArtikkel11_3_a_eller_13_3_a_arbeid_norge!!.shouldBeTrue()
            erArtikkel11_3_a_og_flereArbeidsland!!.shouldBeFalse()
            bosted shouldBe "Norge"
        }
    }

    @Test
    fun `Innvilgelse efta Storbritannia brevbestilling, arbeid kun norge - Nye opplysninger som nyVurderingBakgrunn`() {
        val behandling = lagBehandling {
            type = Behandlingstyper.NY_VURDERING
            sakstype = Sakstyper.EU_EOS
        }

        every {
            mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType())
        } returns lagBehandlingsresultat(Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A, behandling, nyVurderingBakgrunn = "NYE_OPPLYSNINGER")
        every {
            mockVilkaarsresultatService.harVilkaar(
                ofType(), listOf(
                    Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP
                )
            )
        } returns true
        every { mockVilkaarsresultatService.finnVilkaarsresultat(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns null
        every { mockVilkaarsresultatService.oppfyllerVilkaar(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns true

        every { mockVirksomheterService.hentAlleNorskeVirksomheter(ofType()) } returns listOf(BrevDataTestUtils.lagNorskVirksomhet())
        every { mockVirksomheterService.hentUtenlandskeVirksomheter(ofType()) } returns listOf(BrevDataTestUtils.lagUtenlandskVirksomhet())
        every { mockLandvelgerService.hentBostedsland(ofType()) } returns Bostedsland("NO")

        val brevbestilling =
            InnvilgelseEftaStorbritanniaBrevbestilling.Builder()
                .medBehandling(behandling)
                .medPersonDokument(personDokumentForTest { sammensattNavn = "Hei Test" })
                .medPersonMottaker(personDokumentForTest {
                    sammensattNavn = "Hei Test"
                    bostedsadresse = Bostedsadresse(land = Land.av("NOR"))
                })
                .build()

        innvilgelseEftaStorbritanniaMapper.mapInnvilgelseEftaStorbritannia(brevbestilling).run {
            behandlingstype.shouldBe(Behandlingstyper.NY_VURDERING)
            erArtikkel11_3_a_eller_13_3_a_arbeid_norge?.shouldBeTrue()
            nyVurderingBakgrunn.shouldBe("NYE_OPPLYSNINGER")
        }
    }

    @Test
    fun `navnVirksomheter inneholder ikke duplikater ved samme virksomhet som selvstendig og arbeidstaker`() {
        val behandling = lagBehandling { type = Behandlingstyper.FØRSTEGANG }
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns lagBehandlingsresultat(
            Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A,
            behandling
        )
        every { mockVilkaarsresultatService.finnVilkaarsresultat(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns null
        every { mockVilkaarsresultatService.oppfyllerVilkaar(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns true
        every { mockLandvelgerService.hentBostedsland(ofType()) } returns Bostedsland("NO")

        val duplikatVirksomhet = BrevDataTestUtils.lagUtenlandskVirksomhet()
        every { mockVirksomheterService.hentAlleNorskeVirksomheter(ofType()) } returns listOf(BrevDataTestUtils.lagNorskVirksomhet())
        every { mockVirksomheterService.hentUtenlandskeVirksomheter(ofType()) } returns listOf(duplikatVirksomhet, duplikatVirksomhet)

        val brevbestilling =
            InnvilgelseEftaStorbritanniaBrevbestilling.Builder()
                .medBehandling(behandling)
                .medPersonDokument(personDokumentForTest { sammensattNavn = "Hei Test" })
                .medPersonMottaker(personDokumentForTest {
                    sammensattNavn = "Hei Test"
                    bostedsadresse = Bostedsadresse(land = Land.av("NOR"))
                })
                .build()

        innvilgelseEftaStorbritanniaMapper.mapInnvilgelseEftaStorbritannia(brevbestilling).run {
            navnVirksomheter.shouldBe(listOf("Bedrift AS", "Bedrift Utenlandsk AS"))
        }
    }

    @Test
    fun `ARBEID_KUN_NORGE med trygdeavgift mapper første år, andre år, minstebeløp, grunnlag og alderssats`() {
        val iÅr = LocalDate.now().year
        val behandling = lagBehandling {
            type = Behandlingstyper.FØRSTEGANG
            tema = Behandlingstema.ARBEID_KUN_NORGE
            sakstype = Sakstyper.EU_EOS
            sakstema = Sakstemaer.MEDLEMSKAP_LOVVALG
            inkluderSed = false
            landkoder = listOf(Landkoder.NO.kode)
        }
        val resultat = Behandlingsresultat.forTest {
            id = 1L
            this.behandling = behandling
            avklartefakta {
                fakta = AvklartYrkesgruppeType.ORDINAER.name
                type = Avklartefaktatyper.YRKESGRUPPE
            }
            lovvalgsperiode {
                fom = LocalDate.of(iÅr, 1, 1)
                tom = LocalDate.of(iÅr + 1, 12, 31)
                lovvalgsland = Land_iso2.NO
                bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                dekning = Trygdedekninger.FULL_DEKNING_EOSFO
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.of(iÅr, 1, 1)
                    periodeTil = LocalDate.of(iÅr, 12, 31)
                    trygdesats = null
                    trygdeavgiftsbeløpMd = BigDecimal.ZERO
                    beregningsregel = Avgiftsberegningsregel.MINSTEBELØP
                    grunnlagInntekstperiode {
                        type = Inntektskildetype.ARBEIDSINNTEKT
                        avgiftspliktigMndInntekt = Penger(5000.0)
                    }
                    grunnlagSkatteforholdTilNorge { skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG }
                }
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.of(iÅr + 1, 1, 1)
                    periodeTil = LocalDate.of(iÅr + 1, 12, 31)
                    trygdesats = BigDecimal("7.6")
                    trygdeavgiftsbeløpMd = BigDecimal(3800)
                    beregningsregel = Avgiftsberegningsregel.ORDINÆR
                    grunnlagInntekstperiode {
                        type = Inntektskildetype.ARBEIDSINNTEKT
                        avgiftspliktigMndInntekt = Penger(50000.0)
                    }
                    grunnlagSkatteforholdTilNorge { skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG }
                }
            }
        }
        val vedlegg = TrygdeavgiftsgrunnlagVedlegg(emptyList(), emptyList(), null)
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns resultat
        every { mockDokgenMapperDatahenter.hentPersondata(behandling) } returns personDokumentForTest {
            fødselsdato = LocalDate.of(iÅr - 70, 1, 1)
        }
        every { mockVilkaarsresultatService.finnVilkaarsresultat(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns null
        every { mockVilkaarsresultatService.oppfyllerVilkaar(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns false
        every { mockVirksomheterService.hentAlleNorskeVirksomheter(ofType()) } returns listOf(BrevDataTestUtils.lagNorskVirksomhet())
        every { mockVirksomheterService.hentUtenlandskeVirksomheter(ofType()) } returns emptyList()
        every { mockLandvelgerService.hentBostedsland(ofType()) } returns Bostedsland("NO")
        every { mockTrygdeavgiftMottakerService.getTrygdeavgiftMottaker(resultat.trygdeavgiftsperioder.toList()) } returns Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
        every { mockMinstebeløpService.hentMinstebeløp(iÅr) } returns MinstebeløpResponse(iÅr, BigDecimal(99650))
        every {
            mockTrygdeavgiftsgrunnlagVedleggMapper.mapNårAvgiftBetalesTilNav(resultat.trygdeavgiftsperioder, Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV)
        } returns vedlegg

        val brevbestilling = InnvilgelseEftaStorbritanniaBrevbestilling.Builder()
            .medBehandling(behandling)
            .medPersonDokument(personDokumentForTest { sammensattNavn = "Hei Test" })
            .medPersonMottaker(personDokumentForTest {
                sammensattNavn = "Hei Test"
                bostedsadresse = Bostedsadresse(land = Land.av("NOR"))
            })
            .build()

        innvilgelseEftaStorbritanniaMapper.mapInnvilgelseEftaStorbritannia(brevbestilling).run {
            trygdeavgiftMottaker shouldBe Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
            harLavSatsPgaAlder.shouldBeTrue()
            minstebelopVerdi shouldBe BigDecimal(99650)
            minstebelopAar shouldBe iÅr
            trygdeavgiftsgrunnlag shouldBe vedlegg
            trygdeavgiftFørsteÅr.shouldNotBeNull().run {
                år shouldBe iÅr
                beregningsregelForVisning shouldBe Avgiftsberegningsregel.MINSTEBELØP
            }
            trygdeavgiftAndreÅr.shouldNotBeNull().run {
                år shouldBe iÅr + 1
                beregningsregelForVisning shouldBe Avgiftsberegningsregel.ORDINÆR
            }
        }
    }

    @Test
    fun `ARBEID_KUN_NORGE skattepliktig uten inntektsgrunnlag gir mottaker SKATT og ingen perioder i tabell`() {
        val iÅr = LocalDate.now().year
        val behandling = lagBehandling {
            type = Behandlingstyper.FØRSTEGANG
            tema = Behandlingstema.ARBEID_KUN_NORGE
            sakstype = Sakstyper.EU_EOS
            sakstema = Sakstemaer.MEDLEMSKAP_LOVVALG
            inkluderSed = false
            landkoder = listOf(Landkoder.NO.kode)
        }
        val resultat = Behandlingsresultat.forTest {
            id = 1L
            this.behandling = behandling
            avklartefakta {
                fakta = AvklartYrkesgruppeType.ORDINAER.name
                type = Avklartefaktatyper.YRKESGRUPPE
            }
            lovvalgsperiode {
                fom = LocalDate.of(iÅr, 1, 1)
                tom = LocalDate.of(iÅr, 12, 31)
                lovvalgsland = Land_iso2.NO
                bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                dekning = Trygdedekninger.FULL_DEKNING_EOSFO
            }
        }.apply {
            val lovvalgsperiode = hentLovvalgsperiode()
            lovvalgsperiode.addTrygdeavgiftsperiode(
                Trygdeavgiftsperiode(
                    periodeFra = LocalDate.of(iÅr, 1, 1),
                    periodeTil = LocalDate.of(iÅr, 12, 31),
                    trygdeavgiftsbeløpMd = Penger(BigDecimal.ZERO),
                    trygdesats = BigDecimal.ZERO,
                    grunnlagInntekstperiode = null,
                    grunnlagLovvalgsPeriode = lovvalgsperiode,
                    grunnlagSkatteforholdTilNorge = skatteforholdForTest {
                        fomDato = LocalDate.of(iÅr, 1, 1)
                        tomDato = LocalDate.of(iÅr, 12, 31)
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    },
                )
            )
        }
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns resultat
        every { mockVilkaarsresultatService.finnVilkaarsresultat(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns null
        every { mockVilkaarsresultatService.oppfyllerVilkaar(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns false
        every { mockVirksomheterService.hentAlleNorskeVirksomheter(ofType()) } returns listOf(BrevDataTestUtils.lagNorskVirksomhet())
        every { mockVirksomheterService.hentUtenlandskeVirksomheter(ofType()) } returns emptyList()
        every { mockLandvelgerService.hentBostedsland(ofType()) } returns Bostedsland("NO")
        every { mockTrygdeavgiftMottakerService.getTrygdeavgiftMottaker(resultat.trygdeavgiftsperioder.toList()) } returns Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_SKATT

        val brevbestilling = InnvilgelseEftaStorbritanniaBrevbestilling.Builder()
            .medBehandling(behandling)
            .medPersonDokument(personDokumentForTest { sammensattNavn = "Hei Test" })
            .medPersonMottaker(personDokumentForTest {
                sammensattNavn = "Hei Test"
                bostedsadresse = Bostedsadresse(land = Land.av("NOR"))
            })
            .build()

        innvilgelseEftaStorbritanniaMapper.mapInnvilgelseEftaStorbritannia(brevbestilling).run {
            trygdeavgiftMottaker shouldBe Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_SKATT
            harLavSatsPgaAlder.shouldBeFalse()
            trygdeavgiftFørsteÅr.shouldBeNull()
            trygdeavgiftAndreÅr.shouldBeNull()
            trygdeavgiftsgrunnlag.shouldBeNull()
        }
    }

    @Test
    fun `ARBEID_KUN_NORGE uten trygdeavgiftsperioder og kun foregående år setter flagg for tidligere år`() {
        val forrigeÅr = LocalDate.now().year - 1
        val behandling = lagBehandling {
            type = Behandlingstyper.FØRSTEGANG
            tema = Behandlingstema.ARBEID_KUN_NORGE
            sakstype = Sakstyper.EU_EOS
            sakstema = Sakstemaer.MEDLEMSKAP_LOVVALG
            inkluderSed = false
            landkoder = listOf(Landkoder.NO.kode)
        }
        val resultat = Behandlingsresultat.forTest {
            id = 1L
            this.behandling = behandling
            avklartefakta {
                fakta = AvklartYrkesgruppeType.ORDINAER.name
                type = Avklartefaktatyper.YRKESGRUPPE
            }
            lovvalgsperiode {
                fom = LocalDate.of(forrigeÅr, 1, 1)
                tom = LocalDate.of(forrigeÅr, 12, 31)
                lovvalgsland = Land_iso2.NO
                bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                dekning = Trygdedekninger.FULL_DEKNING_EOSFO
            }
        }
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns resultat
        every { mockVilkaarsresultatService.finnVilkaarsresultat(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns null
        every { mockVilkaarsresultatService.oppfyllerVilkaar(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns false
        every { mockVirksomheterService.hentAlleNorskeVirksomheter(ofType()) } returns listOf(BrevDataTestUtils.lagNorskVirksomhet())
        every { mockVirksomheterService.hentUtenlandskeVirksomheter(ofType()) } returns emptyList()
        every { mockLandvelgerService.hentBostedsland(ofType()) } returns Bostedsland("NO")

        val brevbestilling = InnvilgelseEftaStorbritanniaBrevbestilling.Builder()
            .medBehandling(behandling)
            .medPersonDokument(personDokumentForTest { sammensattNavn = "Hei Test" })
            .medPersonMottaker(personDokumentForTest {
                sammensattNavn = "Hei Test"
                bostedsadresse = Bostedsadresse(land = Land.av("NOR"))
            })
            .build()

        innvilgelseEftaStorbritanniaMapper.mapInnvilgelseEftaStorbritannia(brevbestilling).run {
            trygdeavgiftMottaker.shouldBeNull()
            harMedlemskapsperioderIForegåendeÅr.shouldBeTrue()
            harKunMedlemskapsperioderIForegåendeÅr.shouldBeTrue()
            trygdeavgiftFørsteÅr.shouldBeNull()
            trygdeavgiftsgrunnlag.shouldBeNull()
        }
    }

    @Test
    fun `ARBEID_KUN_NORGE med kun perioder i foregående år nullstiller trygdeavgiftMottaker selv om perioder finnes`() {
        val forrigeÅr = LocalDate.now().year - 1
        val behandling = lagBehandling {
            type = Behandlingstyper.FØRSTEGANG
            tema = Behandlingstema.ARBEID_KUN_NORGE
            sakstype = Sakstyper.EU_EOS
            sakstema = Sakstemaer.MEDLEMSKAP_LOVVALG
            inkluderSed = false
            landkoder = listOf(Landkoder.NO.kode)
        }
        val resultat = Behandlingsresultat.forTest {
            id = 1L
            this.behandling = behandling
            avklartefakta {
                fakta = AvklartYrkesgruppeType.ORDINAER.name
                type = Avklartefaktatyper.YRKESGRUPPE
            }
            lovvalgsperiode {
                fom = LocalDate.of(forrigeÅr, 1, 1)
                tom = LocalDate.of(forrigeÅr, 12, 31)
                lovvalgsland = Land_iso2.NO
                bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                dekning = Trygdedekninger.FULL_DEKNING_EOSFO
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.of(forrigeÅr, 1, 1)
                    periodeTil = LocalDate.of(forrigeÅr, 12, 31)
                    trygdesats = BigDecimal("7.6")
                    trygdeavgiftsbeløpMd = BigDecimal(3800)
                    beregningsregel = Avgiftsberegningsregel.ORDINÆR
                    grunnlagInntekstperiode {
                        type = Inntektskildetype.ARBEIDSINNTEKT
                        avgiftspliktigMndInntekt = Penger(50000.0)
                    }
                    grunnlagSkatteforholdTilNorge { skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG }
                }
            }
        }
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns resultat
        every { mockVilkaarsresultatService.finnVilkaarsresultat(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns null
        every { mockVilkaarsresultatService.oppfyllerVilkaar(ofType(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP) } returns false
        every { mockVirksomheterService.hentAlleNorskeVirksomheter(ofType()) } returns listOf(BrevDataTestUtils.lagNorskVirksomhet())
        every { mockVirksomheterService.hentUtenlandskeVirksomheter(ofType()) } returns emptyList()
        every { mockLandvelgerService.hentBostedsland(ofType()) } returns Bostedsland("NO")

        val brevbestilling = InnvilgelseEftaStorbritanniaBrevbestilling.Builder()
            .medBehandling(behandling)
            .medPersonDokument(personDokumentForTest { sammensattNavn = "Hei Test" })
            .medPersonMottaker(personDokumentForTest {
                sammensattNavn = "Hei Test"
                bostedsadresse = Bostedsadresse(land = Land.av("NOR"))
            })
            .build()

        innvilgelseEftaStorbritanniaMapper.mapInnvilgelseEftaStorbritannia(brevbestilling).run {
            harKunMedlemskapsperioderIForegåendeÅr.shouldBeTrue()
            trygdeavgiftMottaker.shouldBeNull()
            trygdeavgiftFørsteÅr.shouldBeNull()
            trygdeavgiftsgrunnlag.shouldBeNull()
        }
    }

    @MelosysTestDsl
    private class BehandlingBuilder {
        var landkoder: List<String> = listOf(Landkoder.SE.kode, Landkoder.FR.kode)
        var inkluderSed: Boolean = true
        var tema: Behandlingstema = Behandlingstema.YRKESAKTIV
        var type: Behandlingstyper = Behandlingstyper.FØRSTEGANG
        var sakstype: Sakstyper = Sakstyper.FTRL
        var sakstema: Sakstemaer = Sakstemaer.MEDLEMSKAP_LOVVALG

        fun build(): Behandling {
            val builder = this
            return Behandling.forTest {
                id = 1L
                fagsak {
                    type = builder.sakstype
                    tema = builder.sakstema
                }
                type = builder.type
                tema = builder.tema
                mottatteOpplysninger {
                    mottatteOpplysningerData = MottatteOpplysningerData().apply {
                        soeknadsland = Soeknadsland(builder.landkoder, false)
                        periode = Periode(LocalDate.of(2020, 1, 1), LocalDate.of(2021, 1, 1))
                    }
                }
                if (builder.inkluderSed) {
                    saksopplysning {
                        type = SaksopplysningType.SEDOPPL
                        sedDokument { avsenderLandkode = Landkoder.SE }
                    }
                }
            }
        }
    }

    private fun lagBehandling(init: BehandlingBuilder.() -> Unit = {}): Behandling =
        BehandlingBuilder().apply(init).build()

    private fun lagBehandlingsresultat(
        lovvalgsbestemmelse: LovvalgBestemmelse,
        behandling: Behandling? = null,
        nyVurderingBakgrunn: String? = null
    ): Behandlingsresultat = Behandlingsresultat.forTest {
        id = 1L
        this.behandling = behandling ?: lagBehandling()
        this.nyVurderingBakgrunn = nyVurderingBakgrunn
        avklartefakta {
            fakta = AvklartYrkesgruppeType.ORDINAER.name
            type = Avklartefaktatyper.YRKESGRUPPE
        }
        lovvalgsperiode {
            fom = LocalDate.of(2020, 1, 1)
            tom = LocalDate.of(2021, 2, 1)
            lovvalgsland = Land_iso2.NO
            bestemmelse = lovvalgsbestemmelse
        }
    }
}
