package no.nav.melosys.service.persondata.mapping

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import no.nav.melosys.domain.FellesKodeverk
import no.nav.melosys.domain.brev.Postadresse
import no.nav.melosys.domain.person.Dødsbo
import no.nav.melosys.domain.person.Navn
import no.nav.melosys.integrasjon.pdl.dto.person.Doedsfall
import no.nav.melosys.integrasjon.pdl.dto.person.Folkeregisterpersonstatus
import no.nav.melosys.integrasjon.pdl.dto.person.KontaktinformasjonForDoedsbo
import no.nav.melosys.integrasjon.pdl.dto.person.KontaktinformasjonForDoedsbo.Adresse
import no.nav.melosys.integrasjon.pdl.dto.person.KontaktinformasjonForDoedsbo.AdvokatSomKontakt
import no.nav.melosys.integrasjon.pdl.dto.person.KontaktinformasjonForDoedsbo.OrganisasjonSomKontakt
import no.nav.melosys.integrasjon.pdl.dto.person.KontaktinformasjonForDoedsbo.PersonSomKontakt
import no.nav.melosys.integrasjon.pdl.dto.person.KontaktinformasjonForDoedsbo.Personnavn
import no.nav.melosys.integrasjon.pdl.dto.person.Person
import no.nav.melosys.service.kodeverk.KodeverkService
import no.nav.melosys.service.persondata.PdlObjectFactory.folkeregistermetadata
import no.nav.melosys.service.persondata.PdlObjectFactory.metadata
import org.junit.jupiter.api.Test
import java.time.LocalDate

class DødsboOversetterTest {

    private val kodeverkService: KodeverkService = mockk {
        every { dekod(FellesKodeverk.POSTNUMMER, "0010") } returns "OSLO"
    }
    private val kontaktnavn = mapOf(KONTAKT_FNR to "Kari Nordmann")

    @Test
    fun `oversett returnerer null når personen ikke har status død`() {
        oversett(lagPerson(status = "bosatt", kontakt = lagPersonkontakt())).shouldBeNull()
    }

    @Test
    fun `oversett gir dødsbo uten adresse når kontakt for dødsboet mangler`() {
        oversett(lagPerson(kontakt = null)) shouldBe Dødsbo("Ola Mellom Nordmann DØDSBO", null)
    }

    @Test
    fun `oversett gir dødsbo uten adresse når norsk adresse mangler postnummer`() {
        val kontakt = lagPersonkontakt(adresse = Adresse("Gate 1", null, "OSLO", null, "NOR"))

        oversett(lagPerson(kontakt = kontakt)).shouldNotBeNull().harGyldigKontakt() shouldBe false
    }

    @Test
    fun `oversett gir dødsbo uten adresse når attestutstedelsesdato mangler`() {
        val kontakt = lagPersonkontakt(attestutstedelsesdato = null)

        oversett(lagPerson(kontakt = kontakt)).shouldNotBeNull().harGyldigKontakt() shouldBe false
    }

    @Test
    fun `oversett bruker navn fra PDL på personkontakt og poststed fra kodeverk`() {
        val dødsbo = oversett(lagPerson(kontakt = lagPersonkontakt())).shouldNotBeNull()

        dødsbo.postadresse shouldBe Postadresse(
            "C/O Kari Nordmann", "Gate 1", null, null, null, "0010", "OSLO", "NO", null
        )
    }

    @Test
    fun `oversett bruker advokatens navn og utenlandsk landkode`() {
        val kontakt = KontaktinformasjonForDoedsbo(
            LocalDate.of(2024, 1, 2),
            null,
            AdvokatSomKontakt(Personnavn("Per", null, "Advokat"), "Advokatfirma AS"),
            null,
            Adresse("Storgatan 1", "Lgh 2", "STOCKHOLM", "11122", "SWE")
        )

        val postadresse = oversett(lagPerson(kontakt = kontakt)).shouldNotBeNull().postadresse

        postadresse shouldBe Postadresse(
            "C/O Per Advokat", "Storgatan 1", "Lgh 2", null, null, "11122", "STOCKHOLM", "SE", null
        )
    }

    @Test
    fun `oversett bruker organisasjonsnavn når organisasjonskontakt mangler kontaktperson`() {
        val kontakt = KontaktinformasjonForDoedsbo(
            LocalDate.of(2024, 1, 2),
            null,
            null,
            OrganisasjonSomKontakt(null, "Bobestyrer AS"),
            Adresse("Gate 1", null, null, "0010", null)
        )

        val postadresse = oversett(lagPerson(kontakt = kontakt)).shouldNotBeNull().postadresse

        postadresse shouldBe Postadresse(
            "C/O Bobestyrer AS", "Gate 1", null, null, null, "0010", "OSLO", "NO", null
        )
    }

    private fun oversett(person: Person) =
        DødsboOversetter.oversett(person, Navn("Ola", "Mellom", "Nordmann"), kontaktnavn::get, kodeverkService)

    private fun lagPersonkontakt(
        attestutstedelsesdato: LocalDate? = LocalDate.of(2024, 1, 2),
        adresse: Adresse = Adresse("Gate 1", null, null, "0010", null)
    ) = KontaktinformasjonForDoedsbo(
        attestutstedelsesdato,
        PersonSomKontakt(null, KONTAKT_FNR),
        null,
        null,
        adresse
    )

    private fun lagPerson(status: String = "doed", kontakt: KontaktinformasjonForDoedsbo?) = Person(
        null, null,
        setOf(Doedsfall(LocalDate.of(2024, 1, 1), metadata())),
        null, null, null,
        setOf(Folkeregisterpersonstatus(status, metadata(), folkeregistermetadata())),
        null, null, null, null, null, null, null, null, null,
        listOfNotNull(kontakt)
    )

    companion object {
        private const val KONTAKT_FNR = "12345678901"
    }
}
