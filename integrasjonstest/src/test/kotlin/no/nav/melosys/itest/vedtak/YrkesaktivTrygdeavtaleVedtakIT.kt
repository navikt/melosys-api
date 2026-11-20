package no.nav.melosys.itest.vedtak

import com.github.tomakehurst.wiremock.client.WireMock
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import no.nav.melosys.domain.Lovvalgsperiode
import no.nav.melosys.domain.avgift.Inntektsperiode
import no.nav.melosys.domain.avgift.Penger
import no.nav.melosys.domain.avgift.SkatteforholdTilNorge
import no.nav.melosys.domain.kodeverk.*
import no.nav.melosys.domain.kodeverk.behandlinger.*
import no.nav.melosys.domain.kodeverk.lovvalgsbestemmelser.trygdeavtale.Lovvalgsbestemmelser_trygdeavtale_us
import no.nav.melosys.domain.mottatteopplysninger.data.Periode
import no.nav.melosys.domain.mottatteopplysninger.data.Soeknadsland
import no.nav.melosys.itest.AvgiftFaktureringTestBase
import no.nav.melosys.repository.BehandlingRepository
import no.nav.melosys.saksflytapi.domain.ProsessType
import no.nav.melosys.service.LovvalgsperiodeService
import no.nav.melosys.service.avgift.TrygdeavgiftsberegningService
import no.nav.melosys.service.avklartefakta.AvklartefaktaDto
import no.nav.melosys.service.avklartefakta.AvklartefaktaService
import no.nav.melosys.service.behandling.BehandlingsresultatService
import no.nav.melosys.service.mottatteopplysninger.MottatteOpplysningerService
import no.nav.melosys.service.saksopplysninger.OppfriskSaksopplysningerService
import no.nav.melosys.service.vedtak.FattVedtakRequest
import no.nav.melosys.service.vedtak.VedtaksfattingFasade
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.LocalDate

class YrkesaktivTrygdeavtaleVedtakIT(
    @Autowired private val avklartefaktaService: AvklartefaktaService,
    @Autowired private val behandlingsresultatService: BehandlingsresultatService,
    @Autowired private val behandlingRepository: BehandlingRepository,
    @Autowired private val mottatteOpplysningerService: MottatteOpplysningerService,
    @Autowired private val lovvalgsperiodeService: LovvalgsperiodeService,
    @Autowired private val oppfriskSaksopplysningerService: OppfriskSaksopplysningerService,
    @Autowired private val trygdeavgiftsberegningService: TrygdeavgiftsberegningService,
    @Autowired private val vedtaksfattingFasade: VedtaksfattingFasade,
) : AvgiftFaktureringTestBase(TrygdeavgiftsberegningTransformer()) {

    override val fakturaserieReferanse: String = "01JTRYGDEAVTALEFAKTURASERIE"
    private val periodeFom = LocalDate.of(LocalDate.now().year, 1, 1)
    private val periodeTom = LocalDate.of(LocalDate.now().year, 12, 31)

    @Test
    fun `yrkesaktiv vedtak - trygdeavtale - oppretter fakturaserie for trygdeavgift`() {
        val behandling = journalførOgVentTilProsesserErFerdige(
            defaultJournalføringDto().apply {
                fagsak.sakstype = Sakstyper.TRYGDEAVTALE.kode
                fagsak.sakstema = Sakstemaer.MEDLEMSKAP_LOVVALG.kode
                behandlingstypeKode = Behandlingstyper.FØRSTEGANG.kode
                behandlingstemaKode = Behandlingstema.YRKESAKTIV.kode
            },
            mapOf(
                ProsessType.JFR_NY_SAK_BRUKER to 1,
                ProsessType.OPPRETT_OG_DISTRIBUER_BREV to 1
            )
        ).behandling.shouldNotBeNull()

        val mottatteOpplysningerData =
            mottatteOpplysningerService.hentEllerOpprettMottatteOpplysninger(behandling.id, true)
                .shouldNotBeNull()
                .mottatteOpplysningerData.apply {
                    periode = Periode(periodeFom, periodeTom)
                    soeknadsland = Soeknadsland(listOf(Land_iso2.US.kode), false)
                }
        mottatteOpplysningerService.oppdaterMottatteOpplysninger(behandling.id, mottatteOpplysningerData.toJsonNode)
        oppfriskSaksopplysningerService.oppdaterRegisteropplysningerOgTilbakestillBehandlingsresultat(behandling.id, false)

        val virksomhet = AvklartefaktaDto(listOf("TRUE"), "VIRKSOMHET").apply {
            avklartefaktaType = Avklartefaktatyper.VIRKSOMHET
            subjektID = "999999999"
            begrunnelseKoder = emptyList()
            begrunnelseFritekst = null
        }
        avklartefaktaService.lagreAvklarteFakta(behandling.id, setOf(virksomhet))

        lovvalgsperiodeService.lagreLovvalgsperioder(behandling.id, listOf(Lovvalgsperiode().apply {
            innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
            bestemmelse = Lovvalgsbestemmelser_trygdeavtale_us.USA_ART5_1
            lovvalgsland = Land_iso2.NO
            medlemskapstype = Medlemskapstyper.PLIKTIG
            dekning = Trygdedekninger.FULL_DEKNING_FTRL
            fom = periodeFom
            tom = periodeTom
        }))

        trygdeavgiftsberegningService.beregnOgLagreTrygdeavgift(
            behandling.id,
            listOf(SkatteforholdTilNorge().apply {
                fomDato = periodeFom
                tomDato = periodeTom
                skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
            }),
            listOf(Inntektsperiode().apply {
                fomDato = periodeFom
                tomDato = periodeTom
                type = Inntektskildetype.INNTEKT_FRA_UTLANDET
                isArbeidsgiversavgiftBetalesTilSkatt = false
                avgiftspliktigMndInntekt = Penger(10000.toBigDecimal())
            })
        ).shouldHaveSize(1).single().harAvgift() shouldBe true

        val vedtakRequest = FattVedtakRequest.Builder()
            .medBehandlingsresultatType(Behandlingsresultattyper.FASTSATT_LOVVALGSLAND)
            .medVedtakstype(Vedtakstyper.FØRSTEGANGSVEDTAK)
            .medBestillersId("komponent test")
            .build()

        executeAndWait(
            mapOf(
                ProsessType.IVERKSETT_VEDTAK_TRYGDEAVTALE to 1,
                ProsessType.OPPRETT_OG_DISTRIBUER_BREV to 1
            )
        ) {
            vedtaksfattingFasade.fattVedtak(behandling.id, vedtakRequest)
        }

        mockServer.verify(
            1,
            WireMock.postRequestedFor(WireMock.urlEqualTo("/fakturaserier"))
                .withRequestBody(WireMock.matchingJsonPath("$.intervall", WireMock.equalTo("KVARTAL")))
                .withRequestBody(WireMock.matchingJsonPath("$.perioder.length()", WireMock.equalTo("1")))
        )
        behandlingsresultatService.hentBehandlingsresultat(behandling.id)
            .fakturaserieReferanse shouldBe fakturaserieReferanse
        behandlingRepository.findById(behandling.id).orElse(null)
            .shouldNotBeNull().apply {
                withClue("Behandlingsstatus skal være AVSLUTTET") {
                    status shouldBe Behandlingsstatus.AVSLUTTET
                }
            }
    }
}
