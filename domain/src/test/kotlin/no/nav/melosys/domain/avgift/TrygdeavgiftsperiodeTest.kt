package no.nav.melosys.domain.avgift

import io.kotest.matchers.shouldBe
import no.nav.melosys.domain.Medlemskapsperiode
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel.MINSTEBELØP
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel.ORDINÆR
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL
import no.nav.melosys.domain.kodeverk.Trygdedekninger
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_7_TREDJE_LEDD_B_HELSE_SYKE_FORELDREPENGER
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_A_ANDRE_LEDD_HELSE_SYKE_FORELDREPENGER
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_A_HELSE
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_B_PENSJON
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FTRL_2_9_TREDJE_LEDD_YRKESSKADE
import no.nav.melosys.domain.kodeverk.Trygdedekninger.FULL_DEKNING_FTRL
import no.nav.melosys.domain.medlemskapsperiodeForTest
import no.nav.melosys.domain.kodeverk.Inntektskildetype
import no.nav.melosys.domain.kodeverk.Skatteplikttype
import org.junit.jupiter.api.Test
import java.time.LocalDate

class TrygdeavgiftsperiodeTest {

    @Test
    fun `harSammenslåtteInntektskilder er false når én inntekt er splittet på to skatteforholdsperioder`() {
        val trygdeavgiftsperiode = Trygdeavgiftsperiode.forTest {
            periodeFra = LocalDate.of(2026, 1, 1)
            periodeTil = LocalDate.of(2026, 12, 31)
        }

        val inntekt = inntektForTest {
            id = 1
            fomDato = LocalDate.of(2026, 1, 1)
            tomDato = LocalDate.of(2026, 12, 31)
            type = Inntektskildetype.UFØRETRYGD
        }

        val skattepliktig = skatteforholdForTest {
            id = 10
            fomDato = LocalDate.of(2026, 1, 1)
            tomDato = LocalDate.of(2026, 6, 30)
            skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
        }
        val ikkeSkattepliktig = skatteforholdForTest {
            id = 11
            fomDato = LocalDate.of(2026, 7, 1)
            tomDato = LocalDate.of(2026, 12, 31)
            skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
        }

        trygdeavgiftsperiode.leggTilGrunnlag(grunnlag(trygdeavgiftsperiode, 100, inntekt, skattepliktig))
        trygdeavgiftsperiode.leggTilGrunnlag(grunnlag(trygdeavgiftsperiode, 101, inntekt, ikkeSkattepliktig))

        trygdeavgiftsperiode.grunnlagListe.size shouldBe 2
        trygdeavgiftsperiode.alleInntektsperioder() shouldBe listOf(inntekt)
        trygdeavgiftsperiode.harSammenslåtteInntektskilder shouldBe false
    }

    @Test
    fun `harSammenslåtteInntektskilder er true når to ulike inntekter er slått sammen`() {
        val trygdeavgiftsperiode = Trygdeavgiftsperiode.forTest {
            periodeFra = LocalDate.of(2026, 1, 1)
            periodeTil = LocalDate.of(2026, 12, 31)
        }

        val skatteforhold = skatteforholdForTest {
            id = 10
            fomDato = LocalDate.of(2026, 1, 1)
            tomDato = LocalDate.of(2026, 12, 31)
            skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
        }

        val uføretrygd = inntektForTest {
            id = 1
            fomDato = LocalDate.of(2026, 1, 1)
            tomDato = LocalDate.of(2026, 12, 31)
            type = Inntektskildetype.UFØRETRYGD
        }
        val inntektFraUtlandet = inntektForTest {
            id = 2
            fomDato = LocalDate.of(2026, 1, 1)
            tomDato = LocalDate.of(2026, 12, 31)
            type = Inntektskildetype.INNTEKT_FRA_UTLANDET
        }

        trygdeavgiftsperiode.leggTilGrunnlag(grunnlag(trygdeavgiftsperiode, 100, uføretrygd, skatteforhold))
        trygdeavgiftsperiode.leggTilGrunnlag(grunnlag(trygdeavgiftsperiode, 101, inntektFraUtlandet, skatteforhold))

        trygdeavgiftsperiode.alleSkatteforhold() shouldBe listOf(skatteforhold)
        trygdeavgiftsperiode.harSammenslåtteInntektskilder shouldBe true
    }

