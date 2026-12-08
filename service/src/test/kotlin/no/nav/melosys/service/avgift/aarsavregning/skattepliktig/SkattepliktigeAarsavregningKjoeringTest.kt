package no.nav.melosys.service.avgift.aarsavregning.skattepliktig

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import no.nav.melosys.domain.Behandling
import no.nav.melosys.domain.Behandlingsresultat
import no.nav.melosys.domain.Fagsak
import no.nav.melosys.domain.FagsakTestFactory
import no.nav.melosys.domain.behandling
import no.nav.melosys.domain.forTest
import no.nav.melosys.domain.medlemskapsperiodeForTest
import no.nav.melosys.domain.kodeverk.Aktoersroller
import no.nav.melosys.domain.kodeverk.Saksstatuser
import no.nav.melosys.domain.kodeverk.Sakstemaer
import no.nav.melosys.domain.kodeverk.Sakstyper
import no.nav.melosys.domain.kodeverk.Trygdeavgiftmottaker
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsaarsaktyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsstatus
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstyper
import no.nav.melosys.domain.årsavregning
import no.nav.melosys.integrasjon.skattehendelser.SkattehendelserClient
import no.nav.melosys.integrasjon.skattehendelser.Skattepliktig
import no.nav.melosys.integrasjon.skattehendelser.SkattepliktigeRespons
import no.nav.melosys.integrasjon.skattehendelser.ÅrFilter
import no.nav.melosys.saksflytapi.ProsessinstansService
import no.nav.melosys.service.JobMonitor
import no.nav.melosys.service.LoggingTestUtils.withLogAppender
import no.nav.melosys.service.avgift.TrygdeavgiftMottakerService
import no.nav.melosys.service.avgift.aarsavregning.GjeldendeBehandlingsresultaterForÅrsavregning
import no.nav.melosys.service.avgift.aarsavregning.SkattepliktigAarsavregningOpprettelseService
import no.nav.melosys.service.avgift.aarsavregning.ÅrsavregningService
import no.nav.melosys.service.behandling.BehandlingService
import no.nav.melosys.service.behandling.BehandlingsresultatService
import no.nav.melosys.service.sak.FagsakService
import no.nav.melosys.sikkerhet.context.ThreadLocalAccessInfo
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Dekker kjøringsverktøyets eget lag: rapporten, taket, dedupliseringen og at løkka går videre
 * etter en feilet sak. [SkattepliktigAarsavregningOpprettelseService] bygges ekte, så testene også
 * viser hva verktøyet får ut av den.
 */
class SkattepliktigeAarsavregningKjoeringTest {

    private val prosessinstansService = mockk<ProsessinstansService>()
    private val behandlingService = mockk<BehandlingService>()
    private val fagsakService = mockk<FagsakService>()
    private val årsavregningService = mockk<ÅrsavregningService>()
    private val trygdeavgiftMottakerService = mockk<TrygdeavgiftMottakerService>()
    private val behandlingsresultatService = mockk<BehandlingsresultatService>()
    private val utfoerer = mockk<SkattepliktigeAarsavregningUtfoerer>()
    private val skattehendelserClient = mockk<SkattehendelserClient>()

    private val opprettelseService = SkattepliktigAarsavregningOpprettelseService(
        prosessinstansService,
        fagsakService,
        behandlingService,
        behandlingsresultatService,
        årsavregningService,
        trygdeavgiftMottakerService,
    )

    private val service = SkattepliktigeAarsavregningKjoering(
        opprettelseService,
        årsavregningService,
        trygdeavgiftMottakerService,
        utfoerer,
        skattehendelserClient,
    )

    @Test
    fun `skarp opprettelse ber om innhentingsbrev, som Kafka-flyten`() {
        every { prosessinstansService.opprettArsavregningsBehandlingProsessflyt(any(), any(), any(), any()) } returns UUID.randomUUID()

        ekteUtfoerer().opprettProsessinstans("MEL-1", "2023")

        verify {
            prosessinstansService.opprettArsavregningsBehandlingProsessflyt(
                "MEL-1",
                "2023",
                Behandlingsaarsaktyper.MELDING_FRA_SKATT,
                true,
            )
        }
    }

    @Test
    fun `skarp-utføreren sender statusen den fikk videre til re-lesingen`() {
        val behandling = Behandling.forTest { status = Behandlingsstatus.IVERKSETTER_VEDTAK }
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandling

        val bump = ekteUtfoerer().settStatusVurderDokument(BEHANDLING_ID, Behandlingsstatus.VURDER_DOKUMENT)

        bump.oppdatert shouldBe false
        bump.faktiskStatus shouldBe Behandlingsstatus.IVERKSETTER_VEDTAK
        verify(exactly = 0) { behandlingService.lagre(any()) }
    }

    @Test
    fun `en feilet sak stopper ikke resten av kjøringen`() {
        val fagsakSomFeiler = lagFagsak("MEL-1")
        val fagsakSomGaarBra = lagFagsak("MEL-2")
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns
            listOf(fagsakSomFeiler, fagsakSomGaarBra)

        val behandlingsresultat = Behandlingsresultat.forTest { }
        every { årsavregningService.hentGjeldendeBehandlingsresultaterForÅrsavregning(any(), GJELDER_ÅR) } returns
            GjeldendeBehandlingsresultaterForÅrsavregning(
                nyesteVedtakSomDekkerÅret,
                sisteBehandlingsresultatMedAvgift = behandlingsresultat,
                sisteÅrsavregning = behandlingsresultat,
            )
        every { trygdeavgiftMottakerService.skalBetalesTilNav(behandlingsresultat) } returns true
        every { trygdeavgiftMottakerService.getTrygdeavgiftMottaker(behandlingsresultat) } returns
            Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV

        every { utfoerer.opprettProsessinstans("MEL-1", "2023") } throws RuntimeException("oppslag feilet")
        every { utfoerer.opprettProsessinstans("MEL-2", "2023") } returns UUID.randomUUID()

        service.prosesserSkattehendelser(
            listOf(SkattehendelseItem(gjelderPeriode = "2023", identifikator = AKTØR_ID)),
            skarp = true,
        )

        verify { utfoerer.opprettProsessinstans("MEL-2", "2023") }
        with(service.status()) {
            this["antallSakerFunnet"] shouldBe 2
            this["antallOpprettet"] shouldBe 1
            this["antallSkarpFeilet"] shouldBe 1
        }
        service.resultater.size shouldBe 2
    }

    @Test
    fun `hoppet over statusoppdatering rapporteres som hoppet over, ikke som feil`() {
        // Driver status-grenen i løkka: uten dette har hele grenen null dekning, og en hardkodet
        // forventetStatus i kallet ville passert alle testene.
        val fagsak = lagFagsakMedÅrsavregning(Behandlingsstatus.AVVENT_DOK_PART)
        val årsavregningBehandling = fagsak.behandlinger.first()
        val behandlingsresultat = Behandlingsresultat.forTest {
            this.behandling { id = årsavregningBehandling.id }
            årsavregning { aar = GJELDER_ÅR }
        }

        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns listOf(fagsak)
        every { behandlingsresultatService.hentBehandlingsresultat(årsavregningBehandling.id) } returns behandlingsresultat
        stubTrygdeavgift(behandlingsresultat)
        every { utfoerer.settStatusVurderDokument(any(), any()) } returns
            SkattepliktigAarsavregningOpprettelseService.StatusBumpResultat(
                oppdatert = false,
                faktiskStatus = Behandlingsstatus.IVERKSETTER_VEDTAK,
            )

        service.prosesserSkattehendelser(
            listOf(SkattehendelseItem(gjelderPeriode = "2023", identifikator = AKTØR_ID)),
            skarp = true,
        )

        verify {
            utfoerer.settStatusVurderDokument(årsavregningBehandling.id, Behandlingsstatus.AVVENT_DOK_PART)
        }
        with(service.resultater.single()) {
            statusOppdatert shouldBe false
            hoppetOverAarsak shouldNotBe null
            feilmelding shouldBe null
        }
        with(service.status()) {
            this["antallStatusHoppetOver"] shouldBe 1
            this["antallStatusOppdatert"] shouldBe 0
            this["antallSkarpFeilet"] shouldBe 0
        }
    }

