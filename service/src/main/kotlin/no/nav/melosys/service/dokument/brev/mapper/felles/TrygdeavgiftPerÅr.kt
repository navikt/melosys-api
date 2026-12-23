package no.nav.melosys.service.dokument.brev.mapper.felles

import no.nav.melosys.domain.avgift.Avgiftsberegningsregel
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel.MINSTEBELØP
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel.ORDINÆR
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL
import no.nav.melosys.domain.avgift.Trygdeavgiftsperiode
import no.nav.melosys.integrasjon.dokgen.dto.innvilgelseftrl.AvgiftPerAvgiftsdelDto
import no.nav.melosys.integrasjon.dokgen.dto.innvilgelseftrl.AvgiftsperiodeDto
import no.nav.melosys.integrasjon.dokgen.dto.innvilgelseftrl.AvgiftssatsDto
import no.nav.melosys.integrasjon.dokgen.dto.innvilgelseftrl.TrygdeavgiftForÅrDto
import no.nav.melosys.service.avgift.aarsavregning.totalbeloep.TotalbeløpBeregner
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/**
 * Trygdeavgiften i vedtaksbrev om medlemskap, delt i første år og eventuelt andre år. Andre år vises bare når det
 * beregnes etter en annen regel enn første år.
 *
 * Hvert år beskrives etter én regel: 25 %-regelen hvis minst én avgiftsdel er beregnet etter den, ellers ordinær
 * sats hvis det er avgift, og ellers minstebeløpet. Avgiftsdel (helse og pensjon) er bare satt ved frivillig
 * medlemskap.
 *
 * @param visAlleÅrSammen med togglen for tidligere perioder av får første år alle periodene, slik brevet har vist dem før.
 */
internal class TrygdeavgiftPerÅr(trygdeavgiftsperioder: List<Trygdeavgiftsperiode>, visAlleÅrSammen: Boolean = false) {

    private val perioderPerÅr: Map<Int, List<Trygdeavgiftsperiode>> =
        trygdeavgiftsperioder.groupBy { it.periodeFra.year }.toSortedMap()

    private val perioderIAndreÅr: List<Trygdeavgiftsperiode>? = perioderPerÅr.values.drop(1).firstOrNull()
        ?.takeIf { !erUtenAvgift(it) && beregningsregelForVisning(it) != beregningsregelForVisning(perioderPerÅr.values.first()) }

    private val perioderIFørsteÅr: List<Trygdeavgiftsperiode> =
        if (visAlleÅrSammen && perioderIAndreÅr == null) trygdeavgiftsperioder else perioderPerÅr.values.firstOrNull().orEmpty()

    private val perioderSomVises: List<Trygdeavgiftsperiode> = perioderIFørsteÅr + perioderIAndreÅr.orEmpty()

    val førsteÅr: TrygdeavgiftForÅrDto? = perioderPerÅr.keys.firstOrNull()?.let { trygdeavgiftForÅr(it, perioderIFørsteÅr) }

    val andreÅr: TrygdeavgiftForÅrDto? = perioderIAndreÅr?.let { trygdeavgiftForÅr(it.first().periodeFra.year, it) }

    /** Vi har bare den nedre grensen for inneværende år, så den brukes også når alle periodene er frem i tid. */
    val minstebeløpÅr: Int? = perioderSomVises
        .takeUnless { perioder -> perioder.all { it.beregningsregel == ORDINÆR } }
        ?.let { perioder -> minOf(perioder.minOf { it.periodeFra.year }, LocalDate.now().year) }

    private fun trygdeavgiftForÅr(år: Int, perioderITabellen: List<Trygdeavgiftsperiode>): TrygdeavgiftForÅrDto {
        val perioder = perioderPerÅr.getValue(år)
        val beregningsregelForVisning = beregningsregelForVisning(perioder)

        return TrygdeavgiftForÅrDto(
            år = år,
            beregningsregelForVisning = beregningsregelForVisning,
            avgiftsperioder = perioderITabellen.tilAvgiftsperiodeDtoer(),
            avgiftssatser = avgiftssatser(år, beregningsregelForVisning),
            avgiftPerAvgiftsdel = if (beregningsregelForVisning == TJUEFEM_PROSENT_REGEL) avgiftPerAvgiftsdel(år) else emptyList(),
        )
    }

