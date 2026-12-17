package no.nav.melosys.service.innsyn

import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.comparables.shouldBeLessThanOrEqualTo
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
import java.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

class AndrePersonerOppslagTest {

    private val persondataService = mockk<PersondataService>()
    private val oppslag = AndrePersonerOppslag(persondataService)

    @Test
    fun `finner personer i tekst, dokumenter og aktørrader, men ikke personen selv eller tall som ikke er fødselsnumre`() {
        every { persondataService.hentAdressebeskyttelser(any(), any()) } returns emptyList()
        val rader = listOf(
            mapOf(TABELL to "aktoer", "rolle" to "FULLMEKTIG", "person_ident" to FULLMEKTIG, "aktoer_id" to null),
            mapOf(TABELL to "aktoer", "rolle" to "BRUKER", "person_ident" to null, "aktoer_id" to PERSONENS_AKTØR_ID),
            mapOf(TABELL to "mottatteopplysninger", "data" to Tekstdokument("""{"barn": "$BARN", "bruker": "$PERSONENS_FNR"}""")),
            mapOf(TABELL to "behandlingsnotat", "tekst" to "Kontonummer 12345678911 og ${BARN}1, ektefelle $EKTEFELLE"),
        )

        val personer = oppslag.finn(rader, setOf(PERSONENS_FNR, PERSONENS_AKTØR_ID), Tidsfrist.INGEN)

        personer.map { it.ident to it.funnetI } shouldBe listOf(
            FULLMEKTIG to listOf("aktoer.person_ident"),
            BARN to listOf("mottatteopplysninger.data"),
            EKTEFELLE to listOf("behandlingsnotat.tekst"),
        )
    }

    @Test
    fun `graderingen fra PDL, og ukjent når personen ikke finnes eller oppslaget feiler`() {
        every { persondataService.hentAdressebeskyttelser(FULLMEKTIG, any()) } returns listOf(
            Adressebeskyttelse(AdressebeskyttelseGradering.UGRADERT, null),
            Adressebeskyttelse(AdressebeskyttelseGradering.FORTROLIG, null),
        )
        every { persondataService.hentAdressebeskyttelser(BARN, any()) } throws IkkeFunnetException("Fant ikke ident i PDL.")
        every { persondataService.hentAdressebeskyttelser(EKTEFELLE, any()) } throws IntegrasjonException("PDL er nede")
        val rader = listOf(mapOf(TABELL to "behandlingsnotat", "tekst" to "$FULLMEKTIG $BARN $EKTEFELLE"))

        val personer = oppslag.finn(rader, emptySet(), Tidsfrist.INGEN).associateBy { it.ident }

        personer.getValue(FULLMEKTIG).let { (it.adressebeskyttet to it.gradering) shouldBe (true to "FORTROLIG") }
        personer.getValue(BARN).let { (it.adressebeskyttet to it.gradering) shouldBe (null to AndrePersonerOppslag.IKKE_FUNNET_I_PDL) }
        personer.getValue(EKTEFELLE).let { (it.adressebeskyttet to it.gradering) shouldBe (null to AndrePersonerOppslag.IKKE_SJEKKET) }
    }

    @Test
    fun `slår opp høyst 50 personer`() {
        every { persondataService.hentAdressebeskyttelser(any(), any()) } returns emptyList()
        val identer = (1..51).map { syntetiskFødselsnummer(it) }
        val rader = listOf(mapOf(TABELL to "behandlingsnotat", "tekst" to identer.joinToString(" ")))

        val personer = oppslag.finn(rader, emptySet(), Tidsfrist.INGEN)

        personer shouldHaveSize 51
        personer.take(50).map { it.gradering }.toSet() shouldBe setOf("UGRADERT")
        personer.last().let { (it.adressebeskyttet to it.gradering) shouldBe (null to AndrePersonerOppslag.IKKE_SJEKKET) }
        verify(exactly = 50) { persondataService.hentAdressebeskyttelser(any(), any()) }
    }

    @Test
    fun `oppslagene stopper etter 10 sekunder til sammen, også når hvert kall tar 6 sekunder`() {
        val tidsgrenser = mutableListOf<Duration>()
        every { persondataService.hentAdressebeskyttelser(any(), capture(tidsgrenser)) } answers { pdlSomBrukerSekunder(6, secondArg()) }
        val rader = listOf(mapOf(TABELL to "behandlingsnotat", "tekst" to "$FULLMEKTIG $BARN $EKTEFELLE"))

        val start = TimeSource.Monotonic.markNow()
        val personer = oppslag.finn(rader, emptySet(), Tidsfrist.INGEN)

        start.elapsedNow() shouldBeLessThan 10.5.seconds
        personer.map { it.gradering } shouldBe listOf("UGRADERT", AndrePersonerOppslag.IKKE_SJEKKET, AndrePersonerOppslag.IKKE_SJEKKET)
        tidsgrenser shouldHaveSize 2
        tidsgrenser[0] shouldBeLessThanOrEqualTo Duration.ofSeconds(10)
        tidsgrenser[1] shouldBeLessThanOrEqualTo Duration.ofSeconds(4)
    }

    @Test
    fun `oppslagene får ikke mer tid enn fristen for hele uttrekket, og ingen oppslag etter at den er ute`() {
        every { persondataService.hentAdressebeskyttelser(any(), any()) } answers { pdlSomBrukerSekunder(6, secondArg()) }
        val rader = listOf(mapOf(TABELL to "behandlingsnotat", "tekst" to "$FULLMEKTIG $BARN"))

        val start = TimeSource.Monotonic.markNow()
        val personer = oppslag.finn(rader, emptySet(), Tidsfrist(1.seconds))

        start.elapsedNow() shouldBeLessThan 1.5.seconds
        personer.map { it.gradering } shouldBe listOf(AndrePersonerOppslag.IKKE_SJEKKET, AndrePersonerOppslag.IKKE_SJEKKET)
        verify(exactly = 1) { persondataService.hentAdressebeskyttelser(any(), any()) }
    }

    /** Som PDLClient: svarer etter [sekunder], eller gir opp ved tidsgrensen. */
    private fun pdlSomBrukerSekunder(sekunder: Long, tidsgrense: Duration): List<Adressebeskyttelse> {
        val svartid = Duration.ofSeconds(sekunder)
        if (tidsgrense < svartid) {
            Thread.sleep(tidsgrense.toMillis())
            throw IllegalStateException("Timeout on blocking read")
        }
        Thread.sleep(svartid.toMillis())
        return emptyList()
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
        private const val PERSONENS_FNR = "15858540043"
        private const val PERSONENS_AKTØR_ID = "1000000000101"
        private const val FULLMEKTIG = "11857040084"
        private const val BARN = "01881040014"
        private const val EKTEFELLE = "25928840045"
    }
}
