package no.nav.melosys.config

import io.kotest.matchers.shouldBe
import jakarta.servlet.http.HttpServlet
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.junit.jupiter.api.Test
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory
import org.springframework.boot.web.servlet.ServletContextInitializer
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

class TomcatConfigTest {

    @Test
    fun `request med mange språk i Accept-Language avvises ikke`() {
        val mangeSpråk = listOf("nb", "nn", "no", "en", "en-US", "en-GB", "sv", "da", "de", "fr", "es", "it")
            .joinToString(",")
        val factory = TomcatServletWebServerFactory(0).apply {
            addConnectorCustomizers(TomcatConfig().maxLocaleCountCustomizer())
        }
        val webServer = factory.getWebServer(ServletContextInitializer { servletContext ->
            servletContext.addServlet("locale", LocaleServlet()).addMapping("/")
        })
        webServer.start()

        try {
            val respons = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI("http://localhost:${webServer.port}/"))
                    .header("Accept-Language", mangeSpråk)
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            )

            respons.statusCode() shouldBe 200
            respons.body() shouldBe "nb"
        } finally {
            webServer.stop()
        }
    }

    private class LocaleServlet : HttpServlet() {
        override fun doGet(request: HttpServletRequest, response: HttpServletResponse) {
            response.writer.write(request.locale.toLanguageTag())
        }
    }
}
