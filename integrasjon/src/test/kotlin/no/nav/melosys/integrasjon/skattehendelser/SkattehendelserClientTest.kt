package no.nav.melosys.integrasjon.skattehendelser

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock
import com.github.tomakehurst.wiremock.core.WireMockConfiguration
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import no.nav.melosys.integrasjon.MetricsTestConfig
import no.nav.melosys.integrasjon.OAuthMockServer
import no.nav.melosys.integrasjon.felles.GenericAuthFilterFactory
import no.nav.melosys.sikkerhet.context.ThreadLocalAccessInfo
import org.junit.jupiter.api.AfterAll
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
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.ContextConfiguration
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

@SpringBootTest
@ActiveProfiles("wiremock-test")
@ContextConfiguration(
    classes = [
        OAuthMockServer::class,
        GenericAuthFilterFactory::class,
        SkattehendelserWebClientConfig::class,
        SkattehendelserClient::class,
        MetricsTestConfig::class,
    ]
)
@AutoConfigureWebClient
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SkattehendelserClientTest(
    @Autowired private val skattehendelserClient: SkattehendelserClient,
    @Autowired private val oAuthMockServer: OAuthMockServer,
    @Value("\${mockserver.port}") mockServiceUnderTestPort: Int,
) {
    private val processUUID = UUID.randomUUID()
    private val wireMockServer = WireMockServer(WireMockConfiguration.wireMockConfig().port(mockServiceUnderTestPort))

    @BeforeAll
    fun beforeAll() {
        ThreadLocalAccessInfo.beforeExecuteProcess(processUUID, "prosessSteg")
        wireMockServer.start()
        oAuthMockServer.start()
    }

    @AfterAll
    fun afterAll() {
        wireMockServer.stop()
        oAuthMockServer.stop()
        ThreadLocalAccessInfo.afterExecuteProcess(processUUID)
    }

    @BeforeEach
    fun beforeEach() {
        oAuthMockServer.reset()
        wireMockServer.resetAll()
    }

    @Test
    fun `hentSkattepliktige sender år og filtre som query-parametere og mapper svaret`() {
        wireMockServer.stubFor(
            WireMock.get(WireMock.urlPathEqualTo("/api/admin/skattepliktige"))
                .withQueryParam("gjelderAar", WireMock.equalTo("2025"))
                .withQueryParam("aarFilter", WireMock.equalTo("INNTEKTSAAR"))
                .withQueryParam("publisertEtter", WireMock.equalTo("2026-09-08T00:00"))
                .willReturn(
                    WireMock.aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody(
                            """
                            {
                              "gjelderAar": 2025,
                              "aarFilter": "INNTEKTSAAR",
                              "publisertEtter": "2026-09-08T00:00:00",
                              "antall": 1,
                              "skattepliktige": [
                                {
                                  "gjelderPeriode": "2025",
                                  "identifikator": "12345678901",
                                  "personId": 7,
                                  "sisteHendelseTid": "2026-09-10T02:00:00",
                                  "inntektsaar": ["2024", "2025"],
                                  "antallPubliseringer": 2
                                }
                              ]
                            }
                            """.trimIndent()
                        )
                )
        )

        val respons = skattehendelserClient.hentSkattepliktige(2025, ÅrFilter.INNTEKTSAAR, LocalDateTime.of(2026, 9, 8, 0, 0))

        respons shouldBe SkattepliktigeRespons(
            gjelderAar = 2025,
            antall = 1,
            skattepliktige = listOf(
                Skattepliktig(
                    gjelderPeriode = "2025",
                    identifikator = "12345678901",
                    personId = 7,
                    sisteHendelseTid = LocalDateTime.of(2026, 9, 10, 2, 0),
                    inntektsaar = listOf("2024", "2025"),
                    antallPubliseringer = 2,
                )
            ),
        )
    }

    @Test
    fun `hentSkattepliktige sender FOM_AAR og systemtoken, og utelater publisertEtter når den ikke er satt`() {
        wireMockServer.stubFor(
            WireMock.get(WireMock.urlPathEqualTo("/api/admin/skattepliktige"))
                .withQueryParam("aarFilter", WireMock.equalTo("FOM_AAR"))
                .withQueryParam("publisertEtter", WireMock.absent())
                // Kjøringen har ingen innlogget bruker: et brukertoken her ville gitt 401 i drift.
                .withHeader(HttpHeaders.AUTHORIZATION, WireMock.equalTo("Bearer --azure-token-from-system--"))
                .willReturn(
                    WireMock.aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""{"gjelderAar": 2025, "antall": 0, "skattepliktige": []}""")
                )
        )

        skattehendelserClient.hentSkattepliktige(2025, ÅrFilter.FOM_AAR, null).antall shouldBe 0
    }

    @Test
    fun `personoppslag går som POST med identene i body og ingen i URL-en, og mapper svaret`() {
        wireMockServer.stubFor(
            WireMock.post(WireMock.urlEqualTo("/api/admin/skattepliktige/personoppslag"))
                .willReturn(
                    WireMock.aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody(
                            """
                            [{
                              "personId": 7,
                              "registrertPaaGjeldendeIdent": true,
                              "sigrunHarInntektForAaret": null,
                              "perioder": [{
                                "fom": "2024-07-01",
                                "tom": "2025-03-31",
                                "publiseringer": [{"inntektsaar": "2025", "sisteHendelseTid": "2026-09-10T02:00:00"}]
                              }],
                              "inntektsaarMedInntekt": ["2025"],
                              "inntektsaarSlettet": ["2025"]
                            }]
                            """.trimIndent()
                        )
                )
        )

        val rader = skattehendelserClient.slåOppPersoner(
            2025,
            listOf(IdentForOppslag(GJELDENDE, gjeldende = true), IdentForOppslag(UTGÅTT, gjeldende = false)),
        )

        rader shouldBe listOf(
            PersonoppslagRad(
                personId = 7,
                registrertPaaGjeldendeIdent = true,
                sigrunHarInntektForAaret = null,
                perioder = listOf(
                    PersonoppslagPeriode(
                        LocalDate.of(2024, 7, 1),
                        LocalDate.of(2025, 3, 31),
                        listOf(PersonoppslagPublisering("2025", LocalDateTime.of(2026, 9, 10, 2, 0))),
                    )
                ),
                inntektsaarMedInntekt = listOf("2025"),
                inntektsaarSlettet = listOf("2025"),
            )
        )
        val forespørsler = wireMockServer.findAll(WireMock.anyRequestedFor(WireMock.anyUrl()))
        forespørsler.single().run {
            method.value() shouldBe "POST"
            url shouldBe "/api/admin/skattepliktige/personoppslag"
            header(HttpHeaders.CONTENT_TYPE).firstValue() shouldContain MediaType.APPLICATION_JSON_VALUE
            jacksonObjectMapper().readTree(bodyAsString) shouldBe jacksonObjectMapper().readTree(
                """{"inntektsaar": 2025, "identer": [{"ident": "$GJELDENDE", "gjeldende": true}, {"ident": "$UTGÅTT", "gjeldende": false}]}"""
            )
        }
    }

    @Test
    fun `personoppslag sender høyst 10 identer per kall og slår sammen svarene til én rad per person`() {
        wireMockServer.stubFor(
            WireMock.post(WireMock.urlEqualTo("/api/admin/skattepliktige/personoppslag"))
                .willReturn(
                    WireMock.aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody(
                            """
                            [{"personId": 7, "registrertPaaGjeldendeIdent": false, "sigrunHarInntektForAaret": null,
                              "perioder": [], "inntektsaarMedInntekt": [], "inntektsaarSlettet": []}]
                            """.trimIndent()
                        )
                )
        )
        val identer = (1..11).map { IdentForOppslag("%011d".format(it), gjeldende = it == 11) }

        val rader = skattehendelserClient.slåOppPersoner(2025, identer)

        rader.map { it.personId } shouldBe listOf(7L)
        val bolker = wireMockServer.findAll(WireMock.postRequestedFor(WireMock.anyUrl()))
            .map { jacksonObjectMapper().readTree(it.bodyAsString)["identer"].size() }
        bolker shouldContainExactlyInAnyOrder listOf(10, 1)
    }

    @Test
    fun `samme person i to bolker slås sammen, og et Sigrun-svar med inntekt slår et uten, som slår et feilet oppslag, i begge rekkefølger`() {
        stubBolk(
            "00000000001",
            "[" + listOf(
                rad(7, gjeldende = false, sigrun = "false"),
                rad(8, gjeldende = true, sigrun = "null"),
                rad(9, gjeldende = false, sigrun = "true"),
                rad(10, gjeldende = false, sigrun = "false"),
            ).joinToString() + "]",
        )
        stubBolk(
            "00000000011",
            "[" + listOf(
                rad(7, gjeldende = true, sigrun = "true"),
                rad(8, gjeldende = false, sigrun = "false"),
                rad(9, gjeldende = true, sigrun = "false"),
                rad(10, gjeldende = true, sigrun = "null"),
            ).joinToString() + "]",
        )
        val identer = (1..11).map { IdentForOppslag("%011d".format(it), gjeldende = it == 11) }

        val rader = skattehendelserClient.slåOppPersoner(2025, identer)

        rader.associate { it.personId to (it.registrertPaaGjeldendeIdent to it.sigrunHarInntektForAaret) } shouldBe mapOf(
            7L to (true to true),
            8L to (true to false),
            9L to (true to true),
            10L to (true to false),
        )
    }

    private fun stubBolk(ident: String, svar: String) {
        wireMockServer.stubFor(
            WireMock.post(WireMock.urlEqualTo("/api/admin/skattepliktige/personoppslag"))
                .withRequestBody(WireMock.matchingJsonPath("$.identer[?(@.ident == '$ident')]"))
                .willReturn(
                    WireMock.aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody(svar)
                )
        )
    }

    private fun rad(personId: Long, gjeldende: Boolean, sigrun: String) =
        """{"personId": $personId, "registrertPaaGjeldendeIdent": $gjeldende, "sigrunHarInntektForAaret": $sigrun,
           "perioder": [], "inntektsaarMedInntekt": [], "inntektsaarSlettet": []}"""

    @Test
    fun `toString på forespørselen viser aldri identen`() {
        val forespørsel = PersonoppslagForespørsel(2025, listOf(IdentForOppslag(GJELDENDE, gjeldende = true)))

        forespørsel.toString() shouldNotContain GJELDENDE
        forespørsel.identer.single().toString() shouldNotContain GJELDENDE
    }

    companion object {
        private const val GJELDENDE = "12345678901"
        private const val UTGÅTT = "41234567890"
    }
}
