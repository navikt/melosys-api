package no.nav.melosys.domain.avgift

import no.nav.melosys.domain.kodeverk.Trygdedekninger
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_A_ANDRE_LEDD_HELSE_SYKE_FORELDREPENGER
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_A_HELSE
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_B_PENSJON
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_B_TREDJE_LEDD_PENSJON_YRKESSKADE
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_TREDJE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER_YRKESSKADE
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_TREDJE_LEDD_HELSE_PENSJON_YRKESSKADE
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_TREDJE_LEDD_YRKESSKADE

/**
 * Slår sammen trygdedekningene til flere medlemskapsperioder etter folketrygdloven § 2-9 til én dekning som omfatter
 * alle delene og tilleggene.
 *
 * Eksempel: pensjonsdel (§ 2-9 første ledd b) i én periode og helsedel (§ 2-9 første ledd a) i en annen gir helse- og
 * pensjonsdel (§ 2-9 første ledd c). Tillegg for syke- og foreldrepenger eller yrkesskade tas med hvis de gjelder i
 * minst én av periodene.
 *
 * Gir `null` når dekningene ikke kan slås sammen: når en av dem ikke er en § 2-9-dekning (for eksempel pliktig
 * medlemskap), eller når kombinasjonen ikke finnes som egen dekning (for eksempel helsedel og bare yrkesskade).
 *
 * Se [Trygdeavgiftsperiode.trygdedekningForVisning] for når dette brukes.
 */
internal object SamletTrygdedekning {

    private enum class Del { HELSE, PENSJON, SYKE_OG_FORELDREPENGER, YRKESSKADE }

    private val delerForDekning: Map<Trygdedekninger, Set<Del>> = mapOf(
        FTRL_2_9_FØRSTE_LEDD_A_HELSE to setOf(Del.HELSE),
        FTRL_2_9_FØRSTE_LEDD_A_ANDRE_LEDD_HELSE_SYKE_FORELDREPENGER to setOf(Del.HELSE, Del.SYKE_OG_FORELDREPENGER),
        FTRL_2_9_FØRSTE_LEDD_B_PENSJON to setOf(Del.PENSJON),
        FTRL_2_9_FØRSTE_LEDD_B_TREDJE_LEDD_PENSJON_YRKESSKADE to setOf(Del.PENSJON, Del.YRKESSKADE),
        FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON to setOf(Del.HELSE, Del.PENSJON),
        FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER to
            setOf(Del.HELSE, Del.PENSJON, Del.SYKE_OG_FORELDREPENGER),
        FTRL_2_9_FØRSTE_LEDD_C_TREDJE_LEDD_HELSE_PENSJON_YRKESSKADE to setOf(Del.HELSE, Del.PENSJON, Del.YRKESSKADE),
        FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_TREDJE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER_YRKESSKADE to
            setOf(Del.HELSE, Del.PENSJON, Del.SYKE_OG_FORELDREPENGER, Del.YRKESSKADE),
        FTRL_2_9_TREDJE_LEDD_YRKESSKADE to setOf(Del.YRKESSKADE),
    )

    private val dekningForDeler: Map<Set<Del>, Trygdedekninger> =
        delerForDekning.entries.associate { (dekning, deler) -> deler to dekning }

    fun slåSammen(dekninger: Collection<Trygdedekninger>): Trygdedekninger? {
        val deler = dekninger.map { delerForDekning[it] ?: return null }.flatten().toSet()
        return dekningForDeler[deler]
    }
}
