package no.nav.melosys.saksflyt.steg.faktureringskomponenten

import io.getunleash.FakeUnleash
import io.kotest.inspectors.forAll
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.Called
import io.mockk.every
import io.mockk.impl.annotations.RelaxedMockK
import io.mockk.junit5.MockKExtension
import io.mockk.slot
import io.mockk.verify
import no.nav.melosys.domain.*
import no.nav.melosys.domain.FagsakTestFactory.BRUKER_AKTØR_ID
import no.nav.melosys.domain.avgift.Penger
import no.nav.melosys.domain.avgift.TrygdeavgiftsperiodeTestFactory.SKATTEPLIKTTYPE
import no.nav.melosys.domain.kodeverk.*
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsresultattyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsresultattyper.AVSLAG_SØKNAD
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsstatus
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstema
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstema.IKKE_YRKESAKTIV
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstema.UTSENDT_ARBEIDSTAKER
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstyper
import no.nav.melosys.domain.kodeverk.lovvalgsbestemmelser.Lovvalgbestemmelser_883_2004
import no.nav.melosys.domain.kodeverk.lovvalgsbestemmelser.trygdeavtale.Lovvalgsbestemmelser_trygdeavtale_us
import no.nav.melosys.featuretoggle.ToggleName
import no.nav.melosys.integrasjon.faktureringskomponenten.FaktureringskomponentenClient
import no.nav.melosys.integrasjon.faktureringskomponenten.NyFakturaserieResponseDto
import no.nav.melosys.integrasjon.faktureringskomponenten.dto.FakturaserieDto
import no.nav.melosys.integrasjon.faktureringskomponenten.dto.FaktureringIntervall
import no.nav.melosys.saksflyt.steg.fakturering.OpprettFakturaserie
import no.nav.melosys.saksflyt.steg.fakturering.DEFAULT_PENSJON_DEKNING_TEKST_HELSEDEL
import no.nav.melosys.saksflytapi.domain.ProsessDataKey
import no.nav.melosys.saksflytapi.domain.ProsessType
import no.nav.melosys.saksflytapi.domain.Prosessinstans
import no.nav.melosys.saksflytapi.domain.forTest
import no.nav.melosys.service.avgift.TrygdeavgiftMottakerService
import no.nav.melosys.service.avgift.TrygdeavgiftService
import no.nav.melosys.service.behandling.BehandlingService
import no.nav.melosys.service.behandling.BehandlingsresultatService
import no.nav.melosys.service.oppgave.OppgaveService
import no.nav.melosys.service.persondata.PersondataService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.*

@ExtendWith(MockKExtension::class)
class OpprettFakturaserieTest {

    @RelaxedMockK
    lateinit var behandlingService: BehandlingService

    @RelaxedMockK
    lateinit var behandlingsresultatService: BehandlingsresultatService

    @RelaxedMockK
    lateinit var faktureringskomponentenClient: FaktureringskomponentenClient

    @RelaxedMockK
    lateinit var pdlService: PersondataService

    @RelaxedMockK
    lateinit var trygdeavgiftService: TrygdeavgiftService

    @RelaxedMockK
    lateinit var oppgaveService: OppgaveService

    private lateinit var trygdeavgiftMottakerService: TrygdeavgiftMottakerService
    private lateinit var opprettFakturaserie: OpprettFakturaserie

    private val slotFakturaserieDto = slot<FakturaserieDto>()
    private val unleash = FakeUnleash()
    private val inneværendeÅr = LocalDate.now().year
    private val foregåendeÅr = inneværendeÅr - 1

    @BeforeEach
    internal fun setUp() {
        unleash.enableAll()
        slotFakturaserieDto.clear()
        trygdeavgiftMottakerService = TrygdeavgiftMottakerService(behandlingsresultatService)

        opprettFakturaserie = OpprettFakturaserie(
            behandlingService,
            behandlingsresultatService,
            faktureringskomponentenClient,
            pdlService,
            trygdeavgiftService,
            unleash,
            oppgaveService
        )
    }


    @Test
    fun `Opprett betalingsplan med riktige verdier for behandling med lovvalgsperioder som har trygdeavgiftsperioder_TOGGLE_AV`() {
        unleash.disableAll()

        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
            lovvalgsperiode {
                dekning = Trygdedekninger.FULL_DEKNING_EOSFO
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(2022, 1, 1)
                tom = LocalDate.of(2023, 5, 31)
                bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3E
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    grunnlagInntekstperiode {
                        avgiftspliktigMndInntekt = Penger(5000.0)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                tema = Behandlingstema.ARBEID_TJENESTEPERSON_ELLER_FLY
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    type = Sakstyper.EU_EOS
                    tema = Sakstemaer.MEDLEMSKAP_LOVVALG
                    betalingsvalg = Betalingstype.FAKTURA
                    medBruker()
                }
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        opprettFakturaserie.utfør(prosessinstans)

        verify(exactly = 0) { faktureringskomponentenClient.lagFakturaserie(capture(slotFakturaserieDto), eq(SAKSBEHANDLER_IDENT)) }
    }

    @Test
    fun `Opprett betalingsplan med riktige verdier for behandling med lovvalgsperioder som har trygdeavgiftsperioder`() {
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
            lovvalgsperiode {
                dekning = Trygdedekninger.FULL_DEKNING_EOSFO
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(2022, 1, 1)
                tom = LocalDate.of(2023, 5, 31)
                bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3E
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    grunnlagInntekstperiode {
                        avgiftspliktigMndInntekt = Penger(5000.0)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                tema = Behandlingstema.ARBEID_TJENESTEPERSON_ELLER_FLY
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    type = Sakstyper.EU_EOS
                    tema = Sakstemaer.MEDLEMSKAP_LOVVALG
                    betalingsvalg = Betalingstype.FAKTURA
                    medBruker()
                }
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(behandlingsresultat) } returns true
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)


        opprettFakturaserie.utfør(prosessinstans)


        verify(exactly = 1) { faktureringskomponentenClient.lagFakturaserie(capture(slotFakturaserieDto), eq(SAKSBEHANDLER_IDENT)) }
        slotFakturaserieDto.captured.shouldNotBeNull().run {
            referanseBruker.shouldContain("Vedtak om medlemskap datert ")
            fakturaserieReferanse.shouldBeNull()
        }
    }


    @Test
    fun `Opprett betalingsplan med riktige verdier`() {
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(2022, 1, 1)
                tom = LocalDate.of(2023, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    grunnlagInntekstperiode {
                        avgiftspliktigMndInntekt = Penger(5000.0)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    type = Sakstyper.FTRL
                    betalingsvalg = Betalingstype.FAKTURA
                    medBruker()
                }
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(behandlingsresultat) } returns true
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)


        opprettFakturaserie.utfør(prosessinstans)


