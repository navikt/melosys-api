package no.nav.melosys.service.avgift.aarsavregning.skattepliktig

import ch.qos.logback.classic.spi.ThrowableProxyUtil
import io.kotest.assertions.assertSoftly
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import no.nav.melosys.domain.Behandling
import no.nav.melosys.domain.Behandlingsresultat
import no.nav.melosys.domain.BehandlingsresultatTestFactory
import no.nav.melosys.domain.Fagsak
import no.nav.melosys.domain.avgift.Inntektsperiode
import no.nav.melosys.domain.avgift.TrygdeavgiftsperiodeGrunnlag
import no.nav.melosys.domain.avgift.skatteforholdForTest
import no.nav.melosys.domain.behandling
import no.nav.melosys.domain.forTest
import no.nav.melosys.domain.kodeverk.InnvilgelsesResultat
import no.nav.melosys.domain.kodeverk.Inntektskildetype
import no.nav.melosys.domain.kodeverk.Saksstatuser
import no.nav.melosys.domain.kodeverk.Sakstemaer
import no.nav.melosys.domain.kodeverk.Sakstyper
import no.nav.melosys.domain.kodeverk.Skatteplikttype
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsresultattyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsstatus
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstyper
import no.nav.melosys.domain.vedtakMetadata
import no.nav.melosys.domain.årsavregning
import no.nav.melosys.integrasjon.pdl.dto.identer.Ident
import no.nav.melosys.integrasjon.pdl.dto.identer.IdentGruppe
import no.nav.melosys.integrasjon.skattehendelser.IdentForOppslag
import no.nav.melosys.integrasjon.skattehendelser.PersonoppslagPeriode
import no.nav.melosys.integrasjon.skattehendelser.PersonoppslagPublisering
import no.nav.melosys.integrasjon.skattehendelser.PersonoppslagRad
import no.nav.melosys.integrasjon.skattehendelser.SkattehendelserClient
import no.nav.melosys.service.LoggingTestUtils.withLogAppender
import no.nav.melosys.service.avgift.TrygdeavgiftMottakerService
import no.nav.melosys.service.avgift.aarsavregning.SkattepliktigAarsavregningOpprettelseService
import no.nav.melosys.service.avgift.aarsavregning.ÅrsavregningServiceTestBase
import no.nav.melosys.service.avgift.aarsavregning.ikkeskattepliktig.ÅrsavregningIkkeSkattepliktigeFinner
import no.nav.melosys.service.persondata.PersondataService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import org.springframework.transaction.PlatformTransactionManager
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Med ekte [no.nav.melosys.service.avgift.aarsavregning.ÅrsavregningService], [SkattepliktigAarsavregningOpprettelseService]
 * og [TrygdeavgiftMottakerService], så utfallene følger av samme regel som kjøringen av skattehendelser og
 * mottaket av skattehendelser fra Kafka.
 */
class SkattepliktigSakssjekkTest : ÅrsavregningServiceTestBase() {

    private val persondataService = mockk<PersondataService>()
    private val skattehendelserClient = mockk<SkattehendelserClient>()
    private val transactionManager = mockk<PlatformTransactionManager>(relaxed = true)
    private lateinit var sakssjekk: SkattepliktigSakssjekk
    private lateinit var sak: Fagsak

    @BeforeEach
    fun lagSakssjekk() {
        val opprettelseService = SkattepliktigAarsavregningOpprettelseService(
            mockk(), fagsakService, mockk(), behandlingsresultatService, årsavregningService,
            TrygdeavgiftMottakerService(behandlingsresultatService),
        )
        sakssjekk = SkattepliktigSakssjekk(
            fagsakService,
            behandlingsresultatService,
            opprettelseService,
            ÅrsavregningIkkeSkattepliktigeFinner(mockk(), årsavregningService, fagsakService),
            persondataService,
            skattehendelserClient,
            transactionManager,
        )
        lagSak()
        every { persondataService.hentFolkeregisteridenterMedHistorikk(AKTØR_ID) } returns listOf(
            Ident(FNR, IdentGruppe.FOLKEREGISTERIDENT, false),
            Ident(DNR, IdentGruppe.FOLKEREGISTERIDENT, true),
        )
    }

