package no.nav.melosys.itest

import io.kotest.matchers.shouldBe
import jakarta.servlet.http.HttpServlet
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.ImportAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.boot.tomcat.autoconfigure.servlet.TomcatServletWebServerAutoConfiguration
import org.springframework.boot.web.servlet.ServletRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

@SpringBootTest(classes = [TomcatIT.Konfig::class], webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TomcatIT {

    @LocalServerPort
    private var port = 0

    @Test
    fun `request med mange språk i Accept-Language avvises ikke`() {
        val mangeSpråk = listOf("nb", "nn", "no", "en", "en-US", "en-GB", "sv", "da", "de", "fr", "es", "it")
            .joinToString(",")

        val respons = HttpClient.newHttpClient().send(
            HttpRequest.newBuilder(URI("http://localhost:$port/"))
                .header("Accept-Language", mangeSpråk)
                .build(),
            HttpResponse.BodyHandlers.ofString()
        )

        respons.statusCode() shouldBe 200
        respons.body() shouldBe "nb"
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration(TomcatServletWebServerAutoConfiguration::class)
    class Konfig {
        @Bean
        fun localeServlet(): ServletRegistrationBean<*> = ServletRegistrationBean(LocaleServlet(), "/")
    }

    private class LocaleServlet : HttpServlet() {
        override fun doGet(request: HttpServletRequest, response: HttpServletResponse) {
            response.writer.write(request.locale.toLanguageTag())
        }
    }
}
