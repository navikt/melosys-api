package no.nav.melosys.service.avgift

import io.kotest.matchers.shouldBe
import no.nav.melosys.domain.kodeverk.Trygdeavgiftmottaker
import org.junit.jupiter.api.Test

class TrygdeavgiftmottakerTest {

    @Test
    fun `skal betales til Nav når Nav er mottaker alene eller sammen med Skatteetaten`() {
        Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV.skalBetalesTilNav() shouldBe true
        Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV_OG_SKATT.skalBetalesTilNav() shouldBe true
    }

    @Test
    fun `skal ikke betales til Nav når bare Skatteetaten er mottaker`() {
        Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_SKATT.skalBetalesTilNav() shouldBe false
    }
}
