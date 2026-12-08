package no.nav.melosys.service.oppgave

sealed class ÅrsakIkkeSendtInnhentingsbrev(val beskrivelse: String) {
    data object PersonDødUtenAdresse : ÅrsakIkkeSendtInnhentingsbrev("Personen er registrert som død og mangler adresse")
    data object MottakerManglerAdresse : ÅrsakIkkeSendtInnhentingsbrev("Mottaker av brevet mangler adresse")
}
