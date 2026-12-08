package no.nav.melosys.service.dokument.brev.mapper

import io.getunleash.Unleash
import no.nav.melosys.domain.avgift.Trygdeavgiftsperiode
import no.nav.melosys.domain.kodeverk.Inntektskildetype
import no.nav.melosys.domain.kodeverk.Skatteplikttype
import no.nav.melosys.domain.kodeverk.Trygdeavgiftmottaker
import no.nav.melosys.featuretoggle.ToggleName
import no.nav.melosys.integrasjon.dokgen.dto.TrygdeavgiftsgrunnlagVedlegg
import no.nav.melosys.service.avgift.model.InntektsperiodeModel
import no.nav.melosys.service.avgift.skalBetalesTilNav
import org.springframework.stereotype.Component

@Component
class TrygdeavgiftsgrunnlagVedleggMapper(private val unleash: Unleash) {

    fun mapNårAvgiftBetalesTilNav(
        trygdeavgiftsperioder: Collection<Trygdeavgiftsperiode>,
        trygdeavgiftmottaker: Trygdeavgiftmottaker?,
    ): TrygdeavgiftsgrunnlagVedlegg? {
        if (!unleash.isEnabled(ToggleName.MELOSYS_VEDLEGG_TRYGDEAVGIFTSGRUNNLAG)) return null
        if (trygdeavgiftmottaker?.skalBetalesTilNav() != true) return null

        val skatteforhold = trygdeavgiftsperioder.flatMap { it.alleSkatteforhold() }
            .distinct()
        val inntektsperioder = trygdeavgiftsperioder.flatMap { it.alleInntektsperioder() }
            .distinctBy { it.id ?: it }
            .map { InntektsperiodeModel(it) }
        if (skatteforhold.isEmpty() && inntektsperioder.isEmpty()) return null

        val erSkattepliktigIHelePerioden = skatteforhold.all { it.skatteplikttype == Skatteplikttype.SKATTEPLIKTIG }

        return TrygdeavgiftsgrunnlagVedlegg(
            skatteforholdsperioder = skatteforhold
                .map { TrygdeavgiftsgrunnlagVedlegg.Skatteforholdsperiode(it.fomDato, it.tomDato, it.skatteplikttype) }
                .sortedWith(compareBy({ it.fom }, { it.tom })),
            inntektsperioder = inntektsperioder
                .map { tilInntektsperiode(it, erSkattepliktigIHelePerioden) }
                .sortedWith(compareBy({ it.fom }, { it.tom })),
        )
    }

    private fun tilInntektsperiode(
        inntektsperiode: InntektsperiodeModel,
        erSkattepliktigIHelePerioden: Boolean,
    ) = TrygdeavgiftsgrunnlagVedlegg.Inntektsperiode(
        fom = inntektsperiode.fomDato,
        tom = inntektsperiode.tomDato,
        inntektskildetype = inntektsperiode.type,
        arbeidsgiversavgiftBetalesTilSkatt = inntektsperiode.arbeidsgiversavgiftBetalesTilSkatt,
        avgiftspliktigInntekt = inntektsperiode.avgiftspliktigInntekt
            .takeIf { bruttoinntektErRelevant(inntektsperiode, erSkattepliktigIHelePerioden) },
        erMaanedsbelop = inntektsperiode.erMaanedsbelop,
    )

    /** Samme regel som trygdeavgift-steget i melosys-web (bruttoInntektKreves). */
    private fun bruttoinntektErRelevant(inntektsperiode: InntektsperiodeModel, erSkattepliktigIHelePerioden: Boolean): Boolean =
        !erSkattepliktigIHelePerioden ||
            inntektsperiode.type in INNTEKTSKILDETYPER_MED_BRUTTOINNTEKT ||
            (inntektsperiode.type in INNTEKTSKILDETYPER_MED_BRUTTOINNTEKT_UTEN_ARBEIDSGIVERSAVGIFT && !inntektsperiode.arbeidsgiversavgiftBetalesTilSkatt)

    private companion object {
        val INNTEKTSKILDETYPER_MED_BRUTTOINNTEKT = setOf(
            Inntektskildetype.NÆRINGSINNTEKT_FRA_NORGE,
            Inntektskildetype.FN_SKATTEFRITAK,
            Inntektskildetype.PENSJON_UFØRETRYGD,
        )
        val INNTEKTSKILDETYPER_MED_BRUTTOINNTEKT_UTEN_ARBEIDSGIVERSAVGIFT = setOf(
            Inntektskildetype.INNTEKT_FRA_UTLANDET,
            Inntektskildetype.PENSJON_UFØRETRYGD_KILDESKATT,
        )
    }
}
