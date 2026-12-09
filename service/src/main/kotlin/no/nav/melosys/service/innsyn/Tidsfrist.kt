package no.nav.melosys.service.innsyn

import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Tiden et steg i uttrekket har igjen, regnet fra det startet. */
class Tidsfrist(private val varighet: Duration, private val start: TimeMark = TimeSource.Monotonic.markNow()) {
    val gjenstår: Duration get() = varighet - start.elapsedNow()

    val erUtløpt: Boolean get() = !gjenstår.isPositive()

    fun sjekk() {
        if (erUtløpt) throw UttrekketTokForLangTidException()
    }

    companion object {
        val INGEN get() = Tidsfrist(Duration.INFINITE)
    }
}