        verify(exactly = 1) { faktureringskomponentenClient.lagFakturaserie(capture(slotFakturaserieDto), eq(SAKSBEHANDLER_IDENT)) }
        slotFakturaserieDto.captured.shouldNotBeNull().run {
            referanseBruker.shouldContain("Vedtak om medlemskap datert ")
            fakturaserieReferanse.shouldBeNull()
        }
    }

    @Test
    fun `Opprett betalingsplan med riktige verdier for eøs pensjonister når inntektskilde type er PENSJON`() {
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
            helseutgiftDekkesPeriode {
                fomDato = LocalDate.of(2023, 1, 1)
                tomDato = LocalDate.of(2023, 5, 1)
                bostedLandkode = Land_iso2.DK
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    grunnlagInntekstperiode {
                        avgiftspliktigMndInntekt = Penger(5000.0)
                        type = Inntektskildetype.PENSJON
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                tema = Behandlingstema.PENSJONIST
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    type = Sakstyper.EU_EOS
                    tema = Sakstemaer.TRYGDEAVGIFT
                    betalingsvalg = Betalingstype.FAKTURA
                    medBruker()
                }
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }


        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(behandlingsresultat) } returns true
        every { pdlService.finnFolkeregisterident(FagsakTestFactory.BRUKER_AKTØR_ID) } returns Optional.of(FagsakTestFactory.BRUKER_AKTØR_ID)

        opprettFakturaserie.utfør(prosessinstans)

        verify(exactly = 1) { faktureringskomponentenClient.lagFakturaserie(capture(slotFakturaserieDto), eq(SAKSBEHANDLER_IDENT)) }
        slotFakturaserieDto.captured.shouldNotBeNull().run {
            referanseBruker.shouldContain("Informasjon om trygdeavgift datert ")
            fakturaserieReferanse.shouldBeNull()
            perioder.single().beskrivelse.shouldNotContain("Dekning")
            perioder.single().beskrivelse.shouldContain("Inntekt: 5000.0")
            perioder.single().beskrivelse.shouldContain("Sats: 3.5 %")
        }
    }

    @Test
    fun `Ikke opprett faktura da ingen trygdeavgiftsperioder skal forskuddsfaktureres`() {
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(2022, 1, 1)
                tom = LocalDate.of(2023, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    betalingsvalg = Betalingstype.FAKTURA
                    medBruker()
                }
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }


        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(behandlingsresultat) } returns false
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)

        opprettFakturaserie.utfør(prosessinstans)

        verify { faktureringskomponentenClient wasNot Called }
    }

    @Test
    fun `Opprett betalingsplan med riktige verdier når Inntektskildetype er PENSJON_UFØRETRYGD`() {
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(2022, 1, 1)
                tom = LocalDate.of(2023, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    grunnlagInntekstperiode {
                        avgiftspliktigMndInntekt = Penger(5000.0)
                        type = Inntektskildetype.PENSJON_UFØRETRYGD
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    type = Sakstyper.FTRL
                    betalingsvalg = Betalingstype.FAKTURA
                    medBruker()
                }
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(behandlingsresultat) } returns true
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)


        opprettFakturaserie.utfør(prosessinstans)


        verify(exactly = 1) { faktureringskomponentenClient.lagFakturaserie(capture(slotFakturaserieDto), eq(SAKSBEHANDLER_IDENT)) }
        slotFakturaserieDto.captured.shouldNotBeNull().run {
            referanseBruker.shouldContain("Vedtak om medlemskap datert ")
            fakturaserieReferanse.shouldBeNull()
            perioder.single().beskrivelse.shouldContain("Dekning: $DEFAULT_PENSJON_DEKNING_TEKST_HELSEDEL")
        }
    }

    @Test
    fun `Opprett betalingsplan med riktige verdier når Inntektskildetype er PENSJON_UFØRETRYGD_KILDESKATT`() {
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(2022, 1, 1)
                tom = LocalDate.of(2023, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    grunnlagInntekstperiode {
                        avgiftspliktigMndInntekt = Penger(5000.0)
                        type = Inntektskildetype.PENSJON_UFØRETRYGD_KILDESKATT
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    type = Sakstyper.FTRL
                    betalingsvalg = Betalingstype.FAKTURA
                    medBruker()
                }
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(behandlingsresultat) } returns true
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)


        opprettFakturaserie.utfør(prosessinstans)


        verify(exactly = 1) { faktureringskomponentenClient.lagFakturaserie(capture(slotFakturaserieDto), eq(SAKSBEHANDLER_IDENT)) }
        slotFakturaserieDto.captured.shouldNotBeNull().run {
            referanseBruker.shouldContain("Vedtak om medlemskap datert ")
            fakturaserieReferanse.shouldBeNull()
            perioder.single().beskrivelse.shouldContain("Dekning: $DEFAULT_PENSJON_DEKNING_TEKST_HELSEDEL")
        }
    }

    @Test
    fun `Kanseller betaling når resultat er opphørt`() {
        val opprinneligBehandlingsresultat = Behandlingsresultat.forTest {
            id = OPPRINNELIG_BEHANDLING_ID
            fakturaserieReferanse = FAKTURASERIE_REFERANSE
            behandling {
                id = OPPRINNELIG_BEHANDLING_ID
            }
        }
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.OPPHØRT
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(2022, 1, 1)
                tom = LocalDate.of(2023, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    grunnlagInntekstperiode {
                        avgiftspliktigMndInntekt = Penger(5000.0)
                        type = Inntektskildetype.PENSJON_UFØRETRYGD_KILDESKATT
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                opprinneligBehandling = opprinneligBehandlingsresultat.behandling
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    betalingsvalg = Betalingstype.FAKTURA
                    medBruker()
                    behandling {
                        id = BEHANDLING_ID_ÅRSAVREGNING
                        type = Behandlingstyper.ÅRSAVREGNING
                    }
                }
            }
        }

        val behandlingsresultatÅrsavregning = Behandlingsresultat.forTest {
            id = BEHANDLING_ID_ÅRSAVREGNING
            fakturaserieReferanse = FAKTURASERIE_REFERANSE_ÅRSAVREGNING
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        every { behandlingsresultatService.hentBehandlingsresultat(OPPRINNELIG_BEHANDLING_ID) } returns opprinneligBehandlingsresultat
        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID_ÅRSAVREGNING) } returns behandlingsresultatÅrsavregning

        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)
        every {
            faktureringskomponentenClient.kansellerFakturaserie(
                FAKTURASERIE_REFERANSE,
                SAKSBEHANDLER_IDENT,
                listOf(FAKTURASERIE_REFERANSE_ÅRSAVREGNING),
                "Opphør av medlemskap"
            )
        } returns NyFakturaserieResponseDto(
            NY_FAKTURASERIE_REFERANSE
        )


        opprettFakturaserie.utfør(prosessinstans)


        verify(exactly = 1) {
            faktureringskomponentenClient.kansellerFakturaserie(
                FAKTURASERIE_REFERANSE,
                SAKSBEHANDLER_IDENT,
                listOf(FAKTURASERIE_REFERANSE_ÅRSAVREGNING),
                "Opphør av medlemskap"
            )
        }
        verify {
            behandlingsresultatService.lagre(
                match {
                    it.fakturaserieReferanse == NY_FAKTURASERIE_REFERANSE
                }
            )
        }
        verify(exactly = 1) { oppgaveService.ferdigstillOppgaveMedBehandlingID(BEHANDLING_ID_ÅRSAVREGNING) }
        verify(exactly = 1) { behandlingsresultatService.oppdaterBehandlingsresultattype(BEHANDLING_ID_ÅRSAVREGNING, Behandlingsresultattyper.FERDIGBEHANDLET) }
        verify(exactly = 1) { behandlingService.avsluttBehandling(BEHANDLING_ID_ÅRSAVREGNING) }
    }

    @Test
    fun `Kanseller betaling ved opphør uten aktive årsavregninger lukker ingen årsavregninger`() {
        val opprinneligBehandlingsresultat = Behandlingsresultat.forTest {
            id = OPPRINNELIG_BEHANDLING_ID
            fakturaserieReferanse = FAKTURASERIE_REFERANSE
            behandling {
                id = OPPRINNELIG_BEHANDLING_ID
            }
        }
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.OPPHØRT
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(2022, 1, 1)
                tom = LocalDate.of(2023, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    grunnlagInntekstperiode {
                        avgiftspliktigMndInntekt = Penger(5000.0)
                        type = Inntektskildetype.PENSJON_UFØRETRYGD_KILDESKATT
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                opprinneligBehandling = opprinneligBehandlingsresultat.behandling
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    betalingsvalg = Betalingstype.FAKTURA
                    medBruker()
                }
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        every { behandlingsresultatService.hentBehandlingsresultat(OPPRINNELIG_BEHANDLING_ID) } returns opprinneligBehandlingsresultat
        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)
        every {
            faktureringskomponentenClient.kansellerFakturaserie(
                FAKTURASERIE_REFERANSE,
                SAKSBEHANDLER_IDENT,
                emptyList(),
                "Opphør av medlemskap"
            )
        } returns NyFakturaserieResponseDto(NY_FAKTURASERIE_REFERANSE)


        opprettFakturaserie.utfør(prosessinstans)


        verify(exactly = 1) {
            faktureringskomponentenClient.kansellerFakturaserie(
                FAKTURASERIE_REFERANSE,
                SAKSBEHANDLER_IDENT,
                emptyList(),
                "Opphør av medlemskap"
            )
        }
        verify(exactly = 0) { oppgaveService.ferdigstillOppgaveMedBehandlingID(any()) }
        verify(exactly = 0) { behandlingService.avsluttBehandling(any<Long>()) }
    }

    @Test
    fun `Kanseller betaling ved opphør med arvet fakturaserieReferanse fra replisering`() {
        val opprinneligBehandlingsresultat = Behandlingsresultat.forTest {
            id = OPPRINNELIG_BEHANDLING_ID
            fakturaserieReferanse = FAKTURASERIE_REFERANSE
            behandling {
                id = OPPRINNELIG_BEHANDLING_ID
            }
        }
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.OPPHØRT
            fakturaserieReferanse = FAKTURASERIE_REFERANSE
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(2022, 1, 1)
                tom = LocalDate.of(2023, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    grunnlagInntekstperiode {
                        avgiftspliktigMndInntekt = Penger(5000.0)
                        type = Inntektskildetype.PENSJON_UFØRETRYGD_KILDESKATT
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                opprinneligBehandling = opprinneligBehandlingsresultat.behandling
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    betalingsvalg = Betalingstype.FAKTURA
                    medBruker()
                    behandling {
                        id = BEHANDLING_ID_ÅRSAVREGNING
                        type = Behandlingstyper.ÅRSAVREGNING
                    }
                }
            }
        }

        val behandlingsresultatÅrsavregning = Behandlingsresultat.forTest {
            id = BEHANDLING_ID_ÅRSAVREGNING
            fakturaserieReferanse = FAKTURASERIE_REFERANSE_ÅRSAVREGNING
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        every { behandlingsresultatService.hentBehandlingsresultat(OPPRINNELIG_BEHANDLING_ID) } returns opprinneligBehandlingsresultat
        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID_ÅRSAVREGNING) } returns behandlingsresultatÅrsavregning
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)
        every {
            faktureringskomponentenClient.kansellerFakturaserie(
                FAKTURASERIE_REFERANSE,
                SAKSBEHANDLER_IDENT,
                listOf(FAKTURASERIE_REFERANSE_ÅRSAVREGNING),
                "Opphør av medlemskap"
            )
        } returns NyFakturaserieResponseDto(NY_FAKTURASERIE_REFERANSE)


        opprettFakturaserie.utfør(prosessinstans)


        verify(exactly = 1) {
            faktureringskomponentenClient.kansellerFakturaserie(
                FAKTURASERIE_REFERANSE,
                SAKSBEHANDLER_IDENT,
                listOf(FAKTURASERIE_REFERANSE_ÅRSAVREGNING),
                "Opphør av medlemskap"
            )
        }
        verify {
            behandlingsresultatService.lagre(match { it.fakturaserieReferanse == NY_FAKTURASERIE_REFERANSE })
        }
        verify(exactly = 1) { oppgaveService.ferdigstillOppgaveMedBehandlingID(BEHANDLING_ID_ÅRSAVREGNING) }
        verify(exactly = 1) { behandlingsresultatService.oppdaterBehandlingsresultattype(BEHANDLING_ID_ÅRSAVREGNING, Behandlingsresultattyper.FERDIGBEHANDLET) }
        verify(exactly = 1) { behandlingService.avsluttBehandling(BEHANDLING_ID_ÅRSAVREGNING) }
    }

    @Test
    fun `Rekjøring av opphør hopper over kansellering når fakturaserieReferanse er ulik opprinnelig`() {
        val opprinneligBehandlingsresultat = Behandlingsresultat.forTest {
            id = OPPRINNELIG_BEHANDLING_ID
            fakturaserieReferanse = FAKTURASERIE_REFERANSE
            behandling {
                id = OPPRINNELIG_BEHANDLING_ID
            }
        }
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.OPPHØRT
            fakturaserieReferanse = NY_FAKTURASERIE_REFERANSE
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(2022, 1, 1)
                tom = LocalDate.of(2023, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    grunnlagInntekstperiode {
                        avgiftspliktigMndInntekt = Penger(5000.0)
                        type = Inntektskildetype.PENSJON_UFØRETRYGD_KILDESKATT
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                opprinneligBehandling = opprinneligBehandlingsresultat.behandling
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    betalingsvalg = Betalingstype.FAKTURA
                    medBruker()
                    behandling {
                        id = BEHANDLING_ID_ÅRSAVREGNING
                        type = Behandlingstyper.ÅRSAVREGNING
                    }
                }
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        every { behandlingsresultatService.hentBehandlingsresultat(OPPRINNELIG_BEHANDLING_ID) } returns opprinneligBehandlingsresultat
        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling


        opprettFakturaserie.utfør(prosessinstans)


        verify(exactly = 0) { faktureringskomponentenClient.kansellerFakturaserie(any(), any(), any(), any()) }
        verify(exactly = 0) { behandlingsresultatService.lagre(any()) }
        verify(exactly = 1) { oppgaveService.ferdigstillOppgaveMedBehandlingID(BEHANDLING_ID_ÅRSAVREGNING) }
        verify(exactly = 1) { behandlingsresultatService.oppdaterBehandlingsresultattype(BEHANDLING_ID_ÅRSAVREGNING, Behandlingsresultattyper.FERDIGBEHANDLET) }
        verify(exactly = 1) { behandlingService.avsluttBehandling(BEHANDLING_ID_ÅRSAVREGNING) }
    }

    @Test
    fun `Kanseller betaling når manglende innbetaling resulterer i fjerning av trygdeavgift`() {
        val opprinneligBehandlingsresultat = Behandlingsresultat.forTest {
            id = OPPRINNELIG_BEHANDLING_ID
            fakturaserieReferanse = FAKTURASERIE_REFERANSE
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(inneværendeÅr, 1, 1)
                tom = LocalDate.of(inneværendeÅr, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    periodeFra = LocalDate.of(inneværendeÅr, 1, 1)
                    periodeTil = LocalDate.of(inneværendeÅr, 5, 31)
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    grunnlagInntekstperiode {
                        arbeidsgiversavgiftBetalesTilSkatt = true
                        avgiftspliktigMndInntekt = Penger(5000.0)
                        type = Inntektskildetype.PENSJON_UFØRETRYGD_KILDESKATT
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
            behandling {
                id = OPPRINNELIG_BEHANDLING_ID
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    betalingsvalg = Betalingstype.FAKTURA
                    medBruker()
                }
            }
        }

        val sharedFagsak = opprinneligBehandlingsresultat.behandling!!.fagsak

        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(inneværendeÅr, 1, 1)
                tom = LocalDate.of(inneværendeÅr, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                opprinneligBehandling = opprinneligBehandlingsresultat.behandling
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.MANGLENDE_INNBETALING_TRYGDEAVGIFT
                status = Behandlingsstatus.AVSLUTTET
                fagsak = sharedFagsak
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingsresultatService.hentBehandlingsresultat(OPPRINNELIG_BEHANDLING_ID) } returns opprinneligBehandlingsresultat
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(opprinneligBehandlingsresultat) } returns true
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)


        opprettFakturaserie.utfør(prosessinstans)


        verify(exactly = 1) { faktureringskomponentenClient.lagFakturaserie(capture(slotFakturaserieDto), eq(SAKSBEHANDLER_IDENT)) }
        slotFakturaserieDto.captured.shouldNotBeNull()
        slotFakturaserieDto.captured.fakturaserieReferanse.shouldBe(FAKTURASERIE_REFERANSE)
        slotFakturaserieDto.captured.perioder.shouldBeEmpty()
    }

    @Test
    fun `Send tomme perioder til fakturering når ny vurdering resulterer i fjerning av trygdeavgift`() {
        val opprinneligBehandlingsresultat = Behandlingsresultat.forTest {
            id = OPPRINNELIG_BEHANDLING_ID
            fakturaserieReferanse = FAKTURASERIE_REFERANSE
            behandling {
                id = OPPRINNELIG_BEHANDLING_ID
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    medBruker()
                }
            }
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(inneværendeÅr, 1, 1)
                tom = LocalDate.of(inneværendeÅr, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    periodeFra = LocalDate.of(inneværendeÅr, 1, 1)
                    periodeTil = LocalDate.of(inneværendeÅr, 5, 31)
                    grunnlagInntekstperiode {
                        arbeidsgiversavgiftBetalesTilSkatt = true
                        avgiftspliktigMndInntekt = Penger(5000.0)
                        type = Inntektskildetype.PENSJON_UFØRETRYGD_KILDESKATT
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
        }

        val sharedFagsak = opprinneligBehandlingsresultat.behandling!!.fagsak


        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(2022, 1, 1)
                tom = LocalDate.of(2023, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    periodeFra = LocalDate.of(inneværendeÅr, 1, 1)
                    periodeTil = LocalDate.of(inneværendeÅr, 5, 31)
                    grunnlagInntekstperiode {
                        arbeidsgiversavgiftBetalesTilSkatt = true
                        avgiftspliktigMndInntekt = Penger(5000.0)
                        type = Inntektskildetype.PENSJON_UFØRETRYGD_KILDESKATT
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                opprinneligBehandling = opprinneligBehandlingsresultat.behandling
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.NY_VURDERING
                status = Behandlingsstatus.AVSLUTTET
                fagsak = sharedFagsak
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingsresultatService.hentBehandlingsresultat(OPPRINNELIG_BEHANDLING_ID) } returns opprinneligBehandlingsresultat
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(opprinneligBehandlingsresultat) } returns true
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)


        opprettFakturaserie.utfør(prosessinstans)


        verify(exactly = 1) { faktureringskomponentenClient.lagFakturaserie(capture(slotFakturaserieDto), eq(SAKSBEHANDLER_IDENT)) }
        slotFakturaserieDto.captured.shouldNotBeNull()
        slotFakturaserieDto.captured.fakturaserieReferanse.shouldBe(FAKTURASERIE_REFERANSE)
        slotFakturaserieDto.captured.perioder.shouldBeEmpty()
    }

    @Test
    fun `Ikke kanseller betaling når resultat er ny vurdering og trygdeavgift betales til NAV`() {
        val opprinneligBehandlingsresultat = Behandlingsresultat.forTest {
            id = OPPRINNELIG_BEHANDLING_ID
            fakturaserieReferanse = FAKTURASERIE_REFERANSE
            behandling {
                id = OPPRINNELIG_BEHANDLING_ID
                fagsak {
                    betalingsvalg = Betalingstype.FAKTURA
                    medBruker()
                }
            }
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(inneværendeÅr, 1, 1)
                tom = LocalDate.of(inneværendeÅr, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    periodeFra = LocalDate.of(inneværendeÅr, 1, 1)
                    periodeTil = LocalDate.of(inneværendeÅr, 5, 31)
                    grunnlagInntekstperiode {
                        arbeidsgiversavgiftBetalesTilSkatt = true
                        avgiftspliktigMndInntekt = Penger(5000.0)
                        type = Inntektskildetype.PENSJON_UFØRETRYGD_KILDESKATT
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
        }

        val sharedFagsak = opprinneligBehandlingsresultat.behandling!!.fagsak

        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(2022, 1, 1)
                tom = LocalDate.of(2023, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    periodeFra = LocalDate.of(2022, 1, 1)
                    periodeTil = LocalDate.of(2023, 5, 31)
                    grunnlagInntekstperiode {
                        arbeidsgiversavgiftBetalesTilSkatt = true
                        avgiftspliktigMndInntekt = Penger(5000.0)
                        type = Inntektskildetype.PENSJON_UFØRETRYGD_KILDESKATT
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                opprinneligBehandling = opprinneligBehandlingsresultat.behandling
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.NY_VURDERING
                status = Behandlingsstatus.AVSLUTTET
                fagsak = sharedFagsak
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { behandlingsresultatService.hentBehandlingsresultat(OPPRINNELIG_BEHANDLING_ID) } returns opprinneligBehandlingsresultat
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(opprinneligBehandlingsresultat) } returns true
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(behandlingsresultat) } returns true
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)


        opprettFakturaserie.utfør(prosessinstans)


        verify(exactly = 0) { faktureringskomponentenClient.kansellerFakturaserie(FAKTURASERIE_REFERANSE, SAKSBEHANDLER_IDENT, emptyList(), "Opphør av medlemskap") }
    }

    @Test
    fun `Opprett betalingsplan for ny vurdering`() {
        val opprinneligBehandlingsresultat = Behandlingsresultat.forTest {
            id = OPPRINNELIG_BEHANDLING_ID
            fakturaserieReferanse = FAKTURASERIE_REFERANSE
            behandling {
                id = OPPRINNELIG_BEHANDLING_ID
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    type = Sakstyper.FTRL
                    betalingsvalg = Betalingstype.FAKTURA
                    medBruker()
                }
            }
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(inneværendeÅr, 1, 1)
                tom = LocalDate.of(inneværendeÅr, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    periodeFra = LocalDate.of(inneværendeÅr, 1, 1)
                    periodeTil = LocalDate.of(inneværendeÅr, 5, 31)
                    grunnlagInntekstperiode {
                        arbeidsgiversavgiftBetalesTilSkatt = true
                        avgiftspliktigMndInntekt = Penger(5000.0)
                        type = Inntektskildetype.PENSJON_UFØRETRYGD_KILDESKATT
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
        }

        val sharedFagsak = opprinneligBehandlingsresultat.behandling!!.fagsak

        // Legg til en annen behandling på samme fagsak
        Behandling.forTest {
            id = 0L
            registrertDato = Instant.EPOCH
            fagsak = sharedFagsak
        }

        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(2022, 1, 1)
                tom = LocalDate.of(2023, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    periodeFra = LocalDate.of(2022, 1, 1)
                    periodeTil = LocalDate.of(2023, 5, 31)
                    grunnlagInntekstperiode {
                        arbeidsgiversavgiftBetalesTilSkatt = true
                        avgiftspliktigMndInntekt = Penger(5000.0)
                        type = Inntektskildetype.PENSJON_UFØRETRYGD_KILDESKATT
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                opprinneligBehandling = opprinneligBehandlingsresultat.behandling
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.NY_VURDERING
                status = Behandlingsstatus.AVSLUTTET
                fagsak = sharedFagsak
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingsresultatService.hentBehandlingsresultat(OPPRINNELIG_BEHANDLING_ID) } returns opprinneligBehandlingsresultat
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(behandlingsresultat) } returns true
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)


        opprettFakturaserie.utfør(prosessinstans)


        verify(exactly = 1) { faktureringskomponentenClient.lagFakturaserie(capture(slotFakturaserieDto), eq(SAKSBEHANDLER_IDENT)) }
        slotFakturaserieDto.captured.shouldNotBeNull()
        slotFakturaserieDto.captured.fakturaserieReferanse.shouldBe(FAKTURASERIE_REFERANSE)
        slotFakturaserieDto.captured.perioder.apply {
            shouldHaveSize(1)
            forAll { periode ->
                periode.startDato shouldBe LocalDate.of(2022, 1, 1)
                periode.sluttDato shouldBe LocalDate.of(2023, 5, 31)
                periode.enhetsprisPerManed shouldBe BigDecimal.valueOf(5000)
                periode.beskrivelse shouldBe "Inntekt: 5000.0, Dekning: Helsedel, Sats: 3.5 %"
            }
        }
    }

    @Test
    fun `Opprett betalingsplan kun for trygdeavgiftsperioder med avgift større enn 0`() {
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(2022, 1, 1)
                tom = LocalDate.of(2023, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    periodeFra = LocalDate.of(2023, 1, 1)
                    periodeTil = LocalDate.of(2023, 5, 31)
                }
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(0.0)
                    trygdesats = BigDecimal(0)
                    periodeFra = LocalDate.of(2023, 6, 1)
                    periodeTil = LocalDate.of(2023, 12, 31)
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    type = Sakstyper.FTRL
                    betalingsvalg = Betalingstype.FAKTURA
                    medBruker()
                }
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        behandlingsresultat.trygdeavgiftsperioder.size.shouldBe(2)

        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(behandlingsresultat) } returns true
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)


        opprettFakturaserie.utfør(prosessinstans)


        verify(exactly = 1) { faktureringskomponentenClient.lagFakturaserie(capture(slotFakturaserieDto), eq(SAKSBEHANDLER_IDENT)) }
        slotFakturaserieDto.captured.shouldNotBeNull()
        slotFakturaserieDto.captured.perioder.size.shouldBe(1)
    }

    @Test
    fun `Ikke opprett betalingsplan når behandling ikke har trygdeavgiftsperioder med avgift`() {
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(2022, 1, 1)
                tom = LocalDate.of(2023, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(0.0)
                    trygdesats = BigDecimal(0)
                    periodeFra = LocalDate.of(2023, 6, 1)
                    periodeTil = LocalDate.of(2023, 12, 31)
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    type = Sakstyper.FTRL
                    betalingsvalg = Betalingstype.FAKTURA
                    medBruker()
                }
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        behandlingsresultat.trygdeavgiftsperioder.size.shouldBe(1)

        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling


        opprettFakturaserie.utfør(prosessinstans)


        verify(exactly = 0) { faktureringskomponentenClient.lagFakturaserie(any(), eq(SAKSBEHANDLER_IDENT)) }
    }

    @Test
    fun `Ikke opprett betalingsplan når trygdeavgift betales til skatt`() {
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(2022, 1, 1)
                tom = LocalDate.of(2023, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    periodeFra = LocalDate.of(2023, 6, 1)
                    periodeTil = LocalDate.of(2023, 12, 31)
                    grunnlagInntekstperiode {
                        arbeidsgiversavgiftBetalesTilSkatt = true
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = SKATTEPLIKTTYPE
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    betalingsvalg = Betalingstype.FAKTURA
                    medBruker()

                }
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling


        opprettFakturaserie.utfør(prosessinstans)


        verify(exactly = 0) { faktureringskomponentenClient.lagFakturaserie(any(), eq(SAKSBEHANDLER_IDENT)) }
    }

    @Test
    fun `Opprett betalingsplan med organisasjon-fullmektig sender fullmektig`() {
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(2022, 1, 1)
                tom = LocalDate.of(2023, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    periodeFra = LocalDate.of(2023, 6, 1)
                    periodeTil = LocalDate.of(2023, 12, 31)
                    grunnlagInntekstperiode {
                        arbeidsgiversavgiftBetalesTilSkatt = true
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = SKATTEPLIKTTYPE
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    type = Sakstyper.FTRL
                    betalingsvalg = Betalingstype.FAKTURA
                    aktører(
                        setOf(
                            Aktoer().apply {
                                orgnr = FULLMEKTIG_IDENT
                                rolle = Aktoersroller.FULLMEKTIG
                                setFullmaktstype(Fullmaktstype.FULLMEKTIG_TRYGDEAVGIFT)
                            },
                            Aktoer().apply {
                                aktørId = BRUKER_AKTØR_ID
                                rolle = Aktoersroller.BRUKER
                            })
                    )
                }
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(behandlingsresultat) } returns true
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)


        opprettFakturaserie.utfør(prosessinstans)


        verify(exactly = 1) { faktureringskomponentenClient.lagFakturaserie(capture(slotFakturaserieDto), eq(SAKSBEHANDLER_IDENT)) }
        slotFakturaserieDto.captured.shouldNotBeNull()
        slotFakturaserieDto.captured.fullmektig?.organisasjonsnummer.shouldBe(FULLMEKTIG_IDENT)
        slotFakturaserieDto.captured.fullmektig?.fodselsnummer.shouldBeNull()
    }

    @Test
    fun `Opprett betalingsplan med person-fullmektig sender fullmektig`() {
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(2022, 1, 1)
                tom = LocalDate.of(2023, 5, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    periodeFra = LocalDate.of(2023, 6, 1)
                    periodeTil = LocalDate.of(2023, 12, 31)
                    grunnlagInntekstperiode {
                        arbeidsgiversavgiftBetalesTilSkatt = true
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = SKATTEPLIKTTYPE
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    type = Sakstyper.FTRL
                    betalingsvalg = Betalingstype.FAKTURA
                    aktører(
                        setOf(
                            Aktoer().apply {
                                personIdent = FULLMEKTIG_IDENT
                                rolle = Aktoersroller.FULLMEKTIG
                                setFullmaktstype(Fullmaktstype.FULLMEKTIG_TRYGDEAVGIFT)
                            },
                            Aktoer().apply {
                                aktørId = BRUKER_AKTØR_ID
                                rolle = Aktoersroller.BRUKER
                            })
                    )
                }
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(behandlingsresultat) } returns true
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)


        opprettFakturaserie.utfør(prosessinstans)


        verify(exactly = 1) { faktureringskomponentenClient.lagFakturaserie(capture(slotFakturaserieDto), eq(SAKSBEHANDLER_IDENT)) }
        slotFakturaserieDto.captured.shouldNotBeNull()
        slotFakturaserieDto.captured.fullmektig?.fodselsnummer.shouldBe(FULLMEKTIG_IDENT)
        slotFakturaserieDto.captured.fullmektig?.organisasjonsnummer.shouldBeNull()
    }

    @Test
    fun `Opprett betalingsplan for pensjonister som ønsker faktura - BETALINGSVALG er FAKTURA`() {
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
            helseutgiftDekkesPeriode {
                fomDato = LocalDate.of(2023, 1, 1)
                tomDato = LocalDate.of(2023, 5, 1)
                bostedLandkode = Land_iso2.DK
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    grunnlagInntekstperiode {
                        avgiftspliktigMndInntekt = Penger(5000.0)
                        type = Inntektskildetype.PENSJON
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                tema = Behandlingstema.PENSJONIST
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    betalingsvalg = Betalingstype.FAKTURA
                    tema = Sakstemaer.TRYGDEAVGIFT
                    type = Sakstyper.EU_EOS
                    medBruker()
                }
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(behandlingsresultat) } returns true
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)

        opprettFakturaserie.utfør(prosessinstans)

        verify(exactly = 1) { faktureringskomponentenClient.lagFakturaserie(capture(slotFakturaserieDto), eq(SAKSBEHANDLER_IDENT)) }
        slotFakturaserieDto.captured.shouldNotBeNull()
        slotFakturaserieDto.captured.perioder.apply {
            shouldHaveSize(1)
            forAll { periode ->
                periode.startDato shouldBe LocalDate.of(2023, 1, 1)
                periode.sluttDato shouldBe LocalDate.of(2023, 12, 31)
                periode.enhetsprisPerManed shouldBe BigDecimal.valueOf(5000)
                periode.beskrivelse shouldBe "Inntekt: 5000.0, Sats: 3.5 %"
            }
        }
    }

    @Test
    fun `Ikke opprett betalingsplan for pensjonister - BETALINGSVALG er TREKK`() {
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
            helseutgiftDekkesPeriode {
                fomDato = LocalDate.of(2023, 1, 1)
                tomDato = LocalDate.of(2023, 5, 1)
                bostedLandkode = Land_iso2.DK
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    grunnlagInntekstperiode {
                        avgiftspliktigMndInntekt = Penger(5000.0)
                        type = Inntektskildetype.PENSJON
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                tema = Behandlingstema.PENSJONIST
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    type = Sakstyper.EU_EOS
                    tema = Sakstemaer.TRYGDEAVGIFT
                    betalingsvalg = Betalingstype.TREKK
                    medBruker()
                }
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(behandlingsresultat) } returns true
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)


        opprettFakturaserie.utfør(prosessinstans)


        verify { faktureringskomponentenClient wasNot Called }
    }

    @Test
    fun `Ny vurdering som setter medlemskapsperioder til kun foregående år skal sende tomme perioder til faktureringskomponent ved tidligere fakturering`() {
        val opprinneligBehandlingsresultat = Behandlingsresultat.forTest {
            id = OPPRINNELIG_BEHANDLING_ID
            fakturaserieReferanse = FAKTURASERIE_REFERANSE
            behandling {
                id = OPPRINNELIG_BEHANDLING_ID
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    type = Sakstyper.FTRL
                    betalingsvalg = Betalingstype.FAKTURA
                    medBruker()
                }
            }
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(foregåendeÅr, 1, 1)
                tom = LocalDate.of(inneværendeÅr, 12, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    periodeFra = LocalDate.of(foregåendeÅr, 1, 1)
                    periodeTil = LocalDate.of(inneværendeÅr, 12, 31)
                    grunnlagInntekstperiode {
                        arbeidsgiversavgiftBetalesTilSkatt = true
                        avgiftspliktigMndInntekt = Penger(5000.0)
                        type = Inntektskildetype.PENSJON_UFØRETRYGD_KILDESKATT
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
        }

        val sharedFagsak = opprinneligBehandlingsresultat.behandling!!.fagsak

        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(foregåendeÅr, 1, 1)
                tom = LocalDate.of(foregåendeÅr, 12, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                opprinneligBehandling = opprinneligBehandlingsresultat.behandling
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.NY_VURDERING
                status = Behandlingsstatus.AVSLUTTET
                fagsak = sharedFagsak
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingsresultatService.hentBehandlingsresultat(OPPRINNELIG_BEHANDLING_ID) } returns opprinneligBehandlingsresultat
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(opprinneligBehandlingsresultat) } returns true
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)
        every { faktureringskomponentenClient.lagFakturaserie(any(), SAKSBEHANDLER_IDENT) } returns
            NyFakturaserieResponseDto(FAKTURASERIE_REFERANSE)


        opprettFakturaserie.utfør(prosessinstans)


        verify(exactly = 1) { faktureringskomponentenClient.lagFakturaserie(capture(slotFakturaserieDto), eq(SAKSBEHANDLER_IDENT)) }
        verify {
            behandlingsresultatService.lagre(
                match {
                    it.fakturaserieReferanse == FAKTURASERIE_REFERANSE
                }
            )
        }

        slotFakturaserieDto.captured.shouldNotBeNull().run {
            referanseBruker.shouldContain("Vedtak om medlemskap datert ")
            fakturaserieReferanse.shouldBe(FAKTURASERIE_REFERANSE)
            perioder.shouldBeEmpty()
        }
    }

    @Test
    fun `Ny vurdering og førstegangsbehandling på kun foregående år skal ikke opprette fakturering `() {
        val opprinneligBehandlingsresultat = Behandlingsresultat.forTest {
            id = OPPRINNELIG_BEHANDLING_ID
            fakturaserieReferanse = FAKTURASERIE_REFERANSE
            behandling {
                id = OPPRINNELIG_BEHANDLING_ID
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.FØRSTEGANG
                status = Behandlingsstatus.AVSLUTTET
                fagsak {
                    type = Sakstyper.FTRL
                    betalingsvalg = Betalingstype.FAKTURA
                    medBruker()
                }
            }
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(foregåendeÅr, 1, 1)
                tom = LocalDate.of(foregåendeÅr, 12, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    periodeFra = LocalDate.of(foregåendeÅr, 1, 1)
                    periodeTil = LocalDate.of(foregåendeÅr, 12, 31)
                    grunnlagInntekstperiode {
                        arbeidsgiversavgiftBetalesTilSkatt = true
                        avgiftspliktigMndInntekt = Penger(5000.0)
                        type = Inntektskildetype.PENSJON_UFØRETRYGD_KILDESKATT
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
        }

        val sharedFagsak = opprinneligBehandlingsresultat.behandling!!.fagsak

        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            medlemskapsperiode {
                trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_ANDRE_LEDD_HELSE_PENSJON_SYKE_FORELDREPENGER
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(foregåendeÅr, 1, 1)
                tom = LocalDate.of(foregåendeÅr, 10, 31)
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now().minus(3, ChronoUnit.DAYS)
            }
            behandling {
                id = BEHANDLING_ID
                opprinneligBehandling = opprinneligBehandlingsresultat.behandling
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.NY_VURDERING
                status = Behandlingsstatus.AVSLUTTET
                fagsak = sharedFagsak
            }
        }

        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, "S123456")
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }

        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingsresultatService.hentBehandlingsresultat(OPPRINNELIG_BEHANDLING_ID) } returns opprinneligBehandlingsresultat
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(opprinneligBehandlingsresultat) } returns false
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.behandling
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)


        opprettFakturaserie.utfør(prosessinstans)


        verify { faktureringskomponentenClient wasNot Called }
    }

    @Test
    fun `Ny fakturaserie erstatter serien fra eldre vedtak når nyere vedtak for ikke-yrkesaktiv ikke har serie`() {
        val fagsak = lagEøsFagsak()
        val referanseFraEldreVedtak = "referanse-utsendt-arbeidstaker"
        lagTidligereVedtak(10L, fagsak, UTSENDT_ARBEIDSTAKER, vedtaksdato = dagerSiden(400), fakturaserieReferanse = referanseFraEldreVedtak)
        lagTidligereVedtak(11L, fagsak, IKKE_YRKESAKTIV, vedtaksdato = dagerSiden(30), fakturaserieReferanse = null)

        forespørselNyFakturaserie(fagsak).referanseTilSerienSomErstattes shouldBe referanseFraEldreVedtak
    }

    @Test
    fun `Ny fakturaserie erstatter serien fra eldre vedtak når nyere avslag for ikke-yrkesaktiv ikke har serie`() {
        val fagsak = lagEøsFagsak()
        val referanseFraEldreVedtak = "referanse-utsendt-arbeidstaker"
        lagTidligereVedtak(10L, fagsak, UTSENDT_ARBEIDSTAKER, vedtaksdato = dagerSiden(400), fakturaserieReferanse = referanseFraEldreVedtak)
        lagTidligereVedtak(11L, fagsak, IKKE_YRKESAKTIV, vedtaksdato = dagerSiden(30), fakturaserieReferanse = null, resultattype = AVSLAG_SØKNAD)

        forespørselNyFakturaserie(fagsak).referanseTilSerienSomErstattes shouldBe referanseFraEldreVedtak
    }

    @Test
    fun `Ny fakturaserie erstatter serien til et nyere vedtak for ikke-yrkesaktiv når den finnes`() {
        val fagsak = lagEøsFagsak()
        val referanseFraIkkeYrkesaktivtVedtak = "referanse-ikke-yrkesaktiv"
        lagTidligereVedtak(10L, fagsak, UTSENDT_ARBEIDSTAKER, vedtaksdato = dagerSiden(400), fakturaserieReferanse = "referanse-utsendt-arbeidstaker")
        lagTidligereVedtak(11L, fagsak, IKKE_YRKESAKTIV, vedtaksdato = dagerSiden(30), fakturaserieReferanse = referanseFraIkkeYrkesaktivtVedtak)

        forespørselNyFakturaserie(fagsak).referanseTilSerienSomErstattes shouldBe referanseFraIkkeYrkesaktivtVedtak
    }

    @Test
    fun `Opprett fakturaserie uten dekning i beskrivelsen for yrkesaktiv i avtaleland`() {
        val behandlingsresultat = lagAvtalelandBehandlingsresultat(lagAvtalelandFagsak(), Behandlingstema.YRKESAKTIV, medTrygdeavgift = true)
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(behandlingsresultat) } returns true

        opprettFakturaserie.utfør(lagAvtalelandProsessinstans(behandlingsresultat))

        verify(exactly = 1) { faktureringskomponentenClient.lagFakturaserie(capture(slotFakturaserieDto), eq(SAKSBEHANDLER_IDENT)) }
        slotFakturaserieDto.captured.run {
            referanseBruker shouldContain "Vedtak om medlemskap datert "
            referanseTilSerienSomErstattes.shouldBeNull()
            intervall shouldBe FaktureringIntervall.KVARTAL
            perioder.single().beskrivelse shouldBe "Inntekt: 5000.0, Sats: 3.5 %"
        }
    }

    @Test
    fun `Ikke opprett fakturaserie for yrkesaktiv i avtaleland uten trygdeavgift og uten tidligere fakturaserie`() {
        val behandlingsresultat = lagAvtalelandBehandlingsresultat(lagAvtalelandFagsak(), Behandlingstema.YRKESAKTIV, medTrygdeavgift = false)

        opprettFakturaserie.utfør(lagAvtalelandProsessinstans(behandlingsresultat))

        verify { faktureringskomponentenClient wasNot Called }
    }

    @Test
    fun `Send tomme perioder til fakturering når ny vurdering for yrkesaktiv i avtaleland fjerner trygdeavgift med tidligere fakturaserie`() {
        val fagsak = lagAvtalelandFagsak()
        val opprinneligBehandlingsresultat = lagAvtalelandBehandlingsresultat(
            fagsak,
            Behandlingstema.YRKESAKTIV,
            medTrygdeavgift = true,
            behandlingId = OPPRINNELIG_BEHANDLING_ID,
            behandlingsstatus = Behandlingsstatus.AVSLUTTET,
            fakturaserieReferanse = FAKTURASERIE_REFERANSE
        )
        val behandlingsresultat = lagAvtalelandBehandlingsresultat(
            fagsak,
            Behandlingstema.YRKESAKTIV,
            medTrygdeavgift = false,
            opprinneligBehandling = opprinneligBehandlingsresultat.hentBehandling()
        )
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(opprinneligBehandlingsresultat) } returns true

        opprettFakturaserie.utfør(lagAvtalelandProsessinstans(behandlingsresultat))

        verify(exactly = 1) { faktureringskomponentenClient.lagFakturaserie(capture(slotFakturaserieDto), eq(SAKSBEHANDLER_IDENT)) }
        slotFakturaserieDto.captured.run {
            referanseTilSerienSomErstattes shouldBe FAKTURASERIE_REFERANSE
            perioder.shouldBeEmpty()
        }
    }

    @Test
    fun `Ikke send tomme perioder når ny vurdering for yrkesaktiv i avtaleland fjerner trygdeavgift uten tidligere fakturaserie`() {
        val fagsak = lagAvtalelandFagsak()
        val opprinneligBehandlingsresultat = lagAvtalelandBehandlingsresultat(
            fagsak,
            Behandlingstema.YRKESAKTIV,
            medTrygdeavgift = true,
            behandlingId = OPPRINNELIG_BEHANDLING_ID,
            behandlingsstatus = Behandlingsstatus.AVSLUTTET
        )
        val behandlingsresultat = lagAvtalelandBehandlingsresultat(
            fagsak,
            Behandlingstema.YRKESAKTIV,
            medTrygdeavgift = false,
            opprinneligBehandling = opprinneligBehandlingsresultat.hentBehandling()
        )
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(opprinneligBehandlingsresultat) } returns true

        opprettFakturaserie.utfør(lagAvtalelandProsessinstans(behandlingsresultat))

        verify { faktureringskomponentenClient wasNot Called }
    }

    @Test
    fun `Ikke send tomme perioder når ny vurdering for yrkesaktiv i avtaleland har trygdeavgift som ikke faktureres uten tidligere fakturaserie`() {
        val fagsak = lagAvtalelandFagsak()
        val opprinneligBehandlingsresultat = lagAvtalelandBehandlingsresultat(
            fagsak,
            Behandlingstema.YRKESAKTIV,
            medTrygdeavgift = true,
            behandlingId = OPPRINNELIG_BEHANDLING_ID,
            behandlingsstatus = Behandlingsstatus.AVSLUTTET
        )
        val behandlingsresultat = lagAvtalelandBehandlingsresultat(
            fagsak,
            Behandlingstema.YRKESAKTIV,
            medTrygdeavgift = true,
            opprinneligBehandling = opprinneligBehandlingsresultat.hentBehandling()
        )
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(opprinneligBehandlingsresultat) } returns true
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(behandlingsresultat) } returns false

        opprettFakturaserie.utfør(lagAvtalelandProsessinstans(behandlingsresultat))

        verify { faktureringskomponentenClient wasNot Called }
    }

    @Test
    fun `Ikke opprett fakturaserie for yrkesaktiv i avtaleland når forskuddsfakturering er av`() {
        unleash.enableAllExcept(ToggleName.MELOSYS_AVTALELAND_FORSKUDDSFAKTURERING)
        val behandlingsresultat = lagAvtalelandBehandlingsresultat(lagAvtalelandFagsak(), Behandlingstema.YRKESAKTIV, medTrygdeavgift = true)
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(behandlingsresultat) } returns true

        opprettFakturaserie.utfør(lagAvtalelandProsessinstans(behandlingsresultat))

        verify { faktureringskomponentenClient wasNot Called }
    }

    @Test
    fun `Ikke opprett fakturaserie i avtaleland når behandlingstema ikke er yrkesaktiv`() {
        val behandlingsresultat = lagAvtalelandBehandlingsresultat(
            lagAvtalelandFagsak(),
            Behandlingstema.ANMODNING_OM_UNNTAK_HOVEDREGEL,
            medTrygdeavgift = true
        )
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(behandlingsresultat) } returns true

        opprettFakturaserie.utfør(lagAvtalelandProsessinstans(behandlingsresultat))

        verify { faktureringskomponentenClient wasNot Called }
    }

    private fun lagAvtalelandFagsak() = Fagsak.forTest {
        type = Sakstyper.TRYGDEAVTALE
        tema = Sakstemaer.MEDLEMSKAP_LOVVALG
        medBruker()
    }

    @Test
    fun `Send tomme perioder til fakturering når ny vurdering i EØS fjerner all trygdeavgift med tidligere fakturaserie`() {
        val fagsak = lagEøsFagsak()
        val opprinneligBehandlingsresultat = lagEøsUnntakBehandlingsresultat(
            fagsak,
            innvilget = true,
            behandlingId = OPPRINNELIG_BEHANDLING_ID,
            behandlingsstatus = Behandlingsstatus.AVSLUTTET,
            fakturaserieReferanse = FAKTURASERIE_REFERANSE
        )
        val behandlingsresultat = lagEøsUnntakBehandlingsresultat(
            fagsak,
            innvilget = false,
            opprinneligBehandling = opprinneligBehandlingsresultat.hentBehandling()
        )
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(opprinneligBehandlingsresultat) } returns true

        opprettFakturaserie.utfør(lagEøsProsessinstans(behandlingsresultat))

        verify(exactly = 1) { faktureringskomponentenClient.lagFakturaserie(capture(slotFakturaserieDto), eq(SAKSBEHANDLER_IDENT)) }
        slotFakturaserieDto.captured.run {
            referanseTilSerienSomErstattes shouldBe FAKTURASERIE_REFERANSE
            perioder.shouldBeEmpty()
        }
    }

    @Test
    fun `Ikke send tomme perioder når ny vurdering i EØS fjerner all trygdeavgift uten tidligere fakturaserie`() {
        val fagsak = lagEøsFagsak()
        val opprinneligBehandlingsresultat = lagEøsUnntakBehandlingsresultat(
            fagsak,
            innvilget = true,
            behandlingId = OPPRINNELIG_BEHANDLING_ID,
            behandlingsstatus = Behandlingsstatus.AVSLUTTET
        )
        val behandlingsresultat = lagEøsUnntakBehandlingsresultat(
            fagsak,
            innvilget = false,
            opprinneligBehandling = opprinneligBehandlingsresultat.hentBehandling()
        )
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(opprinneligBehandlingsresultat) } returns true

        opprettFakturaserie.utfør(lagEøsProsessinstans(behandlingsresultat))

        verify { faktureringskomponentenClient wasNot Called }
    }

    // Anmodning om unntak (art. 16.1), der innvilgelse har trygdeavgift og avslag ikke har det
    private fun lagEøsUnntakBehandlingsresultat(
        fagsak: Fagsak,
        innvilget: Boolean,
        behandlingId: Long = BEHANDLING_ID,
        behandlingsstatus: Behandlingsstatus = Behandlingsstatus.IVERKSETTER_VEDTAK,
        fakturaserieReferanse: String? = null,
        opprinneligBehandling: Behandling? = null
    ): Behandlingsresultat {
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = behandlingId
            type = Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
            this.fakturaserieReferanse = fakturaserieReferanse
            lovvalgsperiode {
                lovvalgsland = Land_iso2.NO
                dekning = Trygdedekninger.FULL_DEKNING_EOSFO
                innvilgelsesresultat = if (innvilget) InnvilgelsesResultat.INNVILGET else InnvilgelsesResultat.AVSLAATT
                medlemskapstype = Medlemskapstyper.PLIKTIG
                fom = LocalDate.of(inneværendeÅr, 1, 1)
                tom = LocalDate.of(inneværendeÅr, 12, 31)
                bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART16_1
                if (innvilget) {
                    trygdeavgiftsperiode {
                        periodeFra = LocalDate.of(inneværendeÅr, 1, 1)
                        periodeTil = LocalDate.of(inneværendeÅr, 12, 31)
                        trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                        trygdesats = BigDecimal(7.6)
                        grunnlagInntekstperiode {
                            avgiftspliktigMndInntekt = Penger(5000.0)
                        }
                        grunnlagSkatteforholdTilNorge {
                            skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                        }
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now()
            }
            behandling {
                id = behandlingId
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = if (opprinneligBehandling == null) Behandlingstyper.FØRSTEGANG else Behandlingstyper.NY_VURDERING
                status = behandlingsstatus
                this.opprinneligBehandling = opprinneligBehandling
                this.fagsak = fagsak
            }
        }
        every { behandlingsresultatService.hentBehandlingsresultat(behandlingId) } returns behandlingsresultat
        every { behandlingService.hentBehandling(behandlingId) } returns behandlingsresultat.hentBehandling()
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)
        return behandlingsresultat
    }

    private fun lagEøsProsessinstans(behandlingsresultat: Behandlingsresultat) = Prosessinstans.forTest {
        type = ProsessType.IVERKSETT_VEDTAK_EOS
        medData(ProsessDataKey.SAKSBEHANDLER, SAKSBEHANDLER_IDENT)
        medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
        medBehandling(behandlingsresultat.hentBehandling())
    }

    private fun lagAvtalelandBehandlingsresultat(
        fagsak: Fagsak,
        behandlingstema: Behandlingstema,
        medTrygdeavgift: Boolean,
        behandlingId: Long = BEHANDLING_ID,
        behandlingsstatus: Behandlingsstatus = Behandlingsstatus.IVERKSETTER_VEDTAK,
        fakturaserieReferanse: String? = null,
        opprinneligBehandling: Behandling? = null
    ): Behandlingsresultat {
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = behandlingId
            type = Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
            this.fakturaserieReferanse = fakturaserieReferanse
            lovvalgsperiode {
                lovvalgsland = Land_iso2.NO
                dekning = Trygdedekninger.FULL_DEKNING_FTRL
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.PLIKTIG
                fom = LocalDate.of(inneværendeÅr, 1, 1)
                tom = LocalDate.of(inneværendeÅr, 12, 31)
                bestemmelse = Lovvalgsbestemmelser_trygdeavtale_us.USA_ART5_1
                if (medTrygdeavgift) {
                    trygdeavgiftsperiode {
                        periodeFra = LocalDate.of(inneværendeÅr, 1, 1)
                        periodeTil = LocalDate.of(inneværendeÅr, 12, 31)
                        trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                        trygdesats = BigDecimal(3.5)
                        grunnlagInntekstperiode {
                            avgiftspliktigMndInntekt = Penger(5000.0)
                        }
                        grunnlagSkatteforholdTilNorge {
                            skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                        }
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                vedtaksdato = Instant.now()
            }
            behandling {
                id = behandlingId
                tema = behandlingstema
                type = if (opprinneligBehandling == null) Behandlingstyper.FØRSTEGANG else Behandlingstyper.NY_VURDERING
                status = behandlingsstatus
                this.opprinneligBehandling = opprinneligBehandling
                this.fagsak = fagsak
            }
        }
        every { behandlingsresultatService.hentBehandlingsresultat(behandlingId) } returns behandlingsresultat
        every { behandlingService.hentBehandling(behandlingId) } returns behandlingsresultat.hentBehandling()
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)
        return behandlingsresultat
    }

    // Vedtak i avtaleland setter ikke betalingsintervall i prosessdataene
    private fun lagAvtalelandProsessinstans(behandlingsresultat: Behandlingsresultat) = Prosessinstans.forTest {
        type = ProsessType.IVERKSETT_VEDTAK_TRYGDEAVTALE
        medData(ProsessDataKey.SAKSBEHANDLER, SAKSBEHANDLER_IDENT)
        medBehandling(behandlingsresultat.hentBehandling())
    }

    // Feltnavnet i FakturaserieDto sier ikke at referansen gjelder serien som erstattes
    private val FakturaserieDto.referanseTilSerienSomErstattes: String? get() = fakturaserieReferanse

    private fun dagerSiden(dager: Long): Instant = Instant.now().minus(dager, ChronoUnit.DAYS)

    private fun lagEøsFagsak() = Fagsak.forTest {
        type = Sakstyper.EU_EOS
        tema = Sakstemaer.MEDLEMSKAP_LOVVALG
        betalingsvalg = Betalingstype.FAKTURA
        medBruker()
    }

    private fun lagTidligereVedtak(
        behandlingId: Long,
        fagsak: Fagsak,
        behandlingstema: Behandlingstema,
        vedtaksdato: Instant,
        fakturaserieReferanse: String?,
        resultattype: Behandlingsresultattyper = Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
    ) {
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = behandlingId
            type = resultattype
            this.fakturaserieReferanse = fakturaserieReferanse
            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                this.vedtaksdato = vedtaksdato
            }
            behandling {
                id = behandlingId
                tema = behandlingstema
                status = Behandlingsstatus.AVSLUTTET
                this.fagsak = fagsak
            }
        }
        every { behandlingsresultatService.hentBehandlingsresultat(behandlingId) } returns behandlingsresultat
    }

    private fun forespørselNyFakturaserie(fagsak: Fagsak): FakturaserieDto {
        val behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            type = Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
            lovvalgsperiode {
                dekning = Trygdedekninger.FULL_DEKNING_EOSFO
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                medlemskapstype = Medlemskapstyper.FRIVILLIG
                fom = LocalDate.of(inneværendeÅr, 1, 1)
                tom = LocalDate.of(inneværendeÅr, 12, 31)
                bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3E
                trygdeavgiftsperiode {
                    trygdeavgiftsbeløpMd = BigDecimal(5000.0)
                    trygdesats = BigDecimal(3.5)
                    grunnlagInntekstperiode {
                        avgiftspliktigMndInntekt = Penger(5000.0)
                    }
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
            vedtakMetadata {
                vedtakstype = Vedtakstyper.ENDRINGSVEDTAK
                vedtaksdato = Instant.now()
            }
            behandling {
                id = BEHANDLING_ID
                tema = Behandlingstema.UTSENDT_ARBEIDSTAKER
                type = Behandlingstyper.NY_VURDERING
                status = Behandlingsstatus.IVERKSETTER_VEDTAK
                this.fagsak = fagsak
            }
        }
        val prosessinstans = Prosessinstans.forTest {
            medData(ProsessDataKey.SAKSBEHANDLER, SAKSBEHANDLER_IDENT)
            medData(ProsessDataKey.BETALINGSINTERVALL, FaktureringIntervall.KVARTAL)
            medBehandling(behandlingsresultat.hentBehandling())
        }
        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingService.hentBehandling(BEHANDLING_ID) } returns behandlingsresultat.hentBehandling()
        every { trygdeavgiftService.harFakturerbarTrygdeavgift(behandlingsresultat) } returns true
        every { pdlService.finnFolkeregisterident(BRUKER_AKTØR_ID) } returns Optional.of(BRUKER_AKTØRID)

        opprettFakturaserie.utfør(prosessinstans)

        verify(exactly = 1) { faktureringskomponentenClient.lagFakturaserie(capture(slotFakturaserieDto), eq(SAKSBEHANDLER_IDENT)) }
        return slotFakturaserieDto.captured
    }

    companion object {
        const val SAKSBEHANDLER_IDENT = "S123456"
        const val BEHANDLING_ID = 1L
        const val BEHANDLING_ID_ÅRSAVREGNING = 500L
        const val FAKTURASERIE_REFERANSE_ÅRSAVREGNING = "FADKF4536M"
        const val OPPRINNELIG_BEHANDLING_ID = 2L
        const val BRUKER_AKTØRID = "12345678911"
        const val FULLMEKTIG_IDENT = "123456789"
        const val FAKTURASERIE_REFERANSE = "1234"
        const val NY_FAKTURASERIE_REFERANSE = "56789"
    }
}
