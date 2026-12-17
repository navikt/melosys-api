package no.nav.melosys.service.innsyn

import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class InnsynUttrekkTest {

    @Test
    fun `toString viser ingen identer og ikke referansen`() {
        val annenPerson = AnnenPerson(ANNEN, listOf("mottatteopplysninger.data"), false, "UGRADERT")
        val omUttrekket = OmUttrekket(
            LocalDateTime.now(), REFERANSE, listOf(FNR), listOf(AKTØR_ID), emptyList(), listOf(annenPerson),
        )
        val uttrekk = InnsynUttrekk(
            omUttrekket = omUttrekket,
            saker = emptyList(),
            rollerIAndreSaker = listOf(
                RolleIAnnenSak("MEL-1", listOf(mapOf("personIdent" to FNR)), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
            ),
            treffIAndresSøknader = listOf(SøknadTreff("MEL-2", "mottatteopplysninger", "original_data", "1", null, "JSON", listOf("$.x.$FNR"))),
        )

        listOf(InnsynForespørsel(FNR, "NKS $FNR"), annenPerson, omUttrekket, uttrekk).map { it.toString() }.forEach { tekst ->
            tekst shouldNotContain FNR
            tekst shouldNotContain ANNEN
            tekst shouldNotContain AKTØR_ID
            tekst shouldNotContain REFERANSE
        }
    }

    companion object {
        private const val REFERANSE = "MELOSYS-8462"
        private const val FNR = "15858540043"
        private const val ANNEN = "01881040014"
        private const val AKTØR_ID = "1000000000001"
    }
}
