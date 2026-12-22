package no.nav.melosys.domain.avgift

import no.nav.melosys.domain.kodeverk.Inntektskildetype
import no.nav.melosys.domain.kodeverk.Skatteplikttype
import java.math.BigDecimal
import java.time.LocalDate

/**
 * Detaljer fra trygdeavgiftsberegningen som brukes til å forklare avgiften i brev. Brukes ikke i fakturering.
 * Lagres som JSON, slik at flere detaljer kan legges til uten migrering.
 *
 * Feltene speiler svaret fra melosys-trygdeavgift-beregning, slik at de samme begrepene brukes begge steder.
 */
data class Beregningsdetaljer(
    val satser: List<Sats> = emptyList(),
) {
    /**
     * Satsen for én dekning i én grunnlagsperiode, også når avgiften er begrenset av 25 %-regelen eller inntekten
     * er under minstebeløpet. En trygdeavgiftsperiode kan dekke flere grunnlagsperioder med ulik sats, f.eks. når
     * skatteplikten eller dekningen endres i løpet av året.
     *
     * For frivillig medlemskap er [Grunnlag.dekning] helse, pensjon eller et av tilleggene (f.eks.
     * HELSE_UTEN_SYKEPENGER og TILLEGG_SYKEPENGER), og satsene for en avgiftsdel i samme periode summeres til satsen
     * for delen. For pliktig medlemskap er dekningen lav, mellom eller høy sats eller NATO-satsen, og [avgiftsdel] er
     * null.
     */
    data class Sats(
        val sats: BigDecimal,
        val avgiftsdel: Avgiftsdel?,
        val grunnlag: Grunnlag,
    )

    /**
     * Dekningen og forholdene satsen er valgt ut fra. [dekning] er koden fra beregningstjenesten og lagres som tekst,
     * så nye koder ikke gjør lagrede data uleselige.
     */
    data class Grunnlag(
        val dekning: String,
        val periode: Periode,
        val inntektskilde: Inntektskildetype,
        val skatteplikt: Skatteplikttype,
        val arbeidsgiverBetalerAvgift: Boolean?,
    )

    data class Periode(
        val fom: LocalDate,
        val tom: LocalDate,
    )
}
