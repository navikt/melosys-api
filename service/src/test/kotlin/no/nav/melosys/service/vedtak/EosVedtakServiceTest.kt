package no.nav.melosys.service.vedtak

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.impl.annotations.RelaxedMockK
import io.mockk.junit5.MockKExtension
import io.mockk.verify
import io.mockk.verifyOrder
import no.nav.melosys.domain.*
import no.nav.melosys.domain.anmodningsperiodeForTest
import no.nav.melosys.domain.eessi.BucType
import no.nav.melosys.domain.eessi.Institusjon
import no.nav.melosys.domain.kodeverk.*
import no.nav.melosys.domain.kodeverk.LovvalgBestemmelse
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsresultattyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsstatus
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstema
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstyper
import no.nav.melosys.domain.kodeverk.begrunnelser.Kontroll_begrunnelser
import no.nav.melosys.domain.kodeverk.lovvalgsbestemmelser.Lovvalgbestemmelser_883_2004
import no.nav.melosys.exception.FunksjonellException
import no.nav.melosys.exception.ValideringException
import no.nav.melosys.saksflytapi.ProsessinstansService
import no.nav.melosys.service.LandvelgerService
import no.nav.melosys.service.avklartefakta.AvklartefaktaService
import no.nav.melosys.service.behandling.BehandlingService
import no.nav.melosys.service.behandling.BehandlingsresultatService
import no.nav.melosys.service.dokument.sed.EessiService
import no.nav.melosys.service.kontroll.feature.ferdigbehandling.FerdigbehandlingKontrollFacade
import no.nav.melosys.service.oppgave.OppgaveService
import no.nav.melosys.service.saksbehandling.SaksbehandlingRegler
import no.nav.melosys.service.validering.Kontrollfeil
import no.nav.melosys.sikkerhet.context.SpringSubjectHandler
import no.nav.melosys.sikkerhet.context.TestSubjectHandler
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.context.event.ApplicationEventMulticaster
import java.time.LocalDate

@ExtendWith(MockKExtension::class)
class EosVedtakServiceKtTest {

    @RelaxedMockK
    private lateinit var behandlingService: BehandlingService

    @RelaxedMockK
    private lateinit var behandlingsresultatService: BehandlingsresultatService

    @RelaxedMockK
    private lateinit var oppgaveService: OppgaveService

    @RelaxedMockK
    private lateinit var prosessinstansService: ProsessinstansService

    @RelaxedMockK
    private lateinit var eessiService: EessiService

    @RelaxedMockK
    private lateinit var landvelgerService: LandvelgerService

    @RelaxedMockK
    private lateinit var avklartefaktaService: AvklartefaktaService

    @RelaxedMockK
    private lateinit var melosysEventMulticaster: ApplicationEventMulticaster

    @RelaxedMockK
    private lateinit var ferdigbehandlingKontrollFacade: FerdigbehandlingKontrollFacade

    @RelaxedMockK
    private lateinit var saksbehandlingRegler: SaksbehandlingRegler

    @RelaxedMockK
    private lateinit var behandling: Behandling

    private lateinit var vedtakService: EosVedtakService
    private lateinit var behandlingsresultat: Behandlingsresultat

    @BeforeEach
    fun setUp() {
        vedtakService = EosVedtakService(
            behandlingService,
            behandlingsresultatService,
            oppgaveService,
            prosessinstansService,
            eessiService,
            landvelgerService,
            avklartefaktaService,
            melosysEventMulticaster,
            ferdigbehandlingKontrollFacade,
            saksbehandlingRegler
        )

        SpringSubjectHandler.set(TestSubjectHandler())

        every { behandling.id } returns BEHANDLING_ID
        every { behandling.status } returns Behandlingsstatus.AVSLUTTET
        every { behandling.type } returns Behandlingstyper.FØRSTEGANG
        every { behandling.tema } returns Behandlingstema.UTSENDT_ARBEIDSTAKER
        every { behandling.fagsak } returns Fagsak.forTest()
        every { behandling.toString() } returns "Behandling{id=1, fagsak=MEL-test, type=FØRSTEGANG, status=AVSLUTTET}"

        behandlingsresultat = Behandlingsresultat.forTest {
            id = BEHANDLING_ID
            this.behandling = this@EosVedtakServiceKtTest.behandling
        }
    }

