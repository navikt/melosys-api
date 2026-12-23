package no.nav.melosys.service.dokument.brev.mapper

import io.getunleash.FakeUnleash
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import no.nav.melosys.domain.*
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel
import no.nav.melosys.domain.avgift.Trygdeavgiftsperiode
import no.nav.melosys.domain.brev.DokgenBrevbestilling
import no.nav.melosys.domain.kodeverk.*
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstema
import no.nav.melosys.integrasjon.trygdeavgift.dto.MinstebeløpResponse
import no.nav.melosys.service.avgift.MinstebeløpService
import no.nav.melosys.service.avgift.TrygdeavgiftMottakerService
import no.nav.melosys.service.avgift.TrygdeavgiftsberegningService
import no.nav.melosys.service.dokument.DokgenTestData
import no.nav.melosys.service.dokument.brev.mapper.InnvilgelseFtrlPensjonistMapperTest.Companion.SAKSBEHANDLER_NAVN
import no.nav.melosys.service.helseutgiftdekkesperiode.HelseutgiftDekkesPeriodeService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

@ExtendWith(MockKExtension::class)
internal class InformasjonTrygdeavgiftMapperTest {

    @MockK
    private lateinit var mockDokgenMapperDatahenter: DokgenMapperDatahenter

    @MockK
    private lateinit var mockTrygdeavgiftsberegningService: TrygdeavgiftsberegningService

    @MockK
    private lateinit var mockHelseutgiftDekkesPeriodeService: HelseutgiftDekkesPeriodeService

    @MockK
    private lateinit var mockTrygdeavgiftMottakerService: TrygdeavgiftMottakerService

    @MockK
    private lateinit var mockMinstebeløpService: MinstebeløpService

    private lateinit var informasjonTrygdeavgiftMapper: InformasjonTrygdeavgiftMapper
    private val unleash = FakeUnleash()

    @BeforeEach
    fun setup() {
        unleash.disableAll()
        every { mockMinstebeløpService.finnMinstebeløp(any()) } returns MinstebeløpResponse(2024, BigDecimal(7000))
        informasjonTrygdeavgiftMapper = InformasjonTrygdeavgiftMapper(
            mockDokgenMapperDatahenter,
            mockHelseutgiftDekkesPeriodeService,
            mockTrygdeavgiftMottakerService,
            mockTrygdeavgiftsberegningService,
            mockMinstebeløpService,
            TrygdeavgiftsgrunnlagVedleggMapper(unleash),
            unleash
        )
    }

