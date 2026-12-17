package no.nav.melosys.domain.avgift

import jakarta.persistence.*
import no.nav.melosys.domain.ErPeriode
import no.nav.melosys.domain.Lovvalgsperiode
import no.nav.melosys.domain.Medlemskapsperiode
import no.nav.melosys.domain.helseutgiftdekkesperiode.HelseutgiftDekkesPeriode
import no.nav.melosys.domain.jpa.BeregningsdetaljerKonverter
import no.nav.melosys.domain.kodeverk.Trygdedekninger
import no.nav.melosys.exception.FunksjonellException
import java.math.BigDecimal
import java.time.LocalDate

@Entity
@Table(name = "trygdeavgiftsperiode")
class Trygdeavgiftsperiode(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,

    @Column(name = "periode_fra", nullable = false)
    val periodeFra: LocalDate,

    @Column(name = "periode_til", nullable = false)
    val periodeTil: LocalDate,

    @Embedded
    @AttributeOverride(name = "verdi", column = Column(name = "trygdeavgift_beloep_mnd_verdi"))
    @AttributeOverride(name = "valuta", column = Column(name = "trygdeavgift_beloep_mnd_valuta"))
    val trygdeavgiftsbeløpMd: Penger,

    @Column(name = "trygdesats")
    val trygdesats: BigDecimal?,

    // Peker bare på det siste grunnlaget når inntekter er slått sammen. Bruk alleInntektsperioder().
    @ManyToOne(cascade = [CascadeType.PERSIST, CascadeType.MERGE])
    @JoinColumn(name = "inntektsperiode_id")
    val grunnlagInntekstperiode: Inntektsperiode? = null,

    @ManyToOne
    @JoinColumn(name = "medlemskapsperiode_id")
    var grunnlagMedlemskapsperiode: Medlemskapsperiode? = null,

    @ManyToOne
    @JoinColumn(name = "helseutgift_dekkes_periode_id")
    var grunnlagHelseutgiftDekkesPeriode: HelseutgiftDekkesPeriode? = null,

    @ManyToOne
    @JoinColumn(name = "lovvalg_periode_id")
    var grunnlagLovvalgsPeriode: Lovvalgsperiode? = null,

    // Peker bare på det siste grunnlaget når inntekter er slått sammen. Bruk alleSkatteforhold().
    @ManyToOne(cascade = [CascadeType.PERSIST, CascadeType.MERGE])
    @JoinColumn(name = "skatteforhold_id")
    val grunnlagSkatteforholdTilNorge: SkatteforholdTilNorge? = null,

    @Enumerated(EnumType.STRING)
    val beregningsregel: Avgiftsberegningsregel = Avgiftsberegningsregel.ORDINÆR,

    @Enumerated(EnumType.STRING)
    @Column(name = "avgiftsdel")
    val avgiftsdel: Avgiftsdel? = null,

    @Lob
    @Convert(converter = BeregningsdetaljerKonverter::class)
    @Column(name = "beregningsdetaljer", updatable = false)
    val beregningsdetaljer: Beregningsdetaljer? = null,

    ) : ErPeriode {

    @OneToMany(mappedBy = "trygdeavgiftsperiode", cascade = [CascadeType.ALL], fetch = FetchType.LAZY)
    @org.hibernate.annotations.OnDelete(action = org.hibernate.annotations.OnDeleteAction.CASCADE)
    val grunnlagListe: MutableSet<TrygdeavgiftsperiodeGrunnlag> = mutableSetOf()

    fun hentGrunnlagMedlemskapsperiode(): Medlemskapsperiode = grunnlagMedlemskapsperiode ?: error("grunnlagMedlemskapsperiode er null")

    fun hentGrunnlagAvgiftsperiode(): AvgiftspliktigPeriode =
        grunnlagMedlemskapsperiode ?: grunnlagHelseutgiftDekkesPeriode ?: grunnlagLovvalgsPeriode ?: error("grunnlagAvgiftsperiode er null")

    /**
     * Trygdedekningen avgiften gjelder for, slik den vises for saksbehandler og i brev.
     *
     * Som regel er dette dekningen til [hentGrunnlagAvgiftsperiode]. Unntaket er når beregningskomponenten har gitt
     * ett samlet resultat for flere medlemskapsperioder med ulik dekning. Det skjer når 25 %-regelen eller
     * minstebeløpet vurderes for hele året under ett, uten at resultatet er delt per [avgiftsdel]. For frivillig
     * medlemskap gjelder det:
     * - misjonærinntekt, der helse- og pensjonsdelen alltid vurderes samlet
     * - inntekt under minstebeløpet når helse- og pensjonsdelen gjelder for de samme periodene, men et tillegg (syke-
     *   og foreldrepenger eller yrkesskade) bare gjelder for en del av året
     *
     * Vanlig frivillig medlemskap der helse- og pensjonsdelen gjelder for ulike perioder, beregnes per avgiftsdel og
     * er ikke berørt. Pliktig medlemskap vurderes også samlet for året, men har ingen § 2-9-dekning å slå sammen til,
     * så der brukes fortsatt dekningen til den siste medlemskapsperioden.
     *
     * Et samlet resultat har alle medlemskapsperiodene i [grunnlagListe], men bare én av dem, den siste, i
     * [grunnlagMedlemskapsperiode]. Uten denne metoden ville perioden derfor vist dekningen til den siste
     * medlemskapsperioden. Eksempel (misjonær): pensjonsdel august–oktober og helsedel november–desember gir én
     * periode august–desember begrenset etter 25 %-regelen. Avgiften gjelder begge delene, men perioden ble vist som
     * «Helsedel».
     *
     * Her slås dekningene i [grunnlagListe] sammen etter [SamletTrygdedekning], i eksempelet til helse- og
     * pensjonsdel. Kan de ikke slås sammen, brukes dekningen til [hentGrunnlagAvgiftsperiode] som før.
     *
     * Gjelder ikke:
     * - perioder med [avgiftsdel], fordi de allerede er beregnet for én del, og visningen bruker delen
     * - ordinære perioder, fordi beregningskomponenten gir ett resultat per medlemskapsperiode for dem
     */
    fun hentTrygdedekning(): Trygdedekninger {
        val dekningForHovedgrunnlag = hentGrunnlagAvgiftsperiode().hentTrygdedekning()
        if (avgiftsdel != null || beregningsregel == Avgiftsberegningsregel.ORDINÆR) return dekningForHovedgrunnlag

        val dekninger = grunnlagListe.map { it.hentAvgiftspliktigperiode().hentTrygdedekning() }.toSet()
        if (dekninger.size <= 1) return dekningForHovedgrunnlag

        return SamletTrygdedekning.slåSammen(dekninger) ?: dekningForHovedgrunnlag
    }

    fun hentGrunnlagInntekstperiode(): Inntektsperiode =
        grunnlagInntekstperiode ?: error("grunnlagInntekstperiode er påkrevd for Trygdeavgiftsperiode")

    fun hentGrunnlagSkatteforholdTilNorge(): SkatteforholdTilNorge =
        grunnlagSkatteforholdTilNorge ?: error("grunnlagSkatteforholdTilNorge er påkrevd for Trygdeavgiftsperiode")

    /** Samme inntekt kan gi flere grunnlag fordi beregningen periodiserer på skatteforhold og årsskifte. */
    fun alleInntektsperioder(): List<Inntektsperiode> =
        grunnlagListe.map { it.inntektsperiode }.distinctBy { it.id ?: it }.ifEmpty { listOfNotNull(grunnlagInntekstperiode) }

    /** Samme skatteforhold kan gi flere grunnlag når flere inntekter er slått sammen. */
    fun alleSkatteforhold(): List<SkatteforholdTilNorge> =
        grunnlagListe.map { it.skatteforhold }.distinctBy { it.id ?: it }.ifEmpty { listOfNotNull(grunnlagSkatteforholdTilNorge) }

    val harSammenslåtteInntektskilder: Boolean
        get() = alleInntektsperioder().size > 1

    /** 25%-regel har sats=null men positivt beløp — de *har* avgift. Kun beløp-basert sjekk. */
    fun harAvgift(): Boolean =
        BigDecimal.ZERO.compareTo(trygdeavgiftsbeløpMd.verdi) != 0

    fun leggTilGrunnlag(grunnlag: TrygdeavgiftsperiodeGrunnlag) {
        grunnlag.trygdeavgiftsperiode = this
        grunnlagListe.add(grunnlag)
    }

    override fun getFom(): LocalDate = periodeFra

    override fun getTom(): LocalDate = periodeTil

    fun copyEntity(
        id: Long? = this.id,
        periodeFra: LocalDate = this.periodeFra,
        periodeTil: LocalDate = this.periodeTil,
        trygdeavgiftsbeløpMd: Penger = this.trygdeavgiftsbeløpMd,
        trygdesats: BigDecimal? = this.trygdesats,
        grunnlagInntekstperiode: Inntektsperiode? = this.grunnlagInntekstperiode,
        grunnlagMedlemskapsperiode: Medlemskapsperiode? = this.grunnlagMedlemskapsperiode,
        grunnlagHelseutgiftDekkesPeriode: HelseutgiftDekkesPeriode? = this.grunnlagHelseutgiftDekkesPeriode,
        grunnlagLovvalgsPeriode: Lovvalgsperiode? = this.grunnlagLovvalgsPeriode,
        grunnlagSkatteforholdTilNorge: SkatteforholdTilNorge? = this.grunnlagSkatteforholdTilNorge,
        beregningsregel: Avgiftsberegningsregel = this.beregningsregel,
        avgiftsdel: Avgiftsdel? = this.avgiftsdel,
        beregningsdetaljer: Beregningsdetaljer? = this.beregningsdetaljer,
    ) = Trygdeavgiftsperiode(
        id = id,
        periodeFra = periodeFra,
        periodeTil = periodeTil,
        trygdeavgiftsbeløpMd = trygdeavgiftsbeløpMd,
        trygdesats = trygdesats,
        grunnlagInntekstperiode = grunnlagInntekstperiode,
        grunnlagMedlemskapsperiode = grunnlagMedlemskapsperiode,
        grunnlagHelseutgiftDekkesPeriode = grunnlagHelseutgiftDekkesPeriode,
        grunnlagLovvalgsPeriode = grunnlagLovvalgsPeriode,
        grunnlagSkatteforholdTilNorge = grunnlagSkatteforholdTilNorge,
        beregningsregel = beregningsregel,
        avgiftsdel = avgiftsdel,
        beregningsdetaljer = beregningsdetaljer,
    )

    fun erLikForSatsendring(other: Trygdeavgiftsperiode): Boolean =
        periodeFra == other.periodeFra &&
            periodeTil == other.periodeTil &&
            trygdeavgiftsbeløpMd == other.trygdeavgiftsbeløpMd &&
            (trygdesats ?: BigDecimal.ZERO).compareTo(other.trygdesats ?: BigDecimal.ZERO) == 0 &&
            beregningsregel == other.beregningsregel &&
            grunnlagInntekstperiode == other.grunnlagInntekstperiode &&
            grunnlagMedlemskapsperiode == other.grunnlagMedlemskapsperiode &&
            grunnlagHelseutgiftDekkesPeriode == other.grunnlagHelseutgiftDekkesPeriode &&
            grunnlagLovvalgsPeriode == other.grunnlagLovvalgsPeriode &&
            grunnlagSkatteforholdTilNorge == other.grunnlagSkatteforholdTilNorge


    fun addGrunnlag(avgiftspliktigperiode: AvgiftspliktigPeriode) {
        val existingGrunnlagCount = listOfNotNull(
            grunnlagMedlemskapsperiode,
            grunnlagHelseutgiftDekkesPeriode,
            grunnlagLovvalgsPeriode
        ).size

        if (existingGrunnlagCount > 0) {
            error("Trygdeavgiftsperiode har allerede et grunnlag satt. Kan ikke ha flere grunnlag samtidig.")
        }

        when (avgiftspliktigperiode) {
            is Medlemskapsperiode -> grunnlagMedlemskapsperiode = avgiftspliktigperiode
            is HelseutgiftDekkesPeriode -> grunnlagHelseutgiftDekkesPeriode = avgiftspliktigperiode
            is Lovvalgsperiode -> grunnlagLovvalgsPeriode = avgiftspliktigperiode
            else -> throw FunksjonellException("Ukjent type: ${avgiftspliktigperiode::class.java.simpleName}")
        }
    }

    override fun toString(): String {
        return "Trygdeavgiftsperiode(id=$id, periodeFra=$periodeFra, periodeTil=$periodeTil, " +
            "trygdeavgiftsbeløpMd=$trygdeavgiftsbeløpMd, trygdesats=$trygdesats, beregningsregel=$beregningsregel)"
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Trygdeavgiftsperiode) return false
        return id != null && id == other.id
    }

    override fun hashCode(): Int = javaClass.hashCode()

    companion object // Tom - muliggjør utvidelsefunksjoner i tester
}