    @Test
    fun `fattVedtak - er innvilgelse - fatter vedtak og kontrollerer vedtak`() {
        val mottakerinstitusjoner = setOf("AB:CDEF123")
        mockBehandlingsresultat()
        mockEessiReady()
        leggTilLovvalgsperiode(InnvilgelsesResultat.INNVILGET)

        vedtakService.fattVedtak(
            behandling, lagRequest(
                Behandlingsresultattyper.FASTSATT_LOVVALGSLAND,
                Vedtakstyper.FØRSTEGANGSVEDTAK,
                BEHANDLINGSRESULTAT_FRITEKST,
                null,
                mottakerinstitusjoner
            )
        )

        behandlingsresultat.type shouldBe Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
        behandlingsresultat.nyVurderingBakgrunn.shouldBeNull()
        behandlingsresultat.begrunnelseFritekst shouldBe BEHANDLINGSRESULTAT_FRITEKST

        behandlingsresultat.vedtakMetadata.shouldNotBeNull().run {
            vedtakstype shouldBe Vedtakstyper.FØRSTEGANGSVEDTAK
            vedtakKlagefrist shouldBe LocalDate.now().plusWeeks(VedtaksfattingFasade.FRIST_KLAGE_UKER.toLong())
        }

        verify { behandlingService.endreStatus(behandling, Behandlingsstatus.IVERKSETTER_VEDTAK) }
        verify {
            prosessinstansService.opprettProsessinstansIverksettVedtakEos(
                any(),
                eq(Behandlingsresultattyper.FASTSATT_LOVVALGSLAND),
                eq(BEHANDLINGSRESULTAT_FRITEKST),
                isNull(),
                eq(mottakerinstitusjoner),
                eq(true)
            )
        }
        verify { oppgaveService.ferdigstillOppgaveMedBehandlingID(BEHANDLING_ID) }
        // Viktig: Behandling-objekt (ikke ID) sendes for å unngå entity reload og race condition
        verify {
            ferdigbehandlingKontrollFacade.kontrollerVedtakMedRegisteropplysninger(
                any<Behandling>(),
                eq(Sakstyper.EU_EOS),
                any<Behandlingsresultattyper>(),
                isNull()
            )
        }
    }

    @Test
    fun `fattVedtak - land er eessi ready institusjon er satt - fatter vedtak`() {
        val mottakerinstitusjoner = setOf("AB:CDEF123")
        mockBehandlingsresultat()
        mockEessiReady()
        leggTilLovvalgsperiode()

        vedtakService.fattVedtak(
            behandling, lagRequest(
                Behandlingsresultattyper.FASTSATT_LOVVALGSLAND,
                Vedtakstyper.FØRSTEGANGSVEDTAK,
                BEHANDLINGSRESULTAT_FRITEKST,
                "FRITEKST_SED",
                mottakerinstitusjoner
            )
        )

        behandlingsresultat.type shouldBe Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
        behandlingsresultat.nyVurderingBakgrunn.shouldBeNull()
        behandlingsresultat.begrunnelseFritekst shouldBe BEHANDLINGSRESULTAT_FRITEKST

        behandlingsresultat.vedtakMetadata.shouldNotBeNull().run {
            vedtakstype shouldBe Vedtakstyper.FØRSTEGANGSVEDTAK
            vedtakKlagefrist shouldBe LocalDate.now().plusWeeks(VedtaksfattingFasade.FRIST_KLAGE_UKER.toLong())
        }

        verify { behandlingService.endreStatus(behandling, Behandlingsstatus.IVERKSETTER_VEDTAK) }
        verify {
            prosessinstansService.opprettProsessinstansIverksettVedtakEos(
                any(),
                eq(Behandlingsresultattyper.FASTSATT_LOVVALGSLAND),
                eq(BEHANDLINGSRESULTAT_FRITEKST),
                eq("FRITEKST_SED"),
                eq(mottakerinstitusjoner),
                eq(true)
            )
        }
        verify { oppgaveService.ferdigstillOppgaveMedBehandlingID(BEHANDLING_ID) }
    }

