package no.nav.melosys.service.dokument.brev.mapper.felles

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel.MINSTEBELØP
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel.ORDINÆR
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL
import no.nav.melosys.domain.avgift.Avgiftsdel
import no.nav.melosys.domain.avgift.Avgiftsdel.HELSE
import no.nav.melosys.domain.avgift.Avgiftsdel.PENSJON
import no.nav.melosys.domain.avgift.Penger
import no.nav.melosys.domain.avgift.Trygdeavgiftsperiode
import no.nav.melosys.domain.avgift.TrygdeavgiftsperiodeGrunnlag
import no.nav.melosys.domain.avgift.forTest
import no.nav.melosys.domain.avgift.inntektForTest
import no.nav.melosys.domain.avgift.skatteforholdForTest
import no.nav.melosys.domain.kodeverk.Inntektskildetype
import no.nav.melosys.domain.kodeverk.Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE
import no.nav.melosys.domain.kodeverk.Inntektskildetype.INNTEKT_FRA_UTLANDET
import no.nav.melosys.domain.kodeverk.Inntektskildetype.MISJONÆR
import no.nav.melosys.domain.kodeverk.Medlemskapstyper
import no.nav.melosys.domain.kodeverk.Skatteplikttype
import no.nav.melosys.domain.kodeverk.Trygdedekninger
import no.nav.melosys.domain.medlemskapsperiodeForTest
import no.nav.melosys.integrasjon.dokgen.dto.innvilgelseftrl.AvgiftPerAvgiftsdelDto
import no.nav.melosys.integrasjon.dokgen.dto.innvilgelseftrl.AvgiftssatsDto
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate

class TrygdeavgiftPerÅrTest {

    private val medlemskapsperiode = medlemskapsperiodeForTest {
        fom = LocalDate.of(2026, 1, 1)
        tom = LocalDate.of(2027, 12, 31)
        medlemskapstype = Medlemskapstyper.FRIVILLIG
        trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
    }

    @Test
    fun `bare ordinær sats gir bare første år`() {
        val trygdeavgift = TrygdeavgiftPerÅr(
            listOf(
                periode(2026, ORDINÆR, sats = "26.2", beløp = 3000),
                periode(2027, ORDINÆR, sats = "26.2", beløp = 3000),
            )
        )

        trygdeavgift.førsteÅr.shouldNotBeNull().run {
            år shouldBe 2026
            beregningsregelForVisning shouldBe ORDINÆR
            avgiftsperioder.map { it.fom.year } shouldBe listOf(2026)
            avgiftssatser.shouldContainExactly(sats(2026, "26.2", ORDINÆR, INNTEKT_FRA_UTLANDET, null))
            avgiftPerAvgiftsdel.shouldBeEmpty()
        }
        trygdeavgift.andreÅr.shouldBeNull()
    }

    @Test
    fun `med alle år sammen får første år alle periodene når andre år ikke vises for seg`() {
        val trygdeavgift = TrygdeavgiftPerÅr(
            listOf(
                periode(2025, ORDINÆR, sats = "26.2", beløp = 3000),
                periode(2026, ORDINÆR, sats = "26.2", beløp = 3000),
            ),
            visAlleÅrSammen = true,
        )

        trygdeavgift.førsteÅr.shouldNotBeNull().avgiftsperioder.map { it.fom.year } shouldBe listOf(2025, 2026)
        trygdeavgift.andreÅr.shouldBeNull()
    }

