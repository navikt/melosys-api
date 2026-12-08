package no.nav.melosys.service.innsyn

import io.swagger.v3.oas.annotations.Operation
import no.nav.security.token.support.core.api.Protected
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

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
            "uttrekket med kjerneregelsettet; et avslag gir 403 uten begrunnelse. Finnes ikke personen i PDL, gir det 404.\n\n" +
            "Svaret har `omUttrekket` (identene som er søkt, det Melosys ikke kan svare på, og andre personer i uttrekket " +
            "med adressebeskyttelse), `saker` der personen er bruker, `fullmektigRoller` i andre saker, og " +
            "`treffIAndresSøknader` med hvor identen står i andres søknader.",
    )
    @PostMapping("/person")
    fun hentInnsynForPerson(@RequestBody forespørsel: InnsynForespørsel): ResponseEntity<InnsynUttrekk> =
        ResponseEntity.ok(innsynService.hentUttrekk(forespørsel))
}