    @Test
    fun `harSammenslåtteInntektskilder er false ved ett enkelt grunnlag`() {
        val trygdeavgiftsperiode = Trygdeavgiftsperiode.forTest()

        val inntekt = inntektForTest {
            id = 1
            fomDato = LocalDate.of(2026, 1, 1)
            tomDato = LocalDate.of(2026, 12, 31)
        }
        val skatteforhold = skatteforholdForTest {
            id = 10
            fomDato = LocalDate.of(2026, 1, 1)
            tomDato = LocalDate.of(2026, 12, 31)
        }

        trygdeavgiftsperiode.leggTilGrunnlag(grunnlag(trygdeavgiftsperiode, 100, inntekt, skatteforhold))

        trygdeavgiftsperiode.harSammenslåtteInntektskilder shouldBe false
    }

    @Test
    fun `harSammenslåtteInntektskilder er true for to ulike ikke-persisterte inntekter uten id`() {
        val trygdeavgiftsperiode = Trygdeavgiftsperiode.forTest()

        val skatteforhold = skatteforholdForTest {
            fomDato = LocalDate.of(2026, 1, 1)
            tomDato = LocalDate.of(2026, 12, 31)
        }

        val uføretrygd = inntektForTest {
            fomDato = LocalDate.of(2026, 1, 1)
            tomDato = LocalDate.of(2026, 12, 31)
            type = Inntektskildetype.UFØRETRYGD
        }
        val inntektFraUtlandet = inntektForTest {
            fomDato = LocalDate.of(2026, 1, 1)
            tomDato = LocalDate.of(2026, 12, 31)
            type = Inntektskildetype.INNTEKT_FRA_UTLANDET
        }

        trygdeavgiftsperiode.leggTilGrunnlag(grunnlag(trygdeavgiftsperiode, 100, uføretrygd, skatteforhold))
        trygdeavgiftsperiode.leggTilGrunnlag(grunnlag(trygdeavgiftsperiode, 101, inntektFraUtlandet, skatteforhold))

        trygdeavgiftsperiode.harSammenslåtteInntektskilder shouldBe true
    }

