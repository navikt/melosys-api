package no.nav.melosys.service.dokument.brev.mapper

import jakarta.transaction.Transactional
import no.nav.melosys.domain.Behandling
import no.nav.melosys.domain.Behandlingsresultat
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel
import no.nav.melosys.domain.avgift.Trygdeavgiftsperiode
import no.nav.melosys.domain.brev.ÅrsavregningVedtakBrevBestilling
import no.nav.melosys.domain.kodeverk.EndeligAvgiftValg.MANUELL_ENDELIG_AVGIFT
import no.nav.melosys.domain.kodeverk.Fullmaktstype
import no.nav.melosys.domain.kodeverk.Inntektskildetype
import no.nav.melosys.domain.kodeverk.Inntektskildetype.MISJONÆR
import no.nav.melosys.domain.kodeverk.Medlemskapstyper
import no.nav.melosys.domain.kodeverk.Skatteplikttype
import no.nav.melosys.exception.FunksjonellException
import no.nav.melosys.integrasjon.dokgen.dto.SvarAlternativ
import no.nav.melosys.integrasjon.dokgen.dto.ÅrsavregningVedtaksbrev
import no.nav.melosys.service.avgift.MinstebeløpService
import no.nav.melosys.service.avgift.TrygdeavgiftsberegningService
import no.nav.melosys.service.avgift.aarsavregning.*
import no.nav.melosys.service.avgift.aarsavregning.totalbeloep.TotalbeløpBeregner
import no.nav.melosys.service.avgift.aarsavregning.totalbeloep.TotalbeløpBeregner.kalkulertMndInntekt
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.math.RoundingMode