    /**
     * Minstebeløpet vurderes per avgiftsdel, så i et år etter 25 %-regelen kan den ene delen være under minstebeløpet.
     */
    private fun avgiftssatser(år: Int, beregningsregelForVisning: Avgiftsberegningsregel): List<AvgiftssatsDto> =
        perioderPerÅr.getValue(år)
            .filter {
                it.beregningsregel == TJUEFEM_PROSENT_REGEL ||
                    (it.beregningsregel == ORDINÆR && it.harAvgift()) ||
                    (it.beregningsregel == MINSTEBELØP && beregningsregelForVisning == TJUEFEM_PROSENT_REGEL)
            }
            .map { periode ->
                AvgiftssatsDto(
                    år = år,
                    avgiftssats = periode.trygdesats.takeIf { periode.beregningsregel == ORDINÆR },
                    beregningsregel = periode.beregningsregel,
                    inntektskildetype = periode.alleInntektsperioder().map { it.type }.distinct().singleOrNull(),
                    harSammenslåtteInntektskilder = periode.harSammenslåtteInntektskilder,
                    trygdedekning = periode.trygdedekningForVisning(),
                    avgiftsdel = periode.avgiftsdel,
                )
            }
            .distinct()
            .sortedWith(compareBy({ it.avgiftsdel?.ordinal ?: -1 }, { it.beregningsregel == TJUEFEM_PROSENT_REGEL }))

    private fun List<Trygdeavgiftsperiode>.tilAvgiftsperiodeDtoer(): List<AvgiftsperiodeDto> =
        map { it.toAvgiftsperiodeDto() }.sortedBy { it.fom }

    private fun Trygdeavgiftsperiode.toAvgiftsperiodeDto(): AvgiftsperiodeDto {
        val inntektsperiode = hentGrunnlagInntekstperiode()
        return AvgiftsperiodeDto(
            fom = periodeFra,
            tom = periodeTil,
            avgiftssats = trygdesats,
            avgiftPerMd = trygdeavgiftsbeløpMd.hentVerdi(),
            inntektskildetype = inntektsperiode.type,
            avgiftspliktigInntektPerMd = inntektsperiode.avgiftspliktigMndInntekt?.verdi ?: BigDecimal.ZERO,
            beregningsregel = beregningsregel,
            trygdedekning = trygdedekningForVisning(),
            avgiftsdel = avgiftsdel,
            harSammenslåtteInntektskilder = harSammenslåtteInntektskilder,
        )
    }

    private fun avgiftPerAvgiftsdel(år: Int): List<AvgiftPerAvgiftsdelDto> {
        val perioder = perioderPerÅr.getValue(år)
        val tjuefemProsentRegel = perioder.filter { it.beregningsregel == TJUEFEM_PROSENT_REGEL }.map {
            AvgiftPerAvgiftsdelDto(år, it.avgiftsdel, TJUEFEM_PROSENT_REGEL, it.trygdeavgiftsbeløpMd.hentVerdi().setScale(0, RoundingMode.DOWN))
        }
        val ordinærSats = perioder.filter { it.beregningsregel == ORDINÆR && it.harAvgift() }
            .groupBy { it.avgiftsdel }
            .map { (avgiftsdel, perioderForDel) ->
                AvgiftPerAvgiftsdelDto(år, avgiftsdel, ORDINÆR, gjennomsnittligAvgiftPerMd(perioderForDel))
            }
        val minstebeløp = perioder.filter { it.beregningsregel == MINSTEBELØP }
            .map { AvgiftPerAvgiftsdelDto(år, it.avgiftsdel, MINSTEBELØP, BigDecimal.ZERO) }
            .distinct()
        return listOf(tjuefemProsentRegel, ordinærSats, minstebeløp).flatMap { del -> del.sortedBy { it.avgiftsdel?.ordinal ?: -1 } }
    }

