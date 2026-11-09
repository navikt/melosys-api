package no.nav.melosys.itest.mock

import com.sun.net.httpserver.HttpServer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.longs.shouldBeGreaterThanOrEqual
import io.kotest.matchers.longs.shouldBeLessThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.net.URI
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.measureTimeMillis

class ReadinessWaiterTest {

    private val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
    private val kall = AtomicInteger()
    private val url get() = URI("http://localhost:${server.address.port}/actuator/health")

    private fun svar(status: (Int) -> Int, ventMs: Long = 0) {
        server.createContext("/actuator/health") { exchange ->
            val nummer = kall.incrementAndGet()
            Thread.sleep(ventMs)
            exchange.sendResponseHeaders(status(nummer), -1)
            exchange.close()
        }
        server.start()
    }

    private fun waiter(tidsgrense: Duration, requestTimeout: Duration = Duration.ofSeconds(5)) =
        ReadinessWaiter(url, tidsgrense, interval = Duration.ofMillis(10), requestTimeout = requestTimeout)

    @AfterEach
    fun stopp() = server.stop(0)

    @Test
    fun `venter til mocken svarer 200`() {
        svar({ nummer -> if (nummer < 3) 503 else 200 })

        waiter(Duration.ofSeconds(5)).awaitReady()

        kall.get() shouldBe 3
    }

    @Test
    fun `feiler etter tidsgrensen når mocken aldri blir klar`() {
        svar({ 503 })

        val tid = measureTimeMillis {
            shouldThrow<IllegalStateException> { waiter(Duration.ofMillis(300)).awaitReady() }
        }

        tid shouldBeLessThan 3_000
    }

    @Test
    fun `et health-kall som henger, stopper ikke ventingen`() {
        svar({ 200 }, ventMs = 2_000)

        val tid = measureTimeMillis {
            shouldThrow<IllegalStateException> {
                waiter(Duration.ofMillis(300), requestTimeout = Duration.ofMillis(100)).awaitReady()
            }
        }

        tid shouldBeLessThan 1_500
    }

    @Test
    fun `etter en feil feiler neste testklasse med en gang, uten å vente på nytt`() {
        svar({ 503 })
        val waiter = waiter(Duration.ofMillis(200))
        shouldThrow<IllegalStateException> { waiter.awaitReady() }
        val kallFørAndreForsøk = kall.get()

        val tid = measureTimeMillis { shouldThrow<IllegalStateException> { waiter.awaitReady() } }

        tid shouldBeLessThan 100
        kall.get() shouldBe kallFørAndreForsøk
    }

    @Test
    fun `når mocken er klar, sjekkes den ikke på nytt`() {
        svar({ 200 })
        val waiter = waiter(Duration.ofSeconds(5))

        waiter.awaitReady()
        waiter.awaitReady()

        kall.get() shouldBe 1
    }

    @Test
    fun `venter intervallet mellom hvert forsøk`() {
        svar({ nummer -> if (nummer < 3) 503 else 200 })

        val tid = measureTimeMillis {
            ReadinessWaiter(url, Duration.ofSeconds(5), interval = Duration.ofMillis(200)).awaitReady()
        }

        tid shouldBeGreaterThanOrEqual 400
    }

    @Test
    fun `tidsgrense 0 venter ikke og kaller ikke mocken`() {
        svar({ 503 })

        waiter(Duration.ZERO).awaitReady()

        kall.get() shouldBe 0
    }
}
