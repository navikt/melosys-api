package no.nav.melosys.itest

import io.kotest.assertions.assertSoftly
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import no.nav.melosys.service.innsyn.InnsynTabeller
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate

/**
 * D26 i planen for MELOSYS-8462: en ny tabell eller kolonne skal verken falle stille ut av innsynsuttrekket eller
 * komme med uten at noen har tatt stilling til den. Står den ikke i [InnsynTabeller], feiler testen.
 */
class InnsynSkjemaIT(@Autowired private val jdbcTemplate: JdbcTemplate) : DataJpaTestBase() {

    @Test
    fun `hver tabell og kolonne i skjemaet er enten med i innsynsuttrekket eller utelatt med begrunnelse`() {
        val skjema: Map<String, Set<String>> = jdbcTemplate.query(
            """
            select lower(c.table_name), lower(c.column_name)
            from user_tab_columns c join user_tables t on t.table_name = c.table_name
            where t.dropped = 'NO'
            """.trimIndent()
        ) { rs, _ -> rs.getString(1) to rs.getString(2) }
            .groupBy({ it.first }, { it.second })
            .mapValues { it.value.toSet() }
        val tabeller = InnsynTabeller.alle.associateBy { it.navn }

        val ukjenteTabeller = skjema.keys - tabeller.keys - InnsynTabeller.utelatteTabeller.keys
        val ukjenteKolonner = tabeller.values.flatMap { tabell ->
            skjema[tabell.navn].orEmpty().filter { it !in tabell.kolonner && it !in tabell.utelatt }.map { "${tabell.navn}.$it" }
        }
        val kolonnerSomIkkeFinnes = tabeller.values.flatMap { tabell ->
            (tabell.kolonner + tabell.utelatt.keys).filter { it !in skjema[tabell.navn].orEmpty() }.map { "${tabell.navn}.$it" }
        }
        val utelatteTabellerSomIkkeFinnes = InnsynTabeller.utelatteTabeller.keys - skjema.keys

        assertSoftly {
            withClue("Tabeller som verken er med i InnsynTabeller.alle eller i InnsynTabeller.utelatteTabeller") {
                ukjenteTabeller.shouldBeEmpty()
            }
            withClue("Kolonner som verken er med i uttrekket eller utelatt i InnsynTabeller") {
                ukjenteKolonner.shouldBeEmpty()
            }
            withClue("Kolonner i InnsynTabeller som ikke finnes i skjemaet") {
                kolonnerSomIkkeFinnes.shouldBeEmpty()
            }
            withClue("Utelatte tabeller i InnsynTabeller som ikke finnes i skjemaet") {
                utelatteTabellerSomIkkeFinnes.shouldBeEmpty()
            }
        }
    }
}