    private fun gjennomsnittligAvgiftPerMd(perioder: List<Trygdeavgiftsperiode>): BigDecimal {
        val totalavgift = TotalbeløpBeregner.hentTotalavgift(perioder) ?: BigDecimal.ZERO
        return TotalbeløpBeregner.månedligBeløpForTotalbeløp(
            perioder.minOf { it.periodeFra },
            perioder.maxOf { it.periodeTil },
            totalavgift
        ).setScale(0, RoundingMode.DOWN)
    }

    private fun beregningsregelForVisning(perioder: List<Trygdeavgiftsperiode>): Avgiftsberegningsregel = when {
        perioder.any { it.beregningsregel == TJUEFEM_PROSENT_REGEL } -> TJUEFEM_PROSENT_REGEL
        // Det er mulig å ha Ordinær + minstebeløp i samme perioder. Ønsker ordinærvisning i de tilfellene. AvgiftsperiodeDto har også beregningsregel.
        perioder.any { it.beregningsregel == ORDINÆR && it.harAvgift() } -> ORDINÆR
        perioder.any { it.beregningsregel == MINSTEBELØP } -> MINSTEBELØP
        else -> ORDINÆR
    }

    companion object {
        /**
         * Tar med inneværende år og året etter. Uten perioder i inneværende år brukes det siste året hvis alle er
         * tidligere, ellers det første. Er året uten avgift, for eksempel fordi bruker er skattepliktig, brukes det
         * neste året med noe å vise.
         *
         * Trygdeavgiftsperioder uten inntektsgrunnlag kan oppstå fordi bruker er skattepliktig
         * (pliktig medlem, skattepliktig, ingen inntekt – se SkattepliktigTrygdeavgiftsperiodeSplitter.kt).
         * De har ingen avgift og ingen inntektskilde å vise i beregningstabellen, og kan ikke mappes
         * til avgiftsperiode-DTO-ene som krever inntektskildetype.
         *
         * @param ikkeTidligerePerioder togglen for tidligere perioder. Er den av, tas alle periodene med.
         */
        fun av(trygdeavgiftsperioder: Collection<Trygdeavgiftsperiode>, ikkeTidligerePerioder: Boolean): TrygdeavgiftPerÅr {
            val perioderMedInntekt = trygdeavgiftsperioder.filter { it.grunnlagInntekstperiode != null }
            if (!ikkeTidligerePerioder) return TrygdeavgiftPerÅr(perioderMedInntekt, visAlleÅrSammen = true)

            val perioderPerÅr = perioderMedInntekt.groupBy { it.periodeFra.year }
            val relevantÅr = velgRelevantÅr(perioderPerÅr.keys, LocalDate.now().year)
            val førsteÅr = perioderPerÅr.keys.filter { it >= relevantÅr }.sorted()
                .firstOrNull { !erUtenAvgift(perioderPerÅr.getValue(it)) } ?: relevantÅr
            return TrygdeavgiftPerÅr(perioderPerÅr[førsteÅr].orEmpty() + perioderPerÅr[førsteÅr + 1].orEmpty())
        }

        /** Under minstebeløpet er avgiften også 0, men det forklares med egen tekst i brevet. */
        private fun erUtenAvgift(perioder: List<Trygdeavgiftsperiode>): Boolean =
            perioder.all { it.beregningsregel == ORDINÆR && !it.harAvgift() }

        private fun velgRelevantÅr(tilgjengeligeÅr: Set<Int>, inneværendeÅr: Int): Int = when {
            inneværendeÅr in tilgjengeligeÅr -> inneværendeÅr
            tilgjengeligeÅr.all { it < inneværendeÅr } -> tilgjengeligeÅr.maxOrNull() ?: inneværendeÅr
            else -> tilgjengeligeÅr.minOrNull() ?: inneværendeÅr
        }
    }
}
