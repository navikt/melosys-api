package no.nav.melosys.service.dokument.brev.mapper

import io.getunleash.Unleash
import no.nav.melosys.domain.avgift.Beregningsdetaljer
import no.nav.melosys.domain.avgift.Trygdeavgiftsperiode
import no.nav.melosys.domain.kodeverk.Inntektskildetype
import no.nav.melosys.domain.kodeverk.Skatteplikttype
import no.nav.melosys.domain.kodeverk.Trygdeavgiftmottaker
import no.nav.melosys.domain.kodeverk.Trygdedekninger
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
            trygdeavgiftssatser = trygdeavgiftssatserForÅr(trygdeavgiftsperioder),
        )
    }

    /**
     * Ligger alle periodene frem i tid, er de beregnet med satsene for inneværende år, så overskriften sier inneværende
     * år. Satser på 0 % vises ikke, fordi det da ikke betales avgift til Nav.
     */
    private fun trygdeavgiftssatserForÅr(
        trygdeavgiftsperioder: Collection<Trygdeavgiftsperiode>,
    ): TrygdeavgiftsgrunnlagVedlegg.TrygdeavgiftssatserForÅr? {
        val iÅr = LocalDate.now().year
        val satserMedTrygdeavgiftsperiode = trygdeavgiftsperioder.flatMap { trygdeavgiftsperiode ->
            trygdeavgiftsperiode.beregningsdetaljer?.satserPerAvgiftsdel().orEmpty().map { trygdeavgiftsperiode to it }
        }
        val årMedSatser = satserMedTrygdeavgiftsperiode.map { (_, satsForAvgiftsdel) -> satsForAvgiftsdel.periode.fom.year }.toSet()
        val valgtÅr = iÅr.takeIf { it in årMedSatser } ?: årMedSatser.minOrNull() ?: return null

        val raderPerÅr = satserMedTrygdeavgiftsperiode
            .filter { (_, satsForAvgiftsdel) -> satsForAvgiftsdel.sats.signum() != 0 }
            .groupBy(
                { (_, satsForAvgiftsdel) -> satsForAvgiftsdel.periode.fom.year },
                { (trygdeavgiftsperiode, satsForAvgiftsdel) -> tilTrygdeavgiftssats(trygdeavgiftsperiode, satsForAvgiftsdel) },
            )
            .toSortedMap()
        val raderIValgtÅr = raderPerÅr[valgtÅr].orEmpty()
        // Senere år beregnes med de siste satsene vi har. Det er satsene for valgt år bare når valgt år ikke er passert.
        val raderBareISenereÅr = if (valgtÅr < iÅr) emptyList() else raderPerÅr.filterKeys { it > valgtÅr }.values.flatten()
            .filter { senere -> raderIValgtÅr.none { it.utenAvgiftssats() == senere.utenAvgiftssats() } }
            .distinctBy { it.utenAvgiftssats() }
        val rader = (raderIValgtÅr + raderBareISenereÅr)
            .distinct()
            .sortedWith(compareBy({ it.inntektskildetype }, { it.avgiftsdel }, { it.skatteplikttype }, { it.arbeidsgiversavgiftBetalesTilSkatt }))
        if (rader.isEmpty()) return null

        val raderPerInntektskildeOgAvgiftsdel = rader.groupBy { it.inntektskildetype to it.avgiftsdel }.values
        return TrygdeavgiftsgrunnlagVedlegg.TrygdeavgiftssatserForÅr(
            år = minOf(valgtÅr, iÅr),
            satser = rader,
            visDekning = rader.any { it.avgiftsdel != null },
            visSkatteplikt = raderPerInntektskildeOgAvgiftsdel.any { raderMedSammeKildeOgDel ->
                raderMedSammeKildeOgDel.map { it.skatteplikttype }.distinct().size > 1
            },
            visArbeidsgiveravgift = raderPerInntektskildeOgAvgiftsdel.any { raderMedSammeKildeOgDel ->
                raderMedSammeKildeOgDel.map { it.arbeidsgiversavgiftBetalesTilSkatt }.distinct().size > 1
            },
        )
    }

    private fun tilTrygdeavgiftssats(
        trygdeavgiftsperiode: Trygdeavgiftsperiode,
        satsForAvgiftsdel: Beregningsdetaljer.SatsForAvgiftsdel,
    ) = TrygdeavgiftsgrunnlagVedlegg.Trygdeavgiftssats(
        inntektskildetype = satsForAvgiftsdel.inntektskilde,
        skatteplikttype = satsForAvgiftsdel.skatteplikt,
        arbeidsgiversavgiftBetalesTilSkatt = satsForAvgiftsdel.arbeidsgiverBetalerAvgift,
        avgiftsdel = satsForAvgiftsdel.avgiftsdel,
        trygdedekning = satsForAvgiftsdel.avgiftsdel?.let { trygdeavgiftsperiode.trygdedekningPå(satsForAvgiftsdel.periode.fom) },
        avgiftssats = satsForAvgiftsdel.sats.normalisert(),
    )

    /** Etter 25 %-regelen kan én trygdeavgiftsperiode dekke flere medlemskapsperioder med ulik dekning. */
    private fun Trygdeavgiftsperiode.trygdedekningPå(dato: LocalDate): Trygdedekninger =
        grunnlagListe.map { it.hentAvgiftspliktigperiode() }
            .filter { it.inkluderer(dato) }
            .map { it.hentTrygdedekning() }
            .distinct()
            .singleOrNull()
            ?: hentGrunnlagAvgiftsperiode().hentTrygdedekning()

    private fun TrygdeavgiftsgrunnlagVedlegg.Trygdeavgiftssats.utenAvgiftssats() = copy(avgiftssats = BigDecimal.ZERO)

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