    @Test
    fun `mapInformasjonTrygdeavgift populer alle felter`() {
        unleash.enableAll()
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = 1L
            innledningFritekst = "<p>Egen innledning</p>"
            behandling {
                id = 1L
                tema = Behandlingstema.PENSJONIST
                fagsak {
                    saksnummer = "MEL-123"
                    tema = Sakstemaer.TRYGDEAVGIFT
                    type = Sakstyper.EU_EOS
                }
            }
            helseutgiftDekkesPeriode {
                fomDato = nå.withMonth(1)
                tomDato = nå.withMonth(4)
                bostedLandkode = Land_iso2.DK
                trygdeavgiftsperiode {
                    periodeFra = nå.withMonth(1)
                    periodeTil = nå.withMonth(4)
                    trygdesats = BigDecimal.ZERO
                    trygdeavgiftsbeløpMd = BigDecimal(0.0)
                    grunnlagInntekstperiode {
                        fomDato = nå.withMonth(1)
                        tomDato = nå.withMonth(4)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
                trygdeavgiftsperiode {
                    periodeFra = nå.withMonth(5)
                    periodeTil = nå.withMonth(8)
                    trygdesats = BigDecimal(0.05)
                    trygdeavgiftsbeløpMd = BigDecimal(500.0)
                    grunnlagInntekstperiode {
                        fomDato = nå.withMonth(1)
                        tomDato = nå.withMonth(4)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
            }
        }


        every { mockHelseutgiftDekkesPeriodeService.finnHelseutgiftDekkesPerioder(any()) } returns behandlingsresultat.helseutgiftDekkesPerioder.toList()
        every { mockTrygdeavgiftMottakerService.getTrygdeavgiftMottaker(any<List<Trygdeavgiftsperiode>>()) } returns Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat


        informasjonTrygdeavgiftMapper.mapInformasjonTrygdeavgift(lagBrevbestilling()).shouldNotBeNull().apply {
            fomDato shouldBe behandlingsresultat.helseutgiftDekkesPerioder.first().fomDato
            tomDato shouldBe behandlingsresultat.helseutgiftDekkesPerioder.first().tomDato
            trygdeavgiftMottaker shouldBe Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
            betalingsvalg shouldBe Betalingstype.TREKK
            bostedLand shouldBe "Danmark"
            innledningFritekst shouldBe "<p>Egen innledning</p>"
            erNordisk shouldBe true
            avgiftsperioder shouldHaveSize 2
            erSkattemessigEmigrert shouldBe false
        }
    }

    @Test
    fun `mapInformasjonTrygdeavgift helseutgiftdekkes tilbake i tid TOGGLE på`() {
        unleash.enableAll()
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = 1L
            behandling {
                id = 1L
                tema = Behandlingstema.PENSJONIST
                fagsak {
                    saksnummer = "MEL-123"
                    tema = Sakstemaer.TRYGDEAVGIFT
                    type = Sakstyper.EU_EOS
                }
            }
            helseutgiftDekkesPeriode {
                fomDato = nå.minusYears(1).withMonth(1).minusYears(1)
                tomDato = nå.withMonth(4)
                bostedLandkode = Land_iso2.DK
                trygdeavgiftsperiode {
                    periodeFra = nå.minusYears(1).withMonth(1)
                    periodeTil = nå.withMonth(4)
                    trygdesats = BigDecimal.ZERO
                    trygdeavgiftsbeløpMd = BigDecimal(0.0)
                    grunnlagInntekstperiode {
                        fomDato = nå.minusYears(1).withMonth(1)
                        tomDato = nå.withMonth(4)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
                trygdeavgiftsperiode {
                    periodeFra = nå.minusYears(1).withMonth(5)
                    periodeTil = nå.withMonth(8)
                    trygdesats = BigDecimal(0.05)
                    trygdeavgiftsbeløpMd = BigDecimal(500.0)
                    grunnlagInntekstperiode {
                        fomDato = nå.minusYears(1).withMonth(1)
                        tomDato = nå.withMonth(4)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
            }
        }


        every { mockHelseutgiftDekkesPeriodeService.finnHelseutgiftDekkesPerioder(any()) } returns behandlingsresultat.helseutgiftDekkesPerioder.toList()
        every { mockTrygdeavgiftMottakerService.getTrygdeavgiftMottaker(any<List<Trygdeavgiftsperiode>>()) } returns Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat


        informasjonTrygdeavgiftMapper.mapInformasjonTrygdeavgift(lagBrevbestilling()).shouldNotBeNull().apply {
            fomDato shouldBe behandlingsresultat.helseutgiftDekkesPerioder.first().fomDato
            tomDato shouldBe behandlingsresultat.helseutgiftDekkesPerioder.first().tomDato
            trygdeavgiftMottaker shouldBe Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
            betalingsvalg shouldBe Betalingstype.TREKK
            bostedLand shouldBe "Danmark"
            erNordisk shouldBe true
            avgiftsperioder shouldHaveSize 2
            erSkattemessigEmigrert shouldBe false
        }
    }

    @Test
    fun `mapInformasjonTrygdeavgift helseutgiftdekkes tilbake i tid TOGGLE av`() {
        unleash.disableAll()
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = 1L
            behandling {
                id = 1L
                tema = Behandlingstema.PENSJONIST
                fagsak {
                    saksnummer = "MEL-123"
                    tema = Sakstemaer.TRYGDEAVGIFT
                    type = Sakstyper.EU_EOS
                }
            }
            helseutgiftDekkesPeriode {
                fomDato = nå.minusYears(1).withMonth(1).minusYears(1)
                tomDato = nå.withMonth(4)
                bostedLandkode = Land_iso2.DK
                trygdeavgiftsperiode {
                    periodeFra = nå.minusYears(1).withMonth(1)
                    periodeTil = nå.withMonth(4)
                    trygdesats = BigDecimal.ZERO
                    trygdeavgiftsbeløpMd = BigDecimal(0.0)
                    grunnlagInntekstperiode {
                        fomDato = nå.minusYears(1).withMonth(1)
                        tomDato = nå.withMonth(4)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
                trygdeavgiftsperiode {
                    periodeFra = nå.minusYears(1).withMonth(5)
                    periodeTil = nå.withMonth(8)
                    trygdesats = BigDecimal(0.05)
                    trygdeavgiftsbeløpMd = BigDecimal(500.0)
                    grunnlagInntekstperiode {
                        fomDato = nå.minusYears(1).withMonth(1)
                        tomDato = nå.withMonth(4)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
            }
        }


        every { mockHelseutgiftDekkesPeriodeService.finnHelseutgiftDekkesPerioder(any()) } returns behandlingsresultat.helseutgiftDekkesPerioder.toList()
        every { mockTrygdeavgiftMottakerService.getTrygdeavgiftMottaker(any<List<Trygdeavgiftsperiode>>()) } returns Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat


        informasjonTrygdeavgiftMapper.mapInformasjonTrygdeavgift(lagBrevbestilling()).shouldNotBeNull().apply {
            fomDato shouldBe behandlingsresultat.helseutgiftDekkesPerioder.first().fomDato
            tomDato shouldBe behandlingsresultat.helseutgiftDekkesPerioder.first().tomDato
            trygdeavgiftMottaker shouldBe Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
            betalingsvalg shouldBe Betalingstype.TREKK
            bostedLand shouldBe "Danmark"
            erNordisk shouldBe true
            avgiftsperioder shouldHaveSize 2
            erSkattemessigEmigrert shouldBe false
        }
    }

    @Test
    fun `mapInformasjonTrygdeavgift ingen trygdeavgiftMottaker`() {
        unleash.enableAll()
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = 1L
            behandling {
                id = 1L
                tema = Behandlingstema.PENSJONIST
                fagsak {
                    saksnummer = "MEL-123"
                    tema = Sakstemaer.TRYGDEAVGIFT
                    type = Sakstyper.EU_EOS
                }
            }
            helseutgiftDekkesPeriode {
                fomDato = nå.withMonth(1)
                tomDato = nå.withMonth(4)
                bostedLandkode = Land_iso2.DK
            }
        }


        every { mockHelseutgiftDekkesPeriodeService.finnHelseutgiftDekkesPerioder(any()) } returns behandlingsresultat.helseutgiftDekkesPerioder.toList()
        every { mockTrygdeavgiftMottakerService.getTrygdeavgiftMottaker(any<List<Trygdeavgiftsperiode>>()) } returns Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat


        informasjonTrygdeavgiftMapper.mapInformasjonTrygdeavgift(lagBrevbestilling()).shouldNotBeNull().apply {
            fomDato shouldBe behandlingsresultat.helseutgiftDekkesPerioder.first().fomDato
            tomDato shouldBe behandlingsresultat.helseutgiftDekkesPerioder.first().tomDato
            trygdeavgiftMottaker shouldBe null
            betalingsvalg shouldBe Betalingstype.TREKK
            bostedLand shouldBe "Danmark"
            erNordisk shouldBe true
            avgiftsperioder shouldHaveSize 0
            erSkattemessigEmigrert shouldBe false
        }
    }

    @Test
    fun `erSkattemessigEmigrert er true når en periode har IKKE_SKATTEPLIKTIG`() {
        unleash.enableAll()
        val år = nå.year
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = 1L
            behandling {
                id = 1L
                tema = Behandlingstema.PENSJONIST
                fagsak {
                    saksnummer = "MEL-123"
                    tema = Sakstemaer.TRYGDEAVGIFT
                    type = Sakstyper.EU_EOS
                }
            }
            helseutgiftDekkesPeriode {
                fomDato = LocalDate.of(år, 1, 1)
                tomDato = LocalDate.of(år, 12, 1)
                bostedLandkode = Land_iso2.DK
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.of(år, 1, 1)
                    periodeTil = LocalDate.of(år, 6, 1)
                    trygdesats = BigDecimal(0.05)
                    trygdeavgiftsbeløpMd = BigDecimal(500.0)
                    grunnlagInntekstperiode {
                        fomDato = LocalDate.of(år, 1, 1)
                        tomDato = LocalDate.of(år, 6, 1)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.of(år, 7, 1)
                    periodeTil = LocalDate.of(år, 12, 1)
                    trygdesats = BigDecimal(0.05)
                    trygdeavgiftsbeløpMd = BigDecimal(500.0)
                    grunnlagInntekstperiode {
                        fomDato = LocalDate.of(år, 7, 1)
                        tomDato = LocalDate.of(år, 12, 1)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
        }

        every { mockHelseutgiftDekkesPeriodeService.finnHelseutgiftDekkesPerioder(any()) } returns behandlingsresultat.helseutgiftDekkesPerioder.toList()
        every { mockTrygdeavgiftMottakerService.getTrygdeavgiftMottaker(any<List<Trygdeavgiftsperiode>>()) } returns Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat

        informasjonTrygdeavgiftMapper.mapInformasjonTrygdeavgift(lagBrevbestilling()).shouldNotBeNull().apply {
            erSkattemessigEmigrert shouldBe true
            avgiftsperioder shouldHaveSize 2
        }
    }

    @Test
    fun `erSkattemessigEmigrert sjekker alle år ikke bare valgt år`() {
        unleash.enableAll()
        val inneværendeÅr = nå.year
        val nesteÅr = inneværendeÅr + 1
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = 1L
            behandling {
                id = 1L
                tema = Behandlingstema.PENSJONIST
                fagsak {
                    saksnummer = "MEL-123"
                    tema = Sakstemaer.TRYGDEAVGIFT
                    type = Sakstyper.EU_EOS
                }
            }
            helseutgiftDekkesPeriode {
                fomDato = LocalDate.of(inneværendeÅr, 1, 1)
                tomDato = LocalDate.of(nesteÅr, 12, 31)
                bostedLandkode = Land_iso2.DK
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.of(inneværendeÅr, 1, 1)
                    periodeTil = LocalDate.of(inneværendeÅr, 12, 31)
                    trygdesats = BigDecimal(0.05)
                    trygdeavgiftsbeløpMd = BigDecimal(500.0)
                    grunnlagInntekstperiode {
                        fomDato = LocalDate.of(inneværendeÅr, 1, 1)
                        tomDato = LocalDate.of(inneværendeÅr, 12, 31)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.of(nesteÅr, 1, 1)
                    periodeTil = LocalDate.of(nesteÅr, 12, 31)
                    trygdesats = BigDecimal(0.05)
                    trygdeavgiftsbeløpMd = BigDecimal(500.0)
                    grunnlagInntekstperiode {
                        fomDato = LocalDate.of(nesteÅr, 1, 1)
                        tomDato = LocalDate.of(nesteÅr, 12, 31)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
        }

        every { mockHelseutgiftDekkesPeriodeService.finnHelseutgiftDekkesPerioder(any()) } returns behandlingsresultat.helseutgiftDekkesPerioder.toList()
        every { mockTrygdeavgiftMottakerService.getTrygdeavgiftMottaker(any<List<Trygdeavgiftsperiode>>()) } returns Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat

        informasjonTrygdeavgiftMapper.mapInformasjonTrygdeavgift(lagBrevbestilling()).shouldNotBeNull().apply {
            erSkattemessigEmigrert shouldBe true
            avgiftsperioder shouldHaveSize 1
            avgiftsperioder[0].fom.year shouldBe inneværendeÅr
        }
    }

    @Test
    fun `flerårige perioder velger år med avgift og ignorerer år med kun avgift 0`() {
        unleash.enableAll()
        val inneværendeÅr = nå.year
        val nesteÅr = inneværendeÅr + 1
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = 1L
            behandling {
                id = 1L
                tema = Behandlingstema.PENSJONIST
                fagsak {
                    saksnummer = "MEL-123"
                    tema = Sakstemaer.TRYGDEAVGIFT
                    type = Sakstyper.EU_EOS
                }
            }
            helseutgiftDekkesPeriode {
                fomDato = LocalDate.of(inneværendeÅr, 1, 1)
                tomDato = LocalDate.of(nesteÅr, 12, 31)
                bostedLandkode = Land_iso2.DK
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.of(inneværendeÅr, 1, 1)
                    periodeTil = LocalDate.of(inneværendeÅr, 12, 31)
                    trygdesats = BigDecimal.ZERO
                    trygdeavgiftsbeløpMd = BigDecimal(0.0)
                    grunnlagInntekstperiode {
                        fomDato = LocalDate.of(inneværendeÅr, 1, 1)
                        tomDato = LocalDate.of(inneværendeÅr, 12, 31)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.of(nesteÅr, 1, 1)
                    periodeTil = LocalDate.of(nesteÅr, 12, 31)
                    trygdesats = BigDecimal(0.05)
                    trygdeavgiftsbeløpMd = BigDecimal(500.0)
                    grunnlagInntekstperiode {
                        fomDato = LocalDate.of(nesteÅr, 1, 1)
                        tomDato = LocalDate.of(nesteÅr, 12, 31)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
        }

        every { mockHelseutgiftDekkesPeriodeService.finnHelseutgiftDekkesPerioder(any()) } returns behandlingsresultat.helseutgiftDekkesPerioder.toList()
        every { mockTrygdeavgiftMottakerService.getTrygdeavgiftMottaker(any<List<Trygdeavgiftsperiode>>()) } returns Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat

        informasjonTrygdeavgiftMapper.mapInformasjonTrygdeavgift(lagBrevbestilling()).shouldNotBeNull().apply {
            avgiftsperioder shouldHaveSize 1
            avgiftsperioder[0].fom.year shouldBe nesteÅr
            erSkattemessigEmigrert shouldBe true
        }
    }

    @Test
    fun `avgiftsperioder er tom når alle perioder har avgift 0 og sats 0`() {
        unleash.enableAll()
        val år = nå.year
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = 1L
            behandling {
                id = 1L
                tema = Behandlingstema.PENSJONIST
                fagsak {
                    saksnummer = "MEL-123"
                    tema = Sakstemaer.TRYGDEAVGIFT
                    type = Sakstyper.EU_EOS
                }
            }
            helseutgiftDekkesPeriode {
                fomDato = LocalDate.of(år, 1, 1)
                tomDato = LocalDate.of(år, 12, 1)
                bostedLandkode = Land_iso2.DK
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.of(år, 1, 1)
                    periodeTil = LocalDate.of(år, 6, 1)
                    trygdesats = BigDecimal.ZERO
                    trygdeavgiftsbeløpMd = BigDecimal(0.0)
                    grunnlagInntekstperiode {
                        fomDato = LocalDate.of(år, 1, 1)
                        tomDato = LocalDate.of(år, 6, 1)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.of(år, 7, 1)
                    periodeTil = LocalDate.of(år, 12, 1)
                    trygdesats = BigDecimal.ZERO
                    trygdeavgiftsbeløpMd = BigDecimal(0.0)
                    grunnlagInntekstperiode {
                        fomDato = LocalDate.of(år, 7, 1)
                        tomDato = LocalDate.of(år, 12, 1)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
        }

        every { mockHelseutgiftDekkesPeriodeService.finnHelseutgiftDekkesPerioder(any()) } returns behandlingsresultat.helseutgiftDekkesPerioder.toList()
        every { mockTrygdeavgiftMottakerService.getTrygdeavgiftMottaker(any<List<Trygdeavgiftsperiode>>()) } returns Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat

        informasjonTrygdeavgiftMapper.mapInformasjonTrygdeavgift(lagBrevbestilling()).shouldNotBeNull().apply {
            avgiftsperioder shouldHaveSize 0
            erSkattemessigEmigrert shouldBe true
        }
    }

    @Test
    fun `år med null sats og beløp 0 regnes ikke som år med avgift ved valg av brevår`() {
        unleash.enableAll()
        val inneværendeÅr = nå.year
        val forrigeÅr = inneværendeÅr - 1
        val forforrigeÅr = inneværendeÅr - 2
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = 1L
            behandling {
                id = 1L
                tema = Behandlingstema.PENSJONIST
                fagsak {
                    saksnummer = "MEL-123"
                    tema = Sakstemaer.TRYGDEAVGIFT
                    type = Sakstyper.EU_EOS
                }
            }
            helseutgiftDekkesPeriode {
                fomDato = LocalDate.of(forforrigeÅr, 1, 1)
                tomDato = LocalDate.of(forrigeÅr, 12, 31)
                bostedLandkode = Land_iso2.DK
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.of(forforrigeÅr, 1, 1)
                    periodeTil = LocalDate.of(forforrigeÅr, 12, 31)
                    trygdesats = BigDecimal(0.05)
                    trygdeavgiftsbeløpMd = BigDecimal(500.0)
                    grunnlagInntekstperiode {
                        fomDato = LocalDate.of(forforrigeÅr, 1, 1)
                        tomDato = LocalDate.of(forforrigeÅr, 12, 31)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.of(forrigeÅr, 1, 1)
                    periodeTil = LocalDate.of(forrigeÅr, 12, 31)
                    trygdesats = null
                    trygdeavgiftsbeløpMd = BigDecimal.ZERO
                    grunnlagInntekstperiode {
                        fomDato = LocalDate.of(forrigeÅr, 1, 1)
                        tomDato = LocalDate.of(forrigeÅr, 12, 31)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
            }
        }

        every { mockHelseutgiftDekkesPeriodeService.finnHelseutgiftDekkesPerioder(any()) } returns behandlingsresultat.helseutgiftDekkesPerioder.toList()
        every { mockTrygdeavgiftMottakerService.getTrygdeavgiftMottaker(any<List<Trygdeavgiftsperiode>>()) } returns Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat

        informasjonTrygdeavgiftMapper.mapInformasjonTrygdeavgift(lagBrevbestilling()).shouldNotBeNull().apply {
            avgiftsperioder shouldHaveSize 1
            avgiftsperioder[0].fom.year shouldBe forforrigeÅr
        }
    }

    @Test
    fun `mapInformasjonTrygdeavgift med MINSTEBELØP beregningsregel mapper beregningsregel til DTO`() {
        val behandlingsresultat = lagBehandlingsresultatMedBeregningsregel(Avgiftsberegningsregel.MINSTEBELØP)
        mockHappyCase(behandlingsresultat)

        informasjonTrygdeavgiftMapper.mapInformasjonTrygdeavgift(lagBrevbestilling()).shouldNotBeNull().apply {
            avgiftsperioder.shouldNotBeEmpty()
            avgiftsperioder.any { it.beregningsregel == Avgiftsberegningsregel.MINSTEBELØP }.shouldBeTrue()
        }
    }

    @Test
    fun `mapInformasjonTrygdeavgift med TJUEFEM_PROSENT_REGEL beregningsregel mapper beregningsregel til DTO`() {
        val behandlingsresultat = lagBehandlingsresultatMedBeregningsregel(Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL)
        mockHappyCase(behandlingsresultat)

        informasjonTrygdeavgiftMapper.mapInformasjonTrygdeavgift(lagBrevbestilling()).shouldNotBeNull().apply {
            avgiftsperioder.shouldNotBeEmpty()
            avgiftsperioder.any { it.beregningsregel == Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL }.shouldBeTrue()
        }
    }

    @Test
    fun `mapInformasjonTrygdeavgift med ORDINÆR beregningsregel mapper ORDINÆR som beregningsregel`() {
        val behandlingsresultat = lagBehandlingsresultatMedBeregningsregel(Avgiftsberegningsregel.ORDINÆR)
        mockHappyCase(behandlingsresultat)

        informasjonTrygdeavgiftMapper.mapInformasjonTrygdeavgift(lagBrevbestilling()).shouldNotBeNull().apply {
            avgiftsperioder.shouldNotBeEmpty()
            avgiftsperioder.all { it.beregningsregel == Avgiftsberegningsregel.ORDINÆR }.shouldBeTrue()
        }
    }

    @Test
    fun `mapInformasjonTrygdeavgift sender null når innledningFritekst er tom, fordi dokgen avviser tom tekst`() {
        val behandlingsresultat = lagBehandlingsresultatMedBeregningsregel(Avgiftsberegningsregel.ORDINÆR).apply {
            innledningFritekst = ""
        }
        mockHappyCase(behandlingsresultat)

        informasjonTrygdeavgiftMapper.mapInformasjonTrygdeavgift(lagBrevbestilling()).innledningFritekst shouldBe null
    }

    @ParameterizedTest
    @CsvSource(
        nullValues = ["null"],
        value = [
            "<p>Om trygdeavgift</p>, null, <p>Om trygdeavgift</p>",
            "null, <p>Lagret som begrunnelse</p>, <p>Lagret som begrunnelse</p>",
            "'', <p>Lagret som begrunnelse</p>, null",
        ]
    )
    fun `mapInformasjonTrygdeavgift bruker fritekst om trygdeavgift, og begrunnelsen når den mangler`(
        trygdeavgiftFritekst: String?,
        begrunnelseFritekst: String?,
        forventet: String?,
    ) {
        val behandlingsresultat = lagBehandlingsresultatMedBeregningsregel(Avgiftsberegningsregel.ORDINÆR).apply {
            this.trygdeavgiftFritekst = trygdeavgiftFritekst
            this.begrunnelseFritekst = begrunnelseFritekst
        }
        mockHappyCase(behandlingsresultat)

        informasjonTrygdeavgiftMapper.mapInformasjonTrygdeavgift(lagBrevbestilling()).begrunnelseFritekst shouldBe forventet
    }

    private fun lagBehandlingsresultatMedBeregningsregel(regel: Avgiftsberegningsregel): Behandlingsresultat {
        val år = nå.year
        return Behandlingsresultat.forTest {
            id = 1L
            behandling {
                id = 1L
                tema = Behandlingstema.PENSJONIST
                fagsak {
                    saksnummer = "MEL-123"
                    tema = Sakstemaer.TRYGDEAVGIFT
                    type = Sakstyper.EU_EOS
                }
            }
            helseutgiftDekkesPeriode {
                fomDato = LocalDate.of(år, 1, 1)
                tomDato = LocalDate.of(år, 12, 1)
                bostedLandkode = Land_iso2.DK
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.of(år, 1, 1)
                    periodeTil = LocalDate.of(år, 12, 1)
                    trygdesats = BigDecimal(0.05)
                    trygdeavgiftsbeløpMd = BigDecimal(500.0)
                    beregningsregel = regel
                    grunnlagInntekstperiode {
                        fomDato = LocalDate.of(år, 1, 1)
                        tomDato = LocalDate.of(år, 12, 1)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                    }
                }
            }
        }
    }

    private fun mockHappyCase(behandlingsresultat: Behandlingsresultat) {
        every { mockHelseutgiftDekkesPeriodeService.finnHelseutgiftDekkesPerioder(any()) } returns behandlingsresultat.helseutgiftDekkesPerioder.toList()
        every { mockTrygdeavgiftMottakerService.getTrygdeavgiftMottaker(any<List<Trygdeavgiftsperiode>>()) } returns Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(ofType()) } returns behandlingsresultat
    }

    private fun lagBrevbestilling(): DokgenBrevbestilling {
        return DokgenBrevbestilling.Builder()
            .medBehandling(DokgenTestData.lagBehandling())
            .medPersonDokument(DokgenTestData.lagPersondata())
            .medPersonMottaker(DokgenTestData.lagPersondata())
            .medForsendelseMottatt(Instant.now())
            .medSaksbehandlerNavn(SAKSBEHANDLER_NAVN)
            .build()
    }

    companion object {
        private val nå: LocalDate = LocalDate.now()
    }
}
