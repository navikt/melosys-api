package no.nav.melosys.service.avgift.aarsavregning.skattepliktig

private val FØDSELSNUMMER_ELLER_AKTØRID = Regex("""\d{11,}""")

/**
 * Admin-svarene og loggen skal ikke inneholde fødselsnummer eller aktør-id, heller ikke via en feilmelding
 * eller et fødselsnummer limt inn som saksnummer. Loggmaskeringen i drift tar bare nøyaktig 11 sifre.
 */
internal fun maskert(tekst: String): String = tekst.replace(FØDSELSNUMMER_ELLER_AKTØRID, "***")

internal fun inneholderFødselsnummerEllerAktørId(tekst: String): Boolean = FØDSELSNUMMER_ELLER_AKTØRID.containsMatchIn(tekst)

internal fun maskertFeilmelding(e: Exception): String = maskert(e.message ?: e.javaClass.simpleName)
