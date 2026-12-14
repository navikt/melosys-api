package no.nav.melosys.service.dokument.brev.mapper

import io.getunleash.FakeUnleash
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import no.nav.melosys.domain.Medlemskapsperiode
import no.nav.melosys.domain.avgift.Avgiftsdel
import no.nav.melosys.domain.avgift.Beregningsdetaljer
import no.nav.melosys.domain.avgift.Penger
import no.nav.melosys.domain.avgift.Trygdeavgiftsperiode
import no.nav.melosys.domain.avgift.TrygdeavgiftsperiodeGrunnlag
import no.nav.melosys.domain.avgift.forTest
import no.nav.melosys.domain.avgift.inntektForTest
import no.nav.melosys.domain.avgift.skatteforholdForTest
import no.nav.melosys.domain.kodeverk.Inntektskildetype
import no.nav.melosys.domain.kodeverk.Medlemskapstyper
import no.nav.melosys.domain.kodeverk.Skatteplikttype
import no.nav.melosys.domain.kodeverk.Trygdeavgiftmottaker
import no.nav.melosys.domain.kodeverk.Trygdedekninger
import no.nav.melosys.domain.medlemskapsperiodeForTest
import no.nav.melosys.featuretoggle.ToggleName
import no.nav.melosys.integrasjon.dokgen.dto.TrygdeavgiftsgrunnlagVedlegg
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate

class TrygdeavgiftsgrunnlagVedleggMapperTest {

    private val unleash = FakeUnleash()
    private val mapper = TrygdeavgiftsgrunnlagVedleggMapper(unleash)
    private val iÅr = LocalDate.now().year

    @BeforeEach
    fun setup() {
        unleash.enable(ToggleName.MELOSYS_VEDLEGG_TRYGDEAVGIFTSGRUNNLAG)
    }

    @Test
    fun `gir ingenting når toggle er av`() {
        unleash.disableAll()

        mapper.mapNårAvgiftBetalesTilNav(listOf(periode(2026)), Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV).shouldBeNull()
    }

    @Test
    fun `gir ingenting når all avgift betales til Skatteetaten`() {
        mapper.mapNårAvgiftBetalesTilNav(listOf(periode(2026)), Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_SKATT).shouldBeNull()
        mapper.mapNårAvgiftBetalesTilNav(listOf(periode(2026)), null).shouldBeNull()
    }

