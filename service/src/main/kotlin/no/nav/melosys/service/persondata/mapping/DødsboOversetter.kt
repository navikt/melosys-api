package no.nav.melosys.service.persondata.mapping

import no.nav.melosys.domain.FellesKodeverk.POSTNUMMER
import no.nav.melosys.domain.brev.Postadresse
import no.nav.melosys.domain.kodeverk.Landkoder
import no.nav.melosys.domain.person.Dødsbo
import no.nav.melosys.domain.person.Navn
import no.nav.melosys.domain.util.IsoLandkodeKonverterer
import no.nav.melosys.integrasjon.pdl.dto.person.KontaktinformasjonForDoedsbo
import no.nav.melosys.integrasjon.pdl.dto.person.Person
import no.nav.melosys.service.kodeverk.KodeverkService

/**
 * Dokdist slår opp mottakeradressen i appen regoppslag, som for døde personer bare bruker kontakten for dødsboet.
 * Vi bruker samme regel som `DoedsboAdresseService` i regoppslag, slik at brevet sendes til samme mottaker som
 * adressen i brevet viser (MELOSYS-8392). Utenlandske adresser settes opp med egne linjer og felter,
 * ikke som i regoppslag.
 *
 * @see <a href="https://github.com/navikt/regoppslag/blob/master/postadresse/src/main/java/no/nav/regoppslag/pdl/DoedsboAdresseService.java">DoedsboAdresseService i navikt/regoppslag</a>
 */
object DødsboOversetter {
    private const val PERSONSTATUS_DØD = "doed"
    private const val ISO3_NORGE = "NOR"

    @JvmStatic
    fun oversett(
        person: Person,
        avdødesNavn: Navn,
        hentKontaktnavn: (String) -> String?,
        kodeverkService: KodeverkService
    ): Dødsbo? {
        if (!erDødIFolkeregisteret(person)) return null

        val postadresse = person.kontaktinformasjonForDoedsbo().orEmpty()
            .firstOrNull()
            ?.takeIf { erGyldig(it) }
            ?.let { lagPostadresse(it, hentKontaktnavn, kodeverkService) }

        return Dødsbo(
            mottakernavn = "${fulltNavn(avdødesNavn.fornavn, avdødesNavn.mellomnavn, avdødesNavn.etternavn)} DØDSBO",
            postadresse = postadresse
        )
    }

    private fun erDødIFolkeregisteret(person: Person): Boolean =
        person.doedsfall().orEmpty().any { it.doedsdato() != null } &&
            person.folkeregisterpersonstatus().orEmpty().firstNotNullOfOrNull { it.status() } == PERSONSTATUS_DØD

    private fun erGyldig(kontaktinformasjon: KontaktinformasjonForDoedsbo): Boolean =
        kontaktinformasjon.attestutstedelsesdato != null &&
            (kontaktinformasjon.personSomKontakt != null ||
                kontaktinformasjon.advokatSomKontakt != null ||
                kontaktinformasjon.organisasjonSomKontakt != null)

    private fun lagPostadresse(
        kontaktinformasjon: KontaktinformasjonForDoedsbo,
        hentKontaktnavn: (String) -> String?,
        kodeverkService: KodeverkService
    ): Postadresse? {
        val adresse = kontaktinformasjon.adresse ?: return null
        val erNorsk = adresse.landkode.isNullOrBlank() || adresse.landkode == ISO3_NORGE
        if (erNorsk && adresse.postnummer.isNullOrBlank()) return null

        return Postadresse(
            coAdressenavn = finnKontaktnavn(kontaktinformasjon, hentKontaktnavn)?.let { "C/O $it" },
            adresselinje1 = adresse.adresselinje1?.takeIf { it.isNotBlank() },
            adresselinje2 = adresse.adresselinje2?.takeIf { it.isNotBlank() },
            adresselinje3 = null,
            adresselinje4 = null,
            postnr = adresse.postnummer,
            poststed = adresse.poststedsnavn?.takeIf { it.isNotBlank() }
                ?: if (erNorsk) kodeverkService.dekod(POSTNUMMER, adresse.postnummer) else null,
            landkode = if (erNorsk) Landkoder.NO.kode else IsoLandkodeKonverterer.tilIso2(adresse.landkode),
            region = null
        )
    }

    private fun finnKontaktnavn(
        kontaktinformasjon: KontaktinformasjonForDoedsbo,
        hentKontaktnavn: (String) -> String?
    ): String? {
        val advokat = kontaktinformasjon.advokatSomKontakt
        val person = kontaktinformasjon.personSomKontakt
        val organisasjon = kontaktinformasjon.organisasjonSomKontakt
        val navn = when {
            advokat != null -> fulltNavn(advokat.personnavn) ?: advokat.organisasjonsnavn
            person != null -> fulltNavn(person.personnavn)
                ?: person.identifikasjonsnummer?.takeIf { it.isNotBlank() }?.let(hentKontaktnavn)
            organisasjon != null -> fulltNavn(organisasjon.kontaktperson) ?: organisasjon.organisasjonsnavn
            else -> null
        }
        return navn?.takeIf { it.isNotBlank() }
    }

    private fun fulltNavn(personnavn: KontaktinformasjonForDoedsbo.Personnavn?): String? =
        personnavn?.let { fulltNavn(it.fornavn, it.mellomnavn, it.etternavn) }?.takeIf { it.isNotBlank() }

    private fun fulltNavn(vararg navn: String?): String =
        navn.filterNot { it.isNullOrBlank() }.joinToString(" ")
}
