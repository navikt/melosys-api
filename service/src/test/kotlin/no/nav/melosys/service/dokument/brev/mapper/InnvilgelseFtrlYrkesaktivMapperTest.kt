package no.nav.melosys.service.dokument.brev.mapper

import io.getunleash.FakeUnleash
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.*
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import no.nav.melosys.domain.*
import no.nav.melosys.domain.avgift.*
import no.nav.melosys.domain.avklartefakta.AvklartVirksomhet
import no.nav.melosys.domain.brev.InnvilgelseFtrlYrkesaktivFrivilligBrevbestilling
import no.nav.melosys.domain.kodeverk.*
import no.nav.melosys.domain.kodeverk.Vertslandsavtale_bestemmelser.TILLEGGSAVTALE_NATO
import no.nav.melosys.domain.kodeverk.begrunnelser.folketrygdloven.Ftrl_2_7_begrunnelser
import no.nav.melosys.domain.kodeverk.begrunnelser.folketrygdloven.Ftrl_2_8_naer_tilknytning_norge_begrunnelser
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstyper
import no.nav.melosys.domain.kodeverk.yrker.Yrkesaktivitetstyper
import no.nav.melosys.domain.mottatteopplysninger.data.Soeknadsland
import no.nav.melosys.domain.mottatteopplysninger.soeknad
import no.nav.melosys.integrasjon.dokgen.dto.InnvilgelseFtrlYrkesaktivFrivillig
import no.nav.melosys.integrasjon.dokgen.dto.felles.SaksinfoBruker
import no.nav.melosys.integrasjon.trygdeavgift.dto.MinstebeløpResponse
import no.nav.melosys.service.avgift.MinstebeløpService
import no.nav.melosys.service.avgift.SkattepliktigTrygdeavgiftsperiodeSplitter
import no.nav.melosys.service.avgift.TrygdeavgiftMottakerService
import no.nav.melosys.service.avgift.TrygdeavgiftsberegningService
import no.nav.melosys.service.avklartefakta.AvklartUkjentSluttdatoMedlemskapsperiodeService
import no.nav.melosys.service.avklartefakta.AvklarteVirksomheterService
import no.nav.melosys.service.behandling.BehandlingsresultatService
import no.nav.melosys.service.dokument.DokgenTestData
import no.nav.melosys.service.dokument.brev.BrevDataTestUtils
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@ExtendWith(MockKExtension::class)
internal class InnvilgelseFtrlYrkesaktivMapperTest {

    @MockK
    private lateinit var mockAvklarteVirksomheterService: AvklarteVirksomheterService

    @MockK
    private lateinit var mockAvklartUkjentSluttdatoMedlemskapsperiodeService: AvklartUkjentSluttdatoMedlemskapsperiodeService

    @MockK
    private lateinit var mockDokgenMapperDatahenter: DokgenMapperDatahenter

    @MockK
    private lateinit var mockBehandlingsresultatService: BehandlingsresultatService

    @MockK
    private lateinit var trygdeavgiftsberegningService: TrygdeavgiftsberegningService

    @MockK
    private lateinit var minstebeløpService: MinstebeløpService

    private lateinit var trygdeavgiftMottakerService: TrygdeavgiftMottakerService

    private lateinit var innvilgelseFtrlMapper: InnvilgelseFtrlMapper

    private val unleash = FakeUnleash()

    @BeforeEach
    fun setup() {
        unleash.resetAll()
        every { minstebeløpService.finnMinstebeløp(any()) } returns MinstebeløpResponse(2024, BigDecimal(7000))
        every { minstebeløpService.hentMinstebeløp(any()) } returns MinstebeløpResponse(2024, BigDecimal(7000))
        trygdeavgiftMottakerService = TrygdeavgiftMottakerService(mockBehandlingsresultatService)
        innvilgelseFtrlMapper = InnvilgelseFtrlMapper(
            mockAvklarteVirksomheterService,
            mockAvklartUkjentSluttdatoMedlemskapsperiodeService,
            mockDokgenMapperDatahenter,
            trygdeavgiftMottakerService,
            trygdeavgiftsberegningService,
            minstebeløpService,
            TrygdeavgiftsgrunnlagVedleggMapper(unleash),
            unleash
        )
    }

    @Test
    fun mapYrkesaktivFrivillig_InnvilgetKunNorskInntektInnvilget_populererFelter() {
        mockHappyCase(Case.paragraf_2_8)

        innvilgelseFtrlMapper.mapYrkesaktivFrivillig(lagBrevbestilling()).shouldNotBeNull()
            .apply {
                behandlingstype.shouldBe(Behandlingstyper.FØRSTEGANG)
                nyVurderingBakgrunn.shouldBe("NYE_OPPLYSNINGER")
                saksbehandlerNavn.shouldBe(SAKSBEHANDLER_NAVN)
                saksinfo.shouldBeInstanceOf<SaksinfoBruker>().apply {
                    fnr.shouldBe(DokgenTestData.FNR_BRUKER)
                    saksnummer().shouldBe(SAKSNUMMER)
                    navnBruker().shouldBe(DokgenTestData.SAMMENSATT_NAVN_BRUKER)
                }
                dagensDato.truncatedTo(ChronoUnit.DAYS).shouldBe(Instant.now().truncatedTo(ChronoUnit.DAYS))
                mottaker.apply {
                    adresselinjer().shouldNotBeEmpty()
                    postnr().shouldBe(DokgenTestData.POSTNR_BRUKER)
                    poststed().shouldBe(DokgenTestData.POSTSTED_BRUKER)
                }

                datoMottatt.shouldBe(LocalDate.EPOCH)
                innledningFritekst.shouldBeNull()
                begrunnelseFritekst.shouldBe(BEGRUNNELSE_FRITEKST)
                trygdeavgiftFritekst.shouldBe(TRYGDEAVGIFT_FRITEKST)
                avgiftsperioderIBrevet.shouldHaveSize(2)
                medlemskapsperioder.shouldHaveSize(1).first().apply {
                    innvilgelsesResultat.shouldBe(InnvilgelsesResultat.INNVILGET)
                }
                bestemmelse.shouldBe(Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8)
                avslåttMedlemskapsperiodeFørMottaksdatoHelsedel.shouldBe(false)
                avslåttMedlemskapsperiodeFørMottaksdatoFullDekning.shouldBe(false)
                skatteplikttype.shouldBe(Skatteplikttype.SKATTEPLIKTIG)
                begrunnelse.shouldBe(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN)
                begrunnelseAnnenGrunnFritekst.shouldBe("<p>Vilkårresultat begrunnelse fritekst</p>")
                arbeidsgivere.shouldHaveSize(1).first().shouldBe(ARBEIDSGIVER_NAVN)
                flereLandUkjentHvilke.shouldBeFalse()
                land.shouldContainOnly(Landkoder.AT.beskrivelse)
                trygdeavtaleLand.shouldBeEmpty()
                ukjentSluttdatoMedlemskapsperiode.shouldBeTrue()
            }
    }

