package no.nav.melosys.service.avgift.aarsavregning.skattepliktig

import mu.KotlinLogging
import no.nav.melosys.domain.Behandlingsresultat
import no.nav.melosys.domain.Fagsak
import no.nav.melosys.domain.kodeverk.Skatteplikttype
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsresultattyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsstatus
import no.nav.melosys.exception.FunksjonellException
import no.nav.melosys.integrasjon.skattehendelser.IdentForOppslag
import no.nav.melosys.integrasjon.skattehendelser.PersonoppslagRad
import no.nav.melosys.integrasjon.skattehendelser.SkattehendelserClient
import no.nav.melosys.service.avgift.aarsavregning.SkalBetalesTilNavGrunn
import no.nav.melosys.service.avgift.aarsavregning.SkattepliktigAarsavregningOpprettelseService
import no.nav.melosys.service.avgift.aarsavregning.ikkeskattepliktig.ÅrsavregningIkkeSkattepliktigeFinner
import no.nav.melosys.service.avgift.alleSkatteforhold
import no.nav.melosys.service.behandling.BehandlingsresultatService
import no.nav.melosys.service.persondata.PersondataService
import no.nav.melosys.service.sak.FagsakService
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.UnexpectedRollbackException
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDate
import java.time.LocalDateTime

private val log = KotlinLogging.logger { }

private val HENLAGT = setOf(Behandlingsresultattyper.HENLEGGELSE, Behandlingsresultattyper.HENLEGGELSE_BORTFALT)

/**
 * Sier hvorfor en skattepliktig sak mangler årsavregning for et år, og hva neste steg er. Lesende.
 * Kalles bare fra `/admin/`, der kallene videre til PDL og melosys-skattehendelser går med systemtoken.
 */
