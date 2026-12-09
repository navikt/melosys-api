package no.nav.melosys.service.innsyn

import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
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
    fun `sier hva som er med for roller i andres saker`() {
        val treff = Begrensninger.faste.filter { it.startsWith("Roller i andres saker:") }

        treff shouldHaveSize 1
        treff.single() shouldContain "versjonene bare med fra tiden hun hadde rollen, og bare fra 4.1.2024"
        treff.single() shouldContain "bare med når rollen var registrert på aktør-id-en hennes"
        treff.single() shouldContain "en fullmektig som er registrert med fødselsnummer, har ingen statushistorikk i uttrekket"
        treff.single() shouldContain "feiledeHistorikkrader alltid tom"
        treff.single() shouldContain "står bare at det skjedde, når og hvem som gjorde endringen, ikke hvem rollen gikk til"
        treff.single() shouldContain "ikke hvem som hadde rollen da"
    }

    @Test
    fun `sier at uttrekket har kopiene Melosys har lagret fra andre systemer`() {
        val treff = Begrensninger.faste.filter { it.startsWith("Innhold i andre systemer:") }

        treff shouldHaveSize 1
        treff.single() shouldContain "referansene og kopiene Melosys selv har lagret (saksopplysninger og mottatteOpplysninger)"
        treff.single() shouldNotContain "Uttrekket har bare referansene"
    }

    @Test
    fun `sier hvilke andre tabeller som har hvem, og at historikken har før-verdier`() {
        val treff = Begrensninger.faste.filter { it.startsWith("Endringer:") }

        treff shouldHaveSize 1
        treff.single() shouldContain "Utkast til brev, tilbakelagte oppgaver og anmodningsperioder"
        treff.single() shouldContain "Utenom statushistorikken og versjonene lagres ikke før-verdiene"
    }
}