    @Test
    fun `årsavregning for året som ikke er henlagt gir HAR_AARSAVREGNING`() {
        skattepliktigVedtak()
        årsavregning(id = 50, Behandlingsresultattyper.IKKE_FASTSATT, Behandlingsstatus.OPPRETTET)

        val svar = sjekk()

        svar.utfall shouldBe SakssjekkUtfall.HAR_AARSAVREGNING
        svar.aarsavregninger shouldContainExactly listOf(
            SakssjekkÅrsavregning(50, "OPPRETTET", "IKKE_FASTSATT")
        )
        verifiserIngenEksterneKall()
    }

    @Test
    fun `saksstatus som utelukker saken gir SAKSSTATUS_UTELUKKER og nevner statusen`() {
        lagSak(status = Saksstatuser.OPPHØRT)
        skattepliktigVedtak()

        val svar = sjekk()

        svar.utfall shouldBe SakssjekkUtfall.SAKSSTATUS_UTELUKKER
        svar.forklaring shouldContain "OPPHØRT"
        svar.nesteSteg shouldContain "kjøringen av skattehendelser (`POST /admin/aarsavregninger/saker/skattepliktige/run` i melosys-api)"
        verifiserIngenEksterneKall()
    }

    @Test
    fun `sak uten avgift for året gir INGEN_VEDTAK_MED_AVGIFT`() {
        skattepliktigVedtak(fom = "2023-01-01", tom = "2023-12-31")

        sjekk().utfall shouldBe SakssjekkUtfall.INGEN_VEDTAK_MED_AVGIFT
        verifiserIngenEksterneKall()
    }

    @Test
    fun `nyere vedtak som kutter perioden før året gir SISTE_VEDTAK_DEKKER_IKKE_AARET med begge behandlingene`() {
        skattepliktigVedtak(id = 1, fom = "2024-01-01", tom = "2025-12-31", vedtaksdato = "2024-02-01")
        skattepliktigVedtak(id = 2, fom = "2024-01-01", tom = "2024-06-30", vedtaksdato = "2024-09-01")

        val svar = sjekk()

        svar.utfall shouldBe SakssjekkUtfall.SISTE_VEDTAK_DEKKER_IKKE_AARET
        svar.sisteVedtakMedAvgiftBehandlingId shouldBe 1
        svar.sisteVedtakMedAvgiftspliktigPeriodeBehandlingId shouldBe 2
        verifiserIngenEksterneKall()
    }

    @Test
    fun `nyeste vedtak med bare DELVIS_INNVILGET i året gir SISTE_VEDTAK_DEKKER_IKKE_AARET, ikke FANGES_IKKE_AV_SKATTEHENDELSER`() {
        skattepliktigVedtak(id = 1, vedtaksdato = "2025-02-01")
        skattepliktigVedtak(id = 2, vedtaksdato = "2025-06-01", innvilgelse = InnvilgelsesResultat.DELVIS_INNVILGET)

        sjekk().utfall shouldBe SakssjekkUtfall.SISTE_VEDTAK_DEKKER_IKKE_AARET
    }

    /** Uten et eldre vedtak med avgift i året stopper regelen før den ser på innvilgelsen. */
    @Test
    fun `eneste vedtak med bare DELVIS_INNVILGET i året gir INGEN_VEDTAK_MED_AVGIFT, ikke FANGES_IKKE_AV_SKATTEHENDELSER`() {
        skattepliktigVedtak(innvilgelse = InnvilgelsesResultat.DELVIS_INNVILGET)

        sjekk().utfall shouldBe SakssjekkUtfall.INGEN_VEDTAK_MED_AVGIFT
    }

