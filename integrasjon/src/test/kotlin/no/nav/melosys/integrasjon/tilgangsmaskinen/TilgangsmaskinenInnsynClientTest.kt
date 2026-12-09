package no.nav.melosys.integrasjon.tilgangsmaskinen

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.IThrowableProxy
import ch.qos.logback.core.read.ListAppender
import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.any
import com.github.tomakehurst.wiremock.client.WireMock.anyUrl
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import no.nav.melosys.integrasjon.OAuthMockServer
import no.nav.melosys.integrasjon.felles.GenericAuthFilterFactory
import no.nav.melosys.integrasjon.tilgangsmaskinen.dto.AvvisningsKode
import no.nav.melosys.integrasjon.tilgangsmaskinen.dto.RegelType
import no.nav.melosys.integrasjon.tilgangsmaskinen.dto.TilgangsmaskinenProblemDetail
import no.nav.melosys.sikkerhet.context.ThreadLocalAccessInfo
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webclient.test.autoconfigure.AutoConfigureWebClient
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.ContextConfiguration
import tools.jackson.databind.json.JsonMapper

@SpringBootTest
@ActiveProfiles("wiremock-test")
@ContextConfiguration(
    classes = [
        OAuthMockServer::class,
        GenericAuthFilterFactory::class,
        TilgangsmaskinenClientProducer::class,
    ]
)
// Uten MetricsTestConfig, som gir én felles WebClient.Builder, så de to klientene ikke deler filtre.
@AutoConfigureWebClient
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TilgangsmaskinenInnsynClientTest(
    @Autowired @Qualifier(TilgangsmaskinenClientProducer.INNSYN) private val innsynClient: TilgangsmaskinenInnsynClient,
    @Autowired private val tilgangsmaskinenClient: TilgangsmaskinenClient,
    @Autowired private val oAuthMockServer: OAuthMockServer,
    @Value("\${mockserver.port}") mockServerPort: Int,
) {
    private val mockServer = WireMockServer(WireMockConfiguration.wireMockConfig().port(mockServerPort))

    @BeforeAll
    fun beforeAll() {
        mockServer.start()
        oAuthMockServer.start()
    }

    @AfterAll
    fun afterAll() {
        mockServer.stop()
        oAuthMockServer.stop()
    }

    @BeforeEach
    fun beforeEach() {
        mockServer.resetAll()
        // Utenfor en admin-forespørsel, så mocken også gir brukerens token til on-behalf-of-vekslingen.
        iForespørsel("/api/test", admin = false) { oAuthMockServer.reset() }
        oAuthMockServer.nullstillForespørsler()
    }

    @Test
    fun `veksler brukerens token med jwt-bearer også under admin, der andre klienter bruker systemtoken`() {
        stubTilgangsmaskinen(204)

        val harTilgang = iForespørsel(ADMIN_URI, admin = true) { innsynClient.harTilgangEtterKjerneregler(FNR) }

        harTilgang shouldBe true
        oAuthMockServer.tokenforespørsler().single().also {
            it shouldContain "grant_type=$JWT_BEARER"
            it shouldNotContain "client_credentials"
        }
        mockServer.verify(
            postRequestedFor(urlEqualTo("/tilgangsmaskinen/api/v1/kjerne"))
                .withHeader(HttpHeaders.AUTHORIZATION, equalTo("Bearer -- user_access_token --"))
                .withRequestBody(equalTo(FNR))
        )
    }

    @Test
    fun `den vanlige klienten bruker systemtoken under admin, så testen over skiller de to`() {
        stubTilgangsmaskinen(204)

        iForespørsel(ADMIN_URI, admin = true) { tilgangsmaskinenClient.sjekkTilgang(FNR, RegelType.KJERNE_REGELTYPE) }

        oAuthMockServer.tokenforespørsler().single() shouldContain "grant_type=client_credentials"
    }

    @Test
    fun `403 med fødselsnummeret i ProblemDetail gir false uten å logge svaret`() {
        stubTilgangsmaskinen(403, problemDetail(), MediaType.APPLICATION_PROBLEM_JSON_VALUE)

        val logg = fangLogg {
            iForespørsel(ADMIN_URI, admin = true) { innsynClient.harTilgangEtterKjerneregler(FNR) } shouldBe false
        }

        logg.skalIkkeInneholde(FNR)
    }

    @Test
    fun `404 og 500 gir TilgangsmaskinenException med bare statuskoden`() {
        listOf(404, 500).forEach { status ->
            stubTilgangsmaskinen(status, """{"brukerIdent": "$FNR", "message": "feil for $FNR"}""", MediaType.APPLICATION_JSON_VALUE)

            val logg = fangLogg {
                val feil = shouldThrow<TilgangsmaskinenException> {
                    iForespørsel(ADMIN_URI, admin = true) { innsynClient.harTilgangEtterKjerneregler(FNR) }
                }
                feil.message shouldBe "Tilgangsmaskinen svarte med status $status"
                feil.cause shouldBe null
            }

            logg.skalIkkeInneholde(FNR)
            logg.filter { it.level == Level.ERROR }.map { it.formattedMessage } shouldBe
                listOf("Tilgangsmaskinen svarte med status $status")
        }
    }

    @Test
    fun `nettverksfeil gir TilgangsmaskinenException med bare feiltypen`() {
        mockServer.stop()
        try {
            val logg = fangLogg {
                val feil = shouldThrow<TilgangsmaskinenException> {
                    iForespørsel(ADMIN_URI, admin = true) { innsynClient.harTilgangEtterKjerneregler(FNR) }
                }
                feil.cause shouldBe null
            }
            logg.skalIkkeInneholde(FNR)
            logg.filter { it.level == Level.ERROR } shouldHaveSize 1
        } finally {
            mockServer.start()
        }
    }

    private fun stubTilgangsmaskinen(status: Int, body: String? = null, contentType: String? = null) {
        mockServer.stubFor(
            any(anyUrl()).willReturn(
                aResponse().withStatus(status).apply {
                    contentType?.let { withHeader(HttpHeaders.CONTENT_TYPE, it) }
                    body?.let { withBody(it) }
                }
            )
        )
    }

    private fun problemDetail(): String = JsonMapper.builder().build().writeValueAsString(
        TilgangsmaskinenProblemDetail(
            type = "https://confluence.adeo.no/display/TM/Tilgangsmaskin+API+og+regelsett",
            title = AvvisningsKode.AVVIST_STRENGT_FORTROLIG_ADRESSE,
            status = 403,
            instance = "Z990883/$FNR",
            brukerIdent = FNR,
            navIdent = "Z990883",
            traceId = "444290be30ed4fdd9a849654bad9dc1b",
            begrunnelse = "Du har ikke tilgang til brukere med strengt fortrolig adresse",
            kanOverstyres = false,
        )
    )

    private fun <T> iForespørsel(uri: String, admin: Boolean, block: () -> T): T {
        ThreadLocalAccessInfo.beforeControllerRequest(uri, admin)
        try {
            return block()
        } finally {
            ThreadLocalAccessInfo.afterControllerRequest(uri)
        }
    }

    /** Klientens egen logger på DEBUG, så også en debuglinje med svaret ville blitt fanget. */
    private fun fangLogg(block: () -> Unit): List<ILoggingEvent> {
        val rot = LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME) as Logger
        val klientlogger = LoggerFactory.getLogger(TilgangsmaskinenInnsynClient::class.java.packageName) as Logger
        val nivåFør = klientlogger.level
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        rot.addAppender(appender)
        klientlogger.level = Level.DEBUG
        try {
            block()
        } finally {
            rot.detachAppender(appender)
            klientlogger.level = nivåFør
        }
        return appender.list
    }

    private fun List<ILoggingEvent>.skalIkkeInneholde(tekst: String) = forEach { hendelse ->
        hendelse.formattedMessage shouldNotContain tekst
        generateSequence(hendelse.throwableProxy, IThrowableProxy::getCause).forEach { it.message.orEmpty() shouldNotContain tekst }
    }

    companion object {
        private const val ADMIN_URI = "/admin/innsyn/person"
        private const val FNR = "15858540043"
        private const val JWT_BEARER = "urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Ajwt-bearer"
    }
}
