package no.nav.melosys.integrasjon.dokgen.dto

import no.nav.melosys.domain.kodeverk.Inntektskildetype
import no.nav.melosys.domain.kodeverk.Skatteplikttype
import tools.jackson.databind.annotation.JsonSerialize
import tools.jackson.databind.ext.javatime.ser.LocalDateSerializer
import java.math.BigDecimal
import java.time.LocalDate

data class TrygdeavgiftsgrunnlagVedlegg(
    val skatteforholdsperioder: List<Skatteforholdsperiode>,
    val inntektsperioder: List<Inntektsperiode>,
) {
    data class Skatteforholdsperiode(
        @JsonSerialize(using = LocalDateSerializer::class) val fom: LocalDate,
        @JsonSerialize(using = LocalDateSerializer::class) val tom: LocalDate?,
        val skatteplikttype: Skatteplikttype,
    )

    data class Inntektsperiode(
        @JsonSerialize(using = LocalDateSerializer::class) val fom: LocalDate,
        @JsonSerialize(using = LocalDateSerializer::class) val tom: LocalDate?,
        val inntektskildetype: Inntektskildetype,
        val arbeidsgiversavgiftBetalesTilSkatt: Boolean,
        val avgiftspliktigInntekt: BigDecimal?,
        val erMaanedsbelop: Boolean,
    )
}