@Component
class SkattepliktigSakssjekk(
    private val fagsakService: FagsakService,
    private val behandlingsresultatService: BehandlingsresultatService,
    private val opprettelseService: SkattepliktigAarsavregningOpprettelseService,
    private val ikkeSkattepliktigeFinner: ÅrsavregningIkkeSkattepliktigeFinner,
    private val persondataService: PersondataService,
    private val skattehendelserClient: SkattehendelserClient,
    transactionManager: PlatformTransactionManager,
) {
    // Én transaksjon per sak, så kallene mot PDL og melosys-skattehendelser ikke holder en databasetilkobling.
    private val lesetransaksjon = TransactionTemplate(transactionManager).apply { isReadOnly = true }

    fun sjekk(saksnumre: List<String>, år: Int): List<Sakssjekk> =
        saksnumre.map { sjekkSak(it, år) }.also { svar ->
            log.info { "Sakssjekk for $år: ${svar.size} saker, ${svar.groupingBy { it.utfall }.eachCount()}" }
        }

    private fun sjekkSak(saksnummer: String, år: Int): Sakssjekk {
        var sak: LestSak? = null
        return try {
            val lest = lesSak(saksnummer, år).also { sak = it }
            val avgjort = lest.avgjort
            if (avgjort != null) {
                lest.svar(avgjort)
            } else {
                val personer = slåOppPersoner(checkNotNull(lest.aktørId), år)
                lest.svar(vurderPersoner(personer, år, lest), personer)
            }
        } catch (e: Exception) {
            log.warn { "Sakssjekk feilet: sak=${maskert(saksnummer)}, år=$år, ${e.javaClass.name}: ${maskertFeilmelding(e)}" }
            (sak ?: LestSak(saksnummer, år)).svar(
                Vurdering(
                    SakssjekkUtfall.FEIL_I_OPPSLAG,
                    "Oppslaget feilet: ${maskertFeilmelding(e)}",
                    "Se loggen i melosys-api for saken, og kjør sakssjekken igjen.",
                )
            )
        }
    }

    // Et unntak som slipper ut av lambdaen, gir rollback og kastes videre uendret. UnexpectedRollbackException kommer bare
    // når et kall gjennom en transaksjonsproxy kastet og unntaket ble fanget inne i lambdaen: da er transaksjonen merket
    // rollback-only selv om lesingen fullførte. Lesingen har ingenting å rulle tilbake, så resultatet brukes likevel.
    private fun lesSak(saksnummer: String, år: Int): LestSak {
        var lest: LestSak? = null
        try {
            lesetransaksjon.executeWithoutResult { lest = lesSakITransaksjon(saksnummer, år) }
        } catch (e: UnexpectedRollbackException) {
            return lest ?: throw e
        }
        return checkNotNull(lest)
    }

    // Alt som lastes lat, blant annet grunnlagListe på trygdeavgiftsperiodene, må leses her.
    private fun lesSakITransaksjon(saksnummer: String, år: Int): LestSak {
        val fagsak = fagsakService.hentFagsak(saksnummer)
        val årsavregninger = opprettelseService.finnÅrsavregningerForÅr(fagsak, år).map {
            LestÅrsavregning(it.id, it.status, behandlingsresultatService.hentBehandlingsresultat(it.id).type)
        }
        val ikkeHenlagt = årsavregninger.filter { it.resultattype !in HENLAGT }
        if (ikkeHenlagt.isNotEmpty()) {
            return LestSak(
                saksnummer, år, årsavregninger,
                avgjort = Vurdering(
                    SakssjekkUtfall.HAR_AARSAVREGNING,
                    "Saken har en årsavregning for $år som ikke er henlagt (behandling ${ikkeHenlagt.ider()})",
                    "Ingen.",
                ),
            )
        }

        val vurdering = opprettelseService.vurderSkalBetalesTilNav(fagsak, år)
        val sisteMedAvgift = vurdering.gjeldende?.sisteBehandlingsresultatMedAvgift
        val sisteMedAvgiftspliktigPeriode = vurdering.gjeldende?.sisteBehandlingsresultatMedAvgiftspliktigPeriode
        val avgjort = when (vurdering.grunn) {
            SkalBetalesTilNavGrunn.SAKSSTATUS_UTELUKKER -> Vurdering(
                SakssjekkUtfall.SAKSSTATUS_UTELUKKER,
                "Saksstatusen er ${fagsak.status}",
                "Ingen; verken kjøringen av skattehendelser (`POST /admin/aarsavregninger/saker/skattepliktige/run` i " +
                    "melosys-api) eller mottaket av skattehendelser fra Kafka i melosys-api tar saker med denne statusen.",
            )

            SkalBetalesTilNavGrunn.INGEN_VEDTAK_MED_AVGIFT -> Vurdering(
                SakssjekkUtfall.INGEN_VEDTAK_MED_AVGIFT,
                "Saken har ingen avsluttet behandling med avgift for $år",
                "Ingen; saken skal ikke ha årsavregning for året.",
            )

            SkalBetalesTilNavGrunn.SISTE_VEDTAK_DEKKER_IKKE_AARET -> Vurdering(
                SakssjekkUtfall.SISTE_VEDTAK_DEKKER_IKKE_AARET,
                "Det nyeste vedtaket med avgiftspliktige perioder (behandling ${sisteMedAvgiftspliktigPeriode?.behandling?.id}) " +
                    "har ingen innvilget avgiftspliktig periode i $år",
                "Ingen; fag har avgjort at et eldre vedtak ikke gir årsavregning for året når et nyere vedtak ikke dekker året.",
            )

            SkalBetalesTilNavGrunn.IKKE_TIL_NAV -> Vurdering(
                SakssjekkUtfall.IKKE_TIL_NAV,
                "Det nyeste vedtaket med avgift (behandling ${sisteMedAvgift?.behandling?.id}) gir avgift bare til " +
                    "Skatteetaten, regnet på alle trygdeavgiftsperiodene i vedtaket, ikke bare årets",
                "Ingen.",
            )

            SkalBetalesTilNavGrunn.TIL_NAV -> vurderSkatteplikt(fagsak, checkNotNull(sisteMedAvgiftspliktigPeriode), år, årsavregninger)
        }

        return LestSak(
            saksnummer, år, årsavregninger,
            sisteVedtakMedAvgiftBehandlingId = sisteMedAvgift?.behandling?.id,
            sisteVedtakMedAvgiftspliktigPeriodeBehandlingId = sisteMedAvgiftspliktigPeriode?.behandling?.id,
            avgjort = avgjort,
            aktørId = if (avgjort == null) fagsak.finnBrukersAktørID() ?: throw FunksjonellException("Saken har ingen bruker") else null,
        )
    }

    private fun vurderSkatteplikt(
        fagsak: Fagsak,
        sisteMedAvgiftspliktigPeriode: Behandlingsresultat,
        år: Int,
        årsavregninger: List<LestÅrsavregning>,
    ): Vurdering? {
        val behandlingId = sisteMedAvgiftspliktigPeriode.behandling?.id
        if (sisteMedAvgiftspliktigPeriode.erIkkeSkattepliktigI(år)) {
            val batchenTarIkkeSaken = listOfNotNull(
                "saken har en henlagt årsavregning for året".takeIf { årsavregninger.isNotEmpty() },
                "vedtaket har en skattepliktig trygdeavgiftsperiode"
                    .takeIf { ikkeSkattepliktigeFinner.harSkattepliktigPeriode(sisteMedAvgiftspliktigPeriode) },
            )
            return Vurdering(
                SakssjekkUtfall.IKKE_SKATTEPLIKTIG,
                "Avgiften går til Nav, men alle skatteforhold på trygdeavgiftsperiodene i $år i det nyeste vedtaket " +
                    "med avgiftspliktige perioder (behandling $behandlingId) er ikke-skattepliktige",
                if (batchenTarIkkeSaken.isEmpty()) "Batchen for ikke-skattepliktige (`POST /admin/aarsavregninger/saker/" +
                    "ikke-skattepliktige/finn`) tar saken hvis den også oppfyller batchens øvrige vilkår."
                else "Meld saken til fag: batchen for ikke-skattepliktige (`POST /admin/aarsavregninger/saker/" +
                    "ikke-skattepliktige/finn`) tar den ikke, fordi ${batchenTarIkkeSaken.joinToString(" og ")}.",
            )
        }
        if (!fagsak.erSakstypeFtrl()) {
            return fangesIkke("Saken er ${fagsak.type}, og melosys-skattehendelser registrerer bare personer fra FTRL-vedtak")
        }
        // Samme filter som vedtaksmeldingen i melosys-skattehendelser: bare innvilgede perioder med fom og tom.
        val registreres = sisteMedAvgiftspliktigPeriode.medlemskapsperioder.any { periode ->
            val fom = periode.fom
            val tom = periode.tom
            periode.erInnvilget() && fom != null && tom != null && harTreff(fom, tom, år)
        }
        if (!registreres) {
            return fangesIkke(
                "Det nyeste vedtaket med avgiftspliktige perioder (behandling $behandlingId) har ingen innvilget " +
                    "medlemskapsperiode med både fom og tom som dekker $år, og melosys-skattehendelser registrerer bare " +
                    "innvilgede perioder med fom og tom, så personen får ingen periode for året fra dette vedtaket"
            )
        }
        return null
    }

    private fun fangesIkke(forklaring: String) = Vurdering(
        SakssjekkUtfall.FANGES_IKKE_AV_SKATTEHENDELSER,
        forklaring,
        "Årsavregningen må opprettes manuelt; meld saken til fag.",
    )

    private fun slåOppPersoner(aktørId: String, år: Int): List<PersonoppslagRad> {
        val identer = persondataService.hentFolkeregisteridenterMedHistorikk(aktørId)
            .map { IdentForOppslag(it.ident(), gjeldende = it.historisk() != true) }
        if (identer.isEmpty()) throw FunksjonellException("Fant ingen folkeregisteridenter i PDL for brukeren på saken")
        return skattehendelserClient.slåOppPersoner(år, identer)
    }

    /**
     * Publiseringer telles på alle funnet personer. Periode og inntekt ses bare på personene som er lagret
     * på en gjeldende ident, fordi en hendelse fra Skatteetaten bare treffer personen på identen i hendelsen.
     */
    private fun vurderPersoner(personer: List<PersonoppslagRad>, år: Int, sak: LestSak): Vurdering {
        val årTekst = år.toString()
        if (personer.isEmpty()) {
            return Vurdering(
                SakssjekkUtfall.IKKE_REGISTRERT,
                "Ingen person i melosys-skattehendelser har noen av brukerens folkeregisteridenter",
                "Etterregistrer personen, og kjør sakssjekken igjen: et oppgjør som alt er publisert, leses ikke av seg selv.",
            )
        }

        val publiserte = personer.filter { p -> p.perioder.any { periode -> periode.publiseringer.any { it.inntektsaar == årTekst } } }
        if (publiserte.isNotEmpty()) {
            val sistePublisering = publiserte.flatMap { p -> p.perioder.flatMap { it.publiseringer } }
                .filter { it.inntektsaar == årTekst }.maxOf { it.sisteHendelseTid }
            return Vurdering(
                SakssjekkUtfall.SKULLE_HATT_AARSAVREGNING,
                "Personen er publisert for $år (siste publisering $sistePublisering), avgiften går " +
                    "til Nav, saken er skattepliktig og har ingen årsavregning for $år som ikke er henlagt; sjekk om " +
                    "publiseringen kom før vedtaket med avgift, og om bryteren MELOSYS_SKATTEHENDELSE_CONSUMER for " +
                    "mottaket av skattehendelser fra Kafka i melosys-api er på",
                "Start kjøringen av skattehendelser (`POST /admin/aarsavregninger/saker/skattepliktige/run` i melosys-api) " +
                    "for personen, eller finn ut hvorfor melosys-api ikke laget årsavregningen da den leste skattehendelsen fra Kafka." +
                    if (sak.henlagte.isEmpty()) " Kjøringen finner personen med gjelderAar=$år, aarFilter=INNTEKTSAAR og " +
                        "personIder=[${publiserte.personIder()}] (standardfilteret FOM_AAR tar bare personer med en periode " +
                        "som starter i $år); simuler først, og send så de samme feltene med skarp=true og " +
                        "maksAntall=<antall saker simuleringen ville endret>."
                    else " En ekte kjøring av skattehendelser med gjelderAar hopper over saken fordi den har en henlagt årsavregning " +
                        "for året, så send /run med skattehendelser=[{identifikator=<identen fra " +
                        "/admin/person/${publiserte.first().personId} i melosys-skattehendelser>, gjelderPeriode=$år}] og " +
                        "hoppOverSakerMedAarsavregning=false: simuler først med skarp=false, og kjør så med skarp=true og " +
                        "maksAntall=<antall saker simuleringen ville endret>. Kjøringen tar alle personens saker for $år og kan " +
                        "opprette årsavregninger på dem eller sette åpne årsavregninger til VURDER_DOKUMENT, så les " +
                        "simuleringen før den ekte kjøringen; alternativet er å la saksbehandler opprette den.",
            )
        }

        val påGjeldendeIdent = personer.filter { it.registrertPaaGjeldendeIdent }
        if (påGjeldendeIdent.isEmpty()) {
            return Vurdering(
                SakssjekkUtfall.REGISTRERT_PAA_UTGAATT_IDENT,
                "Ingen publisering for $år, og personen er bare registrert på en ident som ikke er gjeldende " +
                    "(personId ${personer.joinToString { it.personId.toString() }})",
                "Etterregistrer personen på gjeldende ident, og kjør sakssjekken igjen; hendelsene fra Skatteetaten " +
                    "treffer trolig bare gjeldende ident.",
            )
        }

        val medPeriode = påGjeldendeIdent.filter { p -> p.perioder.any { harTreff(it.fom, it.tom, år) } }
        if (medPeriode.isEmpty()) {
            return Vurdering(
                SakssjekkUtfall.PERIODE_IKKE_REGISTRERT,
                "Ingen publisering for $år, og ingen periode hos personId ${påGjeldendeIdent.joinToString { it.personId.toString() }} dekker året",
                "Etterregistrer perioden fra vedtaket, og kjør sakssjekken igjen.",
            )
        }

        val medInntekt = medPeriode.firstOrNull { årTekst in it.inntektsaarMedInntekt }
        if (medInntekt != null) {
            val ogsåSlettet = if (årTekst in medInntekt.inntektsaarSlettet) {
                " (året har også en rad der Sigrun har svart at inntekten er slettet)"
            } else ""
            return Vurdering(
                SakssjekkUtfall.INNTEKT_UTEN_PUBLISERING,
                "En periode dekker $år og ingen publisering er lagret, men personId ${medInntekt.personId} har " +
                    "lagret inntekt for året$ogsåSlettet; inntekten ble publisert før publiseringshistorikken kom 30.06.2025, " +
                    "eller sendingen til Kafka feilet før 10.11.2026 (til da ble inntekten lagret før sendingen)",
                "Send personen på Kafka igjen med ${kafkaEndepunkt(medInntekt.personId, år)} i melosys-skattehendelser. " +
                    "En kjøring av skattehendelser (`POST /admin/aarsavregninger/saker/skattepliktige/run` i melosys-api) " +
                    "med `gjelderAar` finner normalt ikke personen, fordi den bare henter personer med lagret publisering " +
                    "fra melosys-skattehendelser.",
            )
        }

        val ingenInntektLagret = "En periode hos personId ${medPeriode.personIder()} dekker $år, men ingen publisering " +
            "for året er lagret, og ingen inntekt for året er lagret hos ${if (medPeriode.size == 1) "den personen" else "de personene"}"
        val inntektUtenPeriode = påGjeldendeIdent.filter { it !in medPeriode && årTekst in it.inntektsaarMedInntekt }
            .takeIf { it.isNotEmpty() }
            ?.let { "; personId ${it.personIder()} har lagret inntekt for $år, men ingen periode som dekker året" }
            ?: ""

        val medSigrunInntekt = medPeriode.firstOrNull { it.sigrunHarInntektForAaret == true }
        if (medSigrunInntekt != null) {
            return Vurdering(
                SakssjekkUtfall.PUBLISERT_I_SIGRUN_IKKE_LEST,
                "$ingenInntektLagret, mens Sigrun har inntekt for året; oppgjøret ble trolig publisert før personen " +
                    "eller perioden ble registrert$inntektUtenPeriode",
                "Send personen på Kafka med ${kafkaEndepunkt(medSigrunInntekt.personId, år)} i melosys-skattehendelser.",
            )
        }

        // melosys-skattehendelser spør Sigrun nettopp for disse personene, så null betyr at oppslaget feilet.
        val sigrunFeilet = medPeriode.any { it.sigrunHarInntektForAaret == null }
        return Vurdering(
            SakssjekkUtfall.IKKE_PUBLISERT,
            "$ingenInntektLagret, og " +
                (if (sigrunFeilet) "Sigrun kunne ikke slås opp, så oppgjøret kan være upublisert, eller publisert " +
                    "før personen eller perioden ble registrert"
                else "Sigrun har ingen inntekt for året") + inntektUtenPeriode,
            "Venter på skatteoppgjøret; neste kjøring av skattehendelse-jobben i melosys-skattehendelser etter at " +
                "Skatteetaten har publisert oppgjøret, tar saken, så lenge jobben og mottaket av skattehendelser fra " +
                "Kafka i melosys-api er slått på." +
                if (sigrunFeilet) " Kjør sakssjekken igjen for å slå opp i Sigrun på nytt." else "",
        )
    }

    private fun kafkaEndepunkt(personId: Long, år: Int) = "`POST /admin/kafka/person/$personId?gjelderPeriode=$år`"

    private class Vurdering(val utfall: SakssjekkUtfall, val forklaring: String, val nesteSteg: String)

    /** Det som er lest i transaksjonen, som vanlige verdier. */
    private class LestSak(
        val saksnummer: String,
        val år: Int,
        val årsavregninger: List<LestÅrsavregning> = emptyList(),
        val sisteVedtakMedAvgiftBehandlingId: Long? = null,
        val sisteVedtakMedAvgiftspliktigPeriodeBehandlingId: Long? = null,
        /** Null når personoppslaget må avgjøre saken. */
        val avgjort: Vurdering? = null,
        val aktørId: String? = null,
    ) {
        val henlagte = årsavregninger.filter { it.resultattype in HENLAGT }

        fun svar(vurdering: Vurdering, personer: List<PersonoppslagRad> = emptyList()): Sakssjekk {
            val årTekst = år.toString()
            val henlagt = if (henlagte.isEmpty()) null else "saken har en henlagt årsavregning for $år (behandling ${henlagte.ider()})"
            return Sakssjekk(
                saksnummer = maskert(saksnummer),
                gjelderAar = år,
                utfall = vurdering.utfall,
                forklaring = listOfNotNull(vurdering.forklaring, henlagt).joinToString("; ") + ".",
                nesteSteg = vurdering.nesteSteg,
                personIder = personer.map { it.personId },
                perioderForAaret = personer.flatMap { person ->
                    person.perioder.mapNotNull { periode ->
                        val årets = periode.publiseringer.filter { it.inntektsaar == årTekst }
                        if (årets.isEmpty() && !harTreff(periode.fom, periode.tom, år)) return@mapNotNull null
                        SakssjekkPeriode(person.personId, periode.fom, periode.tom, årets.isNotEmpty(), årets.maxOfOrNull { it.sisteHendelseTid })
                    }
                },
                sigrunHarInntektForAaret = personer.associate { it.personId to it.sigrunHarInntektForAaret },
                aarsavregninger = årsavregninger.map { SakssjekkÅrsavregning(it.behandlingId, it.status.name, it.resultattype?.name) },
                sisteVedtakMedAvgiftBehandlingId = sisteVedtakMedAvgiftBehandlingId,
                sisteVedtakMedAvgiftspliktigPeriodeBehandlingId = sisteVedtakMedAvgiftspliktigPeriodeBehandlingId,
            )
        }
    }
}

