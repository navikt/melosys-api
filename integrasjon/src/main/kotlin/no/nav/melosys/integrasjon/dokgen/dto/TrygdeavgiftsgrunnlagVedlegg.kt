package no.nav.melosys.integrasjon.dokgen.dto

import com.fasterxml.jackson.annotation.JsonProperty
import no.nav.melosys.domain.avgift.Avgiftsdel
import no.nav.melosys.domain.kodeverk.Inntektskildetype
import no.nav.melosys.domain.kodeverk.Skatteplikttype
import no.nav.melosys.domain.kodeverk.Trygdedekninger
import tools.jackson.databind.annotation.JsonSerialize
import tools.jackson.databind.ext.javatime.ser.LocalDateSerializer
import java.math.BigDecimal
import java.time.LocalDate

data class TrygdeavgiftsgrunnlagVedlegg(
    val skatteforholdsperioder: List<Skatteforholdsperiode>,
    val inntektsperioder: List<Inntektsperiode>,
    val trygdeavgiftssatser: TrygdeavgiftssatserForÅr?,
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

    /**
     * Satsene uten begrensning etter 25 %-regelen eller minstebeløpet, for ett år. Skatteplikt og arbeidsgiveravgift
     * vises bare når de skiller rader med samme inntektskilde og avgiftsdel, f.eks. når skatteplikten endres i løpet
     * av året.
     */
    data class TrygdeavgiftssatserForÅr(
        @JsonProperty("år")
        val år: Int,
        val satser: List<Trygdeavgiftssats>,
        val visDekning: Boolean,
        val visSkatteplikt: Boolean,
        val visArbeidsgiveravgift: Boolean,
    )

    /** [avgiftsdel] og [trygdedekning] er bare satt for frivillig medlemskap, der satsen avhenger av dekningen. */
    data class Trygdeavgiftssats(
        val inntektskildetype: Inntektskildetype,
        val skatteplikttype: Skatteplikttype,
        val arbeidsgiversavgiftBetalesTilSkatt: Boolean?,
        val avgiftsdel: Avgiftsdel?,
        val trygdedekning: Trygdedekninger?,
        val avgiftssats: BigDecimal,
    )
}
