package no.nav.melosys.service.brev.bestilling

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.every
import io.mockk.impl.annotations.InjectMockKs
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.verify
import no.nav.melosys.domain.Behandling
import no.nav.melosys.domain.OrganisasjonsDetaljerTestFactory
import no.nav.melosys.domain.Saksopplysning
import no.nav.melosys.domain.SaksopplysningType
import no.nav.melosys.domain.adresse.StrukturertAdresse
import no.nav.melosys.domain.brev.Mottaker
import no.nav.melosys.domain.brev.Postadresse
import no.nav.melosys.domain.dokument.felles.Land
import no.nav.melosys.domain.dokument.felles.Periode
import no.nav.melosys.domain.dokument.organisasjon.adresse.SemistrukturertAdresse
import no.nav.melosys.domain.fagsak
import no.nav.melosys.domain.forTest
import no.nav.melosys.domain.kodeverk.Mottakerroller
import no.nav.melosys.domain.organisasjonDokument
import no.nav.melosys.domain.person.Dødsbo
import no.nav.melosys.domain.person.Navn
import no.nav.melosys.domain.person.Persondata
import no.nav.melosys.domain.person.Personopplysninger
import no.nav.melosys.domain.person.adresse.Bostedsadresse
import no.nav.melosys.domain.personDokument
import no.nav.melosys.domain.saksopplysning
import no.nav.melosys.domain.saksopplysningForTest
import no.nav.melosys.exception.FunksjonellException
import no.nav.melosys.integrasjon.ereg.EregFasade
import no.nav.melosys.service.aktoer.KontaktopplysningService
import no.nav.melosys.service.aktoer.UtenlandskMyndighetService
import no.nav.melosys.service.brev.BrevAdresse
import no.nav.melosys.service.brev.TilBrevAdresseService
import no.nav.melosys.service.persondata.PersondataFasade
import no.nav.melosys.service.persondata.PersonopplysningerObjectFactory
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.LocalDate

@ExtendWith(MockKExtension::class)
class TilBrevAdresseServiceTest {

    @MockK
    private lateinit var persondataFasade: PersondataFasade

    @MockK
    private lateinit var kontaktopplysningService: KontaktopplysningService

    @MockK
    private lateinit var utenlandskMyndighetService: UtenlandskMyndighetService

    @MockK
    private lateinit var eregFasade: EregFasade

    @InjectMockKs
    private lateinit var tilBrevAdresseService: TilBrevAdresseService

    private val behandling = lagBehandling()

    @Test
    fun `tilBrevAdresse brukerSomMottaker returnererBrukeradresse`() {
        every { persondataFasade.hentPersonMedDødsbo(any()) } returns PersonopplysningerObjectFactory.lagPersonopplysningerUtenOppholdsadresseOgKontaktadresse()
        val mottaker = Mottaker.medRolle(Mottakerroller.BRUKER)


        val brevAdresser = tilBrevAdresseService.tilBrevAdresse(mottaker, behandling)


        brevAdresser shouldBe BrevAdresse(
            mottakerNavn = "Nordmann Ola",
            orgnr = null,
            adresselinjer = listOf("gatenavnFraBostedsadresse 3"),
            postnr = "1234",
            poststed = "Oslo",
            region = "Norge",
            land = "NO"
        )
    }

    @Test
    fun `tilBrevAdresse brukersFullmaktOrganisasjonSomMottaker returnererFullmektigsAdresse`() {
        every { kontaktopplysningService.hentKontaktopplysning(any(), any()) } returns java.util.Optional.empty()
        every { eregFasade.hentOrganisasjon("orgnr") } returns lagOrgSaksopplysning("orgnr", "Ola Nordmann Fullmektig")
        val mottaker = Mottaker.medRolle(Mottakerroller.FULLMEKTIG).apply {
            orgnr = "orgnr"
        }


        val brevAdresser = tilBrevAdresseService.tilBrevAdresse(mottaker, behandling)


        brevAdresser shouldBe BrevAdresse(
            mottakerNavn = "Ola Nordmann Fullmektig",
            orgnr = "orgnr",
            adresselinjer = listOf("Gateadresse 43A"),
            postnr = "0123",
            poststed = "Oslo",
            region = null,
            land = Land.NORGE
        )
    }