    @Test
    fun `avgift bare til Skatteetaten gir IKKE_TIL_NAV`() {
        vedtak(id = 1) {
            medlemskapsperiode(FOM, TOM, medTrygdeavgift = false) {
                trygdeavgiftsperiode(FOM, TOM) {
                    grunnlagSkatteforholdTilNorge { skatteplikttype = Skatteplikttype.SKATTEPLIKTIG }
                    grunnlagInntekstperiode { arbeidsgiversavgiftBetalesTilSkatt = true }
                }
            }
        }

        val svar = sjekk()

        svar.utfall shouldBe SakssjekkUtfall.IKKE_TIL_NAV
        svar.forklaring shouldContain "behandling 1"
        verifiserIngenEksterneKall()
    }

    @Test
    fun `ikke-skattepliktig i året gir IKKE_SKATTEPLIKTIG, og batchen kan ta saken`() {
        vedtak(id = 1) { medlemskapsperiode(FOM, TOM) }

        val svar = sjekk()

        svar.utfall shouldBe SakssjekkUtfall.IKKE_SKATTEPLIKTIG
        svar.nesteSteg shouldContain "Batchen for ikke-skattepliktige (`POST /admin/aarsavregninger/saker/ikke-skattepliktige/finn`) tar saken"
        verifiserIngenEksterneKall()
    }

    @Test
    fun `blandet vedtak, skattepliktig i fjor og ikke-skattepliktig i året, gir IKKE_SKATTEPLIKTIG og meld til fag`() {
        vedtak(id = 1) {
            medlemskapsperiode("2024-01-01", TOM, medTrygdeavgift = false) {
                trygdeavgiftsperiode("2024-01-01", "2024-12-31") {
                    grunnlagSkatteforholdTilNorge { skatteplikttype = Skatteplikttype.SKATTEPLIKTIG }
                }
                trygdeavgiftsperiode(FOM, TOM)
            }
        }

        val svar = sjekk()

        svar.utfall shouldBe SakssjekkUtfall.IKKE_SKATTEPLIKTIG
        svar.nesteSteg shouldContain "Meld saken til fag"
        svar.nesteSteg shouldContain "vedtaket har en skattepliktig trygdeavgiftsperiode"
    }

    @Test
    fun `ikke-skattepliktig sak med henlagt årsavregning gir IKKE_SKATTEPLIKTIG og meld til fag`() {
        vedtak(id = 1) { medlemskapsperiode(FOM, TOM) }
        årsavregning(id = 50, Behandlingsresultattyper.HENLEGGELSE)

        val svar = sjekk()

        svar.utfall shouldBe SakssjekkUtfall.IKKE_SKATTEPLIKTIG
        svar.nesteSteg shouldContain "Meld saken til fag"
        svar.nesteSteg shouldContain "henlagt årsavregning"
        svar.forklaring shouldContain "henlagt årsavregning for $ÅR (behandling 50)"
    }

    /** grunnlagSkatteforholdTilNorge peker bare på det siste skatteforholdet, som her er ikke-skattepliktig. */
    @Test
    fun `sammenslått periode med et skattepliktig og et ikke-skattepliktig skatteforhold er ikke IKKE_SKATTEPLIKTIG`() {
        vedtak(id = 1) {
            medlemskapsperiode(FOM, TOM) {
                trygdeavgiftsperioder.single().apply {
                    listOf(Skatteplikttype.SKATTEPLIKTIG, Skatteplikttype.IKKE_SKATTEPLIKTIG).forEach { skatteplikt ->
                        leggTilGrunnlag(
                            TrygdeavgiftsperiodeGrunnlag(
                                trygdeavgiftsperiode = this,
                                inntektsperiode = Inntektsperiode().apply { type = Inntektskildetype.INNTEKT_FRA_UTLANDET },
                                skatteforhold = skatteforholdForTest { skatteplikttype = skatteplikt },
                            )
                        )
                    }
                }
            }
        }
        stubPersoner(person(1, perioder = listOf(periode(FOM, TOM, publisertFor = ÅR.toString()))))

        sjekk().utfall shouldBe SakssjekkUtfall.SKULLE_HATT_AARSAVREGNING
    }

