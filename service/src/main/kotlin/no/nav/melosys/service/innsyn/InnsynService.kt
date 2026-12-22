package no.nav.melosys.service.innsyn

import mu.KotlinLogging
import no.nav.melosys.config.observability.Traceparent
import no.nav.melosys.exception.FunksjonellException
import no.nav.melosys.exception.IkkeFunnetException
import no.nav.melosys.exception.IntegrasjonException
import no.nav.melosys.exception.KonfliktException
import no.nav.melosys.exception.SikkerhetsbegrensningException
import no.nav.melosys.exception.TekniskException
import no.nav.melosys.integrasjon.pdl.dto.identer.Ident
import no.nav.melosys.integrasjon.tilgangsmaskinen.TilgangsmaskinenClientProducer
import no.nav.melosys.integrasjon.tilgangsmaskinen.TilgangsmaskinenException
import no.nav.melosys.integrasjon.tilgangsmaskinen.TilgangsmaskinenInnsynClient
import no.nav.melosys.service.persondata.PersondataService
import no.nav.melosys.sikkerhet.context.SubjectHandler
import no.nav.melosys.sikkerhet.logging.AuditEvent
import no.nav.melosys.sikkerhet.logging.AuditEventType
import no.nav.melosys.sikkerhet.logging.AuditLogger
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Service
import java.time.LocalDateTime
import java.util.concurrent.Semaphore
import kotlin.time.Duration
import kotlin.time.TimeSource
import kotlin.time.toJavaDuration
import kotlin.time.toKotlinDuration

private val log = KotlinLogging.logger { }

/**
 * Innsynsuttrekket for NKS: alt Melosys har lagret om én person. Auditloggen skrives før noe annet slås opp, så også
 * et uttrekk som stopper senere er logget. Identene hentes fra PDL før Tilgangsmaskinen spørres, fordi tilgangen
 * sjekkes mot den gjeldende folkeregisteridenten, som kan være en annen enn identen i forespørselen.
 * Fødselsnummeret står aldri i loggen eller i en feilmelding.
 */
