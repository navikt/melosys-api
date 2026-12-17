package no.nav.melosys.service.dokument.brev.mapper


import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.comparables.shouldBeEqualComparingTo
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import no.nav.melosys.domain.*
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel
import no.nav.melosys.domain.avgift.Avgiftsdel
import no.nav.melosys.domain.avgift.Penger
import no.nav.melosys.domain.avgift.Trygdeavgiftsperiode
import no.nav.melosys.domain.avgift.TrygdeavgiftsperiodeGrunnlag
import no.nav.melosys.domain.avgift.forTest
import no.nav.melosys.domain.avgift.inntektForTest
import no.nav.melosys.domain.avgift.skatteforholdForTest
import no.nav.melosys.domain.brev.ÅrsavregningVedtakBrevBestilling
import no.nav.melosys.domain.dokument.personDokumentForTest
import no.nav.melosys.domain.helseutgiftdekkesperiode.HelseutgiftDekkesPeriode
import no.nav.melosys.domain.kodeverk.*
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstema
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstyper
import no.nav.melosys.domain.kodeverk.lovvalgsbestemmelser.Lovvalgbestemmelser_883_2004
import no.nav.melosys.exception.FunksjonellException
import no.nav.melosys.integrasjon.dokgen.dto.SvarAlternativ
import no.nav.melosys.integrasjon.dokgen.dto.ÅrsavregningVedtaksbrev
import no.nav.melosys.integrasjon.trygdeavgift.dto.MinstebeløpResponse
import no.nav.melosys.integrasjon.trygdeavgift.dto.NOK
import no.nav.melosys.service.SaksbehandlingDataFactory.lagBehandling
import no.nav.melosys.service.avgift.MinstebeløpService
import no.nav.melosys.service.avgift.TrygdeavgiftsberegningService
import no.nav.melosys.service.avgift.aarsavregning.HelseutgiftDekkesPeriodeForAvgift
import no.nav.melosys.service.avgift.aarsavregning.MedlemskapsperiodeForAvgift
import no.nav.melosys.service.avgift.aarsavregning.Trygdeavgiftsgrunnlag
import no.nav.melosys.service.avgift.aarsavregning.ÅrsavregningModel
import no.nav.melosys.service.avgift.aarsavregning.ÅrsavregningService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.math.BigDecimal
import java.time.LocalDate
import java.util.stream.Stream


@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@ExtendWith(MockKExtension::class)
class ÅrsavregningVedtakMapperTest {
    @MockK
    private lateinit var årsavregningService: ÅrsavregningService

    @MockK
    private lateinit var trygdeavgiftsberegningService: TrygdeavgiftsberegningService

    @MockK
    private lateinit var minstebeløpService: MinstebeløpService

    private lateinit var mapper: ÅrsavregningVedtakMapper

    @BeforeEach
    fun setUp() {
        every { minstebeløpService.finnMinstebeløp(any()) } returns MinstebeløpResponse(2024, BigDecimal(7000))
        mapper = ÅrsavregningVedtakMapper(årsavregningService, trygdeavgiftsberegningService, minstebeløpService)
        every { trygdeavgiftsberegningService.finnFakturamottakerNavn(any()) } returns "Fakturamannen"
    }

    @Test
    fun `mapÅrsavregning kaster FunksjonellException når årsavregning ikke funnet`() {
        val brevbestilling = ÅrsavregningVedtakBrevBestilling.Builder()
            .medBehandling(lagBehandling())
            .build()
        val behandlingsresultat = lagBehandlingsresultat()

        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns null

        val exception = assertThrows<FunksjonellException> {
            mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)
        }