    @Test
    fun `25 prosent-regelen for pensjonsdelen i år og ordinær sats neste år`() {
        val trygdeavgift = TrygdeavgiftPerÅr(
            listOf(
                periode(2026, ORDINÆR, sats = "6.8", beløp = 1000, avgiftsdel = HELSE, inntektskildetype = ARBEIDSINNTEKT_FRA_NORGE),
                periode(2026, ORDINÆR, sats = "9.1", beløp = 500, avgiftsdel = HELSE, inntektskildetype = INNTEKT_FRA_UTLANDET),
                periode(2026, TJUEFEM_PROSENT_REGEL, sats = null, beløp = 700, avgiftsdel = PENSJON),
                periode(2027, ORDINÆR, sats = "26.2", beløp = 3000, inntektskildetype = ARBEIDSINNTEKT_FRA_NORGE),
            )
        )

        trygdeavgift.førsteÅr.shouldNotBeNull().run {
            beregningsregelForVisning shouldBe TJUEFEM_PROSENT_REGEL
            avgiftsperioder.map { it.fom.year } shouldBe listOf(2026, 2026, 2026)
            avgiftssatser.shouldContainExactly(
                sats(2026, "6.8", ORDINÆR, ARBEIDSINNTEKT_FRA_NORGE, HELSE),
                sats(2026, "9.1", ORDINÆR, INNTEKT_FRA_UTLANDET, HELSE),
                sats(2026, null, TJUEFEM_PROSENT_REGEL, INNTEKT_FRA_UTLANDET, PENSJON),
            )
            avgiftPerAvgiftsdel.shouldContainExactly(
                AvgiftPerAvgiftsdelDto(2026, PENSJON, TJUEFEM_PROSENT_REGEL, BigDecimal(700)),
                AvgiftPerAvgiftsdelDto(2026, HELSE, ORDINÆR, BigDecimal(1500)),
            )
        }
        trygdeavgift.andreÅr.shouldNotBeNull().run {
            år shouldBe 2027
            beregningsregelForVisning shouldBe ORDINÆR
            avgiftsperioder.map { it.fom.year } shouldBe listOf(2027)
            avgiftssatser.shouldContainExactly(sats(2027, "26.2", ORDINÆR, ARBEIDSINNTEKT_FRA_NORGE, null))
        }
    }

    @Test
    fun `helse- og pensjonsdelen etter 25 prosent-regelen gir én avgift per del`() {
        val trygdeavgift = TrygdeavgiftPerÅr(
            listOf(
                periode(2026, ORDINÆR, sats = "26.2", beløp = 3000),
                periode(2027, TJUEFEM_PROSENT_REGEL, sats = null, beløp = 347, avgiftsdel = HELSE),
                periode(2027, TJUEFEM_PROSENT_REGEL, sats = null, beløp = 400, avgiftsdel = PENSJON),
            )
        )

        trygdeavgift.førsteÅr.shouldNotBeNull().run {
            beregningsregelForVisning shouldBe ORDINÆR
            avgiftsperioder.map { it.fom.year } shouldBe listOf(2026)
        }
        trygdeavgift.andreÅr.shouldNotBeNull().run {
            år shouldBe 2027
            beregningsregelForVisning shouldBe TJUEFEM_PROSENT_REGEL
            avgiftPerAvgiftsdel.shouldContainExactly(
                AvgiftPerAvgiftsdelDto(2027, HELSE, TJUEFEM_PROSENT_REGEL, BigDecimal(347)),
                AvgiftPerAvgiftsdelDto(2027, PENSJON, TJUEFEM_PROSENT_REGEL, BigDecimal(400)),
            )
        }
    }

    @Test
    fun `25 prosent-regelen for pensjonsdelen og helsedelen under minstebeløpet samme år`() {
        val trygdeavgift = TrygdeavgiftPerÅr(
            listOf(
                periode(2026, TJUEFEM_PROSENT_REGEL, sats = null, beløp = 2191, avgiftsdel = PENSJON),
                periode(2026, MINSTEBELØP, sats = null, beløp = 0, avgiftsdel = HELSE, fom = LocalDate.of(2026, 10, 1)),
                periode(2027, ORDINÆR, sats = "26.2", beløp = 6026),
            )
        )

        trygdeavgift.førsteÅr.shouldNotBeNull().run {
            beregningsregelForVisning shouldBe TJUEFEM_PROSENT_REGEL
            avgiftssatser.shouldContainExactly(
                sats(2026, null, MINSTEBELØP, INNTEKT_FRA_UTLANDET, HELSE),
                sats(2026, null, TJUEFEM_PROSENT_REGEL, INNTEKT_FRA_UTLANDET, PENSJON),
            )
            avgiftPerAvgiftsdel.shouldContainExactly(
                AvgiftPerAvgiftsdelDto(2026, PENSJON, TJUEFEM_PROSENT_REGEL, BigDecimal(2191)),
                AvgiftPerAvgiftsdelDto(2026, HELSE, MINSTEBELØP, BigDecimal.ZERO),
            )
        }
        trygdeavgift.andreÅr.shouldNotBeNull().beregningsregelForVisning shouldBe ORDINÆR
    }