@Service
class InnsynService(
    private val auditLogger: AuditLogger,
    private val persondataService: PersondataService,
    @Qualifier(TilgangsmaskinenClientProducer.INNSYN) private val tilgangsmaskinen: TilgangsmaskinenInnsynClient,
    private val uttrekkService: InnsynUttrekkService,
    private val andrePersonerOppslag: AndrePersonerOppslag,
    private val tidsfrist: java.time.Duration = TIDSFRIST,
) {
    /**
     * Et uttrekk kan holde om lag 85 MB av heapen podden deler med saksbehandlingen, og leser hele
     * `mottatteopplysninger`. Gjelder per pod.
     */
    private val ettUttrekkOmGangen = Semaphore(1)

    fun hentUttrekk(forespørsel: InnsynForespørsel): InnsynUttrekk {
        val frist = Tidsfrist(tidsfrist.toKotlinDuration())
        avvisMaskintoken()
        val ident = validerIdent(forespørsel.ident)
        val referanse = validerReferanse(forespørsel.referanse)
        if (!ettUttrekkOmGangen.tryAcquire()) {
            throw KonfliktException("Et annet innsynsuttrekk kjører allerede. Prøv igjen om ett minutt.")
        }
        try {
            return taUttrekk(ident, referanse, frist)
        } finally {
            ettUttrekkOmGangen.release()
        }
    }

    private fun taUttrekk(ident: String, referanse: String, frist: Tidsfrist): InnsynUttrekk {
        auditlogg(ident, referanse)
        log.info { "Innsynsuttrekk startet" }

        val tider = Fasetider()
        val (identer, uttrekk, andrePersoner) = try {
            val identer = tider.mål("PDL") { hentIdenter(ident, frist) }
            frist.sjekk()
            tider.mål("Tilgangsmaskinen") { sjekkTilgang(identer) }
            frist.sjekk()
            val uttrekk = tider.mål("database") { uttrekkService.hent(identer.tilPersonidenter(), MAKS_TEGN, frist) }
            frist.sjekk()
            val andrePersoner = tider.mål("andre personer") {
                andrePersonerOppslag.finn(uttrekk.brukerrader, identer.map { it.ident() }.toSet(), frist)
            }
            Triple(identer, uttrekk, andrePersoner)
        } catch (e: UttrekketTokForLangTidException) {
            log.warn {
                "Innsynsuttrekket ble stoppet fordi det tok for lang tid (fristen er ${tidsfrist.toSeconds()} sekunder). " +
                    "Tid i ms: $tider"
            }
            throw e
        }
        val personidenter = identer.tilPersonidenter()

        log.info {
            "Innsynsuttrekk ferdig: ${uttrekk.saker.size} saker, ${uttrekk.saker.sumOf { it.behandlinger.size }} " +
                "behandlinger, ${uttrekk.rollerIAndreSaker.size} roller i andre saker, ${uttrekk.treffIAndresSøknader.size} treff i " +
                "andres søknader, ${andrePersoner.size} andre personer, ${uttrekk.tegn} tegn. Tid i ms: $tider"
        }

        val ikkeSjekket = andrePersoner.count { it.adressebeskyttet == null }
        return InnsynUttrekk(
            omUttrekket = OmUttrekket(
                tidspunkt = LocalDateTime.now(),
                referanse = referanse,
                identer = personidenter.folkeregisteridenter,
                aktørIder = personidenter.aktørIder,
                begrensninger = Begrensninger.faste +
                    listOfNotNull(Begrensninger.ikkeSjekketForAdressebeskyttelse(ikkeSjekket).takeIf { ikkeSjekket > 0 }),
                andrePersoner = andrePersoner,
            ),
            saker = uttrekk.saker,
            rollerIAndreSaker = uttrekk.rollerIAndreSaker,
            treffIAndresSøknader = uttrekk.treffIAndresSøknader,
        )
    }

    /** Et maskintoken fra konsollen slipper gjennom `AdminTilgangInterceptor` uten driftsgruppen. */
    private fun avvisMaskintoken() {
        if (SubjectHandler.getInstance().tokenIdType == IDTYP_MASKIN) {
            throw SikkerhetsbegrensningException("Innsynsuttrekket må tas av en innlogget person i driftsgruppen, ikke med maskintoken")
        }
    }

    private fun validerIdent(ident: String?): String {
        val trimmet = ident?.trim().orEmpty()
        if (!ELLEVE_SIFRE.matches(trimmet)) {
            throw FunksjonellException("ident må være et fødselsnummer eller d-nummer med 11 sifre")
        }
        return trimmet
    }

    /** Referansen står bare i CEF-linja i auditloggen, som ikke escapes og har fødselsnummeret uansett. */
    private fun validerReferanse(referanse: String?): String {
        val trimmet = referanse?.trim().orEmpty()
        if (trimmet.isEmpty()) {
            throw FunksjonellException("referanse er påkrevd: Jira-nøkkelen eller saksnummeret fra NKS for innsynskravet")
        }
        if (!GYLDIG_REFERANSE.matches(trimmet)) {
            throw FunksjonellException(
                "referanse må være en Jira-nøkkel eller et saksnummer fra NKS: 2 til 64 tegn, bare bokstavene a-z og A-Z, " +
                    "sifrene 0-9, mellomrom og . _ / # : -"
            )
        }
        if (ELLEVE_SIFRE_PÅ_RAD.containsMatchIn(trimmet)) {
            throw FunksjonellException("referanse kan ikke ha 11 eller flere sifre etter hverandre, fordi det kan være et fødselsnummer")
        }
        return trimmet
    }

    private fun auditlogg(ident: String, referanse: String) {
        auditLogger.log(
            AuditEvent(
                type = AuditEventType.READ,
                sourceUserId = SubjectHandler.getInstance().userID,
                destinationUserId = ident,
                message = "Innsynsuttrekk for innsynskrav $referanse: alt Melosys har lagret om personen. " +
                    "melosys-eessi blir også spurt.",
                sourceProcessName = Traceparent.traceId(),
            )
        )
    }

    private fun hentIdenter(ident: String, frist: Tidsfrist): List<Ident> =
        try {
            persondataService.hentIdenterMedHistorikk(ident, frist.gjenstår.toJavaDuration())
        } catch (_: IkkeFunnetException) {
            throw IkkeFunnetException("Personen finnes ikke i PDL")
        } catch (e: Exception) {
            if (frist.erUtløpt) throw UttrekketTokForLangTidException()
            // Feilen fra PDL kan ha identen i meldingen, så den sendes ikke videre.
            log.error { "Oppslaget i PDL feilet: ${e.javaClass.simpleName}" }
            throw IntegrasjonException("Oppslaget i PDL feilet, så uttrekket ble ikke tatt")
        }

    private fun sjekkTilgang(identer: List<Ident>) {
        val gjeldende = identer.firstOrNull { it.erFolkeregisterIdent() && it.historisk() != true }?.ident()
            ?: throw IkkeFunnetException("PDL har ingen gjeldende folkeregisterident for personen")
        val harTilgang = try {
            tilgangsmaskinen.harTilgangEtterKjerneregler(gjeldende)
        } catch (e: TilgangsmaskinenException) {
            throw TekniskException("Tilgangen til personen kunne ikke sjekkes i Tilgangsmaskinen. ${e.message}")
        }
        if (!harTilgang) {
            throw SikkerhetsbegrensningException("Tilgangsmaskinen gir deg ikke tilgang til personen, så uttrekket må tas av noen andre")
        }
    }

    private fun List<Ident>.tilPersonidenter() = Personidenter(
        folkeregisteridenter = filter { it.erFolkeregisterIdent() }.map { it.ident() }.distinct(),
        aktørIder = filter { it.erAktørID() }.map { it.ident() }.distinct(),
    )

    /** Hvor lang tid hver fase tok, også en fase som ble avbrutt. */
    private class Fasetider {
        private val tider = linkedMapOf<String, Duration>()

        fun <T> mål(fase: String, blokk: () -> T): T {
            val start = TimeSource.Monotonic.markNow()
            try {
                return blokk()
            } finally {
                tider[fase] = start.elapsedNow()
            }
        }

        override fun toString() = tider.entries.joinToString { (fase, tid) -> "$fase ${tid.inWholeMilliseconds}" }
    }

    companion object {
        /**
         * Tegnene i tekstkolonnene som leses inn. Teksten tar omtrent 1 byte per tegn i minnet og JSON-treet den leses
         * inn som omtrent 7,4, og begge lever til svaret er sendt: 10 millioner tegn er omtrent 85 MB av heapen podden
         * deler med saksbehandlingen.
         */
        const val MAKS_TEGN = 10_000_000L

        /** Kortere enn de 55 sekundene melosys-console venter og de 60 nginx venter, så feilen når fram. */
        val TIDSFRIST: java.time.Duration = java.time.Duration.ofSeconds(45)
        private const val IDTYP_MASKIN = "app"
        private val ELLEVE_SIFRE = Regex("""\d{11}""")
        private val ELLEVE_SIFRE_PÅ_RAD = Regex("""[0-9]{11}""")
        private val GYLDIG_REFERANSE = Regex("""[A-Za-z0-9 ._/#:-]{2,64}""")
    }
}