    @Test
    fun mapYrkesaktivFrivillig_InnvilgetKunNorskInntektInnvilget_populererFelter_toggle_på() {
        unleash.enableAll()

        val behandlingsresultat = Behandlingsresultat.forTest {
            id = 1
            behandling {
                fagsak = DokgenTestData.lagFagsak()
                mottatteOpplysninger { soeknad { landkoder("AT") } }
            }
            medlemskapsperiode {
                fom = LocalDate.now().minusYears(1).withDayOfYear(1)
                tom = LocalDate.now().withMonth(12).withDayOfMonth(31)
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.now().minusYears(1).withDayOfYear(1)
                    periodeTil = LocalDate.now().minusYears(1).withMonth(12).withDayOfMonth(31)
                    trygdesats = BigDecimal(0.05)
                    trygdeavgiftsbeløpMd = BigDecimal(500)
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                    grunnlagInntekstperiode {
                        arbeidsgiversavgiftBetalesTilSkatt = true
                    }
                }
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.now().withMonth(1).withDayOfMonth(1)
                    periodeTil = LocalDate.now().withMonth(12).withDayOfMonth(31)
                    trygdesats = BigDecimal.ZERO
                    trygdeavgiftsbeløpMd = BigDecimal.ZERO
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                    grunnlagInntekstperiode {
                        arbeidsgiversavgiftBetalesTilSkatt = true
                    }
                }
            }
            vilkaarsresultat {
                vilkaar = Vilkaar.FTRL_2_8_NÆR_TILKNYTNING_NORGE
                begrunnelseFritekst = VILKAAR_BEGRUNNELSE_FRITEKST
                begrunnelse(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN.kode)
            }
        }

        mockHappyCase(Case.paragraf_2_8, behandlingsresultat)

        innvilgelseFtrlMapper.mapYrkesaktivFrivillig(lagBrevbestilling()).shouldNotBeNull().apply {
            behandlingstype.shouldBe(Behandlingstyper.FØRSTEGANG)
            nyVurderingBakgrunn.shouldBe("NYE_OPPLYSNINGER")
            saksbehandlerNavn.shouldBe(SAKSBEHANDLER_NAVN)
            saksinfo.shouldBeInstanceOf<SaksinfoBruker>().apply {
                fnr.shouldBe(DokgenTestData.FNR_BRUKER)
                saksnummer().shouldBe(SAKSNUMMER)
                navnBruker().shouldBe(DokgenTestData.SAMMENSATT_NAVN_BRUKER)
            }
            dagensDato.truncatedTo(ChronoUnit.DAYS).shouldBe(Instant.now().truncatedTo(ChronoUnit.DAYS))
            mottaker.apply {
                adresselinjer().shouldNotBeEmpty()
                postnr().shouldBe(DokgenTestData.POSTNR_BRUKER)
                poststed().shouldBe(DokgenTestData.POSTSTED_BRUKER)
            }

            datoMottatt.shouldBe(LocalDate.EPOCH)
            innledningFritekst.shouldBeNull()
            begrunnelseFritekst.shouldBe(BEGRUNNELSE_FRITEKST)
            trygdeavgiftFritekst.shouldBe(TRYGDEAVGIFT_FRITEKST)
            avgiftsperioderIBrevet.shouldHaveSize(1)
            medlemskapsperioder.shouldHaveSize(1).first().apply {
                innvilgelsesResultat.shouldBe(InnvilgelsesResultat.INNVILGET)
            }
            bestemmelse.shouldBe(Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8)
            avslåttMedlemskapsperiodeFørMottaksdatoHelsedel.shouldBe(false)
            avslåttMedlemskapsperiodeFørMottaksdatoFullDekning.shouldBe(false)
            skatteplikttype.shouldBe(Skatteplikttype.SKATTEPLIKTIG)
            begrunnelse.shouldBe(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN)
            begrunnelseAnnenGrunnFritekst.shouldBe(VILKAAR_BEGRUNNELSE_FRITEKST)
            arbeidsgivere.shouldHaveSize(1).first().shouldBe(ARBEIDSGIVER_NAVN)
            flereLandUkjentHvilke.shouldBeFalse()
            land.shouldContainOnly(Landkoder.AT.beskrivelse)
            trygdeavtaleLand.shouldBeEmpty()
            ukjentSluttdatoMedlemskapsperiode.shouldBeTrue()
            harMedlemskapsperioderIForegåendeÅr.shouldBeTrue()
            harKunMedlemskapsperioderIForegåendeÅr.shouldBeFalse()
        }
    }

    @Test
    fun mapYrkesaktivFrivillig_InnvilgetKunNorskInntektInnvilget_ingen_trygdeavgiftsperioder_toggle_på() {
        unleash.enableAll()

        val behandlingsresultat = Behandlingsresultat.forTest {
            id = 1
            behandling {
                fagsak = DokgenTestData.lagFagsak()
                mottatteOpplysninger { soeknad { landkoder("AT") } }
            }
            medlemskapsperiode {
                fom = LocalDate.now().minusYears(1).withDayOfYear(1)
                tom = LocalDate.now().withMonth(12).withDayOfMonth(31)
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
            }
            vilkaarsresultat {
                vilkaar = Vilkaar.FTRL_2_8_NÆR_TILKNYTNING_NORGE
                begrunnelseFritekst = VILKAAR_BEGRUNNELSE_FRITEKST
                begrunnelse(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN.kode)
            }
        }

        mockHappyCase(Case.paragraf_2_8, behandlingsresultat)

        innvilgelseFtrlMapper.mapYrkesaktivFrivillig(lagBrevbestilling()).shouldNotBeNull().apply {
            behandlingstype.shouldBe(Behandlingstyper.FØRSTEGANG)
            nyVurderingBakgrunn.shouldBe("NYE_OPPLYSNINGER")
            saksbehandlerNavn.shouldBe(SAKSBEHANDLER_NAVN)
            saksinfo.shouldBeInstanceOf<SaksinfoBruker>().apply {
                fnr.shouldBe(DokgenTestData.FNR_BRUKER)
                saksnummer().shouldBe(SAKSNUMMER)
                navnBruker().shouldBe(DokgenTestData.SAMMENSATT_NAVN_BRUKER)
            }
            dagensDato.truncatedTo(ChronoUnit.DAYS).shouldBe(Instant.now().truncatedTo(ChronoUnit.DAYS))
            mottaker.apply {
                adresselinjer().shouldNotBeEmpty()
                postnr().shouldBe(DokgenTestData.POSTNR_BRUKER)
                poststed().shouldBe(DokgenTestData.POSTSTED_BRUKER)
            }

            datoMottatt.shouldBe(LocalDate.EPOCH)
            innledningFritekst.shouldBeNull()
            begrunnelseFritekst.shouldBe(BEGRUNNELSE_FRITEKST)
            trygdeavgiftFritekst.shouldBe(TRYGDEAVGIFT_FRITEKST)
            avgiftsperioderIBrevet.shouldHaveSize(0)
            medlemskapsperioder.shouldHaveSize(1).first().apply {
                innvilgelsesResultat.shouldBe(InnvilgelsesResultat.INNVILGET)
            }
            bestemmelse.shouldBe(Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8)
            avslåttMedlemskapsperiodeFørMottaksdatoHelsedel.shouldBe(false)
            avslåttMedlemskapsperiodeFørMottaksdatoFullDekning.shouldBe(false)
            skatteplikttype.shouldBeNull()
            trygdeavgiftMottaker.shouldBeNull()
            begrunnelse.shouldBe(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN)
            begrunnelseAnnenGrunnFritekst.shouldBe("<p>Vilkårresultat begrunnelse fritekst</p>")
            arbeidsgivere.shouldHaveSize(1).first().shouldBe(ARBEIDSGIVER_NAVN)
            flereLandUkjentHvilke.shouldBeFalse()
            land.shouldContainOnly(Landkoder.AT.beskrivelse)
            trygdeavtaleLand.shouldBeEmpty()
            ukjentSluttdatoMedlemskapsperiode.shouldBeTrue()
            harMedlemskapsperioderIForegåendeÅr.shouldBeTrue()
        }
    }

    @Test
    fun mapYrkesaktivFrivillig_harTrygdeavtaleLand_populererFelter() {
        mockHappyCase(Case.paragraf_2_8)
        val behandlingsresultat = lagBehandlingsResultat(Case.paragraf_2_8)
        // Modifiserer mottatteOpplysninger for test av trygdeavtaleland
        behandlingsresultat.hentBehandling().mottatteOpplysninger!!.mottatteOpplysningerData.soeknadsland =
            Soeknadsland(listOf(Landkoder.GB.kode), false)

        every { mockDokgenMapperDatahenter.hentLandnavnFraLandkode(Landkoder.GB.kode) } returns Landkoder.GB.beskrivelse
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat
        every { mockBehandlingsresultatService.hentBehandlingsresultat(ofType()) } returns behandlingsresultat

        innvilgelseFtrlMapper.mapYrkesaktivFrivillig(lagBrevbestilling()).apply {
            flereLandUkjentHvilke.shouldBeFalse()
            land.shouldContainOnly(Landkoder.GB.beskrivelse)
            trygdeavtaleLand.shouldContainOnly(Landkoder.GB.beskrivelse)
        }
    }

    @Test
    fun mapYrkesaktivFrivillig_harFlereLandUkjentHvilke_populererFelter() {
        mockHappyCase(Case.paragraf_2_8)
        val behandlingsresultat = lagBehandlingsResultat(Case.paragraf_2_8)
        // Modifiserer mottatteOpplysninger for test av flereLandUkjentHvilke
        behandlingsresultat.hentBehandling().mottatteOpplysninger!!.mottatteOpplysningerData.soeknadsland =
            Soeknadsland(emptyList(), true)
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat

        innvilgelseFtrlMapper.mapYrkesaktivFrivillig(lagBrevbestilling()).apply {
            flereLandUkjentHvilke.shouldBeTrue()
            land.shouldBeEmpty()
            trygdeavtaleLand.shouldBeEmpty()
        }
    }

    @Test
    fun mapYrkesaktivFrivillig_innvilgetOgAvslaatt_populererFelter() {
        mockHappyCase(Case.paragraf_2_8)
        val behandlingsresultat = lagBehandlingsresultatMedInnvilgetOgAvslaattPeriode()
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat

        innvilgelseFtrlMapper.mapYrkesaktivFrivillig(lagBrevbestilling()).shouldNotBeNull()
            .apply {
                behandlingstype.shouldBe(Behandlingstyper.FØRSTEGANG)
                nyVurderingBakgrunn.shouldBe("NYE_OPPLYSNINGER")
                saksbehandlerNavn.shouldBe(SAKSBEHANDLER_NAVN)
                saksinfo.shouldBeInstanceOf<SaksinfoBruker>().apply {
                    fnr.shouldBe(DokgenTestData.FNR_BRUKER)
                    saksnummer().shouldBe(SAKSNUMMER)
                    navnBruker().shouldBe(DokgenTestData.SAMMENSATT_NAVN_BRUKER)
                }
                dagensDato.truncatedTo(ChronoUnit.DAYS).shouldBe(Instant.now().truncatedTo(ChronoUnit.DAYS))
                mottaker.apply {
                    adresselinjer().shouldNotBeEmpty()
                    postnr().shouldBe(DokgenTestData.POSTNR_BRUKER)
                    poststed().shouldBe(DokgenTestData.POSTSTED_BRUKER)
                }

                datoMottatt.shouldBe(LocalDate.EPOCH)
                innledningFritekst.shouldBeNull()
                begrunnelseFritekst.shouldBe(BEGRUNNELSE_FRITEKST)
                trygdeavgiftFritekst.shouldBe(TRYGDEAVGIFT_FRITEKST)
                avgiftsperioderIBrevet.shouldHaveSize(2)
                medlemskapsperioder.shouldHaveSize(2).first().apply {
                    innvilgelsesResultat.shouldBe(InnvilgelsesResultat.INNVILGET)
                }
                medlemskapsperioder.shouldHaveSize(2).last().apply {
                    innvilgelsesResultat.shouldBe(InnvilgelsesResultat.AVSLAATT)
                }
                bestemmelse.shouldBe(Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8)
                avslåttMedlemskapsperiodeFørMottaksdatoHelsedel.shouldBe(true)
                avslåttMedlemskapsperiodeFørMottaksdatoFullDekning.shouldBe(false)
                skatteplikttype.shouldBe(Skatteplikttype.SKATTEPLIKTIG)
                begrunnelse.shouldBe(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN)
                begrunnelseAnnenGrunnFritekst.shouldBe(VILKAAR_BEGRUNNELSE_FRITEKST)
                arbeidsgivere.shouldHaveSize(1).first().shouldBe(ARBEIDSGIVER_NAVN)
                flereLandUkjentHvilke.shouldBeFalse()
                land.shouldContainOnly(Landkoder.AT.beskrivelse)
                trygdeavtaleLand.shouldBeEmpty()
                ukjentSluttdatoMedlemskapsperiode.shouldBeTrue()
            }
    }

    @Test
    fun `mapYrkesaktivFrivillig tar med ORDINÆR-periode uten avgift slik at dokgen kan vise alt`() {
        mockHappyCase(Case.paragraf_2_8)
        val behandlingsresultat = lagBehandlingsResultat(Case.paragraf_2_8)
        val trygdeavgiftsperioder = mutableSetOf(
            Trygdeavgiftsperiode(
                grunnlagInntekstperiode = inntektForTest { arbeidsgiversavgiftBetalesTilSkatt = true },
                grunnlagSkatteforholdTilNorge = SkatteforholdTilNorge().apply { skatteplikttype = Skatteplikttype.SKATTEPLIKTIG },
                trygdesats = BigDecimal.ZERO,
                trygdeavgiftsbeløpMd = Penger(BigDecimal.ZERO),
                periodeFra = LocalDate.EPOCH.plusMonths(1),
                periodeTil = LocalDate.EPOCH.plusMonths(4)
            )
        )
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat.apply {
            behandlingsresultat.medlemskapsperioder = mutableSetOf(
                Medlemskapsperiode().apply {
                    fom = LocalDate.EPOCH.plusMonths(1)
                    tom = LocalDate.EPOCH.plusMonths(4)
                    innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                    medlemskapstype = Medlemskapstyper.FRIVILLIG
                    trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_A_HELSE
                    this.behandlingsresultat = behandlingsresultat
                    bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8_FØRSTE_LEDD_A
                    this.trygdeavgiftsperioder = trygdeavgiftsperioder
                    trygdeavgiftsperioder.forEach { it.grunnlagMedlemskapsperiode = this }
                }
            )
        }

        innvilgelseFtrlMapper.mapYrkesaktivFrivillig(lagBrevbestilling()).apply {
            avgiftsperioderIBrevet.shouldHaveSize(1)
            medlemskapsperioder.shouldHaveSize(1)
                .map { it.innvilgelsesResultat }
                .shouldContainExactlyInAnyOrder(InnvilgelsesResultat.INNVILGET)
        }
    }

    @Test
    fun `mapYrkesaktivFrivillig Innvilget 2_7 populerer felter`() {
        mockHappyCase(Case.paragraf_2_7)

        innvilgelseFtrlMapper.mapYrkesaktivFrivillig(lagBrevbestilling()).shouldNotBeNull()
            .apply {
                behandlingstype.shouldBe(Behandlingstyper.FØRSTEGANG)
                nyVurderingBakgrunn.shouldBe("NYE_OPPLYSNINGER")
                saksbehandlerNavn.shouldBe(SAKSBEHANDLER_NAVN)
                saksinfo.shouldBeInstanceOf<SaksinfoBruker>().apply {
                    fnr.shouldBe(DokgenTestData.FNR_BRUKER)
                    saksnummer().shouldBe(SAKSNUMMER)
                    navnBruker().shouldBe(DokgenTestData.SAMMENSATT_NAVN_BRUKER)
                }
                dagensDato.truncatedTo(ChronoUnit.DAYS).shouldBe(Instant.now().truncatedTo(ChronoUnit.DAYS))
                mottaker.apply {
                    adresselinjer().shouldNotBeEmpty()
                    postnr().shouldBe(DokgenTestData.POSTNR_BRUKER)
                    poststed().shouldBe(DokgenTestData.POSTSTED_BRUKER)
                }

                datoMottatt.shouldBe(LocalDate.EPOCH)
                innledningFritekst.shouldBeNull()
                begrunnelseFritekst.shouldBe(BEGRUNNELSE_FRITEKST)
                trygdeavgiftFritekst.shouldBe(TRYGDEAVGIFT_FRITEKST)
                avgiftsperioderIBrevet.shouldHaveSize(2)
                medlemskapsperioder.shouldHaveSize(1).first().apply {
                    innvilgelsesResultat.shouldBe(InnvilgelsesResultat.INNVILGET)
                }
                bestemmelse.shouldBe(Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_7_FØRSTE_LEDD)
                avslåttMedlemskapsperiodeFørMottaksdatoHelsedel.shouldBe(false)
                avslåttMedlemskapsperiodeFørMottaksdatoFullDekning.shouldBe(false)
                skatteplikttype.shouldBe(Skatteplikttype.SKATTEPLIKTIG)
                begrunnelse.shouldBe(Ftrl_2_7_begrunnelser.ANNEN_GRUNN)
                begrunnelseAnnenGrunnFritekst.shouldBe("<p>Vilkårresultat begrunnelse fritekst</p>")
                arbeidsgivere.shouldHaveSize(1).first().shouldBe(ARBEIDSGIVER_NAVN)
                flereLandUkjentHvilke.shouldBeFalse()
                land.shouldContainOnly(Landkoder.AT.beskrivelse)
                trygdeavtaleLand.shouldBeEmpty()
                ukjentSluttdatoMedlemskapsperiode.shouldBeTrue()
            }
    }

    @Test
    fun `mapYrkesaktivPliktig - bruker 68 år gammel har ikke lav sats`() {
        val foedselsdato = LocalDate.of(1955, 1, 1)
        val behandlingsresultat = lagBehandlingsresultatMedPliktigMedlemskapsperiode(
            fom = LocalDate.of(2023, 1, 1),  // Alder: 68
            tom = LocalDate.of(2023, 12, 31), // Alder: 68
            bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
        )
        mockHappyCase(Case.paragraf_2_8, behandlingsresultat)
        every { mockDokgenMapperDatahenter.hentPersondata(any()) } returns DokgenTestData.lagPersondata(foedselsdato)

        val resultat = innvilgelseFtrlMapper.mapYrkesaktivPliktig(lagBrevbestilling())

        resultat.harLavSatsPgaAlder.shouldBeFalse()
    }

    @Test
    fun `mapYrkesaktivPliktig - bruker 69 år gammel har ikke lav sats pga TILLEGGSAVTALE_NATO`() {
        val foedselsdato = LocalDate.of(1954, 1, 1)
        val behandlingsresultat = lagBehandlingsresultatMedPliktigMedlemskapsperiode(
            fom = LocalDate.of(2023, 1, 1),  // Alder: 69
            tom = LocalDate.of(2023, 12, 31), // Alder: 69
            bestemmelse = TILLEGGSAVTALE_NATO
        )
        mockHappyCase(Case.paragraf_2_8, behandlingsresultat)
        every { mockDokgenMapperDatahenter.hentPersondata(any()) } returns DokgenTestData.lagPersondata(foedselsdato)

        val resultat = innvilgelseFtrlMapper.mapYrkesaktivPliktig(lagBrevbestilling())

        resultat.harLavSatsPgaAlder.shouldBeFalse()
    }

    @Test
    fun `mapYrkesaktivPliktig - bruker 69 år gammel har lav sats`() {
        val foedselsdato = LocalDate.of(1954, 1, 1)
        val behandlingsresultat = lagBehandlingsresultatMedPliktigMedlemskapsperiode(
            fom = LocalDate.of(2023, 1, 1),  // Alder: 69
            tom = LocalDate.of(2023, 12, 31), // Alder: 69
            bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
        )
        mockHappyCase(Case.paragraf_2_8, behandlingsresultat)
        every { mockDokgenMapperDatahenter.hentPersondata(any()) } returns DokgenTestData.lagPersondata(foedselsdato)

        val resultat = innvilgelseFtrlMapper.mapYrkesaktivPliktig(lagBrevbestilling())

        resultat.harLavSatsPgaAlder.shouldBeTrue()
    }

    @Test
    fun `mapYrkesaktivPliktig - bruker 17 år gammel har ikke lav sats`() {
        val foedselsdato = LocalDate.of(2006, 1, 1)
        val behandlingsresultat = lagBehandlingsresultatMedPliktigMedlemskapsperiode(
            fom = LocalDate.of(2023, 1, 1),  // Alder: 17
            tom = LocalDate.of(2023, 12, 31), // Alder: 17
            bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
        )
        mockHappyCase(Case.paragraf_2_8, behandlingsresultat)
        every { mockDokgenMapperDatahenter.hentPersondata(any()) } returns DokgenTestData.lagPersondata(foedselsdato)

        val resultat = innvilgelseFtrlMapper.mapYrkesaktivPliktig(lagBrevbestilling())

        resultat.harLavSatsPgaAlder.shouldBeFalse()
    }

    @Test
    fun `mapYrkesaktivPliktig - bruker 16 år gammel har lav sats`() {
        val foedselsdato = LocalDate.of(2007, 1, 1)
        val behandlingsresultat = lagBehandlingsresultatMedPliktigMedlemskapsperiode(
            fom = LocalDate.of(2023, 1, 1),  // Alder: 16
            tom = LocalDate.of(2023, 12, 31), // Alder: 16
            bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
        )
        mockHappyCase(Case.paragraf_2_8, behandlingsresultat)
        every { mockDokgenMapperDatahenter.hentPersondata(any()) } returns DokgenTestData.lagPersondata(foedselsdato)

        val resultat = innvilgelseFtrlMapper.mapYrkesaktivPliktig(lagBrevbestilling())

        resultat.harLavSatsPgaAlder.shouldBeTrue()
    }

    @Test
    fun `mapYrkesaktivPliktig - bruker med forskjellig alder i perioden hvor en er utenfor intervall har lav sats`() {
        val foedselsdato = LocalDate.of(1953, 7, 1)
        val behandlingsresultat = lagBehandlingsresultatMedPliktigMedlemskapsperiode(
            fom = LocalDate.of(2023, 1, 1),  // Alder: 69
            tom = LocalDate.of(2024, 1, 1),  // Alder: 70
            bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
        )
        mockHappyCase(Case.paragraf_2_8, behandlingsresultat)
        every { mockDokgenMapperDatahenter.hentPersondata(any()) } returns DokgenTestData.lagPersondata(foedselsdato)

        val resultat = innvilgelseFtrlMapper.mapYrkesaktivPliktig(lagBrevbestilling())

        resultat.harLavSatsPgaAlder.shouldBeTrue()
    }

    private fun lagBrevbestilling(): InnvilgelseFtrlYrkesaktivFrivilligBrevbestilling {
        return InnvilgelseFtrlYrkesaktivFrivilligBrevbestilling.Builder()
            .medBehandling(DokgenTestData.lagBehandling())
            .medPersonDokument(DokgenTestData.lagPersondata())
            .medPersonMottaker(DokgenTestData.lagPersondata())
            .medForsendelseMottatt(Instant.EPOCH)
            .medBegrunnelseFritekst(BEGRUNNELSE_FRITEKST)
            .medTrygdeavgiftFritekst(TRYGDEAVGIFT_FRITEKST)
            .medSaksbehandlerNavn(SAKSBEHANDLER_NAVN)
            .medNyVurderingBakgrunn("NYE_OPPLYSNINGER")
            .build()
    }


    private fun lagBehandlingsResultat(paragraf: Case): Behandlingsresultat = Behandlingsresultat.forTest {
        id = 1L
        nyVurderingBakgrunn = "NYE_OPPLYSNINGER"
        behandling {
            fagsak = DokgenTestData.lagFagsak()
            mottatteOpplysninger { soeknad { landkoder("AT") } }
        }
        medlemskapsperiode {
            fom = LocalDate.EPOCH.plusMonths(1)
            tom = LocalDate.EPOCH.plusMonths(4)
            innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
            medlemskapstype = Medlemskapstyper.FRIVILLIG
            trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
            bestemmelse = when (paragraf) {
                Case.paragraf_2_7 -> Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_7_FØRSTE_LEDD
                Case.paragraf_2_8 -> Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
            }
            trygdeavgiftsperiode {
                periodeFra = LocalDate.EPOCH.plusMonths(1)
                periodeTil = LocalDate.EPOCH.plusMonths(4)
                trygdesats = BigDecimal.ZERO
                trygdeavgiftsbeløpMd = BigDecimal.ZERO
                grunnlagSkatteforholdTilNorge { skatteplikttype = Skatteplikttype.SKATTEPLIKTIG }
                grunnlagInntekstperiode {
                    type = Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE
                    arbeidsgiversavgiftBetalesTilSkatt = true
                }
            }
            trygdeavgiftsperiode {
                periodeFra = LocalDate.EPOCH.plusMonths(5)
                periodeTil = LocalDate.EPOCH.plusMonths(8)
                trygdesats = BigDecimal(0.05)
                trygdeavgiftsbeløpMd = BigDecimal(500)
                grunnlagSkatteforholdTilNorge { skatteplikttype = Skatteplikttype.SKATTEPLIKTIG }
                grunnlagInntekstperiode {
                    type = Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE
                    arbeidsgiversavgiftBetalesTilSkatt = true
                }
            }
        }
        vilkaarsresultat {
            vilkaar = when (paragraf) {
                Case.paragraf_2_7 -> Vilkaar.FTRL_2_7_RIMELIGHETSVURDERING
                Case.paragraf_2_8 -> Vilkaar.FTRL_2_8_NÆR_TILKNYTNING_NORGE
            }
            begrunnelseFritekst = VILKAAR_BEGRUNNELSE_FRITEKST
            begrunnelse(
                when (paragraf) {
                    Case.paragraf_2_7 -> Ftrl_2_7_begrunnelser.ANNEN_GRUNN.kode
                    Case.paragraf_2_8 -> Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN.kode
                }
            )
        }
    }

    private fun lagAvklarteVirksomheter(): List<AvklartVirksomhet> = listOf(
        AvklartVirksomhet(
            ARBEIDSGIVER_NAVN,
            "987654321",
            BrevDataTestUtils.lagStrukturertAdresse(),
            Yrkesaktivitetstyper.LOENNET_ARBEID
        )
    )

    private fun lagBehandlingsresultatMedInnvilgetOgAvslaattPeriode(): Behandlingsresultat = Behandlingsresultat.forTest {
        id = 1L
        nyVurderingBakgrunn = "NYE_OPPLYSNINGER"
        behandling {
            fagsak = DokgenTestData.lagFagsak()
            mottatteOpplysninger { soeknad { landkoder("AT") } }
        }
        // Innvilget periode
        medlemskapsperiode {
            fom = LocalDate.EPOCH.plusMonths(1)
            tom = LocalDate.EPOCH.plusMonths(4)
            innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
            medlemskapstype = Medlemskapstyper.FRIVILLIG
            trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
            bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
            trygdeavgiftsperiode {
                periodeFra = LocalDate.EPOCH.plusMonths(1)
                periodeTil = LocalDate.EPOCH.plusMonths(4)
                trygdesats = BigDecimal.ZERO
                trygdeavgiftsbeløpMd = BigDecimal.ZERO
                grunnlagSkatteforholdTilNorge { skatteplikttype = Skatteplikttype.SKATTEPLIKTIG }
                grunnlagInntekstperiode {
                    type = Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE
                    arbeidsgiversavgiftBetalesTilSkatt = true
                }
            }
            trygdeavgiftsperiode {
                periodeFra = LocalDate.EPOCH.plusMonths(5)
                periodeTil = LocalDate.EPOCH.plusMonths(8)
                trygdesats = BigDecimal(0.05)
                trygdeavgiftsbeløpMd = BigDecimal(500)
                grunnlagSkatteforholdTilNorge { skatteplikttype = Skatteplikttype.SKATTEPLIKTIG }
                grunnlagInntekstperiode {
                    type = Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE
                    arbeidsgiversavgiftBetalesTilSkatt = true
                }
            }
        }
        // Avslatt periode
        medlemskapsperiode {
            fom = LocalDate.EPOCH.minusMonths(1)
            tom = LocalDate.EPOCH.minusMonths(4)
            innvilgelsesresultat = InnvilgelsesResultat.AVSLAATT
            medlemskapstype = Medlemskapstyper.FRIVILLIG
            trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_A_HELSE
            bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
        }
        vilkaarsresultat {
            vilkaar = Vilkaar.FTRL_2_8_NÆR_TILKNYTNING_NORGE
            begrunnelseFritekst = VILKAAR_BEGRUNNELSE_FRITEKST
            begrunnelse(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN.kode)
        }
    }

    private fun lagBehandlingsresultatMedPliktigMedlemskapsperiode(
        fom: LocalDate,
        tom: LocalDate,
        bestemmelse: Bestemmelse
    ): Behandlingsresultat = Behandlingsresultat.forTest {
        id = 1L
        nyVurderingBakgrunn = "NYE_OPPLYSNINGER"
        behandling {
            fagsak = DokgenTestData.lagFagsak()
            mottatteOpplysninger { soeknad { landkoder("AT") } }
        }
        medlemskapsperiode {
            this.fom = fom
            this.tom = tom
            innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
            medlemskapstype = Medlemskapstyper.PLIKTIG
            trygdedekning = Trygdedekninger.FULL_DEKNING
            this.bestemmelse = bestemmelse
            trygdeavgiftsperiode {
                periodeFra = LocalDate.EPOCH.plusMonths(1)
                periodeTil = LocalDate.EPOCH.plusMonths(4)
                trygdesats = BigDecimal.ZERO
                trygdeavgiftsbeløpMd = BigDecimal.ZERO
                grunnlagSkatteforholdTilNorge { skatteplikttype = Skatteplikttype.SKATTEPLIKTIG }
                grunnlagInntekstperiode {
                    type = Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE
                    arbeidsgiversavgiftBetalesTilSkatt = true
                }
            }
            trygdeavgiftsperiode {
                periodeFra = LocalDate.EPOCH.plusMonths(5)
                periodeTil = LocalDate.EPOCH.plusMonths(8)
                trygdesats = BigDecimal(0.05)
                trygdeavgiftsbeløpMd = BigDecimal(500)
                grunnlagSkatteforholdTilNorge { skatteplikttype = Skatteplikttype.SKATTEPLIKTIG }
                grunnlagInntekstperiode {
                    type = Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE
                    arbeidsgiversavgiftBetalesTilSkatt = true
                }
            }
        }
        vilkaarsresultat {
            vilkaar = Vilkaar.FTRL_2_8_NÆR_TILKNYTNING_NORGE
            begrunnelseFritekst = VILKAAR_BEGRUNNELSE_FRITEKST
            begrunnelse(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN.kode)
        }
    }

    private fun mockHappyCase(paragraf: Case, behandlingsresultat: Behandlingsresultat? = null) {
        val behandlingsresultat = behandlingsresultat ?: lagBehandlingsResultat(paragraf)
        every { mockAvklarteVirksomheterService.hentNorskeArbeidsgivere(ofType()) } returns lagAvklarteVirksomheter()
        every { mockAvklarteVirksomheterService.hentUtenlandskeVirksomheter(ofType()) } returns emptyList()
        every { mockAvklarteVirksomheterService.hentNorskeSelvstendigeForetak(ofType()) } returns emptyList()
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat
        every { mockDokgenMapperDatahenter.hentLandnavnFraLandkode(Landkoder.AT.kode) } returns Landkoder.AT.beskrivelse
        every { mockDokgenMapperDatahenter.hentFullmektigNavn(any(), any()) } returns null
        every { mockBehandlingsresultatService.hentBehandlingsresultat(ofType()) } returns behandlingsresultat
        every { mockAvklartUkjentSluttdatoMedlemskapsperiodeService.hentUkjentSluttdatoMedlemskapsperiode(any()) } returns true
    }

    @ParameterizedTest
    @EnumSource(Avgiftsberegningsregel::class)
    fun `mapYrkesaktivPliktig sender beregningsregelen for visning av året`(regel: Avgiftsberegningsregel) {
        val behandlingsresultat = lagPliktigBehandlingsresultatMedBeregningsregel(regel)
        mockHappyCase(Case.paragraf_2_8, behandlingsresultat)
        every { mockDokgenMapperDatahenter.hentPersondata(any()) } returns DokgenTestData.lagPersondata(LocalDate.of(1980, 1, 1))

        innvilgelseFtrlMapper.mapYrkesaktivPliktig(lagBrevbestilling()).trygdeavgiftFørsteÅr.shouldNotBeNull()
            .beregningsregelForVisning shouldBe regel
    }

    @Test
    fun `mapYrkesaktivPliktig skattepliktig uten inntekt gir ingen trygdeavgift per år og feiler ikke`() {
        val behandlingsresultat = lagPliktigSkattepliktigBehandlingsresultatUtenInntekt()
        mockHappyCase(Case.paragraf_2_8, behandlingsresultat)
        every { mockDokgenMapperDatahenter.hentPersondata(any()) } returns DokgenTestData.lagPersondata(LocalDate.of(1980, 1, 1))

        innvilgelseFtrlMapper.mapYrkesaktivPliktig(lagBrevbestilling()).apply {
            trygdeavgiftFørsteÅr.shouldBeNull()
            trygdeavgiftMottaker shouldBe Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_SKATT
            skatteplikttype shouldBe Skatteplikttype.SKATTEPLIKTIG
        }
    }

    @Test
    fun `mapYrkesaktivPliktig skattepliktig uten inntekt gir ingen trygdeavgift per år og feiler ikke TOGGLE på`() {
        unleash.enableAll()
        val behandlingsresultat = lagPliktigSkattepliktigBehandlingsresultatUtenInntekt()
        mockHappyCase(Case.paragraf_2_8, behandlingsresultat)
        every { mockDokgenMapperDatahenter.hentPersondata(any()) } returns DokgenTestData.lagPersondata(LocalDate.of(1980, 1, 1))

        innvilgelseFtrlMapper.mapYrkesaktivPliktig(lagBrevbestilling()).apply {
            trygdeavgiftFørsteÅr.shouldBeNull()
            trygdeavgiftMottaker shouldBe Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_SKATT
        }
    }

    @Test
    fun `mapYrkesaktivPliktig tar med inneværende år og året etter, og minstebeløpet for inneværende år`() {
        unleash.enableAll()
        val iÅr = LocalDate.now().year
        every { minstebeløpService.hentMinstebeløp(iÅr) } returns MinstebeløpResponse(iÅr, BigDecimal(99650))
        every { mockDokgenMapperDatahenter.hentPersondata(any()) } returns DokgenTestData.lagPersondata(LocalDate.of(1980, 1, 1))
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = 1L
            nyVurderingBakgrunn = "NYE_OPPLYSNINGER"
            behandling {
                fagsak = DokgenTestData.lagFagsak()
                mottatteOpplysninger { soeknad { landkoder("AT") } }
            }
            medlemskapsperiode {
                fom = LocalDate.of(iÅr, 10, 1)
                tom = LocalDate.of(iÅr + 2, 12, 31)
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.PLIKTIG
                trygdedekning = Trygdedekninger.FULL_DEKNING
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.of(iÅr, 10, 1)
                    periodeTil = LocalDate.of(iÅr, 12, 31)
                    trygdesats = null
                    trygdeavgiftsbeløpMd = BigDecimal(700)
                    beregningsregel = Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL
                }
                listOf(iÅr + 1, iÅr + 2).forEach { år ->
                    trygdeavgiftsperiode {
                        periodeFra = LocalDate.of(år, 1, 1)
                        periodeTil = LocalDate.of(år, 12, 31)
                        trygdesats = BigDecimal("8.2")
                        trygdeavgiftsbeløpMd = BigDecimal(3000 + år)
                    }
                }
            }
            vilkaarsresultat {
                vilkaar = Vilkaar.FTRL_2_8_NÆR_TILKNYTNING_NORGE
                begrunnelse(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN.kode)
            }
        }
        mockHappyCase(Case.paragraf_2_8, behandlingsresultat)

        innvilgelseFtrlMapper.mapYrkesaktivPliktig(lagBrevbestilling()).apply {
            minstebelopAar shouldBe iÅr
            trygdeavgiftFørsteÅr.shouldNotBeNull().run {
                år shouldBe iÅr
                beregningsregelForVisning shouldBe Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL
                avgiftPerAvgiftsdel.single().run {
                    avgiftsdel shouldBe null
                    avgiftPerMd shouldBe BigDecimal(700)
                }
            }
            trygdeavgiftAndreÅr.shouldNotBeNull().run {
                år shouldBe iÅr + 1
                beregningsregelForVisning shouldBe Avgiftsberegningsregel.ORDINÆR
                avgiftsperioder.map { it.fom.year } shouldContainExactly listOf(iÅr + 1)
            }
        }
    }

    /**
     * Gjenskaper prod-tilfellet: pliktig medlem, skattepliktig, ingen inntekt. Trygdeavgiftsperiodene lages
     * av skattepliktig-snarveien (samme kode som TrygdeavgiftsberegningService bruker) og har ikke inntektsgrunnlag.
     */
    private fun lagPliktigSkattepliktigBehandlingsresultatUtenInntekt(): Behandlingsresultat =
        Behandlingsresultat.forTest {
            id = 1L
            nyVurderingBakgrunn = "NYE_OPPLYSNINGER"
            behandling {
                fagsak = DokgenTestData.lagFagsak()
                mottatteOpplysninger { soeknad { landkoder("AT") } }
            }
            medlemskapsperiode {
                fom = LocalDate.EPOCH.plusMonths(1)
                tom = LocalDate.EPOCH.plusYears(1).plusMonths(4)
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.PLIKTIG
                trygdedekning = Trygdedekninger.FULL_DEKNING
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
            }
            vilkaarsresultat {
                vilkaar = Vilkaar.FTRL_2_8_NÆR_TILKNYTNING_NORGE
                begrunnelseFritekst = VILKAAR_BEGRUNNELSE_FRITEKST
                begrunnelse(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN.kode)
            }
        }.apply {
            val medlemskapsperiode = medlemskapsperioder.single()
            medlemskapsperiode.trygdeavgiftsperioder.addAll(SkattepliktigTrygdeavgiftsperiodeSplitter.splittPåÅr(medlemskapsperiode))
            trygdeavgiftsperioder.shouldHaveSize(2)
            trygdeavgiftsperioder.forEach { it.grunnlagInntekstperiode.shouldBeNull() }
        }

    private fun lagPliktigBehandlingsresultatMedBeregningsregel(regel: Avgiftsberegningsregel): Behandlingsresultat =
        Behandlingsresultat.forTest {
            id = 1L
            nyVurderingBakgrunn = "NYE_OPPLYSNINGER"
            behandling {
                fagsak = DokgenTestData.lagFagsak()
                mottatteOpplysninger { soeknad { landkoder("AT") } }
            }
            medlemskapsperiode {
                fom = LocalDate.EPOCH.plusMonths(1)
                tom = LocalDate.EPOCH.plusMonths(4)
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.PLIKTIG
                trygdedekning = Trygdedekninger.FULL_DEKNING
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.EPOCH.plusMonths(1)
                    periodeTil = LocalDate.EPOCH.plusMonths(4)
                    trygdesats = BigDecimal(0.05)
                    trygdeavgiftsbeløpMd = BigDecimal(500)
                    beregningsregel = regel
                    grunnlagSkatteforholdTilNorge { skatteplikttype = Skatteplikttype.SKATTEPLIKTIG }
                    grunnlagInntekstperiode {
                        type = Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE
                        arbeidsgiversavgiftBetalesTilSkatt = true
                    }
                }
            }
            vilkaarsresultat {
                vilkaar = Vilkaar.FTRL_2_8_NÆR_TILKNYTNING_NORGE
                begrunnelseFritekst = VILKAAR_BEGRUNNELSE_FRITEKST
                begrunnelse(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN.kode)
            }
        }

    @Test
    fun `mapYrkesaktivFrivillig sender trygdedekning og avgiftsdel når 25 prosent-regelen splitter helse- og pensjonsdel`() {
        val behandlingsresultat = lagBehandlingsresultatMedBeregningsregel(
            Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL,
            trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON,
            avgiftsdeler = listOf(Avgiftsdel.HELSE, Avgiftsdel.PENSJON)
        )
        mockHappyCase(Case.paragraf_2_8, behandlingsresultat)

        innvilgelseFtrlMapper.mapYrkesaktivFrivillig(lagBrevbestilling()).apply {
            trygdeavgiftFørsteÅr.shouldNotBeNull().avgiftsperioder.run {
                map { it.avgiftsdel }.shouldContainExactlyInAnyOrder(Avgiftsdel.HELSE, Avgiftsdel.PENSJON)
                map { it.trygdedekning }.shouldContainOnly(Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON)
            }
        }
    }

    @Test
    fun `mapYrkesaktivFrivillig tar med inneværende år og året etter, og minstebeløpet for inneværende år`() {
        unleash.enableAll()
        val iÅr = LocalDate.now().year
        every { minstebeløpService.hentMinstebeløp(iÅr) } returns MinstebeløpResponse(iÅr, BigDecimal(99650))
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = 1L
            nyVurderingBakgrunn = "NYE_OPPLYSNINGER"
            behandling {
                fagsak = DokgenTestData.lagFagsak()
                mottatteOpplysninger { soeknad { landkoder("AT") } }
            }
            medlemskapsperiode {
                fom = LocalDate.of(iÅr, 10, 1)
                tom = LocalDate.of(iÅr + 2, 12, 31)
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.of(iÅr, 10, 1)
                    periodeTil = LocalDate.of(iÅr, 12, 31)
                    trygdesats = null
                    trygdeavgiftsbeløpMd = BigDecimal(700)
                    beregningsregel = Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL
                }
                listOf(iÅr + 1, iÅr + 2).forEach { år ->
                    trygdeavgiftsperiode {
                        periodeFra = LocalDate.of(år, 1, 1)
                        periodeTil = LocalDate.of(år, 12, 31)
                        trygdesats = BigDecimal("26.2")
                        trygdeavgiftsbeløpMd = BigDecimal(3000 + år)
                    }
                }
            }
            vilkaarsresultat {
                vilkaar = Vilkaar.FTRL_2_8_NÆR_TILKNYTNING_NORGE
                begrunnelse(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN.kode)
            }
        }
        mockHappyCase(Case.paragraf_2_8, behandlingsresultat)

        innvilgelseFtrlMapper.mapYrkesaktivFrivillig(lagBrevbestilling()).apply {
            minstebelopVerdi shouldBe BigDecimal(99650)
            minstebelopAar shouldBe iÅr
            trygdeavgiftFørsteÅr.shouldNotBeNull().run {
                år shouldBe iÅr
                beregningsregelForVisning shouldBe Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL
            }
            trygdeavgiftAndreÅr.shouldNotBeNull().run {
                år shouldBe iÅr + 1
                beregningsregelForVisning shouldBe Avgiftsberegningsregel.ORDINÆR
                avgiftsperioder.map { it.fom.year } shouldContainExactly listOf(iÅr + 1)
            }
        }
    }

    @Test
    fun `mapYrkesaktivFrivillig henter minstebeløpet for inneværende år når alle periodene er frem i tid`() {
        unleash.enableAll()
        val iÅr = LocalDate.now().year
        every { minstebeløpService.hentMinstebeløp(iÅr) } returns MinstebeløpResponse(iÅr, BigDecimal(99650))
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = 1L
            nyVurderingBakgrunn = "NYE_OPPLYSNINGER"
            behandling {
                fagsak = DokgenTestData.lagFagsak()
                mottatteOpplysninger { soeknad { landkoder("AT") } }
            }
            medlemskapsperiode {
                fom = LocalDate.of(iÅr + 1, 1, 1)
                tom = LocalDate.of(iÅr + 2, 12, 31)
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.of(iÅr + 1, 1, 1)
                    periodeTil = LocalDate.of(iÅr + 1, 12, 31)
                    trygdesats = BigDecimal("26.2")
                    trygdeavgiftsbeløpMd = BigDecimal(11790)
                }
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.of(iÅr + 2, 1, 1)
                    periodeTil = LocalDate.of(iÅr + 2, 12, 31)
                    trygdesats = null
                    trygdeavgiftsbeløpMd = BigDecimal(700)
                    beregningsregel = Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL
                }
            }
            vilkaarsresultat {
                vilkaar = Vilkaar.FTRL_2_8_NÆR_TILKNYTNING_NORGE
                begrunnelse(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN.kode)
            }
        }
        mockHappyCase(Case.paragraf_2_8, behandlingsresultat)

        innvilgelseFtrlMapper.mapYrkesaktivFrivillig(lagBrevbestilling()).apply {
            minstebelopAar shouldBe iÅr
            trygdeavgiftFørsteÅr.shouldNotBeNull().år shouldBe iÅr + 1
        }
    }

    @ParameterizedTest
    @EnumSource(Avgiftsberegningsregel::class)
    fun `mapYrkesaktivFrivillig tar bare med inneværende år når begge årene beregnes etter samme regel`(regel: Avgiftsberegningsregel) {
        unleash.enableAll()
        val iÅr = LocalDate.now().year
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = 1L
            nyVurderingBakgrunn = "NYE_OPPLYSNINGER"
            behandling {
                fagsak = DokgenTestData.lagFagsak()
                mottatteOpplysninger { soeknad { landkoder("AT") } }
            }
            medlemskapsperiode {
                fom = LocalDate.of(iÅr, 1, 1)
                tom = LocalDate.of(iÅr + 1, 12, 31)
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                listOf(iÅr, iÅr + 1).forEach { år ->
                    trygdeavgiftsperiode {
                        periodeFra = LocalDate.of(år, 1, 1)
                        periodeTil = LocalDate.of(år, 12, 31)
                        trygdesats = if (regel == Avgiftsberegningsregel.ORDINÆR) BigDecimal("26.2") else null
                        trygdeavgiftsbeløpMd = if (regel == Avgiftsberegningsregel.MINSTEBELØP) BigDecimal.ZERO else BigDecimal(3000 + år)
                        beregningsregel = regel
                    }
                }
            }
            vilkaarsresultat {
                vilkaar = Vilkaar.FTRL_2_8_NÆR_TILKNYTNING_NORGE
                begrunnelse(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN.kode)
            }
        }
        mockHappyCase(Case.paragraf_2_8, behandlingsresultat)

        innvilgelseFtrlMapper.mapYrkesaktivFrivillig(lagBrevbestilling()).apply {
            trygdeavgiftFørsteÅr.shouldNotBeNull().run {
                beregningsregelForVisning shouldBe regel
                avgiftsperioder.map { it.fom.year } shouldContainExactly listOf(iÅr)
            }
            trygdeavgiftAndreÅr.shouldBeNull()
        }
    }

    private fun lagBehandlingsresultatMedBeregningsregel(
        regel: Avgiftsberegningsregel,
        trygdedekning: Trygdedekninger = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER,
        avgiftsdeler: List<Avgiftsdel?> = listOf(null)
    ): Behandlingsresultat =
        Behandlingsresultat.forTest {
            id = 1L
            nyVurderingBakgrunn = "NYE_OPPLYSNINGER"
            behandling {
                fagsak = DokgenTestData.lagFagsak()
                mottatteOpplysninger { soeknad { landkoder("AT") } }
            }
            medlemskapsperiode {
                fom = LocalDate.EPOCH.plusMonths(1)
                tom = LocalDate.EPOCH.plusMonths(4)
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                this.trygdedekning = trygdedekning
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                avgiftsdeler.forEach { del ->
                    trygdeavgiftsperiode {
                        periodeFra = LocalDate.EPOCH.plusMonths(1)
                        periodeTil = LocalDate.EPOCH.plusMonths(4)
                        trygdesats = null
                        trygdeavgiftsbeløpMd = if (del == Avgiftsdel.PENSJON) BigDecimal.ONE else BigDecimal.ZERO
                        beregningsregel = regel
                        avgiftsdel = del
                        grunnlagSkatteforholdTilNorge { skatteplikttype = Skatteplikttype.SKATTEPLIKTIG }
                        grunnlagInntekstperiode {
                            type = Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE
                            arbeidsgiversavgiftBetalesTilSkatt = true
                        }
                    }
                }
            }
            vilkaarsresultat {
                vilkaar = Vilkaar.FTRL_2_8_NÆR_TILKNYTNING_NORGE
                begrunnelseFritekst = VILKAAR_BEGRUNNELSE_FRITEKST
                begrunnelse(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN.kode)
            }
        }

    companion object {
        const val BEGRUNNELSE_FRITEKST = "<p>Begrunnelse fritekst</p>"
        const val TRYGDEAVGIFT_FRITEKST = "<p>Trygdeavgift fritekst</p>"
        const val VILKAAR_BEGRUNNELSE_FRITEKST = "<p>Vilkårresultat begrunnelse fritekst</p>"
        const val SAKSBEHANDLER_NAVN = "Fetter Anton"
        const val ARBEIDSGIVER_NAVN = "Bang Hansen"
        const val SAKSNUMMER = "MEL-123"

        enum class Case {
            paragraf_2_7,
            paragraf_2_8
        }
    }

    private val InnvilgelseFtrlYrkesaktivFrivillig.avgiftsperioderIBrevet
        get() = trygdeavgiftFørsteÅr?.avgiftsperioder.orEmpty() + trygdeavgiftAndreÅr?.avgiftsperioder.orEmpty()
}
