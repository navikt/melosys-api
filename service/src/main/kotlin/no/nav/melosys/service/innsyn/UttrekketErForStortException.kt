package no.nav.melosys.service.innsyn

import no.nav.melosys.exception.FunksjonellException

class UttrekketErForStortException(maksTegn: Long) : FunksjonellException(
    "Uttrekket er større enn ${maksTegn / 1_000_000} millioner tegn og kan ikke hentes med dette endepunktet. Ta kontakt med Team Melosys."
)
