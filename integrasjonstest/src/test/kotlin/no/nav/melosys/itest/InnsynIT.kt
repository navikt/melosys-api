package no.nav.melosys.itest

import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.IThrowableProxy
import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration
import com.ninjasquad.springmockk.MockkBean
import com.nimbusds.jwt.SignedJWT
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import no.nav.melosys.Application
import no.nav.melosys.LoggingTestUtils
import no.nav.melosys.domain.Aktoer
import no.nav.melosys.domain.Behandling
import no.nav.melosys.domain.Behandlingsmaate
import no.nav.melosys.domain.Behandlingsresultat
import no.nav.melosys.domain.Fagsak
import no.nav.melosys.domain.FagsakTestFactory
import no.nav.melosys.domain.Medlemskapsperiode
import no.nav.melosys.domain.VedtakMetadata
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel
import no.nav.melosys.domain.avgift.Inntektsperiode
import no.nav.melosys.domain.avgift.Penger
import no.nav.melosys.domain.avgift.SkatteforholdTilNorge
import no.nav.melosys.domain.avgift.Trygdeavgiftsperiode
import no.nav.melosys.domain.avgift.TrygdeavgiftsperiodeGrunnlag
import no.nav.melosys.domain.avgift.Årsavregning
import no.nav.melosys.domain.forTest
import no.nav.melosys.domain.kodeverk.Aktoersroller
import no.nav.melosys.domain.kodeverk.Folketrygdloven_kap2_bestemmelser
import no.nav.melosys.domain.kodeverk.Fullmaktstype
import no.nav.melosys.domain.kodeverk.Inntektskildetype
import no.nav.melosys.domain.kodeverk.InnvilgelsesResultat
import no.nav.melosys.domain.kodeverk.Medlemskapstyper
import no.nav.melosys.domain.kodeverk.Saksstatuser
import no.nav.melosys.domain.kodeverk.Sakstemaer
import no.nav.melosys.domain.kodeverk.Sakstyper
import no.nav.melosys.domain.kodeverk.Skatteplikttype
import no.nav.melosys.domain.kodeverk.Trygdedekninger
import no.nav.melosys.domain.kodeverk.Vedtakstyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsresultattyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsstatus
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstema
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstyper
import no.nav.melosys.exception.IkkeFunnetException
import no.nav.melosys.exception.IntegrasjonException
import no.nav.melosys.integrasjon.pdl.dto.identer.Ident
import no.nav.melosys.integrasjon.pdl.dto.identer.IdentGruppe
import no.nav.melosys.integrasjon.pdl.dto.person.Adressebeskyttelse
import no.nav.melosys.integrasjon.pdl.dto.person.AdressebeskyttelseGradering
import no.nav.melosys.repository.AktoerRepository
import no.nav.melosys.repository.BehandlingRepository
import no.nav.melosys.repository.BehandlingsresultatRepository
import no.nav.melosys.repository.FagsakRepository
import no.nav.melosys.saksflyt.ProsessinstansDispatcher
import no.nav.melosys.service.innsyn.InnsynUttrekkService
import no.nav.melosys.service.innsyn.Personidenter
import no.nav.melosys.service.innsyn.UttrekketErForStortException
import no.nav.melosys.service.persondata.PersondataService
import no.nav.security.mock.oauth2.MockOAuth2Server
import no.nav.security.mock.oauth2.token.DefaultOAuth2TokenCallback
import no.nav.security.token.support.spring.test.EnableMockOAuth2Server
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.support.GeneratedKeyHolder
import org.springframework.kafka.test.context.EmbeddedKafka
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.annotation.DirtiesContext
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post as postForespørsel
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.JsonNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.math.BigDecimal
import java.sql.Date
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate

/**
 * Innsynsuttrekket gjennom HTTP-laget, mot ekte database og ekte token-veksling, med Tilgangsmaskinen
 * i WireMock. Personen har d-nummer og fødselsnummer, er bruker på én sak, har vært fullmektig på en annen, er
 * fullmektig på en tredje og står i andres søknader.
 */