    @Test
    fun `flere aktive årsavregninger stopper saken i stedet for å endre en vilkårlig`() {
        val fagsak = Fagsak.forTest {
            saksnummer = "MEL-1"
            type = Sakstyper.EU_EOS
            tema = Sakstemaer.MEDLEMSKAP_LOVVALG
            status(Saksstatuser.OPPRETTET)
            behandling {
                id = 1
                type = Behandlingstyper.ÅRSAVREGNING
                status = Behandlingsstatus.AVVENT_DOK_PART
            }
            behandling {
                id = 2
                type = Behandlingstyper.ÅRSAVREGNING
                status = Behandlingsstatus.UNDER_BEHANDLING
            }
        }
        val behandlingsresultat = Behandlingsresultat.forTest { årsavregning { aar = GJELDER_ÅR } }

        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns listOf(fagsak)
        every { behandlingsresultatService.hentBehandlingsresultat(any()) } returns behandlingsresultat
        every { årsavregningService.hentGjeldendeBehandlingsresultaterForÅrsavregning(any(), GJELDER_ÅR) } returns
            GjeldendeBehandlingsresultaterForÅrsavregning(
                nyesteVedtakSomDekkerÅret,
                sisteBehandlingsresultatMedAvgift = behandlingsresultat,
                sisteÅrsavregning = behandlingsresultat,
            )
        every { trygdeavgiftMottakerService.skalBetalesTilNav(behandlingsresultat) } returns true

        service.prosesserSkattehendelser(
            listOf(SkattehendelseItem(gjelderPeriode = "2023", identifikator = AKTØR_ID)),
            skarp = true,
        )

        verify(exactly = 0) { utfoerer.settStatusVurderDokument(any(), any()) }
        verify(exactly = 0) { utfoerer.opprettProsessinstans(any(), any()) }
        service.resultater.single().feilmelding shouldNotBe null
        service.status()["antallSakerFeilet"] shouldBe 1
    }

    /** maksAntall er nullbar, og løkka håndhever taket kun når den ikke er null. */
    @Test
    fun `ekte kjøring uten maksAntall avvises uten å starte jobben`() {
        val kjoering = mockk<SkattepliktigeAarsavregningKjoering>(relaxed = true)
        val controller = SkattepliktigeAarsavregningKjoeringController(kjoering, mockk())

        val utenTak = controller.run(
            SkattehendelseRunRequest(
                skattehendelser = listOf(SkattehendelseItem("2024", AKTØR_ID)),
                skarp = true,
            )
        )
        val nullTak = controller.run(
            SkattehendelseRunRequest(
                skattehendelser = listOf(SkattehendelseItem("2024", AKTØR_ID)),
                skarp = true,
                maksAntall = 0,
            )
        )

        utenTak.statusCode shouldBe HttpStatus.BAD_REQUEST
        nullTak.statusCode shouldBe HttpStatus.BAD_REQUEST
        verify(exactly = 0) { kjoering.prosesserSkattehendelserAsynkront(any(), any(), any(), any()) }
    }

    /**
     * Uten avvisningen submitteres en ny task som kan bli liggende i kø og kjøre hele lista skarpt
     * om igjen når den første er ferdig.
     */
    @Test
    fun `kjøring som startes mens en annen pågår avvises med 409`() {
        val kjoering = mockk<SkattepliktigeAarsavregningKjoering>(relaxed = true)
        every { kjoering.status() } returns mapOf("isRunning" to true)
        val controller = SkattepliktigeAarsavregningKjoeringController(kjoering, mockk())

        val svar = controller.run(
            SkattehendelseRunRequest(listOf(SkattehendelseItem("2024", AKTØR_ID)), skarp = true, maksAntall = 1)
        )

        svar.statusCode shouldBe HttpStatus.CONFLICT
        verify(exactly = 0) { kjoering.prosesserSkattehendelserAsynkront(any(), any(), any(), any()) }
    }

    @Test
    fun `simulering uten maksAntall slipper gjennom, og ekte kjøring med tak starter jobben`() {
        val kjoering = mockk<SkattepliktigeAarsavregningKjoering>(relaxed = true)
        val controller = SkattepliktigeAarsavregningKjoeringController(kjoering, mockk())
        val hendelser = listOf(SkattehendelseItem("2024", AKTØR_ID))

        controller.run(SkattehendelseRunRequest(hendelser, skarp = false)).statusCode shouldBe HttpStatus.OK
        controller.run(SkattehendelseRunRequest(hendelser, skarp = true, maksAntall = 1)).statusCode shouldBe HttpStatus.OK

        verify(exactly = 1) { kjoering.prosesserSkattehendelserAsynkront(hendelser, false, null, true) }
        verify(exactly = 1) { kjoering.prosesserSkattehendelserAsynkront(hendelser, true, 1, true) }
    }

    @Test
    fun `gjelderAar starter kjøringen med hendelser fra melosys-skattehendelser`() {
        val kjoering = mockk<SkattepliktigeAarsavregningKjoering>(relaxed = true)
        val controller = SkattepliktigeAarsavregningKjoeringController(kjoering, mockk())
        val publisertEtter = LocalDateTime.of(2026, 9, 8, 0, 0)

        val svar = controller.run(
            SkattehendelseRunRequest(
                gjelderAar = 2025,
                aarFilter = ÅrFilter.INNTEKTSAAR,
                publisertEtter = publisertEtter,
                skarp = true,
                maksAntall = 2,
                hoppOverSakerMedAarsavregning = true,
                personIder = listOf(3, 4),
            )
        )

        svar.statusCode shouldBe HttpStatus.OK
        verify(exactly = 1) {
            kjoering.prosesserSkattepliktigeFraSkattehendelserAsynkront(2025, ÅrFilter.INNTEKTSAAR, publisertEtter, true, 2, true, setOf(3L, 4L))
        }
        verify(exactly = 0) { kjoering.prosesserSkattehendelserAsynkront(any(), any(), any(), any()) }
        // Svaret viser hva kjøringen ble startet med, så filtrene må være med.
        with(svar.body!!) {
            this["aarFilter"] shouldBe ÅrFilter.INNTEKTSAAR
            this["publisertEtter"] shouldBe publisertEtter
        }
    }

    /** Svaret skal ikke bekrefte et filter som ikke ble brukt: da ville den som kjører trodd lista var avgrenset. */
    @Test
    fun `liste med publisertEtter avvises, og svaret viser ikke aarFilter for en liste`() {
        val kjoering = mockk<SkattepliktigeAarsavregningKjoering>(relaxed = true)
        val controller = SkattepliktigeAarsavregningKjoeringController(kjoering, mockk())
        val hendelser = listOf(SkattehendelseItem("2025", AKTØR_ID))

        controller.run(
            SkattehendelseRunRequest(skattehendelser = hendelser, publisertEtter = LocalDateTime.of(2026, 9, 8, 0, 0))
        ).statusCode shouldBe HttpStatus.BAD_REQUEST
        val svar = controller.run(SkattehendelseRunRequest(skattehendelser = hendelser, aarFilter = ÅrFilter.INNTEKTSAAR))

        svar.statusCode shouldBe HttpStatus.OK
        verify(exactly = 1) { kjoering.prosesserSkattehendelserAsynkront(hendelser, false, null, true) }
        svar.body!!["aarFilter"] shouldBe null
        svar.body!!["publisertEtter"] shouldBe null
    }

