package no.nav.melosys.service.innsyn

import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * Versjonene av én aktørrad i en sak der hun ikke er bruker, i tidsrekkefølge. Raden kan ha blitt endret fra én
 * innehaver av rollen til en annen (`AktoerService.lagEllerOppdaterAktoer`), så bare tiden hun hadde rollen er med.
 *
 * Historikken i aktor_dvh og feillogg_dvh skrives når endringen lagres, og versjonen får tidspunktet sitt når
 * transaksjonen avsluttes. En endring hører derfor til tiden hennes når den er gjort etter versjonen før hennes første
 * og senest ved hennes siste versjon. En sletting lagrer verdiene raden hadde, så slettes raden mens hun har rollen, er
 * slettingen hennes siste versjon. aktor_dvh har ikke fødselsnummeret, så tidspunktet er det eneste som skiller
 * historikken hennes fra den andres.
 */
internal class Rolleversjoner(private val versjoner: List<Rad>, identer: Personidenter) {
    private val hennes = versjoner.map { it["person_ident"] in identer.folkeregisteridenter || it["aktoer_id"] in identer.aktørIder }

    /** Hennes versjoner, og versjonen som avsluttet tiden hennes uten hvem rollen gikk til. */
    val iHennesTid: List<Rad> = versjoner.indices.mapNotNull { i ->
        when {
            hennes[i] -> versjoner[i]
            i > 0 && hennes[i - 1] -> versjoner[i].filterKeys { it in FELT_NÅR_ROLLEN_GIKK_TIL_EN_ANNEN }
            else -> null
        }
    }

    private val perioder: List<Pair<LocalDateTime?, LocalDateTime?>> = versjoner.indices
        .filter { i -> hennes[i] && (i == 0 || !hennes[i - 1]) }
        .map { første ->
            val siste = (første until versjoner.size).takeWhile { hennes[it] }.last()
            val etter = when {
                første > 0 -> tidspunkt(første - 1)
                versjoner[første]["revtype"] == "ADD" -> null
                // Raden fantes før versjonene, så historikken fra før kan være en annens.
                else -> tidspunkt(første)
            }
            val til = when {
                versjoner[siste]["revtype"] == "DEL" -> tidspunkt(siste)
                siste == versjoner.lastIndex -> null
                else -> tidspunkt(siste)
            }
            etter to til
        }

    /** Versjonens tidspunkt har bare millisekunder, så historikk fra samme millisekund regnes med til versjonen. */
    fun iHennesTid(transTid: LocalDateTime): Boolean {
        val tid = transTid.truncatedTo(ChronoUnit.MILLIS)
        return perioder.any { (etter, til) -> (etter == null || tid > etter) && (til == null || tid <= til) }
    }

    private fun tidspunkt(i: Int) = versjoner[i].getValue("revisjonstidspunkt") as LocalDateTime

    companion object {
        private val FELT_NÅR_ROLLEN_GIKK_TIL_EN_ANNEN = setOf(
            "id", "saksnummer", "revtype", "revisjonstidspunkt", "registrert_av", "endret_av", InnsynUttrekkService.TABELL,
        )
    }
}