    @Test
    fun `avgift per måned for del med ordinær sats er gjennomsnittet når avgiften endrer seg i løpet av året`() {
        val trygdeavgift = TrygdeavgiftPerÅr(
            listOf(
                periode(2026, ORDINÆR, sats = "6.8", beløp = 1000, avgiftsdel = HELSE, fom = LocalDate.of(2026, 1, 1), tom = LocalDate.of(2026, 6, 30)),
                periode(2026, ORDINÆR, sats = "6.8", beløp = 2000, avgiftsdel = HELSE, fom = LocalDate.of(2026, 7, 1), tom = LocalDate.of(2026, 12, 31)),
                periode(2026, TJUEFEM_PROSENT_REGEL, sats = null, beløp = 700, avgiftsdel = PENSJON),
            )
        )

        trygdeavgift.førsteÅr.shouldNotBeNull().run {
            avgiftPerAvgiftsdel.first { it.avgiftsdel == HELSE }.avgiftPerMd shouldBe BigDecimal(1500)
            avgiftssatser.shouldContainExactly(
                sats(2026, "6.8", ORDINÆR, INNTEKT_FRA_UTLANDET, HELSE),
                sats(2026, null, TJUEFEM_PROSENT_REGEL, INNTEKT_FRA_UTLANDET, PENSJON),
            )
        }
    }

    @Test
    fun `inntekt under minstebeløpet i år og ordinær sats neste år`() {
        val trygdeavgift = TrygdeavgiftPerÅr(
            listOf(
                periode(2026, MINSTEBELØP, sats = null, beløp = 0),
                periode(2027, ORDINÆR, sats = "26.2", beløp = 3000),
            )
        )

        trygdeavgift.førsteÅr.shouldNotBeNull().run {
            år shouldBe 2026
            beregningsregelForVisning shouldBe MINSTEBELØP
            avgiftssatser.shouldBeEmpty()
        }
        trygdeavgift.andreÅr.shouldNotBeNull().run {
            år shouldBe 2027
            beregningsregelForVisning shouldBe ORDINÆR
        }
    }

    @Test
    fun `25 prosent-regelen viser inntektskilden når det er én, og markerer sammenslåtte inntektskilder som på trygdeavgift-steget`() {
        val énInntektskilde = periode(2026, TJUEFEM_PROSENT_REGEL, sats = null, beløp = 700, avgiftsdel = HELSE).apply {
            leggTilGrunnlag(grunnlag(this, ARBEIDSINNTEKT_FRA_NORGE))
        }
        val flereInntektskilder = periode(2026, TJUEFEM_PROSENT_REGEL, sats = null, beløp = 500, avgiftsdel = PENSJON).apply {
            leggTilGrunnlag(grunnlag(this, ARBEIDSINNTEKT_FRA_NORGE))
            leggTilGrunnlag(grunnlag(this, INNTEKT_FRA_UTLANDET))
        }
        val toInntekterAvSammeType = periode(2026, TJUEFEM_PROSENT_REGEL, sats = null, beløp = 300, avgiftsdel = null).apply {
            (1L..2L).forEach { inntektsperiodeId ->
                leggTilGrunnlag(
                    grunnlag(this, INNTEKT_FRA_UTLANDET)
                        .also { it.inntektsperiode.id = inntektsperiodeId }
                )
            }
        }

        val førsteÅr = TrygdeavgiftPerÅr(listOf(énInntektskilde, flereInntektskilder, toInntekterAvSammeType)).førsteÅr.shouldNotBeNull()

        førsteÅr.avgiftssatser.shouldContainExactly(
            sats(2026, null, TJUEFEM_PROSENT_REGEL, INNTEKT_FRA_UTLANDET, null, harSammenslåtteInntektskilder = true),
            sats(2026, null, TJUEFEM_PROSENT_REGEL, ARBEIDSINNTEKT_FRA_NORGE, HELSE),
            sats(2026, null, TJUEFEM_PROSENT_REGEL, null, PENSJON, harSammenslåtteInntektskilder = true),
        )
        førsteÅr.avgiftsperioder.map { it.avgiftsdel to it.harSammenslåtteInntektskilder } shouldContainExactlyInAnyOrder
            listOf(null to true, HELSE to false, PENSJON to true)
    }

