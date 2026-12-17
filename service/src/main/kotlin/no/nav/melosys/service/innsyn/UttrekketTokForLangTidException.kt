package no.nav.melosys.service.innsyn

import no.nav.melosys.exception.TekniskException

class UttrekketTokForLangTidException : TekniskException(
    "Uttrekket tok for lang tid og ble stoppet. Prøv igjen senere, eller ta kontakt med Team Melosys."
)
