package no.nav.melosys.tjenester.gui.unntakshandtering

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.string.shouldNotContain
import io.mockk.mockk
import io.mockk.verify
import no.nav.melosys.service.innsyn.InnsynController
import no.nav.melosys.service.innsyn.InnsynService
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

class InnsynUlesbarForespørselTest {

    private val innsynService = mockk<InnsynService>()
    private val mockMvc = MockMvcBuilders.standaloneSetup(InnsynController(innsynService))
        .setControllerAdvice(ExceptionMapper())
        .build()

    @Test
    fun `ulesbar body gir 400 uten at fødselsnummeret står i svaret eller loggen`() {
        val loggede = medLoggfanger {
            val svar = mockMvc.perform(
                post("/admin/innsyn/person")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"ident": fnr$FNR, "referanse": "X"}""")
            ).andExpect(status().isBadRequest).andReturn().response.contentAsString

            svar shouldNotContain FNR
        }

        loggede.shouldNotBeEmpty()
        loggede.forEach { hendelse ->
            hendelse.formattedMessage shouldNotContain FNR
            generateSequence(hendelse.throwableProxy) { it.cause }.forEach { it.message.orEmpty() shouldNotContain FNR }
        }
        verify(exactly = 0) { innsynService.hentUttrekk(any()) }
    }

    private fun medLoggfanger(blokk: () -> Unit): List<ILoggingEvent> {
        val rot = LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME) as Logger
        val fanger = ListAppender<ILoggingEvent>().apply { start() }
        rot.addAppender(fanger)
        try {
            blokk()
        } finally {
            rot.detachAppender(fanger)
        }
        return fanger.list
    }

    companion object {
        private const val FNR = "15858540043"
    }
}