@ActiveProfiles("test")
@SpringBootTest(
    classes = [Application::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT
)
@EmbeddedKafka
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@DirtiesContext
@EnableMockOAuth2Server
@AutoConfigureMockMvc
class InnsynIT(
    @Autowired val mockMvc: MockMvc,
    @Autowired val mockOAuth2Server: MockOAuth2Server,
    @Autowired val fagsakRepository: FagsakRepository,
    @Autowired val aktoerRepository: AktoerRepository,
    @Autowired val behandlingRepository: BehandlingRepository,
    @Autowired val behandlingsresultatRepository: BehandlingsresultatRepository,
    @Autowired val jdbcTemplate: JdbcTemplate,
    @Autowired val uttrekkService: InnsynUttrekkService,
    @Autowired transactionManager: PlatformTransactionManager,
) : OracleTestContainerBase() {

    @MockkBean(relaxed = true)
    private lateinit var prosessinstansDispatcher: ProsessinstansDispatcher

    // Den konkrete klassen, som i SkattepliktigSakssjekkIT: andre bønner injiserer PersondataService direkte.
    @MockkBean(relaxed = true)
    private lateinit var persondataService: PersondataService

    private val transaksjon = TransactionTemplate(transactionManager)

    /**
     * OracleTestContainerBase tømmer ikke DVH- og versjonstabellene, så rader fra en tidligere kjøring mot samme database
     * fjernes. Bare radene til testens egne saker, så historikken i en lokal database ellers blir stående.
     */
    @BeforeEach
    fun fjernHistorikkFraTidligereKjøringer() {
        jdbcTemplate.execute("alter table aktor_dvh read write")
        val saker = listOf(
            BRUKERS_SAK, FJERNET_FULLMEKTIG_SAK, FULLMEKTIG_SAK, SØKNAD_SAK, SØKNAD_MED_LENGRE_TALL_SAK, ROLLE_BYTTET_SAK, ROLLE_OVERTATT_SAK,
            ROLLE_TILBAKE_SAK,
        )
        val plassholdere = saker.joinToString { "?" }
        val behandlingIder = "select behandling_id from behandling_dvh where fagsak_id in ($plassholdere)"
        val aktørIder = "select id from aktor_dvh where saksnummer in ($plassholdere) " +
            "union select id from aktoer_aud where saksnummer in ($plassholdere)"
        jdbcTemplate.update(
            "delete from feillogg_dvh where (kilde_tabell = 'BEHANDLING' and kilde_pk in ($behandlingIder)) " +
                "or (kilde_tabell = 'AKTOER' and kilde_pk in ($aktørIder))",
            *(saker + saker + saker).toTypedArray(),
        )
        jdbcTemplate.update("delete from fullmakt_aud where aktoer_id in ($aktørIder)", *(saker + saker).toTypedArray())
        jdbcTemplate.update("delete from aktoer_aud where saksnummer in ($plassholdere)", *saker.toTypedArray())
        jdbcTemplate.update("delete from fagsak_dvh where fagsak_id in ($plassholdere)", *saker.toTypedArray())
        jdbcTemplate.update("delete from behandling_dvh where fagsak_id in ($plassholdere)", *saker.toTypedArray())
        jdbcTemplate.update("delete from aktor_dvh where saksnummer in ($plassholdere)", *saker.toTypedArray())
    }

    @BeforeEach
    fun stubPdlOgTilgangsmaskinen() {
        tilgangsmaskinen.resetAll()
        stubTilgangsmaskinen(204)
        every { persondataService.hentIdenterMedHistorikk(DNR, any()) } returns listOf(
            Ident(DNR, IdentGruppe.FOLKEREGISTERIDENT, true),
            Ident(FNR, IdentGruppe.FOLKEREGISTERIDENT, false),
            Ident(AKTØR_ID, IdentGruppe.AKTORID, false),
        )
        every { persondataService.hentAdressebeskyttelser(FULLMEKTIG, any()) } returns
            listOf(Adressebeskyttelse(AdressebeskyttelseGradering.UGRADERT, null))
        every { persondataService.hentAdressebeskyttelser(BARN, any()) } returns
            listOf(Adressebeskyttelse(AdressebeskyttelseGradering.STRENGT_FORTROLIG, null))
        every { persondataService.hentAdressebeskyttelser(EKTEFELLE, any()) } throws IkkeFunnetException("Fant ikke ident i PDL.")
    }

    @Test
    fun `uttrekket har alt om personen, uten tekniske felt, og bare auditloggen har fødselsnummeret`() {
        val slettetBehandlingId = lagBrukersSak()
        lagAndresSaker()

        val (svar, logg) = medLogg { kall(InnsynsForespørsel(DNR)) }

        svar.status shouldBe 200
        val uttrekk = jacksonObjectMapper().readTree(svar.contentAsString)
        assertSoftly {
            sjekkOmUttrekket(uttrekk["omUttrekket"])
            sjekkBrukersSak(uttrekk["saker"].single(), slettetBehandlingId)
            sjekkRollerIAndreSaker(uttrekk["rollerIAndreSaker"])
            sjekkTreffIAndresSøknader(uttrekk["treffIAndresSøknader"])
            svar.contentAsString shouldNotContain TEKNISK
        }
        tilgangsmaskinen.verify(postRequestedFor(urlEqualTo("/tilgangsmaskinen/api/v1/kjerne")).withRequestBody(equalTo(FNR)))
        tilgangsmaskinenKaltMedBrukertoken()
        logg.skalHaAuditloggMed(DNR)
        logg.skalIkkeHaIdentUtenforAuditloggen()
    }

    @Test
    fun `avslag fra Tilgangsmaskinen med fødselsnummeret i ProblemDetail gir 403 etter auditloggen`() {
        stubTilgangsmaskinen(403, """{"title": "AVVIST_STRENGT_FORTROLIG_ADRESSE", "brukerIdent": "$FNR", "instance": "Z990007/$FNR"}""")

        val (svar, logg) = medLogg { kall(InnsynsForespørsel(DNR)) }

        svar.status shouldBe 403
        svar.contentAsString shouldContain "Tilgangsmaskinen gir deg ikke tilgang til personen"
        svar.contentAsString shouldNotContain FNR
        logg.skalHaAuditloggMed(DNR)
        logg.skalIkkeHaIdentUtenforAuditloggen()
    }

    @Test
    fun `500 fra Tilgangsmaskinen gir feil med bare statuskoden`() {
        stubTilgangsmaskinen(500, """{"message": "feil for $FNR"}""")

        val (svar, logg) = medLogg { kall(InnsynsForespørsel(DNR)) }

        svar.status shouldBe 500
        svar.contentAsString shouldContain "Tilgangsmaskinen svarte med status 500"
        svar.contentAsString shouldNotContain FNR
        logg.skalHaAuditloggMed(DNR)
        logg.skalIkkeHaIdentUtenforAuditloggen()
    }

    @Test
    fun `feil fra PDL med identen i meldingen gir feil uten identen`() {
        every { persondataService.hentIdenterMedHistorikk(DNR, any()) } throws IntegrasjonException("Kall mot PDL feilet: ident $DNR")

        val (svar, logg) = medLogg { kall(InnsynsForespørsel(DNR)) }

        svar.status shouldBe 500
        svar.contentAsString shouldNotContain DNR
        logg.skalHaAuditloggMed(DNR)
        logg.skalIkkeHaIdentUtenforAuditloggen()
        tilgangsmaskinen.findAll(postRequestedFor(urlEqualTo("/tilgangsmaskinen/api/v1/kjerne"))).shouldBeEmpty()
    }

    @Test
    fun `personen finnes ikke i PDL gir 404`() {
        every { persondataService.hentIdenterMedHistorikk(DNR, any()) } throws IkkeFunnetException("Fant ikke ident i PDL.")

        val svar = kall(InnsynsForespørsel(DNR))

        svar.status shouldBe 404
        svar.contentAsString shouldContain "Personen finnes ikke i PDL"
    }

    @Test
    fun `maskintoken gir 403 uten auditlogg`() {
        val (svar, logg) = medLogg { kall(InnsynsForespørsel(DNR), maskintoken()) }

        svar.status shouldBe 403
        logg.filter { it.loggerName == "auditLogger" }.shouldBeEmpty()
        tilgangsmaskinen.findAll(postRequestedFor(urlEqualTo("/tilgangsmaskinen/api/v1/kjerne"))).shouldBeEmpty()
    }

    @Test
    fun `operasjonen ligger i admin-gruppa med operationId hentInnsynForPerson, som melosys-console skjuler`() {
        val dokumentasjon = mockMvc.perform(get("/api-docs/admin")).andReturn().response.contentAsString

        jacksonObjectMapper().readTree(dokumentasjon)["paths"]["/admin/innsyn/person"]["post"]["operationId"].asString() shouldBe
            "hentInnsynForPerson"
    }

    @Test
    fun `søknader i andres saker med treff teller med i grensen for størrelsen`() {
        lagBrukersSak()
        val identer = Personidenter(listOf(DNR, FNR), listOf(AKTØR_ID))
        val egneTegn = uttrekkService.hent(identer, Long.MAX_VALUE).tegn
        transaksjon.execute { lagBehandling(fagsakRepository.save(annenSak(SØKNAD_SAK, "1000000000203"))) }
        settInn(
            "mottatteopplysninger",
            mapOf(
                "behandling_id" to jdbcTemplate.queryForObject("select id from behandling where saksnummer = ?", Long::class.java, SØKNAD_SAK),
                "versjon" to "1", "type" to "ANMODNING_ELLER_ATTEST", "registrert_dato" to Timestamp.from(Instant.now()),
                "endret_dato" to Timestamp.from(Instant.now()), "data" to "{}",
                "original_data" to """{"familie": [{"fnr": "$FNR"}], "vedlegg": "${"x".repeat(10_000)}"}""",
            ),
        )

        uttrekkService.hent(identer, Long.MAX_VALUE).treffIAndresSøknader.map { it.saksnummer } shouldBe listOf(SØKNAD_SAK)
        shouldThrow<UttrekketErForStortException> { uttrekkService.hent(identer, egneTegn + 1_000) }
    }

    @Test
    fun `opprydningen før hver test lar historikken til andre saker stå`() {
        val nå = Timestamp.from(Instant.now())
        try {
            settInn("revinfo", mapOf("rev" to ANNEN_SAKS_RAD, "revtstmp" to nå.time), id = false)
            settInn("aktoer_aud", mapOf("id" to ANNEN_SAKS_RAD, "rev" to ANNEN_SAKS_RAD, "revtype" to 0, "saksnummer" to ANNEN_SAK), id = false)
            settInn("fullmakt_aud", mapOf("id" to ANNEN_SAKS_RAD, "rev" to ANNEN_SAKS_RAD, "revtype" to 0, "aktoer_id" to ANNEN_SAKS_RAD), id = false)
            settInn(
                "feillogg_dvh",
                mapOf("trans_tid" to nå, "kilde_tabell" to "AKTOER", "kilde_pk" to ANNEN_SAKS_RAD, "dml_flagg" to "U"),
                id = false,
            )

            fjernHistorikkFraTidligereKjøringer()

            assertSoftly {
                listOf("aktoer_aud" to "id", "fullmakt_aud" to "id", "feillogg_dvh" to "kilde_pk").forEach { (tabell, kolonne) ->
                    withClue(tabell) {
                        jdbcTemplate.queryForObject("select count(*) from $tabell where $kolonne = ?", Int::class.java, ANNEN_SAKS_RAD) shouldBe 1
                    }
                }
            }
        } finally {
            jdbcTemplate.update("delete from feillogg_dvh where kilde_pk = ?", ANNEN_SAKS_RAD)
            jdbcTemplate.update("delete from fullmakt_aud where id = ?", ANNEN_SAKS_RAD)
            jdbcTemplate.update("delete from aktoer_aud where id = ?", ANNEN_SAKS_RAD)
            jdbcTemplate.update("delete from revinfo where rev = ?", ANNEN_SAKS_RAD)
        }
    }

    @Test
    fun `opprydningen virker når aktor_dvh ble stående skrivebeskyttet etter en avbrutt kjøring`() {
        jdbcTemplate.execute("alter table aktor_dvh read only")
        try {
            shouldNotThrowAny { fjernHistorikkFraTidligereKjøringer() }
        } finally {
            jdbcTemplate.execute("alter table aktor_dvh read write")
        }
    }

    @Test
    fun `rolle i en annen sak har bare versjonene fra tiden personen hadde den, og ingen historikk uten personens aktør-id`() {
        transaksjon.execute {
            fagsakRepository.save(annenSak(ROLLE_BYTTET_SAK, "1000000000206") {
                medFullmektig { personIdent = FNR; setFullmaktstype(Fullmaktstype.FULLMEKTIG_SØKNAD) }
            })
            fagsakRepository.save(annenSak(ROLLE_OVERTATT_SAK, "1000000000207") {
                medFullmektig { personIdent = FULLMEKTIG; setFullmaktstype(Fullmaktstype.FULLMEKTIG_SØKNAD) }
            })
        }
        utenAktørhistorikk { endreFullmektig(ROLLE_BYTTET_SAK) { utenlandskPersonId = "UTL-1" } }
        endreFullmektig(ROLLE_BYTTET_SAK) { personIdent = null; utenlandskPersonId = null; orgnr = ANNEN_ORGNR }
        utenAktørhistorikk { endreFullmektig(ROLLE_BYTTET_SAK) { orgnr = null; aktørId = ANNEN_AKTØR_ID } }
        endreFullmektig(ROLLE_BYTTET_SAK) { utenlandskPersonId = "UTL-2" }
        endreFullmektig(ROLLE_OVERTATT_SAK) { personIdent = FNR }

        val roller = uttrekkService.hent(Personidenter(listOf(DNR, FNR), listOf(AKTØR_ID)), Long.MAX_VALUE)
            .rollerIAndreSaker.associateBy { it.saksnummer }

        assertSoftly {
            with(roller.getValue(ROLLE_BYTTET_SAK)) {
                aktører.shouldBeEmpty()
                aktørVersjoner.map { it["revtype"] to it["personIdent"] } shouldBe listOf("ADD" to FNR, "MOD" to FNR, "MOD" to null)
                aktørVersjoner.last().keys shouldContainExactlyInAnyOrder
                    listOf("id", "saksnummer", "revtype", "revisjonstidspunkt", "registrertAv", "endretAv")
                fullmaktVersjoner.map { it["revtype"] to it["type"] } shouldBe listOf("ADD" to "FULLMEKTIG_SØKNAD")
                aktørHistorikk.shouldBeEmpty()
                feiledeHistorikkrader.shouldBeEmpty()
                toString().let {
                    it shouldNotContain ANNEN_ORGNR
                    it shouldNotContain ANNEN_AKTØR_ID
                    it shouldNotContain "UTL-2"
                }
            }
            with(roller.getValue(ROLLE_OVERTATT_SAK)) {
                aktører.single()["personIdent"] shouldBe FNR
                aktørVersjoner.map { it["revtype"] to it["personIdent"] } shouldBe listOf("MOD" to FNR)
                fullmaktVersjoner.shouldBeEmpty()
                aktørHistorikk.shouldBeEmpty()
                toString() shouldNotContain FULLMEKTIG
            }
        }
    }

    @Test
    fun `rolle personen mistet til en annen og fikk tilbake, har bare personens versjoner, fullmakter og historikk fra begge periodene`() {
        transaksjon.execute {
            fagsakRepository.save(annenSak(ROLLE_TILBAKE_SAK, "1000000000208") {
                medFullmektig { aktørId = AKTØR_ID; setFullmaktstype(Fullmaktstype.FULLMEKTIG_SØKNAD) }
            })
        }
        endreFullmektig(ROLLE_TILBAKE_SAK) { utenlandskPersonId = "UTL-PERSONEN-1" }
        endreFullmektig(ROLLE_TILBAKE_SAK) {
            aktørId = ANNEN_AKTØR_ID; personIdent = FULLMEKTIG; utenlandskPersonId = null
            setFullmaktstype(Fullmaktstype.FULLMEKTIG_ARBEIDSGIVER)
        }
        endreFullmektig(ROLLE_TILBAKE_SAK) { utenlandskPersonId = "UTL-ANNEN"; setFullmaktstype(Fullmaktstype.FULLMEKTIG_TRYGDEAVGIFT) }
        endreFullmektig(ROLLE_TILBAKE_SAK) {
            aktørId = AKTØR_ID; personIdent = null; utenlandskPersonId = null
            setFullmaktstype(Fullmaktstype.FULLMEKTIG_SØKNAD)
        }
        endreFullmektig(ROLLE_TILBAKE_SAK) { utenlandskPersonId = "UTL-PERSONEN-2" }

        val rolle = uttrekkService.hent(Personidenter(listOf(DNR, FNR), listOf(AKTØR_ID)), Long.MAX_VALUE)
            .rollerIAndreSaker.single { it.saksnummer == ROLLE_TILBAKE_SAK }

        assertSoftly {
            rolle.aktører.single()["aktoerId"] shouldBe AKTØR_ID
            rolle.aktørVersjoner.map { it["revtype"] to it["utenlandskPersonId"] } shouldBe listOf(
                "ADD" to null, "MOD" to "UTL-PERSONEN-1", "MOD" to null, "MOD" to null, "MOD" to "UTL-PERSONEN-2",
            )
            rolle.aktørVersjoner.map { it["aktoerId"] } shouldBe listOf(AKTØR_ID, AKTØR_ID, null, AKTØR_ID, AKTØR_ID)
            rolle.aktørVersjoner[2].keys shouldContainExactlyInAnyOrder
                listOf("id", "saksnummer", "revtype", "revisjonstidspunkt", "registrertAv", "endretAv")
            rolle.fullmaktVersjoner.map { it["revtype"] to it["type"] } shouldBe
                listOf("ADD" to "FULLMEKTIG_SØKNAD", "ADD" to "FULLMEKTIG_SØKNAD")
            rolle.aktørHistorikk.map { it["aktoerId"] }.toSet() shouldBe setOf(AKTØR_ID)
            rolle.aktørHistorikk.mapNotNull { it["utenlandskPersonId"] } shouldBe listOf("UTL-PERSONEN-1", "UTL-PERSONEN-2")
            rolle.feiledeHistorikkrader.shouldBeEmpty()
            listOf(rolle.toString(), jacksonObjectMapper().writeValueAsString(rolle)).forEach { tekst ->
                listOf("FULLMEKTIG_ARBEIDSGIVER", "FULLMEKTIG_TRYGDEAVGIFT", ANNEN_AKTØR_ID, FULLMEKTIG, "UTL-ANNEN").forEach {
                    tekst shouldNotContain it
                }
            }
        }
    }

    private fun sjekkOmUttrekket(om: JsonNode) {
        om["referanse"].asString() shouldBe REFERANSE
        om["identer"].values().map { it.asString() } shouldContainExactly listOf(DNR, FNR)
        om["aktørIder"].values().map { it.asString() } shouldContainExactly listOf(AKTØR_ID)
        om["begrensninger"].values().joinToString { it.asString() }.also {
            it shouldContain "melosys-skjema-api"
            it shouldContain "melosys-skattehendelser"
            it shouldContain "Søknader som ble registrert for hånd, og søknadsdata registrert i Melosys i andres saker, er ikke søkt"
            it shouldContain "1 av de andre personene i uttrekket er ikke sjekket for adressebeskyttelse"
        }
        om["andrePersoner"].values().associate { it["ident"].asString() to (it["adressebeskyttet"].asBoolean() to it["gradering"].asString()) }
            .let {
                it[FULLMEKTIG] shouldBe (false to "UGRADERT")
                it[BARN] shouldBe (true to "STRENGT_FORTROLIG")
                it.getValue(EKTEFELLE).second shouldBe "IKKE_FUNNET_I_PDL"
                it.keys shouldContainExactlyInAnyOrder listOf(FULLMEKTIG, BARN, EKTEFELLE)
            }
        om["andrePersoner"].values().single { it["ident"].asString() == EKTEFELLE }["adressebeskyttet"].isNull shouldBe true
    }

    private fun sjekkBrukersSak(sak: JsonNode, slettetBehandlingId: Long) {
        sak["saksnummer"].asString() shouldBe BRUKERS_SAK
        sak["gsakSaksnummer"].asLong() shouldBe GSAK_SAKSNUMMER
        sak["fagsak"].felter() shouldContain "registrertAv"
        sak["aktører"].values().map { it["rolle"].asString() } shouldContainExactlyInAnyOrder listOf("BRUKER", "ARBEIDSGIVER")
        sak["kontaktopplysninger"].shouldIkkeVæreTom("kontaktopplysninger")
        sak["digitaleSøknader"].single()["originalData"].isObject shouldBe true

        val behandling = sak["behandlinger"].single()
        behandling.properties().forEach { (felt, verdi) ->
            withClue("behandlinger[0].$felt") { (verdi.isNull || (verdi.isArray && verdi.isEmpty)) shouldBe false }
        }
        behandling["behandling"].felter() shouldContainExactlyInAnyOrder listOf(
            "id", "saksnummer", "behType", "behTema", "status", "behandlingsfrist", "opprinneligBehandlingId",
            "initierendeJournalpostId", "initierendeDokumentId", "oppgaveId", "sisteOpplysningerHentetDato",
            "dokumentasjonSvarfristDato", "registrert", "registrertAv", "endret", "endretAv",
        )
        behandling["prosessinstanser"].single().felter() shouldContainExactlyInAnyOrder
            listOf("behandlingId", "prosessType", "status", "registrert", "endret")
        behandling["mottatteOpplysninger"].single().let {
            it["data"].isObject shouldBe true
            it["originalData"].isString shouldBe true
            it.felter() shouldNotContainElement "versjon"
        }
        behandling["saksopplysninger"].single()["dokument"].isObject shouldBe true
        behandling["trygdeavgiftsperioder"].single()["beregningsdetaljer"].isObject shouldBe true
        behandling["utkastBrev"].single()["brevbestillingUtkast"].isObject shouldBe true

        with(sak["historikk"]) {
            this["fagsak"].shouldIkkeVæreTom("historikk.fagsak")
            this["behandlinger"].values().map { it["kildetabell"].asString() }.toSet() shouldBe setOf("BEHANDLING", "RESULTAT")
            this["behandlinger"].values().single { it["dmlFlagg"].asString() == "D" }.let {
                it["behandlingId"].asLong() shouldBe slettetBehandlingId
                it["slettet"] shouldBe it["transTid"]
                it["slettetAv"].asString() shouldBe "ukjent"
            }
            val arbeidsgiverId = sak["aktører"].values().single { it["rolle"].asString() == "ARBEIDSGIVER" }["id"].asLong()
            val feilede = path("feiledeHistorikkrader").values().toList()
            feilede.map { Triple(it["kildetabell"].asString(), it["kildeId"].asLong(), it["dmlFlagg"].asString()) } shouldContainExactlyInAnyOrder
                listOf(Triple("BEHANDLING", slettetBehandlingId, "D"), Triple("AKTOER", arbeidsgiverId, "U"))
            feilede.filter { it["dmlFlagg"].asString() == "D" }.forEach {
                it["beskrivelse"].asString() shouldContain "Behandlingen eller vedtaksresultatet ble slettet"
                it.felter() shouldContainExactlyInAnyOrder
                    listOf("kildetabell", "kildeId", "dmlFlagg", "transTid", "beskrivelse", "slettet", "slettetAv")
                it["slettet"] shouldBe it["transTid"]
                it["slettetAv"].asString() shouldBe "ukjent"
            }
            feilede.filter { it["kildetabell"].asString() == "AKTOER" }.forEach {
                it["beskrivelse"].asString() shouldBe "Aktøren ble endret, men endringen ble ikke lagret i historikken."
            }
            this["aktører"].values().single { it["dmlFlagg"].asString() == "D" }.let {
                it["rolle"].asString() shouldBe "FULLMEKTIG"
                it["slettet"] shouldBe it["transTid"]
                it["slettetAv"].asString() shouldBe "ukjent"
            }
            this["aktørVersjoner"].values().filter { it["rolle"].asString() == "FULLMEKTIG" }.map { it["revtype"].asString() } shouldBe
                listOf("ADD", "DEL")
            this["aktørVersjoner"].values().single { it["revtype"].asString() == "DEL" }["slettetAv"].asString() shouldBe "ukjent"
            this["fullmaktVersjoner"].values().map { it["revtype"].asString() } shouldBe listOf("ADD", "DEL")
        }
    }

    private fun sjekkRollerIAndreSaker(roller: JsonNode) {
        val perSak = roller.values().associateBy { it["saksnummer"].asString() }
        perSak.keys shouldBe setOf(FJERNET_FULLMEKTIG_SAK, FULLMEKTIG_SAK)
        with(perSak.getValue(FJERNET_FULLMEKTIG_SAK)) {
            this["aktører"].isEmpty shouldBe true
            this["aktørVersjoner"].values().map { it["revtype"].asString() } shouldBe listOf("ADD", "DEL")
            this["aktørVersjoner"].values().first()["personIdent"].asString() shouldBe FNR
            this["fullmaktVersjoner"].values().map { it["revtype"].asString() } shouldBe listOf("ADD", "DEL")
            this["aktørHistorikk"].isEmpty shouldBe true
            path("feiledeHistorikkrader").isEmpty shouldBe true
        }
        with(perSak.getValue(FULLMEKTIG_SAK)) {
            this["aktører"].single()["personIdent"].asString() shouldBe DNR
            this["fullmakter"].single()["type"].asString() shouldBe "FULLMEKTIG_SØKNAD"
            this["aktørHistorikk"].isEmpty shouldBe true
            path("feiledeHistorikkrader").isArray shouldBe true
            path("feiledeHistorikkrader").isEmpty shouldBe true
        }
    }

    private fun sjekkTreffIAndresSøknader(treff: JsonNode) {
        treff.values().map { listOf(it["saksnummer"].asString(), it["tabell"].asString(), it["format"].asString()) } shouldBe listOf(
            listOf(SØKNAD_SAK, "mottatteopplysninger", "JSON"),
            listOf(SØKNAD_SAK, "skjema_sak_mapping", "XML"),
        )
        treff[0]["stier"].values().map { it.asString() } shouldBe listOf("$.familie[0].fnr")
        treff[1]["stier"].values().map { it.asString() } shouldBe listOf("/soeknad/fullmektig/fnr")
    }

    /** Saken der personen er bruker. Gir id-en til behandlingen som slettes. */
    private fun lagBrukersSak(): Long {
        val (behandlingId, slettesId) = transaksjon.execute {
            val fagsak = fagsakRepository.save(
                Fagsak.forTest {
                    saksnummer = BRUKERS_SAK
                    gsakSaksnummer = GSAK_SAKSNUMMER
                    type = Sakstyper.FTRL
                    tema = Sakstemaer.TRYGDEAVGIFT
                    status(Saksstatuser.LOVVALG_AVKLART)
                    medBruker { aktørId = AKTØR_ID }
                    medArbeidsgiver { orgnr = "999999999" }
                    medFullmektig { personIdent = FULLMEKTIG; setFullmaktstype(Fullmaktstype.FULLMEKTIG_SØKNAD) }
                }
            )
            val behandling = lagBehandling(fagsak)
            behandlingsresultatRepository.save(lagVedtattResultat(behandling))
            val slettes = lagBehandling(fagsak)
            behandlingsresultatRepository.save(Behandlingsresultat().apply {
                this.behandling = slettes
                behandlingsmåte = Behandlingsmaate.MANUELT
                type = Behandlingsresultattyper.IKKE_FASTSATT
            })
            behandling.id to slettes.id
        }

        fjernAktør(BRUKERS_SAK, Aktoersroller.FULLMEKTIG)
        endreAktørUtenHistorikk(BRUKERS_SAK, Aktoersroller.ARBEIDSGIVER)
        jdbcTemplate.update("delete from behandlingsresultat where behandling_id = ?", slettesId)
        jdbcTemplate.update("delete from behandling where id = ?", slettesId)

        lagTabellraderForBehandling(behandlingId)
        return slettesId
    }

    private fun lagTabellraderForBehandling(behandlingId: Long) {
        val nå = Timestamp.from(Instant.now())
        val dato = Date.valueOf(LocalDate.of(2025, 1, 1))
        val registrering = mapOf("registrert_dato" to nå, "endret_dato" to nå, "registrert_av" to "Z990007", "endret_av" to "Z990007")

        jdbcTemplate.update("update behandling set oppgave_id = '9001' where id = ?", behandlingId)
        jdbcTemplate.update("update trygdeavgiftsperiode set beregningsdetaljer = ?", """{"sats": 6.8}""")
        settInn("behandlingsaarsak", mapOf("behandling_id" to behandlingId, "aarsak_type" to "ANNET", "mottak_dato" to dato), id = false)
        settInn("behandlingsnotat", mapOf("behandling_id" to behandlingId, "tekst" to "Notat om saken") + registrering)
        val mottatteId = settInn(
            "mottatteopplysninger",
            mapOf(
                "behandling_id" to behandlingId, "versjon" to "1", "type" to "ANMODNING_ELLER_ATTEST",
                "registrert_dato" to nå, "endret_dato" to nå,
                "data" to """{"familie": [{"fnr": "$BARN"}], "bruker": "$FNR"}""",
                "original_data" to "<soeknad><fnr>$FNR</fnr></soeknad>",
            ),
        )
        val saksopplysningId = settInn(
            "saksopplysning",
            mapOf(
                "behandling_id" to behandlingId, "opplysning_type" to "PDL_PERSOPL", "versjon" to "1.0",
                "registrert_dato" to nå, "endret_dato" to nå, "dokument" to """{"ektefelle": "$EKTEFELLE"}""",
            ),
        )
        settInn("saksopplysning_kilde", mapOf("saksopplysning_id" to saksopplysningId, "kildesystem" to "TPS", "mottatt_dokument" to "<svar/>"))
        settInn(
            "lovvalg_periode",
            mapOf("beh_resultat_id" to behandlingId, "fom_dato" to dato, "innvilgelse_resultat" to "INNVILGET", "lovvalgsland" to "NO"),
        )
        val anmodningId = settInn("anmodningsperiode", mapOf("beh_resultat_id" to behandlingId, "fom_dato" to dato, "anmodet_av" to "Z990007"))
        settInn(
            "anmodningsperiode_svar",
            mapOf("anmodningsperiode_id" to anmodningId, "svar_type" to "INNVILGELSE", "registrert_dato" to dato),
            id = false,
        )
        settInn("utpekingsperiode", mapOf("beh_resultat_id" to behandlingId, "fom_dato" to dato))
        settInn(
            "helseutgift_dekkes_periode",
            mapOf("beh_resultat_id" to behandlingId, "fom_dato" to dato, "tom_dato" to dato, "bosted_landkode" to "SE", "kilde" to "MELOSYS"),
        )
        settInn("tidligere_medlemsperiode", mapOf("behandling_id" to behandlingId, "periode_id" to 123), id = false)
        val vilkårId = settInn("vilkaarsresultat", mapOf("beh_resultat_id" to behandlingId, "vilkaar" to "FO_883_2004_ART12_1", "oppfylt" to 1) + registrering)
        settInn("vilkaar_begrunnelse", mapOf("vilkaar_resultat_id" to vilkårId, "kode" to "BEGRUNNELSE") + registrering)
        val faktaId = settInn("avklartefakta", mapOf("beh_resultat_id" to behandlingId, "referanse" to "REF", "fakta" to "TRUE"))
        settInn("avklartefakta_registrering", mapOf("avklartefakta_id" to faktaId, "begrunnelse" to "Fordi") + registrering)
        settInn("kontrollresultat", mapOf("beh_resultat_id" to behandlingId, "begrunnelse" to "KONTROLL"))
        settInn("behandlingsres_begrunnelse", mapOf("beh_resultat_id" to behandlingId, "kode" to "KODE"))
        settInn(
            "utkast_brev",
            mapOf("behandling_id" to behandlingId, "lagringsdato" to nå, "lagret_av_saksbehandler" to "Z990007", "brevbestilling_utkast" to """{"fritekst": "Hei"}"""),
        )
        settInn("oppgave_tilbakelegging", mapOf("oppgave_id" to "9001", "saksbehandler_id" to "Z990007", "begrunnelse" to "Ferie", "registrert_dato" to nå))
        settInn("kontaktopplysning", mapOf("saksnummer" to BRUKERS_SAK, "orgnr" to "999999999", "kontakt_navn" to "Kontakt"), id = false)
        jdbcTemplate.update(
            "insert into skjema_sak_mapping (skjema_id, saksnummer, mottatte_opplysninger_id, original_data, opprettet_dato) " +
                "values (sys_guid(), ?, ?, ?, ?)",
            BRUKERS_SAK, mottatteId, """{"søker": "$FNR"}""", nå,
        )
        jdbcTemplate.update(
            "insert into prosessinstans (uuid, prosess_type, behandling_id, data, registrert_dato, endret_dato, status, prioritet, sist_fullfort_steg) " +
                "values (sys_guid(), 'ANMODNING_OM_UNNTAK', ?, ?, ?, ?, 'FERDIG', 'NORMAL', 'AVKLAR_ARBEIDSGIVER')",
            behandlingId, "{\"$TEKNISK\": true}", nå, nå,
        )
        jdbcTemplate.update(
            "insert into prosessinstans_hendelser (prosessinstans_id, registrert_dato, steg, melding) " +
                "select uuid, ?, 'AVKLAR_ARBEIDSGIVER', ? from prosessinstans where behandling_id = ?",
            nå, TEKNISK, behandlingId,
        )
    }

    /** Andres saker: personen har vært fullmektig på én, er fullmektig med d-nummeret på en annen, og står i søknader. */
    private fun lagAndresSaker() {
        transaksjon.execute {
            fagsakRepository.save(annenSak(FJERNET_FULLMEKTIG_SAK, "1000000000201") {
                medFullmektig { personIdent = FNR; setFullmaktstype(Fullmaktstype.FULLMEKTIG_SØKNAD) }
            })
            fagsakRepository.save(annenSak(FULLMEKTIG_SAK, "1000000000202") {
                medFullmektig { personIdent = DNR; setFullmaktstype(Fullmaktstype.FULLMEKTIG_SØKNAD) }
            })
            lagBehandling(fagsakRepository.save(annenSak(SØKNAD_SAK, "1000000000203")))
            lagBehandling(fagsakRepository.save(annenSak(SØKNAD_MED_LENGRE_TALL_SAK, "1000000000204")))
        }
        endreAktør(FULLMEKTIG_SAK, Aktoersroller.FULLMEKTIG)
        endreAktørUtenHistorikk(FJERNET_FULLMEKTIG_SAK, Aktoersroller.FULLMEKTIG)
        fjernAktør(FJERNET_FULLMEKTIG_SAK, Aktoersroller.FULLMEKTIG)

        val nå = Timestamp.from(Instant.now())
        fun mottatte(saksnummer: String, originalData: String) = settInn(
            "mottatteopplysninger",
            mapOf(
                "behandling_id" to jdbcTemplate.queryForObject("select id from behandling where saksnummer = ?", Long::class.java, saksnummer),
                "versjon" to "1", "type" to "ANMODNING_ELLER_ATTEST", "registrert_dato" to nå, "endret_dato" to nå,
                // I andres saker søkes bare søknaden slik den kom inn, ikke data, så identen her gir ikke treff.
                "data" to """{"fullmektig": "$FNR"}""",
                "original_data" to originalData,
            ),
        )
        mottatte(SØKNAD_SAK, """{"familie": [{"fnr": "$FNR", "rolle": "EKTEFELLE"}]}""")
        mottatte(SØKNAD_MED_LENGRE_TALL_SAK, """{"kontonummer": "9$FNR"}""")
        jdbcTemplate.update(
            "insert into skjema_sak_mapping (skjema_id, saksnummer, original_data, opprettet_dato) values (sys_guid(), ?, ?, ?)",
            SØKNAD_SAK, "<soeknad><fullmektig><fnr>$DNR</fnr></fullmektig></soeknad>", nå,
        )
    }

    private fun annenSak(saksnummer: String, brukersAktørId: String, init: FagsakTestFactory.Builder.() -> Unit = {}) =
        Fagsak.forTest {
            this.saksnummer = saksnummer
            type = Sakstyper.EU_EOS
            tema = Sakstemaer.MEDLEMSKAP_LOVVALG
            status(Saksstatuser.OPPRETTET)
            medBruker { aktørId = brukersAktørId }
            init()
        }

    private fun fjernAktør(saksnummer: String, rolle: Aktoersroller) = transaksjon.executeWithoutResult {
        val fagsak = fagsakRepository.findBySaksnummer(saksnummer).get()
        val aktør = fagsak.aktører.single { it.rolle == rolle }
        fagsak.aktører.remove(aktør)
        aktoerRepository.delete(aktør)
    }

    private fun endreAktør(saksnummer: String, rolle: Aktoersroller) {
        jdbcTemplate.update("update aktoer set endret_av = 'Z990008' where saksnummer = ? and rolle = ?", saksnummer, rolle.name)
    }

    /** Når aktor_dvh ikke kan skrives, legger DVH-triggeren endringen i feillogg_dvh. */
    private fun endreAktørUtenHistorikk(saksnummer: String, rolle: Aktoersroller) = utenAktørhistorikk { endreAktør(saksnummer, rolle) }

    private fun utenAktørhistorikk(endring: () -> Unit) {
        jdbcTemplate.execute("alter table aktor_dvh read only")
        try {
            endring()
        } finally {
            jdbcTemplate.execute("alter table aktor_dvh read write")
        }
    }

    private fun endreFullmektig(saksnummer: String, endring: Aktoer.() -> Unit) {
        transaksjon.executeWithoutResult {
            val aktør = fagsakRepository.findBySaksnummer(saksnummer).get().aktører.single { it.rolle == Aktoersroller.FULLMEKTIG }
            aktoerRepository.save(aktør.apply(endring))
        }
    }

    private fun lagBehandling(fagsak: Fagsak): Behandling = behandlingRepository.save(
        Behandling.forTest {
            id = 0L
            this.fagsak = fagsak
            status = Behandlingsstatus.AVSLUTTET
            type = Behandlingstyper.FØRSTEGANG
            tema = Behandlingstema.YRKESAKTIV
        }
    )

    private fun lagVedtattResultat(behandling: Behandling): Behandlingsresultat {
        val resultat = Behandlingsresultat().apply {
            this.behandling = behandling
            behandlingsmåte = Behandlingsmaate.MANUELT
            type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
        }
        resultat.vedtakMetadata = VedtakMetadata().apply {
            vedtaksdato = Instant.parse("2025-02-01T10:00:00Z")
            vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
            behandlingsresultat = resultat
        }
        val medlemskapsperiode = Medlemskapsperiode().apply {
            behandlingsresultat = resultat
            innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
            fom = LocalDate.of(2025, 1, 1)
            tom = LocalDate.of(2025, 12, 31)
            medlemskapstype = Medlemskapstyper.FRIVILLIG
            trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
            bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8_FØRSTE_LEDD_A
        }
        resultat.addMedlemskapsperiode(medlemskapsperiode)
        val trygdeavgiftsperiode = Trygdeavgiftsperiode(
            periodeFra = LocalDate.of(2025, 1, 1),
            periodeTil = LocalDate.of(2025, 12, 31),
            trygdeavgiftsbeløpMd = Penger(BigDecimal("1500.00")),
            trygdesats = BigDecimal("6.80"),
            grunnlagMedlemskapsperiode = medlemskapsperiode,
            grunnlagInntekstperiode = inntekt(),
            grunnlagSkatteforholdTilNorge = skatteforhold(),
            beregningsregel = Avgiftsberegningsregel.ORDINÆR,
        )
        trygdeavgiftsperiode.leggTilGrunnlag(
            TrygdeavgiftsperiodeGrunnlag(trygdeavgiftsperiode = trygdeavgiftsperiode, inntektsperiode = inntekt(), skatteforhold = skatteforhold())
        )
        medlemskapsperiode.trygdeavgiftsperioder.add(trygdeavgiftsperiode)
        resultat.årsavregning = Årsavregning(behandlingsresultat = resultat, aar = 2025)
        return resultat
    }

    private fun inntekt() = Inntektsperiode().apply {
        fomDato = LocalDate.of(2025, 1, 1)
        tomDato = LocalDate.of(2025, 12, 31)
        type = Inntektskildetype.INNTEKT_FRA_UTLANDET
        avgiftspliktigMndInntekt = Penger(BigDecimal("20000.00"))
        isArbeidsgiversavgiftBetalesTilSkatt = false
    }

    private fun skatteforhold() = SkatteforholdTilNorge().apply {
        fomDato = LocalDate.of(2025, 1, 1)
        tomDato = LocalDate.of(2025, 12, 31)
        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
    }

    /** Setter inn en rad og gir den genererte id-en. */
    private fun settInn(tabell: String, verdier: Map<String, Any?>, id: Boolean = true): Long? {
        val sql = "insert into $tabell (${verdier.keys.joinToString()}) values (${verdier.keys.joinToString { "?" }})"
        if (!id) {
            jdbcTemplate.update(sql, *verdier.values.toTypedArray())
            return null
        }
        val nøkkel = GeneratedKeyHolder()
        jdbcTemplate.update({ tilkobling ->
            tilkobling.prepareStatement(sql, arrayOf("ID")).apply { verdier.values.forEachIndexed { i, verdi -> setObject(i + 1, verdi) } }
        }, nøkkel)
        return nøkkel.key!!.toLong()
    }

    private data class InnsynsForespørsel(val ident: String, val referanse: String = REFERANSE)

    private fun kall(forespørsel: InnsynsForespørsel, token: String = persontoken()): MockHttpServletResponse =
        mockMvc.perform(
            postForespørsel(ENDEPUNKT)
                .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"ident": "${forespørsel.ident}", "referanse": "${forespørsel.referanse}"}""")
        ).andReturn().response

    private fun stubTilgangsmaskinen(status: Int, body: String? = null) {
        tilgangsmaskinen.stubFor(
            post(urlEqualTo("/tilgangsmaskinen/api/v1/kjerne")).willReturn(
                aResponse().withStatus(status).apply {
                    body?.let { withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PROBLEM_JSON_VALUE).withBody(it) }
                }
            )
        )
    }

    /** Tokenet Tilgangsmaskinen fikk, er vekslet fra personens token (on-behalf-of), ikke et systemtoken. */
    private fun tilgangsmaskinenKaltMedBrukertoken() {
        val autorisasjon = tilgangsmaskinen.findAll(postRequestedFor(urlEqualTo("/tilgangsmaskinen/api/v1/kjerne")))
            .single().getHeader(HttpHeaders.AUTHORIZATION)
        SignedJWT.parse(autorisasjon.removePrefix("Bearer ")).jwtClaimsSet.subject shouldBe PERSON
    }

    private fun persontoken(): String = mockOAuth2Server.issueToken(
        "issuer1",
        "test-azp",
        DefaultOAuth2TokenCallback(
            issuerId = "issuer1",
            subject = PERSON,
            audience = listOf("dumbdumb"),
            claims = mapOf("oid" to "test-oid", "NAVident" to "Z990007", "groups" to listOf("00000000-0000-0000-0000-000000000001")),
        ),
    ).serialize()

    private fun maskintoken(): String = mockOAuth2Server.issueToken(
        "issuer1",
        "test-azp",
        DefaultOAuth2TokenCallback(
            issuerId = "issuer1",
            subject = "test-app-oid",
            audience = listOf("dumbdumb"),
            claims = mapOf(
                "oid" to "test-app-oid",
                "azp_name" to "test-cluster:teammelosys:melosys-console",
                "idtyp" to "app",
                "roles" to listOf("access_as_application"),
            ),
        ),
    ).serialize()

    private fun <T> medLogg(block: () -> T): Pair<T, List<ILoggingEvent>> =
        LoggingTestUtils.withLogCapture { hendelser -> block() to hendelser.toList() }

    private fun List<ILoggingEvent>.skalHaAuditloggMed(ident: String) {
        single { it.loggerName == "auditLogger" }.formattedMessage.let {
            it shouldContain "duid=$ident"
            it shouldContain REFERANSE
        }
    }

    private fun List<ILoggingEvent>.skalIkkeHaIdentUtenforAuditloggen() {
        val utenforAuditloggen = filter { it.loggerName != "auditLogger" }
        utenforAuditloggen.shouldNotBeEmpty()
        utenforAuditloggen.forEach { hendelse ->
            listOf(FNR, DNR).forEach { ident ->
                withClue("${hendelse.loggerName}: ${hendelse.formattedMessage.take(200)}") {
                    hendelse.formattedMessage shouldNotContain ident
                    generateSequence(hendelse.throwableProxy, IThrowableProxy::getCause).forEach { it.message.orEmpty() shouldNotContain ident }
                }
            }
        }
    }

    private fun JsonNode.felter(): List<String> = properties().map { it.key }

    private fun JsonNode.shouldIkkeVæreTom(navn: String) = withClue(navn) { (isArray && !isEmpty) shouldBe true }

    private infix fun List<String>.shouldNotContainElement(element: String) = withClue(element) { contains(element) shouldBe false }

    companion object {
        private const val ENDEPUNKT = "/admin/innsyn/person"
        private const val REFERANSE = "MELOSYS-8462"
        private const val PERSON = "testbruker"
        private const val TEKNISK = "teknisk-skal-ikke-med"

        // Syntetiske T-numre (måned + 80), som fnr-guard slipper gjennom.
        private const val FNR = "15858540043"
        private const val DNR = "55858540037"
        private const val FULLMEKTIG = "11857040084"
        private const val BARN = "01881040014"
        private const val EKTEFELLE = "25928840045"
        private const val AKTØR_ID = "1000000000101"
        private const val GSAK_SAKSNUMMER = 4711L

        private const val BRUKERS_SAK = "MEL-1001"
        private const val FJERNET_FULLMEKTIG_SAK = "MEL-1002"
        private const val FULLMEKTIG_SAK = "MEL-1003"
        private const val SØKNAD_SAK = "MEL-1004"
        private const val SØKNAD_MED_LENGRE_TALL_SAK = "MEL-1005"
        private const val ROLLE_BYTTET_SAK = "MEL-1006"
        private const val ROLLE_OVERTATT_SAK = "MEL-1007"
        private const val ROLLE_TILBAKE_SAK = "MEL-1008"
        private const val ANNEN_ORGNR = "999999998"
        private const val ANNEN_AKTØR_ID = "1000000000301"
        private const val ANNEN_SAK = "MEL-9999"
        private const val ANNEN_SAKS_RAD = 999_999_001L

        private val tilgangsmaskinen = WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort()).apply { start() }

        @DynamicPropertySource
        @JvmStatic
        fun tilgangsmaskinenUrl(registry: DynamicPropertyRegistry) {
            registry.add("tilgangsmaskinen.url") { "http://localhost:${tilgangsmaskinen.port()}/tilgangsmaskinen" }
        }
    }
}
