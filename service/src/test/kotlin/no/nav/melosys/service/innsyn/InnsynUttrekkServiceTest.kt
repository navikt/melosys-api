package no.nav.melosys.service.innsyn

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test

class InnsynUttrekkServiceTest {

    private val repository = mockk<InnsynRepository>()
    private val service = InnsynUttrekkService(repository)

    private val tabeller = mutableMapOf<InnsynTabell, List<Rad>>()

    private fun lagDatabase() {
        every { repository.hent(any(), any<String>(), any(), any()) } answers {
            radene(firstArg(), listOf(secondArg<String>() to thirdArg()))
        }
        every { repository.hent(any(), any<List<Pair<String, Collection<Any>>>>(), any(), any()) } answers {
            radene(firstArg(), secondArg())
        }
        every { repository.hentVersjoner(any(), any(), any()) } returns emptyList()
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

    companion object {
        private const val FNR = "15858540043"
        private const val AKTØR_ID = "1000000000101"
        private const val SAKSNUMMER = "MEL-1001"
    }
}