// Som `Periode.harTreff` i melosys-skattehendelser: perioden har treff i året når den starter i eller før året og slutter i eller etter det.
private fun harTreff(fom: LocalDate, tom: LocalDate, år: Int) = fom.year <= år && tom.year >= år

private class LestÅrsavregning(val behandlingId: Long, val status: Behandlingsstatus, val resultattype: Behandlingsresultattyper?)

private fun List<LestÅrsavregning>.ider() = joinToString { it.behandlingId.toString() }

private fun List<PersonoppslagRad>.personIder() = joinToString { it.personId.toString() }

/**
 * Ikke-skattepliktig i året: minst én trygdeavgiftsperiode i året, og alle skatteforholdene på dem er
 * ikke-skattepliktige. Leser grunnlagListe, fordi grunnlagSkatteforholdTilNorge bare peker på det siste
 * skatteforholdet når 25 %-regelen eller minstebeløpet slår sammen inntekter.
 */
private fun Behandlingsresultat.erIkkeSkattepliktigI(år: Int): Boolean {
    val skatteforhold = trygdeavgiftsperioder.filter { it.overlapperMedÅr(år) }.flatMap { it.alleSkatteforhold() }
    return skatteforhold.isNotEmpty() && skatteforhold.all { it.skatteplikttype == Skatteplikttype.IKKE_SKATTEPLIKTIG }
}

