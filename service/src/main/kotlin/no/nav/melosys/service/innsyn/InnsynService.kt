package no.nav.melosys.service.innsyn

import mu.KotlinLogging
import no.nav.melosys.config.observability.Traceparent
import no.nav.melosys.exception.FunksjonellException
import no.nav.melosys.exception.IkkeFunnetException
import no.nav.melosys.exception.IntegrasjonException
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
import kotlin.time.measureTimedValue

private val log = KotlinLogging.logger { }

/**
 * Innsynsuttrekket for NKS (MELOSYS-8462): alt Melosys har lagret om én person. Rekkefølgen er bestemt i planen:
 * først sjekkes forespørselen og auditloggen skrives (D32), så slås personen opp i PDL (D25), så sjekker
 * Tilgangsmaskinen den som tar uttrekket (D16). Fødselsnummeret står aldri i loggen eller i en feilmelding.
 */
@Service
class InnsynService(
    private val auditLogger: AuditLogger,
    private val persondataService: PersondataService,
    @Qualifier(TilgangsmaskinenClientProducer.INNSYN) private val tilgangsmaskinen: TilgangsmaskinenInnsynClient,
    private val uttrekkService: InnsynUttrekkService,
    private val andrePersonerOppslag: AndrePersonerOppslag,
) {

    fun hentUttrekk(forespørsel: InnsynForespørsel): InnsynUttrekk {
        avvisMaskintoken()
        val ident = validerIdent(forespørsel.ident)
        val referanse = validerReferanse(forespørsel.referanse)
        auditlogg(ident, referanse)
        log.info { "Innsynsuttrekk startet" }

        val (identer, pdlTid) = measureTimedValue { hentIdenter(ident) }
        val (_, tilgangTid) = measureTimedValue { sjekkTilgang(identer) }
        val personidenter = identer.tilPersonidenter()
        val (uttrekk, databaseTid) = measureTimedValue { uttrekkService.hent(personidenter, MAKS_TEGN) }
        val (andrePersoner, andrePersonerTid) = measureTimedValue {
            andrePersonerOppslag.finn(uttrekk.brukerrader, identer.map { it.ident() }.toSet())
        }

        log.info {
            "Innsynsuttrekk ferdig: ${uttrekk.saker.size} saker, ${uttrekk.saker.sumOf { it.behandlinger.size }} " +
                "behandlinger, ${uttrekk.fullmektigRoller.size} roller i andre saker, ${uttrekk.treffIAndresSøknader.size} treff i " +
                "andres søknader, ${andrePersoner.size} andre personer, ${uttrekk.tegn} tegn. Tid i ms: PDL " +
                "${pdlTid.inWholeMilliseconds}, Tilgangsmaskinen ${tilgangTid.inWholeMilliseconds}, database " +
                "${databaseTid.inWholeMilliseconds}, andre personer ${andrePersonerTid.inWholeMilliseconds}"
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
            fullmektigRoller = uttrekk.fullmektigRoller,
            treffIAndresSøknader = uttrekk.treffIAndresSøknader,
        )
    }

    /** D31: et maskintoken fra konsollen slipper gjennom `AdminTilgangInterceptor` uten driftsgruppen. */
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

    /**
     * Referansen står i CEF-linja i auditloggen, som ikke escapes. Feilmeldingene og applikasjonsloggen gjentar den
     * ikke. Elleve sifre med skilletegn mellom avvises også, fordi de kan være et fødselsnummer skrevet på en annen måte.
     */
    private fun validerReferanse(referanse: String?): String {
        val trimmet = referanse?.trim().orEmpty()
        if (trimmet.isEmpty()) {
            throw FunksjonellException("referanse er påkrevd: Jira-nøkkelen eller saksnummeret fra NKS for innsynskravet")
        }
        if (ELLEVE_SIFRE_MED_SKILLETEGN.containsMatchIn(trimmet)) {
            throw FunksjonellException("referanse kan ikke inneholde et fødselsnummer")
        }
        if (!GYLDIG_REFERANSE.matches(trimmet)) {
            throw FunksjonellException(
                "referanse må være en Jira-nøkkel eller et saksnummer fra NKS: 2 til 64 tegn, bare bokstaver, sifrene 0-9, " +
                    "mellomrom og . _ / # : -"
            )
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

    private fun hentIdenter(ident: String): List<Ident> =
        try {
            persondataService.hentIdenterMedHistorikk(ident)
        } catch (_: IkkeFunnetException) {
            throw IkkeFunnetException("Personen finnes ikke i PDL")
        } catch (e: Exception) {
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

    companion object {
        /** Grensen på 50 MB i planen («Måling»), regnet i tegn i tekstkolonnene. */
        const val MAKS_TEGN = 50_000_000L
        private const val IDTYP_MASKIN = "app"
        private val ELLEVE_SIFRE = Regex("""\d{11}""")
        private val ELLEVE_SIFRE_MED_SKILLETEGN = Regex("""[0-9](?:[ ._/#:-]*[0-9]){10}""")
        private val GYLDIG_REFERANSE = Regex("""[\p{L}0-9][\p{L}0-9 ._/#:-]{1,63}""")
    }
}