@Component
class ÅrsavregningVedtakMapper(
    private val årsavregningService: ÅrsavregningService,
    private val trygdeavgiftsberegningService: TrygdeavgiftsberegningService,
    private val minstebeløpService: MinstebeløpService
) {
    @Transactional
    internal fun mapÅrsavregning(
        brevbestilling: ÅrsavregningVedtakBrevBestilling,
        behandlingsresultat: Behandlingsresultat
    ): ÅrsavregningVedtaksbrev {
        val behandlingsId = brevbestilling.behandlingId
        val årsavregningModel = årsavregningService.finnÅrsavregningForBehandling(behandlingsId)
            ?: throw FunksjonellException("Finner ingen årsavregning for behandling $behandlingsId")

        if (årsavregningModel.endeligAvgiftValg == MANUELL_ENDELIG_AVGIFT) {
            return mapManueltBeregnetÅrsavregning(brevbestilling, behandlingsresultat.hentBehandling(), årsavregningModel)
        }

        val behandling = behandlingsresultat.hentBehandling()
        val fagsak = behandling.fagsak
        val erPensjonist = behandling.erPensjonist()
        val sakstype = fagsak.type
        val pliktigMedlemskap = harPliktigMedlemskap(årsavregningModel.tidligereTrygdeavgiftsGrunnlag?.avgiftspliktigperioder)
        val pliktigMedlemskapNyttgrunnlag = harPliktigMedlemskap(årsavregningModel.nyttTrygdeavgiftsGrunnlag?.avgiftspliktigperioder)
        val erNyÅrsavregning =
            behandlingsresultat.årsavregning?.tidligereBehandlingsresultat
                ?.let {
                    it.behandling?.erÅrsavregning() == true &&
                        it.årsavregning?.aar == behandlingsresultat.hentÅrsavregning().aar
                } ?: false
        val minstebelop = minstebeløpService.finnMinstebeløp(årsavregningModel.endeligAvgift + årsavregningModel.tidligereAvgift)
        val endeligTrygdeavgift = avgiftsPeriodeMapper(pliktigMedlemskapNyttgrunnlag, årsavregningModel.endeligAvgift)
        val forskuddsvisFakturertTrygdeavgift = avgiftsPeriodeMapper(pliktigMedlemskap, årsavregningModel.tidligereAvgift)
        val endeligTotalbeløp = årsavregningModel.beregnetAvgiftBelop
            ?: throw FunksjonellException("BeregnetAvgiftBelop finnes ikke for behandling $behandlingsId")
        val differansebeløp = årsavregningModel.tilFaktureringBeloep ?: BigDecimal.ZERO

        return ÅrsavregningVedtaksbrev(
            brevBestilling = brevbestilling,
            årsavregningsår = behandlingsresultat.hentÅrsavregning().aar,
            endeligTrygdeavgift = endeligTrygdeavgift,
            forskuddsvisFakturertTrygdeavgift = forskuddsvisFakturertTrygdeavgift,
            endeligTrygdeavgiftTotalbeløp = endeligTotalbeløp,
            forskuddsvisFakturertTrygdeavgiftTotalbeløp = tidligereBetaltTotalt(endeligTotalbeløp, differansebeløp),
            differansebeløp = differansebeløp,
            minimumsbeløpForFakturering = ÅrsavregningKonstanter.MINIMUM_BELØP_FAKTURERING.beløp,
            harGrunnlagKunFraMelosys = harGrunnlagKunFraMelosys(årsavregningModel),
            innledningFritekst = brevbestilling.innledningFritekstAarsavregning,
            begrunnelseFritekst = brevbestilling.begrunnelseFritekstAarsavregning,
            pliktigMedlemskap = pliktigMedlemskap,
            eøsEllerTrygdeavtale = fagsak.erSakstypeEøs() || fagsak.erSakstypeTrygdeavtale(),
            fullmektigTrygdeavgift = finnFullmektigTrygdeavgift(behandlingsresultat.hentBehandling()),
            harSkjoennsfastsattInntektsgrunnlag = årsavregningModel.harSkjoennsfastsattInntektsgrunnlag,
            erNyÅrsavregning = erNyÅrsavregning,
            erPensjonist = erPensjonist,
            sakstype = sakstype,
            harMisjonaerInntekt = harMisjonaerInntekt(årsavregningModel.endeligAvgift, årsavregningModel.tidligereAvgift),
            minstebelopVerdi = minstebelop?.beloep,
            minstebelopAar = minstebelop?.aar,
            harMinstebelopEndelig = årsavregningModel.endeligAvgift.harPeriodeMedBeregningsregel(Avgiftsberegningsregel.MINSTEBELØP),
            har25ProsentRegelEndelig = årsavregningModel.endeligAvgift.harPeriodeMedBeregningsregel(Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL),
            harMinstebelopForskuddsvis = årsavregningModel.tidligereAvgift.harPeriodeMedBeregningsregel(Avgiftsberegningsregel.MINSTEBELØP),
            har25ProsentRegelForskuddsvis = årsavregningModel.tidligereAvgift.harPeriodeMedBeregningsregel(Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL)
        )
    }

    private fun mapManueltBeregnetÅrsavregning(
        brevbestilling: ÅrsavregningVedtakBrevBestilling,
        behandling: Behandling,
        årsavregningModel: ÅrsavregningModel
    ):
        ÅrsavregningVedtaksbrev {
        val fagsak = behandling.fagsak
        val pliktigMedlemskap = harPliktigMedlemskap(årsavregningModel.tidligereTrygdeavgiftsGrunnlag?.avgiftspliktigperioder)
        val erNyÅrsavregning = årsavregningModel.tidligereÅrsavregningmanueltAvgiftBeloep != null
        val minstebelop = minstebeløpService.finnMinstebeløp(årsavregningModel.tidligereAvgift)
        val erPensjonist = behandling.erPensjonist()
        val sakstype = behandling.fagsak.type
        val endeligTotalbeløp = årsavregningModel.manueltAvgiftBeloep
            ?: throw FunksjonellException("Manuelt beregnet avgift finnes ikke for behandling ${behandling.id}")
        val differansebeløp = årsavregningModel.tilFaktureringBeloep ?: BigDecimal.ZERO
        return ÅrsavregningVedtaksbrev(
            brevBestilling = brevbestilling,
            årsavregningsår = årsavregningModel.år,
            endeligTrygdeavgift = emptyList(),
            forskuddsvisFakturertTrygdeavgift = avgiftsPeriodeMapper(pliktigMedlemskap, årsavregningModel.tidligereAvgift),
            endeligTrygdeavgiftTotalbeløp = endeligTotalbeløp,
            forskuddsvisFakturertTrygdeavgiftTotalbeløp = tidligereBetaltTotalt(endeligTotalbeløp, differansebeløp),
            differansebeløp = differansebeløp,
            minimumsbeløpForFakturering = ÅrsavregningKonstanter.MINIMUM_BELØP_FAKTURERING.beløp,
            harGrunnlagKunFraMelosys = harGrunnlagKunFraMelosys(årsavregningModel),
            innledningFritekst = brevbestilling.innledningFritekstAarsavregning,
            begrunnelseFritekst = brevbestilling.begrunnelseFritekstAarsavregning,
            pliktigMedlemskap = pliktigMedlemskap,
            eøsEllerTrygdeavtale = fagsak.erSakstypeEøs() || fagsak.erSakstypeTrygdeavtale(),
            fullmektigTrygdeavgift = finnFullmektigTrygdeavgift(behandling),
            harSkjoennsfastsattInntektsgrunnlag = årsavregningModel.harSkjoennsfastsattInntektsgrunnlag,
            erNyÅrsavregning = erNyÅrsavregning,
            harMisjonaerInntekt = harMisjonaerInntekt(emptyList(), årsavregningModel.tidligereAvgift),
            minstebelopVerdi = minstebelop?.beloep,
            minstebelopAar = minstebelop?.aar,
            harMinstebelopForskuddsvis = årsavregningModel.tidligereAvgift.harPeriodeMedBeregningsregel(Avgiftsberegningsregel.MINSTEBELØP),
            har25ProsentRegelForskuddsvis = årsavregningModel.tidligereAvgift.harPeriodeMedBeregningsregel(Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL),
            erPensjonist = erPensjonist,
            sakstype = sakstype
        )
    }

    private fun avgiftsPeriodeMapper(
        medlemskapsTypePliktig: Boolean,
        trygdeavgiftsperioder: List<Trygdeavgiftsperiode>
    ): List<ÅrsavregningVedtaksbrev.Avgiftsperiode> {
        return trygdeavgiftsperioder.map { trygdeavgiftsperiode ->
            val grunnlagsInntektsperiode = trygdeavgiftsperiode.grunnlagInntekstperiode
                ?: throw IllegalStateException("trygdeavgiftsperioden må ha en inntektsperiode")

            ÅrsavregningVedtaksbrev.Avgiftsperiode(
                fom = trygdeavgiftsperiode.fom,
                tom = trygdeavgiftsperiode.tom,
                avgiftssats = trygdeavgiftsperiode.trygdesats,
                avgiftPerMd = trygdeavgiftsperiode.trygdeavgiftsbeløpMd.hentVerdi(),
                avgiftspliktigInntektPerMd = grunnlagsInntektsperiode.kalkulertMndInntekt(),
                totalavgift = TotalbeløpBeregner.totalbeløpForPeriode(
                    trygdeavgiftsperiode.fom,
                    trygdeavgiftsperiode.tom,
                    trygdeavgiftsperiode.trygdeavgiftsbeløpMd.hentVerdi()
                ).setScale(0, RoundingMode.HALF_UP),
                totalinntekt = trygdeavgiftsperiode.totalinntekt().setScale(0, RoundingMode.HALF_UP),
                inntektskilde = grunnlagsInntektsperiode.type.beskrivelse,
                harSammenslåtteInntektskilder = trygdeavgiftsperiode.harSammenslåtteInntektskilder,
                trygdedekning = trygdeavgiftsperiode.hentGrunnlagAvgiftsperiode().hentTrygdedekning().name,
                avgiftsdel = trygdeavgiftsperiode.avgiftsdel,
                arbeidsgiveravgiftBetalt = arbeidsGiverAvgiftBetalesTilSkatt(
                    medlemskapsTypePliktig,
                    grunnlagsInntektsperiode.isArbeidsgiversavgiftBetalesTilSkatt,
                    grunnlagsInntektsperiode.type
                ),
                skatteplikt = trygdeavgiftsperiode.grunnlagSkatteforholdTilNorge!!
                    .skatteplikttype == Skatteplikttype.SKATTEPLIKTIG,
                beregningsregel = trygdeavgiftsperiode.beregningsregel
            )
        }.sortedWith(compareBy({ it.fom }, { it.avgiftsdel }))
    }

    /**
     * Inntekten i perioden, summert over inntektskildene når flere er slått sammen (25 %-regelen).
     */
    private fun Trygdeavgiftsperiode.totalinntekt(): BigDecimal =
        grunnlagListe.map { it.inntektsperiode }.distinctBy { it.id ?: it }
            .ifEmpty { listOf(hentGrunnlagInntekstperiode()) }
            .sumOf { inntektsperiode ->
                val fom = maxOf(inntektsperiode.fom, periodeFra)
                val tom = minOf(inntektsperiode.tom, periodeTil)
                if (fom > tom) BigDecimal.ZERO
                else TotalbeløpBeregner.totalbeløpForPeriode(fom, tom, inntektsperiode.kalkulertMndInntekt())
            }

    private fun harGrunnlagKunFraMelosys(årsavregning: ÅrsavregningModel): Boolean =
        (årsavregning.harInnbetaltTrygdeavgift == null || årsavregning.harInnbetaltTrygdeavgift != true) && årsavregning.tidligereTrygdeavgiftsGrunnlag != null

    /**
     * Tidligere betalt for året, utledet fra de to andre beløpene i brevet slik at regnestykket alltid går opp.
     * Samme definisjon som [no.nav.melosys.domain.avgift.Årsavregning.hentTidligereBetaltTotalt].
     */
    private fun tidligereBetaltTotalt(endeligTotalbeløp: BigDecimal, differansebeløp: BigDecimal): BigDecimal =
        endeligTotalbeløp - differansebeløp

    private fun finnFullmektigTrygdeavgift(behandling: Behandling): String? =
        behandling.fagsak.finnFullmektig(Fullmaktstype.FULLMEKTIG_TRYGDEAVGIFT)
            ?.let { trygdeavgiftsberegningService.finnFakturamottakerNavn(behandling.id) }


    private fun arbeidsGiverAvgiftBetalesTilSkatt(
        medlemskapstypePliktig: Boolean,
        arbeidsgiverAvgiftBetalesTilSkatt: Boolean,
        inntektskildeType: Inntektskildetype
    ): SvarAlternativ = when {
        arbeidsgiverAvgiftBetalesTilSkatt -> SvarAlternativ.JA
        arbAvgBetalesKreves(medlemskapstypePliktig, inntektskildeType) -> SvarAlternativ.NEI
        else -> SvarAlternativ.IKKE_RELEVANT
    }

    private fun arbAvgBetalesKreves(medlemskapsTypeErPliktig: Boolean, inntektskildeType: Inntektskildetype): Boolean {
        return !medlemskapsTypeErPliktig && inntektskildeType !== MISJONÆR
    }

    private fun harMisjonaerInntekt(
        endeligAvgift: List<Trygdeavgiftsperiode>,
        tidligereAvgift: List<Trygdeavgiftsperiode>
    ): Boolean = (endeligAvgift + tidligereAvgift)
        .any { it.grunnlagInntekstperiode?.type == MISJONÆR }

    private fun List<Trygdeavgiftsperiode>.harPeriodeMedBeregningsregel(regel: Avgiftsberegningsregel): Boolean =
        any { it.beregningsregel == regel }

    private fun harPliktigMedlemskap(avgiftspliktigPerioder: List<Avgiftsperiode>?): Boolean {
        return avgiftspliktigPerioder?.takeIf { it.isNotEmpty() }
            ?.all { when (it) {
                is AvgiftsperiodeMedBestemmelse -> it.medlemskapstyper == Medlemskapstyper.PLIKTIG
                is HelseutgiftDekkesPeriodeForAvgift -> it.medlemskapstype == Medlemskapstyper.PLIKTIG
            } } == true
    }
}
