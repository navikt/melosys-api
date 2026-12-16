package no.nav.melosys.service.innsyn

import mu.KotlinLogging
import no.nav.commons.foedselsnummer.FoedselsNr
import no.nav.melosys.exception.IkkeFunnetException
import no.nav.melosys.integrasjon.pdl.dto.person.AdressebeskyttelseGradering
import no.nav.melosys.service.innsyn.InnsynUttrekkService.Companion.TABELL
import no.nav.melosys.service.innsyn.InnsynUttrekkService.Companion.tabellnavn
import no.nav.melosys.service.persondata.PersondataService
import org.springframework.stereotype.Component
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

private val log = KotlinLogging.logger { }

/**
 * Finner andre personer i uttrekket, som familie i søknaden og fullmektiger, og slår dem opp i PDL for
 * adressebeskyttelse, så NKS vet hvem de må vurdere før noe sendes brukeren. PDLClient har ikke bolkoppslag, så det er ett kall per person, høyst [MAKS_OPPSLAG] og
 * innenfor [MAKS_TID] til sammen. Hvert kall får bare tiden som er igjen av den og av fristen for hele uttrekket, og
 * prøves ikke på nytt. Kallene går på tråden til forespørselen, fordi tokenet til PDL hentes derfra.
 */
@Component
class AndrePersonerOppslag(private val persondataService: PersondataService) {

    fun finn(rader: List<Rad>, personensIdenter: Set<String>, frist: Tidsfrist): List<AnnenPerson> {
        val funnet = linkedMapOf<String, MutableSet<String>>()
        rader.forEach { rad ->
            rad.forEach { (kolonne, verdi) ->
                if (kolonne != TABELL) {
                    identerI(rad.tabellnavn, kolonne, verdi)
                        .filter { it !in personensIdenter }
                        .forEach { funnet.getOrPut(it) { linkedSetOf() }.add("${rad.tabellnavn}.$kolonne") }
                }
            }
        }

        var feil = 0
        val stegfrist = Tidsfrist(MAKS_TID)
        val personer = funnet.entries.mapIndexed { i, (ident, steder) ->
            val tidsgrense = minOf(stegfrist.gjenstår, frist.gjenstår)
            val (adressebeskyttet, gradering) =
                if (i < MAKS_OPPSLAG && tidsgrense.isPositive()) slåOpp(ident, tidsgrense) { feil++ } else null to IKKE_SJEKKET
            AnnenPerson(ident, steder.toList(), adressebeskyttet, gradering)
        }
        if (personer.any { it.gradering == IKKE_SJEKKET }) {
            log.warn { "Adressebeskyttelse ikke sjekket for ${personer.count { it.gradering == IKKE_SJEKKET }} av ${personer.size} andre personer ($feil feil)" }
        }
        return personer
    }

    private fun identerI(tabell: String?, kolonne: String, verdi: Any?): List<String> = when {
        tabell in PERSONTABELLER && kolonne in PERSONKOLONNER && verdi is String -> listOf(verdi)
        verdi is String -> fødselsnumreI(verdi)
        verdi is Tekstdokument -> fødselsnumreI(verdi.tekst)
        else -> emptyList()
    }

    private fun fødselsnumreI(tekst: String): List<String> =
        ELLEVE_SIFRE.findAll(tekst).map { it.value }.filter { erFødselsnummer(it) }.toList()

    /**
     * Kontrollsifrene og datoen må stemme (`foedselsdato` kaster for en dato som ikke finnes), så for eksempel et
     * kontonummer med 11 sifre sjelden gir et PDL-oppslag.
     */
    private fun erFødselsnummer(ident: String) =
        runCatching { FoedselsNr(ident).run { foedselsdato; gyldigeKontrollsiffer } }.getOrDefault(false)

    private fun slåOpp(ident: String, tidsgrense: Duration, vedFeil: () -> Unit): Pair<Boolean?, String> =
        try {
            val graderinger = persondataService.hentAdressebeskyttelser(ident, tidsgrense.toJavaDuration())
                .mapNotNull { it.gradering() }
                .filter { it != AdressebeskyttelseGradering.UGRADERT }
                .map { it.name }
                .distinct()
            graderinger.isNotEmpty() to (graderinger.joinToString(",").ifEmpty { AdressebeskyttelseGradering.UGRADERT.name })
        } catch (_: IkkeFunnetException) {
            null to IKKE_FUNNET_I_PDL
        } catch (e: Exception) {
            log.warn { "Oppslag av adressebeskyttelse i PDL feilet: ${e.javaClass.simpleName}" }
            vedFeil()
            null to IKKE_SJEKKET
        }

    companion object {
        const val MAKS_OPPSLAG = 50
        private val MAKS_TID = 10.seconds
        const val IKKE_SJEKKET = "IKKE_SJEKKET"
        const val IKKE_FUNNET_I_PDL = "IKKE_FUNNET_I_PDL"
        private val ELLEVE_SIFRE = Regex("""(?<!\d)\d{11}(?!\d)""")
        private val PERSONTABELLER = setOf(InnsynTabeller.AKTOER.navn, InnsynTabeller.AKTOER_AUD.navn, InnsynTabeller.AKTOR_DVH.navn)
        private val PERSONKOLONNER = setOf("person_ident", "aktoer_id")
    }
}