    @Test
    fun `tilBrevAdresse brukersFullmaktPersonSomMottaker returnererFullmektigsAdresse`() {
        every { persondataFasade.hentPersonMedDødsbo("fnr") } returns PersonopplysningerObjectFactory.lagPersonopplysningerUtenOppholdsadresseOgKontaktadresse()
        val mottaker = Mottaker.medRolle(Mottakerroller.FULLMEKTIG).apply {
            personIdent = "fnr"
        }


        val brevAdresser = tilBrevAdresseService.tilBrevAdresse(mottaker, behandling)


        brevAdresser shouldBe BrevAdresse(
            mottakerNavn = "Nordmann Ola",
            orgnr = null,
            adresselinjer = listOf("gatenavnFraBostedsadresse 3"),
            postnr = "1234",
            poststed = "Oslo",
            region = "Norge",
            land = "NO"
        )
    }

    @Test
    fun `tilBrevAdresse FULLMEKTIG med både orgnr og personIdent prioriterer orgnr`() {
        every { kontaktopplysningService.hentKontaktopplysning(any(), any()) } returns java.util.Optional.empty()
        every { eregFasade.hentOrganisasjon("orgnr") } returns lagOrgSaksopplysning("orgnr", "Rådgiver AS")
        val mottaker = Mottaker.medRolle(Mottakerroller.FULLMEKTIG).apply {
            orgnr = "orgnr"
            personIdent = "fnr"
        }


        val brevAdresser = tilBrevAdresseService.tilBrevAdresse(mottaker, behandling)


        brevAdresser.mottakerNavn shouldBe "Rådgiver AS"
        brevAdresser.orgnr shouldBe "orgnr"
        verify(exactly = 0) { persondataFasade.hentPersonMedDødsbo(any()) }
    }

    @Test
    fun `tilBrevAdresse arbeidsgiverSomMottaker returnererArbeidsgiverAdresser`() {
        every { kontaktopplysningService.hentKontaktopplysning(any(), any()) } returns java.util.Optional.empty()
        every { eregFasade.hentOrganisasjon("orgnr") } returns lagOrgSaksopplysning("orgnr", "Ola Nordmann Rørleggerfirma")
        val mottaker = Mottaker.medRolle(Mottakerroller.ARBEIDSGIVER).apply {
            orgnr = "orgnr"
        }


        val brevAdresser = tilBrevAdresseService.tilBrevAdresse(mottaker, behandling)


        brevAdresser shouldBe BrevAdresse(
            mottakerNavn = "Ola Nordmann Rørleggerfirma",
            orgnr = "orgnr",
            adresselinjer = listOf("Gateadresse 43A"),
            postnr = "0123",
            poststed = "Oslo",
            region = null,
            land = Land.NORGE
        )
    }

    @Test
    fun `tilBrevAdresse virksomhetSomMottaker returnererVirksomhetAdresser`() {
        every { kontaktopplysningService.hentKontaktopplysning(any(), any()) } returns java.util.Optional.empty()
        every { eregFasade.hentOrganisasjon("orgnr") } returns lagOrgSaksopplysning("orgnr", "Ola Nordmann Rørleggerfirma")
        val mottaker = Mottaker.medRolle(Mottakerroller.VIRKSOMHET).apply {
            orgnr = "orgnr"
        }


        val brevAdresser = tilBrevAdresseService.tilBrevAdresse(mottaker, behandling)


        brevAdresser shouldBe BrevAdresse(
            mottakerNavn = "Ola Nordmann Rørleggerfirma",
            orgnr = "orgnr",
            adresselinjer = listOf("Gateadresse 43A"),
            postnr = "0123",
            poststed = "Oslo",
            region = null,
            land = Land.NORGE
        )
    }

