package no.nav.melosys.integrasjon.pdl.dto.person

import java.time.LocalDate

@JvmRecord
data class KontaktinformasjonForDoedsbo(
    val attestutstedelsesdato: LocalDate?,
    val personSomKontakt: PersonSomKontakt?,
    val advokatSomKontakt: AdvokatSomKontakt?,
    val organisasjonSomKontakt: OrganisasjonSomKontakt?,
    val adresse: Adresse?
) {
    @JvmRecord
    data class PersonSomKontakt(val personnavn: Personnavn?, val identifikasjonsnummer: String?)

    @JvmRecord
    data class AdvokatSomKontakt(val personnavn: Personnavn?, val organisasjonsnavn: String?)

    @JvmRecord
    data class OrganisasjonSomKontakt(val kontaktperson: Personnavn?, val organisasjonsnavn: String?)

    @JvmRecord
    data class Personnavn(val fornavn: String?, val mellomnavn: String?, val etternavn: String?)

    @JvmRecord
    data class Adresse(
        val adresselinje1: String?,
        val adresselinje2: String?,
        val poststedsnavn: String?,
        val postnummer: String?,
        val landkode: String?
    )
}