    @Test
    fun `nyeste vedtak uten trygdeavgiftsperiode i året er ikke IKKE_SKATTEPLIKTIG`() {
        vedtak(id = 1, vedtaksdato = "2025-02-01") { medlemskapsperiode(FOM, TOM) }
        vedtak(id = 2, vedtaksdato = "2025-06-01") { medlemskapsperiode(FOM, TOM, medTrygdeavgift = false) }
        stubPersoner(person(1, perioder = listOf(periode(FOM, TOM, publisertFor = ÅR.toString()))))

        val svar = sjekk()

        svar.utfall shouldBe SakssjekkUtfall.SKULLE_HATT_AARSAVREGNING
        svar.sisteVedtakMedAvgiftBehandlingId shouldBe 1
        svar.sisteVedtakMedAvgiftspliktigPeriodeBehandlingId shouldBe 2
    }

    @Test
    fun `sak som ikke er FTRL gir FANGES_IKKE_AV_SKATTEHENDELSER`() {
        lagSak(type = Sakstyper.TRYGDEAVTALE)
        skattepliktigVedtak()

        val svar = sjekk()

        svar.utfall shouldBe SakssjekkUtfall.FANGES_IKKE_AV_SKATTEHENDELSER
        svar.forklaring shouldContain "TRYGDEAVTALE"
        svar.nesteSteg shouldContain "meld saken til fag"
        verifiserIngenEksterneKall()
    }

    @Test
    fun `innvilget periode med åpen tom gir FANGES_IKKE_AV_SKATTEHENDELSER`() {
        vedtak(id = 1) {
            medlemskapsperiode(FOM, TOM, medTrygdeavgift = false) {
                tom = null
                trygdeavgiftsperiode(FOM, TOM) {
                    grunnlagSkatteforholdTilNorge { skatteplikttype = Skatteplikttype.SKATTEPLIKTIG }
                }
            }
        }

        val svar = sjekk()

        svar.utfall shouldBe SakssjekkUtfall.FANGES_IKKE_AV_SKATTEHENDELSER
        svar.forklaring shouldContain "med både fom og tom som dekker $ÅR"
        verifiserIngenEksterneKall()
    }

    @Test
    fun `ingen person med noen av identene gir IKKE_REGISTRERT`() {
        skattepliktigVedtak()
        stubPersoner()

        val svar = sjekk()

        svar.utfall shouldBe SakssjekkUtfall.IKKE_REGISTRERT
        svar.personIder shouldBe emptyList()
    }

    @Test
    fun `personoppslaget får alle folkeregisteridentene med gjeldende-flagget, etter at lesetransaksjonen er ferdig`() {
        skattepliktigVedtak()
        val rekkefølge = mutableListOf<String>()
        every { transactionManager.commit(any()) } answers { rekkefølge += "commit" }
        every { skattehendelserClient.slåOppPersoner(ÅR, any()) } answers { rekkefølge += "personoppslag"; emptyList() }

        sjekk()

        rekkefølge shouldBe listOf("commit", "personoppslag")
        verify { skattehendelserClient.slåOppPersoner(ÅR, listOf(IdentForOppslag(FNR, true), IdentForOppslag(DNR, false))) }
    }

    @Test
    fun `bare registrert på utgått ident og ingen publisering gir REGISTRERT_PAA_UTGAATT_IDENT`() {
        skattepliktigVedtak()
        stubPersoner(person(1, gjeldende = false))

        sjekk().utfall shouldBe SakssjekkUtfall.REGISTRERT_PAA_UTGAATT_IDENT
    }