    @Test
    fun `tilBrevAdresse norskMyndighetSomMottaker kasterFeil`() {
        val mottaker = Mottaker.medRolle(Mottakerroller.NORSK_MYNDIGHET)


        val exception = shouldThrow<FunksjonellException> {
            tilBrevAdresseService.tilBrevAdresse(mottaker, behandling)
        }


        exception.message shouldContain "Mottakersrolle støttes ikke: NORSK_MYNDIGHET"
    }

    @Test
    fun `tilBrevAdresse utenlandsakTrygdemyndighetSomMottaker kasterFeil`() {
        val mottaker = Mottaker.medRolle(Mottakerroller.UTENLANDSK_TRYGDEMYNDIGHET)


        val exception = shouldThrow<FunksjonellException> {
            tilBrevAdresseService.tilBrevAdresse(mottaker, behandling)
        }


        exception.message shouldContain "Mottakersrolle støttes ikke: UTENLANDSK_TRYGDEMYNDIGHET"
    }

    @Test
    fun `tilBrevAdresse returnererAdresseFelterSomNull nårGjeldendePostadresseErNull`() {
        val persondata = PersonopplysningerObjectFactory.lagPersonopplysningerUtenAdresser()
        every { persondataFasade.hentPersonMedDødsbo(any()) } returns persondata
        val mottaker = Mottaker.medRolle(Mottakerroller.BRUKER).apply {
            orgnr = null
        }


        val brevAdresser = tilBrevAdresseService.tilBrevAdresse(mottaker, behandling)


        brevAdresser shouldBe BrevAdresse(
            mottakerNavn = "Nordmann Ola",
            orgnr = null,
            adresselinjer = null,
            postnr = null,
            poststed = null,
            region = null,
            land = null
        )
    }

    @Test
    fun `tilBrevAdresse død bruker med gyldig kontakt for dødsboet returnerer dødsboets navn og adresse`() {
        val dødsbo = Dødsbo(
            "Ola Nordmann DØDSBO",
            Postadresse("C/O Kari Nordmann", "Gate 1", null, null, null, "0010", "OSLO", "NO", null)
        )
        every { persondataFasade.hentPersonMedDødsbo(any()) } returns
            PersonopplysningerObjectFactory.lagPersonopplysningerUtenOppholdsadresseOgKontaktadresse().medDødsbo(dødsbo)


        val brevAdresser = tilBrevAdresseService.tilBrevAdresse(Mottaker.medRolle(Mottakerroller.BRUKER), behandling)


        brevAdresser shouldBe BrevAdresse(
            mottakerNavn = "Ola Nordmann DØDSBO",
            orgnr = null,
            adresselinjer = listOf("C/O Kari Nordmann", "Gate 1"),
            postnr = "0010",
            poststed = "OSLO",
            region = null,
            land = "NO"
        )
    }

    @Test
    fun `tilBrevAdresse død bruker uten gyldig kontakt for dødsboet returnerer eget navn og adresse`() {
        every { persondataFasade.hentPersonMedDødsbo(any()) } returns
            PersonopplysningerObjectFactory.lagPersonopplysningerUtenOppholdsadresseOgKontaktadresse()
                .medDødsbo(Dødsbo("Nordmann Ola DØDSBO", null))


        val brevAdresser = tilBrevAdresseService.tilBrevAdresse(Mottaker.medRolle(Mottakerroller.BRUKER), behandling)


        brevAdresser shouldBe BrevAdresse(
            mottakerNavn = "Nordmann Ola",
            orgnr = null,
            adresselinjer = listOf("gatenavnFraBostedsadresse 3"),
            postnr = "1234",
            poststed = "Oslo",
            region = "Norge",
            land = "NO"
        )
    }

    @Test
    fun `hentBrevAdresseTilMottakere returnererAdresseMedKorrektAdresselinjer nårCoAdresseErTomStreng`() {
        every { persondataFasade.hentPersonMedDødsbo(any()) } returns lagPersondataMedTomCo()
        val mottaker = Mottaker.medRolle(Mottakerroller.BRUKER).apply {
            orgnr = null
        }


        val brevAdresser = tilBrevAdresseService.tilBrevAdresse(mottaker, behandling)


        brevAdresser.adresselinjer shouldBe listOf("gatenavnFraBostedsadresse 3")
    }

