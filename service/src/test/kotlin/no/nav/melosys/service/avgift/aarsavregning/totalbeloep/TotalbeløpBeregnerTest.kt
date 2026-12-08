package no.nav.melosys.service.avgift.aarsavregning.totalbeloep

import io.kotest.matchers.comparables.shouldBeEqualComparingTo
import io.kotest.matchers.shouldBe
import no.nav.melosys.domain.avgift.Penger
import no.nav.melosys.domain.avgift.Trygdeavgiftsperiode
import no.nav.melosys.domain.avgift.TrygdeavgiftsperiodeGrunnlag
import no.nav.melosys.domain.avgift.forTest
import no.nav.melosys.domain.avgift.inntektForTest
import no.nav.melosys.domain.avgift.skatteforholdForTest
import no.nav.melosys.domain.kodeverk.Inntektskildetype
import no.nav.melosys.domain.kodeverk.Skatteplikttype
import no.nav.melosys.integrasjon.trygdeavgift.dto.NOK
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate

class TotalbeløpBeregnerTest {

    private val enhetspris = BigDecimal("1000.00")

    @Test
    fun regnForPeriode_januar_sisteDelAvMånedRegnesKorrekt() {
        val fom = LocalDate.of(2023, 1, 21)
        val tom = LocalDate.of(2023, 1, 31)


        val result = TotalbeløpBeregner.totalbeløpForPeriode(fom, tom, enhetspris)


        val forventetBeløp = BigDecimal("350.00")
        result.shouldBe(forventetBeløp)
    }

    @Test
    fun regnForPeriode_november_førsteDelAvMånedRegnesKorrekt() {
        val fom = LocalDate.of(2023, 11, 1)
        val tom = LocalDate.of(2023, 11, 15)


        val result = TotalbeløpBeregner.totalbeløpForPeriode(fom, tom, enhetspris)


        val forventetBeløp = BigDecimal("500.00")
        result.shouldBe(forventetBeløp)
    }

    @Test
    fun regnForPeriode_januarTilDesember_regnesKorrekt() {
        val fom = LocalDate.of(2023, 1, 21)
        val tom = LocalDate.of(2023, 12, 31)


        val result = TotalbeløpBeregner.totalbeløpForPeriode(fom, tom, enhetspris)


        val forventetBeløp = BigDecimal("11350.00")
        result.shouldBe(forventetBeløp)
    }


    @Test
    fun regnForPeriode_januarTilNovember_regnesKorrekt() {
        val fom = LocalDate.of(2023, 1, 1)
        val tom = LocalDate.of(2023, 11, 15)


        val result = TotalbeløpBeregner.totalbeløpForPeriode(fom, tom, enhetspris)


        val forventetBeløp = BigDecimal("10500.00")
        result.shouldBe(forventetBeløp)
    }

    @Test
    fun regnForPeriode_februarTilDesember_regnesKorrekt() {
        val fom = LocalDate.of(2023, 2, 14)
        val tom = LocalDate.of(2023, 12, 31)


        val result = TotalbeløpBeregner.totalbeløpForPeriode(fom, tom, enhetspris)


        val forventetBeløp = BigDecimal("10540.00")
        result.shouldBe(forventetBeløp)
    }

    @Test
    fun regnForPeriode_januar2023TilHalveFebruar2024_regnesKorrekt() {
        val fom = LocalDate.of(2023, 1, 1)
        val tom = LocalDate.of(2024, 2, 15)


        val result = TotalbeløpBeregner.totalbeløpForPeriode(fom, tom, enhetspris)


        val forventetBeløp = BigDecimal("13520.00")
        result.shouldBe(forventetBeløp)
    }

    @Test
    fun regnForPeriode_januar2023TilFebruar2024_regnesKorrekt() {
        val fom = LocalDate.of(2023, 1, 1)
        val tom = LocalDate.of(2024, 2, 29)


        val result = TotalbeløpBeregner.totalbeløpForPeriode(fom, tom, enhetspris)


        val forventetBeløp = BigDecimal("14000.00")
        result.shouldBe(forventetBeløp)
    }

    @Test
    fun regnForPeriode_januar2022TilMars2024_regnesKorrekt() {
        val fom = LocalDate.of(2022, 1, 1)
        val tom = LocalDate.of(2024, 3, 31)


        val result = TotalbeløpBeregner.totalbeløpForPeriode(fom, tom, enhetspris)


        val forventetBeløp = BigDecimal("27000.00")
        result.shouldBe(forventetBeløp)
    }

    @Test
    fun regnForPeriode_skuddÅrFebruar2024_regnesKorrekt() {
        val fom = LocalDate.of(2024, 2, 1)
        val tom = LocalDate.of(2024, 2, 29)


        val result = TotalbeløpBeregner.totalbeløpForPeriode(fom, tom, enhetspris)


        val forventetBeløp = BigDecimal("1000.00")
        result.shouldBe(forventetBeløp)
    }

    @Test
    fun regnForPeriode_midtenAvDesember2023TilMidtenAvFebruar2024_regnesKorrekt() {
        val fom = LocalDate.of(2023, 12, 14)
        val tom = LocalDate.of(2024, 2, 15)


        val result = TotalbeløpBeregner.totalbeløpForPeriode(fom, tom, enhetspris)


        val forventetBeløp = BigDecimal("2100.00")
        result.shouldBe(forventetBeløp)
    }