    @Test
    fun `person A på gjeldende ident uten periode og person B på gammel ident med periode gir PERIODE_IKKE_REGISTRERT`() {
        skattepliktigVedtak()
        stubPersoner(
            person(1, gjeldende = true, perioder = listOf(periode("2023-01-01", "2023-12-31"))),
            person(2, gjeldende = false, perioder = listOf(periode(FOM, TOM))),
        )

        val svar = sjekk()

        svar.utfall shouldBe SakssjekkUtfall.PERIODE_IKKE_REGISTRERT
        svar.personIder shouldContainExactly listOf(1L, 2L)
        svar.perioderForAaret.map { it.personId } shouldBe listOf(2L)
    }

    @Test
    fun `periode 01_07_2024 til 31_03_2025 dekker 2025`() {
        skattepliktigVedtak(fom = "2024-07-01", tom = "2025-03-31")
        stubPersoner(person(1, perioder = listOf(periode("2024-07-01", "2025-03-31")), sigrun = false))

        val svar = sjekk()

        svar.utfall shouldBe SakssjekkUtfall.IKKE_PUBLISERT
        svar.perioderForAaret shouldBe listOf(
            SakssjekkPeriode(1, LocalDate.parse("2024-07-01"), LocalDate.parse("2025-03-31"), publisertForAaret = false, sisteHendelseTid = null)
        )
    }

    @Test
    fun `lagret inntekt uten publisering gir INNTEKT_UTEN_PUBLISERING, og nevner at året også står som slettet`() {
        skattepliktigVedtak()
        stubPersoner(person(7, medInntekt = listOf(ÅR.toString()), slettet = listOf(ÅR.toString())))

        val svar = sjekk()

        svar.utfall shouldBe SakssjekkUtfall.INNTEKT_UTEN_PUBLISERING
        svar.forklaring shouldContain "slettet"
        svar.forklaring shouldContain "sendingen til Kafka feilet før 10.11.2026"
        svar.nesteSteg shouldContain "/admin/kafka/person/7?gjelderPeriode=$ÅR"
        svar.nesteSteg shouldContain "med `gjelderAar` finner normalt ikke personen"
    }

    /** melosys-skattehendelser avviser Kafka-sending for en person uten periode i året. */
    @Test
    fun `lagret inntekt bare hos en person uten periode i året gir ikke INNTEKT_UTEN_PUBLISERING`() {
        skattepliktigVedtak()
        stubPersoner(
            person(1, perioder = listOf(periode("2023-01-01", "2023-12-31")), medInntekt = listOf(ÅR.toString())),
            person(2, sigrun = false),
        )

        sjekk().utfall shouldBe SakssjekkUtfall.IKKE_PUBLISERT
    }

    @Test
    fun `lagret inntekt hos en person uten periode i året står i forklaringen, med samme utfall`() {
        skattepliktigVedtak()
        assertSoftly {
            mapOf(false to SakssjekkUtfall.IKKE_PUBLISERT, true to SakssjekkUtfall.PUBLISERT_I_SIGRUN_IKKE_LEST).forEach { (sigrun, utfall) ->
                stubPersoner(
                    person(1, perioder = listOf(periode("2023-01-01", "2023-12-31")), medInntekt = listOf(ÅR.toString())),
                    person(2, sigrun = sigrun),
                )

                val svar = sjekk()

                svar.utfall shouldBe utfall
                svar.forklaring shouldNotContain "ingen publisering eller inntekt er lagret"
                svar.forklaring shouldContain "personId 1 har lagret inntekt for $ÅR"
            }
        }
    }

    @Test
    fun `inntekt i Sigrun uten publisering eller lagret inntekt gir PUBLISERT_I_SIGRUN_IKKE_LEST`() {
        skattepliktigVedtak()
        stubPersoner(person(7, sigrun = true))

        val svar = sjekk()

        svar.utfall shouldBe SakssjekkUtfall.PUBLISERT_I_SIGRUN_IKKE_LEST
        svar.sigrunHarInntektForAaret shouldBe mapOf(7L to true)
        svar.nesteSteg shouldContain "/admin/kafka/person/7?gjelderPeriode=$ÅR"
    }