    /**
     * [VedtaksfattingFasade.fattVedtak] ruller ikke tilbake på [ValideringException]. En avvist
     * vedtaksfatting skal derfor ikke ha endret resultattypen. Starttypen er IKKE_FASTSATT, slik at
     * testen også feiler hvis innvilgelse leses fra typen på entiteten og kontrollen hoppes over.
     */
    @Test
    fun `fattVedtak - kontrollfeil - etterlater ikke resultattypen`() {
        mockBehandlingsresultat()
        leggTilLovvalgsperiode(InnvilgelsesResultat.INNVILGET)
        behandlingsresultat.type = Behandlingsresultattyper.IKKE_FASTSATT
        every {
            ferdigbehandlingKontrollFacade.kontrollerVedtakMedRegisteropplysninger(any(), any(), any(), any())
        } returns listOf(Kontrollfeil(Kontroll_begrunnelser.OVERLAPPENDE_MEDL_PERIODER))

        shouldThrow<ValideringException> {
            vedtakService.fattVedtak(
                behandling, lagRequest(
                    Behandlingsresultattyper.FASTSATT_LOVVALGSLAND,
                    Vedtakstyper.FØRSTEGANGSVEDTAK,
                    BEHANDLINGSRESULTAT_FRITEKST,
                    null,
                    null
                )
            )
        }.message shouldBe "Feil i validering. Kan ikke fatte vedtak."

        behandlingsresultat.type shouldBe Behandlingsresultattyper.IKKE_FASTSATT
        behandlingsresultat.vedtakMetadata.shouldBeNull()
    }

    @Test
    fun `fattVedtak - uten mottaker land er ikke eessi ready - fatter vedtak`() {
        mockBehandlingsresultat()
        leggTilLovvalgsperiode()

        vedtakService.fattVedtak(
            behandling, lagRequest(
                Behandlingsresultattyper.FASTSATT_LOVVALGSLAND,
                Vedtakstyper.FØRSTEGANGSVEDTAK,
                BEHANDLINGSRESULTAT_FRITEKST,
                "FRITEKST_SED",
                null
            )
        )

        behandlingsresultat.type shouldBe Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
        behandlingsresultat.nyVurderingBakgrunn.shouldBeNull()
        behandlingsresultat.begrunnelseFritekst shouldBe BEHANDLINGSRESULTAT_FRITEKST

        behandlingsresultat.vedtakMetadata.shouldNotBeNull().run {
            vedtakstype shouldBe Vedtakstyper.FØRSTEGANGSVEDTAK
            vedtakKlagefrist shouldBe LocalDate.now().plusWeeks(VedtaksfattingFasade.FRIST_KLAGE_UKER.toLong())
        }

        verify { behandlingService.endreStatus(behandling, Behandlingsstatus.IVERKSETTER_VEDTAK) }
        verify {
            prosessinstansService.opprettProsessinstansIverksettVedtakEos(
                any<Behandling>(),
                eq(Behandlingsresultattyper.FASTSATT_LOVVALGSLAND),
                eq(BEHANDLINGSRESULTAT_FRITEKST),
                eq("FRITEKST_SED"),
                any<Set<String>>(),
                eq(true)
            )
        }
        verify { oppgaveService.ferdigstillOppgaveMedBehandlingID(BEHANDLING_ID) }
    }

