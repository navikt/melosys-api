package no.nav.melosys.service.innsyn

import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import no.nav.melosys.exception.IkkeFunnetException
import no.nav.melosys.exception.IntegrasjonException
import no.nav.melosys.integrasjon.pdl.dto.person.Adressebeskyttelse
import no.nav.melosys.integrasjon.pdl.dto.person.AdressebeskyttelseGradering
import no.nav.melosys.service.innsyn.InnsynUttrekkService.Companion.TABELL
import no.nav.melosys.service.persondata.PersondataService
import org.junit.jupiter.api.Test

class AndrePersonerOppslagTest {

    private val persondataService = mockk<PersondataService>()
    private val oppslag = AndrePersonerOppslag(persondataService)

    @Test
    fun `finner personer i tekst, dokumenter og aktørrader, men ikke henne selv eller tall som ikke er fødselsnumre`() {
        every { persondataService.hentAdressebeskyttelser(any()) } returns emptyList()
        val rader = listOf(
            mapOf(TABELL to "aktoer", "rolle" to "FULLMEKTIG", "person_ident" to FULLMEKTIG, "aktoer_id" to null),
            mapOf(TABELL to "aktoer", "rolle" to "BRUKER", "person_ident" to null, "aktoer_id" to HENNES_AKTØR_ID),
            mapOf(TABELL to "mottatteopplysninger", "data" to Tekstdokument("""{"barn": "$BARN", "bruker": "$HENNES_FNR"}""")),
            mapOf(TABELL to "behandlingsnotat", "tekst" to "Kontonummer 12345678911 og ${BARN}1, ektefelle $EKTEFELLE"),
        )

        val personer = oppslag.finn(rader, setOf(HENNES_FNR, HENNES_AKTØR_ID))

        personer.map { it.ident to it.funnetI } shouldBe listOf(
            FULLMEKTIG to listOf("aktoer.person_ident"),
            BARN to listOf("mottatteopplysninger.data"),
            EKTEFELLE to listOf("behandlingsnotat.tekst"),
        )
    }

    @Test
    fun `graderingen fra PDL, og ukjent når personen ikke finnes eller oppslaget feiler`() {
        every { persondataService.hentAdressebeskyttelser(FULLMEKTIG) } returns listOf(
            Adressebeskyttelse(AdressebeskyttelseGradering.UGRADERT, null),
            Adressebeskyttelse(AdressebeskyttelseGradering.FORTROLIG, null),
        )
        every { persondataService.hentAdressebeskyttelser(BARN) } throws IkkeFunnetException("Fant ikke ident i PDL.")
        every { persondataService.hentAdressebeskyttelser(EKTEFELLE) } throws IntegrasjonException("PDL er nede")
        val rader = listOf(mapOf(TABELL to "behandlingsnotat", "tekst" to "$FULLMEKTIG $BARN $EKTEFELLE"))

        val personer = oppslag.finn(rader, emptySet()).associateBy { it.ident }

        personer.getValue(FULLMEKTIG).let { (it.adressebeskyttet to it.gradering) shouldBe (true to "FORTROLIG") }
        personer.getValue(BARN).let { (it.adressebeskyttet to it.gradering) shouldBe (null to AndrePersonerOppslag.IKKE_FUNNET_I_PDL) }
        personer.getValue(EKTEFELLE).let { (it.adressebeskyttet to it.gradering) shouldBe (null to AndrePersonerOppslag.IKKE_SJEKKET) }
    }

    @Test
    fun `slår opp høyst 50 personer`() {
        every { persondataService.hentAdressebeskyttelser(any()) } returns emptyList()
        val identer = (1..51).map { syntetiskFødselsnummer(it) }
        val rader = listOf(mapOf(TABELL to "behandlingsnotat", "tekst" to identer.joinToString(" ")))

        val personer = oppslag.finn(rader, emptySet())

        personer shouldHaveSize 51
        personer.take(50).map { it.gradering }.toSet() shouldBe setOf("UGRADERT")
        personer.last().let { (it.adressebeskyttet to it.gradering) shouldBe (null to AndrePersonerOppslag.IKKE_SJEKKET) }
        verify(exactly = 50) { persondataService.hentAdressebeskyttelser(any()) }
    }

    /** Syntetisk fødselsnummer med måned + 80, laget her så testfila ikke har numre. */
    private fun syntetiskFødselsnummer(løpenummer: Int): String {
        val vekter1 = listOf(3, 7, 6, 1, 8, 9, 4, 5, 2)
        val vekter2 = listOf(5, 4, 3, 2, 7, 6, 5, 4, 3, 2)
        fun kontrollsiffer(siffer: String, vekter: List<Int>) =
            (11 - siffer.map { it.digitToInt() }.zip(vekter).sumOf { (s, v) -> s * v } % 11).let { if (it == 11) 0 else it }
        return generateSequence(400 + løpenummer * 5) { it + 1 }.firstNotNullOf { individnummer ->
            val grunnlag = "%02d8185%03d".format(løpenummer % 28 + 1, individnummer)
            val k1 = kontrollsiffer(grunnlag, vekter1).takeIf { it < 10 } ?: return@firstNotNullOf null
            val k2 = kontrollsiffer("$grunnlag$k1", vekter2).takeIf { it < 10 } ?: return@firstNotNullOf null
            "$grunnlag$k1$k2"
        }
    }

    companion object {
        private const val HENNES_FNR = "15858540043"
        private const val HENNES_AKTØR_ID = "1000000000101"
        private const val FULLMEKTIG = "11857040084"
        private const val BARN = "01881040014"
        private const val EKTEFELLE = "25928840045"
    }
}