    @Test
    fun `ingen inntekt i Sigrun gir IKKE_PUBLISERT uten å nevne publisering før registreringen`() {
        skattepliktigVedtak()
        stubPersoner(person(7, sigrun = false))

        val svar = sjekk()

        svar.utfall shouldBe SakssjekkUtfall.IKKE_PUBLISERT
        svar.forklaring shouldNotContain "publisert før personen eller perioden ble registrert"
    }

    @Test
    fun `Sigrun som ikke kunne slås opp gir IKKE_PUBLISERT og nevner både upublisert oppgjør og publisering før registreringen`() {
        skattepliktigVedtak()
        stubPersoner(person(7, sigrun = null))

        val svar = sjekk()

        svar.utfall shouldBe SakssjekkUtfall.IKKE_PUBLISERT
        svar.forklaring shouldContain "oppgjøret kan være upublisert"
        svar.forklaring shouldContain "publisert før personen eller perioden ble registrert"
    }

    @Test
    fun `publisert for året på en utgått ident gir SKULLE_HATT_AARSAVREGNING med tidspunktet`() {
        skattepliktigVedtak()
        stubPersoner(person(1, perioder = listOf(periode(FOM, TOM))), person(2, gjeldende = false, perioder = listOf(periode(FOM, TOM, publisertFor = ÅR.toString()))))

        val svar = sjekk()

        svar.utfall shouldBe SakssjekkUtfall.SKULLE_HATT_AARSAVREGNING
        svar.forklaring shouldContain PUBLISERT.toString()
        svar.nesteSteg shouldNotContain "hoppOverSakerMedAarsavregning"
        svar.nesteSteg shouldContain "gjelderAar=$ÅR, aarFilter=INNTEKTSAAR og personIder=[2]"
        svar.perioderForAaret.single { it.publisertForAaret }.run {
            personId shouldBe 2
            sisteHendelseTid shouldBe PUBLISERT
        }
    }

    @Test
    fun `bare en årsavregning med HENLEGGELSE_BORTFALT er ikke HAR_AARSAVREGNING, og forklaringen nevner den`() {
        skattepliktigVedtak()
        årsavregning(id = 50, Behandlingsresultattyper.HENLEGGELSE_BORTFALT)
        stubPersoner(person(1, perioder = listOf(periode(FOM, TOM, publisertFor = ÅR.toString()))))

        val svar = sjekk()

        svar.utfall shouldBe SakssjekkUtfall.SKULLE_HATT_AARSAVREGNING
        svar.forklaring shouldContain "henlagt årsavregning for $ÅR (behandling 50)"
        svar.forklaring shouldContain "ingen årsavregning for $ÅR som ikke er henlagt"
        svar.nesteSteg shouldContain "hoppOverSakerMedAarsavregning"
        svar.aarsavregninger.single().resultattype shouldBe "HENLEGGELSE_BORTFALT"
    }