    @Test
    fun `fattVedtak - mottaker er null og er anmodning om unntak svar mottatt - fatter vedtak`() {
        mockBehandlingsresultat()
        leggTilLovvalgsperiode()

        behandlingsresultat.anmodningsperioder = mutableSetOf(
            lagAnmodningsperiodeMedSvar(Anmodningsperiodesvartyper.INNVILGELSE)
        )

        vedtakService.fattVedtak(
            behandling, lagRequest(
                Behandlingsresultattyper.FASTSATT_LOVVALGSLAND,
                Vedtakstyper.FØRSTEGANGSVEDTAK,
                BEHANDLINGSRESULTAT_FRITEKST,
                "FRITEKST_SED",
                null
            )
        )

        behandlingsresultat.type shouldBe Behandlingsresultattyper.FASTSATT_LOVVALGSLAND
        behandlingsresultat.nyVurderingBakgrunn.shouldBeNull()
        behandlingsresultat.begrunnelseFritekst shouldBe BEHANDLINGSRESULTAT_FRITEKST

        behandlingsresultat.vedtakMetadata.shouldNotBeNull().run {
            vedtakstype shouldBe Vedtakstyper.FØRSTEGANGSVEDTAK
            vedtakKlagefrist shouldBe LocalDate.now().plusWeeks(VedtaksfattingFasade.FRIST_KLAGE_UKER.toLong())
        }

        verify {
            prosessinstansService.opprettProsessinstansIverksettVedtakEos(
                eq(behandling),
                eq(Behandlingsresultattyper.FASTSATT_LOVVALGSLAND),
                eq(BEHANDLINGSRESULTAT_FRITEKST),
                eq("FRITEKST_SED"),
                any<Set<String>>(),
                eq(true)
            )
        }
    }

    @Test
    fun `fattVedtak - er avslag manglende opplysninger - fatter vedtak`() {
        mockBehandlingsresultat()
        behandlingsresultat.type = Behandlingsresultattyper.AVSLAG_MANGLENDE_OPPL
        // Even though it's avslag, it might still need a basic lovvalgsperiode for the service logic
        leggTilLovvalgsperiode()

        val resultatType = Behandlingsresultattyper.AVSLAG_MANGLENDE_OPPL
        val vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK

        vedtakService.fattVedtak(behandling, lagRequest(resultatType, vedtakstype, null, null, null))

        behandlingsresultat.type shouldBe resultatType
        behandlingsresultat.nyVurderingBakgrunn.shouldBeNull()
        behandlingsresultat.begrunnelseFritekst.shouldBeNull()

        behandlingsresultat.vedtakMetadata.shouldNotBeNull().run {
            this.vedtakstype shouldBe vedtakstype
            vedtakKlagefrist shouldBe LocalDate.now().plusWeeks(VedtaksfattingFasade.FRIST_KLAGE_UKER.toLong())
        }

        verify {
            prosessinstansService.opprettProsessinstansIverksettVedtakEos(
                eq(behandling),
                eq(resultatType),
                isNull(),
                isNull(),
                any<Set<String>>(),
                eq(true)
            )
        }
    }

    @Test
    fun `fattVedtak - er avslag - fatter vedtak uten kall til eessi`() {
        mockBehandlingsresultat()
        behandlingsresultat.type = Behandlingsresultattyper.AVSLAG_SØKNAD
        leggTilLovvalgsperiode(InnvilgelsesResultat.AVSLAATT)
        every { landvelgerService.hentUtenlandskTrygdemyndighetsland(behandling.id) } returns mutableListOf(Land_iso2.SE)

        vedtakService.fattVedtak(
            behandling,
            lagRequest(Behandlingsresultattyper.AVSLAG_SØKNAD, Vedtakstyper.FØRSTEGANGSVEDTAK, null, null, null)
        )

        verify {
            prosessinstansService.opprettProsessinstansIverksettVedtakEos(
                eq(behandling),
                eq(Behandlingsresultattyper.AVSLAG_SØKNAD),
                isNull(),
                isNull(),
                any<Set<String>>(),
                eq(true)
            )
        }
        verify(exactly = 0) { eessiService.validerOgAvklarMottakerInstitusjonerForBuc(any(), any(), any()) }
    }

