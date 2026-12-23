package no.nav.melosys.service.dokument.brev.mapper.felles

import io.kotest.matchers.shouldBe
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.LocalDate

class LavSatsPgaAlderTest {

    @ParameterizedTest(name = "{0} år i {1} og {2} gir lav sats: {3}")
    @CsvSource(
        "16, 2026, 2026, true",
        "16, 2026, 2027, true",
        "17, 2026, 2027, false",
        "67, 2026, 2027, false",
        "68, 2026, 2027, true",
        "69, 2026, 2026, true",
    )
    fun `lav sats når bruker er under 17 eller over 68 i året perioden starter eller slutter`(
        alderFom: Int,
        årFom: Int,
        årTom: Int,
        forventet: Boolean,
    ) {
        val fødselsdato = LocalDate.of(årFom - alderFom, 6, 15)

        harLavSatsPgaAlderIPerioden(fødselsdato, LocalDate.of(årFom, 1, 1), LocalDate.of(årTom, 12, 31)) shouldBe forventet
    }

    @ParameterizedTest
    @CsvSource("40, false", "70, true")
    fun `perioden kan være åpen`(alder: Int, forventet: Boolean) {
        harLavSatsPgaAlderIPerioden(LocalDate.of(2026 - alder, 6, 15), LocalDate.of(2026, 1, 1), tom = null) shouldBe forventet
    }
}
