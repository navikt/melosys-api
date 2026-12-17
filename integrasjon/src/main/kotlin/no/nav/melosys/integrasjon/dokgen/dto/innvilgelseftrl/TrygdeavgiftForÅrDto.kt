package no.nav.melosys.integrasjon.dokgen.dto.innvilgelseftrl

import com.fasterxml.jackson.annotation.JsonProperty
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel
import no.nav.melosys.domain.avgift.Avgiftsdel
import no.nav.melosys.domain.kodeverk.Inntektskildetype
import no.nav.melosys.domain.kodeverk.Trygdedekninger
import java.math.BigDecimal

data class TrygdeavgiftForÅrDto(
    @JsonProperty("år")
    val år: Int,
    /** Regelen som avgjør hvordan året vises. Periodene i året kan være beregnet etter flere regler. */
    val beregningsregelForVisning: Avgiftsberegningsregel,
    /** Én rad per beregnet trygdeavgiftsperiode, til tabellen med vanlig sats. */
    val avgiftsperioder: List<AvgiftsperiodeDto>,
    /** Satsene i 25 %-tabellen, uten beløp. */
    val avgiftssatser: List<AvgiftssatsDto>,
    /** Hva som betales per måned for hver avgiftsdel og regel i året, til konklusjonen. Tom når året ikke er etter 25 %-regelen. */
    val avgiftPerAvgiftsdel: List<AvgiftPerAvgiftsdelDto>,
)

data class AvgiftssatsDto(
    @JsonProperty("år")
    val år: Int,
    val avgiftssats: BigDecimal?,
    val beregningsregel: Avgiftsberegningsregel,
    val inntektskildetype: Inntektskildetype?,
    val harSammenslåtteInntektskilder: Boolean,
    val trygdedekning: Trygdedekninger,
    val avgiftsdel: Avgiftsdel?,
)

data class AvgiftPerAvgiftsdelDto(
    @JsonProperty("år")
    val år: Int,
    val avgiftsdel: Avgiftsdel?,
    val beregningsregel: Avgiftsberegningsregel,
    val avgiftPerMd: BigDecimal,
)
