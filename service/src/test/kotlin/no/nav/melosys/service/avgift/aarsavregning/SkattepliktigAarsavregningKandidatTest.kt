package no.nav.melosys.service.avgift.aarsavregning

import ch.qos.logback.classic.Level
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import no.nav.melosys.domain.*
import no.nav.melosys.domain.kodeverk.Aktoersroller
import no.nav.melosys.domain.kodeverk.InnvilgelsesResultat
import no.nav.melosys.domain.kodeverk.Sakstyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsresultattyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsstatus
import no.nav.melosys.service.LoggingTestUtils.withLogAppender
import no.nav.melosys.service.avgift.TrygdeavgiftMottakerService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Hvilke saker [SkattepliktigAarsavregningOpprettelseService.finnSakerMedTrygdeavgift] velger, med ekte
 * [ÅrsavregningService] slik at utvalget av vedtak også testes.
 */
internal class SkattepliktigAarsavregningKandidatTest : ÅrsavregningServiceTestBase() {

    private val trygdeavgiftMottakerService = mockk<TrygdeavgiftMottakerService>()
    private lateinit var opprettelseService: SkattepliktigAarsavregningOpprettelseService

    @BeforeEach
    fun lagOpprettelseService() {
        opprettelseService = SkattepliktigAarsavregningOpprettelseService(
            mockk(),
            fagsakService,
            mockk(),
            behandlingsresultatService,
            årsavregningService,
            trygdeavgiftMottakerService,
        )
        every { trygdeavgiftMottakerService.skalBetalesTilNav(any()) } returns true
    }

    @Test
    fun `delvis opphør som avslutter perioden før året gir ikke kandidat for året, men for året før`() {
        val førstegang = vedtak(id = 1, vedtaksdato = "2024-08-16") {
            medlemskapsperiode("2024-03-14", "2025-03-14")
        }
        val fagsak = førstegang.hentBehandling().fagsak
        val delvisOpphør = vedtak(id = 2, vedtaksdato = "2025-06-19", sak = fagsak) {
            type = Behandlingsresultattyper.DELVIS_OPPHØRT
            medlemskapsperiode("2024-03-14", "2024-12-31")
            medlemskapsperiode("2025-01-01", "2025-03-14", InnvilgelsesResultat.OPPHØRT, medTrygdeavgift = false)
        }
        stubSak(fagsak, førstegang, delvisOpphør)

        withLogAppender<SkattepliktigAarsavregningOpprettelseService> { logger ->
            opprettelseService.finnSakerMedTrygdeavgift(AKTØR_ID, 2025).shouldBeEmpty()

            logger.list.filter { it.level == Level.INFO }.map { it.formattedMessage } shouldContain
                "Sak $SAKSNUMMER velges ikke for 2025: siste vedtak med avgiftspliktige perioder (behandling 2) har ingen innvilget periode i året"
        }
        opprettelseService.finnSakerMedTrygdeavgift(AKTØR_ID, 2024) shouldContainExactly listOf(fagsak)
    }

    @Test
    fun `ny vurdering som forkorter perioden ut av året gir ikke kandidat for året`() {
        val førstegang = vedtak(id = 1, vedtaksdato = "2024-02-01") {
            medlemskapsperiode("2024-01-01", "2025-12-31")
        }
        val fagsak = førstegang.hentBehandling().fagsak
        val nyVurdering = vedtak(id = 2, vedtaksdato = "2024-09-01", sak = fagsak) {
            medlemskapsperiode("2024-01-01", "2024-06-30")
        }
        stubSak(fagsak, førstegang, nyVurdering)

        opprettelseService.finnSakerMedTrygdeavgift(AKTØR_ID, 2025).shouldBeEmpty()
    }

    @Test
    fun `vurderingen alene, som sakssjekken bruker, logger ikke at saken ikke velges`() {
        val førstegang = vedtak(id = 1, vedtaksdato = "2024-02-01") {
            medlemskapsperiode("2024-01-01", "2025-12-31")
        }
        val fagsak = førstegang.hentBehandling().fagsak
        val nyVurdering = vedtak(id = 2, vedtaksdato = "2024-09-01", sak = fagsak) {
            medlemskapsperiode("2024-01-01", "2024-06-30")
        }
        stubSak(fagsak, førstegang, nyVurdering)

        withLogAppender<SkattepliktigAarsavregningOpprettelseService> { logger ->
            opprettelseService.vurderSkalBetalesTilNav(fagsak, 2025).grunn shouldBe SkalBetalesTilNavGrunn.SISTE_VEDTAK_DEKKER_IKKE_AARET

            logger.list.map { it.formattedMessage }.filter { "velges ikke" in it }.shouldBeEmpty()
        }
    }

    @Test
    fun `sak med innvilget periode og avgift til Nav i året blir valgt`() {
        val førstegang = vedtak(id = 1, vedtaksdato = "2025-02-01") {
            medlemskapsperiode("2025-01-01", "2025-12-31")
        }
        val fagsak = førstegang.hentBehandling().fagsak
        stubSak(fagsak, førstegang)

        opprettelseService.finnSakerMedTrygdeavgift(AKTØR_ID, 2025) shouldContainExactly listOf(fagsak)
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
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns listOf(fagsak)
        every { fagsakService.hentFagsak(SAKSNUMMER) } returns fagsak
        behandlingsresultater.forEach {
            every { behandlingsresultatService.hentBehandlingsresultat(it.hentBehandling().id) } returns it
        }
    }

    companion object {
        const val SAKSNUMMER = "MEL-1"
        const val AKTØR_ID = "1234567890123"
    }
}
