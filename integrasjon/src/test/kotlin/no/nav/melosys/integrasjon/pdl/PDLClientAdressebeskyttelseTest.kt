package no.nav.melosys.integrasjon.pdl

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.absent
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.any
import com.github.tomakehurst.wiremock.client.WireMock.anyUrl
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.throwables.shouldThrowAny
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import no.nav.melosys.exception.IkkeFunnetException
import no.nav.melosys.integrasjon.MetricsTestConfig
import no.nav.melosys.integrasjon.OAuthMockServer
import no.nav.melosys.sikkerhet.context.ThreadLocalAccessInfo
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webclient.test.autoconfigure.AutoConfigureWebClient
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.retry.annotation.EnableRetry
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.ContextConfiguration
import java.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/** Med `@Retryable` slått på, som i appen: oppslagene med tidsgrense prøves ikke på nytt, de andre gjør det. */
@SpringBootTest
@ActiveProfiles("wiremock-test")
@EnableRetry(proxyTargetClass = true)
@ContextConfiguration(
    classes = [
        OAuthMockServer::class,
        PDLClientProducer::class,
        PDLAuthFilterAzure::class,
        MetricsTestConfig::class,
    ]
)
@AutoConfigureWebClient
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PDLClientAdressebeskyttelseTest(
    @Autowired private val pdlClient: PDLClient,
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
        ThreadLocalAccessInfo.beforeControllerRequest(REQUEST, false)
        mockServer.resetAll()
        oAuthMockServer.reset()
    }

    @AfterEach
    fun afterEach() {
        ThreadLocalAccessInfo.afterControllerRequest(REQUEST)
    }

    @Test
    fun `person som ikke finnes, gir ett kall med tidsgrense og tre uten`() {
        svar(IKKE_FUNNET)

        shouldThrow<IkkeFunnetException> { pdlClient.hentAdressebeskyttelser(IDENT, Duration.ofSeconds(5)) }
        mockServer.findAll(postRequestedFor(urlEqualTo("/graphql"))).size shouldBe 1

        mockServer.resetRequests()
        shouldThrow<IkkeFunnetException> { pdlClient.hentAdressebeskyttelser(IDENT) }
        mockServer.findAll(postRequestedFor(urlEqualTo("/graphql"))).size shouldBe 3
    }

    @Test
    fun `kall som henger, avbrytes ved tidsgrensen og prøves ikke på nytt`() {
        svar(ADRESSEBESKYTTELSE, forsinkelse = 6_000)

        val start = TimeSource.Monotonic.markNow()
        shouldThrowAny { pdlClient.hentAdressebeskyttelser(IDENT, Duration.ofSeconds(1)) }

        start.elapsedNow() shouldBeLessThan 2_000.milliseconds
        mockServer.findAll(postRequestedFor(urlEqualTo("/graphql"))).size shouldBe 1
    }

    @Test
    fun `kallet med tidsgrense bruker saksbehandlerens token fra tråden som kaller`() {
        svar(ADRESSEBESKYTTELSE)

        pdlClient.hentAdressebeskyttelser(IDENT, Duration.ofSeconds(5)).single().gradering().name shouldBe "FORTROLIG"

        mockServer.verify(
            postRequestedFor(urlEqualTo("/graphql"))
                .withHeader(HttpHeaders.AUTHORIZATION, equalTo("Bearer -- user_access_token --"))
                .withHeader("Nav-Consumer-Token", absent())
        )
    }

    @Test
    fun `identoppslaget med tidsgrense gir ett kall når personen ikke finnes, og uten tidsgrense tre`() {
        svar(IKKE_FUNNET_IDENTER)

        shouldThrow<IkkeFunnetException> { pdlClient.hentIdenterMedHistorikk(IDENT, Duration.ofSeconds(5)) }
        mockServer.findAll(postRequestedFor(urlEqualTo("/graphql"))).size shouldBe 1

        mockServer.resetRequests()
        shouldThrow<IkkeFunnetException> { pdlClient.hentIdenterMedHistorikk(IDENT) }
        mockServer.findAll(postRequestedFor(urlEqualTo("/graphql"))).size shouldBe 3
    }

    @Test
    fun `identoppslag som henger, avbrytes ved tidsgrensen og prøves ikke på nytt`() {
        svar(IDENTER, forsinkelse = 6_000)

        val start = TimeSource.Monotonic.markNow()
        shouldThrowAny { pdlClient.hentIdenterMedHistorikk(IDENT, Duration.ofSeconds(1)) }

        start.elapsedNow() shouldBeLessThan 2_000.milliseconds
        mockServer.findAll(postRequestedFor(urlEqualTo("/graphql"))).size shouldBe 1
    }

    private fun svar(body: String, forsinkelse: Int = 0) {
        mockServer.stubFor(
            any(anyUrl()).willReturn(
                aResponse()
                    .withStatus(200)
                    .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .withBody(body)
                    .withFixedDelay(forsinkelse)
            )
        )
    }

    companion object {
        private const val REQUEST = "adressebeskyttelse"
        private const val IDENT = "11857040084"
        private val IKKE_FUNNET = """{"errors": [{"message": "Fant ikke person", "extensions": {"code": "not_found"}}], "data": {"hentPerson": null}}"""
        private val ADRESSEBESKYTTELSE =
            """{"data": {"hentPerson": {"adressebeskyttelse": [{"gradering": "FORTROLIG", "metadata": null}]}}}"""
        private val IKKE_FUNNET_IDENTER =
            """{"errors": [{"message": "Fant ikke person", "extensions": {"code": "not_found"}}], "data": {"hentIdenter": null}}"""
        private val IDENTER =
            """{"data": {"hentIdenter": {"identer": [{"ident": "$IDENT", "gruppe": "FOLKEREGISTERIDENT", "historisk": false}]}}}"""
    }
}
