package no.nav.melosys.service.innsyn

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class RolleversjonerTest {

    @Test
    fun `historikk fra samme millisekund som hennes siste versjon hører til tiden hennes`() {
        val versjoner = listOf(
            mapOf("id" to 1L, "revtype" to "ADD", "person_ident" to FNR, "revisjonstidspunkt" to LocalDateTime.of(2025, 1, 1, 12, 0, 0, 100_000_000)),
            mapOf("id" to 1L, "revtype" to "DEL", "person_ident" to FNR, "revisjonstidspunkt" to LocalDateTime.of(2025, 1, 1, 12, 0, 0, 200_000_000)),
        )

        val rolleversjoner = Rolleversjoner(versjoner, Personidenter(listOf(FNR), emptyList()))

        rolleversjoner.iHennesTid(LocalDateTime.of(2025, 1, 1, 12, 0, 0, 200_500_000)) shouldBe true
        rolleversjoner.iHennesTid(LocalDateTime.of(2025, 1, 1, 12, 0, 0, 201_000_000)) shouldBe false
    }

    companion object {
        private const val FNR = "15858540043"
    }
}
