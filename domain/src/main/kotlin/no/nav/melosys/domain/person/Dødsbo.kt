package no.nav.melosys.domain.person

import no.nav.melosys.domain.brev.Postadresse

/**
 * Satt når personen er død i Folkeregisteret (dødsdato og status «doed»). Brev til personen sendes da til
 * kontakten for dødsboet, med [mottakernavn] «<navn> DØDSBO». [postadresse] er null når personen mangler
 * gyldig kontakt for dødsboet, og da avviser dokdist utsendingen (MELOSYS-8392).
 */
data class Dødsbo(
    val mottakernavn: String,
    val postadresse: Postadresse?
) {
    fun harGyldigKontakt(): Boolean = postadresse != null
}
