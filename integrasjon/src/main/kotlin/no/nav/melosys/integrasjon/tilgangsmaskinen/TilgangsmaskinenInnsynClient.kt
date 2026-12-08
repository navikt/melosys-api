package no.nav.melosys.integrasjon.tilgangsmaskinen

import mu.KotlinLogging
import org.springframework.http.HttpStatus
import org.springframework.web.reactive.function.client.WebClient
import java.time.Duration

private val log = KotlinLogging.logger {}

/**
 * Tilgangssjekk for innsynsuttrekket. Et avslag fra Tilgangsmaskinen har fødselsnummeret i svaret, så klienten leser
 * aldri svarteksten, og feilene har bare statuskoden.
 */
class TilgangsmaskinenInnsynClient(private val webClient: WebClient) {

    fun harTilgangEtterKjerneregler(fnr: String): Boolean {
        val status = try {
            webClient.post()
                .uri("/api/v1/kjerne")
                .bodyValue(fnr)
                .exchangeToMono { respons -> respons.releaseBody().thenReturn(respons.statusCode()) }
                .block(TIDSGRENSE)
        } catch (e: Exception) {
            log.error { "Kall mot Tilgangsmaskinen feilet: ${e.javaClass.simpleName}" }
            throw TilgangsmaskinenException("Kall mot Tilgangsmaskinen feilet: ${e.javaClass.simpleName}")
        } ?: throw TilgangsmaskinenException("Tilgangsmaskinen ga ikke svar")

        return when {
            status.is2xxSuccessful -> true
            status.value() == HttpStatus.FORBIDDEN.value() -> false
            else -> {
                log.error { "Tilgangsmaskinen svarte med status ${status.value()}" }
                throw TilgangsmaskinenException("Tilgangsmaskinen svarte med status ${status.value()}")
            }
        }
    }

    companion object {
        private val TIDSGRENSE = Duration.ofSeconds(10)
    }
}