    @Test
    fun `minstebeløpÅr er første år i brevet, men aldri et år frem i tid`() {
        val iÅr = LocalDate.now().year

        TrygdeavgiftPerÅr(
            listOf(
                periode(iÅr - 1, TJUEFEM_PROSENT_REGEL, sats = null, beløp = 700, avgiftsdel = PENSJON),
                periode(iÅr, ORDINÆR, sats = "26.2", beløp = 3000),
            )
        ).minstebeløpÅr shouldBe iÅr - 1
        TrygdeavgiftPerÅr(
            listOf(periode(iÅr + 1, MINSTEBELØP, sats = null, beløp = 0))
        ).minstebeløpÅr shouldBe iÅr
    }

    @Test
    fun `ingen minstebeløpÅr når alle periodene er etter ordinær sats`() {
        TrygdeavgiftPerÅr(listOf(periode(2026, ORDINÆR, sats = "26.2", beløp = 3000))).minstebeløpÅr.shouldBeNull()
    }

    @Test
    fun `året beregnes etter ordinær sats når misjonærinntekten er under minstebeløpet og annen inntekt har avgift`() {
        val trygdeavgift = TrygdeavgiftPerÅr(
            listOf(
                periode(2026, MINSTEBELØP, sats = null, beløp = 0, inntektskildetype = MISJONÆR),
                periode(2026, ORDINÆR, sats = "19.4", beløp = 2000),
            )
        )

        trygdeavgift.førsteÅr.shouldNotBeNull().run {
            beregningsregelForVisning shouldBe ORDINÆR
            avgiftssatser.shouldContainExactly(sats(2026, "19.4", ORDINÆR, INNTEKT_FRA_UTLANDET, null))
        }
        trygdeavgift.minstebeløpÅr shouldBe 2026
    }

    @Test
    fun `uten perioder er det ingen år og ikke noe minstebeløp`() {
        TrygdeavgiftPerÅr(emptyList()).run {
            førsteÅr.shouldBeNull()
            andreÅr.shouldBeNull()
            minstebeløpÅr.shouldBeNull()
        }
    }

    @Test
    fun `andre år vises bare når det beregnes etter en annen regel enn første år`() {
        fun andreÅr(vararg perioder: Trygdeavgiftsperiode) = TrygdeavgiftPerÅr(perioder.toList()).andreÅr

        andreÅr(
            periode(2026, TJUEFEM_PROSENT_REGEL, sats = null, beløp = 700, avgiftsdel = PENSJON),
            periode(2026, ORDINÆR, sats = "6.8", beløp = 1000, avgiftsdel = HELSE),
            periode(2027, TJUEFEM_PROSENT_REGEL, sats = null, beløp = 800, avgiftsdel = PENSJON),
        ).shouldBeNull()
        andreÅr(periode(2026, MINSTEBELØP, sats = null, beløp = 0), periode(2027, MINSTEBELØP, sats = null, beløp = 0)).shouldBeNull()
    }

    @Test
    fun `dekningen er slått sammen når avgiften gjelder medlemskapsperioder med ulik dekning`() {
        val trygdeavgiftsperiode = periode(2026, TJUEFEM_PROSENT_REGEL, sats = null, beløp = 700, inntektskildetype = MISJONÆR)
        listOf(Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_B_PENSJON, Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_A_HELSE)
            .forEachIndexed { indeks, dekning ->
                trygdeavgiftsperiode.leggTilGrunnlag(
                    grunnlag(trygdeavgiftsperiode, MISJONÆR).apply {
                        id = indeks + 1L
                        medlemskapsperiode = medlemskapsperiodeForTest { trygdedekning = dekning }
                    }
                )
            }
        trygdeavgiftsperiode.grunnlagMedlemskapsperiode = medlemskapsperiodeForTest {
            trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_A_HELSE
        }

        TrygdeavgiftPerÅr(listOf(trygdeavgiftsperiode)).førsteÅr.shouldNotBeNull().run {
            avgiftsperioder.single().trygdedekning shouldBe Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
            avgiftssatser.single().trygdedekning shouldBe Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
        }
    }

