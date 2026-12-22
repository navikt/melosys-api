package no.nav.melosys.service.innsyn

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class InnsynUttrekkServiceTest {

    private val repository = mockk<InnsynRepository>()
    private val service = InnsynUttrekkService(repository)

    private val tabeller = mutableMapOf<InnsynTabell, List<Rad>>()
    private val versjoner = mutableMapOf<InnsynTabell, List<Rad>>()

    private fun lagDatabase() {
        every { repository.hent(any(), any<String>(), any(), any()) } answers {
            radene(firstArg(), listOf(secondArg<String>() to thirdArg()))
        }
        every { repository.hent(any(), any<List<Pair<String, Collection<Any>>>>(), any(), any()) } answers {
            radene(firstArg(), secondArg())
        }
        every { repository.hentVersjoner(any(), any(), any()) } answers {
            versjoner[firstArg()].orEmpty().filter { rad -> secondArg<List<Pair<String, Collection<Any>>>>().any { (kolonne, verdier) -> rad[kolonne] in verdier } }
        }
        every { repository.søkICLob(any(), any(), any(), any(), any()) } returns emptyList()
    }

    private fun radene(tabell: InnsynTabell, vilkår: List<Pair<String, Collection<Any>>>): List<Rad> =
        tabeller[tabell].orEmpty().filter { rad -> vilkår.any { (kolonne, verdier) -> rad[kolonne] in verdier } }

    @Test
    fun `trygdeavgiftsperioden hører bare til behandlingen med perioden fra samme tabell, selv om en annen periode har samme id`() {
        tabeller[InnsynTabeller.FAGSAK] = listOf(mapOf("saksnummer" to SAKSNUMMER))
        tabeller[InnsynTabeller.AKTOER] = listOf(mapOf("id" to 1L, "saksnummer" to SAKSNUMMER, "rolle" to "BRUKER", "aktoer_id" to AKTØR_ID))
        tabeller[InnsynTabeller.BEHANDLING] = listOf(
            mapOf("id" to 1L, "saksnummer" to SAKSNUMMER),
            mapOf("id" to 2L, "saksnummer" to SAKSNUMMER),
        )
        tabeller[InnsynTabeller.MEDLEMSKAPSPERIODE] = listOf(mapOf("id" to 10L, "behandlingsresultat_id" to 1L))
        tabeller[InnsynTabeller.LOVVALG_PERIODE] = listOf(mapOf("id" to 10L, "beh_resultat_id" to 2L))
        tabeller[InnsynTabeller.TRYGDEAVGIFTSPERIODE] = listOf(
            mapOf("id" to 100L, "medlemskapsperiode_id" to 10L, "lovvalg_periode_id" to null, "inntektsperiode_id" to 1000L),
        )
        tabeller[InnsynTabeller.TRYGDEAVGIFTSPERIODE_GRUNNLAG] = listOf(mapOf("id" to 200L, "trygdeavgiftsperiode_id" to 100L))
        tabeller[InnsynTabeller.INNTEKTSPERIODE] = listOf(mapOf("id" to 1000L))
        lagDatabase()

        val (behandling1, behandling2) = service.hent(Personidenter(listOf(FNR), listOf(AKTØR_ID)), Long.MAX_VALUE)
            .saker.single().behandlinger

        behandling1.trygdeavgiftsperioder.map { it["id"] } shouldBe listOf(100L)
        behandling1.trygdeavgiftsperiodeGrunnlag.map { it["id"] } shouldBe listOf(200L)
        behandling1.inntektsperioder.map { it["id"] } shouldBe listOf(1000L)
        behandling2.trygdeavgiftsperioder.shouldBeEmpty()
        behandling2.trygdeavgiftsperiodeGrunnlag.shouldBeEmpty()
        behandling2.inntektsperioder.shouldBeEmpty()
    }

    @Test
    fun `feilede historikkrader står i tidsrekkefølge, også på tvers av behandling og aktør`() {
        tabeller[InnsynTabeller.FAGSAK] = listOf(mapOf("saksnummer" to SAKSNUMMER))
        tabeller[InnsynTabeller.AKTOER] = listOf(mapOf("id" to 1L, "saksnummer" to SAKSNUMMER, "rolle" to "BRUKER", "aktoer_id" to AKTØR_ID))
        tabeller[InnsynTabeller.BEHANDLING] = listOf(mapOf("id" to 5L, "saksnummer" to SAKSNUMMER))
        tabeller[InnsynTabeller.FEILLOGG_DVH] = listOf(
            mapOf("kilde_tabell" to "BEHANDLING", "kilde_pk" to 5L, "dml_flagg" to "U", "trans_tid" to LocalDateTime.of(2025, 2, 1, 12, 0)),
            mapOf("kilde_tabell" to "AKTOER", "kilde_pk" to 1L, "dml_flagg" to "U", "trans_tid" to LocalDateTime.of(2025, 1, 1, 12, 0)),
        )
        lagDatabase()

        val feilede = service.hent(Personidenter(listOf(FNR), listOf(AKTØR_ID)), Long.MAX_VALUE).saker.single().historikk.feiledeHistorikkrader

        feilede.map { it["kildetabell"] } shouldBe listOf("AKTOER", "BEHANDLING")
    }

    @Test
    fun `rolle i en annen sak uten versjoner har bare historikken med personens aktør-id`() {
        val rad = mapOf("id" to 7L, "saksnummer" to ANNEN_SAK)
        tabeller[InnsynTabeller.AKTOER] = listOf(rad + mapOf("rolle" to "FULLMEKTIG", "person_ident" to FNR))
        tabeller[InnsynTabeller.AKTOR_DVH] = listOf(
            rad + mapOf("aktoer_id" to null, "dml_flagg" to "I", "trans_tid" to LocalDateTime.of(2022, 1, 1, 12, 0)),
            rad + mapOf("aktoer_id" to AKTØR_ID, "dml_flagg" to "U", "trans_tid" to LocalDateTime.of(2022, 2, 1, 12, 0)),
        )
        tabeller[InnsynTabeller.FEILLOGG_DVH] = listOf(
            mapOf("kilde_tabell" to "AKTOER", "kilde_pk" to 7L, "dml_flagg" to "U", "trans_tid" to LocalDateTime.of(2022, 3, 1, 12, 0)),
        )
        lagDatabase()

        val rolle = service.hent(Personidenter(listOf(FNR), listOf(AKTØR_ID)), Long.MAX_VALUE).rollerIAndreSaker.single()

        rolle.aktørHistorikk.map { it["dmlFlagg"] } shouldBe listOf("U")
        rolle.feiledeHistorikkrader.shouldBeEmpty()
    }

    @Test
    fun `rolle i en annen sak med versjoner har bare historikken med personens aktør-id og ingen feilede historikkrader`() {
        val rad = mapOf("id" to 7L, "saksnummer" to ANNEN_SAK)
        tabeller[InnsynTabeller.AKTOER] = listOf(rad + mapOf("rolle" to "FULLMEKTIG", "person_ident" to FNR))
        versjoner[InnsynTabeller.AKTOER_AUD] = listOf(
            rad + mapOf(
                InnsynRepository.REVISJON to 1L, "revtype" to "ADD", "person_ident" to FNR, "revisjonstidspunkt" to LocalDateTime.of(2024, 1, 1, 12, 0),
            ),
        )
        tabeller[InnsynTabeller.AKTOR_DVH] = listOf(
            rad + mapOf("aktoer_id" to null, "dml_flagg" to "I", "trans_tid" to LocalDateTime.of(2024, 1, 1, 12, 0)),
            rad + mapOf("aktoer_id" to null, "dml_flagg" to "U", "trans_tid" to LocalDateTime.of(2024, 2, 1, 12, 0)),
            rad + mapOf("aktoer_id" to AKTØR_ID, "dml_flagg" to "U", "trans_tid" to LocalDateTime.of(2024, 3, 1, 12, 0)),
        )
        tabeller[InnsynTabeller.FEILLOGG_DVH] = listOf(
            mapOf("kilde_tabell" to "AKTOER", "kilde_pk" to 7L, "dml_flagg" to "U", "trans_tid" to LocalDateTime.of(2024, 2, 1, 12, 0)),
        )
        lagDatabase()

        val rolle = service.hent(Personidenter(listOf(FNR), listOf(AKTØR_ID)), Long.MAX_VALUE).rollerIAndreSaker.single()

        rolle.aktørVersjoner.map { it["revtype"] } shouldBe listOf("ADD")
        rolle.aktørHistorikk.map { it["aktoerId"] to it["dmlFlagg"] } shouldBe listOf(AKTØR_ID to "U")
        rolle.feiledeHistorikkrader.shouldBeEmpty()
    }

    @Test
    fun `rolle som går til en annen mellom søket og innlastingen, gir ikke den andres ident eller fullmakter`() {
        val rad = mapOf("id" to 7L, "saksnummer" to ANNEN_SAK, "rolle" to "FULLMEKTIG")
        tabeller[InnsynTabeller.AKTOER] = listOf(rad + mapOf("person_ident" to ANNEN_FNR, "aktoer_id" to ANNEN_AKTØR_ID))
        tabeller[InnsynTabeller.FULLMAKT] = listOf(mapOf("id" to 70L, "aktoer_id" to 7L, "type" to "FULLMEKTIG_ARBEIDSGIVER"))
        versjoner[InnsynTabeller.AKTOER_AUD] = listOf(
            rad + mapOf(InnsynRepository.REVISJON to 1L, "revtype" to "ADD", "person_ident" to FNR),
            rad + mapOf(InnsynRepository.REVISJON to 2L, "revtype" to "MOD", "person_ident" to ANNEN_FNR, "aktoer_id" to ANNEN_AKTØR_ID),
        )
        lagDatabase()
        every {
            repository.hent(InnsynTabeller.AKTOER, listOf("person_ident" to listOf(FNR), "aktoer_id" to listOf(AKTØR_ID)), any(), any())
        } returns listOf(rad + mapOf("person_ident" to FNR))

        val rolle = service.hent(Personidenter(listOf(FNR), listOf(AKTØR_ID)), Long.MAX_VALUE).rollerIAndreSaker.single()

        rolle.aktører.shouldBeEmpty()
        rolle.fullmakter.shouldBeEmpty()
        rolle.aktørVersjoner.map { it["revtype"] to it["personIdent"] } shouldBe listOf("ADD" to FNR, "MOD" to null)
        rolle.toString() shouldNotContain ANNEN_FNR
        rolle.toString() shouldNotContain ANNEN_AKTØR_ID
        rolle.toString() shouldNotContain "FULLMEKTIG_ARBEIDSGIVER"
    }

    companion object {
        private const val ANNEN_FNR = "01881040014"
        private const val ANNEN_AKTØR_ID = "1000000000202"
        private const val FNR = "15858540043"
        private const val AKTØR_ID = "1000000000101"
        private const val SAKSNUMMER = "MEL-1001"
        private const val ANNEN_SAK = "MEL-1002"
    }
}