    @Test
    fun `fattVedtak - prosessinstans finnes - kaster exception`() {
        mockBehandlingsresultat()
        every { prosessinstansService.harVedtakInstans(BEHANDLING_ID) } returns true

        leggTilLovvalgsperiode(InnvilgelsesResultat.AVSLAATT)

        val fattVedtakRequest = lagRequest(
            Behandlingsresultattyper.FASTSATT_LOVVALGSLAND,
            Vedtakstyper.FØRSTEGANGSVEDTAK,
            null,
            null,
            null
        )

        shouldThrow<FunksjonellException> {
            vedtakService.fattVedtak(behandling, fattVedtakRequest)
        }.message shouldBe "Det finnes allerede en vedtak-prosess for behandling $behandling"

        verify { prosessinstansService.harVedtakInstans(BEHANDLING_ID) }
        verify(exactly = 0) { prosessinstansService.opprettProsessinstansIverksettVedtakEos(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `fattVedtak - art11_3B med tomme mottakerinstitusjoner - fatter vedtak uten SED`() {
        mockBehandlingsresultat()
        leggTilLovvalgsperiode(
            bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3B
        )

        vedtakService.fattVedtak(
            behandling, lagRequest(
                Behandlingsresultattyper.FASTSATT_LOVVALGSLAND,
                Vedtakstyper.FØRSTEGANGSVEDTAK,
                BEHANDLINGSRESULTAT_FRITEKST,
                null,
                emptySet()
            )
        )

        verify {
            prosessinstansService.opprettProsessinstansIverksettVedtakEos(
                any(), any(), any(), any(),
                eq(emptySet()),
                any()
            )
        }
        verify(exactly = 0) { eessiService.validerOgAvklarMottakerInstitusjonerForBuc(any(), any(), any()) }
    }

    @Test
    fun `fattVedtak - art11_3B med mottakerinstitusjoner - validerer og fatter vedtak`() {
        val mottakerinstitusjoner = setOf("FR:INST123")
        mockBehandlingsresultat()
        mockEessiReady()
        leggTilLovvalgsperiode(
            bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3B
        )

        vedtakService.fattVedtak(
            behandling, lagRequest(
                Behandlingsresultattyper.FASTSATT_LOVVALGSLAND,
                Vedtakstyper.FØRSTEGANGSVEDTAK,
                BEHANDLINGSRESULTAT_FRITEKST,
                null,
                mottakerinstitusjoner
            )
        )

        verify { eessiService.validerOgAvklarMottakerInstitusjonerForBuc(any(), any(), any()) }
        verify {
            prosessinstansService.opprettProsessinstansIverksettVedtakEos(
                any(), any(), any(), any(),
                eq(mottakerinstitusjoner),
                any()
            )
        }
    }

    @Test
    fun `fattVedtak - art13 med FO blant arbeidsland - filtrerer FO fra EESSI-validering`() {
        val mottakerinstitusjoner = setOf("SE:INST456")
        mockBehandlingsresultat()
        every { landvelgerService.hentUtenlandskTrygdemyndighetsland(BEHANDLING_ID) } returns mutableListOf(Land_iso2.SE, Land_iso2.FO)
        every { behandling.erNorgeUtpekt() } returns false
        every {
            eessiService.validerOgAvklarMottakerInstitusjonerForBuc(
                any<Set<String>>(),
                any<Collection<Land_iso2>>(),
                any<BucType>()
            )
        } answers { firstArg<Set<String>>() }
        leggTilLovvalgsperiode(bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART13_1A)

        vedtakService.fattVedtak(
            behandling, lagRequest(
                Behandlingsresultattyper.FASTSATT_LOVVALGSLAND,
                Vedtakstyper.FØRSTEGANGSVEDTAK,
                BEHANDLINGSRESULTAT_FRITEKST,
                null,
                mottakerinstitusjoner
            )
        )

        // EESSI-validering skal kun kalles med SE (uten FO)
        verify {
            eessiService.validerOgAvklarMottakerInstitusjonerForBuc(
                any(),
                eq(listOf(Land_iso2.SE)),
                any()
            )
        }
        // FO er filtrert ut av EESSI-landkoder, kun SE sendes til EESSI
        verify {
            prosessinstansService.opprettProsessinstansIverksettVedtakEos(
                any(), any(), any(), any(),
                eq(mottakerinstitusjoner),
                any()
            )
        }
    }

    @Test
    fun `fattVedtak - art13 med FO og GL blant arbeidsland - filtrerer begge fra EESSI-validering`() {
        val mottakerinstitusjoner = setOf("SE:INST456", "DK:INST789")
        mockBehandlingsresultat()
        every { landvelgerService.hentUtenlandskTrygdemyndighetsland(BEHANDLING_ID) } returns mutableListOf(Land_iso2.SE, Land_iso2.FO, Land_iso2.GL, Land_iso2.DK)
        every { behandling.erNorgeUtpekt() } returns false
        every {
            eessiService.validerOgAvklarMottakerInstitusjonerForBuc(
                any<Set<String>>(),
                any<Collection<Land_iso2>>(),
                any<BucType>()
            )
        } answers { firstArg<Set<String>>() }
        leggTilLovvalgsperiode(bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART13_1A)

        vedtakService.fattVedtak(
            behandling, lagRequest(
                Behandlingsresultattyper.FASTSATT_LOVVALGSLAND,
                Vedtakstyper.FØRSTEGANGSVEDTAK,
                BEHANDLINGSRESULTAT_FRITEKST,
                null,
                mottakerinstitusjoner
            )
        )

        // EESSI-validering skal kun kalles med SE og DK (uten FO/GL)
        verify {
            eessiService.validerOgAvklarMottakerInstitusjonerForBuc(
                any(),
                match<Collection<Land_iso2>> { it.containsAll(listOf(Land_iso2.SE, Land_iso2.DK)) && !it.contains(Land_iso2.FO) && !it.contains(Land_iso2.GL) },
                any()
            )
        }
        // FO og GL er filtrert ut av EESSI-landkoder, kun SE og DK sendes til EESSI
        verify {
            prosessinstansService.opprettProsessinstansIverksettVedtakEos(
                any(), any(), any(), any(),
                eq(mottakerinstitusjoner),
                any()
            )
        }
    }

    @Test
    fun `fattVedtak - kun FO og GL blant arbeidsland - ingen EESSI-validering, tomme mottakerinstitusjoner`() {
        mockBehandlingsresultat()
        every { landvelgerService.hentUtenlandskTrygdemyndighetsland(BEHANDLING_ID) } returns mutableListOf(Land_iso2.FO, Land_iso2.GL)
        every { behandling.erNorgeUtpekt() } returns false
        leggTilLovvalgsperiode(bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART13_1A)

        vedtakService.fattVedtak(
            behandling, lagRequest(
                Behandlingsresultattyper.FASTSATT_LOVVALGSLAND,
                Vedtakstyper.FØRSTEGANGSVEDTAK,
                BEHANDLINGSRESULTAT_FRITEKST,
                null,
                emptySet()
            )
        )

        // Kun FO/GL er arbeidsland — alle filtreres ut, ingen EESSI-validering
        verify(exactly = 0) {
            eessiService.validerOgAvklarMottakerInstitusjonerForBuc(any(), any(), any())
        }
        // Prosessinstans opprettes med tomme mottakerinstitusjoner
        verify {
            prosessinstansService.opprettProsessinstansIverksettVedtakEos(
                any(), any(), any(), any(),
                eq(emptySet()),
                any()
            )
        }
    }

    @Test
    fun `fattVedtak - kun EESSI-land uten FO eller GL - ingen land som ikke kan motta SED`() {
        val mottakerinstitusjoner = setOf("SE:INST456")
        mockBehandlingsresultat()
        mockEessiReady()
        leggTilLovvalgsperiode()

        vedtakService.fattVedtak(
            behandling, lagRequest(
                Behandlingsresultattyper.FASTSATT_LOVVALGSLAND,
                Vedtakstyper.FØRSTEGANGSVEDTAK,
                BEHANDLINGSRESULTAT_FRITEKST,
                null,
                mottakerinstitusjoner
            )
        )

        // Verifiserer at landKanIkkeMottaSed ikke lenger er en parameter
        verify {
            prosessinstansService.opprettProsessinstansIverksettVedtakEos(
                any(), any(), any(), any(),
                eq(mottakerinstitusjoner),
                any()
            )
        }
    }

    @Test
    fun `fattVedtak - ikke-yrkesaktiv - lagrer vedtaksmetadata med klagefrist på 6 uker`() {
        mockBehandlingsresultat()
        every { saksbehandlingRegler.harIkkeYrkesaktivFlyt(behandling) } returns true
        leggTilLovvalgsperiode()

        vedtakService.fattVedtak(
            behandling,
            lagRequest(Behandlingsresultattyper.FASTSATT_LOVVALGSLAND, Vedtakstyper.ENDRINGSVEDTAK, BEHANDLINGSRESULTAT_FRITEKST, null, null)
        )

        behandlingsresultat.vedtakMetadata.shouldNotBeNull().run {
            vedtakstype shouldBe Vedtakstyper.ENDRINGSVEDTAK
            vedtakKlagefrist shouldBe LocalDate.now().plusWeeks(6)
            vedtaksdato.shouldNotBeNull()
        }
        behandlingsresultat.fastsattAvLand shouldBe Land_iso2.NO
        behandlingsresultat.begrunnelseFritekst.shouldBeNull()
        verifyOrder {
            behandlingsresultatService.lagre(behandlingsresultat)
            prosessinstansService.opprettProsessinstansIverksettIkkeYrkesaktiv(behandling)
        }
        verify(exactly = 0) { prosessinstansService.opprettProsessinstansIverksettVedtakEos(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `fattVedtak - ikke-yrkesaktiv - publiserer ikke VedtakMetadataLagretEvent`() {
        mockBehandlingsresultat()
        every { saksbehandlingRegler.harIkkeYrkesaktivFlyt(behandling) } returns true
        leggTilLovvalgsperiode()

        vedtakService.fattVedtak(
            behandling,
            lagRequest(Behandlingsresultattyper.FASTSATT_LOVVALGSLAND, Vedtakstyper.FØRSTEGANGSVEDTAK, null, null, null)
        )

        verify { prosessinstansService.opprettProsessinstansIverksettIkkeYrkesaktiv(behandling) }
        verify(exactly = 0) { melosysEventMulticaster.multicastEvent(ofType<VedtakMetadataLagretEvent>()) }
    }

    @Test
    fun `fattVedtak - innledningFritekst lagres på behandlingsresultat`() {
        mockBehandlingsresultat()
        leggTilLovvalgsperiode(InnvilgelsesResultat.INNVILGET, Lovvalgbestemmelser_883_2004.FO_883_2004_ART11_3A)
        val request = FattVedtakRequest.Builder()
            .medBehandlingsresultatType(Behandlingsresultattyper.FASTSATT_LOVVALGSLAND)
            .medVedtakstype(Vedtakstyper.FØRSTEGANGSVEDTAK)
            .medInnledningFritekst("<p>Innledning fritekst</p>")
            .medBegrunnelseFritekst("Begrunnelse fritekst")
            .build()

        vedtakService.fattVedtak(behandling, request)

        behandlingsresultat.innledningFritekst shouldBe "<p>Innledning fritekst</p>"
        behandlingsresultat.begrunnelseFritekst shouldBe "Begrunnelse fritekst"
    }

    private fun mockBehandlingsresultat() {
        every { behandlingsresultatService.hentBehandlingsresultat(BEHANDLING_ID) } returns behandlingsresultat
        every { behandlingsresultatService.lagre(any()) } returns behandlingsresultat
        every { ferdigbehandlingKontrollFacade.kontrollerVedtakMedRegisteropplysninger(any(), any(), any(), any()) } returns emptyList()
        every { prosessinstansService.harVedtakInstans(BEHANDLING_ID) } returns false
        every { saksbehandlingRegler.harIkkeYrkesaktivFlyt(behandling) } returns false
        every { saksbehandlingRegler.harIngenFlyt(behandling) } returns false
        every { landvelgerService.hentUtenlandskTrygdemyndighetsland(BEHANDLING_ID) } returns mutableListOf()
    }

    private fun mockEessiReady() {
        every { landvelgerService.hentUtenlandskTrygdemyndighetsland(BEHANDLING_ID) } returns mutableListOf(Land_iso2.SE)
        every { behandling.erNorgeUtpekt() } returns false
        every {
            eessiService.validerOgAvklarMottakerInstitusjonerForBuc(
                any<Set<String>>(),
                any<Collection<Land_iso2>>(),
                any<BucType>()
            )
        } answers { firstArg<Set<String>>() }
        every {
            eessiService.hentEessiMottakerinstitusjoner(
                BucType.LA_BUC_04.name,
                setOf(Landkoder.SE.kode)
            )
        } returns listOf(Institusjon("AB:CDEF123", "inst", Landkoder.SE.kode))
    }

    private fun leggTilLovvalgsperiode(
        innvilgelsesResultat: InnvilgelsesResultat = InnvilgelsesResultat.INNVILGET,
        bestemmelse: LovvalgBestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART12_1
    ) {
        behandlingsresultat.lovvalgsperioder = mutableSetOf(lagLovvalgsperiode(innvilgelsesResultat, bestemmelse))
    }

    private fun lagLovvalgsperiode(
        innvilgelsesResultat: InnvilgelsesResultat = InnvilgelsesResultat.INNVILGET,
        bestemmelse: LovvalgBestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART12_1
    ) =
        Lovvalgsperiode.forTest {
            this.bestemmelse = bestemmelse
            this.innvilgelsesresultat = innvilgelsesResultat
            lovvalgsland = Land_iso2.NO
            medlPeriodeID = 123L
            fom = LocalDate.now()
        }

    private fun lagAnmodningsperiodeMedSvar(svarType: Anmodningsperiodesvartyper) =
        anmodningsperiodeForTest {
            anmodningsperiodeSvar {
                anmodningsperiodeSvarType = svarType
            }
        }

    private fun lagRequest(
        behandlingsresultattype: Behandlingsresultattyper,
        vedtakstype: Vedtakstyper,
        behandlingsresultatFritekst: String?,
        fritekstSed: String?,
        mottakerinstitusjoner: Set<String>?
    ): FattVedtakRequest =
        FattVedtakRequest.Builder()
            .medBehandlingsresultatType(behandlingsresultattype)
            .medVedtakstype(vedtakstype)
            .medFritekst(behandlingsresultatFritekst)
            .medFritekstSed(fritekstSed)
            .medMottakerInstitusjoner(mottakerinstitusjoner)
            .build()

    companion object {
        private const val BEHANDLING_ID = 1L
        private const val BEHANDLINGSRESULTAT_FRITEKST = "FRITEKST HEIHEI"
    }
}
