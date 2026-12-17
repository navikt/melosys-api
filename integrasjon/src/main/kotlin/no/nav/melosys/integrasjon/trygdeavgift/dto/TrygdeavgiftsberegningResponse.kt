package no.nav.melosys.integrasjon.trygdeavgift.dto

import no.nav.melosys.domain.avgift.Avgiftsberegningsregel
import no.nav.melosys.domain.avgift.Avgiftsdel
import no.nav.melosys.domain.kodeverk.Inntektskildetype
import no.nav.melosys.domain.kodeverk.Skatteplikttype
import java.math.BigDecimal

data class TrygdeavgiftsberegningResponse(
    val beregnetPeriode: TrygdeavgiftsperiodeDto,
    val grunnlag: TrygdeavgiftsgrunnlagDto,
    val grunnlagListe: List<TrygdeavgiftsgrunnlagDto>,
    val beregningsregel: Avgiftsberegningsregel,
    val avgiftsdel: String? = null,
    val beregningsforklaring: BeregningsforklaringDto? = null,
    val satser: List<SatsDto>? = null,
)

data class SatsDto(
    val sats: BigDecimal,
    val avgiftsdel: Avgiftsdel?,
    val grunnlag: SatsgrunnlagDto,
)

data class SatsgrunnlagDto(
    val dekning: String,
    val periode: DatoPeriodeDto,
    val inntektskilde: Inntektskildetype,
    val skatteplikt: Skatteplikttype,
    val arbeidsgiverBetalerAvgift: Boolean?,
)