    /**
     * Kjøringen av skattehendelser avviser en ekte kjøring med gjelderAar uten hoppOverSakerMedAarsavregning,
     * så bare en liste med skattehendelser tar saken.
     */
    @Test
    fun `henlagt årsavregning gir et nesteSteg som kjøringen av skattehendelser godtar, både simulert og ekte`() {
        skattepliktigVedtak()
        årsavregning(id = 50, Behandlingsresultattyper.HENLEGGELSE)
        stubPersoner(person(1, perioder = listOf(periode(FOM, TOM, publisertFor = ÅR.toString()))))
        val controller = SkattepliktigeAarsavregningKjoeringController(mockk(relaxed = true), mockk())

        val nesteSteg = sjekk().nesteSteg
        val felter = Regex("""(\w+)=(<[^>]+>|\w+)""").findAll(nesteSteg).map { it.groupValues[1] to it.groupValues[2] }.toList()
        fun felt(navn: String) = felter.filter { it.first == navn }.map { it.second }
        fun forespørsel(skarp: Boolean) = SkattehendelseRunRequest(
            skattehendelser = felt("gjelderPeriode").map { SkattehendelseItem(it, FNR) },
            skarp = skarp,
            maksAntall = if (skarp) felt("maksAntall").singleOrNull()?.let { it.toIntOrNull() ?: 1 } else null,
            hoppOverSakerMedAarsavregning = felt("hoppOverSakerMedAarsavregning").single().toBooleanStrict(),
        )

        assertSoftly {
            controller.run(forespørsel(skarp = false)).statusCode shouldBe HttpStatus.OK
            controller.run(forespørsel(skarp = true)).statusCode shouldBe HttpStatus.OK
            felter.map { it.first }.toSet() shouldBe
                setOf("identifikator", "gjelderPeriode", "hoppOverSakerMedAarsavregning", "skarp", "maksAntall")
            felt("gjelderPeriode") shouldBe listOf(ÅR.toString())
            felt("hoppOverSakerMedAarsavregning") shouldBe listOf("false")
            felt("skarp") shouldBe listOf("false", "true")
            felt("identifikator").single() shouldContain "/admin/person/1 "
            nesteSteg shouldContain "simuler først med skarp=false"
            nesteSteg shouldContain "alle personens saker for $ÅR"
            nesteSteg shouldContain "la saksbehandler opprette den"
        }
    }

    @Test
    fun `en feil per sak gir FEIL_I_OPPSLAG med maskert melding, og de andre sakene sjekkes`() {
        skattepliktigVedtak()
        stubPersoner()
        every { fagsakService.hentFagsak("MEL-2") } throws IllegalStateException("Fant ingen sak for $FNR")

        val svar = sakssjekk.sjekk(listOf("MEL-2", SAK), ÅR)

        svar.map { it.utfall } shouldBe listOf(SakssjekkUtfall.FEIL_I_OPPSLAG, SakssjekkUtfall.IKKE_REGISTRERT)
        svar.first().forklaring shouldContain "***"
        svar.first().forklaring shouldNotContain FNR
    }

    @Test
    fun `svaret har aldri ident eller aktør-id`() {
        skattepliktigVedtak()
        stubPersoner(person(1, perioder = listOf(periode(FOM, TOM, publisertFor = ÅR.toString()))))

        val svar = sjekk().toString()

        assertSoftly {
            svar shouldNotContain FNR
            svar shouldNotContain DNR
            svar shouldNotContain AKTØR_ID
        }
    }

    @Test
    fun `fødselsnummer limt inn som saksnummer og identer i en feilmelding havner verken i svaret eller i loggen`() {
        skattepliktigVedtak()
        every { fagsakService.hentFagsak(SAKSNUMMER_SOM_ER_FNR) } returns sak
        every { persondataService.hentFolkeregisteridenterMedHistorikk(AKTØR_ID) } throws
            IllegalStateException("Feil for $FNR og $AKTØR_ID")

        withLogAppender<SkattepliktigSakssjekk> { logger ->
            val svar = sakssjekk.sjekk(listOf(SAKSNUMMER_SOM_ER_FNR), ÅR).single()

            svar.utfall shouldBe SakssjekkUtfall.FEIL_I_OPPSLAG
            val logg = logger.list.joinToString("\n") { hendelse ->
                hendelse.formattedMessage + (hendelse.throwableProxy?.let { ThrowableProxyUtil.asString(it) } ?: "")
            }
            assertSoftly {
                listOf(SAKSNUMMER_SOM_ER_FNR, FNR, AKTØR_ID).forEach { ident ->
                    svar.toString() shouldNotContain ident
                    logg shouldNotContain ident
                }
                logg shouldContain "IllegalStateException"
            }
        }
    }

    private fun sjekk(): Sakssjekk = sakssjekk.sjekk(listOf(SAK), ÅR).single()

    private fun verifiserIngenEksterneKall() {
        verify(exactly = 0) { persondataService.hentFolkeregisteridenterMedHistorikk(any()) }
        verify(exactly = 0) { skattehendelserClient.slåOppPersoner(any(), any()) }
    }

