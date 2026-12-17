package no.nav.melosys.service.innsyn

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class IdentsøkTest {

    @Test
    fun `JSON gir stien til hver verdi der identen står alene`() {
        val søknad = """
            {"personOpplysninger": {"medfolgendeFamilie": [
              {"fnr": "$ANNEN", "relasjonsrolle": "BARN"},
              {"fnr": "$FNR", "relasjonsrolle": "EKTEFELLE_SAMBOER"}
            ]}, "fritekst": "Fullmektig er $FNR.", "tall": $FNR}
        """.trimIndent()

        Identsøk.finn(søknad, listOf(FNR)) shouldBe Identplassering(
            "JSON",
            listOf("$.personOpplysninger.medfolgendeFamilie[1].fnr", "$.fritekst", "$.tall"),
        )
    }

    @Test
    fun `XML gir elementstien og attributtene`() {
        val søknad = """
            <?xml version="1.0" encoding="UTF-8"?>
            <ns:soeknad xmlns:ns="urn:test"><personopplysninger><familie><fnr>$ANNEN</fnr></familie>
            <familie><fnr>$FNR</fnr></familie></personopplysninger><fullmektig ident="$FNR"/></ns:soeknad>
        """.trimIndent()

        Identsøk.finn(søknad, listOf(FNR)) shouldBe Identplassering(
            "XML",
            listOf("/soeknad/personopplysninger/familie[2]/fnr", "/soeknad/fullmektig/@ident"),
        )
    }

    @Test
    fun `identen som del av et lengre tall er ikke et treff`() {
        Identsøk.finn("""{"kontonummer": "9$FNR", "id": "${FNR}1"}""", listOf(FNR)).shouldBeNull()
        Identsøk.finn("<a><b>9$FNR</b></a>", listOf(FNR)).shouldBeNull()
    }

    @Test
    fun `identen som navn på et felt i JSON gir stien til feltet`() {
        Identsøk.finn("""{"x": {"$FNR": 1}}""", listOf(FNR)) shouldBe Identplassering("JSON", listOf("$.x.$FNR"))
    }

    @Test
    fun `XML der identen bare står i et elementnavn gir tegnposisjonen`() {
        Identsøk.finn("<a><f$FNR/></a>", listOf(FNR)) shouldBe Identplassering("TEKST", listOf("tegn 5"))
    }

    @Test
    fun `tekst som verken er JSON eller XML gir tegnposisjonen`() {
        Identsøk.finn("fnr: $FNR", listOf(FNR, ANNEN)) shouldBe Identplassering("TEKST", listOf("tegn 5"))
    }

    @Test
    fun `XML med DOCTYPE leses ikke som XML`() {
        val søknad = """<?xml version="1.0"?><!DOCTYPE a [<!ENTITY x SYSTEM "file:///etc/passwd">]><a>$FNR &x;</a>"""

        Identsøk.finn(søknad, listOf(FNR))?.format shouldBe "TEKST"
    }

    companion object {
        private const val FNR = "15858540043"
        private const val ANNEN = "01881040014"
    }
}
