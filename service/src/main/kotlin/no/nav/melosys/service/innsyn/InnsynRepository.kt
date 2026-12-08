package no.nav.melosys.service.innsyn

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.sql.ResultSet
import java.sql.ResultSetMetaData
import java.sql.Types
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

/** En rad med databasens kolonnenavn. */
typealias Rad = Map<String, Any?>

/** Innholdet i en CLOB, som legges inn som JSON når det kan leses som JSON (D21). */
class Tekstdokument(val tekst: String) {
    override fun toString() = "Tekstdokument(${tekst.length} tegn)"
}

/**
 * Leser tabellene i innsynsuttrekket med én spørring per tabell for alle nøklene. Kolonnene står i [InnsynTabeller].
 * Spørringene bruker bare bindvariabler, så ingen ident havner i SQL-en eller i loggen.
 */
@Component
class InnsynRepository(private val jdbc: NamedParameterJdbcTemplate) {

    fun hent(tabell: InnsynTabell, nøkkel: String, verdier: Collection<Any>, grense: Størrelsesgrense): List<Rad> =
        hent(tabell, listOf(nøkkel to verdier), grense)

    /** Radene der minst én av nøklene har en av verdiene. [fastVilkår] er SQL uten verdier fra brukeren. */
    fun hent(
        tabell: InnsynTabell,
        vilkår: List<Pair<String, Collection<Any>>>,
        grense: Størrelsesgrense,
        fastVilkår: String? = null,
    ): List<Rad> {
        vilkår.forEach { (nøkkel, _) -> require(nøkkel in tabell.kolonner) { "$nøkkel er ikke en kolonne i ${tabell.navn}" } }
        val ikkeTomme = vilkår.map { (nøkkel, verdier) -> nøkkel to verdier.distinct() }.filter { it.second.isNotEmpty() }
        if (ikkeTomme.isEmpty()) return emptyList()

        val deler = if (ikkeTomme.size == 1) {
            ikkeTomme.single().let { (nøkkel, verdier) -> verdier.chunked(MAKS_I_IN).map { listOf(nøkkel to it) } }
        } else {
            check(ikkeTomme.all { it.second.size <= MAKS_I_IN }) { "For mange nøkler i spørringen mot ${tabell.navn}" }
            listOf(ikkeTomme)
        }
        return deler.flatMap { del ->
            val parametre = del.mapIndexed { i, (_, verdier) -> "v$i" to verdier }.toMap()
            val hvor = del.mapIndexed { i, (nøkkel, _) -> "$nøkkel in (:v$i)" }.joinToString(" or ", "(", ")")
            jdbc.query(
                "select ${tabell.kolonner.joinToString()} from ${tabell.navn} " +
                    "where $hvor${fastVilkår?.let { " and $it" } ?: ""} order by ${tabell.sortering}",
                parametre,
            ) { rs, _ -> lesRad(rs, grense) }
        }
    }

    /** Versjonene fra Envers, med revisjonstypen som tekst og tidspunktet fra `revinfo`. */
    fun hentVersjoner(tabell: InnsynTabell, vilkår: List<Pair<String, Collection<Any>>>, grense: Størrelsesgrense): List<Rad> {
        require(tabell == InnsynTabeller.AKTOER_AUD || tabell == InnsynTabeller.FULLMAKT_AUD)
        vilkår.forEach { (nøkkel, verdier) ->
            require(nøkkel in tabell.kolonner)
            check(verdier.size <= MAKS_I_IN) { "For mange nøkler i spørringen mot ${tabell.navn}" }
        }
        val ikkeTomme = vilkår.filter { it.second.isNotEmpty() }
        if (ikkeTomme.isEmpty()) return emptyList()

        val parametre = ikkeTomme.mapIndexed { i, (_, verdier) -> "v$i" to verdier.distinct() }.toMap()
        val hvor = ikkeTomme.mapIndexed { i, (nøkkel, _) -> "a.$nøkkel in (:v$i)" }.joinToString(" or ")
        return jdbc.query(
            "select ${tabell.kolonner.joinToString { "a.$it" }}, r.revtstmp as revisjonstidspunkt " +
                "from ${tabell.navn} a join revinfo r on r.rev = a.rev where $hvor order by r.revtstmp, a.id",
            parametre,
        ) { rs, _ ->
            lesRad(rs, grense).toMutableMap().apply {
                put("revtype", REVISJONSTYPER[(get("revtype") as Long?)?.toInt()] ?: get("revtype"))
                put("revisjonstidspunkt", (get("revisjonstidspunkt") as Long?)?.let { tilOsloTid(it) })
            }
        }
    }

