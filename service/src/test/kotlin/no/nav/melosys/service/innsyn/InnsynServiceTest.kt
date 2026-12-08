package no.nav.melosys.service.innsyn

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder
import no.nav.melosys.exception.FunksjonellException
import no.nav.melosys.exception.IkkeFunnetException
import no.nav.melosys.exception.IntegrasjonException
import no.nav.melosys.exception.SikkerhetsbegrensningException
import no.nav.melosys.exception.TekniskException
import no.nav.melosys.integrasjon.pdl.dto.identer.Ident
import no.nav.melosys.integrasjon.pdl.dto.identer.IdentGruppe
import no.nav.melosys.integrasjon.tilgangsmaskinen.TilgangsmaskinenException
import no.nav.melosys.integrasjon.tilgangsmaskinen.TilgangsmaskinenInnsynClient
import no.nav.melosys.service.persondata.PersondataService
import no.nav.melosys.sikkerhet.context.SpringSubjectHandler
import no.nav.melosys.sikkerhet.context.SubjectHandler
import no.nav.melosys.sikkerhet.context.TestSubjectHandler
import no.nav.melosys.sikkerhet.logging.AuditEvent
import no.nav.melosys.sikkerhet.logging.AuditEventType
import no.nav.melosys.sikkerhet.logging.AuditLogger
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class InnsynServiceTest {

    private val auditLogger = mockk<AuditLogger>(relaxed = true)
    private val persondataService = mockk<PersondataService>()
    private val tilgangsmaskinen = mockk<TilgangsmaskinenInnsynClient>()
    private val uttrekkService = mockk<InnsynUttrekkService>()
    private val andrePersonerOppslag = mockk<AndrePersonerOppslag>()
    private val service = InnsynService(auditLogger, persondataService, tilgangsmaskinen, uttrekkService, andrePersonerOppslag)

    @BeforeEach
    fun setUp() {
        SpringSubjectHandler.set(TestSubjectHandler())
        every { persondataService.hentIdenterMedHistorikk(DNR) } returns listOf(
            Ident(DNR, IdentGruppe.FOLKEREGISTERIDENT, true),
            Ident(FNR, IdentGruppe.FOLKEREGISTERIDENT, false),
            Ident(AKTØR_ID, IdentGruppe.AKTORID, false),
        )
        every { tilgangsmaskinen.harTilgangEtterKjerneregler(FNR) } returns true
        every { uttrekkService.hent(any(), any()) } returns InnsynUttrekkService.Databaseuttrekk(
            emptyList(), emptyList(), emptyList(), emptyList(), 0
        )
        every { andrePersonerOppslag.finn(any(), any()) } returns emptyList()
    }

    @Test
    fun `auditlogger med identen som ble skrevet inn før PDL og Tilgangsmaskinen, og sjekker gjeldende fødselsnummer`() {
        val uttrekk = service.hentUttrekk(InnsynForespørsel(DNR, REFERANSE))

        verifyOrder {
            auditLogger.log(any())
            persondataService.hentIdenterMedHistorikk(DNR)
            tilgangsmaskinen.harTilgangEtterKjerneregler(FNR)
            uttrekkService.hent(Personidenter(listOf(DNR, FNR), listOf(AKTØR_ID)), InnsynService.MAKS_TEGN)
        }
        with(auditEvent()) {
            type shouldBe AuditEventType.READ
            sourceUserId shouldBe "Z990007"
            destinationUserId shouldBe DNR
            message!! shouldContain REFERANSE
            message!! shouldContain "melosys-eessi"
        }
        uttrekk.omUttrekket.identer shouldBe listOf(DNR, FNR)
        uttrekk.omUttrekket.referanse shouldBe REFERANSE
        uttrekk.omUttrekket.begrensninger.joinToString() shouldContain "melosys-skjema-api"
    }

    @Test
    fun `maskintoken gir 403 uten auditlogg og uten oppslag`() {
        SpringSubjectHandler.set(object : SubjectHandler() {
            override fun getOidcTokenString() = "token"
            override fun getUserID() = "console"
            override fun getUserName() = "console"
            override fun getGroups() = emptyList<String>()
            override fun getTokenIdType() = "app"
        })

        shouldThrow<SikkerhetsbegrensningException> { service.hentUttrekk(InnsynForespørsel(DNR, REFERANSE)) }

        verify(exactly = 0) { auditLogger.log(any()) }
        verify(exactly = 0) { persondataService.hentIdenterMedHistorikk(any()) }
    }

    @Test
    fun `referanse som mangler, har elleve sifre eller tegn som bryter CEF-linja, avvises før auditloggen`() {
        listOf(null, " ", "NKS-$FNR", "MELOSYS-1 msg=x", "MELOSYS-1|x", "MELOSYS-1\nx", "M", "MELOSYS-1\\x").forEach { referanse ->
            val feil = shouldThrow<FunksjonellException> { service.hentUttrekk(InnsynForespørsel(DNR, referanse)) }
            feil.message!! shouldNotContain FNR
        }

        verify(exactly = 0) { auditLogger.log(any()) }
    }

    @Test
    fun `Jira-nøkkel og saksnummer fra NKS godtas`() {
        listOf("MELOSYS-8462", "NKS 00123456", "Sak 2026/123").forEach { referanse ->
            service.hentUttrekk(InnsynForespørsel(DNR, referanse)).omUttrekket.referanse shouldBe referanse
        }
    }

    @Test
    fun `ident som ikke er elleve sifre avvises uten å gjenta den`() {
        listOf(null, "1234567890", "$FNR$FNR", "abc").forEach { ident ->
            val feil = shouldThrow<FunksjonellException> { service.hentUttrekk(InnsynForespørsel(ident, REFERANSE)) }
            feil.message shouldBe "ident må være et fødselsnummer eller d-nummer med 11 sifre"
        }
    }

    @Test
    fun `personen finnes ikke i PDL stopper uttrekket etter auditloggen`() {
        every { persondataService.hentIdenterMedHistorikk(DNR) } throws IkkeFunnetException("Fant ikke ident i PDL.")

        val feil = shouldThrow<IkkeFunnetException> { service.hentUttrekk(InnsynForespørsel(DNR, REFERANSE)) }

        feil.message shouldBe "Personen finnes ikke i PDL"
        verify { auditLogger.log(any()) }
        verify(exactly = 0) { tilgangsmaskinen.harTilgangEtterKjerneregler(any()) }
    }

    @Test
    fun `annen feil fra PDL gir feil uten identen og uten årsaken`() {
        every { persondataService.hentIdenterMedHistorikk(DNR) } throws IntegrasjonException("Kall mot PDL feilet: $DNR")

        val feil = shouldThrow<IntegrasjonException> { service.hentUttrekk(InnsynForespørsel(DNR, REFERANSE)) }

        feil.message!! shouldNotContain DNR
        feil.cause shouldBe null
    }

    @Test
    fun `avslag fra Tilgangsmaskinen gir 403 etter auditloggen og ingen uttrekk`() {
        every { tilgangsmaskinen.harTilgangEtterKjerneregler(FNR) } returns false

        val feil = shouldThrow<SikkerhetsbegrensningException> { service.hentUttrekk(InnsynForespørsel(DNR, REFERANSE)) }

        feil.message!! shouldNotContain FNR
        verify { auditLogger.log(any()) }
        verify(exactly = 0) { uttrekkService.hent(any(), any()) }
    }

    @Test
    fun `TilgangsmaskinenException gir teknisk feil med bare statuskoden`() {
        every { tilgangsmaskinen.harTilgangEtterKjerneregler(FNR) } throws
            TilgangsmaskinenException("Tilgangsmaskinen svarte med status 500")

        val feil = shouldThrow<TekniskException> { service.hentUttrekk(InnsynForespørsel(DNR, REFERANSE)) }

        feil.message shouldBe "Tilgangen til personen kunne ikke sjekkes i Tilgangsmaskinen. Tilgangsmaskinen svarte med status 500"
        verify(exactly = 0) { uttrekkService.hent(any(), any()) }
    }

    @Test
    fun `andre personer som ikke kunne sjekkes gir en egen begrensning`() {
        every { andrePersonerOppslag.finn(any(), setOf(DNR, FNR, AKTØR_ID)) } returns listOf(
            AnnenPerson("01881040014", listOf("mottatteopplysninger.data"), null, AndrePersonerOppslag.IKKE_SJEKKET),
        )

        val uttrekk = service.hentUttrekk(InnsynForespørsel(DNR, REFERANSE))

        uttrekk.omUttrekket.begrensninger shouldContain Begrensninger.ikkeSjekketForAdressebeskyttelse(1)
    }

    private fun auditEvent(): AuditEvent {
        val event = slot<AuditEvent>()
        verify { auditLogger.log(capture(event)) }
        return event.captured
    }

    companion object {
        private const val FNR = "15858540043"
        private const val DNR = "55858540037"
        private const val AKTØR_ID = "1000000000001"
        private const val REFERANSE = "MELOSYS-8462"
    }
}