    @Test
    fun `trygdedekningForVisning slår sammen dekningene når et samlet resultat gjelder medlemskapsperioder med ulik dekning`() {
        val pensjonsdel = medlemskapsperiode(1, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 10, 31), FTRL_2_9_FØRSTE_LEDD_B_PENSJON)
        val helsedel = medlemskapsperiode(2, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 31), FTRL_2_9_FØRSTE_LEDD_A_HELSE)
        val trygdeavgiftsperiode = samletPeriode(TJUEFEM_PROSENT_REGEL, pensjonsdel, helsedel)

        trygdeavgiftsperiode.hentGrunnlagAvgiftsperiode().hentTrygdedekning() shouldBe FTRL_2_9_FØRSTE_LEDD_A_HELSE
        trygdeavgiftsperiode.trygdedekningForVisning() shouldBe FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
    }

    @Test
    fun `trygdedekningForVisning tar med tillegg som gjelder for deler av perioden`() {
        val helseOgPensjon = medlemskapsperiode(1, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 6, 30), FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON)
        val medSykepenger = medlemskapsperiode(
            2, LocalDate.of(2026, 7, 1), LocalDate.of(2026, 12, 31), FTRL_2_9_FØRSTE_LEDD_A_ANDRE_LEDD_HELSE_SYKE_FORELDREPENGER
        )

        samletPeriode(MINSTEBELØP, helseOgPensjon, medSykepenger).trygdedekningForVisning() shouldBe
            FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
    }

    @Test
    fun `trygdedekningForVisning bruker dekningen til siste grunnlag når dekningene ikke kan slås sammen`() {
        val helsedel = medlemskapsperiode(1, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 6, 30), FTRL_2_9_FØRSTE_LEDD_A_HELSE)
        val bareYrkesskade = medlemskapsperiode(2, LocalDate.of(2026, 7, 1), LocalDate.of(2026, 12, 31), FTRL_2_9_TREDJE_LEDD_YRKESSKADE)

        samletPeriode(TJUEFEM_PROSENT_REGEL, helsedel, bareYrkesskade).trygdedekningForVisning() shouldBe FTRL_2_9_TREDJE_LEDD_YRKESSKADE
    }

    @Test
    fun `trygdedekningForVisning bruker dekningen til siste grunnlag for pliktig medlemskap`() {
        val full = medlemskapsperiode(1, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 6, 30), FULL_DEKNING_FTRL)
        val helsedel = medlemskapsperiode(2, LocalDate.of(2026, 7, 1), LocalDate.of(2026, 12, 31), FTRL_2_7_TREDJE_LEDD_B_HELSE_SYKE_FORELDREPENGER)

        samletPeriode(TJUEFEM_PROSENT_REGEL, full, helsedel).trygdedekningForVisning() shouldBe FTRL_2_7_TREDJE_LEDD_B_HELSE_SYKE_FORELDREPENGER
    }

    @Test
    fun `trygdedekningForVisning bruker dekningen til siste grunnlag når perioden gjelder én avgiftsdel`() {
        val pensjonsdel = medlemskapsperiode(1, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 10, 31), FTRL_2_9_FØRSTE_LEDD_B_PENSJON)
        val helseOgPensjonsdel = medlemskapsperiode(2, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 31), FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON)

        samletPeriode(TJUEFEM_PROSENT_REGEL, pensjonsdel, helseOgPensjonsdel, avgiftsdel = Avgiftsdel.PENSJON).trygdedekningForVisning() shouldBe
            FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
    }

    @Test
    fun `trygdedekningForVisning bruker dekningen til siste grunnlag for ordinære perioder`() {
        val pensjonsdel = medlemskapsperiode(1, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 10, 31), FTRL_2_9_FØRSTE_LEDD_B_PENSJON)
        val helsedel = medlemskapsperiode(2, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 31), FTRL_2_9_FØRSTE_LEDD_A_HELSE)

        samletPeriode(ORDINÆR, pensjonsdel, helsedel).trygdedekningForVisning() shouldBe FTRL_2_9_FØRSTE_LEDD_A_HELSE
    }

    private fun medlemskapsperiode(id: Long, fom: LocalDate, tom: LocalDate, trygdedekning: Trygdedekninger) =
        medlemskapsperiodeForTest {
            this.id = id
            this.fom = fom
            this.tom = tom
            this.trygdedekning = trygdedekning
        }

    /** Som beregningskomponenten gir for et samlet resultat: siste medlemskapsperiode som grunnlag, alle i grunnlagslisten. */
    private fun samletPeriode(
        beregningsregel: Avgiftsberegningsregel,
        vararg medlemskapsperioder: Medlemskapsperiode,
        avgiftsdel: Avgiftsdel? = null,
    ): Trygdeavgiftsperiode {
        val trygdeavgiftsperiode = Trygdeavgiftsperiode.forTest {
            periodeFra = medlemskapsperioder.first().hentFom()
            periodeTil = medlemskapsperioder.last().hentTom()
            this.beregningsregel = beregningsregel
            this.avgiftsdel = avgiftsdel
            trygdesats = null
            medlemskapsperiode = medlemskapsperioder.last()
        }
        val skatteforhold = skatteforholdForTest { id = 10 }
        medlemskapsperioder.forEachIndexed { indeks, medlemskapsperiode ->
            val inntekt = inntektForTest { id = indeks + 1L; type = Inntektskildetype.MISJONÆR }
            trygdeavgiftsperiode.leggTilGrunnlag(
                grunnlag(trygdeavgiftsperiode, 100L + indeks, inntekt, skatteforhold).apply { this.medlemskapsperiode = medlemskapsperiode }
            )
        }
        return trygdeavgiftsperiode
    }

    private fun grunnlag(
        trygdeavgiftsperiode: Trygdeavgiftsperiode,
        id: Long,
        inntektsperiode: Inntektsperiode,
        skatteforhold: SkatteforholdTilNorge
    ) = TrygdeavgiftsperiodeGrunnlag(
        id = id,
        trygdeavgiftsperiode = trygdeavgiftsperiode,
        inntektsperiode = inntektsperiode,
        skatteforhold = skatteforhold
    )
}