    @Test
    fun `tilBrevAdresse verkenPersonIdentEllerOrgnr kasterFeil`() {
        val exception = shouldThrow<FunksjonellException> {
            tilBrevAdresseService.tilBrevAdresse(null as String?, null)
        }
        exception.message shouldContain "Kan ikke finne adresse uten personIdent og organisasjonsnummer"
    }

    @Test
    fun `tilBrevAdresse finnerIkkePersonDataFraPersonIdent kasterFeil`() {
        every { persondataFasade.hentPersonMedDødsbo("123") } returns null

        val exception = shouldThrow<FunksjonellException> {
            tilBrevAdresseService.tilBrevAdresse("123", null)
        }
        exception.message shouldContain "Finner ikke persondata for personIdent"
    }

    @Test
    fun `tilBrevAdresse personIdentSendesInn returnererPersonAdresse`() {
        every { persondataFasade.hentPersonMedDødsbo("123") } returns PersonopplysningerObjectFactory.lagPersonopplysninger()


        val brevAdresse = tilBrevAdresseService.tilBrevAdresse("123", null)


        verify {
            persondataFasade.hentPersonMedDødsbo("123")
        }
        brevAdresse shouldBe BrevAdresse(
            mottakerNavn = "Nordmann Ola",
            orgnr = null,
            adresselinjer = listOf("gatenavnKontaktadressePDL"),
            postnr = "0123",
            poststed = "Poststed",
            region = null,
            land = "NO"
        )
    }

    @Test
    fun `tilBrevAdresse orgnrSendesInn returnererOrganisasjonsAdresse`() {
        every { eregFasade.hentOrganisasjon("orgnr") } returns lagOrgSaksopplysning("orgnr", "Ola Nordmann Rørleggerfirma")


        val brevAdresse = tilBrevAdresseService.tilBrevAdresse(null, "orgnr")


        verify {
            eregFasade.hentOrganisasjon("orgnr")
        }
        brevAdresse shouldBe BrevAdresse(
            mottakerNavn = "Ola Nordmann Rørleggerfirma",
            orgnr = "orgnr",
            adresselinjer = listOf("Gateadresse 43A"),
            postnr = "0123",
            poststed = "Oslo",
            region = null,
            land = Land.NORGE
        )
    }

    private fun lagBehandling() = Behandling.forTest {
        fagsak {
            medBruker()
        }
        saksopplysning {
            type = SaksopplysningType.PERSOPL
            personDokument {
                fnr = "12345678910"
                sammensattNavn = "Ola Nordmann"
            }
        }
    }

    private fun lagOrgSaksopplysning(orgNummer: String, navn: String): Saksopplysning {
        val geografiskAdresse = SemistrukturertAdresse().apply {
            adresselinje1 = "Gateadresse 43A"
            postnr = "0123"
            poststed = "Oslo"
            landkode = Land.NORGE
            gyldighetsperiode = Periode(LocalDate.MIN, LocalDate.MAX)
        }

        val organisasjonsDetaljer = OrganisasjonsDetaljerTestFactory.builder()
            .postadresse(geografiskAdresse)
            .build()

        return saksopplysningForTest {
            type = SaksopplysningType.ORG
            organisasjonDokument {
                orgnummer = orgNummer
                this.navn = navn
                this.organisasjonsDetaljer = organisasjonsDetaljer
            }
        }
    }

    private fun lagPersondataMedTomCo(): Persondata = Personopplysninger(
        emptyList(),
        Bostedsadresse(
            StrukturertAdresse("gatenavnFraBostedsadresse 3", null, null, null, null, null),
            "", null, null, null, null, false
        ),
        null, emptySet(), null, null,
        null, emptySet(), Navn(null, null, null), emptySet(), emptySet()
    )
}
