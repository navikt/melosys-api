package no.nav.melosys.service.dokument.brev.mapper

import io.getunleash.Unleash
import no.nav.melosys.domain.avgift.Avgiftsdel
import no.nav.melosys.domain.avgift.Beregningsdetaljer
import no.nav.melosys.domain.avgift.Trygdeavgiftsperiode
import no.nav.melosys.domain.kodeverk.Inntektskildetype
import no.nav.melosys.domain.kodeverk.Skatteplikttype
import no.nav.melosys.domain.kodeverk.Trygdeavgiftmottaker
import no.nav.melosys.domain.kodeverk.Trygdedekninger
import no.nav.melosys.featuretoggle.ToggleName
import no.nav.melosys.integrasjon.dokgen.dto.TrygdeavgiftsgrunnlagVedlegg
import no.nav.melosys.integrasjon.dokgen.dto.TrygdeavgiftsgrunnlagVedlegg.Trygdeavgiftssats
import no.nav.melosys.integrasjon.dokgen.dto.TrygdeavgiftsgrunnlagVedlegg.TrygdeavgiftssatserForÅr
import no.nav.melosys.service.avgift.model.InntektsperiodeModel
import no.nav.melosys.service.avgift.skalBetalesTilNav
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.time.LocalDate
import java.util.SortedMap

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
            trygdeavgiftssatser = trygdeavgiftssatserForÅr(trygdeavgiftsperioder),
        )
    }

    /**
     * Ligger alle periodene frem i tid, er de beregnet med satsene for inneværende år, så overskriften sier inneværende
     * år.
     */
    private fun trygdeavgiftssatserForÅr(
        trygdeavgiftsperioder: Collection<Trygdeavgiftsperiode>,
    ): TrygdeavgiftssatserForÅr? {
        val iÅr = LocalDate.now().year
        val raderPerÅr = tilRaderPerÅr(trygdeavgiftsperioder)
        val valgtÅr = velgÅrForSatsene(raderPerÅr.keys, iÅr) ?: return null
        val rader = raderForSatstabellen(raderPerÅr, valgtÅr, iÅr).ifEmpty { return null }

        return TrygdeavgiftssatserForÅr(år = minOf(valgtÅr, iÅr), satser = rader)
    }

    /**
     * Satser på 0 % tas ikke med, fordi det da ikke betales avgift til Nav. Et år med bare 0 % er likevel med, uten
     * rader, så det kan bli valgt år.
     */
    private fun tilRaderPerÅr(trygdeavgiftsperioder: Collection<Trygdeavgiftsperiode>): SortedMap<Int, List<Trygdeavgiftssats>> =
        trygdeavgiftsperioder
            .flatMap { trygdeavgiftsperiode ->
                satsPerAvgiftsdel(trygdeavgiftsperiode.beregningsdetaljer).map { (grunnlag, sats) ->
                    Triple(trygdeavgiftsperiode, grunnlag, sats)
                }
            }
            .groupBy { (_, grunnlag, _) -> grunnlag.periode.fom.year }
            .mapValues { (_, satserIÅret) ->
                satserIÅret
                    .filter { (_, _, sats) -> sats.signum() != 0 }
                    .map { (trygdeavgiftsperiode, grunnlag, sats) -> tilTrygdeavgiftssats(trygdeavgiftsperiode, grunnlag, sats) }
            }
            .toSortedMap()

    private fun satsPerAvgiftsdel(beregningsdetaljer: Beregningsdetaljer?): Map<GrunnlagForAvgiftsdel, BigDecimal> =
        beregningsdetaljer?.satser.orEmpty()
            .groupBy { sats ->
                GrunnlagForAvgiftsdel(
                    avgiftsdel = sats.avgiftsdel,
                    periode = sats.grunnlag.periode,
                    inntektskilde = sats.grunnlag.inntektskilde,
                    skatteplikt = sats.grunnlag.skatteplikt,
                    arbeidsgiverBetalerAvgift = sats.grunnlag.arbeidsgiverBetalerAvgift,
                )
            }
            .mapValues { (_, satserForDelen) -> satserForDelen.sumOf { it.sats } }

    private fun velgÅrForSatsene(årMedSatser: Set<Int>, iÅr: Int): Int? = when {
        iÅr in årMedSatser -> iÅr
        årMedSatser.all { it < iÅr } -> årMedSatser.maxOrNull()
        else -> årMedSatser.minOrNull()
    }

    /**
     * Radene fra valgt år, og kombinasjoner som først kommer i et senere år. Senere år beregnes med de siste satsene vi
     * har, og det er satsene for valgt år bare når valgt år ikke er passert.
     */
    private fun raderForSatstabellen(
        raderPerÅr: SortedMap<Int, List<Trygdeavgiftssats>>,
        valgtÅr: Int,
        iÅr: Int,
    ): List<Trygdeavgiftssats> {
        val raderIValgtÅr = raderPerÅr[valgtÅr].orEmpty()
        val raderBareISenereÅr = if (valgtÅr < iÅr) emptyList() else raderPerÅr.filterKeys { it > valgtÅr }.values.flatten()
            .filter { senere -> raderIValgtÅr.none { it.utenAvgiftssats() == senere.utenAvgiftssats() } }
            .distinctBy { it.utenAvgiftssats() }
        return (raderIValgtÅr + raderBareISenereÅr)
            .distinct()
            .sortedWith(compareBy({ it.inntektskildetype }, { it.avgiftsdel }, { it.skatteplikttype }, { it.arbeidsgiversavgiftBetalesTilSkatt }))
    }

    private fun tilTrygdeavgiftssats(
        trygdeavgiftsperiode: Trygdeavgiftsperiode,
        grunnlag: GrunnlagForAvgiftsdel,
        sats: BigDecimal,
    ) = Trygdeavgiftssats(
        inntektskildetype = grunnlag.inntektskilde,
        skatteplikttype = grunnlag.skatteplikt,
        arbeidsgiversavgiftBetalesTilSkatt = grunnlag.arbeidsgiverBetalerAvgift,
        avgiftsdel = grunnlag.avgiftsdel,
        trygdedekning = grunnlag.avgiftsdel?.let { trygdeavgiftsperiode.trygdedekningPå(grunnlag.periode.fom) },
        avgiftssats = sats.utenAvsluttendeNuller(),
    )

    /** Etter 25 %-regelen kan én trygdeavgiftsperiode dekke flere medlemskapsperioder med ulik dekning. */
    private fun Trygdeavgiftsperiode.trygdedekningPå(dato: LocalDate): Trygdedekninger =
        grunnlagListe.map { it.hentAvgiftspliktigperiode() }
            .filter { it.inkluderer(dato) }
            .map { it.hentTrygdedekning() }
            .distinct()
            .singleOrNull()
            ?: hentGrunnlagAvgiftsperiode().hentTrygdedekning()

    private fun Trygdeavgiftssats.utenAvgiftssats() = copy(avgiftssats = BigDecimal.ZERO)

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
    private fun BigDecimal.utenAvsluttendeNuller(): BigDecimal = stripTrailingZeros().let { if (it.scale() < 0) it.setScale(0) else it }

    /** Samme regel som trygdeavgift-steget i melosys-web (bruttoInntektKreves). */
    private fun bruttoinntektErRelevant(inntektsperiode: InntektsperiodeModel, erSkattepliktigIHelePerioden: Boolean): Boolean =
        !erSkattepliktigIHelePerioden ||
            inntektsperiode.type in INNTEKTSKILDETYPER_MED_BRUTTOINNTEKT ||
            (inntektsperiode.type in INNTEKTSKILDETYPER_MED_BRUTTOINNTEKT_UTEN_ARBEIDSGIVERSAVGIFT && !inntektsperiode.arbeidsgiversavgiftBetalesTilSkatt)

    private data class GrunnlagForAvgiftsdel(
        val avgiftsdel: Avgiftsdel?,
        val periode: Beregningsdetaljer.Periode,
        val inntektskilde: Inntektskildetype,
        val skatteplikt: Skatteplikttype,
        val arbeidsgiverBetalerAvgift: Boolean?,
    )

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