    @Test
    fun `av tar med inneværende år og året etter, og ikke tidligere år`() {
        val iÅr = LocalDate.now().year

        TrygdeavgiftPerÅr.av(
            listOf(
                periode(iÅr - 1, ORDINÆR, sats = "7.7", beløp = 1000),
                periode(iÅr, TJUEFEM_PROSENT_REGEL, sats = null, beløp = 700),
                periode(iÅr + 1, ORDINÆR, sats = "7.7", beløp = 1000),
            ),
            ikkeTidligerePerioder = true,
        ).run {
            førsteÅr.shouldNotBeNull().år shouldBe iÅr
            andreÅr.shouldNotBeNull().år shouldBe iÅr + 1
        }
    }

    @Test
    fun `av bruker siste år når alle periodene er tidligere, og første år når alle er fremtidige`() {
        val iÅr = LocalDate.now().year
        fun førsteÅr(vararg år: Int) =
            TrygdeavgiftPerÅr.av(år.map { periode(it, ORDINÆR, sats = "7.7", beløp = 1000) }, ikkeTidligerePerioder = true).førsteÅr?.år

        førsteÅr(iÅr - 3, iÅr - 2) shouldBe iÅr - 2
        førsteÅr(iÅr + 1, iÅr + 2) shouldBe iÅr + 1
    }

    @Test
    fun `av tar med alle årene når togglen for tidligere perioder er av`() {
        val iÅr = LocalDate.now().year

        TrygdeavgiftPerÅr.av(
            listOf(iÅr - 1, iÅr).map { periode(it, ORDINÆR, sats = "7.7", beløp = 1000) },
            ikkeTidligerePerioder = false,
        ).førsteÅr.shouldNotBeNull().avgiftsperioder.map { it.fom.year } shouldBe listOf(iÅr - 1, iÅr)
    }

    @Test
    fun `av hopper over inneværende år når det er uten avgift, fordi bruker er skattepliktig`() {
        val iÅr = LocalDate.now().year

        TrygdeavgiftPerÅr.av(
            listOf(
                periode(iÅr, ORDINÆR, sats = "0", beløp = 0),
                periode(iÅr + 1, ORDINÆR, sats = "7.6", beløp = 4560),
            ),
            ikkeTidligerePerioder = true,
        ).run {
            førsteÅr.shouldNotBeNull().run {
                år shouldBe iÅr + 1
                avgiftsperioder.map { it.avgiftPerMd } shouldBe listOf(BigDecimal(4560))
            }
            andreÅr.shouldBeNull()
        }
    }

    @Test
    fun `av beholder inneværende år når det er under minstebeløpet, eller når ingen senere år har avgift`() {
        val iÅr = LocalDate.now().year
        val utenAvgiftIÅr = periode(iÅr, ORDINÆR, sats = "0", beløp = 0)
        fun førsteÅr(vararg perioder: Trygdeavgiftsperiode) =
            TrygdeavgiftPerÅr.av(perioder.toList(), ikkeTidligerePerioder = true).førsteÅr.shouldNotBeNull().år

        førsteÅr(periode(iÅr, MINSTEBELØP, sats = null, beløp = 0), periode(iÅr + 1, ORDINÆR, sats = "7.6", beløp = 4560)) shouldBe iÅr
        førsteÅr(utenAvgiftIÅr, periode(iÅr + 1, ORDINÆR, sats = "0", beløp = 0)) shouldBe iÅr
        førsteÅr(periode(iÅr - 1, ORDINÆR, sats = "7.6", beløp = 4560), utenAvgiftIÅr) shouldBe iÅr
    }

