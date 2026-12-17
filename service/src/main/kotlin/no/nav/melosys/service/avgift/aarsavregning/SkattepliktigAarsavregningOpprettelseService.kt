package no.nav.melosys.service.avgift.aarsavregning

import mu.KotlinLogging
import no.nav.melosys.domain.Behandling
import no.nav.melosys.domain.Fagsak
import no.nav.melosys.domain.kodeverk.Aktoersroller
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsaarsaktyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsstatus
import no.nav.melosys.exception.TekniskException
import no.nav.melosys.saksflytapi.ProsessinstansService
import no.nav.melosys.service.avgift.TrygdeavgiftMottakerService
import no.nav.melosys.service.behandling.BehandlingService
import no.nav.melosys.service.behandling.BehandlingsresultatService
import no.nav.melosys.service.sak.FagsakService
import no.nav.melosys.service.sak.FagsakService.UGYLDIGE_SAKSSTATUSER_FOR_TRYGDEAVGIFT
import org.springframework.stereotype.Service
import java.util.UUID

private val log = KotlinLogging.logger { }

/**
 * Avgjør om en skattepliktig sak skal få en årsavregning for et gitt år, og utfører den.
 *
 * Brukes av to flyter: [SkattehendelserConsumer], som får én skattehendelse om gangen fra Kafka,
 * og kjøringsverktøyet i `skattepliktig`, som kjører de samme vurderingene i batch mot en liste
 * med hendelser. Logikken ligger her for at de to skal svare likt på samme sak.
 *
 * Klassen deltar i kallerens transaksjon og har ingen egen.
 */
