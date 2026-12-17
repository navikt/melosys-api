package no.nav.melosys.domain.jpa

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import no.nav.melosys.domain.avgift.Avgiftsdel
import no.nav.melosys.domain.avgift.Beregningsdetaljer
import no.nav.melosys.domain.kodeverk.Inntektskildetype
import no.nav.melosys.domain.kodeverk.Skatteplikttype
import org.junit.jupiter.api.Test
import tools.jackson.core.JacksonException
import java.math.BigDecimal
import java.time.LocalDate

class BeregningsdetaljerKonverterTest {

    private val konverter = BeregningsdetaljerKonverter()

    @Test
    fun `beregningsdetaljer lagres og leses uendret`() {
        val beregningsdetaljer = Beregningsdetaljer(
            satser = listOf(
                Beregningsdetaljer.Sats(BigDecimal("6.8"), Avgiftsdel.HELSE, Beregningsdetaljer.Grunnlag("HELSE_UTEN_SYKEPENGER", Beregningsdetaljer.Periode(FOM, TOM), Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, Skatteplikttype.IKKE_SKATTEPLIKTIG, true)),
                Beregningsdetaljer.Sats(BigDecimal("0.0"), Avgiftsdel.HELSE, Beregningsdetaljer.Grunnlag("TILLEGG_SYKEPENGER", Beregningsdetaljer.Periode(FOM, TOM), Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, Skatteplikttype.IKKE_SKATTEPLIKTIG, true)),
            )
        )

        konverter.convertToEntityAttribute(konverter.convertToDatabaseColumn(beregningsdetaljer)) shouldBe beregningsdetaljer
    }

    @Test
    fun `felt som ikke er kjent ennå, hindrer ikke lesing`() {
        val json = """
            {
              "satser": [
                {
                  "sats": 28.3,
                  "avgiftsdel": "PENSJON",
                  "grunnlag": {
                    "dekning": "PENSJON_UTEN_YRKESSKADETRYGD",
                    "periode": { "fom": "2026-01-01", "tom": "2026-12-31" },
                    "inntektskilde": "INNTEKT_FRA_UTLANDET",
                    "skatteplikt": "IKKE_SKATTEPLIKTIG",
                    "arbeidsgiverBetalerAvgift": false
                  }
                }
              ],
              "beregningsforklaring": { "aar": 2026 }
            }
        """

        konverter.convertToEntityAttribute(json) shouldBe Beregningsdetaljer(
            satser = listOf(
                Beregningsdetaljer.Sats(BigDecimal("28.3"), Avgiftsdel.PENSJON, Beregningsdetaljer.Grunnlag("PENSJON_UTEN_YRKESSKADETRYGD", Beregningsdetaljer.Periode(FOM, TOM), Inntektskildetype.INNTEKT_FRA_UTLANDET, Skatteplikttype.IKKE_SKATTEPLIKTIG, false))
            )
        )
    }

    @Test
    fun `ugyldige beregningsdetaljer gir feil`() {
        shouldThrow<JacksonException> {
            konverter.convertToEntityAttribute("""{ "satser": "feil" }""")
        }
    }

    @Test
    fun `ingen beregningsdetaljer lagres og leses som null`() {
        konverter.convertToDatabaseColumn(null).shouldBeNull()
        konverter.convertToEntityAttribute(null).shouldBeNull()
    }

    companion object {
        private val FOM = LocalDate.of(2026, 1, 1)
        private val TOM = LocalDate.of(2026, 12, 31)
    }
}