    @Test
    fun `andre år vises ikke når det er uten avgift`() {
        val utenAvgift = periode(2027, ORDINÆR, sats = "0", beløp = 0)

        TrygdeavgiftPerÅr(listOf(periode(2026, TJUEFEM_PROSENT_REGEL, sats = null, beløp = 700), utenAvgift)).andreÅr.shouldBeNull()
        TrygdeavgiftPerÅr(listOf(periode(2026, ORDINÆR, sats = "7.6", beløp = 4560), utenAvgift)).andreÅr.shouldBeNull()
        TrygdeavgiftPerÅr(listOf(periode(2026, ORDINÆR, sats = "0", beløp = 0), utenAvgift)).andreÅr.shouldBeNull()
    }

    @Test
    fun `av viser alle årene i samme tabell når togglen for tidligere perioder er av, også når første år er uten avgift`() {
        TrygdeavgiftPerÅr.av(
            listOf(periode(2026, ORDINÆR, sats = "0", beløp = 0), periode(2027, ORDINÆR, sats = "7.6", beløp = 4560)),
            ikkeTidligerePerioder = false,
        ).run {
            førsteÅr.shouldNotBeNull().avgiftsperioder.map { it.fom.year } shouldBe listOf(2026, 2027)
            andreÅr.shouldBeNull()
        }
    }

    @Test
    fun `av ser bort fra perioder uten inntekt`() {
        val utenInntekt = Trygdeavgiftsperiode(
            periodeFra = LocalDate.of(LocalDate.now().year, 1, 1),
            periodeTil = LocalDate.of(LocalDate.now().year, 12, 31),
            trygdeavgiftsbeløpMd = Penger(0.0),
            trygdesats = BigDecimal.ZERO,
            grunnlagInntekstperiode = null,
        )

        TrygdeavgiftPerÅr.av(listOf(utenInntekt), ikkeTidligerePerioder = true).førsteÅr.shouldBeNull()
    }

    private fun periode(
        år: Int,
        beregningsregel: Avgiftsberegningsregel,
        sats: String?,
        beløp: Int,
        avgiftsdel: Avgiftsdel? = null,
        inntektskildetype: Inntektskildetype = INNTEKT_FRA_UTLANDET,
        fom: LocalDate = LocalDate.of(år, 1, 1),
        tom: LocalDate = LocalDate.of(år, 12, 31),
    ): Trygdeavgiftsperiode = Trygdeavgiftsperiode.forTest {
        periodeFra = fom
        periodeTil = tom
        trygdesats = sats?.let(::BigDecimal)
        trygdeavgiftsbeløpMd = BigDecimal(beløp)
        this.beregningsregel = beregningsregel
        this.avgiftsdel = avgiftsdel
        medlemskapsperiode = this@TrygdeavgiftPerÅrTest.medlemskapsperiode
        grunnlagInntekstperiode {
            type = inntektskildetype
            avgiftspliktigMndInntekt = Penger(50000.0)
        }
    }

    private fun grunnlag(trygdeavgiftsperiode: Trygdeavgiftsperiode, inntektskildetype: Inntektskildetype) = TrygdeavgiftsperiodeGrunnlag(
        trygdeavgiftsperiode = trygdeavgiftsperiode,
        medlemskapsperiode = medlemskapsperiode,
        inntektsperiode = inntektForTest {
            fomDato = LocalDate.of(2026, 1, 1)
            tomDato = LocalDate.of(2026, 12, 31)
            type = inntektskildetype
            avgiftspliktigMndInntekt = Penger(5000.0)
        },
        skatteforhold = skatteforholdForTest {
            fomDato = LocalDate.of(2026, 1, 1)
            tomDato = LocalDate.of(2026, 12, 31)
            skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
        },
    )

    private fun sats(
        år: Int,
        sats: String?,
        beregningsregel: Avgiftsberegningsregel,
        inntektskildetype: Inntektskildetype?,
        avgiftsdel: Avgiftsdel?,
        harSammenslåtteInntektskilder: Boolean = false,
    ) = AvgiftssatsDto(
        år = år,
        avgiftssats = sats?.let(::BigDecimal),
        beregningsregel = beregningsregel,
        inntektskildetype = inntektskildetype,
        harSammenslåtteInntektskilder = harSammenslåtteInntektskilder,
        trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON,
        avgiftsdel = avgiftsdel,
    )
}
