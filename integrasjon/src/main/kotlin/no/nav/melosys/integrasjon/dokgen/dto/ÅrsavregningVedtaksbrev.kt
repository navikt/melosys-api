package no.nav.melosys.integrasjon.dokgen.dto

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel
import no.nav.melosys.domain.avgift.Avgiftsdel
import no.nav.melosys.domain.brev.ÅrsavregningVedtakBrevBestilling
import no.nav.melosys.domain.kodeverk.Mottakerroller
import no.nav.melosys.domain.kodeverk.Sakstyper
import java.math.BigDecimal
import java.time.LocalDate

@JsonInclude(JsonInclude.Include.NON_NULL)
class ÅrsavregningVedtaksbrev(
    brevBestilling: ÅrsavregningVedtakBrevBestilling,
    @JsonProperty("årsavregningsår")
    val årsavregningsår: Int,
    val endeligTrygdeavgift: List<Avgiftsperiode>,
    val forskuddsvisFakturertTrygdeavgift: List<Avgiftsperiode>,
    val endeligTrygdeavgiftTotalbeløp: BigDecimal,
    val forskuddsvisFakturertTrygdeavgiftTotalbeløp: BigDecimal,
    val differansebeløp: BigDecimal,
    val minimumsbeløpForFakturering: BigDecimal,
    val harGrunnlagKunFraMelosys: Boolean,
    val innledningFritekst: String?,
    val begrunnelseFritekst: String?,
    val pliktigMedlemskap: Boolean,
    val eøsEllerTrygdeavtale: Boolean,
    val fullmektigTrygdeavgift: String?,
    val harSkjoennsfastsattInntektsgrunnlag: Boolean,
    val erNyÅrsavregning: Boolean,
    val harMisjonaerInntekt: Boolean = false,
    val minstebelopVerdi: BigDecimal? = null,
    val minstebelopAar: Int? = null,
    val harMinstebelopEndelig: Boolean = false,
    val har25ProsentRegelEndelig: Boolean = false,
    val harMinstebelopForskuddsvis: Boolean = false,
    val har25ProsentRegelForskuddsvis: Boolean = false,
    val erPensjonist: Boolean? = false,
    val sakstype: Sakstyper? = null
) : DokgenDto(brevBestilling, Mottakerroller.BRUKER) {
    constructor(
        brevBestilling: ÅrsavregningVedtakBrevBestilling,
        årsavregningsår: Int,
        endeligTrygdeavgift: List<Avgiftsperiode>,
        forskuddsvisFakturertTrygdeavgift: List<Avgiftsperiode>,
        endeligTrygdeavgiftTotalbeløp: BigDecimal,
        forskuddsvisFakturertTrygdeavgiftTotalbeløp: BigDecimal,
        differansebeløp: BigDecimal,
        minimumsbeløpForFakturering: BigDecimal,
        harGrunnlagKunFraMelosys: Boolean,
        pliktigMedlemskap: Boolean,
        eøsEllerTrygdeavtale: Boolean,
        fullmektigTrygdeavgift: String?,
        harSkjoennsfastsattInntektsgrunnlag: Boolean,
        erNyÅrsavregning: Boolean = false,
        erPensjonist: Boolean = false,
        sakstype: Sakstyper? = null
    ) : this(
        brevBestilling = brevBestilling,
        årsavregningsår = årsavregningsår,
        endeligTrygdeavgift = endeligTrygdeavgift,
        forskuddsvisFakturertTrygdeavgift = forskuddsvisFakturertTrygdeavgift,
        endeligTrygdeavgiftTotalbeløp = endeligTrygdeavgiftTotalbeløp,
        forskuddsvisFakturertTrygdeavgiftTotalbeløp = forskuddsvisFakturertTrygdeavgiftTotalbeløp,
        differansebeløp = differansebeløp,
        minimumsbeløpForFakturering = minimumsbeløpForFakturering,
        harGrunnlagKunFraMelosys = harGrunnlagKunFraMelosys,
        innledningFritekst = brevBestilling.innledningFritekstAarsavregning,
        begrunnelseFritekst = brevBestilling.begrunnelseFritekstAarsavregning,
        pliktigMedlemskap = pliktigMedlemskap,
        eøsEllerTrygdeavtale = eøsEllerTrygdeavtale,
        fullmektigTrygdeavgift = fullmektigTrygdeavgift,
        harSkjoennsfastsattInntektsgrunnlag = harSkjoennsfastsattInntektsgrunnlag,
        erNyÅrsavregning = erNyÅrsavregning,
        erPensjonist = erPensjonist,
        sakstype = sakstype
    )

    data class Avgiftsperiode(
        val fom: LocalDate,
        val tom: LocalDate,
        val avgiftssats: BigDecimal?,
        val avgiftPerMd: BigDecimal,
        val avgiftspliktigInntektPerMd: BigDecimal,
        val totalavgift: BigDecimal,
        val totalinntekt: BigDecimal,
        val inntektskilde: String,
        val harSammenslåtteInntektskilder: Boolean = false,
        val trygdedekning: String,
        val avgiftsdel: Avgiftsdel? = null,
        val arbeidsgiveravgiftBetalt: SvarAlternativ,
        val skatteplikt: Boolean,
        val beregningsregel: Avgiftsberegningsregel
    )
}
