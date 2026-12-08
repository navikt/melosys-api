package no.nav.melosys.service.innsyn

import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class BegrensningerTest {

    @Test
    fun `sier at inntekt og skatteforhold som trygdeavgiften ikke lenger er beregnet av, ikke er med`() {
        val treff = Begrensninger.faste.filter { it.startsWith("Inntekt og skatteforhold som ikke lenger brukes:") }

        treff shouldHaveSize 1
        treff.single() shouldContain "beregnet på nytt, fjernet eller flyttet til nye perioder"
        treff.single() shouldContain "kan ikke knyttes til personen"
        treff.single() shouldContain "er ikke med i uttrekket"
    }

    @Test
    fun `sier at historikk for roller i andres saker fra før versjonene bare er med når den kan knyttes til henne`() {
        val treff = Begrensninger.faste.filter { it.startsWith("Roller i andres saker:") }

        treff shouldHaveSize 1
        treff.single() shouldContain "Historikk fra før 21.12.2023 er bare med når den kan knyttes til henne"
    }
}
