package no.nav.melosys.service.innsyn

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class RolleversjonerTest {

    private val identer = Personidenter(listOf(FNR), listOf(AKTØR_ID))

    private fun aktørversjon(revisjon: Long, revtype: String, personIdent: String? = null, aktørId: String? = null): Rad = mapOf(
        InnsynRepository.REVISJON to revisjon, "id" to 7L, "saksnummer" to "MEL-1002", "revtype" to revtype,
        "person_ident" to personIdent, "aktoer_id" to aktørId, "utenlandsk_person_id" to "UTL-$revisjon",
        // Klokka går baklengs, så rekkefølgen må komme fra revisjonsnumrene.
        "revisjonstidspunkt" to LocalDateTime.of(2025, 1, 1, 12, 0).minusMinutes(revisjon),
        "registrert_av" to "Z990007", "endret_av" to "Z990008",
    )

    private fun fullmaktversjon(revisjon: Long, revtype: String): Rad =
        mapOf(InnsynRepository.REVISJON to revisjon, "id" to revisjon, "aktoer_id" to 7L, "revtype" to revtype)

    private val versjoner = listOf(
        aktørversjon(5, "ADD", personIdent = ANNEN_FNR),
        aktørversjon(10, "MOD", personIdent = FNR),
        aktørversjon(12, "MOD", personIdent = FNR),
        aktørversjon(15, "MOD", aktørId = ANNEN_AKTØR_ID),
        aktørversjon(17, "MOD", aktørId = ANNEN_AKTØR_ID),
        aktørversjon(20, "MOD", aktørId = AKTØR_ID),
        aktørversjon(22, "DEL", aktørId = AKTØR_ID),
    )

    @Test
    fun `personens versjoner i revisjonsrekkefølge, og versjonen som ga rollen til en annen uten hvem den gikk til`() {
        val iPersonensTid = Rolleversjoner(versjoner.shuffled(java.util.Random(1)), identer).iPersonensTid

        iPersonensTid.map { it[InnsynRepository.REVISJON] } shouldBe listOf(10L, 12L, 15L, 20L, 22L)
        InnsynUttrekkService.tilUttrekksrad(iPersonensTid[2]).keys shouldBe
            setOf("id", "saksnummer", "revtype", "revisjonstidspunkt", "registrertAv", "endretAv")
        iPersonensTid.toString().let {
            it shouldNotContain ANNEN_FNR
            it shouldNotContain ANNEN_AKTØR_ID
            it shouldNotContain "UTL-5"
            it shouldNotContain "UTL-15"
            it shouldNotContain "UTL-17"
        }
    }

    @Test
    fun `fullmaktversjoner bare fra personens tid, ikke fra revisjonen rollen gikk til en annen eller slettingen av den andres fullmakt`() {
        val rolleversjoner = Rolleversjoner(versjoner, identer)
        val fullmaktversjoner = listOf(
            fullmaktversjon(5, "ADD"),
            fullmaktversjon(10, "DEL"),
            fullmaktversjon(10, "ADD"),
            fullmaktversjon(12, "MOD"),
            fullmaktversjon(15, "DEL"),
            fullmaktversjon(15, "ADD"),
            fullmaktversjon(17, "MOD"),
            fullmaktversjon(20, "DEL"),
            fullmaktversjon(20, "ADD"),
            fullmaktversjon(22, "DEL"),
            fullmaktversjon(30, "MOD"),
        )

        fullmaktversjoner.filter(rolleversjoner::erFraPersonensTid).map { it[InnsynRepository.REVISJON] to it["revtype"] } shouldBe
            listOf(10L to "ADD", 12L to "MOD", 20L to "ADD", 22L to "DEL", 30L to "MOD")
    }

    @Test
    fun `uten versjoner er ingen fullmaktversjoner fra personens tid`() {
        val rolleversjoner = Rolleversjoner(emptyList(), identer)

        rolleversjoner.iPersonensTid.shouldBeEmpty()
        listOf(fullmaktversjon(1, "ADD")).filter(rolleversjoner::erFraPersonensTid).shouldBeEmpty()
    }

    companion object {
        private const val FNR = "15858540043"
        private const val AKTØR_ID = "1000000000101"
        private const val ANNEN_FNR = "11857040084"
        private const val ANNEN_AKTØR_ID = "1000000000301"
    }
}
