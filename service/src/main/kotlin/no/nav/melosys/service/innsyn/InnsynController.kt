package no.nav.melosys.service.innsyn

import io.swagger.v3.oas.annotations.Operation
import mu.KotlinLogging
import no.nav.melosys.config.observability.Traceparent
import no.nav.security.token.support.core.api.Protected
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

private val log = KotlinLogging.logger { }

@Protected
@RestController
@RequestMapping("/admin/innsyn")
class InnsynController(private val innsynService: InnsynService) {

    @Operation(
        operationId = "hentInnsynForPerson",
        summary = "Alt Melosys har lagret om én person, til et innsynskrav fra NKS",
        description =
            "Uttrekket til et innsynskrav etter personvernforordningen og forvaltningsloven (MELOSYS-8462). Tas av " +
            "utvikler med vakt fra siden «Innsyn» i melosys-console, som også spør melosys-eessi og lager JSON- og CSV-fila. " +
            "Fødselsnummeret står bare i body, aldri i URL-en.\n\n" +
            "- `ident`: fødselsnummer eller d-nummer.\n" +
            "- `referanse`: Jira-nøkkelen eller saksnummeret fra NKS for innsynskravet. Står i auditloggen.\n\n" +
            "Kallet auditlogges før personen slås opp. Maskintoken avvises (403). Tilgangsmaskinen sjekker den som tar " +
            "uttrekket med kjerneregelsettet; et avslag gir 403 uten begrunnelse. Finnes ikke personen i PDL, gir det 404. " +
            "Kjører et annet uttrekk allerede på samme pod, gir det 409.\n\n" +
            "Svaret har `omUttrekket` (identene som er søkt, det Melosys ikke kan svare på, og andre personer i uttrekket " +
            "med adressebeskyttelse), `saker` der personen er bruker, `rollerIAndreSaker` med rollene personen har eller " +
            "har hatt i andre saker, for eksempel fullmektig eller representant, og " +
            "`treffIAndresSøknader` med hvor identen står i andres søknader.",
    )
    @PostMapping("/person")
    fun hentInnsynForPerson(@RequestBody forespørsel: InnsynForespørsel): ResponseEntity<InnsynUttrekk> =
        ResponseEntity.ok(innsynService.hentUttrekk(forespørsel))

    /**
     * Meldingen fra Jackson gjentar tegnene den ikke kunne lese, og det kan være fødselsnummeret uten skilletegn foran,
     * som maskeringen i loggen ikke kjenner igjen. Derfor logges bare typen, og svaret er fast.
     */
    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun håndterUlesbarForespørsel(e: HttpMessageNotReadableException): ResponseEntity<Map<String, Any?>> {
        log.info { "Innsynsforespørselen kunne ikke leses: ${e.javaClass.simpleName}" }
        return ResponseEntity.badRequest().body(
            mapOf(
                "status" to HttpStatus.BAD_REQUEST.value(),
                "error" to HttpStatus.BAD_REQUEST.reasonPhrase,
                "message" to "Forespørselen kunne ikke leses. Body må være JSON med feltene ident og referanse som tekst.",
                "traceId" to Traceparent.traceId(),
            )
        )
    }
}
