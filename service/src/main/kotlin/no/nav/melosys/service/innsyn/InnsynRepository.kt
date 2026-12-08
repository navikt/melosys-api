package no.nav.melosys.service.innsyn

import org.springframework.dao.DataAccessException
import org.springframework.dao.QueryTimeoutException
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.sql.ResultSet
import java.sql.ResultSetMetaData
import java.sql.SQLException
import java.sql.Types
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlin.math.ceil
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit

/** En rad med databasens kolonnenavn. */
typealias Rad = Map<String, Any?>

/** Innholdet i en CLOB, som legges inn som JSON når det kan leses som JSON, så det ikke står som escapet tekst i svaret. */
class Tekstdokument(val tekst: String) {
    override fun toString() = "Tekstdokument(${tekst.length} tegn)"
}

/**
 * Leser tabellene i innsynsuttrekket med én spørring per tabell for alle nøklene. Kolonnene står i [InnsynTabeller].
 * Spørringene bruker bare bindvariabler, så ingen ident havner i SQL-en eller i loggen. Hver spørring avbrytes etter
 * [MAKS_TID_PER_SPØRRING] eller når fristen for uttrekket går ut, så den ikke fortsetter etter at nginx har gitt opp.
 */
@Component
class InnsynRepository(private val jdbc: NamedParameterJdbcTemplate) {

    fun hent(tabell: InnsynTabell, nøkkel: String, verdier: Collection<Any>, grense: Uttrekksgrense): List<Rad> =
        hent(tabell, listOf(nøkkel to verdier), grense)

    /** Radene der minst én av nøklene har en av verdiene. [fastVilkår] er SQL uten verdier fra brukeren. */
    fun hent(
        tabell: InnsynTabell,
        vilkår: List<Pair<String, Collection<Any>>>,
        grense: Uttrekksgrense,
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
            spør(
                "select ${tabell.kolonner.joinToString()} from ${tabell.navn} " +
                    "where $hvor${fastVilkår?.let { " and $it" } ?: ""} order by ${tabell.sortering}",
                parametre,
                grense,
            ) { lesRad(it, grense) }
        }
    }

    /**
     * Versjonene fra Envers i revisjonsrekkefølge, med revisjonstypen som tekst og tidspunktet fra `revinfo`.
     * Revisjonsnummeret står under [REVISJON] og tas bort i svaret.
     */
    fun hentVersjoner(tabell: InnsynTabell, vilkår: List<Pair<String, Collection<Any>>>, grense: Uttrekksgrense): List<Rad> {
        require(tabell == InnsynTabeller.AKTOER_AUD || tabell == InnsynTabeller.FULLMAKT_AUD)
        vilkår.forEach { (nøkkel, verdier) ->
            require(nøkkel in tabell.kolonner)
            check(verdier.size <= MAKS_I_IN) { "For mange nøkler i spørringen mot ${tabell.navn}" }
        }
        val ikkeTomme = vilkår.filter { it.second.isNotEmpty() }
        if (ikkeTomme.isEmpty()) return emptyList()

        val parametre = ikkeTomme.mapIndexed { i, (_, verdier) -> "v$i" to verdier.distinct() }.toMap()
        val hvor = ikkeTomme.mapIndexed { i, (nøkkel, _) -> "a.$nøkkel in (:v$i)" }.joinToString(" or ")
        return spør(
            "select ${tabell.kolonner.joinToString { "a.$it" }}, r.revtstmp as revisjonstidspunkt, a.rev " +
                "from ${tabell.navn} a join revinfo r on r.rev = a.rev where $hvor order by a.rev, a.id",
            parametre,
            grense,
        ) { rs ->
            lesRad(rs, grense).toMutableMap().apply {
                put("revtype", REVISJONSTYPER[(get("revtype") as Long?)?.toInt()] ?: get("revtype"))
                put("revisjonstidspunkt", (get("revisjonstidspunkt") as Long?)?.let { tilOsloTid(it) })
                put(REVISJON, remove("rev"))
            }
        }
    }

    /**
     * Rader der en av identene står i CLOB-en [kolonne]. `dbms_lob.instr` treffer også delstrenger, så treffene må
     * sjekkes etterpå. Ett kall til `dbms_lob.instr` per ident, fordi hvert leser CLOB-en på nytt.
     * Hele CLOB-en leses for å finne hvor identen står, så den teller med i [grense] selv om bare stien er med i svaret.
     */
    fun søkICLob(
        fra: String,
        kolonne: String,
        felt: List<String>,
        identer: Collection<String>,
        grense: Uttrekksgrense,
    ): List<Map<String, Any?>> {
        if (identer.isEmpty()) return emptyList()
        val parametre = identer.distinct().mapIndexed { i, ident -> "i$i" to ident }.toMap()
        val hvor = parametre.keys.joinToString(" or ") { "dbms_lob.instr($kolonne, :$it) > 0" }
        return spør("select ${felt.joinToString()}, $kolonne as innhold from $fra where $hvor", parametre, grense) { lesRad(it, grense) }
    }

    private fun <T> spør(sql: String, parametre: Map<String, Any>, grense: Uttrekksgrense, rad: (ResultSet) -> T): List<T> {
        grense.frist.sjekk()
        val sekunder = ceil(minOf(MAKS_TID_PER_SPØRRING, grense.frist.gjenstår).toDouble(DurationUnit.SECONDS)).toInt()
        return try {
            jdbc.execute(sql, parametre) { spørring ->
                spørring.queryTimeout = sekunder
                spørring.executeQuery().use { rs -> buildList { while (rs.next()) add(rad(rs)) } }
            }.orEmpty()
        } catch (e: DataAccessException) {
            if (e is QueryTimeoutException || (e.mostSpecificCause as? SQLException)?.errorCode == ORA_AVBRUTT) {
                throw UttrekketTokForLangTidException()
            }
            throw e
        }
    }

    private fun lesRad(rs: ResultSet, grense: Uttrekksgrense): Rad {
        val metadata = rs.metaData
        return (1..metadata.columnCount).associate { i -> metadata.getColumnLabel(i).lowercase() to lesVerdi(rs, metadata, i, grense) }
    }

    private fun lesVerdi(rs: ResultSet, metadata: ResultSetMetaData, i: Int, grense: Uttrekksgrense): Any? =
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
        internal const val REVISJON = "\$revisjon"
        private const val MAKS_I_IN = 1000
        private val MAKS_TID_PER_SPØRRING = 40.seconds
        private const val ORA_AVBRUTT = 1013
        private val OSLO = ZoneId.of("Europe/Oslo")
        private val REVISJONSTYPER = mapOf(0 to "ADD", 1 to "MOD", 2 to "DEL")
    }
}

/**
 * Grensene for uttrekket: tegnene i tekstkolonnene som er lest inn, talt mens radene leses, og
 * fristen for hele uttrekket.
 */
class Uttrekksgrense(private val maksTegn: Long, val frist: Tidsfrist = Tidsfrist.INGEN) {
    var tegn: Long = 0
        private set

    fun leggTil(antall: Int) {
        tegn += antall
        if (tegn > maksTegn) throw UttrekketErForStortException(maksTegn)
    }
}
