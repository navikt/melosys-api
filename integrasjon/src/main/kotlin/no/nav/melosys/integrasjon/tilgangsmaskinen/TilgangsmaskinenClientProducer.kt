package no.nav.melosys.integrasjon.tilgangsmaskinen

import no.nav.melosys.integrasjon.felles.GenericAuthFilterFactory
import no.nav.melosys.integrasjon.felles.errorFilter
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.web.reactive.function.client.WebClient

/**
 * Configuration for Tilgangsmaskinen Client og Producer
 */
@Configuration
class TilgangsmaskinenClientProducer(
    @Value("\${tilgangsmaskinen.url}") private val url: String,
    private val genericAuthFilterFactory: GenericAuthFilterFactory
) {

    @Bean
    fun tilgangsmaskineClient(
        webClientBuilder: WebClient.Builder,
    ): TilgangsmaskinenClient {
        return TilgangsmaskinenClient(
            webClientBuilder
                .baseUrl(url)
                .filter(genericAuthFilterFactory.getAzureFilter(CLIENT_NAME))
                .filter(errorFilter("Kall mot Tilgangsmaskinen feilet"))
                .defaultHeaders(this::defaultHeaders)
                .build()
        )
    }

    /**
     * Innsynsuttrekket ligger under `/admin/`, der de andre klientene bruker systemtoken. Tilgangen skal sjekkes for
     * den som tar uttrekket, så denne klienten bruker alltid brukertokenet.
     */
    @Bean(defaultCandidate = false)
    @Qualifier(INNSYN)
    fun tilgangsmaskinenInnsynClient(
        webClientBuilder: WebClient.Builder,
    ): TilgangsmaskinenInnsynClient =
        TilgangsmaskinenInnsynClient(
            webClientBuilder
                .baseUrl(url)
                .filter(genericAuthFilterFactory.getBrukertokenFilter(CLIENT_NAME))
                .defaultHeaders(this::defaultHeaders)
                .build()
        )

    private fun defaultHeaders(httpHeaders: HttpHeaders) {
        httpHeaders.add(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
        httpHeaders.add(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
    }

    companion object {
        private const val CLIENT_NAME = "tilgangsmaskinen"
        const val INNSYN = "tilgangsmaskinenInnsyn"
    }
}
