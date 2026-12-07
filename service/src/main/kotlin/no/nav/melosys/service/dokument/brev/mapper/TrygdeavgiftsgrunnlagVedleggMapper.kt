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
import java.math.BigDecimal
import java.time.LocalDate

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
            trygdeavgiftssatser = trygdeavgiftssatser(trygdeavgiftsperioder),
        )
    }

    /**
     * Satsene fra periodene i inneværende år. Ligger alle periodene frem i tid, brukes første år, som er beregnet med
     * satsene for inneværende år, og overskriften sier inneværende år. Inntektskilder som først kommer i et senere år, tas med med satsen fra det første året
     * de finnes, siden et senere år beregnes med de siste satsene vi har. Satsene for en avgiftsdel summeres per
     * grunnlagsperiode, så tilleggene for sykepenger og yrkesskadetrygd regnes inn i delen. Satser på 0 % vises ikke,
     * fordi det da ikke betales avgift til Nav.
     */
    private fun trygdeavgiftssatser(trygdeavgiftsperioder: Collection<Trygdeavgiftsperiode>): TrygdeavgiftsgrunnlagVedlegg.Trygdeavgiftssatser? {
        val satserPerAvgiftsdel = trygdeavgiftsperioder.flatMap { periode ->
            val trygdedekning = periode.grunnlagMedlemskapsperiode?.hentTrygdedekning()?.name
            periode.beregningsdetaljer?.satserPerAvgiftsdel().orEmpty().map { it to trygdedekning }
        }
        val år = satserPerAvgiftsdel.map { (sats, _) -> sats.periode.fom.year }.toSet().let { år ->
            LocalDate.now().year.takeIf { it in år } ?: år.minOrNull()
        } ?: return null

        val raderPerÅr = satserPerAvgiftsdel
            .filter { (sats, _) -> sats.sats.signum() != 0 }
            .groupBy(
                { (sats, _) -> sats.periode.fom.year },
                { (sats, trygdedekning) ->
                    TrygdeavgiftsgrunnlagVedlegg.Trygdeavgiftssats(
                        inntektskildetype = sats.inntektskilde,
                        skatteplikttype = sats.skatteplikt,
                        arbeidsgiverBetalerAvgift = sats.arbeidsgiverBetalerAvgift,
                        avgiftsdel = sats.avgiftsdel,
                        trygdedekning = trygdedekning.takeIf { sats.avgiftsdel != null },
                        sats = sats.sats.normalisert(),
                    )
                },
            )
            .toSortedMap()
        val raderIÅr = raderPerÅr[år].orEmpty()
        val nyeInntektskilderSenere = raderPerÅr.filterKeys { it > år }.values.flatten()
            .filter { senere -> raderIÅr.none { it.copy(sats = senere.sats) == senere } }
            .distinctBy { it.copy(sats = BigDecimal.ZERO) }
        val satser = (raderIÅr + nyeInntektskilderSenere)
            .distinct()
            .sortedWith(compareBy({ it.inntektskildetype }, { it.avgiftsdel }, { it.skatteplikttype }, { it.arbeidsgiverBetalerAvgift }))
        if (satser.isEmpty()) return null

        val satserPerInntektskildeOgDel = satser.groupBy { it.inntektskildetype to it.avgiftsdel }.values
        return TrygdeavgiftsgrunnlagVedlegg.Trygdeavgiftssatser(
            år = minOf(år, LocalDate.now().year),
            satser = satser,
            visDekning = satser.any { it.avgiftsdel != null },
            visSkatteplikt = satserPerInntektskildeOgDel.any { rader -> rader.map { it.skatteplikttype }.distinct().size > 1 },
            visArbeidsgiveravgift = satserPerInntektskildeOgDel.any { rader -> rader.map { it.arbeidsgiverBetalerAvgift }.distinct().size > 1 },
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

    /** Lik sats skal gi én rad selv om skalaen er ulik (6.8 og 6.80), uten å gi eksponent (1E+1) i brevet. */
    private fun BigDecimal.normalisert(): BigDecimal = stripTrailingZeros().let { if (it.scale() < 0) it.setScale(0) else it }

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
