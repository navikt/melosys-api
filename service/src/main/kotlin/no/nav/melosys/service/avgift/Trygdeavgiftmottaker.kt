package no.nav.melosys.service.avgift

import no.nav.melosys.domain.kodeverk.Trygdeavgiftmottaker

fun Trygdeavgiftmottaker.skalBetalesTilNav(): Boolean =
    this == Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV || this == Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV_OG_SKATT
