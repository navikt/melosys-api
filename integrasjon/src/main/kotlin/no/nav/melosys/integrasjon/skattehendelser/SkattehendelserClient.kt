package no.nav.melosys.integrasjon.skattehendelser

import mu.KotlinLogging
import no.nav.melosys.integrasjon.felles.GenericAuthFilterFactory
import no.nav.melosys.integrasjon.felles.errorFilter
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.ParameterizedTypeReference
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.web.reactive.function.client.WebClient
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

private val log = KotlinLogging.logger { }

private val HENT_TIMEOUT = Duration.ofMinutes(2)

@Configuration
class SkattehendelserWebClientConfig {

    @Bean
    fun skattehendelserWebClient(
        webClientBuilder: WebClient.Builder,
        genericAuthFilterFactory: GenericAuthFilterFactory,
        @Value("\${MELOSYS_SKATTEHENDELSER_URL}") url: String
    ): WebClient = webClientBuilder
        .baseUrl(url)
        .codecs { it.defaultCodecs().maxInMemorySize(MAX_IN_MEMORY_SIZE_BYTES) }
        .filter(genericAuthFilterFactory.getAzureFilter("melosys-skattehendelser"))
        .filter(errorFilter("Kall mot melosys-skattehendelser feilet."))
        .build()

    companion object {
        private const val MAX_IN_MEMORY_SIZE_BYTES = 64 * 1024 * 1024
    }
}

@Service
class SkattehendelserClient(private val skattehendelserWebClient: WebClient) {

    fun hentSkattepliktige(gjelderÅr: Int, årFilter: ÅrFilter, publisertEtter: LocalDateTime?): SkattepliktigeRespons {
        log.info { "Henter skattepliktige fra melosys-skattehendelser for $gjelderÅr, årFilter=$årFilter, publisertEtter=$publisertEtter" }

        return skattehendelserWebClient.get()
            .uri {
                it.path("/api/admin/skattepliktige")
                    .queryParam("gjelderAar", gjelderÅr)
                    .queryParam("aarFilter", årFilter)
                    .apply { publisertEtter?.let { tidspunkt -> queryParam("publisertEtter", tidspunkt) } }
                    .build()
            }
            .accept(MediaType.APPLICATION_JSON)
            .retrieve()
            .bodyToMono(SkattepliktigeRespons::class.java)
            // Jobbtråden er delt med saksbehandlingen; et svar som aldri kommer skal ikke blokkere den.
            .timeout(HENT_TIMEOUT)
            .block() ?: error("Tomt svar fra melosys-skattehendelser")
    }

    /**
     * Identene går i body, så de ikke havner i access-loggen. Melosys-skattehendelser tar høyst
     * [MAKS_IDENTER_PER_PERSONOPPSLAG] identer per kall; svarene slås sammen til én rad per person.
     */
    fun slåOppPersoner(inntektsaar: Int, identer: List<IdentForOppslag>): List<PersonoppslagRad> {
        log.info { "Personoppslag i melosys-skattehendelser for $inntektsaar, antallIdenter=${identer.size}" }

        return identer.chunked(MAKS_IDENTER_PER_PERSONOPPSLAG)
            .flatMap { bolk -> slåOppBolk(PersonoppslagForespørsel(inntektsaar, bolk)) }
            .groupBy { it.personId }
            .map { (_, rader) ->
                rader.reduce { a, b ->
                    a.copy(
                        registrertPaaGjeldendeIdent = a.registrertPaaGjeldendeIdent || b.registrertPaaGjeldendeIdent,
                        // En personId kommer bare tilbake for sin egen ident, så to rader betyr at identen ble sendt to ganger.
                        // Sigrun-svarene skiller seg da bare ved at ett oppslag feilet (null); max foretrekker det vellykkede.
                        sigrunHarInntektForAaret = listOfNotNull(a.sigrunHarInntektForAaret, b.sigrunHarInntektForAaret).maxOrNull(),
                    )
                }
            }
    }

    private fun slåOppBolk(forespørsel: PersonoppslagForespørsel): List<PersonoppslagRad> =
        skattehendelserWebClient.post()
            .uri("/api/admin/skattepliktige/personoppslag")
            .contentType(MediaType.APPLICATION_JSON)
            .accept(MediaType.APPLICATION_JSON)
            .bodyValue(forespørsel)
            .retrieve()
            .bodyToMono(object : ParameterizedTypeReference<List<PersonoppslagRad>>() {})
            // Sigrun slås opp med 10 sekunders frist per person, så 10 identer kan ta opp mot 100 sekunder.
            .timeout(HENT_TIMEOUT)
            .block() ?: error("Tomt svar fra melosys-skattehendelser")

    companion object {
        const val MAKS_IDENTER_PER_PERSONOPPSLAG = 10
    }
}

enum class ÅrFilter {
    FOM_AAR,
    INNTEKTSAAR,
}

data class SkattepliktigeRespons(
    val gjelderAar: Int,
    val antall: Int,
    val skattepliktige: List<Skattepliktig>,
)

data class Skattepliktig(
    val gjelderPeriode: String,
    val identifikator: String,
    /** Personens id i melosys-skattehendelser. Slå opp fødselsnummeret med `/admin/person/{id}` der. */
    val personId: Long,
    val sisteHendelseTid: LocalDateTime,
    val inntektsaar: List<String>,
    val antallPubliseringer: Int,
)

// toString() uten ident, så identen ikke havner i loggen om objektet logges
data class PersonoppslagForespørsel(
    val inntektsaar: Int,
    val identer: List<IdentForOppslag>,
) {
    override fun toString(): String = "PersonoppslagForespørsel(inntektsaar=$inntektsaar, antallIdenter=${identer.size})"
}

/** [gjeldende] sier om identen er personens gjeldende ident i PDL. */
data class IdentForOppslag(
    val ident: String,
    val gjeldende: Boolean,
) {
    override fun toString(): String = "IdentForOppslag(ident=***********, gjeldende=$gjeldende)"
}

/** Én rad per person i melosys-skattehendelser. Har aldri ident. Alle perioder og publiseringer er med, ikke bare årets. */
data class PersonoppslagRad(
    val personId: Long,
    val registrertPaaGjeldendeIdent: Boolean,
    /** null når Sigrun ikke ble spurt, eller når oppslaget feilet. false når Sigrun svarte 404. */
    val sigrunHarInntektForAaret: Boolean?,
    val perioder: List<PersonoppslagPeriode>,
    /** Et år kan stå i begge listene: en ny rad legges til når Sigrun senere svarer 404. */
    val inntektsaarMedInntekt: List<String>,
    val inntektsaarSlettet: List<String>,
)

data class PersonoppslagPeriode(
    val fom: LocalDate,
    val tom: LocalDate,
    val publiseringer: List<PersonoppslagPublisering>,
)

data class PersonoppslagPublisering(
    val inntektsaar: String?,
    /** Norsk tid uten tidssone. */
    val sisteHendelseTid: LocalDateTime,
)
