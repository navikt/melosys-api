package no.nav.melosys.domain.avgift

import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import no.nav.melosys.domain.avgift.Avgiftsdel.HELSE
import no.nav.melosys.domain.avgift.Avgiftsdel.PENSJON
import no.nav.melosys.domain.kodeverk.Inntektskildetype
import no.nav.melosys.domain.kodeverk.Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE
import no.nav.melosys.domain.kodeverk.Inntektskildetype.INNTEKT_FRA_UTLANDET
import no.nav.melosys.domain.kodeverk.Skatteplikttype
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate

class BeregningsdetaljerTest {

    @Test
    fun `satsene per avgiftsdel tar med tilleggene for hver grunnlagsperiode`() {
        val beregningsdetaljer = Beregningsdetaljer(
            listOf(
                sats(HELSE, "HELSE_UTEN_SYKEPENGER", "6.8"),
                sats(HELSE, "TILLEGG_SYKEPENGER", "1.5"),
                sats(PENSJON, "PENSJON_UTEN_YRKESSKADETRYGD", "19.4"),
                sats(HELSE, "HELSE_UTEN_SYKEPENGER", "9.1", inntektskilde = INNTEKT_FRA_UTLANDET),
            )
        )

        beregningsdetaljer.satserPerAvgiftsdel().map { Triple(it.avgiftsdel, it.inntektskilde, it.sats) } shouldContainExactlyInAnyOrder listOf(
            Triple(HELSE, ARBEIDSINNTEKT_FRA_NORGE, BigDecimal("8.3")),
            Triple(PENSJON, ARBEIDSINNTEKT_FRA_NORGE, BigDecimal("19.4")),
            Triple(HELSE, INNTEKT_FRA_UTLANDET, BigDecimal("9.1")),
        )
    }

    private fun sats(
        avgiftsdel: Avgiftsdel,
        dekning: String,
        sats: String,
        inntektskilde: Inntektskildetype = ARBEIDSINNTEKT_FRA_NORGE,
    ) = Beregningsdetaljer.Sats(
        BigDecimal(sats),
        avgiftsdel,
        Beregningsdetaljer.Grunnlag(dekning, Beregningsdetaljer.Periode(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)), inntektskilde, Skatteplikttype.IKKE_SKATTEPLIKTIG, true),
    )
}
