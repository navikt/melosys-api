package no.nav.melosys.service.innsyn

import io.kotest.assertions.assertSoftly
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldEndWith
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
        treff.single() shouldContain "versjonene bare med fra tiden personen hadde rollen, og bare fra 4.1.2024"
        treff.single() shouldContain "bare med når rollen var registrert på personens aktør-id"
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
        assertSoftly(treff.single()) {
            shouldContain("Utkast til brev og tilbakelagte oppgaver har hvem")
            shouldContain("anmodetAv på anmodningsperioder kan mangle")
            shouldContain("digitale søknader slik de kom inn (originalData)")
            shouldNotContain("eller sendte anmodningen")
        }
    }

    @Test
    fun `sier at navn fra før desember 2019 kan være feil`() {
        val treff = Begrensninger.faste.filter { it.startsWith("Overskrevet «endret av» og «registrert av»:") }

        treff shouldHaveSize 1
        assertSoftly(treff.single()) {
            shouldContain("Navn fra før desember 2019, også i statushistorikken (historikk), kan være feil")
            shouldNotContain("kan vise hvem det var før")
        }
    }

    @Test
    fun `sier at en slettet fullmakt ikke viser hvem`() {
        val treff = Begrensninger.faste.filter { it.startsWith("Slettinger:") }

        treff shouldHaveSize 1
        treff.single() shouldContain "Fullmakter lagrer ikke hvem som endret dem, så en slettet fullmakt viser når den ble slettet, men ikke hvem"
    }

    @Test
    fun `sier at det bare er i feiledeHistorikkrader at behandling og vedtaksresultat ikke skilles`() {
        val treff = Begrensninger.faste.filter { it.startsWith("Endringer som mangler i historikken:") }

        treff shouldHaveSize 1
        treff.single() shouldContain "I feiledeHistorikkrader skilles det ikke mellom endringer av behandlingen og av vedtaksresultatet"
        treff.single() shouldNotContain "skiller ikke Melosys"
    }

    @Test
    fun `sier at saksflytens type, status og tidspunkter er med, og nevner ingen feilkø`() {
        val treff = Begrensninger.faste.filter { it.startsWith("Tekniske data:") }

        treff shouldHaveSize 1
        assertSoftly(treff.single()) {
            shouldContain(
                "Saksflytens type, status og tidspunkter er med for saksflyter som er knyttet til en behandling i " +
                    "personens saker (prosessinstanser)",
            )
            shouldContain("Saksflyter som ikke er knyttet til en behandling, er ikke med")
        }
        treff.single() shouldNotContain "feilkø"
    }

    @Test
    fun `sier at auditloggen ikke har oppslag direkte i databasen`() {
        val treff = Begrensninger.faste.filter { it.startsWith("Hvem som har sett på saken:") }

        treff shouldHaveSize 1
        assertSoftly(treff.single()) {
            shouldContain("Auditloggen har bare noen av oppslagene i Melosys")
            shouldContain("logges på brukeren i saken eller dokumentet, ikke på andre personer i saken")
            shouldContain("Oppslag direkte i databasen står ikke der")
            shouldNotContain("har oppslag gjort gjennom Melosys")
        }
    }

    @Test
    fun `nevner faktureringskomponenten blant tjenestene med egen database`() {
        val treff = Begrensninger.faste.filter { it.startsWith("Andre Melosys-tjenester:") }

        treff shouldHaveSize 1
        treff.single() shouldContain "faktureringskomponenten (fakturaserier)"
    }

    @Test
    fun `sier hvilke andre personer som er slått opp`() {
        val treff = Begrensninger.faste.filter { it.startsWith("Andre personer med adressebeskyttelse:") }

        treff shouldHaveSize 1
        assertSoftly(treff.single()) {
            shouldContain("Melosys finner dem ved aktørene i personens saker og ved fødselsnumre og d-numre")
            shouldContain("Et utenlandsk nummer som ser ut som et fødselsnummer, kan bli slått opp")
            shouldEndWith("De som har adressebeskyttelse, er merket i andrePersoner, og NKS må vurdere dem før noe sendes brukeren.")
            shouldNotContain("blir ikke slått opp eller merket")
            shouldContain("med aktør-id utenfor aktørene, eller med et utenlandsk nummer, blir ikke funnet")
            shouldNotContain("et utenlandsk nummer utenfor aktørene")
        }
    }

    @Test
    fun `sier at personer PDL ikke fant, heller ikke er sjekket`() {
        Begrensninger.ikkeSjekketForAdressebeskyttelse(2) shouldContain "IKKE_FUNNET_I_PDL"
    }

    @Test
    fun `sier at bare digitale søknader i andres saker er søkt`() {
        val treff = Begrensninger.faste.filter { it.startsWith("Personen i andres saker:") }

        treff shouldHaveSize 1
        assertSoftly(treff.single()) {
            shouldContain("Digitale søknader i andres saker er søkt slik de kom inn (treffIAndresSøknader)")
            shouldContain("Søknader som ble registrert for hånd, og søknadsdata registrert i Melosys i andres saker, er ikke søkt")
            shouldContain("Registeropplysninger som er lagret i andres saker og nevner personen, for eksempel " +
                "familieopplysninger fra PDL, er heller ikke søkt.")
            shouldNotContain("om personen som er lagret")
        }
    }

    @Test
    fun `omtaler personen uten kjønnede pronomen`() {
        val pronomen = Regex("""(?iU)\b(hun|henne|hennes|han|ham|hans)\b""")
        val tekster = Begrensninger.faste + Begrensninger.ikkeSjekketForAdressebeskyttelse(2)

        assertSoftly {
            tekster.forEach { tekst ->
                withClue(tekst.substringBefore(":")) {
                    pronomen.findAll(tekst).map { it.value }.toList().shouldBeEmpty()
                }
            }
        }
    }
}