    /**
     * Rader der en av identene står i CLOB-en [kolonne]. `dbms_lob.instr` treffer også delstrenger, så treffene må
     * sjekkes etterpå. Ett kall til `dbms_lob.instr` per ident, fordi hvert leser CLOB-en på nytt (Q-2 i planen).
     */
    fun søkICLob(fra: String, kolonne: String, felt: List<String>, identer: Collection<String>): List<Map<String, Any?>> {
        if (identer.isEmpty()) return emptyList()
        val parametre = identer.distinct().mapIndexed { i, ident -> "i$i" to ident }.toMap()
        val hvor = parametre.keys.joinToString(" or ") { "dbms_lob.instr($kolonne, :$it) > 0" }
        return jdbc.query("select ${felt.joinToString()}, $kolonne as innhold from $fra where $hvor", parametre) { rs, _ ->
            lesRad(rs, Størrelsesgrense.UBEGRENSET)
        }
    }

    private fun lesRad(rs: ResultSet, grense: Størrelsesgrense): Rad {
        val metadata = rs.metaData
        return (1..metadata.columnCount).associate { i -> metadata.getColumnLabel(i).lowercase() to lesVerdi(rs, metadata, i, grense) }
    }

    private fun lesVerdi(rs: ResultSet, metadata: ResultSetMetaData, i: Int, grense: Størrelsesgrense): Any? =
        when (metadata.getColumnType(i)) {
            Types.TIMESTAMP, Types.DATE, Types.TIMESTAMP_WITH_TIMEZONE -> rs.getTimestamp(i)?.toLocalDateTime()?.let {
                if (metadata.getColumnTypeName(i) == "DATE" && it.toLocalTime() == LocalTime.MIDNIGHT) it.toLocalDate() else it
            }
            Types.NUMERIC, Types.DECIMAL, Types.INTEGER, Types.BIGINT, Types.SMALLINT -> rs.getBigDecimal(i)?.let(::tilTall)
            Types.BINARY, Types.VARBINARY -> rs.getBytes(i)?.let(::tilUuidEllerHex)
            Types.CHAR -> rs.getString(i)?.trimEnd()
            Types.CLOB, Types.NCLOB -> rs.getString(i)?.also { grense.leggTil(it.length) }?.let(::Tekstdokument)
            else -> rs.getString(i)?.also { grense.leggTil(it.length) }
        }

    private fun tilTall(tall: BigDecimal): Any {
        val utenNuller = tall.stripTrailingZeros()
        return if (utenNuller.scale() <= 0 && utenNuller.precision() - utenNuller.scale() <= 18) utenNuller.toLong() else tall
    }

    private fun tilUuidEllerHex(bytes: ByteArray): String =
        if (bytes.size == 16) ByteBuffer.wrap(bytes).let { UUID(it.long, it.long).toString() }
        else bytes.joinToString("") { "%02x".format(it) }

    private fun tilOsloTid(epochMillis: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), OSLO)

    companion object {
        private const val MAKS_I_IN = 1000
        private val OSLO = ZoneId.of("Europe/Oslo")
        private val REVISJONSTYPER = mapOf(0 to "ADD", 1 to "MOD", 2 to "DEL")
    }
}

/** Grensen på svarets størrelse (plan, «Måling»): teller tegnene i tekstkolonnene mens radene leses. */
class Størrelsesgrense(private val maksTegn: Long) {
    var tegn: Long = 0
        private set

    fun leggTil(antall: Int) {
        tegn += antall
        if (tegn > maksTegn) throw UttrekketErForStortException(maksTegn)
    }

    companion object {
        val UBEGRENSET get() = Størrelsesgrense(Long.MAX_VALUE)
    }
}
