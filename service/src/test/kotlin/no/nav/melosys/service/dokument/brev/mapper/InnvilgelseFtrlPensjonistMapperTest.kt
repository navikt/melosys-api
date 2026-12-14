package no.nav.melosys.service.dokument.brev.mapper

import io.getunleash.FakeUnleash
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldContainOnly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import no.nav.melosys.domain.*
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel
import no.nav.melosys.domain.avgift.Avgiftsdel
import no.nav.melosys.domain.avklartefakta.AvklartVirksomhet
import no.nav.melosys.domain.brev.InnvilgelseFtrlYrkesaktivFrivilligBrevbestilling
import no.nav.melosys.domain.kodeverk.*
import no.nav.melosys.domain.kodeverk.begrunnelser.folketrygdloven.Ftrl_2_8_naer_tilknytning_norge_begrunnelser
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstema
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstyper
import no.nav.melosys.domain.kodeverk.yrker.Yrkesaktivitetstyper
import no.nav.melosys.domain.mottatteopplysninger.SøknadIkkeYrkesaktiv
import no.nav.melosys.domain.mottatteopplysninger.SøknadNorgeEllerUtenforEØS
import no.nav.melosys.domain.mottatteopplysninger.data.Soeknadsland
import no.nav.melosys.exception.FunksjonellException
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
internal class InnvilgelseFtrlPensjonistMapperTest {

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
    fun `mapPensjonistPliktig populerer felter TOGGLE på`() {
        unleash.enableAll()
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = 1L
            behandling {
                id = 1L
                tema = Behandlingstema.PENSJONIST
                fagsak {
                    saksnummer = SAKSNUMMER
                    tema = Sakstemaer.TRYGDEAVGIFT
                    type = Sakstyper.FTRL
                }
                mottatteOpplysninger {
                    mottatteOpplysningerData = SøknadNorgeEllerUtenforEØS().apply {
                        soeknadsland = Soeknadsland(listOf("AT"), false)
                        trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_B_PENSJON
                    }
                }
            }
            medlemskapsperiode {
                fom = nå.minusYears(1).withMonth(1)
                tom = nå.minusYears(1).withMonth(8)
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_1
                trygdeavgiftsperiode {
                    periodeFra = nå.minusYears(1).withMonth(1)
                    periodeTil = nå.minusYears(1).withMonth(4)
                    trygdesats = BigDecimal.ZERO
                    trygdeavgiftsbeløpMd = BigDecimal(0.0)
                    grunnlagInntekstperiode {
                        fomDato = nå.minusYears(1).withMonth(1)
                        tomDato = nå.withMonth(4)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
                trygdeavgiftsperiode {
                    periodeFra = nå.minusYears(1).withMonth(5)
                    periodeTil = nå.withMonth(8)
                    trygdesats = BigDecimal(0.05)
                    trygdeavgiftsbeløpMd = BigDecimal(500.0)
                    grunnlagInntekstperiode {
                        fomDato = nå.minusYears(1).withMonth(1)
                        tomDato = nå.withMonth(4)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
            }
            innledningFritekst = INNLEDNING_FRITEKST
            begrunnelseFritekst = BEGRUNNELSE_FRITEKST
            trygdeavgiftFritekst = TRYGDEAVGIFT_FRITEKST
            nyVurderingBakgrunn = "NYE_OPPLYSNINGER"
            vilkaarsresultat {
                vilkaar = Vilkaar.FTRL_2_2_INNRETNING_NATURRESSURSER
                begrunnelseFritekst = "<p>Vilkårresultat begrunnelse fritekst</p>"
            }
        }

        mockHappyCase(behandlingsresultat)

        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat
        every { mockBehandlingsresultatService.hentBehandlingsresultat(ofType()) } returns behandlingsresultat

        innvilgelseFtrlMapper.mapPensjonistPliktig(lagBrevbestilling()).shouldNotBeNull()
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
                datoMottatt.shouldBe(nå)
                innledningFritekst.shouldBe(INNLEDNING_FRITEKST)
                begrunnelseFritekst.shouldBe(BEGRUNNELSE_FRITEKST)
                trygdeavgiftFritekst.shouldBe(TRYGDEAVGIFT_FRITEKST)
                trygdeavgiftFørsteÅr.shouldNotBeNull().avgiftsperioder.shouldHaveSize(2)
                medlemskapsperiode.shouldNotBeNull().apply {
                    innvilgelsesResultat.shouldBe(InnvilgelsesResultat.INNVILGET)
                }
                bestemmelse.shouldBe(Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_1)
                flereLandUkjentHvilke.shouldBeFalse()
                land.shouldContainOnly(Landkoder.AT.beskrivelse)
                ukjentSluttdatoMedlemskapsperiode.shouldBeTrue()
                harMedlemskapsperioderIForegåendeÅr.shouldBeTrue()
                harKunMedlemskapsperioderIForegåendeÅr.shouldBeTrue()
            }
    }

    @Test
    fun `mapPensjonistPliktig populerer felter TOGGLE av`() {
        unleash.disableAll()
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = 1L
            behandling {
                id = 1L
                tema = Behandlingstema.PENSJONIST
                fagsak {
                    saksnummer = SAKSNUMMER
                    tema = Sakstemaer.TRYGDEAVGIFT
                    type = Sakstyper.FTRL
                }
                mottatteOpplysninger {
                    mottatteOpplysningerData = SøknadNorgeEllerUtenforEØS().apply {
                        soeknadsland = Soeknadsland(listOf("AT"), false)
                        trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_B_PENSJON
                    }
                }
            }
            medlemskapsperiode {
                fom = nå.minusYears(1).withMonth(1)
                tom = nå.withMonth(4)
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_1
                trygdeavgiftsperiode {
                    periodeFra = nå.minusYears(1).withMonth(1)
                    periodeTil = nå.withMonth(4)
                    trygdesats = BigDecimal.ZERO
                    trygdeavgiftsbeløpMd = BigDecimal(0.0)
                    grunnlagInntekstperiode {
                        fomDato = nå.minusYears(1).withMonth(1)
                        tomDato = nå.withMonth(4)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
                trygdeavgiftsperiode {
                    periodeFra = nå.minusYears(1).withMonth(5)
                    periodeTil = nå.withMonth(8)
                    trygdesats = BigDecimal(0.05)
                    trygdeavgiftsbeløpMd = BigDecimal(500.0)
                    grunnlagInntekstperiode {
                        fomDato = nå.minusYears(1).withMonth(1)
                        tomDato = nå.withMonth(4)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
            }
            innledningFritekst = INNLEDNING_FRITEKST
            begrunnelseFritekst = BEGRUNNELSE_FRITEKST
            trygdeavgiftFritekst = TRYGDEAVGIFT_FRITEKST
            nyVurderingBakgrunn = "NYE_OPPLYSNINGER"
            vilkaarsresultat {
                vilkaar = Vilkaar.FTRL_2_2_INNRETNING_NATURRESSURSER
                begrunnelseFritekst = "<p>Vilkårresultat begrunnelse fritekst</p>"
            }
        }

        mockHappyCase(behandlingsresultat)

        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat
        every { mockBehandlingsresultatService.hentBehandlingsresultat(ofType()) } returns behandlingsresultat

        innvilgelseFtrlMapper.mapPensjonistPliktig(lagBrevbestilling()).shouldNotBeNull()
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
                datoMottatt.shouldBe(nå)
                innledningFritekst.shouldBe(INNLEDNING_FRITEKST)
                begrunnelseFritekst.shouldBe(BEGRUNNELSE_FRITEKST)
                trygdeavgiftFritekst.shouldBe(TRYGDEAVGIFT_FRITEKST)
                trygdeavgiftFørsteÅr.shouldNotBeNull().avgiftsperioder.shouldHaveSize(2)
                medlemskapsperiode.shouldNotBeNull().apply {
                    innvilgelsesResultat.shouldBe(InnvilgelsesResultat.INNVILGET)
                }
                bestemmelse.shouldBe(Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_1)
                flereLandUkjentHvilke.shouldBeFalse()
                land.shouldContainOnly(Landkoder.AT.beskrivelse)
                ukjentSluttdatoMedlemskapsperiode.shouldBeTrue()
                harMedlemskapsperioderIForegåendeÅr.shouldBeFalse()
            }
    }

    @Test
    fun `mapPensjonistFrivillig populerer felter TOGGLE på`() {
        unleash.enableAll()
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = 1L
            behandling {
                id = 1L
                tema = Behandlingstema.PENSJONIST
                fagsak {
                    saksnummer = SAKSNUMMER
                    tema = Sakstemaer.TRYGDEAVGIFT
                    type = Sakstyper.FTRL
                }
                mottatteOpplysninger {
                    mottatteOpplysningerData = SøknadNorgeEllerUtenforEØS().apply {
                        soeknadsland = Soeknadsland(listOf("AT"), false)
                        trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_B_PENSJON
                    }
                }
            }
            medlemskapsperiode {
                fom = nå.minusYears(1).withMonth(1)
                tom = nå.withMonth(4)
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    periodeFra = nå.minusYears(1).withMonth(1)
                    periodeTil = nå.withMonth(4)
                    trygdesats = BigDecimal.ZERO
                    trygdeavgiftsbeløpMd = BigDecimal(0.0)
                    grunnlagInntekstperiode {
                        fomDato = nå.minusYears(1).withMonth(1)
                        tomDato = nå.withMonth(4)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
                trygdeavgiftsperiode {
                    periodeFra = nå.minusYears(1).withMonth(5)
                    periodeTil = nå.withMonth(8)
                    trygdesats = BigDecimal(0.05)
                    trygdeavgiftsbeløpMd = BigDecimal(500.0)
                    grunnlagInntekstperiode {
                        fomDato = nå.minusYears(1).withMonth(1)
                        tomDato = nå.withMonth(4)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
            }
            innledningFritekst = INNLEDNING_FRITEKST
            begrunnelseFritekst = BEGRUNNELSE_FRITEKST
            trygdeavgiftFritekst = TRYGDEAVGIFT_FRITEKST
            nyVurderingBakgrunn = "NYE_OPPLYSNINGER"
            vilkaarsresultat {
                vilkaar = Vilkaar.FTRL_2_8_NÆR_TILKNYTNING_NORGE
                begrunnelseFritekst = "<p>Vilkårresultat begrunnelse fritekst</p>"
                begrunnelse(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN.kode)
            }
        }

        mockHappyCase(behandlingsresultat)

        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat
        every { mockBehandlingsresultatService.hentBehandlingsresultat(ofType()) } returns behandlingsresultat

        innvilgelseFtrlMapper.mapPensjonistFrivillig(lagBrevbestilling()).shouldNotBeNull()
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
                datoMottatt.shouldBe(nå)
                innledningFritekst.shouldBe(INNLEDNING_FRITEKST)
                begrunnelseFritekst.shouldBe(BEGRUNNELSE_FRITEKST)
                trygdeavgiftFritekst.shouldBe(TRYGDEAVGIFT_FRITEKST)
                trygdeavgiftFørsteÅr.shouldNotBeNull().avgiftsperioder.shouldHaveSize(2)
                medlemskapsperioder.shouldHaveSize(1).first().apply {
                    innvilgelsesResultat.shouldBe(InnvilgelsesResultat.INNVILGET)
                }
                bestemmelse.shouldBe(Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8)
                avslåttMedlemskapsIPensjonsdel.shouldBe(false)
                avslåttMedlemskapsIPensjonsdelMenIkkeHelsedel.shouldBe(false)
                begrunnelse.shouldBe(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN)
                begrunnelseAnnenGrunnFritekst.shouldBe("<p>Vilkårresultat begrunnelse fritekst</p>")
                flereLandUkjentHvilke.shouldBeFalse()
                land.shouldContainOnly(Landkoder.AT.beskrivelse)
                ukjentSluttdatoMedlemskapsperiode.shouldBeTrue()
                harMedlemskapsperioderIForegåendeÅr.shouldBeTrue()
            }
    }

    @Test
    fun `mapPensjonistFrivillig populerer felter TOGGLE av`() {
        unleash.disableAll()
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = 1L
            behandling {
                id = 1L
                tema = Behandlingstema.PENSJONIST
                fagsak {
                    saksnummer = SAKSNUMMER
                    tema = Sakstemaer.TRYGDEAVGIFT
                    type = Sakstyper.FTRL
                }
                mottatteOpplysninger {
                    mottatteOpplysningerData = SøknadNorgeEllerUtenforEØS().apply {
                        soeknadsland = Soeknadsland(listOf("AT"), false)
                        trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_B_PENSJON
                    }
                }
            }
            medlemskapsperiode {
                fom = nå.minusYears(1).withMonth(1)
                tom = nå.withMonth(4)
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    periodeFra = nå.minusYears(1).withMonth(1)
                    periodeTil = nå.withMonth(4)
                    trygdesats = BigDecimal.ZERO
                    trygdeavgiftsbeløpMd = BigDecimal(0.0)
                    grunnlagInntekstperiode {
                        fomDato = nå.minusYears(1).withMonth(1)
                        tomDato = nå.withMonth(4)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
                trygdeavgiftsperiode {
                    periodeFra = nå.minusYears(1).withMonth(5)
                    periodeTil = nå.withMonth(8)
                    trygdesats = BigDecimal(0.05)
                    trygdeavgiftsbeløpMd = BigDecimal(500.0)
                    grunnlagInntekstperiode {
                        fomDato = nå.minusYears(1).withMonth(1)
                        tomDato = nå.withMonth(4)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
            }
            innledningFritekst = INNLEDNING_FRITEKST
            begrunnelseFritekst = BEGRUNNELSE_FRITEKST
            trygdeavgiftFritekst = TRYGDEAVGIFT_FRITEKST
            nyVurderingBakgrunn = "NYE_OPPLYSNINGER"
            vilkaarsresultat {
                vilkaar = Vilkaar.FTRL_2_8_NÆR_TILKNYTNING_NORGE
                begrunnelseFritekst = "<p>Vilkårresultat begrunnelse fritekst</p>"
                begrunnelse(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN.kode)
            }
        }

        mockHappyCase(behandlingsresultat)

        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat
        every { mockBehandlingsresultatService.hentBehandlingsresultat(ofType()) } returns behandlingsresultat

        innvilgelseFtrlMapper.mapPensjonistFrivillig(lagBrevbestilling()).shouldNotBeNull()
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
                datoMottatt.shouldBe(nå)
                innledningFritekst.shouldBe(INNLEDNING_FRITEKST)
                begrunnelseFritekst.shouldBe(BEGRUNNELSE_FRITEKST)
                trygdeavgiftFritekst.shouldBe(TRYGDEAVGIFT_FRITEKST)
                trygdeavgiftFørsteÅr.shouldNotBeNull().avgiftsperioder.shouldHaveSize(2)
                medlemskapsperioder.shouldHaveSize(1).first().apply {
                    innvilgelsesResultat.shouldBe(InnvilgelsesResultat.INNVILGET)
                }
                bestemmelse.shouldBe(Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8)
                avslåttMedlemskapsIPensjonsdel.shouldBe(false)
                avslåttMedlemskapsIPensjonsdelMenIkkeHelsedel.shouldBe(false)
                begrunnelse.shouldBe(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN)
                begrunnelseAnnenGrunnFritekst.shouldBe("<p>Vilkårresultat begrunnelse fritekst</p>")
                flereLandUkjentHvilke.shouldBeFalse()
                land.shouldContainOnly(Landkoder.AT.beskrivelse)
                ukjentSluttdatoMedlemskapsperiode.shouldBeTrue()
                harMedlemskapsperioderIForegåendeÅr.shouldBeFalse()
            }
    }

    @Test
    fun `mapPensjonistFrivillig gir forståelig feil når mottatteopplysningene ikke er SøknadNorgeEllerUtenforEØS`() {
        val behandlingsresultat = lagPensjonistBehandlingsresultatMedBeregningsregel(
            Medlemskapstyper.FRIVILLIG, Avgiftsberegningsregel.ORDINÆR
        ).apply {
            hentBehandling().hentMottatteOpplysninger().apply {
                type = Mottatteopplysningertyper.SØKNAD_IKKE_YRKESAKTIV
                mottatteOpplysningerData = SøknadIkkeYrkesaktiv()
            }
        }
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat

        shouldThrow<FunksjonellException> {
            innvilgelseFtrlMapper.mapPensjonistFrivillig(lagBrevbestilling())
        }.message.shouldContain("Opplysningene passer ikke til behandlingstemaet")
    }

    @ParameterizedTest
    @EnumSource(Avgiftsberegningsregel::class)
    fun `mapPensjonistFrivillig sender beregningsregelen for visning av året`(regel: Avgiftsberegningsregel) {
        val behandlingsresultat = lagPensjonistBehandlingsresultatMedBeregningsregel(Medlemskapstyper.FRIVILLIG, regel)
        mockHappyCase(behandlingsresultat)

        innvilgelseFtrlMapper.mapPensjonistFrivillig(lagBrevbestilling()).trygdeavgiftFørsteÅr.shouldNotBeNull()
            .beregningsregelForVisning shouldBe regel
    }

    @Test
    fun `mapPensjonistFrivillig sender avgiftsdel når 25 prosent-regelen splitter helse- og pensjonsdel`() {
        val behandlingsresultat = lagPensjonistBehandlingsresultatMedBeregningsregel(
            Medlemskapstyper.FRIVILLIG, Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL, listOf(Avgiftsdel.HELSE, Avgiftsdel.PENSJON)
        )
        mockHappyCase(behandlingsresultat)

        innvilgelseFtrlMapper.mapPensjonistFrivillig(lagBrevbestilling()).trygdeavgiftFørsteÅr.shouldNotBeNull().apply {
            avgiftsperioder.map { it.avgiftsdel }.shouldContainExactlyInAnyOrder(Avgiftsdel.HELSE, Avgiftsdel.PENSJON)
            avgiftsperioder.map { it.trygdedekning }
                .shouldContainOnly(Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER)
            avgiftPerAvgiftsdel.map { it.avgiftsdel }.shouldContainExactly(Avgiftsdel.HELSE, Avgiftsdel.PENSJON)
        }
    }

    @ParameterizedTest
    @EnumSource(Avgiftsberegningsregel::class)
    fun `mapPensjonistPliktig sender beregningsregelen for visning av året`(regel: Avgiftsberegningsregel) {
        val behandlingsresultat = lagPensjonistBehandlingsresultatMedBeregningsregel(Medlemskapstyper.PLIKTIG, regel)
        mockHappyCase(behandlingsresultat)

        innvilgelseFtrlMapper.mapPensjonistPliktig(lagBrevbestilling()).trygdeavgiftFørsteÅr.shouldNotBeNull()
            .beregningsregelForVisning shouldBe regel
    }

    @Test
    fun `mapPensjonistPliktig skattepliktig uten inntekt gir ingen trygdeavgift per år og feiler ikke`() {
        // Gjenskaper prod-tilfellet: trygdeavgiftsperiodene lages av skattepliktig-snarveien og har ikke inntektsgrunnlag
        val behandlingsresultat = lagPensjonistBehandlingsresultatMedBeregningsregel(
            Medlemskapstyper.PLIKTIG, Avgiftsberegningsregel.ORDINÆR
        ).apply {
            val medlemskapsperiode = medlemskapsperioder.single()
            medlemskapsperiode.trygdeavgiftsperioder.clear()
            medlemskapsperiode.trygdeavgiftsperioder.addAll(SkattepliktigTrygdeavgiftsperiodeSplitter.splittPåÅr(medlemskapsperiode))
            trygdeavgiftsperioder.shouldHaveSize(2)
            trygdeavgiftsperioder.forEach { it.grunnlagInntekstperiode.shouldBeNull() }
        }
        mockHappyCase(behandlingsresultat)

        innvilgelseFtrlMapper.mapPensjonistPliktig(lagBrevbestilling()).apply {
            trygdeavgiftFørsteÅr.shouldBeNull()
            trygdeavgiftAndreÅr.shouldBeNull()
            trygdeavgiftMottaker shouldBe Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_SKATT
        }
    }

    @Test
    fun `mapPensjonistPliktig tar med inneværende år og året etter, og minstebeløpet for inneværende år`() {
        unleash.enableAll()
        val iÅr = LocalDate.now().year
        every { minstebeløpService.hentMinstebeløp(iÅr) } returns MinstebeløpResponse(iÅr, BigDecimal(99650))
        val behandlingsresultat = lagPensjonistBehandlingsresultatMedToÅr(Medlemskapstyper.PLIKTIG, iÅr)
        mockHappyCase(behandlingsresultat)

        innvilgelseFtrlMapper.mapPensjonistPliktig(lagBrevbestilling()).apply {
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

    @Test
    fun `mapPensjonistFrivillig tar med inneværende år og året etter, og minstebeløpet for inneværende år`() {
        unleash.enableAll()
        val iÅr = LocalDate.now().year
        every { minstebeløpService.hentMinstebeløp(iÅr) } returns MinstebeløpResponse(iÅr, BigDecimal(99650))
        val behandlingsresultat = lagPensjonistBehandlingsresultatMedToÅr(Medlemskapstyper.FRIVILLIG, iÅr)
        mockHappyCase(behandlingsresultat)

        innvilgelseFtrlMapper.mapPensjonistFrivillig(lagBrevbestilling()).apply {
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

    private fun lagPensjonistBehandlingsresultatMedToÅr(
        medlemskapsType: Medlemskapstyper,
        iÅr: Int
    ): Behandlingsresultat = Behandlingsresultat.forTest {
        id = 1L
        nyVurderingBakgrunn = "NYE_OPPLYSNINGER"
        behandling {
            id = 1L
            tema = Behandlingstema.PENSJONIST
            fagsak {
                saksnummer = SAKSNUMMER
                tema = Sakstemaer.TRYGDEAVGIFT
                type = Sakstyper.FTRL
            }
            mottatteOpplysninger {
                mottatteOpplysningerData = SøknadNorgeEllerUtenforEØS().apply {
                    soeknadsland = Soeknadsland(listOf("AT"), false)
                    trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_B_PENSJON
                }
            }
        }
        medlemskapsperiode {
            fom = LocalDate.of(iÅr, 10, 1)
            tom = LocalDate.of(iÅr + 2, 12, 31)
            innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
            medlemskapstype = medlemskapsType
            trygdedekning = if (medlemskapsType == Medlemskapstyper.PLIKTIG) Trygdedekninger.FULL_DEKNING_FTRL
            else Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
            bestemmelse = if (medlemskapsType == Medlemskapstyper.PLIKTIG) Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_1
            else Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8_FØRSTE_LEDD_D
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
                    trygdesats = BigDecimal("5.1")
                    trygdeavgiftsbeløpMd = BigDecimal(1500 + år)
                }
            }
        }
    }

    private fun lagPensjonistBehandlingsresultatMedBeregningsregel(
        medlemskapsType: Medlemskapstyper,
        regel: Avgiftsberegningsregel,
        avgiftsdeler: List<Avgiftsdel?> = listOf(null)
    ): Behandlingsresultat = Behandlingsresultat.forTest {
        id = 1L
        behandling {
            id = 1L
            tema = Behandlingstema.PENSJONIST
            fagsak {
                saksnummer = SAKSNUMMER
                tema = Sakstemaer.TRYGDEAVGIFT
                type = Sakstyper.FTRL
            }
            mottatteOpplysninger {
                mottatteOpplysningerData = SøknadNorgeEllerUtenforEØS().apply {
                    soeknadsland = Soeknadsland(listOf("AT"), false)
                    trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_B_PENSJON
                }
            }
        }
        medlemskapsperiode {
            fom = nå.minusYears(1).withMonth(1)
            tom = nå.withMonth(4)
            innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
            medlemskapstype = medlemskapsType
            trygdedekning = if (medlemskapsType == Medlemskapstyper.PLIKTIG) Trygdedekninger.FULL_DEKNING_FTRL
                else Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
            bestemmelse = if (medlemskapsType == Medlemskapstyper.PLIKTIG) Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_1
                else Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8_FØRSTE_LEDD_D
            avgiftsdeler.forEach { del ->
                trygdeavgiftsperiode {
                    periodeFra = nå.minusYears(1).withMonth(1)
                    periodeTil = nå.withMonth(4)
                    trygdesats = BigDecimal(0.05)
                    trygdeavgiftsbeløpMd = if (del == Avgiftsdel.PENSJON) BigDecimal(200.0) else BigDecimal(500.0)
                    beregningsregel = regel
                    avgiftsdel = del
                    grunnlagInntekstperiode {
                        fomDato = nå.minusYears(1).withMonth(1)
                        tomDato = nå.withMonth(4)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
            }
        }
        innledningFritekst = INNLEDNING_FRITEKST
        begrunnelseFritekst = BEGRUNNELSE_FRITEKST
        trygdeavgiftFritekst = TRYGDEAVGIFT_FRITEKST
        nyVurderingBakgrunn = "NYE_OPPLYSNINGER"
        vilkaarsresultat {
            vilkaar = Vilkaar.FTRL_2_8_NÆR_TILKNYTNING_NORGE
            begrunnelseFritekst = "<p>Vilkårresultat begrunnelse fritekst</p>"
            begrunnelse(Ftrl_2_8_naer_tilknytning_norge_begrunnelser.ANNEN_GRUNN.kode)
        }
    }

    private fun lagBrevbestilling(): InnvilgelseFtrlYrkesaktivFrivilligBrevbestilling {
        return InnvilgelseFtrlYrkesaktivFrivilligBrevbestilling.Builder()
            .medBehandling(DokgenTestData.lagBehandling())
            .medPersonDokument(DokgenTestData.lagPersondata())
            .medPersonMottaker(DokgenTestData.lagPersondata())
            .medForsendelseMottatt(Instant.now())
            .medBegrunnelseFritekst(BEGRUNNELSE_FRITEKST)
            .medTrygdeavgiftFritekst(TRYGDEAVGIFT_FRITEKST)
            .medSaksbehandlerNavn(SAKSBEHANDLER_NAVN)
            .medNyVurderingBakgrunn("NYE_OPPLYSNINGER")
            .build()
    }


    private fun lagAvklarteVirksomheter(): List<AvklartVirksomhet> = listOf(
        AvklartVirksomhet(
            ARBEIDSGIVER_NAVN,
            "987654321",
            BrevDataTestUtils.lagStrukturertAdresse(),
            Yrkesaktivitetstyper.LOENNET_ARBEID
        )
    )


    private fun mockHappyCase(behandlingsresultat: Behandlingsresultat) {
        every { mockAvklarteVirksomheterService.hentNorskeArbeidsgivere(ofType()) } returns lagAvklarteVirksomheter()
        every { mockAvklarteVirksomheterService.hentUtenlandskeVirksomheter(ofType()) } returns emptyList()
        every { mockAvklarteVirksomheterService.hentNorskeSelvstendigeForetak(ofType()) } returns emptyList()
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat
        every { mockDokgenMapperDatahenter.hentLandnavnFraLandkode(Landkoder.AT.kode) } returns Landkoder.AT.beskrivelse
        every { mockDokgenMapperDatahenter.hentFullmektigNavn(any(), any()) } returns null
        every { mockBehandlingsresultatService.hentBehandlingsresultat(ofType()) } returns behandlingsresultat
        every { mockAvklartUkjentSluttdatoMedlemskapsperiodeService.hentUkjentSluttdatoMedlemskapsperiode(any()) } returns true
    }

    companion object {
        private val nå: LocalDate = LocalDate.now()
        const val INNLEDNING_FRITEKST = "<p>Innledning fritekst</p>"
        const val BEGRUNNELSE_FRITEKST = "<p>Begrunnelse fritekst</p>"
        const val TRYGDEAVGIFT_FRITEKST = "<p>Trygdeavgift fritekst</p>"
        const val SAKSBEHANDLER_NAVN = "Fetter Anton"
        const val ARBEIDSGIVER_NAVN = "Bang Hansen"
        const val SAKSNUMMER = "MEL-123"
    }
}