enum class SakssjekkUtfall {
    HAR_AARSAVREGNING,
    SAKSSTATUS_UTELUKKER,
    INGEN_VEDTAK_MED_AVGIFT,
    SISTE_VEDTAK_DEKKER_IKKE_AARET,
    IKKE_TIL_NAV,
    IKKE_SKATTEPLIKTIG,
    FANGES_IKKE_AV_SKATTEHENDELSER,
    IKKE_REGISTRERT,
    REGISTRERT_PAA_UTGAATT_IDENT,
    PERIODE_IKKE_REGISTRERT,
    INNTEKT_UTEN_PUBLISERING,
    PUBLISERT_I_SIGRUN_IKKE_LEST,
    IKKE_PUBLISERT,
    SKULLE_HATT_AARSAVREGNING,
    FEIL_I_OPPSLAG,
}

/** Har aldri ident eller aktør-id. Personene er identifisert med `personId` i melosys-skattehendelser. */
data class Sakssjekk(
    val saksnummer: String,
    val gjelderAar: Int,
    val utfall: SakssjekkUtfall,
    val forklaring: String,
    val nesteSteg: String,
    /** Tom når saken er avgjort uten personoppslaget. */
    val personIder: List<Long>,
    /** Periodene som dekker året eller har en publisering for det, hos alle funnet personer. */
    val perioderForAaret: List<SakssjekkPeriode>,
    /** Per `personId`. Null når Sigrun ikke ble spurt, eller oppslaget feilet. */
    val sigrunHarInntektForAaret: Map<Long, Boolean?>,
    /** Alle årsavregninger for året, også henlagte. */
    val aarsavregninger: List<SakssjekkÅrsavregning>,
    val sisteVedtakMedAvgiftBehandlingId: Long?,
    val sisteVedtakMedAvgiftspliktigPeriodeBehandlingId: Long?,
)

data class SakssjekkPeriode(
    val personId: Long,
    val fom: LocalDate,
    val tom: LocalDate,
    val publisertForAaret: Boolean,
    /** Siste publisering for året, norsk tid. */
    val sisteHendelseTid: LocalDateTime?,
)

/** Enum-navnene som strenger: MelosysModule skriver ellers Kodeverk-enumer som `{kode, term}`. */
data class SakssjekkÅrsavregning(
    val behandlingId: Long,
    val behandlingStatus: String,
    val resultattype: String?,
)
