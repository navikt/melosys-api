package no.nav.melosys.itest.mock

import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Venter på at en tjeneste utenfor Testcontainers svarer 200 på health-kallet. I CI startes mocken
 * samtidig med kompileringen og er ikke alltid klar når den første testklassen starter.
 *
 * Resultatet huskes: er tjenesten klar, sjekkes den ikke på nytt, og har ventingen gått ut, feiler
 * neste testklasse med en gang i stedet for å vente hele tidsgrensen igjen. Tidsgrense 0 venter ikke.
 */
class ReadinessWaiter(
    private val healthUrl: URI,
    private val timeout: Duration,
    private val interval: Duration = Duration.ofSeconds(2),
    private val requestTimeout: Duration = Duration.ofSeconds(5),
) {
    private val client = HttpClient.newBuilder().connectTimeout(requestTimeout).build()
    private var ready: Boolean? = null

    @Synchronized
    fun awaitReady() {
        when (ready) {
            true -> return
            false -> error("$healthUrl svarte ikke 200 innen $timeout tidligere i kjøringen")
            null -> Unit
        }
        if (timeout.isZero) {
            ready = true
            return
        }
        val deadline = System.nanoTime() + timeout.toNanos()
        while (!respondsOk()) {
            if (System.nanoTime() >= deadline) {
                ready = false
                error("$healthUrl svarte ikke 200 innen $timeout")
            }
            Thread.sleep(interval.toMillis())
        }
        ready = true
    }

    private fun respondsOk(): Boolean =
        try {
            val request = HttpRequest.newBuilder(healthUrl).timeout(requestTimeout).GET().build()
            client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 200
        } catch (e: IOException) {
            false
        }
}