    @Test
    fun `viser skatteforhold og inntekter sortert og uten duplikater`() {
        val grunnlag = mapper.mapNårAvgiftBetalesTilNav(
            listOf(periode(2027), periode(2026), periode(2026)),
            Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV,
        ).shouldNotBeNull()

        grunnlag.skatteforholdsperioder.shouldContainExactly(
            TrygdeavgiftsgrunnlagVedlegg.Skatteforholdsperiode(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), Skatteplikttype.IKKE_SKATTEPLIKTIG),
            TrygdeavgiftsgrunnlagVedlegg.Skatteforholdsperiode(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31), Skatteplikttype.IKKE_SKATTEPLIKTIG),
        )
        grunnlag.inntektsperioder.map { it.fom.year } shouldBe listOf(2026, 2027)
        grunnlag.inntektsperioder.first().run {
            inntektskildetype shouldBe Inntektskildetype.INNTEKT_FRA_UTLANDET
            arbeidsgiversavgiftBetalesTilSkatt shouldBe false
            avgiftspliktigInntekt shouldBe BigDecimal("50000.0")
            erMaanedsbelop shouldBe true
        }
    }

    @Test
    fun `tar med alle inntekter som er slått sammen i én trygdeavgiftsperiode`() {
        val sammenslått = periode(2026).apply {
            leggTilGrunnlag(grunnlag(this, Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE))
            leggTilGrunnlag(grunnlag(this, Inntektskildetype.INNTEKT_FRA_UTLANDET))
        }

        mapTilNav(sammenslått).inntektsperioder.map { it.inntektskildetype }
            .shouldContainExactly(Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, Inntektskildetype.INNTEKT_FRA_UTLANDET)
    }

    @Test
    fun `viser like inntekter fra ulike inntektsperioder hver for seg`() {
        val toArbeidsgivere = periode(2026).apply {
            leggTilGrunnlag(grunnlag(this, Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, inntektsperiodeId = 1))
            leggTilGrunnlag(grunnlag(this, Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, inntektsperiodeId = 2))
        }

        mapTilNav(toArbeidsgivere).inntektsperioder.map { it.inntektskildetype }
            .shouldContainExactly(Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE)
    }

    @Test
    fun `bruttoinntekt er ikke relevant når skattepliktig og arbeidsinntekt fra Norge`() {
        val skattepliktig = periode(
            2026,
            skatteplikttype = Skatteplikttype.SKATTEPLIKTIG,
            inntektskildetype = Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE,
        )

        mapTilNav(skattepliktig).inntektsperioder.single().avgiftspliktigInntekt.shouldBeNull()
    }

    @Test
    fun `bruttoinntekt er relevant for inntekt fra utlandet når arbeidsgiveravgift ikke betales, selv om skattepliktig`() {
        val frivillig = periode(2026, skatteplikttype = Skatteplikttype.SKATTEPLIKTIG)

        mapTilNav(frivillig).inntektsperioder.single().avgiftspliktigInntekt shouldBe BigDecimal("50000.0")
    }

    @Test
    fun `bruttoinntekt er relevant for pensjon med kildeskatt når arbeidsgiveravgift ikke betales`() {
        val pensjon = periode(
            2026,
            skatteplikttype = Skatteplikttype.SKATTEPLIKTIG,
            inntektskildetype = Inntektskildetype.PENSJON_UFØRETRYGD_KILDESKATT,
        )

        mapTilNav(pensjon).inntektsperioder.single().avgiftspliktigInntekt shouldBe BigDecimal("50000.0")
    }

    private fun mapTilNav(periode: Trygdeavgiftsperiode) =
        mapper.mapNårAvgiftBetalesTilNav(listOf(periode), Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV).shouldNotBeNull()

    @Test
    fun `trygdeavgiftssatser for frivillig viser hver avgiftsdel med tilleggene regnet inn, uten satser på 0 prosent`() {
        val periode = periode(
            iÅr, trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER,
            satser = listOf(
                sats(iÅr, Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, Avgiftsdel.HELSE, "HELSE_UTEN_SYKEPENGER", "6.80"),
                sats(iÅr, Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, Avgiftsdel.HELSE, "TILLEGG_SYKEPENGER", "1.5"),
                sats(iÅr, Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, Avgiftsdel.PENSJON, "PENSJON_UTEN_YRKESSKADETRYGD", "19.4"),
                sats(iÅr, Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, Avgiftsdel.PENSJON, "TILLEGG_YRKESSKADETRYGD", "0.0"),
                sats(iÅr, Inntektskildetype.INNTEKT_FRA_UTLANDET, Avgiftsdel.HELSE, "HELSE_UTEN_SYKEPENGER", "0.0", skatteplikt = Skatteplikttype.SKATTEPLIKTIG),
            )
        )

        val satser = mapper.mapNårAvgiftBetalesTilNav(listOf(periode), Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV)
            .shouldNotBeNull().trygdeavgiftssatser.shouldNotBeNull()

        satser.år shouldBe iÅr
        satser.satser.map { Triple(it.avgiftsdel, it.trygdedekning, it.avgiftssats) } shouldContainExactly listOf(
            Triple(Avgiftsdel.HELSE, Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER, BigDecimal("8.3")),
            Triple(Avgiftsdel.PENSJON, Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER, BigDecimal("19.4")),
        )
    }

    @Test
    fun `trygdeavgiftssatser er for inneværende år, også når de hentes fra første år fordi alle periodene er frem i tid`() {
        fun periodeMedSats(år: Int, sats: String) = periode(
            år, satser = listOf(sats(år, Inntektskildetype.INNTEKT_FRA_UTLANDET, Avgiftsdel.HELSE, "HELSE_UTEN_SYKEPENGER", sats))
        )

        mapper.mapNårAvgiftBetalesTilNav(listOf(periodeMedSats(iÅr + 1, "9.1"), periodeMedSats(iÅr, "6.8")), Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV)
            .shouldNotBeNull().trygdeavgiftssatser.shouldNotBeNull().run {
                år shouldBe iÅr
                satser.single().avgiftssats shouldBe BigDecimal("6.8")
            }
        mapper.mapNårAvgiftBetalesTilNav(listOf(periodeMedSats(iÅr + 2, "7.0"), periodeMedSats(iÅr + 1, "9.1")), Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV)
            .shouldNotBeNull().trygdeavgiftssatser.shouldNotBeNull().run {
                år shouldBe iÅr
                satser.single().avgiftssats shouldBe BigDecimal("9.1")
            }
    }

    @Test
    fun `trygdeavgiftssatser tar med inntektskilder som først kommer i et senere år`() {
        val iÅrMedArbeidsinntekt = periode(
            iÅr, satser = listOf(sats(iÅr, Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, Avgiftsdel.HELSE, "HELSE_UTEN_SYKEPENGER", "6.8"))
        )
        val nesteÅrMedUtenlandskInntekt = periode(
            iÅr + 1, satser = listOf(
                sats(iÅr + 1, Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, Avgiftsdel.HELSE, "HELSE_UTEN_SYKEPENGER", "7.0"),
                sats(iÅr + 1, Inntektskildetype.INNTEKT_FRA_UTLANDET, Avgiftsdel.HELSE, "HELSE_UTEN_SYKEPENGER", "9.1"),
            )
        )

        mapper.mapNårAvgiftBetalesTilNav(listOf(iÅrMedArbeidsinntekt, nesteÅrMedUtenlandskInntekt), Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV)
            .shouldNotBeNull().trygdeavgiftssatser.shouldNotBeNull().run {
                år shouldBe iÅr
                satser.map { it.inntektskildetype to it.avgiftssats } shouldContainExactly listOf(
                    Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE to BigDecimal("6.8"),
                    Inntektskildetype.INNTEKT_FRA_UTLANDET to BigDecimal("9.1"),
                )
            }
    }

    @Test
    fun `ulik skatteplikt eller arbeidsgiveravgift for samme inntektskilde og avgiftsdel gir hver sin rad`() {
        val periode = periode(
            iÅr, satser = listOf(
                sats(iÅr, Inntektskildetype.INNTEKT_FRA_UTLANDET, Avgiftsdel.HELSE, "HELSE_UTEN_SYKEPENGER", "9.1", tom = 6),
                sats(iÅr, Inntektskildetype.INNTEKT_FRA_UTLANDET, Avgiftsdel.HELSE, "HELSE_UTEN_SYKEPENGER", "7.4", fom = 7, skatteplikt = Skatteplikttype.SKATTEPLIKTIG),
                sats(iÅr, Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, Avgiftsdel.HELSE, "HELSE_UTEN_SYKEPENGER", "6.8"),
            )
        )

        val satser = mapper.mapNårAvgiftBetalesTilNav(listOf(periode), Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV)
            .shouldNotBeNull().trygdeavgiftssatser.shouldNotBeNull()

        satser.satser.map { Triple(it.inntektskildetype, it.skatteplikttype, it.avgiftssats) } shouldContainExactlyInAnyOrder listOf(
            Triple(Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, Skatteplikttype.IKKE_SKATTEPLIKTIG, BigDecimal("6.8")),
            Triple(Inntektskildetype.INNTEKT_FRA_UTLANDET, Skatteplikttype.SKATTEPLIKTIG, BigDecimal("7.4")),
            Triple(Inntektskildetype.INNTEKT_FRA_UTLANDET, Skatteplikttype.IKKE_SKATTEPLIKTIG, BigDecimal("9.1")),
        )

        val medUlikArbeidsgiveravgift = periode(
            iÅr, satser = listOf(
                sats(iÅr, Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, Avgiftsdel.HELSE, "HELSE_UTEN_SYKEPENGER", "6.8"),
                sats(iÅr, Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, Avgiftsdel.HELSE, "HELSE_UTEN_SYKEPENGER", "9.1", arbeidsgiverBetalerAvgift = false),
            )
        )
        mapper.mapNårAvgiftBetalesTilNav(listOf(medUlikArbeidsgiveravgift), Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV)
            .shouldNotBeNull().trygdeavgiftssatser.shouldNotBeNull().satser.map { it.arbeidsgiversavgiftBetalesTilSkatt to it.avgiftssats }
            .shouldContainExactlyInAnyOrder(true to BigDecimal("6.8"), false to BigDecimal("9.1"))
    }

    @Test
    fun `sats uten avgiftsdel, som ved pliktig medlemskap, har ingen dekning`() {
        val periode = periode(
            iÅr,
            satser = listOf(sats(iÅr, Inntektskildetype.ARBEIDSINNTEKT, null, "MELLOM", "7.6", arbeidsgiverBetalerAvgift = null))
        )

        mapper.mapNårAvgiftBetalesTilNav(listOf(periode), Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV)
            .shouldNotBeNull().trygdeavgiftssatser.shouldNotBeNull().satser.single().run {
                avgiftsdel.shouldBeNull()
                trygdedekning.shouldBeNull()
                avgiftssats shouldBe BigDecimal("7.6")
            }
    }

    @Test
    fun `ingen trygdeavgiftssatser når periodene er beregnet uten satsene`() {
        mapper.mapNårAvgiftBetalesTilNav(listOf(periode(iÅr)), Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV)
            .shouldNotBeNull().trygdeavgiftssatser.shouldBeNull()
    }

    @Test
    fun `dekningen hentes fra medlemskapsperioden som gjelder satsen`() {
        val helsePensjon = medlemskapsperiode(Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON, fom = 1, tom = 6)
        val medSykepenger = medlemskapsperiode(Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER, fom = 7, tom = 12)
        val periode = periode(
            iÅr, trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER,
            satser = listOf(
                sats(iÅr, Inntektskildetype.INNTEKT_FRA_UTLANDET, Avgiftsdel.HELSE, "HELSE_UTEN_SYKEPENGER", "9.1", tom = 6),
                sats(iÅr, Inntektskildetype.INNTEKT_FRA_UTLANDET, Avgiftsdel.HELSE, "HELSE_UTEN_SYKEPENGER", "9.1", fom = 7),
                sats(iÅr, Inntektskildetype.INNTEKT_FRA_UTLANDET, Avgiftsdel.HELSE, "TILLEGG_SYKEPENGER", "1.5", fom = 7),
            )
        ).apply {
            leggTilGrunnlag(grunnlag(this, Inntektskildetype.INNTEKT_FRA_UTLANDET, medlemskapsperiode = helsePensjon))
            leggTilGrunnlag(grunnlag(this, Inntektskildetype.INNTEKT_FRA_UTLANDET, medlemskapsperiode = medSykepenger))
        }

        mapTilNav(periode).trygdeavgiftssatser.shouldNotBeNull().satser.map { it.trygdedekning to it.avgiftssats } shouldContainExactlyInAnyOrder listOf(
            Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON to BigDecimal("9.1"),
            Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER to BigDecimal("10.6"),
        )
    }

    @Test
    fun `trygdeavgiftssatser er for siste år når alle årene er passert`() {
        val forToÅrSiden = periode(
            iÅr - 2, satser = listOf(sats(iÅr - 2, Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, Avgiftsdel.HELSE, "HELSE_UTEN_SYKEPENGER", "6.8"))
        )
        val iFjor = periode(
            iÅr - 1, satser = listOf(sats(iÅr - 1, Inntektskildetype.INNTEKT_FRA_UTLANDET, Avgiftsdel.HELSE, "HELSE_UTEN_SYKEPENGER", "9.1"))
        )

        mapper.mapNårAvgiftBetalesTilNav(listOf(forToÅrSiden, iFjor), Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV)
            .shouldNotBeNull().trygdeavgiftssatser.shouldNotBeNull().run {
                år shouldBe iÅr - 1
                satser.map { it.inntektskildetype to it.avgiftssats } shouldContainExactly listOf(
                    Inntektskildetype.INNTEKT_FRA_UTLANDET to BigDecimal("9.1"),
                )
            }
    }

    @Test
    fun `satser fra senere år tas ikke med når valgt år er passert`() {
        val iFjor = periode(
            iÅr - 1, satser = listOf(sats(iÅr - 1, Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, Avgiftsdel.HELSE, "HELSE_UTEN_SYKEPENGER", "6.8"))
        )
        val nesteÅr = periode(
            iÅr + 1, satser = listOf(sats(iÅr + 1, Inntektskildetype.INNTEKT_FRA_UTLANDET, Avgiftsdel.HELSE, "HELSE_UTEN_SYKEPENGER", "9.1"))
        )

        mapper.mapNårAvgiftBetalesTilNav(listOf(iFjor, nesteÅr), Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV)
            .shouldNotBeNull().trygdeavgiftssatser.shouldNotBeNull().run {
                år shouldBe iÅr - 1
                satser.map { it.inntektskildetype to it.avgiftssats } shouldContainExactly listOf(
                    Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE to BigDecimal("6.8"),
                )
            }
    }

    private fun sats(
        år: Int,
        inntektskilde: Inntektskildetype,
        avgiftsdel: Avgiftsdel?,
        dekning: String,
        sats: String,
        fom: Int = 1,
        tom: Int = 12,
        skatteplikt: Skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG,
        arbeidsgiverBetalerAvgift: Boolean? = true,
    ) = Beregningsdetaljer.Sats(
        sats = BigDecimal(sats),
        avgiftsdel = avgiftsdel,
        grunnlag = Beregningsdetaljer.Grunnlag(
            dekning = dekning,
            periode = Beregningsdetaljer.Periode(
                fom = LocalDate.of(år, fom, 1),
                tom = LocalDate.of(år, tom, 1).withDayOfMonth(LocalDate.of(år, tom, 1).lengthOfMonth()),
            ),
            inntektskilde = inntektskilde,
            skatteplikt = skatteplikt,
            arbeidsgiverBetalerAvgift = arbeidsgiverBetalerAvgift,
        ),
    )

    private fun periode(
        år: Int,
        skatteplikttype: Skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG,
        inntektskildetype: Inntektskildetype = Inntektskildetype.INNTEKT_FRA_UTLANDET,
        trygdedekning: Trygdedekninger = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON,
        satser: List<Beregningsdetaljer.Sats>? = null,
    ): Trygdeavgiftsperiode = Trygdeavgiftsperiode.forTest {
        periodeFra = LocalDate.of(år, 1, 1)
        periodeTil = LocalDate.of(år, 12, 31)
        beregningsdetaljer = satser?.let { Beregningsdetaljer(satser = it) }
        medlemskapsperiode = medlemskapsperiodeForTest {
            medlemskapstype = Medlemskapstyper.FRIVILLIG
            this.trygdedekning = trygdedekning
        }
        grunnlagSkatteforholdTilNorge { this.skatteplikttype = skatteplikttype }
        grunnlagInntekstperiode {
            type = inntektskildetype
            avgiftspliktigMndInntekt = Penger(50000.0)
        }
    }

    private fun grunnlag(
        trygdeavgiftsperiode: Trygdeavgiftsperiode,
        inntektskildetype: Inntektskildetype,
        inntektsperiodeId: Long? = null,
        medlemskapsperiode: Medlemskapsperiode? = trygdeavgiftsperiode.grunnlagMedlemskapsperiode,
    ) =
        TrygdeavgiftsperiodeGrunnlag(
            trygdeavgiftsperiode = trygdeavgiftsperiode,
            medlemskapsperiode = medlemskapsperiode,
            inntektsperiode = inntektForTest {
                id = inntektsperiodeId
                fomDato = LocalDate.of(2026, 1, 1)
                tomDato = LocalDate.of(2026, 12, 31)
                type = inntektskildetype
            },
            skatteforhold = skatteforholdForTest {
                fomDato = LocalDate.of(2026, 1, 1)
                tomDato = LocalDate.of(2026, 12, 31)
            },
        )

    private fun medlemskapsperiode(trygdedekning: Trygdedekninger, fom: Int, tom: Int) = medlemskapsperiodeForTest {
        this.fom = LocalDate.of(iÅr, fom, 1)
        this.tom = LocalDate.of(iÅr, tom, 1).withDayOfMonth(LocalDate.of(iÅr, tom, 1).lengthOfMonth())
        medlemskapstype = Medlemskapstyper.FRIVILLIG
        this.trygdedekning = trygdedekning
    }
}