@Service
class SkattepliktigAarsavregningOpprettelseService(
    private val prosessinstansService: ProsessinstansService,
    private val fagsakService: FagsakService,
    private val behandlingService: BehandlingService,
    private val behandlingsresultatService: BehandlingsresultatService,
    private val årsavregningService: ÅrsavregningService,
    private val trygdeavgiftMottakerService: TrygdeavgiftMottakerService,
) {

    /**
     * Sakene på aktøren der trygdeavgiften for [år] skal betales til Nav, og der det siste vedtaket
     * med avgiftspliktige perioder har en innvilget periode i [år].
     *
     * @param onSakFeilet kalles når oppslaget på én sak kaster, og saken utelates i stedet for at
     *   hele kallet ryker. Uten callback propagerer kastet.
     */
    fun finnSakerMedTrygdeavgift(
        aktørId: String,
        år: Int,
        onSakFeilet: ((Fagsak, Exception) -> Unit)? = null,
    ): List<Fagsak> =
        fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, aktørId)
            .filter { fagsak ->
                if (onSakFeilet == null) {
                    skalBetalesTilNav(fagsak, år)
                } else {
                    try {
                        skalBetalesTilNav(fagsak, år)
                    } catch (e: Exception) {
                        onSakFeilet(fagsak, e)
                        false
                    }
                }
            }

    private fun skalBetalesTilNav(fagsak: Fagsak, år: Int): Boolean {
        val vurdering = vurderSkalBetalesTilNav(fagsak, år)
        if (vurdering.grunn == SkalBetalesTilNavGrunn.SISTE_VEDTAK_DEKKER_IKKE_AARET) {
            log.info {
                "Sak ${fagsak.saksnummer} velges ikke for $år: siste vedtak med avgiftspliktige perioder " +
                    "(behandling ${vurdering.gjeldende?.sisteBehandlingsresultatMedAvgiftspliktigPeriode?.behandling?.id}) " +
                    "har ingen innvilget periode i året"
            }
        }
        return vurdering.grunn == SkalBetalesTilNavGrunn.TIL_NAV
    }

    /**
     * Det siste vedtaket med avgiftspliktige perioder, slik
     * [ÅrsavregningService.hentGjeldendeBehandlingsresultaterForÅrsavregning] velger det, må dekke året.
     * Har et nyere vedtak, som et delvis opphør eller en ny vurdering, kuttet perioden før året, skal ikke
     * et eldre vedtak gi årsavregning for det (MELOSYS-8394).
     *
     * Saksstatusen sjekkes her, fordi oppslaget gir null både for en saksstatus som utelukker saken og når
     * saken ikke har vedtak.
     */
    internal fun vurderSkalBetalesTilNav(fagsak: Fagsak, år: Int): SkalBetalesTilNavVurdering {
        if (fagsak.status in UGYLDIGE_SAKSSTATUSER_FOR_TRYGDEAVGIFT) {
            return SkalBetalesTilNavVurdering(SkalBetalesTilNavGrunn.SAKSSTATUS_UTELUKKER)
        }
        val gjeldende = årsavregningService.hentGjeldendeBehandlingsresultaterForÅrsavregning(fagsak.saksnummer, år)
            ?: return SkalBetalesTilNavVurdering(SkalBetalesTilNavGrunn.INGEN_VEDTAK_MED_AVGIFT)
        val sisteMedAvgift = gjeldende.sisteBehandlingsresultatMedAvgift
            ?: return SkalBetalesTilNavVurdering(SkalBetalesTilNavGrunn.INGEN_VEDTAK_MED_AVGIFT, gjeldende)
        val sisteMedAvgiftspliktigPeriode = gjeldende.sisteBehandlingsresultatMedAvgiftspliktigPeriode
        if (sisteMedAvgiftspliktigPeriode?.harInnvilgetAvgiftspliktigPeriodeSomOverlapperMedÅr(år) != true) {
            return SkalBetalesTilNavVurdering(SkalBetalesTilNavGrunn.SISTE_VEDTAK_DEKKER_IKKE_AARET, gjeldende)
        }
        val grunn = if (trygdeavgiftMottakerService.skalBetalesTilNav(sisteMedAvgift)) SkalBetalesTilNavGrunn.TIL_NAV
        else SkalBetalesTilNavGrunn.IKKE_TIL_NAV
        return SkalBetalesTilNavVurdering(grunn, gjeldende)
    }

    /**
     * Den aktive årsavregningsbehandlingen for [gjelderÅr], eller null hvis saken ikke har noen.
     *
     * Behandlinger uten årsavregningsrad gir ingen årsmatch. Kaster ved flere aktive treff for året.
     */
    fun finnAktivÅrsavregningBehandling(fagsak: Fagsak, gjelderÅr: Int): Behandling? {
        val årsavregninger = fagsak.hentAktiveÅrsavregninger()
            .filter { årFor(it) == gjelderÅr }

        return when {
            årsavregninger.isEmpty() -> {
                log.info("Fant ingen aktive årsavregninger for år $gjelderÅr")
                null
            }

            årsavregninger.size > 1 ->
                throw TekniskException("Flere aktive årsavregninger funnet for sak: ${fagsak.saksnummer} og år: $gjelderÅr")

            else -> {
                log.info("Fant aktiv årsavregning for ${fagsak.saksnummer} og år $gjelderÅr")
                årsavregninger.single()
            }
        }
    }

    /** Teller med alle statuser, også avsluttet. Behandlinger uten år teller ikke. */
    fun harÅrsavregningForÅr(fagsak: Fagsak, gjelderÅr: Int): Boolean =
        fagsak.hentAlleÅrsavregninger().any { årFor(it) == gjelderÅr }

    /** Teller med alle statuser, også avsluttet. Behandlinger uten år er ikke med. */
    fun finnÅrsavregningerForÅr(fagsak: Fagsak, gjelderÅr: Int): List<Behandling> =
        fagsak.hentAlleÅrsavregninger().filter { årFor(it) == gjelderÅr }

    private fun årFor(årsavregningsbehandling: Behandling): Int? {
        val behandlingsresultat = behandlingsresultatService.hentBehandlingsresultat(årsavregningsbehandling.id)
        return behandlingsresultat.årsavregning?.aar
    }

    /**
     * `sendInnhentingsbrev = true`: saken skal ha brevet «Innhenting av inntektsopplysninger».
     */
    fun opprettProsessinstans(saksnummer: String, gjelderPeriode: String): UUID =
        prosessinstansService.opprettArsavregningsBehandlingProsessflyt(
            saksnummer,
            gjelderPeriode,
            Behandlingsaarsaktyper.MELDING_FRA_SKATT,
            true,
        )

    /**
     * Setter behandlingen til VURDER_DOKUMENT, men bare hvis den fortsatt står i [forventetStatus]
     * — statusen kalleren observerte. Uten sjekken kastes en behandling en saksbehandler har
     * flyttet videre, for eksempel til IVERKSETTER_VEDTAK, tilbake til VURDER_DOKUMENT. Å gjenta
     * inngangsbetingelsen (aktiv, ikke OPPRETTET) hjelper ikke: den er sann for nettopp de
     * statusene saksbehandleren flytter til.
     *
     * Sjekken er bare en ekte re-lesing for kallere som skriver i en egen transaksjon
     * (`REQUIRES_NEW`); leser og skriver kalleren i samme transaksjon, gir oppslaget normalt samme
     * entitet, og sammenligningen kan ikke slå ut. Den er uansett ikke atomisk — Behandling har
     * ingen `@Version`, og UPDATE-en er ikke betinget på status i SQL-en.
     *
     * Rå `status`-setting framfor `endreStatus` er bevisst: en ny skattemelding på en åpen
     * årsavregning skal ikke trigge svarfrist- eller oppgavelogikk.
     */
    fun settStatusVurderDokument(behandlingId: Long, forventetStatus: Behandlingsstatus): StatusBumpResultat {
        val behandling = behandlingService.hentBehandling(behandlingId)
        if (behandling.status != forventetStatus) {
            log.info {
                "Hopper over statusoppdatering for behandling $behandlingId — status er nå " +
                    "${behandling.status}, den observerte var $forventetStatus"
            }
            return StatusBumpResultat(oppdatert = false, faktiskStatus = behandling.status)
        }
        log.info { "Oppdaterer status fra ${behandling.status} til VURDER_DOKUMENT for behandling $behandlingId" }
        behandling.status = Behandlingsstatus.VURDER_DOKUMENT
        behandlingService.lagre(behandling)
        return StatusBumpResultat(oppdatert = true, faktiskStatus = Behandlingsstatus.VURDER_DOKUMENT)
    }

    /** @property faktiskStatus statusen behandlingen hadde da den ble lest på nytt. */
    data class StatusBumpResultat(val oppdatert: Boolean, val faktiskStatus: Behandlingsstatus)
}

internal enum class SkalBetalesTilNavGrunn {
    SAKSSTATUS_UTELUKKER,
    INGEN_VEDTAK_MED_AVGIFT,
    SISTE_VEDTAK_DEKKER_IKKE_AARET,
    IKKE_TIL_NAV,
    TIL_NAV,
}

/** [gjeldende] er null når saksstatusen utelukker saken, eller når saken ikke har vedtak. */
internal data class SkalBetalesTilNavVurdering(
    val grunn: SkalBetalesTilNavGrunn,
    val gjeldende: GjeldendeBehandlingsresultaterForÅrsavregning? = null,
)
