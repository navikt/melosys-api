package no.nav.melosys.service.innsyn

import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class BegrensningerTest {

    @Test
    fun `sier at inntekt og skatteforhold fra før en ny beregning av trygdeavgift ikke er med`() {
        val treff = Begrensninger.faste.filter { it.startsWith("Eldre inntekt og skatteforhold:") }

        treff shouldHaveSize 1
        treff.single() shouldContain "ny beregning av trygdeavgift"
        treff.single() shouldContain "kan ikke knyttes til personen"
        treff.single() shouldContain "er ikke med i uttrekket"
    }
}
