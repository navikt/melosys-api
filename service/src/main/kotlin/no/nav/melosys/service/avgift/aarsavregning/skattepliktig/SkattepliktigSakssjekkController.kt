package no.nav.melosys.service.avgift.aarsavregning.skattepliktig

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import no.nav.melosys.exception.FunksjonellException
import no.nav.security.token.support.core.api.Protected
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate

@Protected
@RestController
@RequestMapping("/admin/aarsavregninger/saker/skattepliktige")
class SkattepliktigSakssjekkController(private val sakssjekk: SkattepliktigSakssjekk) {

    @Operation(
        operationId = "sjekkSkattepliktigSak",
        summary = "Finn ut hvorfor en skattepliktig sak mangler årsavregning for et år",
        description =
            "Går gjennom samme regel som kjøringen av skattehendelser " +
            "(`POST /admin/aarsavregninger/saker/skattepliktige/run`) og mottaket av skattehendelser fra Kafka " +
            "(`SkattehendelserConsumer`), begge i melosys-api, og slår opp personen i PDL og melosys-skattehendelser " +
            "når regelen alene ikke avgjør saken. Kallet endrer ingenting. Svaret har `personId` fra " +
            "melosys-skattehendelser, aldri fødselsnummer eller aktør-id.\n\n" +
            "### Utfall\n" +
            "Første som slår til, gjelder. `nesteSteg` sier hva som må gjøres.\n" +
            "- `HAR_AARSAVREGNING`: saken har en årsavregning for året som ikke er henlagt.\n" +
            "- `SAKSSTATUS_UTELUKKER`: saken er ANNULLERT, OPPHØRT, HENLAGT, HENLAGT_BORTFALT eller VIDERESENDT.\n" +
            "- `INGEN_VEDTAK_MED_AVGIFT`: ingen avsluttet behandling med avgift for året.\n" +
            "- `SISTE_VEDTAK_DEKKER_IKKE_AARET`: det nyeste vedtaket med avgiftspliktige perioder har ingen innvilget avgiftspliktig periode i året.\n" +
            "- `IKKE_TIL_NAV`: avgiften i det nyeste vedtaket med avgift går bare til Skatteetaten.\n" +
            "- `IKKE_SKATTEPLIKTIG`: alle skatteforhold i året er ikke-skattepliktige.\n" +
            "- `FANGES_IKKE_AV_SKATTEHENDELSER`: saken er ikke FTRL, eller vedtaket har ingen innvilget medlemskapsperiode " +
            "med både fom og tom som dekker året.\n" +
            "- `IKKE_REGISTRERT`: ingen person i melosys-skattehendelser har noen av brukerens folkeregisteridenter.\n" +
            "- `REGISTRERT_PAA_UTGAATT_IDENT`: ingen publisering, og personen er bare registrert på en ident som ikke er gjeldende.\n" +
            "- `PERIODE_IKKE_REGISTRERT`: ingen publisering, og ingen periode hos personene på gjeldende ident dekker året.\n" +
            "- `INNTEKT_UTEN_PUBLISERING`: ingen publisering, men inntekt for året er lagret hos en person på gjeldende ident med periode i året.\n" +
            "- `PUBLISERT_I_SIGRUN_IKKE_LEST`: ingen publisering, og ingen inntekt lagret hos personene på gjeldende ident med periode i året, men Sigrun har inntekt for året.\n" +
            "- `IKKE_PUBLISERT`: ingen publisering, og ingen inntekt lagret hos personene på gjeldende ident med periode i året, og Sigrun har ingen inntekt for året eller kunne ikke slås opp.\n" +
            "- `SKULLE_HATT_AARSAVREGNING`: publisert for året, avgift til Nav, skattepliktig, og ingen årsavregning som ikke er henlagt.\n" +
            "- `FEIL_I_OPPSLAG`: oppslaget feilet; `forklaring` har feilmeldingen.\n\n" +
            "Kallet er synkront og tar høyst $MAKS_SAKER saker.",
    )
    @GetMapping("/sakssjekk")
    fun sjekkSkattepliktigSak(
        @Parameter(description = "1 til $MAKS_SAKER saksnumre, kommaseparert eller som gjentatt parameter, for eksempel MEL-717918,MEL-719367")
        @RequestParam saksnummer: List<String>,
        @Parameter(description = "Året årsavregningen gjelder, fra 2000 til neste år, for eksempel 2025")
        @RequestParam gjelderAar: Int,
    ): ResponseEntity<List<Sakssjekk>> {
        // Et årstall med feil antall sifre ville gitt et riktig, men villedende utfall for saken.
        val gyldigeÅr = 2000..LocalDate.now().year + 1
        if (gjelderAar !in gyldigeÅr) {
            throw FunksjonellException("gjelderAar må være fra ${gyldigeÅr.first} til ${gyldigeÅr.last}, fikk $gjelderAar")
        }
        // Et gjentatt parameter kan selv være kommaseparert, og da deler ikke Spring det.
        val saksnumre = saksnummer.flatMap { it.split(',') }.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (saksnumre.size !in 1..MAKS_SAKER) {
            throw FunksjonellException("saksnummer må ha 1 til $MAKS_SAKER saksnumre, fikk ${saksnumre.size}")
        }
        // Svaret maskerer slike saksnumre, så to av dem ville gitt like rader.
        if (saksnumre.any { inneholderFødselsnummerEllerAktørId(it) }) {
            throw FunksjonellException("saksnummer kan ikke inneholde fødselsnummer eller aktør-id")
        }
        return ResponseEntity.ok(sakssjekk.sjekk(saksnumre, gjelderAar))
    }

    companion object {
        const val MAKS_SAKER = 50
    }
}
