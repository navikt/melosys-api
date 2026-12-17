package no.nav.melosys.domain.avgift

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_A_ANDRE_LEDD_HELSE_SYKE_FORELDREPENGER
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_A_HELSE
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_B_PENSJON
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_B_TREDJE_LEDD_PENSJON_YRKESSKADE
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_TREDJE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER_YRKESSKADE
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_TREDJE_LEDD_HELSE_PENSJON_YRKESSKADE
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_TREDJE_LEDD_YRKESSKADE
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FULL_DEKNING_FTRL
import org.junit.jupiter.api.Test

class SamletTrygdedekningTest {

    @Test
    fun `helsedel og pensjonsdel blir helse- og pensjonsdel`() {
        SamletTrygdedekning.slåSammen(listOf(FTRL_2_9_FØRSTE_LEDD_B_PENSJON, FTRL_2_9_FØRSTE_LEDD_A_HELSE)) shouldBe
            FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
    }

    @Test
    fun `pensjonsdel og helse- og pensjonsdel blir helse- og pensjonsdel`() {
        SamletTrygdedekning.slåSammen(listOf(FTRL_2_9_FØRSTE_LEDD_B_PENSJON, FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON)) shouldBe
            FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
    }

    @Test
    fun `tilleggene fra hver periode tas med`() {
        SamletTrygdedekning.slåSammen(listOf(FTRL_2_9_FØRSTE_LEDD_A_HELSE, FTRL_2_9_FØRSTE_LEDD_B_TREDJE_LEDD_PENSJON_YRKESSKADE)) shouldBe
            FTRL_2_9_FØRSTE_LEDD_C_TREDJE_LEDD_HELSE_PENSJON_YRKESSKADE
        SamletTrygdedekning.slåSammen(
            listOf(FTRL_2_9_FØRSTE_LEDD_A_ANDRE_LEDD_HELSE_SYKE_FORELDREPENGER, FTRL_2_9_FØRSTE_LEDD_B_TREDJE_LEDD_PENSJON_YRKESSKADE)
        ) shouldBe FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_TREDJE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER_YRKESSKADE
    }

    @Test
    fun `gir null når kombinasjonen ikke finnes som egen dekning`() {
        SamletTrygdedekning.slåSammen(listOf(FTRL_2_9_FØRSTE_LEDD_A_HELSE, FTRL_2_9_TREDJE_LEDD_YRKESSKADE)).shouldBeNull()
    }

    @Test
    fun `gir null når en av dekningene ikke er etter § 2-9`() {
        SamletTrygdedekning.slåSammen(listOf(FTRL_2_9_FØRSTE_LEDD_A_HELSE, FULL_DEKNING_FTRL)).shouldBeNull()
    }
}
