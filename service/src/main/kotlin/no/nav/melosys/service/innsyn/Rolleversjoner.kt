package no.nav.melosys.service.innsyn

/**
 * Versjonene av én aktørrad i en sak der personen ikke er bruker. Raden kan ha blitt endret fra én innehaver av rollen til
 * en annen (`AktoerService.lagEllerOppdaterAktoer`), så bare tiden personen hadde rollen er med. Tiden avgrenses med
 * revisjonsnumrene, som øker for hver lagrede endring: fra personens første versjon til, men ikke med, revisjonen der
 * rollen gikk til en annen.
 */
internal class Rolleversjoner(usortert: List<Rad>, identer: Personidenter) {
    private val versjoner = usortert.sortedBy { it.revisjon }
    private val personens = versjoner.map { it["person_ident"] in identer.folkeregisteridenter || it["aktoer_id"] in identer.aktørIder }

    /** Personens versjoner, og versjonen som avsluttet personens tid uten hvem rollen gikk til. */
    val iPersonensTid: List<Rad> = versjoner.indices.mapNotNull { i ->
        when {
            personens[i] -> versjoner[i]
            i > 0 && personens[i - 1] -> versjoner[i].filterKeys { it in FELT_NÅR_ROLLEN_GIKK_TIL_EN_ANNEN }
            else -> null
        }
    }

    /** Fra personens første revisjon til revisjonen der rollen gikk til en annen, eller uten slutt. */
    private val perioder: List<Pair<Long, Long?>> = versjoner.indices
        .filter { i -> personens[i] && (i == 0 || !personens[i - 1]) }
        .map { første ->
            val slutt = (første until versjoner.size).firstOrNull { !personens[it] }
            versjoner[første].revisjon to slutt?.let { versjoner[it].revisjon }
        }

    /**
     * Fullmaktene byttes ut når aktøren lagres med fullmakter, og en sletting lagrer verdiene fullmakten hadde. En
     * sletting i revisjonen der personens tid starter, er derfor fullmakten til den som hadde rollen før.
     */
    fun erFraPersonensTid(fullmaktversjon: Rad): Boolean {
        val revisjon = fullmaktversjon.revisjon
        return perioder.any { (fra, til) ->
            revisjon >= fra && (til == null || revisjon < til) && !(revisjon == fra && fullmaktversjon["revtype"] == "DEL")
        }
    }

    companion object {
        private val FELT_NÅR_ROLLEN_GIKK_TIL_EN_ANNEN = setOf(
            "id", "saksnummer", "revtype", "revisjonstidspunkt", "registrert_av", "endret_av", InnsynRepository.REVISJON,
        )

        private val Rad.revisjon: Long get() = getValue(InnsynRepository.REVISJON) as Long
    }
}