    @Test
    fun `run avvises når både liste og gjelderAar mangler eller begge er sendt`() {
        val kjoering = mockk<SkattepliktigeAarsavregningKjoering>(relaxed = true)
        val controller = SkattepliktigeAarsavregningKjoeringController(kjoering, mockk())

        controller.run(SkattehendelseRunRequest()).statusCode shouldBe HttpStatus.BAD_REQUEST
        controller.run(
            SkattehendelseRunRequest(skattehendelser = listOf(SkattehendelseItem("2025", AKTØR_ID)), gjelderAar = 2025)
        ).statusCode shouldBe HttpStatus.BAD_REQUEST

        verify(exactly = 0) { kjoering.prosesserSkattehendelserAsynkront(any(), any(), any(), any()) }
        verify(exactly = 0) { kjoering.prosesserSkattepliktigeFraSkattehendelserAsynkront(any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `ekte kjøring med gjelderAar avvises når hoppOverSakerMedAarsavregning er slått av, simulering slipper gjennom`() {
        val kjoering = mockk<SkattepliktigeAarsavregningKjoering>(relaxed = true)
        val controller = SkattepliktigeAarsavregningKjoeringController(kjoering, mockk())

        controller.run(
            SkattehendelseRunRequest(
                gjelderAar = 2025,
                skarp = true,
                maksAntall = 10,
                hoppOverSakerMedAarsavregning = false,
                personIder = listOf(7),
            )
        ).statusCode shouldBe HttpStatus.BAD_REQUEST
        controller.run(
            SkattehendelseRunRequest(
                gjelderAar = 2025,
                publisertEtter = LocalDateTime.of(2026, 9, 8, 0, 0),
                skarp = true,
                maksAntall = 10,
                hoppOverSakerMedAarsavregning = false,
                personIder = listOf(7),
            )
        ).statusCode shouldBe HttpStatus.BAD_REQUEST
        controller.run(SkattehendelseRunRequest(gjelderAar = 2025, hoppOverSakerMedAarsavregning = false))
            .statusCode shouldBe HttpStatus.OK

        verify(exactly = 1) {
            kjoering.prosesserSkattepliktigeFraSkattehendelserAsynkront(2025, ÅrFilter.FOM_AAR, null, false, null, false)
        }
    }

    /** personId i rapporten skal komme fra melosys-skattehendelser, ikke fra en håndskrevet liste. */
    @Test
    fun `manuell liste på run ignorerer personId`() {
        val request = jacksonObjectMapper().readValue(
            """{"skattehendelser": [{"gjelderPeriode": "2025", "identifikator": "$AKTØR_ID", "personId": 5}]}""",
            SkattehendelseRunRequest::class.java,
        )

        request.skattehendelser.single().personId shouldBe null
    }

    @Test
    fun `ekte kjøring med gjelderAar krever personIder, og personIder krever gjelderAar og minst én id`() {
        val kjoering = mockk<SkattepliktigeAarsavregningKjoering>(relaxed = true)
        val controller = SkattepliktigeAarsavregningKjoeringController(kjoering, mockk())

        controller.run(SkattehendelseRunRequest(gjelderAar = 2025, skarp = true, maksAntall = 10))
            .statusCode shouldBe HttpStatus.BAD_REQUEST
        controller.run(SkattehendelseRunRequest(gjelderAar = 2025, personIder = emptyList()))
            .statusCode shouldBe HttpStatus.BAD_REQUEST
        controller.run(SkattehendelseRunRequest(listOf(SkattehendelseItem("2025", AKTØR_ID)), personIder = listOf(7)))
            .statusCode shouldBe HttpStatus.BAD_REQUEST
        verify(exactly = 0) { kjoering.prosesserSkattehendelserAsynkront(any(), any(), any(), any()) }
        verify(exactly = 0) { kjoering.prosesserSkattepliktigeFraSkattehendelserAsynkront(any(), any(), any(), any(), any(), any(), any()) }

        controller.run(SkattehendelseRunRequest(gjelderAar = 2025)).statusCode shouldBe HttpStatus.OK
        verify(exactly = 1) {
            kjoering.prosesserSkattepliktigeFraSkattehendelserAsynkront(2025, ÅrFilter.FOM_AAR, null, false, null, true, null)
        }
    }

    @Test
    fun `ekte kjøring med gjelderAar bruker standardverdiene og slipper gjennom uten publisertEtter`() {
        val kjoering = mockk<SkattepliktigeAarsavregningKjoering>(relaxed = true)
        val controller = SkattepliktigeAarsavregningKjoeringController(kjoering, mockk())

        val svar = controller.run(SkattehendelseRunRequest(gjelderAar = 2025, skarp = true, maksAntall = 10, personIder = listOf(7)))

        svar.statusCode shouldBe HttpStatus.OK
        verify(exactly = 1) {
            kjoering.prosesserSkattepliktigeFraSkattehendelserAsynkront(2025, ÅrFilter.FOM_AAR, null, true, 10, true, setOf(7L))
        }
        svar.body!!["aarFilter"] shouldBe ÅrFilter.FOM_AAR
    }

    @ParameterizedTest
    @EnumSource(value = Behandlingsstatus::class, names = ["AVSLUTTET", "OPPRETTET", "AVVENT_DOK_PART"])
    fun `hoppOverSakerMedAarsavregning hopper over sak med årsavregning for året uansett status`(status: Behandlingsstatus) {
        val fagsak = lagFagsakMedÅrsavregning(status, BEHANDLING_ID)
        val behandlingsresultat = Behandlingsresultat.forTest { årsavregning { aar = GJELDER_ÅR } }
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns listOf(fagsak)
        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        stubTrygdeavgift(behandlingsresultat)

        service.prosesserSkattehendelser(
            listOf(SkattehendelseItem(gjelderPeriode = GJELDER_ÅR.toString(), identifikator = AKTØR_ID, personId = 7)),
            skarp = true,
            maksAntall = 5,
            hoppOverSakerMedÅrsavregning = true,
        )

        verify(exactly = 0) { utfoerer.opprettProsessinstans(any(), any()) }
        verify(exactly = 0) { utfoerer.settStatusVurderDokument(any(), any()) }
        with(service.status()) {
            this["antallSakerHoppetOverPgaAarsavregning"] shouldBe 1
            this["antallSakerFunnet"] shouldBe 1
            summerSakstellere() shouldBe this["antallSakerFunnet"]
        }
        service.resultater.single().hoppetOverAarsak shouldBe "har årsavregning for $GJELDER_ÅR"
        service.resultater.single().personId shouldBe 7
    }

    /** Hvis sakene som hoppes over talte mot taket, ville en ny kjøring bruke opp taket på saker som forrige kjøring allerede har tatt. */
    @Test
    fun `sak som hoppes over for årsavregning bruker ikke av maksAntall`() {
        val sakMedÅrsavregning = lagFagsakMedÅrsavregning(Behandlingsstatus.AVSLUTTET, BEHANDLING_ID)
        val nySak = lagFagsak("MEL-2")
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns listOf(sakMedÅrsavregning, nySak)
        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns
            Behandlingsresultat.forTest { årsavregning { aar = GJELDER_ÅR } }
        stubTrygdeavgift(Behandlingsresultat.forTest { })
        every { utfoerer.opprettProsessinstans("MEL-2", GJELDER_ÅR.toString()) } returns UUID.randomUUID()

        service.prosesserSkattehendelser(
            listOf(SkattehendelseItem(GJELDER_ÅR.toString(), AKTØR_ID)),
            skarp = true,
            maksAntall = 1,
            hoppOverSakerMedÅrsavregning = true,
        )

        verify(exactly = 1) { utfoerer.opprettProsessinstans("MEL-2", GJELDER_ÅR.toString()) }
        with(service.status()) {
            this["antallSakerHoppetOverPgaAarsavregning"] shouldBe 1
            this["antallSakerHoppetOverPgaTak"] shouldBe 0
        }
    }

    /** En person som har byttet fra dnr til fnr, kan ha to identer i uttrekket, og begge gir samme sak. */
    @Test
    fun `to identer som gir samme sak oppretter bare én årsavregning`() {
        val fagsak = lagFagsak("MEL-1")
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, "ident-1") } returns listOf(fagsak)
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, "ident-2") } returns listOf(fagsak)
        stubTrygdeavgift(Behandlingsresultat.forTest { })
        every { utfoerer.opprettProsessinstans("MEL-1", GJELDER_ÅR.toString()) } returns UUID.randomUUID()

