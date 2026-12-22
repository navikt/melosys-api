package no.nav.melosys.service.avgift.aarsavregning.ikkeskattepliktig

import ch.qos.logback.classic.Level
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.mockk.every
import io.mockk.mockk
import no.nav.melosys.domain.*
import no.nav.melosys.domain.kodeverk.Sakstyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsstatus
import no.nav.melosys.service.LoggingTestUtils.withLogAppender
import no.nav.melosys.service.avgift.aarsavregning.ÅrsavregningServiceTestBase
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Hvilke kandidater fra spørringen [ÅrsavregningIkkeSkattepliktigeFinner] velger, med ekte
 * [no.nav.melosys.service.avgift.aarsavregning.ÅrsavregningService] slik at utvalget av vedtak også testes.
 */
internal class ÅrsavregningIkkeSkattepliktigeFinnerTest : ÅrsavregningServiceTestBase() {

    private val repository = mockk<ÅrsavregningIkkeSkattepliktigeRepository>()
    private lateinit var finner: ÅrsavregningIkkeSkattepliktigeFinner

    @BeforeEach
    fun lagFinner() {
        finner = ÅrsavregningIkkeSkattepliktigeFinner(repository, årsavregningService, fagsakService)
        every { repository.finnFTRLSaksnumre(FOM, TOM) } returns listOf(SAKSNUMMER)
    }

    @Test
    fun `nyeste vedtak som har kuttet perioden før året gir ikke sak, selv om et eldre vedtak dekker året`() {
        val førstegang = vedtak(id = 1, vedtaksdato = "2024-02-01") {
            medlemskapsperiode("2024-01-01", "2025-12-31")
        }
        val fagsak = førstegang.hentBehandling().fagsak
        val nyVurdering = vedtak(id = 2, vedtaksdato = "2024-09-01", sak = fagsak) {
            medlemskapsperiode("2024-01-01", "2024-06-30")
        }
        stubSak(fagsak, førstegang, nyVurdering)

        withLogAppender<ÅrsavregningIkkeSkattepliktigeFinner> { logger ->
            finner.finnSakerMedBehandlinger(FOM, TOM).shouldBeEmpty()

            logger.list.filter { it.level == Level.INFO }.map { it.formattedMessage } shouldContain
                "Sak $SAKSNUMMER velges ikke for 2025: siste vedtak med avgiftspliktige perioder (behandling 2) har ingen innvilget periode i året"
        }
    }

    @Test
    fun `nyeste vedtak med ikke-skattepliktig periode i året gir sak`() {
        val førstegang = vedtak(id = 1, vedtaksdato = "2025-02-01") {
            medlemskapsperiode("2025-01-01", "2025-12-31")
        }
        val fagsak = førstegang.hentBehandling().fagsak
        stubSak(fagsak, førstegang)

        finner.finnSakerMedBehandlinger(FOM, TOM).map { it.sak } shouldContainExactly listOf(fagsak)
    }

    private fun vedtak(
        id: Long,
        vedtaksdato: String,
        sak: Fagsak? = null,
        init: BehandlingsresultatTestFactory.Builder.() -> Unit,
    ): Behandlingsresultat {
        val tidspunkt = LocalDate.parse(vedtaksdato).atStartOfDay().toInstant(ZoneOffset.UTC)
        return lagTidligereBehandlingsresultat {
            this.id = id
            behandling {
                this.id = id
                status = Behandlingsstatus.AVSLUTTET
                if (sak != null) fagsak = sak
                else fagsak {
                    saksnummer = SAKSNUMMER
                    type = Sakstyper.FTRL
                }
            }
            registrertDato = tidspunkt
            vedtakMetadata { this.vedtaksdato = tidspunkt }
            init()
        }
    }

    private fun stubSak(fagsak: Fagsak, vararg behandlingsresultater: Behandlingsresultat) {
        every { fagsakService.hentFagsak(SAKSNUMMER) } returns fagsak
        behandlingsresultater.forEach {
            every { behandlingsresultatService.hentBehandlingsresultat(it.hentBehandling().id) } returns it
        }
    }

    companion object {
        const val SAKSNUMMER = "MEL-1"
        val FOM: LocalDate = LocalDate.of(2025, 1, 1)
        val TOM: LocalDate = LocalDate.of(2025, 12, 31)
    }
}