    @Test
    fun `Totalbeløp, En periode for hele måneder`() {
        val fom = LocalDate.of(2023, 1, 1)
        val tom = LocalDate.of(2023, 5, 31)
        val periodeMedBeløp = PeriodeMedBeløp(fom, tom, BigDecimal.valueOf(700))

        val result = TotalbeløpBeregner.totalbeløpForAllePerioder(listOf(periodeMedBeløp))

        val forventetBeløp = BigDecimal("3500.00")
        result.shouldBe(forventetBeløp)
    }

    @Test
    fun `Totalbeløp, Ulike perioder med ulik beløp`() {
        val fom = LocalDate.of(2023, 1, 13)
        val tom = LocalDate.of(2023, 12, 31)
        val periode1 = PeriodeMedBeløp(fom, tom, BigDecimal.valueOf(500))
        val fom2 = LocalDate.of(2023, 6, 1)
        val tom2 = LocalDate.of(2023, 12, 15)
        val periode2 = PeriodeMedBeløp(fom2, tom2, BigDecimal.valueOf(1000))

        val result = TotalbeløpBeregner.totalbeløpForAllePerioder(listOf(periode1, periode2))

        val forventetBeløp = BigDecimal("12285.00")
        result.shouldBe(forventetBeløp)
    }

    @Test
    fun `avgiftspliktigInntektForPeriode teller en sammenslått inntektskilde bare fra den starter`() {
        val heleÅret = lagTrygdeavgiftsperiode(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31))
        heleÅret.leggTilInntekt(id = 1, månedsinntekt = 10_000, fom = LocalDate.of(2024, 1, 1), tom = LocalDate.of(2024, 12, 31))
        heleÅret.leggTilInntekt(id = 2, månedsinntekt = 5_000, fom = LocalDate.of(2024, 7, 1), tom = LocalDate.of(2024, 12, 31))

        TotalbeløpBeregner.avgiftspliktigInntektForPeriode(heleÅret) shouldBeEqualComparingTo
            BigDecimal(10_000 * 12 + 5_000 * 6) // ikke 5 000 × 12 for inntekten som starter i juli
    }

    @Test
    fun `avgiftspliktigInntektForPeriode teller bare dagene i måneden perioden starter i`() {
        val fraMidtenAvMars = lagTrygdeavgiftsperiode(LocalDate.of(2024, 3, 15), LocalDate.of(2024, 12, 31))
        fraMidtenAvMars.leggTilInntekt(id = 1, månedsinntekt = 10_000, fom = LocalDate.of(2024, 1, 1), tom = LocalDate.of(2024, 12, 31))

        val antallMåneder = BigDecimal("0.55") + BigDecimal(9) // 17 av 31 dager i mars, april–desember
        TotalbeløpBeregner.avgiftspliktigInntektForPeriode(fraMidtenAvMars) shouldBeEqualComparingTo
            BigDecimal(10_000) * antallMåneder
    }

    @Test
    fun `trygdeavgiftForPeriode avrunder ikke, så avgiften for periodene summerer seg til totalavgiften`() {
        val delAvJanuar = lagTrygdeavgiftsperiode(LocalDate.of(2024, 1, 21), LocalDate.of(2024, 1, 31), avgiftPerMåned = 999)
        val februarTilDesember = lagTrygdeavgiftsperiode(LocalDate.of(2024, 2, 1), LocalDate.of(2024, 12, 31), avgiftPerMåned = 999)

        val avgiftPerPeriode = listOf(delAvJanuar, februarTilDesember).map { TotalbeløpBeregner.trygdeavgiftForPeriode(it) }

        avgiftPerPeriode shouldBe listOf(BigDecimal("349.65"), BigDecimal("10989.00")) // 999 × 0,35 måned (11 av 31 dager), 999 × 11 måneder
        avgiftPerPeriode.sumOf { it } shouldBe TotalbeløpBeregner.hentTotalavgift(listOf(delAvJanuar, februarTilDesember))
    }

    private fun lagTrygdeavgiftsperiode(fom: LocalDate, tom: LocalDate, avgiftPerMåned: Int = 0) = Trygdeavgiftsperiode.forTest {
        periodeFra = fom
        periodeTil = tom
        trygdeavgiftsbeløpMd = BigDecimal(avgiftPerMåned)
    }

    private fun Trygdeavgiftsperiode.leggTilInntekt(id: Long, månedsinntekt: Int, fom: LocalDate, tom: LocalDate) =
        leggTilGrunnlag(
            TrygdeavgiftsperiodeGrunnlag(
                trygdeavgiftsperiode = this,
                inntektsperiode = inntektForTest {
                    this.id = id
                    fomDato = fom
                    tomDato = tom
                    type = Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE
                    avgiftspliktigMndInntekt = Penger(BigDecimal(månedsinntekt), NOK.kode)
                },
                skatteforhold = skatteforholdForTest {
                    this.id = 10
                    fomDato = periodeFra
                    tomDato = periodeTil
                    skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                },
            )
        )
}