    private fun lagSak(type: Sakstyper = Sakstyper.FTRL, status: Saksstatuser = Saksstatuser.LOVVALG_AVKLART) {
        sak = Fagsak.forTest {
            saksnummer = SAK
            this.type = type
            tema = Sakstemaer.TRYGDEAVGIFT
            status(status)
            medBruker { aktørId = AKTØR_ID }
        }
        every { fagsakService.hentFagsak(SAK) } returns sak
    }

    /** Skattepliktig med avgift til Nav: verken IKKE_TIL_NAV eller IKKE_SKATTEPLIKTIG. */
    private fun skattepliktigVedtak(
        id: Long = 1,
        fom: String = FOM,
        tom: String = TOM,
        vedtaksdato: String = "2025-02-01",
        innvilgelse: InnvilgelsesResultat = InnvilgelsesResultat.INNVILGET,
    ) = vedtak(id, vedtaksdato) {
        medlemskapsperiode(fom, tom, innvilgelse, medTrygdeavgift = false) {
            trygdeavgiftsperiode(fom, tom) {
                grunnlagSkatteforholdTilNorge { skatteplikttype = Skatteplikttype.SKATTEPLIKTIG }
            }
        }
    }

    private fun vedtak(
        id: Long,
        vedtaksdato: String = "2025-02-01",
        init: BehandlingsresultatTestFactory.Builder.() -> Unit,
    ): Behandlingsresultat {
        val tidspunkt = LocalDate.parse(vedtaksdato).atStartOfDay().toInstant(ZoneOffset.UTC)
        return lagTidligereBehandlingsresultat {
            this.id = id
            behandling {
                this.id = id
                status = Behandlingsstatus.AVSLUTTET
                fagsak = sak
            }
            registrertDato = tidspunkt
            vedtakMetadata { this.vedtaksdato = tidspunkt }
            init()
        }.also { every { behandlingsresultatService.hentBehandlingsresultat(id) } returns it }
    }

    private fun årsavregning(id: Long, resultattype: Behandlingsresultattyper, status: Behandlingsstatus = Behandlingsstatus.AVSLUTTET) {
        val behandling = Behandling.forTest {
            this.id = id
            fagsak = sak
            type = Behandlingstyper.ÅRSAVREGNING
            this.status = status
        }
        every { behandlingsresultatService.hentBehandlingsresultat(id) } returns Behandlingsresultat.forTest {
            this.id = id
            this.behandling = behandling
            type = resultattype
            årsavregning { aar = ÅR }
        }
    }

    private fun stubPersoner(vararg personer: PersonoppslagRad) {
        every { skattehendelserClient.slåOppPersoner(ÅR, any()) } returns personer.toList()
    }

    private fun person(
        personId: Long,
        gjeldende: Boolean = true,
        perioder: List<PersonoppslagPeriode> = listOf(periode(FOM, TOM)),
        medInntekt: List<String> = emptyList(),
        slettet: List<String> = emptyList(),
        sigrun: Boolean? = false,
    ) = PersonoppslagRad(personId, gjeldende, sigrun, perioder, medInntekt, slettet)

    private fun periode(fom: String, tom: String, publisertFor: String? = null) = PersonoppslagPeriode(
        LocalDate.parse(fom),
        LocalDate.parse(tom),
        listOfNotNull(publisertFor?.let { PersonoppslagPublisering(it, PUBLISERT) }),
    )

    companion object {
        const val ÅR = 2025
        const val SAK = "MEL-717918"
        const val FOM = "2025-01-01"
        const val TOM = "2025-12-31"
        const val AKTØR_ID = "1000012345678"
        const val FNR = "12345678901"
        const val DNR = "41234567890"
        const val SAKSNUMMER_SOM_ER_FNR = "23456789012"
        val PUBLISERT: LocalDateTime = LocalDateTime.parse("2026-05-04T03:02:01")
    }
}
