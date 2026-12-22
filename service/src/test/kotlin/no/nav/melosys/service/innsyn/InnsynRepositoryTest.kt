package no.nav.melosys.service.innsyn

import io.kotest.assertions.throwables.shouldThrow
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLTimeoutException
import javax.sql.DataSource
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class InnsynRepositoryTest {

    private val resultat = mockk<ResultSet>(relaxed = true) { every { next() } returns false }
    private val spørring = mockk<PreparedStatement>(relaxed = true) { every { executeQuery() } returns resultat }
    private val tilkobling = mockk<Connection>(relaxed = true) { every { prepareStatement(any()) } returns spørring }
    private val dataSource = mockk<DataSource>(relaxed = true) { every { connection } returns tilkobling }
    private val repository = InnsynRepository(NamedParameterJdbcTemplate(dataSource))

    @Test
    fun `hver spørring får 40 sekunder når fristen for uttrekket er lengre`() {
        val grense = Uttrekksgrense(Long.MAX_VALUE, Tidsfrist(45.seconds))

        repository.hent(InnsynTabeller.FAGSAK, "saksnummer", listOf("MEL-1"), grense)
        repository.hentVersjoner(InnsynTabeller.AKTOER_AUD, listOf("saksnummer" to listOf("MEL-1")), grense)
        repository.søkICLob("mottatteopplysninger", "original_data", listOf("id"), listOf(FNR), grense)

        verify(exactly = 3) { spørring.queryTimeout = 40 }
    }

    @Test
    fun `spørringen får ikke mer tid enn det som er igjen av fristen`() {
        repository.hent(InnsynTabeller.FAGSAK, "saksnummer", listOf("MEL-1"), Uttrekksgrense(Long.MAX_VALUE, Tidsfrist(4_500.milliseconds)))

        verify { spørring.queryTimeout = 5 }
    }

    @Test
    fun `ingen spørring når fristen er ute`() {
        shouldThrow<UttrekketTokForLangTidException> {
            repository.søkICLob(
                "mottatteopplysninger", "original_data", listOf("id"), listOf(FNR), Uttrekksgrense(Long.MAX_VALUE, Tidsfrist(0.seconds))
            )
        }

        verify(exactly = 0) { tilkobling.prepareStatement(any()) }
    }

    @Test
    fun `spørring som avbrytes fordi tiden er ute, gir feilen for tidsfristen`() {
        every { spørring.executeQuery() } throws SQLTimeoutException("ORA-01013: user requested cancel of current operation", "72000", 1013)

        shouldThrow<UttrekketTokForLangTidException> {
            repository.hent(InnsynTabeller.FAGSAK, "saksnummer", listOf("MEL-1"), Uttrekksgrense(Long.MAX_VALUE, Tidsfrist(45.seconds)))
        }
    }

    companion object {
        private const val FNR = "15858540043"
    }
}