        exception.message shouldBe "Finner ingen årsavregning for behandling ${brevbestilling.behandlingId}"
    }

    @Test
    fun `mapÅrsavregning skal mappe til ÅrsavregningVedtaksbrev når det finnes en årsavregning, bruker skylder penger`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()

        val nyttTotalbeløp = BigDecimal(2000)
        val tidligereFakturertBeløp = BigDecimal(1000)

        val årsavregningModel = lagÅrsavregningModel(nyttTotalbeløp, tidligereFakturertBeløp)
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.shouldNotBeNull()
        behandlingsresultat.hentÅrsavregning().aar shouldBe result.årsavregningsår

        result.endeligTrygdeavgift[0] shouldBe ÅrsavregningVedtaksbrev.Avgiftsperiode(
            fom = LocalDate.of(2023, 1, 1),
            tom = LocalDate.of(2023, 12, 31),
            avgiftssats = BigDecimal(1000),
            trygdeavgift = BigDecimal("6000.00"),
            avgiftspliktigInntekt = BigDecimal(33600),
            inntektskilde = Inntektskildetype.INNTEKT_FRA_UTLANDET.beskrivelse,
            harSammenslåtteInntektskilder = false,
            trygdedekning = Trygdedekninger.FULL_DEKNING.name,
            arbeidsgiversavgiftBetalesTilSkatt = SvarAlternativ.JA,
            erSkattepliktig = true,
            beregningsregel = Avgiftsberegningsregel.ORDINÆR
        )
        result.forskuddsvisFakturertTrygdeavgift[0] shouldBe ÅrsavregningVedtaksbrev.Avgiftsperiode(
            fom = LocalDate.of(2023, 1, 1),
            tom = LocalDate.of(2023, 12, 31),
            avgiftssats = BigDecimal(900),
            trygdeavgift = BigDecimal("5400.00"),
            avgiftspliktigInntekt = BigDecimal(33600),
            inntektskilde = Inntektskildetype.INNTEKT_FRA_UTLANDET.beskrivelse,
            harSammenslåtteInntektskilder = false,
            trygdedekning = Trygdedekninger.FULL_DEKNING.name,
            arbeidsgiversavgiftBetalesTilSkatt = SvarAlternativ.NEI,
            erSkattepliktig = false,
            beregningsregel = Avgiftsberegningsregel.ORDINÆR
        )

        result.endeligTrygdeavgiftTotalbeløp shouldBe årsavregningModel.beregnetAvgiftBelop
        result.forskuddsvisFakturertTrygdeavgiftTotalbeløp shouldBe årsavregningModel.tidligereFakturertBeloep
        result.differansebeløp shouldBe BigDecimal(1000)
        result.minimumsbeløpForFakturering shouldBe BigDecimal(100)
        result.pliktigMedlemskap shouldBe false
        result.eøsEllerTrygdeavtale shouldBe true
        result.erPensjonist shouldBe false
        result.sakstype shouldBe Sakstyper.EU_EOS
    }

    @Test
    fun `mapÅrsavregning skal mappe til ÅrsavregningVedtaksbrev når det finnes en årsavregning, bruker får tilbake penger`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()

        val nyttTotalbeløp = BigDecimal(1000)
        val tidligereFakturertBeløp = BigDecimal(2000)

        val årsavregningModel = lagÅrsavregningModel(nyttTotalbeløp, tidligereFakturertBeløp)
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.shouldNotBeNull()

        result.endeligTrygdeavgiftTotalbeløp shouldBe årsavregningModel.beregnetAvgiftBelop
        result.forskuddsvisFakturertTrygdeavgiftTotalbeløp shouldBe årsavregningModel.tidligereFakturertBeloep
        result.differansebeløp shouldBe BigDecimal(-1000)
    }

    @Test
    fun `mapÅrsavregning skal mappe til ÅrsavregningVedtaksbrev når vi har delt grunnlag`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()

        val endeligAvgift = listOf(lagEndeligTrygdeavgiftsperiode())
        val tidligereAvgift = listOf(lagTidligereTrygdeavgiftsperiode())

        val grunnlagMedlemskap = Trygdeavgiftsgrunnlag(emptyList(), emptyList(), emptyList())


        // kun reelle verdier for (tidligereFakturertBeloep, innbetaltTrygdeavgift, beregnetAvgiftBelop, tilFaktureringBeloep)
        val årsavregningModel = ÅrsavregningModel(
            årsavregningID = 112,
            år = 2024,
            tidligereTrygdeavgiftsGrunnlag = grunnlagMedlemskap,
            tidligereAvgift = tidligereAvgift,
            nyttTrygdeavgiftsGrunnlag = grunnlagMedlemskap,
            endeligAvgift = endeligAvgift,
            tidligereFakturertBeloep = BigDecimal(2652),
            beregnetAvgiftBelop = BigDecimal(11699.91),
            tilFaktureringBeloep = BigDecimal(7047.91),
            harInnbetaltTrygdeavgift = true,
            innbetaltTrygdeavgift = BigDecimal(2000),
            manueltAvgiftBeloep = BigDecimal(0),
            endeligAvgiftValg = EndeligAvgiftValg.OPPLYSNINGER_ENDRET,
            tidligereInnbetaltTrygdeavgift = null,
            tidligereÅrsavregningmanueltAvgiftBeloep = null,
            harSkjoennsfastsattInntektsgrunnlag = false
        )

        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.shouldNotBeNull()

        result.endeligTrygdeavgiftTotalbeløp shouldBe årsavregningModel.beregnetAvgiftBelop
        result.forskuddsvisFakturertTrygdeavgiftTotalbeløp shouldBeEqualComparingTo BigDecimal(4652)
        result.differansebeløp shouldBe BigDecimal(7047.91)
        result.erNyÅrsavregning shouldBe false
    }

    @Test
    fun `mapÅrsavregning bruker tidligere betalt totalt når innbetalt ble lagt tilbake`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()

        val endeligAvgift = listOf(lagEndeligTrygdeavgiftsperiode())
        val tidligereAvgift = listOf(lagTidligereTrygdeavgiftsperiode())

        val grunnlagMedlemskap = Trygdeavgiftsgrunnlag(emptyList(), emptyList(), emptyList())


        // kun reelle verdier for (tidligereFakturertBeloep, innbetaltTrygdeavgift, beregnetAvgiftBelop, tilFaktureringBeloep)
        val årsavregningModel = ÅrsavregningModel(
            årsavregningID = 112,
            år = 2024,
            tidligereTrygdeavgiftsGrunnlag = grunnlagMedlemskap,
            tidligereAvgift = tidligereAvgift,
            nyttTrygdeavgiftsGrunnlag = grunnlagMedlemskap,
            endeligAvgift = endeligAvgift,
            tidligereFakturertBeloep = BigDecimal(2652),
            beregnetAvgiftBelop = BigDecimal(11699.91),
            tilFaktureringBeloep = BigDecimal(9047.91),
            // 11699.91 - 2652 - 2000 + 2000 lagt tilbake fra forrige årsavregning
            harInnbetaltTrygdeavgift = true,
            innbetaltTrygdeavgift = BigDecimal(2000),
            manueltAvgiftBeloep = BigDecimal(0),
            endeligAvgiftValg = EndeligAvgiftValg.OPPLYSNINGER_ENDRET,
            tidligereInnbetaltTrygdeavgift = null,
            tidligereÅrsavregningmanueltAvgiftBeloep = null,
            harSkjoennsfastsattInntektsgrunnlag = false
        )

        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.shouldNotBeNull()

        result.endeligTrygdeavgiftTotalbeløp shouldBe årsavregningModel.beregnetAvgiftBelop
        result.forskuddsvisFakturertTrygdeavgiftTotalbeløp shouldBeEqualComparingTo BigDecimal(2652)
        result.differansebeløp shouldBe BigDecimal(9047.91)
        result.erNyÅrsavregning shouldBe false
    }

    @Test
    fun `mapÅrsavregning skal mappe manuell årsavregning til ÅrsavregningVedtaksbrev når vi har delt grunnlag`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()

        val endeligAvgift = listOf(lagEndeligTrygdeavgiftsperiode())
        val tidligereAvgift = listOf(lagTidligereTrygdeavgiftsperiode())

        val grunnlagMedlemskap = Trygdeavgiftsgrunnlag(emptyList(), emptyList(), emptyList())


        // kun reelle verdier for (tidligereFakturertBeloep, innbetaltTrygdeavgift, nyttTotalbeloep, tilFaktureringBeloep)
        val årsavregningModel = ÅrsavregningModel(
            årsavregningID = 112,
            år = 2024,
            tidligereTrygdeavgiftsGrunnlag = grunnlagMedlemskap,
            tidligereAvgift = tidligereAvgift,
            nyttTrygdeavgiftsGrunnlag = grunnlagMedlemskap,
            endeligAvgift = endeligAvgift,
            tidligereFakturertBeloep = BigDecimal(2652),
            beregnetAvgiftBelop = BigDecimal(11699.91),
            tilFaktureringBeloep = BigDecimal(-3000),
            harInnbetaltTrygdeavgift = true,
            innbetaltTrygdeavgift = BigDecimal(2000),
            manueltAvgiftBeloep = BigDecimal(1652),
            endeligAvgiftValg = EndeligAvgiftValg.MANUELL_ENDELIG_AVGIFT,
            tidligereInnbetaltTrygdeavgift = null,
            tidligereÅrsavregningmanueltAvgiftBeloep = null,
            harSkjoennsfastsattInntektsgrunnlag = false
        )

        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.shouldNotBeNull()

        result.endeligTrygdeavgift shouldBe emptyList()
        result.endeligTrygdeavgiftTotalbeløp shouldBe årsavregningModel.manueltAvgiftBeloep
        result.forskuddsvisFakturertTrygdeavgiftTotalbeløp shouldBe BigDecimal(4652)
        result.differansebeløp shouldBe BigDecimal(-3000)
        result.erNyÅrsavregning shouldBe false
    }


    @Test
    fun `mapÅrsavregning setter erPensjonist true og sakstype når behandlingen gjelder en pensjonist`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata {
            behandling {
                tema = Behandlingstema.PENSJONIST
                fagsak { type = Sakstyper.EU_EOS }
            }
        }
        val årsavregningModel = lagÅrsavregningModel(BigDecimal(2000), BigDecimal(1000))
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.shouldNotBeNull()
        result.erPensjonist shouldBe true
        result.sakstype shouldBe Sakstyper.EU_EOS
    }

    @Test
    fun `mapÅrsavregningVedtak setter korrekt arbeidsgiversavgiftBetalesTilSkatt verdi`() {
        testArbeidsgiveravgiftBetalt(Medlemskapstyper.PLIKTIG, false, SvarAlternativ.IKKE_RELEVANT)
        testArbeidsgiveravgiftBetalt(Medlemskapstyper.FRIVILLIG, false, SvarAlternativ.NEI)
        testArbeidsgiveravgiftBetalt(Medlemskapstyper.FRIVILLIG, true, SvarAlternativ.JA)
    }

    @Test
    fun `mapÅrsavregning skal detektere automatisk re-årsavregning korrekt når tidligereBehandlingsresultat finnes`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata {
            årsavregning {
                aar = 2023
                tidligereBehandlingsresultat {
                    behandling {
                        id = 999L
                        type = Behandlingstyper.ÅRSAVREGNING
                    }
                    årsavregning {
                        aar = 2023
                    }
                }
            }
        }

        val årsavregningModel = lagÅrsavregningModel(BigDecimal(1000), BigDecimal(500))
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.shouldNotBeNull()
        result.erNyÅrsavregning shouldBe true
    }

    @Test
    fun `mapÅrsavregning skal ignorere tidligere årsavregning for annet år`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata {
            årsavregning {
                aar = 2023
                tidligereBehandlingsresultat {
                    behandling {
                        id = 999L
                        type = Behandlingstyper.ÅRSAVREGNING
                    }
                    årsavregning {
                        aar = 2022
                    }
                }
            }
        }

        val årsavregningModel = lagÅrsavregningModel(BigDecimal(1000), BigDecimal(500))
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.shouldNotBeNull()
        result.erNyÅrsavregning shouldBe false
    }

    @Test
    fun `mapÅrsavregning skal detektere automatisk førstegangshåndtering korrekt når ingen tidligere årsavregning finnes`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()

        val årsavregningModel = lagÅrsavregningModel(BigDecimal(1000), BigDecimal(500))
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.shouldNotBeNull()
        result.erNyÅrsavregning shouldBe false
    }

    @Test
    fun `mapÅrsavregning skal detektere manuell re-årsavregning korrekt når tidligereÅrsavregningmanueltAvgiftBeloep finnes`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()

        val endeligAvgift = listOf(lagEndeligTrygdeavgiftsperiode())
        val tidligereAvgift = listOf(lagTidligereTrygdeavgiftsperiode())

        val grunnlagMedlemskap = Trygdeavgiftsgrunnlag(emptyList(), emptyList(), emptyList())

        val årsavregningModel = ÅrsavregningModel(
            årsavregningID = 112,
            år = 2024,
            tidligereTrygdeavgiftsGrunnlag = grunnlagMedlemskap,
            tidligereAvgift = tidligereAvgift,
            nyttTrygdeavgiftsGrunnlag = grunnlagMedlemskap,
            endeligAvgift = endeligAvgift,
            tidligereFakturertBeloep = BigDecimal(2652),
            beregnetAvgiftBelop = BigDecimal(11699.91),
            tilFaktureringBeloep = BigDecimal(-3000),
            harInnbetaltTrygdeavgift = true,
            innbetaltTrygdeavgift = BigDecimal(2000),
            manueltAvgiftBeloep = BigDecimal(1652),
            endeligAvgiftValg = EndeligAvgiftValg.MANUELL_ENDELIG_AVGIFT,
            tidligereInnbetaltTrygdeavgift = null,
            tidligereÅrsavregningmanueltAvgiftBeloep = BigDecimal(1500), // Dette gjør at erNyÅrsavregning blir true
            harSkjoennsfastsattInntektsgrunnlag = false
        )

        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.shouldNotBeNull()
        result.erNyÅrsavregning shouldBe true
        result.endeligTrygdeavgift shouldBe emptyList()
        result.endeligTrygdeavgiftTotalbeløp shouldBe årsavregningModel.manueltAvgiftBeloep
    }


    @Test
    fun `mapÅrsavregning skal mappe trygdedekning fra helseutgiftDekkesPeriode når grunnlaget er helseutgift (EØS pensjonist)`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()

        val endeligAvgift = listOf(lagHelseutgiftTrygdeavgiftsperiode(trygdesats = BigDecimal(1000), trygdeavgiftsbeløpMd = BigDecimal(500)))
        val tidligereAvgift = listOf(lagHelseutgiftTrygdeavgiftsperiode(trygdesats = BigDecimal(900), trygdeavgiftsbeløpMd = BigDecimal(450)))

        val grunnlag = lagHelseutgiftGrunnlag()

        val årsavregningModel = lagÅrsavregningModel(
            beregnetAvgiftBelop = BigDecimal(2000),
            tidligereFakturertBeloep = BigDecimal(1000),
            endeligAvgift = endeligAvgift,
            tidligereAvgift = tidligereAvgift,
            tidligereGrunnlag = grunnlag,
            nyttGrunnlag = grunnlag,
        )
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.shouldNotBeNull()
        result.endeligTrygdeavgift[0].trygdedekning shouldBe Trygdedekninger.FULL_DEKNING_EOSFO.name
        result.forskuddsvisFakturertTrygdeavgift[0].trygdedekning shouldBe Trygdedekninger.FULL_DEKNING_EOSFO.name
        result.pliktigMedlemskap shouldBe true
    }

    @Test
    fun `mapÅrsavregning sender avgiftsdel og enum-navn på trygdedekning når kombinert dekning er splittet på avgiftsdel`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()

        val helseAvgiftPerMd = BigDecimal(300)
        val pensjonAvgiftPerMd = BigDecimal(200)
        val helseperiode = lagSplittetHelseEllerPensjonsdelTrygdeavgiftsperiode(
            avgiftsdel = Avgiftsdel.HELSE,
            trygdeavgiftsbeløpMd = helseAvgiftPerMd
        )
        val pensjonsperiode = lagSplittetHelseEllerPensjonsdelTrygdeavgiftsperiode(
            avgiftsdel = Avgiftsdel.PENSJON,
            trygdeavgiftsbeløpMd = pensjonAvgiftPerMd
        )
        val grunnlag = Trygdeavgiftsgrunnlag(emptyList(), emptyList(), emptyList())

        val årsavregningModel = lagÅrsavregningModel(
            beregnetAvgiftBelop = BigDecimal(500),
            tidligereFakturertBeloep = BigDecimal(0),
            endeligAvgift = listOf(helseperiode, pensjonsperiode),
            tidligereAvgift = emptyList(),
            tidligereGrunnlag = grunnlag,
            nyttGrunnlag = grunnlag,
        )
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.shouldNotBeNull()
        result.endeligTrygdeavgift.shouldHaveSize(2)
        result.endeligTrygdeavgift.forEach {
            it.trygdedekning shouldBe Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON.name
        }

        result.endeligTrygdeavgift.associate { it.avgiftsdel to it.trygdeavgift } shouldBe mapOf(
            Avgiftsdel.HELSE to BigDecimal("3600.00"),
            Avgiftsdel.PENSJON to BigDecimal("2400.00"),
        )
    }

    @Test

    fun `mapÅrsavregning skal mappe pliktigMedlemskap fra lovvalgsperiode uten å kaste feil (EØS tjenesteperson)`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()

        val grunnlag = lagLovvalgGrunnlag()

        val årsavregningModel = lagÅrsavregningModel(
            beregnetAvgiftBelop = BigDecimal(2000),
            tidligereFakturertBeloep = BigDecimal(1000),
            endeligAvgift = listOf(lagEndeligTrygdeavgiftsperiode()),
            tidligereAvgift = listOf(lagTidligereTrygdeavgiftsperiode()),
            tidligereGrunnlag = grunnlag,
            nyttGrunnlag = grunnlag,
        )
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.shouldNotBeNull()
        result.pliktigMedlemskap shouldBe true
    }

    private fun lagLovvalgGrunnlag(): Trygdeavgiftsgrunnlag {
        val lovvalgsperiode = no.nav.melosys.service.avgift.aarsavregning.LovvalgsperiodeForAvgift(
            fom = LocalDate.of(2023, 1, 1),
            tom = LocalDate.of(2023, 12, 31),
            dekning = Trygdedekninger.FULL_DEKNING,
            bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3B,
            medlemskapstyper = Medlemskapstyper.PLIKTIG,
            innvilgelsesresultat = InnvilgelsesResultat.INNVILGET,
        )
        return Trygdeavgiftsgrunnlag(listOf(lovvalgsperiode), emptyList(), emptyList())
    }

    fun svaralternativpermutations(): Stream<Arguments> = Stream.of(
        Arguments.of(Medlemskapstyper.PLIKTIG, false, SvarAlternativ.IKKE_RELEVANT),
        Arguments.of(Medlemskapstyper.FRIVILLIG, false, SvarAlternativ.NEI),
        Arguments.of(Medlemskapstyper.FRIVILLIG, true, SvarAlternativ.JA)
    )

    @ParameterizedTest(name = "{0} - {1} - {2}")
    @MethodSource("svaralternativpermutations")
    fun testArbeidsgiveravgiftBetalt(
        medlemskapstype: Medlemskapstyper,
        betalesTilSkatt: Boolean,
        forventetVerdi: SvarAlternativ?
    ) {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()
        val grunnlagMedlemskapsperiode = medlemskapsperiodeForTest {
            fom = LocalDate.of(2023, 1, 1)
            tom = LocalDate.of(2023, 12, 31)
            bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A
            trygdedekning = Trygdedekninger.FULL_DEKNING
            innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
            this.medlemskapstype = medlemskapstype
        }

        val endeligAvgiftTrygdeavgiftsperiode = Trygdeavgiftsperiode.forTest {
            periodeFra = LocalDate.of(2023, 1, 1)
            periodeTil = LocalDate.of(2023, 12, 31)
            trygdeavgiftsbeløpMd = BigDecimal(500)
            trygdesats = BigDecimal(1000)
            this.medlemskapsperiode = grunnlagMedlemskapsperiode
            grunnlagInntekstperiode {
                avgiftspliktigMndInntekt = Penger(BigDecimal(2800), NOK.kode)
                type = Inntektskildetype.INNTEKT_FRA_UTLANDET
                arbeidsgiversavgiftBetalesTilSkatt = betalesTilSkatt
            }
            grunnlagSkatteforholdTilNorge {
                skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
            }
        }

        val årsavregningModel = ÅrsavregningModel(
            årsavregningID = 112,
            år = 2024,
            tidligereTrygdeavgiftsGrunnlag = lagGrunnlagMedlemskap(endeligAvgiftTrygdeavgiftsperiode),
            tidligereAvgift = listOf(lagTidligereTrygdeavgiftsperiode()),
            nyttTrygdeavgiftsGrunnlag = lagGrunnlagMedlemskap(endeligAvgiftTrygdeavgiftsperiode),
            endeligAvgift = listOf(endeligAvgiftTrygdeavgiftsperiode),
            tidligereFakturertBeloep = BigDecimal(2652),
            beregnetAvgiftBelop = BigDecimal(11699.91),
            tilFaktureringBeloep = BigDecimal(7047.91),
            harInnbetaltTrygdeavgift = true,
            innbetaltTrygdeavgift = BigDecimal(2000),
            manueltAvgiftBeloep = BigDecimal(0),
            endeligAvgiftValg = EndeligAvgiftValg.OPPLYSNINGER_ENDRET,
            tidligereInnbetaltTrygdeavgift = null,
            tidligereÅrsavregningmanueltAvgiftBeloep = null,
            harSkjoennsfastsattInntektsgrunnlag = false
        )

        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)
        result.shouldNotBeNull()
        behandlingsresultat.hentÅrsavregning().aar shouldBe result.årsavregningsår

        result.endeligTrygdeavgift[0].arbeidsgiversavgiftBetalesTilSkatt shouldBe forventetVerdi
    }

    @Test
    fun `mapÅrsavregning mapper MINSTEBELØP beregningsregel og minstebeløp i endeligTrygdeavgift`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()
        val årsavregningModel = lagÅrsavregningModelMedPerioder(
            endeligAvgift = listOf(lagMinstebelopTrygdeavgiftsperiode()),
            tidligereAvgift = listOf(lagTidligereTrygdeavgiftsperiode())
        )
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.endeligTrygdeavgift shouldHaveSize 1
        result.endeligTrygdeavgift[0].beregningsregel shouldBe Avgiftsberegningsregel.MINSTEBELØP
        result.minstebelopVerdi shouldBe BigDecimal(7000)
        result.minstebelopAar shouldBe 2024
    }

    @Test
    fun `mapÅrsavregning mapper TJUEFEM_PROSENT_REGEL beregningsregel i endeligTrygdeavgift`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()
        val årsavregningModel = lagÅrsavregningModelMedPerioder(
            endeligAvgift = listOf(lagTjuefemProsentTrygdeavgiftsperiode()),
            tidligereAvgift = listOf(lagTidligereTrygdeavgiftsperiode())
        )
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.endeligTrygdeavgift shouldHaveSize 1
        result.endeligTrygdeavgift[0].beregningsregel shouldBe Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL
        result.minstebelopVerdi shouldBe BigDecimal(7000)
        result.minstebelopAar shouldBe 2024
    }

    @Test
    fun `mapÅrsavregning mapper beregningsregel og minstebeløp i forskuddsvisFakturertTrygdeavgift`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()
        val årsavregningModel = lagÅrsavregningModelMedPerioder(
            endeligAvgift = listOf(lagEndeligTrygdeavgiftsperiode()),
            tidligereAvgift = listOf(lagMinstebelopTrygdeavgiftsperiode())
        )
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.forskuddsvisFakturertTrygdeavgift shouldHaveSize 1
        result.forskuddsvisFakturertTrygdeavgift[0].beregningsregel shouldBe Avgiftsberegningsregel.MINSTEBELØP
        result.minstebelopVerdi shouldBe BigDecimal(7000)
    }

    @Test
    fun `mapÅrsavregning mapper ORDINÆR beregningsregel som streng på DTO`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()
        val årsavregningModel = lagÅrsavregningModel(BigDecimal(2000), BigDecimal(1000))
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.endeligTrygdeavgift[0].beregningsregel shouldBe Avgiftsberegningsregel.ORDINÆR
        result.forskuddsvisFakturertTrygdeavgift[0].beregningsregel shouldBe Avgiftsberegningsregel.ORDINÆR
    }

    @Test
    fun `mapÅrsavregning setter harMisjonaerInntekt true når en periode har MISJONÆR-inntekt`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()
        val årsavregningModel = lagÅrsavregningModelMedPerioder(
            endeligAvgift = listOf(lagMisjonaerTrygdeavgiftsperiode()),
            tidligereAvgift = listOf(lagTidligereTrygdeavgiftsperiode())
        )
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.harMisjonaerInntekt shouldBe true
    }

    @Test
    fun `mapÅrsavregning setter minstebelopVerdi og minstebelopAar på rot når en periode har beregningsregel`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()
        val årsavregningModel = lagÅrsavregningModelMedPerioder(
            endeligAvgift = listOf(lagMinstebelopTrygdeavgiftsperiode()),
            tidligereAvgift = listOf(lagTidligereTrygdeavgiftsperiode())
        )
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.minstebelopVerdi shouldBe BigDecimal(7000)
        result.minstebelopAar shouldBe 2024
    }

    @Test
    fun `mapÅrsavregning setter minstebelopVerdi og minstebelopAar til null når ingen perioder har beregningsregel`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()
        val årsavregningModel = lagÅrsavregningModel(BigDecimal(2000), BigDecimal(1000))
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel
        every { minstebeløpService.finnMinstebeløp(any()) } returns null

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.minstebelopVerdi shouldBe null
        result.minstebelopAar shouldBe null
    }

    @Test
    fun `mapÅrsavregning setter harMisjonaerInntekt false når ingen perioder har MISJONÆR-inntekt`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()
        val årsavregningModel = lagÅrsavregningModel(BigDecimal(2000), BigDecimal(1000))
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.harMisjonaerInntekt shouldBe false
    }

    @Test
    fun `mapÅrsavregning markerer sammenslåtte inntektskilder og summerer inntekten for dem`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()
        val sammenslåtte = lagTjuefemProsentTrygdeavgiftsperiode().apply {
            leggTilGrunnlag(lagGrunnlag(this, Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE))
            leggTilGrunnlag(lagGrunnlag(this, Inntektskildetype.INNTEKT_FRA_UTLANDET))
        }
        val énInntektskilde = lagTjuefemProsentTrygdeavgiftsperiode().apply {
            leggTilGrunnlag(lagGrunnlag(this, Inntektskildetype.INNTEKT_FRA_UTLANDET))
        }
        val årsavregningModel = lagÅrsavregningModelMedPerioder(
            endeligAvgift = listOf(sammenslåtte, énInntektskilde),
            tidligereAvgift = listOf(lagTidligereTrygdeavgiftsperiode())
        )
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.endeligTrygdeavgift.map { it.harSammenslåtteInntektskilder } shouldBe listOf(true, false)
        result.endeligTrygdeavgift[1].inntektskilde shouldBe Inntektskildetype.INNTEKT_FRA_UTLANDET.beskrivelse
        result.forskuddsvisFakturertTrygdeavgift[0].harSammenslåtteInntektskilder shouldBe false
        result.endeligTrygdeavgift.map { it.avgiftspliktigInntekt } shouldBe listOf(BigDecimal(96000), BigDecimal(48000))
        result.endeligTrygdeavgift.map { it.trygdeavgift } shouldBe listOf(BigDecimal("3000.00"), BigDecimal("3000.00"))
    }

    @Test
    fun `mapÅrsavregning regner inntekt og avgift for en periode som er kortere enn inntektsperioden`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()
        val førsteHalvår = Trygdeavgiftsperiode.forTest {
            periodeFra = LocalDate.of(2024, 1, 1)
            periodeTil = LocalDate.of(2024, 6, 30)
            trygdesats = BigDecimal("6.8")
            trygdeavgiftsbeløpMd = BigDecimal(1700)
            medlemskapsperiode = medlemskapsperiodeForTest {
                trygdedekning = Trygdedekninger.FULL_DEKNING
            }
            grunnlagInntekstperiode {
                fomDato = LocalDate.of(2024, 1, 1)
                tomDato = LocalDate.of(2024, 12, 31)
                avgiftspliktigMndInntekt = null
                avgiftspliktigTotalinntekt = Penger(BigDecimal(300000), NOK.kode)
                type = Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE
                arbeidsgiversavgiftBetalesTilSkatt = true
            }
            grunnlagSkatteforholdTilNorge {
                skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
            }
        }
        val årsavregningModel = lagÅrsavregningModelMedPerioder(
            endeligAvgift = listOf(førsteHalvår),
            tidligereAvgift = listOf(lagTidligereTrygdeavgiftsperiode())
        )
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.endeligTrygdeavgift[0].avgiftspliktigInntekt shouldBe BigDecimal(150000)
        result.endeligTrygdeavgift[0].trygdeavgift shouldBe BigDecimal("10200.00")
    }

    @Test
    fun `mapÅrsavregning viser oppgitt avgiftspliktig totalinntekt når raden dekker hele inntektsperioden`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()
        val periode = Trygdeavgiftsperiode.forTest {
            periodeFra = LocalDate.of(2024, 3, 11)
            periodeTil = LocalDate.of(2024, 10, 17)
            trygdesats = BigDecimal("6.8")
            trygdeavgiftsbeløpMd = BigDecimal(1000)
            medlemskapsperiode = medlemskapsperiodeForTest {
                trygdedekning = Trygdedekninger.FULL_DEKNING
            }
            grunnlagInntekstperiode {
                avgiftspliktigMndInntekt = null
                avgiftspliktigTotalinntekt = Penger(BigDecimal(123457), NOK.kode)
                type = Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE
            }
            grunnlagSkatteforholdTilNorge {
                skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
            }
        }
        val årsavregningModel = lagÅrsavregningModelMedPerioder(
            endeligAvgift = listOf(periode),
            tidligereAvgift = listOf(lagTidligereTrygdeavgiftsperiode())
        )
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.endeligTrygdeavgift[0].avgiftspliktigInntekt shouldBe BigDecimal(123457)
    }

    @Test
    fun `mapÅrsavregning sorterer periodene etter fra-dato og avgiftsdel`() {
        val (brevbestilling, behandlingsresultat) = lagFellesTestdata()
        fun periode(fom: LocalDate, tom: LocalDate, avgiftsdel: Avgiftsdel?) = lagTjuefemProsentTrygdeavgiftsperiode().copyEntity(
            periodeFra = fom,
            periodeTil = tom,
            avgiftsdel = avgiftsdel
        )
        val årsavregningModel = lagÅrsavregningModelMedPerioder(
            endeligAvgift = listOf(
                periode(LocalDate.of(2024, 10, 1), LocalDate.of(2024, 12, 31), null),
                periode(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 9, 30), Avgiftsdel.PENSJON),
                periode(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 9, 30), Avgiftsdel.HELSE),
            ),
            tidligereAvgift = listOf(lagTidligereTrygdeavgiftsperiode())
        )
        every { årsavregningService.finnÅrsavregningForBehandling(any()) } returns årsavregningModel

        val result = mapper.mapÅrsavregning(brevbestilling, behandlingsresultat)

        result.endeligTrygdeavgift.map { it.fom to it.avgiftsdel } shouldBe listOf(
            LocalDate.of(2024, 1, 1) to Avgiftsdel.HELSE,
            LocalDate.of(2024, 1, 1) to Avgiftsdel.PENSJON,
            LocalDate.of(2024, 10, 1) to null,
        )
    }

    private fun lagGrunnlag(trygdeavgiftsperiode: Trygdeavgiftsperiode, inntektskildetype: Inntektskildetype) =
        TrygdeavgiftsperiodeGrunnlag(
            trygdeavgiftsperiode = trygdeavgiftsperiode,
            medlemskapsperiode = trygdeavgiftsperiode.grunnlagMedlemskapsperiode,
            inntektsperiode = inntektForTest {
                fomDato = LocalDate.of(2024, 1, 1)
                tomDato = LocalDate.of(2024, 12, 31)
                type = inntektskildetype
                avgiftspliktigMndInntekt = Penger(BigDecimal(4000), NOK.kode)
            },
            skatteforhold = skatteforholdForTest {
                fomDato = LocalDate.of(2024, 1, 1)
                tomDato = LocalDate.of(2024, 12, 31)
                skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
            },
        )

    private fun lagÅrsavregningModelMedPerioder(
        endeligAvgift: List<Trygdeavgiftsperiode>,
        tidligereAvgift: List<Trygdeavgiftsperiode>
    ): ÅrsavregningModel {
        val grunnlagMedlemskap = Trygdeavgiftsgrunnlag(emptyList(), emptyList(), emptyList())
        return ÅrsavregningModel(
            årsavregningID = 112,
            år = 2024,
            tilFaktureringBeloep = BigDecimal(1000),
            endeligAvgift = endeligAvgift,
            tidligereAvgift = tidligereAvgift,
            nyttTrygdeavgiftsGrunnlag = grunnlagMedlemskap,
            beregnetAvgiftBelop = BigDecimal(2000),
            tidligereFakturertBeloep = BigDecimal(1000),
            tidligereTrygdeavgiftsGrunnlag = grunnlagMedlemskap,
            harInnbetaltTrygdeavgift = false,
            innbetaltTrygdeavgift = null,
            manueltAvgiftBeloep = BigDecimal(0),
            endeligAvgiftValg = EndeligAvgiftValg.OPPLYSNINGER_ENDRET,
            tidligereInnbetaltTrygdeavgift = null,
            tidligereÅrsavregningmanueltAvgiftBeloep = null,
            harSkjoennsfastsattInntektsgrunnlag = false
        )
    }

    private fun lagMinstebelopTrygdeavgiftsperiode(): Trygdeavgiftsperiode = Trygdeavgiftsperiode.forTest {
        periodeFra = LocalDate.of(2024, 1, 1)
        periodeTil = LocalDate.of(2024, 12, 31)
        trygdesats = null
        trygdeavgiftsbeløpMd = BigDecimal.ZERO
        beregningsregel = Avgiftsberegningsregel.MINSTEBELØP
        medlemskapsperiode = medlemskapsperiodeForTest {
            trygdedekning = Trygdedekninger.FULL_DEKNING
        }
        grunnlagInntekstperiode {
            avgiftspliktigMndInntekt = Penger(BigDecimal(500), NOK.kode)
            type = Inntektskildetype.INNTEKT_FRA_UTLANDET
            arbeidsgiversavgiftBetalesTilSkatt = false
        }
        grunnlagSkatteforholdTilNorge {
            skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
        }
    }

    private fun lagTjuefemProsentTrygdeavgiftsperiode(): Trygdeavgiftsperiode = Trygdeavgiftsperiode.forTest {
        periodeFra = LocalDate.of(2024, 1, 1)
        periodeTil = LocalDate.of(2024, 12, 31)
        trygdesats = null
        trygdeavgiftsbeløpMd = BigDecimal(250)
        beregningsregel = Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL
        medlemskapsperiode = medlemskapsperiodeForTest {
            trygdedekning = Trygdedekninger.FULL_DEKNING
        }
        grunnlagInntekstperiode {
            avgiftspliktigMndInntekt = Penger(BigDecimal(8000), NOK.kode)
            type = Inntektskildetype.INNTEKT_FRA_UTLANDET
            arbeidsgiversavgiftBetalesTilSkatt = false
        }
        grunnlagSkatteforholdTilNorge {
            skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
        }
    }

    private fun lagMisjonaerTrygdeavgiftsperiode(): Trygdeavgiftsperiode = Trygdeavgiftsperiode.forTest {
        periodeFra = LocalDate.of(2024, 1, 1)
        periodeTil = LocalDate.of(2024, 12, 31)
        trygdesats = BigDecimal(900)
        trygdeavgiftsbeløpMd = BigDecimal(450)
        medlemskapsperiode = medlemskapsperiodeForTest {
            trygdedekning = Trygdedekninger.FULL_DEKNING
        }
        grunnlagInntekstperiode {
            avgiftspliktigMndInntekt = Penger(BigDecimal(2800), NOK.kode)
            type = Inntektskildetype.MISJONÆR
            arbeidsgiversavgiftBetalesTilSkatt = false
        }
        grunnlagSkatteforholdTilNorge {
            skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
        }
    }

    private fun lagGrunnlagMedlemskap(endeligAvgiftTrygdeavgiftsperiode: Trygdeavgiftsperiode) =
        Trygdeavgiftsgrunnlag(
            listOf(MedlemskapsperiodeForAvgift(endeligAvgiftTrygdeavgiftsperiode.grunnlagMedlemskapsperiode!!)),
            emptyList(),
            emptyList()
        )


    private fun lagFellesTestdata(
        init: BehandlingsresultatTestFactory.Builder.() -> Unit = {}
    ): Pair<ÅrsavregningVedtakBrevBestilling, Behandlingsresultat> {
        val personDokument = personDokumentForTest { sammensattNavn = "Hei Test" }
        val brevbestilling = ÅrsavregningVedtakBrevBestilling.Builder()
            .medPersonDokument(personDokument)
            .medPersonMottaker(personDokument)
            .medBehandling(lagBehandling())
            .build()
        val behandlingsresultat = lagBehandlingsresultat(init)
        return Pair(brevbestilling, behandlingsresultat)
    }

    private fun lagBehandlingsresultat(
        init: BehandlingsresultatTestFactory.Builder.() -> Unit = {}
    ): Behandlingsresultat = Behandlingsresultat.forTest {
        behandling {
            fagsak { type = Sakstyper.EU_EOS }
        }
        årsavregning { aar = 2023 }
        init()
    }

    private fun lagÅrsavregningModel(beregnetAvgiftBelop: BigDecimal, tidligereFakturertBeloep: BigDecimal): ÅrsavregningModel {
        val grunnlagMedlemskap = Trygdeavgiftsgrunnlag(emptyList(), emptyList(), emptyList())
        return lagÅrsavregningModel(
            beregnetAvgiftBelop = beregnetAvgiftBelop,
            tidligereFakturertBeloep = tidligereFakturertBeloep,
            endeligAvgift = listOf(lagEndeligTrygdeavgiftsperiode()),
            tidligereAvgift = listOf(lagTidligereTrygdeavgiftsperiode()),
            tidligereGrunnlag = grunnlagMedlemskap,
            nyttGrunnlag = grunnlagMedlemskap,
        )
    }

    private fun lagÅrsavregningModel(
        beregnetAvgiftBelop: BigDecimal,
        tidligereFakturertBeloep: BigDecimal,
        endeligAvgift: List<Trygdeavgiftsperiode>,
        tidligereAvgift: List<Trygdeavgiftsperiode>,
        tidligereGrunnlag: Trygdeavgiftsgrunnlag,
        nyttGrunnlag: Trygdeavgiftsgrunnlag,
    ): ÅrsavregningModel = ÅrsavregningModel(
        årsavregningID = 112,
        år = 2024,
        tilFaktureringBeloep = beregnetAvgiftBelop.subtract(tidligereFakturertBeloep),
        endeligAvgift = endeligAvgift,
        tidligereAvgift = tidligereAvgift,
        nyttTrygdeavgiftsGrunnlag = nyttGrunnlag,
        beregnetAvgiftBelop = beregnetAvgiftBelop,
        tidligereFakturertBeloep = tidligereFakturertBeloep,
        tidligereTrygdeavgiftsGrunnlag = tidligereGrunnlag,
        harInnbetaltTrygdeavgift = false,
        innbetaltTrygdeavgift = null,
        manueltAvgiftBeloep = BigDecimal(0),
        endeligAvgiftValg = EndeligAvgiftValg.OPPLYSNINGER_ENDRET,
        tidligereInnbetaltTrygdeavgift = null,
        tidligereÅrsavregningmanueltAvgiftBeloep = null,
        harSkjoennsfastsattInntektsgrunnlag = false
    )

    private fun lagHelseutgiftTrygdeavgiftsperiode(
        trygdesats: BigDecimal,
        trygdeavgiftsbeløpMd: BigDecimal,
    ): Trygdeavgiftsperiode {
        val helseutgiftDekkesPeriode = HelseutgiftDekkesPeriode.forTest {
            fomDato = LocalDate.of(2023, 1, 1)
            tomDato = LocalDate.of(2023, 12, 31)
        }

        return Trygdeavgiftsperiode.forTest {
            periodeFra = LocalDate.of(2023, 1, 1)
            periodeTil = LocalDate.of(2023, 12, 31)
            this.trygdeavgiftsbeløpMd = trygdeavgiftsbeløpMd
            this.trygdesats = trygdesats
            grunnlagInntekstperiode {
                avgiftspliktigMndInntekt = Penger(BigDecimal(2800), NOK.kode)
                type = Inntektskildetype.INNTEKT_FRA_UTLANDET
                arbeidsgiversavgiftBetalesTilSkatt = true
            }
            grunnlagSkatteforholdTilNorge {
                skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
            }
        }.copyEntity(grunnlagHelseutgiftDekkesPeriode = helseutgiftDekkesPeriode)
    }

    private fun lagHelseutgiftGrunnlag(): Trygdeavgiftsgrunnlag {
        val helseutgiftPeriode = HelseutgiftDekkesPeriodeForAvgift(
            fom = LocalDate.of(2023, 1, 1),
            tom = LocalDate.of(2023, 12, 31),
            dekning = Trygdedekninger.FULL_DEKNING_EOSFO,
            medlemskapstype = Medlemskapstyper.PLIKTIG,
        )
        return Trygdeavgiftsgrunnlag(listOf(helseutgiftPeriode), emptyList(), emptyList())
    }

    private fun lagSplittetHelseEllerPensjonsdelTrygdeavgiftsperiode(
        avgiftsdel: Avgiftsdel,
        trygdeavgiftsbeløpMd: BigDecimal,
    ): Trygdeavgiftsperiode {
        val medlemskapsperiode = medlemskapsperiodeForTest {
            fom = LocalDate.of(2023, 1, 1)
            tom = LocalDate.of(2023, 12, 31)
            bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A
            trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
            innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
        }

        return Trygdeavgiftsperiode.forTest {
            periodeFra = LocalDate.of(2023, 1, 1)
            periodeTil = LocalDate.of(2023, 12, 31)
            this.trygdeavgiftsbeløpMd = trygdeavgiftsbeløpMd
            trygdesats = BigDecimal(1000)
            this.medlemskapsperiode = medlemskapsperiode
            this.avgiftsdel = avgiftsdel
            grunnlagInntekstperiode {
                avgiftspliktigMndInntekt = Penger(BigDecimal(2800), NOK.kode)
                type = Inntektskildetype.INNTEKT_FRA_UTLANDET
                arbeidsgiversavgiftBetalesTilSkatt = true
            }
            grunnlagSkatteforholdTilNorge {
                skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
            }
        }
    }

    private fun lagEndeligTrygdeavgiftsperiode(): Trygdeavgiftsperiode {
        val medlemskapsperiode = medlemskapsperiodeForTest {
            fom = LocalDate.of(2023, 1, 1)
            tom = LocalDate.of(2023, 12, 31)
            bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A
            trygdedekning = Trygdedekninger.FULL_DEKNING
            innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
        }

        return Trygdeavgiftsperiode.forTest {
            periodeFra = LocalDate.of(2023, 1, 1)
            periodeTil = LocalDate.of(2023, 12, 31)
            trygdeavgiftsbeløpMd = BigDecimal(500)
            trygdesats = BigDecimal(1000)
            this.medlemskapsperiode = medlemskapsperiode
            grunnlagInntekstperiode {
                avgiftspliktigMndInntekt = Penger(BigDecimal(2800), NOK.kode)
                type = Inntektskildetype.INNTEKT_FRA_UTLANDET
                arbeidsgiversavgiftBetalesTilSkatt = true
            }
            grunnlagSkatteforholdTilNorge {
                skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
            }
        }
    }

    private fun lagTidligereTrygdeavgiftsperiode(): Trygdeavgiftsperiode {
        val medlemskapsperiode = medlemskapsperiodeForTest {
            trygdedekning = Trygdedekninger.FULL_DEKNING
        }

        return Trygdeavgiftsperiode.forTest {
            periodeFra = LocalDate.of(2023, 1, 1)
            periodeTil = LocalDate.of(2023, 12, 31)
            trygdeavgiftsbeløpMd = BigDecimal(450)
            trygdesats = BigDecimal(900)
            this.medlemskapsperiode = medlemskapsperiode
            grunnlagInntekstperiode {
                avgiftspliktigMndInntekt = Penger(BigDecimal(2800), NOK.kode)
                type = Inntektskildetype.INNTEKT_FRA_UTLANDET
                arbeidsgiversavgiftBetalesTilSkatt = false
            }
            grunnlagSkatteforholdTilNorge {
                skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
            }
        }
    }
}