        withLogAppender<SkattepliktigeAarsavregningKjoering> { appender ->
            service.prosesserSkattehendelser(
                listOf(
                    SkattehendelseItem(GJELDER_ÅR.toString(), "ident-1", personId = 1),
                    SkattehendelseItem(GJELDER_ÅR.toString(), "ident-2", personId = 2),
                ),
                skarp = true,
                maksAntall = 5,
                hoppOverSakerMedÅrsavregning = true,
            )

            appender.list.map { it.formattedMessage }.filter { "er allerede tatt i denne kjøringen" in it }
                .single() shouldContain "personId=2"
        }

        verify(exactly = 1) { utfoerer.opprettProsessinstans("MEL-1", GJELDER_ÅR.toString()) }
        with(service.status()) {
            this["antallSakerAlleredeVurdert"] shouldBe 1
            this["antallSakerFunnet"] shouldBe 1
            summerSakstellere() shouldBe this["antallSakerFunnet"]
        }
        service.resultater.map { it.personId } shouldBe listOf(1L)
    }

    @ParameterizedTest(name = "hoppOverSakerMedAarsavregning={0}")
    @ValueSource(booleans = [false, true])
    fun `avsluttet årsavregning gir ny opprettelse når den gjelder et annet år, eller når hoppOverSakerMedAarsavregning er av`(
        hoppOverSakerMedÅrsavregning: Boolean,
    ) {
        val fagsak = lagFagsakMedÅrsavregning(Behandlingsstatus.AVSLUTTET, BEHANDLING_ID)
        val årsavregningsår = if (hoppOverSakerMedÅrsavregning) GJELDER_ÅR - 1 else GJELDER_ÅR
        val behandlingsresultat = Behandlingsresultat.forTest { årsavregning { aar = årsavregningsår } }
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns listOf(fagsak)
        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        stubTrygdeavgift(behandlingsresultat)
        every { utfoerer.opprettProsessinstans("MEL-1", GJELDER_ÅR.toString()) } returns UUID.randomUUID()

        service.prosesserSkattehendelser(
            listOf(SkattehendelseItem(gjelderPeriode = GJELDER_ÅR.toString(), identifikator = AKTØR_ID)),
            skarp = true,
            maksAntall = 5,
            hoppOverSakerMedÅrsavregning = hoppOverSakerMedÅrsavregning,
        )

        verify(exactly = 1) { utfoerer.opprettProsessinstans("MEL-1", GJELDER_ÅR.toString()) }
        service.status()["antallSakerHoppetOverPgaAarsavregning"] shouldBe 0
    }

    @Test
    fun `år-modus henter med filtrene og systemtoken, og hopper over sak med årsavregning for året`() {
        val publisertEtter = LocalDateTime.of(2026, 9, 8, 0, 0)
        var brukteSystemtoken = false
        var kjørteMensDetBleHentet = false
        every { skattehendelserClient.hentSkattepliktige(GJELDER_ÅR, ÅrFilter.INNTEKTSAAR, publisertEtter) } answers {
            brukteSystemtoken = ThreadLocalAccessInfo.shouldUseSystemToken()
            // Hvis hentingen skjer før jobben starter, er isRunning false, og controlleren avviser ikke en ny /run.
            kjørteMensDetBleHentet = service.status()["isRunning"] == true
            skattepliktigeRespons(AKTØR_ID)
        }
        val fagsak = lagFagsakMedÅrsavregning(Behandlingsstatus.AVSLUTTET, BEHANDLING_ID)
        val behandlingsresultat = Behandlingsresultat.forTest { årsavregning { aar = GJELDER_ÅR } }
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns listOf(fagsak)
        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        stubTrygdeavgift(behandlingsresultat)

        // Uten kontekst svarer shouldUseSystemToken true uansett; en vanlig web-kontekst gir false.
        ThreadLocalAccessInfo.beforeControllerRequest("/test", false)
        try {
            service.prosesserSkattepliktigeFraSkattehendelserAsynkront(
                GJELDER_ÅR,
                ÅrFilter.INNTEKTSAAR,
                publisertEtter,
                skarp = true,
                maksAntall = 5,
                hoppOverSakerMedÅrsavregning = true,
            )
        } finally {
            runCatching { ThreadLocalAccessInfo.afterControllerRequest("/test") }
        }

        brukteSystemtoken shouldBe true
        kjørteMensDetBleHentet shouldBe true
        service.status()["antallInputHendelser"] shouldBe 1
        service.status()["antallSakerHoppetOverPgaAarsavregning"] shouldBe 1
        verify(exactly = 0) { utfoerer.opprettProsessinstans(any(), any()) }
    }

    @Test
    fun `feilet henting vises i status, tømmer forrige rapport og nullstilles av neste kjøring`() {
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns listOf(lagFagsak("MEL-1"))
        val behandlingsresultat = Behandlingsresultat.forTest { }
        stubTrygdeavgift(behandlingsresultat)
        service.prosesserSkattehendelser(listOf(SkattehendelseItem(GJELDER_ÅR.toString(), AKTØR_ID)))
        service.resultater.size shouldBe 1
        every { skattehendelserClient.hentSkattepliktige(any(), any(), any()) } throws IllegalStateException("skattehendelser svarte 503")

        service.prosesserSkattepliktigeFraSkattehendelserAsynkront(GJELDER_ÅR, ÅrFilter.FOM_AAR, null)

        service.resultater.size shouldBe 0
        service.status()["feilVedHenting"] shouldBe "skattehendelser svarte 503"
        service.status()["errorCount"] shouldBe 1
        service.status()["antallInputHendelser"] shouldBe 0
        service.status()["isRunning"] shouldBe false

        every { skattehendelserClient.hentSkattepliktige(any(), any(), any()) } returns skattepliktigeRespons(AKTØR_ID)
        service.prosesserSkattepliktigeFraSkattehendelserAsynkront(GJELDER_ÅR, ÅrFilter.FOM_AAR, null)

        service.status()["feilVedHenting"] shouldBe null
        service.status()["antallInputHendelser"] shouldBe 1
    }

    @Test
    fun `hoppOverSakerMedAarsavregning hopper ikke over sak der årsavregningen mangler år`() {
        val fagsak = lagFagsakMedÅrsavregning(Behandlingsstatus.VURDER_DOKUMENT, BEHANDLING_ID)
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns listOf(fagsak)
        val behandlingsresultat = Behandlingsresultat.forTest { }
        stubTrygdeavgift(behandlingsresultat)
        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { utfoerer.opprettProsessinstans("MEL-1", GJELDER_ÅR.toString()) } returns UUID.randomUUID()

        service.prosesserSkattehendelser(
            listOf(SkattehendelseItem(GJELDER_ÅR.toString(), AKTØR_ID)),
            skarp = true,
            maksAntall = 5,
            hoppOverSakerMedÅrsavregning = true,
        )

        verify(exactly = 1) { utfoerer.opprettProsessinstans("MEL-1", GJELDER_ÅR.toString()) }
        service.status()["antallSakerHoppetOverPgaAarsavregning"] shouldBe 0
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `aktiv årsavregning uten år tillater opprettelse i dryrun og skarp kjøring`(skarp: Boolean) {
        val fagsak = lagFagsakMedÅrsavregning(Behandlingsstatus.VURDER_DOKUMENT, BEHANDLING_ID)
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns listOf(fagsak)

        val behandlingsresultat = Behandlingsresultat.forTest { }
        stubTrygdeavgift(behandlingsresultat)
        // Uten år: behandlingsresultatet finnes, men har ingen aarsavregning-rad.
        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { utfoerer.opprettProsessinstans("MEL-1", "2023") } returns UUID.randomUUID()

        service.prosesserSkattehendelser(
            listOf(SkattehendelseItem(gjelderPeriode = "2023", identifikator = AKTØR_ID)),
            skarp = skarp,
            maksAntall = 5,
        )

        verify(exactly = if (skarp) 1 else 0) { utfoerer.opprettProsessinstans("MEL-1", "2023") }
        verify(exactly = 0) { utfoerer.settStatusVurderDokument(any(), any()) }

        with(service.resultater.single()) {
            villeOpprettetProsessinstans shouldBe true
            prosessinstansOpprettet shouldBe if (skarp) true else null
            feilmelding shouldBe null
        }
        fagsak.behandlinger.single().status shouldBe Behandlingsstatus.VURDER_DOKUMENT
    }

    /**
     * Opprettelsen er ikke idempotent på sak og år, og en korrigert skattemelding gir nettopp en ny
     * hendelse for et år vi allerede har sett.
     */
    @Test
    fun `duplikate hendelser for samme person og år gir kun én opprettelse`() {
        val fagsak = lagFagsak("MEL-1")
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns listOf(fagsak)

        val behandlingsresultat = Behandlingsresultat.forTest { }
        stubTrygdeavgift(behandlingsresultat)
        every { utfoerer.opprettProsessinstans("MEL-1", "2023") } returns UUID.randomUUID()

        service.prosesserSkattehendelser(
            listOf(
                SkattehendelseItem(gjelderPeriode = "2023", identifikator = AKTØR_ID),
                SkattehendelseItem(gjelderPeriode = "2023", identifikator = AKTØR_ID),
            ),
            skarp = true,
            maksAntall = 5,
        )

        verify(exactly = 1) { utfoerer.opprettProsessinstans("MEL-1", "2023") }
        with(service.status()) {
            this["antallInputHendelser"] shouldBe 2
            this["antallDuplikaterFjernet"] shouldBe 1
            this["antallOpprettet"] shouldBe 1
        }
    }

    @Test
    fun `ulike år for samme person er ikke duplikater`() {
        val fagsak = lagFagsak("MEL-1")
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns listOf(fagsak)

        val behandlingsresultat = Behandlingsresultat.forTest { }
        val vedtakForBeggeÅr = Behandlingsresultat.forTest {
            medlemskapsperioder.add(
                medlemskapsperiodeForTest {
                    fom = LocalDate.of(2023, 1, 1)
                    tom = LocalDate.of(2024, 12, 31)
                }
            )
        }
        every { årsavregningService.hentGjeldendeBehandlingsresultaterForÅrsavregning(any(), any()) } returns
            GjeldendeBehandlingsresultaterForÅrsavregning(
                vedtakForBeggeÅr,
                sisteBehandlingsresultatMedAvgift = behandlingsresultat,
                sisteÅrsavregning = behandlingsresultat,
            )
        every { trygdeavgiftMottakerService.skalBetalesTilNav(behandlingsresultat) } returns true
        every { trygdeavgiftMottakerService.getTrygdeavgiftMottaker(behandlingsresultat) } returns
            Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
        every { utfoerer.opprettProsessinstans(any(), any()) } returns UUID.randomUUID()

        service.prosesserSkattehendelser(
            listOf(
                SkattehendelseItem(gjelderPeriode = "2023", identifikator = AKTØR_ID),
                SkattehendelseItem(gjelderPeriode = "2024", identifikator = AKTØR_ID),
            ),
            skarp = true,
            maksAntall = 5,
        )

        verify(exactly = 1) { utfoerer.opprettProsessinstans("MEL-1", "2023") }
        verify(exactly = 1) { utfoerer.opprettProsessinstans("MEL-1", "2024") }
        service.status()["antallDuplikaterFjernet"] shouldBe 0
    }

    /**
     * De to feilene har hvert sitt underlag: en sak kan feile før vi vet om den har trygdeavgift
     * (ikke med i antallSakerFunnet) eller etter (med). Ett felles felt gjør at antallSakerFunnet
     * minus feiltallet ikke er antall saker som gikk bra.
     */
    @Test
    fun `feil før og etter at saken er vurdert telles hver for seg`() {
        val feilerIFilteret = lagFagsak("MEL-1")
        val feilerUnderVurdering =
            lagFagsakMedÅrsavregning(Behandlingsstatus.VURDER_DOKUMENT, BEHANDLING_ID, saksnummer = "MEL-2")
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns
            listOf(feilerIFilteret, feilerUnderVurdering)

        val behandlingsresultat = Behandlingsresultat.forTest { }
        every { årsavregningService.hentGjeldendeBehandlingsresultaterForÅrsavregning("MEL-1", GJELDER_ÅR) } throws
            RuntimeException("oppslag feilet for MEL-1")
        every { årsavregningService.hentGjeldendeBehandlingsresultaterForÅrsavregning("MEL-2", GJELDER_ÅR) } returns
            GjeldendeBehandlingsresultaterForÅrsavregning(
                nyesteVedtakSomDekkerÅret,
                sisteBehandlingsresultatMedAvgift = behandlingsresultat,
                sisteÅrsavregning = behandlingsresultat,
            )
        every { trygdeavgiftMottakerService.skalBetalesTilNav(behandlingsresultat) } returns true
        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } throws
            RuntimeException("oppslag feilet for MEL-2")

        service.prosesserSkattehendelser(
            listOf(SkattehendelseItem(gjelderPeriode = "2023", identifikator = AKTØR_ID, personId = 7)),
            skarp = true,
            maksAntall = 5,
        )

        with(service.status()) {
            this["antallSakerFunnet"] shouldBe 1
            this["antallSakerFeilet"] shouldBe 1
            this["antallSakerIkkeVurdert"] shouldBe 1
        }
        service.resultater.map { it.saksnummer to it.personId } shouldBe listOf("MEL-1" to 7L, "MEL-2" to 7L)
    }

    /**
     * Tellerne skal partisjonere antallSakerFunnet — hver sak i nøyaktig én av dem. Her nås taket
     * midt i en aktør med to saker, som under en canary.
     */
    @Test
    fun `sakstellerne går opp mot antall saker funnet også når taket kapper`() {
        val fagsaker = listOf(lagFagsak("MEL-1"), lagFagsak("MEL-2"))
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns fagsaker

        val behandlingsresultat = Behandlingsresultat.forTest { }
        stubTrygdeavgift(behandlingsresultat)
        every { utfoerer.opprettProsessinstans(any(), any()) } returns UUID.randomUUID()

        service.prosesserSkattehendelser(
            listOf(SkattehendelseItem(gjelderPeriode = "2023", identifikator = AKTØR_ID, personId = 7)),
            skarp = true,
            maksAntall = 1,
        )

        with(service.status()) {
            this["antallSakerFunnet"] shouldBe 2
            this["antallVilleOpprettetProsessinstans"] shouldBe 1
            this["antallSakerHoppetOverPgaTak"] shouldBe 1
            summerSakstellere() shouldBe this["antallSakerFunnet"]
            // Taket kappet en sak i den ENESTE hendelsen, så lista ble gjennomgått helt. At noe ble
            // kappet står i antallSakerHoppetOverPgaTak, ikke i avbruttAarsak.
            this["avbruttAarsak"] shouldBe null
        }
        // Saken som ble kappet må være synlig, ellers vet ikke den som kjører at den finnes.
        service.resultater.map { it.saksnummer to it.personId } shouldBe listOf("MEL-1" to 7L, "MEL-2" to 7L)
    }

    /**
     * Berikelsen skjer etter at saken er kategorisert og eventuelt opprettet. Feiler den, skal
     * saken ikke i tillegg telles som feilet — da blir summen større enn totalen.
     */
    @Test
    fun `feil i rapportoppslagene gjør ikke en kategorisert sak til en feilet sak`() {
        val fagsak = lagFagsak("MEL-1")
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns listOf(fagsak)

        val behandlingsresultat = Behandlingsresultat.forTest { }
        every { årsavregningService.hentGjeldendeBehandlingsresultaterForÅrsavregning(any(), GJELDER_ÅR) } returns
            GjeldendeBehandlingsresultaterForÅrsavregning(
                nyesteVedtakSomDekkerÅret,
                sisteBehandlingsresultatMedAvgift = behandlingsresultat,
                sisteÅrsavregning = behandlingsresultat,
            )
        every { trygdeavgiftMottakerService.skalBetalesTilNav(behandlingsresultat) } returns true
        // Berikelsen feiler, men opprettelsen har allerede skjedd.
        every { trygdeavgiftMottakerService.getTrygdeavgiftMottaker(behandlingsresultat) } throws
            RuntimeException("mottaker-oppslag feilet")
        every { utfoerer.opprettProsessinstans("MEL-1", "2023") } returns UUID.randomUUID()

        service.prosesserSkattehendelser(
            listOf(SkattehendelseItem(gjelderPeriode = "2023", identifikator = AKTØR_ID)),
            skarp = true,
            maksAntall = 5,
        )

        with(service.status()) {
            this["antallSakerFunnet"] shouldBe 1
            this["antallOpprettet"] shouldBe 1
            this["antallSakerFeilet"] shouldBe 0
            summerSakstellere() shouldBe this["antallSakerFunnet"]
        }
        with(service.resultater.single()) {
            prosessinstansOpprettet shouldBe true
            trygdeavgiftMottaker shouldBe null
            berikelseFeilmelding shouldNotBe null
        }
        service.status()["antallBerikelseFeilet"] shouldBe 1
        (service.status()["errorCount"] as Int) shouldBe 1
    }

    /** Uten markøren leser den som kjører antallInputHendelser og tror hele lista er kjørt. */
    @Test
    fun `kjøring som stoppes av taket sier fra at den ble avbrutt`() {
        val fagsak = lagFagsak("MEL-1")
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, any()) } returns listOf(fagsak)

        val behandlingsresultat = Behandlingsresultat.forTest { }
        every { årsavregningService.hentGjeldendeBehandlingsresultaterForÅrsavregning(any(), any()) } returns
            GjeldendeBehandlingsresultaterForÅrsavregning(
                nyesteVedtakSomDekkerÅret,
                sisteBehandlingsresultatMedAvgift = behandlingsresultat,
                sisteÅrsavregning = behandlingsresultat,
            )
        every { trygdeavgiftMottakerService.skalBetalesTilNav(behandlingsresultat) } returns true
        every { trygdeavgiftMottakerService.getTrygdeavgiftMottaker(behandlingsresultat) } returns
            Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
        every { utfoerer.opprettProsessinstans(any(), any()) } returns UUID.randomUUID()

        service.prosesserSkattehendelser(
            listOf(
                SkattehendelseItem(gjelderPeriode = "2023", identifikator = "111"),
                SkattehendelseItem(gjelderPeriode = "2024", identifikator = "222"),
            ),
            skarp = true,
            maksAntall = 1,
        )

        with(service.status()) {
            this["antallHendelserProsessert"] shouldBe 1
            this["antallUnikeHendelser"] shouldBe 2
            this["avbruttAarsak"] shouldBe "nådde maksAntall=1"
            @Suppress("UNCHECKED_CAST")
            (this["result"] as Map<String, Any?>)["antallInputHendelser"] shouldBe 2
        }
    }

    /**
     * Duplikater og ugyldig input fjernes før løkka, så antallHendelserProsessert er lavere enn
     * antallInputHendelser også i en fullført kjøring. antallUnikeHendelser er sammenligningen.
     */
    @Test
    fun `en fullført kjøring med duplikater er ikke merket som avbrutt`() {
        val fagsak = lagFagsak("MEL-1")
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, any()) } returns listOf(fagsak)

        val behandlingsresultat = Behandlingsresultat.forTest { }
        every { årsavregningService.hentGjeldendeBehandlingsresultaterForÅrsavregning(any(), any()) } returns
            GjeldendeBehandlingsresultaterForÅrsavregning(
                nyesteVedtakSomDekkerÅret,
                sisteBehandlingsresultatMedAvgift = behandlingsresultat,
                sisteÅrsavregning = behandlingsresultat,
            )
        every { trygdeavgiftMottakerService.skalBetalesTilNav(behandlingsresultat) } returns true
        every { trygdeavgiftMottakerService.getTrygdeavgiftMottaker(behandlingsresultat) } returns
            Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
        every { utfoerer.opprettProsessinstans(any(), any()) } returns UUID.randomUUID()

        service.prosesserSkattehendelser(
            listOf(
                SkattehendelseItem(gjelderPeriode = "2023", identifikator = AKTØR_ID),
                SkattehendelseItem(gjelderPeriode = "02023", identifikator = AKTØR_ID),
                SkattehendelseItem(gjelderPeriode = "tull", identifikator = AKTØR_ID),
            ),
            skarp = true,
            maksAntall = 50,
        )

        with(service.status()) {
            this["antallInputHendelser"] shouldBe 3
            this["antallUnikeHendelser"] shouldBe 1
            this["antallHendelserProsessert"] shouldBe 1
            this["avbruttAarsak"] shouldBe null
        }
    }

    /** Nødbremsen kan slå inn midt inne i én aktørs saker, ikke bare mellom hendelser. */
    @Test
    fun `nødbremsen midt i en aktørs saker stopper hele kjøringen, ikke bare den ene saken`() {
        // Første aktør har mange saker som alle feiler under vurderingen — nødbremsen går ved 100
        // feil, altså midt inne i sakLoop. Da skal HELE kjøringen stoppe: bryter den bare ut av den
        // ene saken, blir aktør nummer to prosessert som om ingenting hadde skjedd.
        val fagsaker = (1..150).map { lagFagsakMedÅrsavregning(Behandlingsstatus.VURDER_DOKUMENT, it.toLong(), "MEL-$it") }
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, "aktoer-1") } returns fagsaker
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, "aktoer-2") } returns listOf(lagFagsak("MEL-900"))

        val behandlingsresultat = Behandlingsresultat.forTest { }
        every { årsavregningService.hentGjeldendeBehandlingsresultaterForÅrsavregning(any(), any()) } returns
            GjeldendeBehandlingsresultaterForÅrsavregning(
                nyesteVedtakSomDekkerÅret,
                sisteBehandlingsresultatMedAvgift = behandlingsresultat,
                sisteÅrsavregning = behandlingsresultat,
            )
        every { trygdeavgiftMottakerService.skalBetalesTilNav(behandlingsresultat) } returns true
        every { trygdeavgiftMottakerService.getTrygdeavgiftMottaker(behandlingsresultat) } returns
            Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
        every { behandlingsresultatService.hentBehandlingsresultat(any()) } throws
            RuntimeException("oppslag feilet")
        every { utfoerer.opprettProsessinstans(any(), any()) } returns UUID.randomUUID()

        service.prosesserSkattehendelser(
            listOf(
                SkattehendelseItem(gjelderPeriode = "2023", identifikator = "aktoer-1"),
                SkattehendelseItem(gjelderPeriode = "2023", identifikator = "aktoer-2"),
            ),
            skarp = true,
            maksAntall = 500,
        )

        with(service.status()) {
            this["avbruttAarsak"] shouldBe "for mange feil"
            this["antallHendelserProsessert"] shouldBe 1
            (this["antallSakerFunnet"] as Int) shouldBeLessThan 150
        }
        verify(exactly = 0) { utfoerer.opprettProsessinstans("MEL-900", any()) }
    }

    /** Den andre avbruddsårsaken må gi samme markør som taket. */
    @Test
    fun `kjøring som stoppes av for mange feil sier også fra at den ble avbrutt`() {
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, any()) } returns
            listOf(lagFagsak("MEL-1"))
        every { årsavregningService.hentGjeldendeBehandlingsresultaterForÅrsavregning(any(), any()) } throws
            RuntimeException("oppslag feilet")

        val hendelser = (1..150).map {
            SkattehendelseItem(gjelderPeriode = "2023", identifikator = "aktoer-$it")
        }
        service.prosesserSkattehendelser(hendelser, skarp = true, maksAntall = 500)

        with(service.status()) {
            this["avbruttAarsak"] shouldBe "for mange feil"
            (this["antallHendelserProsessert"] as Int) shouldBeLessThan 150
        }
    }

    /**
     * En aktør der alle sakene feilet i filteret er ikke avklart — vi vet ikke om hun har en sak
     * med trygdeavgift. Telles hun som «uten treff», blir sakene usynlige for den som rydder opp.
     */
    @Test
    fun `aktør der alle saker feilet i filteret telles ikke som uten treff`() {
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns
            listOf(lagFagsak("MEL-1"), lagFagsak("MEL-2"))
        every { årsavregningService.hentGjeldendeBehandlingsresultaterForÅrsavregning(any(), GJELDER_ÅR) } throws
            RuntimeException("oppslag feilet")

        service.prosesserSkattehendelser(
            listOf(SkattehendelseItem(gjelderPeriode = "2023", identifikator = AKTØR_ID)),
            skarp = true,
            maksAntall = 5,
        )

        with(service.status()) {
            this["antallSakerIkkeVurdert"] shouldBe 2
            this["antallUtenTreff"] shouldBe 0
        }
    }

    /** Rapporten lagres lokalt og analyseres, så den skal ha personId og ikke fødselsnummer. */
    @Test
    fun `rapporten har personId og ikke identifikator`() {
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns listOf(lagFagsak("MEL-1"))
        stubTrygdeavgift(Behandlingsresultat.forTest { })
        service.prosesserSkattehendelser(
            listOf(SkattehendelseItem(gjelderPeriode = "2023", identifikator = AKTØR_ID, personId = 7))
        )

        with(jacksonObjectMapper().readTree(SkattepliktigeAarsavregningKjoeringController(service, mockk()).rapport().body!!).single()) {
            this["saksnummer"].asString() shouldBe "MEL-1"
            this["personId"].asLong() shouldBe 7
            has("identifikator") shouldBe false
        }
    }

    @Test
    fun `år-modus med personIder kjører bare de personene, og viser id-er som ikke ble hentet`() {
        every { skattehendelserClient.hentSkattepliktige(GJELDER_ÅR, ÅrFilter.FOM_AAR, null) } returns
            skattepliktigeRespons(AKTØR_ID to 1L, "annen-person" to 2L)
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns listOf(lagFagsak("MEL-1"))
        stubTrygdeavgift(Behandlingsresultat.forTest { })

        service.prosesserSkattepliktigeFraSkattehendelserAsynkront(GJELDER_ÅR, ÅrFilter.FOM_AAR, null, personIder = setOf(99L, 1L, 98L))

        verify(exactly = 0) { fagsakService.hentFagsakerMedAktør(any(), "annen-person") }
        with(service.status()) {
            this["antallInputHendelser"] shouldBe 1
            this["personIderIkkeFunnet"] shouldBe listOf(98L, 99L)
            (this["result"] as Map<*, *>)["personIderIkkeFunnet"] shouldBe listOf(98L, 99L)
        }
        service.resultater.single().personId shouldBe 1L

        service.prosesserSkattepliktigeFraSkattehendelserAsynkront(GJELDER_ÅR, ÅrFilter.FOM_AAR, null)
        service.status()["personIderIkkeFunnet"] shouldBe emptyList<Long>()
    }

    @Test
    fun `logglinjene har personId og ikke identifikator`() {
        val logger = LoggerFactory.getLogger(SkattepliktigeAarsavregningKjoering::class.java) as Logger
        val forrigeNivå = logger.level
        logger.level = Level.DEBUG
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, "22222222222") } throws RuntimeException("oppslag feilet")
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, "33333333333") } returns emptyList()

        try {
            withLogAppender<SkattepliktigeAarsavregningKjoering> { appender ->
                service.prosesserSkattehendelser(
                    listOf(
                        SkattehendelseItem(gjelderPeriode = "tull", identifikator = "11111111111", personId = 1),
                        SkattehendelseItem(gjelderPeriode = "2023", identifikator = "22222222222", personId = 2),
                        SkattehendelseItem(gjelderPeriode = "2023", identifikator = "33333333333", personId = 3),
                    )
                )

                val meldinger = appender.list.map { it.formattedMessage }
                // Alle tre logglinjene må være skrevet, ellers sjekker testen ingenting.
                listOf(
                    "Ugyldig gjelderPeriode" to "personId=1",
                    "Feil ved prosessering av hendelse" to "personId=2",
                    "Fant ingen sak med trygdeavgift" to "personId=3",
                ).forEach { (start, personId) ->
                    meldinger.filter { it.startsWith(start) }.single() shouldContain personId
                }
                meldinger.filter { Regex("\\d{11}") in it } shouldBe emptyList()
            }
        } finally {
            logger.level = forrigeNivå
        }
    }

    /**
     * Input er håndbygd fra en SQL-dump, så formatvariasjon på året er reell. Året som sendes
     * videre til opprettelsen skal være det parsede, ikke den rå strengen.
     */
    @Test
    fun `samme år skrevet ulikt er duplikater, og året normaliseres før opprettelse`() {
        val fagsak = lagFagsak("MEL-1")
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, AKTØR_ID) } returns listOf(fagsak)

        val behandlingsresultat = Behandlingsresultat.forTest { }
        stubTrygdeavgift(behandlingsresultat)
        every { utfoerer.opprettProsessinstans(any(), any()) } returns UUID.randomUUID()

        service.prosesserSkattehendelser(
            listOf(
                SkattehendelseItem(gjelderPeriode = "2023", identifikator = AKTØR_ID),
                SkattehendelseItem(gjelderPeriode = "02023", identifikator = AKTØR_ID),
            ),
            skarp = true,
            maksAntall = 5,
        )

        service.status()["antallDuplikaterFjernet"] shouldBe 1
        verify(exactly = 1) { utfoerer.opprettProsessinstans("MEL-1", "2023") }
        verify(exactly = 0) { utfoerer.opprettProsessinstans("MEL-1", "02023") }
    }

    /** `/status` polles nettopp mens den asynkrone jobben skriver til exceptions-mappen. */
    @Test
    fun `status returnerer et øyeblikksbilde av exceptions, ikke den levende mappen`() {
        val monitor = JobMonitor(jobName = "test", stats = TomStats())
        monitor.registerException(IllegalStateException("første"))

        @Suppress("UNCHECKED_CAST")
        val foer = monitor.status()["exceptions"] as Map<String, Int>
        monitor.registerException(IllegalStateException("andre"))

        foer.keys shouldBe setOf("første")
        @Suppress("UNCHECKED_CAST")
        (monitor.status()["exceptions"] as Map<String, Int>).keys shouldBe setOf("første", "andre")
    }

    /**
     * JobMonitor er felles for flere jobber, og rapportene deres leses med første feil først.
     * `toList()` og ikke `setOf`, nettopp fordi det er rekkefølgen som testes.
     */
    @Test
    fun `exceptions beholder rekkefølgen de ble registrert i`() {
        val monitor = JobMonitor(jobName = "test", stats = TomStats())

        monitor.registerException(IllegalStateException("aaa siste"))
        monitor.registerException(IllegalStateException("zzz først"))
        monitor.registerException(IllegalArgumentException("mmm midt"))

        @Suppress("UNCHECKED_CAST")
        val exceptions = monitor.status()["exceptions"] as Map<String, Int>
        exceptions.keys.toList() shouldBe listOf("aaa siste", "zzz først", "mmm midt")
    }

    /**
     * Slipper begge gjennom, oppretter de årsavregninger mot samme grunnlag, og dedupliseringen
     * fanger ingenting siden den bare virker innenfor én kjøring.
     *
     * Testen pinner at vakten avviser, ikke at den er atomisk: kappløpet mellom lesing og skriving
     * er et vindu på nanosekunder som ikke kan treffes deterministisk.
     */
    @Test
    fun `en kjøring som starter mens en annen pågår blir avvist`() {
        val monitor = JobMonitor(jobName = "test", stats = TomStats())
        val antallSomKomInn = AtomicInteger(0)
        val førsteErInne = CountDownLatch(1)
        val andreErFerdig = CountDownLatch(1)

        val første = Thread {
            monitor.execute {
                antallSomKomInn.incrementAndGet()
                førsteErInne.countDown()
                andreErFerdig.await(5, TimeUnit.SECONDS)
            }
        }.apply { start() }

        førsteErInne.await(5, TimeUnit.SECONDS) shouldBe true
        monitor.execute { antallSomKomInn.incrementAndGet() }
        andreErFerdig.countDown()
        første.join(5000)

        antallSomKomInn.get() shouldBe 1
    }

    /** En avvist kjøring med annen terskel skal ikke endre nødbremsen til den som pågår. */
    @Test
    fun `en avvist kjøring endrer ikke nødbremsen til den som pågår`() {
        val monitor = JobMonitor(jobName = "test", stats = TomStats())
        val førsteErInne = CountDownLatch(1)
        val andreErFerdig = CountDownLatch(1)

        val første = Thread {
            monitor.execute(maxErrorsBeforeStop = 100) {
                førsteErInne.countDown()
                andreErFerdig.await(5, TimeUnit.SECONDS)
            }
        }.apply { start() }

        førsteErInne.await(5, TimeUnit.SECONDS) shouldBe true
        monitor.execute(maxErrorsBeforeStop = 1) { }
        monitor.maxErrorsBeforeStop shouldBe 100

        andreErFerdig.countDown()
        første.join(5000)
    }

    /** Med terskel 2 skal den tredje feilen stoppe jobben, ikke den andre. */
    @Test
    fun `nødbremsen går på feilen etter terskelen, ikke på terskelen`() {
        val monitor = JobMonitor(jobName = "test", stats = TomStats())

        monitor.execute(maxErrorsBeforeStop = 2) {
            monitor.registerException(IllegalStateException("1"))
            monitor.shouldStop shouldBe false
            monitor.registerException(IllegalStateException("2"))
            monitor.shouldStop shouldBe false
            monitor.registerException(IllegalStateException("3"))
            monitor.shouldStop shouldBe true
        }
    }

    private class TomStats : JobMonitor.Stats {
        override fun reset() = Unit
        override fun asMap(): Map<String, Any?> = emptyMap()
    }

    private fun ekteUtfoerer() = SkattepliktigeAarsavregningUtfoerer(opprettelseService)

    /** De fem tellerne som deler sakene mellom seg; antallVilleOppdatertStatus er en delmengde. */
    private fun Map<String, Any?>.summerSakstellere(): Int =
        listOf(
            "antallVilleOpprettetProsessinstans",
            "antallMedEksisterendeAarsavregning",
            "antallSakerFeilet",
            "antallSakerHoppetOverPgaTak",
            "antallSakerHoppetOverPgaAarsavregning",
        ).sumOf { this[it] as? Int ?: 0 }

    private val nyesteVedtakSomDekkerÅret = Behandlingsresultat.forTest {
        medlemskapsperioder.add(
            medlemskapsperiodeForTest {
                fom = LocalDate.of(GJELDER_ÅR, 1, 1)
                tom = LocalDate.of(GJELDER_ÅR, 12, 31)
            }
        )
    }

    private fun stubTrygdeavgift(behandlingsresultat: Behandlingsresultat) {
        every { årsavregningService.hentGjeldendeBehandlingsresultaterForÅrsavregning(any(), GJELDER_ÅR) } returns
            GjeldendeBehandlingsresultaterForÅrsavregning(
                nyesteVedtakSomDekkerÅret,
                sisteBehandlingsresultatMedAvgift = behandlingsresultat,
                sisteÅrsavregning = behandlingsresultat,
            )
        every { trygdeavgiftMottakerService.skalBetalesTilNav(behandlingsresultat) } returns true
        every { trygdeavgiftMottakerService.getTrygdeavgiftMottaker(behandlingsresultat) } returns
            Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
    }

    private fun skattepliktigeRespons(identifikator: String) = skattepliktigeRespons(identifikator to 1L)

    private fun skattepliktigeRespons(vararg personer: Pair<String, Long>) = SkattepliktigeRespons(
        gjelderAar = GJELDER_ÅR,
        antall = personer.size,
        skattepliktige = personer.map { (identifikator, personId) ->
            Skattepliktig(
                gjelderPeriode = GJELDER_ÅR.toString(),
                identifikator = identifikator,
                personId = personId,
                sisteHendelseTid = LocalDateTime.of(2026, 9, 10, 2, 0),
                inntektsaar = listOf(GJELDER_ÅR.toString()),
                antallPubliseringer = 1,
            )
        },
    )

    private fun lagFagsak(saksnummer: String) = Fagsak.forTest {
        this.saksnummer = saksnummer
        type = Sakstyper.EU_EOS
        tema = Sakstemaer.MEDLEMSKAP_LOVVALG
        status(Saksstatuser.OPPRETTET)
        behandling { status = Behandlingsstatus.AVSLUTTET }
    }

    private fun lagFagsakMedÅrsavregning(
        behandlingsstatus: Behandlingsstatus,
        behandlingId: Long? = null,
        saksnummer: String = "MEL-1",
    ) =
        Fagsak.forTest {
            this.saksnummer = saksnummer
            type = Sakstyper.EU_EOS
            tema = Sakstemaer.MEDLEMSKAP_LOVVALG
            status(Saksstatuser.OPPRETTET)
            behandling {
                behandlingId?.let { id = it }
                type = Behandlingstyper.ÅRSAVREGNING
                status = behandlingsstatus
            }
        }

    companion object {
        const val AKTØR_ID = FagsakTestFactory.BRUKER_AKTØR_ID
        const val GJELDER_ÅR = 2023
        const val BEHANDLING_ID = 42L
    }
}
