package no.nav.melosys.itest

import io.getunleash.FakeUnleash
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotBeIn
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import jakarta.persistence.EntityManager
import no.nav.melosys.domain.*
import no.nav.melosys.domain.avgift.*
import no.nav.melosys.domain.kodeverk.*
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsstatus
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstema
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstyper
import no.nav.melosys.featuretoggle.ToggleName
import no.nav.melosys.repository.BehandlingRepository
import no.nav.melosys.repository.BehandlingsresultatRepository
import no.nav.melosys.repository.FagsakRepository
import no.nav.melosys.service.behandling.BehandlingsresultatService
import no.nav.melosys.service.behandling.ReplikerBehandlingsresultatService
import no.nav.melosys.service.behandling.VilkaarsresultatService
import no.nav.melosys.service.saksbehandling.SaksbehandlingRegler
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

@Import(
    value = [
        ReplikerBehandlingsresultatService::class,
        BehandlingsresultatService::class,
        SaksbehandlingRegler::class,
        FakeUnleash::class,
        VilkaarsresultatService::class,
    ]
)
class TrygdeavgiftsperiodeGrunnlagIT(
    @Autowired private val behandlingRepository: BehandlingRepository,
    @Autowired private val behandlingsresultatRepository: BehandlingsresultatRepository,
    @Autowired private val fagsakRepository: FagsakRepository,
    @Autowired private val replikerBehandlingsresultatService: ReplikerBehandlingsresultatService,
    @Autowired private val entityManager: EntityManager,
    @Autowired private val jdbcTemplate: JdbcTemplate,
    @Autowired private val fakeUnleash: FakeUnleash,
) : DataJpaTestBase() {

    @AfterEach
    fun tilbakestillToggles() {
        fakeUnleash.resetAll()
    }

    @Test
    fun `trygdeavgiftsperiode med grunnlagListe persisteres og lastes korrekt`() {
        val (original, _) = lagFagsakMedBehandlinger()
        val br = lagBehandlingsresultatMedTrygdeavgift(original, antallGrunnlag = 1)
        behandlingsresultatRepository.saveAndFlush(br)
        entityManager.clear()

        val lastet = behandlingsresultatRepository.findById(original.id).get()
        val tap = lastet.trygdeavgiftsperioder.single()

        tap.grunnlagListe shouldHaveSize 1
        tap.beregningsregel shouldBe Avgiftsberegningsregel.ORDINÆR
        tap.trygdesats shouldBe BigDecimal("6.8")

        val grunnlag = tap.grunnlagListe.first()
        grunnlag.inntektsperiode.shouldNotBeNull()
        grunnlag.skatteforhold.shouldNotBeNull()
        grunnlag.medlemskapsperiode.shouldNotBeNull()
    }

    @Test
    fun `trygdeavgiftsperiode med flere grunnlag og nullable sats persisteres korrekt`() {
        val (original, _) = lagFagsakMedBehandlinger()
        val br = lagBehandlingsresultatMedTrygdeavgift(original, antallGrunnlag = 3, begrenset = true)
        behandlingsresultatRepository.saveAndFlush(br)
        entityManager.clear()

        val lastet = behandlingsresultatRepository.findById(original.id).get()
        val tap = lastet.trygdeavgiftsperioder.single()

        tap.grunnlagListe shouldHaveSize 3
        tap.beregningsregel shouldBe Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL
        tap.trygdesats.shouldBeNull()
        tap.harAvgift() shouldBe true // beløp > 0 selv om sats er null
    }

    @Test
    fun `beregningsdetaljer persisteres, lastes og replikeres`() {
        val (original, replika) = lagFagsakMedBehandlinger()
        val beregningsdetaljer = Beregningsdetaljer(
            satser = listOf(
                Beregningsdetaljer.Sats(BigDecimal("6.8"), Avgiftsdel.HELSE, Beregningsdetaljer.Grunnlag("HELSE_UTEN_SYKEPENGER", Beregningsdetaljer.Periode(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31)), Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, Skatteplikttype.IKKE_SKATTEPLIKTIG, true)),
                Beregningsdetaljer.Sats(BigDecimal("19.4"), Avgiftsdel.PENSJON, Beregningsdetaljer.Grunnlag("PENSJON_UTEN_YRKESSKADETRYGD", Beregningsdetaljer.Periode(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31)), Inntektskildetype.ARBEIDSINNTEKT_FRA_NORGE, Skatteplikttype.IKKE_SKATTEPLIKTIG, true)),
            )
        )
        val br = lagBehandlingsresultatMedTrygdeavgift(original, beregningsdetaljer = beregningsdetaljer)
        behandlingsresultatRepository.saveAndFlush(br)
        entityManager.clear()

        behandlingsresultatRepository.findById(original.id).get()
            .trygdeavgiftsperioder.single().beregningsdetaljer shouldBe beregningsdetaljer

        replikerBehandlingsresultatService.replikerBehandlingsresultat(original, replika)
        entityManager.clear()

        behandlingsresultatRepository.findById(replika.id).get()
            .trygdeavgiftsperioder.single().beregningsdetaljer shouldBe beregningsdetaljer
    }

    @Test
    fun `trygdeavgiftsperiode med MINSTEBELØP persisteres korrekt`() {
        val (original, _) = lagFagsakMedBehandlinger()
        val br = lagBehandlingsresultatMedTrygdeavgift(
            original,
            antallGrunnlag = 1,
            beregningsregelOverride = Avgiftsberegningsregel.MINSTEBELØP
        )
        behandlingsresultatRepository.saveAndFlush(br)
        entityManager.clear()

        val lastet = behandlingsresultatRepository.findById(original.id).get()
        val tap = lastet.trygdeavgiftsperioder.single()

        tap.beregningsregel shouldBe Avgiftsberegningsregel.MINSTEBELØP
        tap.grunnlagListe shouldHaveSize 1
    }

    @Test
    fun `clearTrygdeavgiftsperioder sletter også grunnlag-rader via cascade`() {
        val (original, _) = lagFagsakMedBehandlinger()
        val br = lagBehandlingsresultatMedTrygdeavgift(original, antallGrunnlag = 2)
        behandlingsresultatRepository.save(br)

        // Verifiser at data finnes
        val lastet = behandlingsresultatRepository.findById(original.id).get()
        lastet.trygdeavgiftsperioder.single().grunnlagListe shouldHaveSize 2

        // Fjern trygdeavgiftsperioder via cascade
        lastet.finnAvgiftspliktigPerioder().forEach { it.clearTrygdeavgiftsperioder() }
        behandlingsresultatRepository.save(lastet)

        // Verifiser at alt er slettet
        val etterSletting = behandlingsresultatRepository.findById(original.id).get()
        etterSletting.trygdeavgiftsperioder shouldHaveSize 0
    }

    @Test
    fun `replikerBehandlingsresultat kopierer grunnlagListe korrekt`() {
        val (original, replika) = lagFagsakMedBehandlinger()
        val br = lagBehandlingsresultatMedTrygdeavgift(original, antallGrunnlag = 2, begrenset = true)
        behandlingsresultatRepository.saveAndFlush(br)

        val originalGrunnlagIder = br.trygdeavgiftsperioder.single().grunnlagListe.map { it.id }.toSet()
        val originalMedlemskapsperiodeId = br.medlemskapsperioder.single().hentId()

        replikerBehandlingsresultatService.replikerBehandlingsresultat(original, replika)
        entityManager.clear()

        val replikaResultat = behandlingsresultatRepository.findById(replika.id).get()
        val tap = replikaResultat.trygdeavgiftsperioder.single()

        tap.grunnlagListe shouldHaveSize 2
        tap.beregningsregel shouldBe Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL
        tap.trygdesats.shouldBeNull()

        tap.grunnlagListe.forEach { grunnlag ->
            grunnlag.id.shouldNotBeNull() shouldNotBeIn originalGrunnlagIder
            grunnlag.inntektsperiode.shouldNotBeNull()
            grunnlag.skatteforhold.shouldNotBeNull()
            grunnlag.medlemskapsperiode.shouldNotBeNull().hentId() shouldNotBe originalMedlemskapsperiodeId
        }
    }

    @Test
    fun `replikerBehandlingsresultat deler periode over årsskiftet per år og lagrer hvert år med eget grunnlag`() {
        fakeUnleash.enable(ToggleName.MELOSYS_FAKTURERINGSKOMPONENTEN_IKKE_TIDLIGERE_PERIODER)
        val iÅr = LocalDate.now().year
        val (original, replika) = lagFagsakMedBehandlinger()
        val br = lagBehandlingsresultatMedTrygdeavgift(
            original,
            periode = LocalDate.of(iÅr - 1, 6, 1)..LocalDate.of(iÅr + 1, 6, 30)
        )
        behandlingsresultatRepository.saveAndFlush(br)

        replikerBehandlingsresultatService.replikerBehandlingsresultat(original, replika)
        entityManager.flush()
        entityManager.clear()

        val replikaResultat = behandlingsresultatRepository.findById(replika.id).get()
        val perioder = replikaResultat.trygdeavgiftsperioder.sortedBy { it.periodeFra }

        perioder.map { it.periodeFra to it.periodeTil } shouldBe listOf(
            LocalDate.of(iÅr, 1, 1) to LocalDate.of(iÅr, 12, 31),
            LocalDate.of(iÅr + 1, 1, 1) to LocalDate.of(iÅr + 1, 6, 30),
        )
        perioder.map { it.id.shouldNotBeNull() }.toSet() shouldHaveSize 2
        perioder.forEach { periode ->
            periode.trygdeavgiftsbeløpMd shouldBe Penger(BigDecimal("1500.00"))
            periode.grunnlagListe.single().trygdeavgiftsperiode.id shouldBe periode.id
        }
        perioder.map { it.grunnlagListe.single().id.shouldNotBeNull() }.toSet() shouldHaveSize 2
        perioder.map { it.grunnlagListe.single().inntektsperiode.id }.toSet().single().shouldNotBeNull()
        perioder.map { it.grunnlagListe.single().skatteforhold.id }.toSet().single().shouldNotBeNull()
    }

    @Test
    fun `erstatt trygdeavgiftsperioder med grunnlag feiler ikke på FK constraint`() {
        // Reproduserer E2E-scenarioet: beregn → lagre → beregn på nytt (erstatt).
        // Feilte med ORA-02292 fordi Hibernate slettet inntektsperiode (cascade=ALL)
        // før grunnlag-raden som refererer den var slettet.
        val (original, _) = lagFagsakMedBehandlinger()
        val br = lagBehandlingsresultatMedTrygdeavgift(original, antallGrunnlag = 1)
        behandlingsresultatRepository.saveAndFlush(br)
        entityManager.clear()

        // Verifiser at grunnlag-rader finnes i databasen
        val grunnlagCount = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM trygdeavgiftsperiode_grunnlag", Int::class.java
        )
        grunnlagCount shouldBe 1

        // Simuler ny beregning: last, slett gamle perioder, lagre (flush), legg til nye
        val lastet = behandlingsresultatRepository.findById(original.id).get()
        lastet.finnAvgiftspliktigPerioder().forEach { it.clearTrygdeavgiftsperioder() }
        behandlingsresultatRepository.saveAndFlush(lastet)
        entityManager.clear()

        // Verifiser at grunnlag-rader er slettet via ON DELETE CASCADE
        val grunnlagCountEtterSletting = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM trygdeavgiftsperiode_grunnlag", Int::class.java
        )
        grunnlagCountEtterSletting shouldBe 0

        // Legg til nye perioder
        val oppdatert = behandlingsresultatRepository.findById(original.id).get()
        oppdatert.trygdeavgiftsperioder shouldHaveSize 0

        val mp = oppdatert.medlemskapsperioder.first()
        val nyTap = Trygdeavgiftsperiode(
            periodeFra = LocalDate.of(2025, 1, 1),
            periodeTil = LocalDate.of(2025, 12, 31),
            trygdeavgiftsbeløpMd = Penger(BigDecimal("2000.00")),
            trygdesats = BigDecimal("7.90"),
            grunnlagMedlemskapsperiode = mp,
            grunnlagInntekstperiode = lagInntektsperiode(1),
            grunnlagSkatteforholdTilNorge = lagSkatteforhold(),
        )
        nyTap.leggTilGrunnlag(TrygdeavgiftsperiodeGrunnlag(
            trygdeavgiftsperiode = nyTap,
            medlemskapsperiode = mp,
            inntektsperiode = nyTap.grunnlagInntekstperiode!!,
            skatteforhold = nyTap.grunnlagSkatteforholdTilNorge!!,
        ))
        mp.trygdeavgiftsperioder.add(nyTap)
        behandlingsresultatRepository.saveAndFlush(oppdatert)
        entityManager.clear()

        // Verifiser
        val endelig = behandlingsresultatRepository.findById(original.id).get()
        endelig.trygdeavgiftsperioder shouldHaveSize 1
        endelig.trygdeavgiftsperioder.single().grunnlagListe shouldHaveSize 1
    }

    @Test
    fun `re-lagring av behandlingsresultat med eksisterende grunnlag gir ikke ORA-01407`() {
        // Reproduserer scenarioet fra steg-navigering:
        // 1. Opprett og lagre behandling med trygdeavgift + grunnlag (simulerer beregning)
        val (original, _) = lagFagsakMedBehandlinger()
        val br = lagBehandlingsresultatMedTrygdeavgift(original, antallGrunnlag = 1)
        behandlingsresultatRepository.saveAndFlush(br)

        // Clear persistence context — tvinger ekte DB-roundtrip (som i produksjon)
        entityManager.clear()

        // 2. Last på nytt fra DB (simulerer navigering til Trygdeavgift-steget)
        val lastet = behandlingsresultatRepository.findById(original.id).get()
        lastet.trygdeavgiftsperioder.single().grunnlagListe shouldHaveSize 1

        // 3. Lagre igjen uten endringer (simulerer "Bekreft og fortsett")
        //    ORA-01407 oppstod her: Hibernate cascader MERGE gjennom lazy-lastet
        //    grunnlagListe og genererer UPDATE med inntektsperiode_id=NULL
        behandlingsresultatRepository.saveAndFlush(lastet)

        entityManager.clear()

        // 4. Verifiser at data fortsatt er intakt
        val etterReLagring = behandlingsresultatRepository.findById(original.id).get()
        val tap = etterReLagring.trygdeavgiftsperioder.single()
        tap.grunnlagListe shouldHaveSize 1
        tap.grunnlagListe.first().inntektsperiode.shouldNotBeNull()
        tap.grunnlagListe.first().skatteforhold.shouldNotBeNull()
    }

    @Test
    fun `re-lagring med dual-referanse til samme Inntektsperiode gir ikke ORA-01407`() {
        // Spesifikt case: grunnlag og parent trygdeavgiftsperiode refererer SAMME Inntektsperiode
        val (original, _) = lagFagsakMedBehandlinger()
        val br = lagBehandlingsresultatMedTrygdeavgift(original, antallGrunnlag = 1)

        // Verifiser dual-referanse
        val tap = br.trygdeavgiftsperioder.single()
        val legacyInntekt = tap.grunnlagInntekstperiode
        val grunnlagInntekt = tap.grunnlagListe.first().inntektsperiode
        legacyInntekt shouldBe grunnlagInntekt // Samme instans

        behandlingsresultatRepository.saveAndFlush(br)
        entityManager.clear()

        // Last, lagre, last, lagre — to runder med ekte DB-roundtrips
        val lastet1 = behandlingsresultatRepository.findById(original.id).get()
        behandlingsresultatRepository.saveAndFlush(lastet1)
        entityManager.clear()

        val lastet2 = behandlingsresultatRepository.findById(original.id).get()
        behandlingsresultatRepository.saveAndFlush(lastet2)
        entityManager.clear()

        // Verifiser integritet
        val endelig = behandlingsresultatRepository.findById(original.id).get()
        endelig.trygdeavgiftsperioder.single().grunnlagListe shouldHaveSize 1
    }

    @Test
    fun `findWithTrygdeavgiftsperioderAndGrunnlagById initialiserer grunnlagListe slik at den er tilgjengelig etter detach`() {
        val (original, _) = lagFagsakMedBehandlinger()
        val br = lagBehandlingsresultatMedTrygdeavgift(original, antallGrunnlag = 2)
        behandlingsresultatRepository.saveAndFlush(br)
        entityManager.clear()

        val lastet = behandlingsresultatRepository.findWithTrygdeavgiftsperioderAndGrunnlagById(original.id).get()

        // Detach alle perioder — hvis entity graph ikke initialiserte grunnlagListe
        // vil tilgang nedenfor kaste LazyInitializationException
        lastet.trygdeavgiftsperioder.forEach { entityManager.detach(it) }

        lastet.trygdeavgiftsperioder.single().grunnlagListe shouldHaveSize 2
    }

    // --- Hjelpemetoder ---

    private data class Behandlinger(val original: Behandling, val replika: Behandling)

    private fun lagFagsakMedBehandlinger(): Behandlinger {
        val fagsak = Fagsak("MEL-grunnlag-test", null, Sakstyper.FTRL, Sakstemaer.MEDLEMSKAP_LOVVALG, Saksstatuser.LOVVALG_AVKLART)
            .apply { leggTilRegisteringInfo() }
        fagsakRepository.save(fagsak)

        val original = Behandling.forTest {
            this.fagsak = fagsak
            behandlingsfrist = LocalDate.now().plusYears(1)
            status = Behandlingsstatus.AVSLUTTET
            type = Behandlingstyper.FØRSTEGANG
            tema = Behandlingstema.YRKESAKTIV
        }.also { behandlingRepository.save(it) }

        val replika = Behandling.forTest {
            this.fagsak = fagsak
            behandlingsfrist = LocalDate.now().plusYears(1)
            status = Behandlingsstatus.OPPRETTET
            type = Behandlingstyper.NY_VURDERING
            tema = Behandlingstema.YRKESAKTIV
            opprinneligBehandling = original
        }.also { behandlingRepository.save(it) }

        return Behandlinger(original, replika)
    }

    private fun lagBehandlingsresultatMedTrygdeavgift(
        behandling: Behandling,
        antallGrunnlag: Int = 1,
        begrenset: Boolean = false,
        beregningsregelOverride: Avgiftsberegningsregel? = null,
        periode: ClosedRange<LocalDate> = PERIODE_2025,
        beregningsdetaljer: Beregningsdetaljer? = null,
    ): Behandlingsresultat {
        val br = Behandlingsresultat().apply {
            this.behandling = behandling
            behandlingsmåte = Behandlingsmaate.MANUELT
            leggTilRegisteringInfo()
        }

        val medlemskapsperiode = Medlemskapsperiode().apply {
            behandlingsresultat = br
            innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
            fom = periode.start
            tom = periode.endInclusive
            medlemskapstype = Medlemskapstyper.FRIVILLIG
            trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
            bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8_FØRSTE_LEDD_A
        }
        br.addMedlemskapsperiode(medlemskapsperiode)

        val defaultBeregningsregel = if (begrenset) Avgiftsberegningsregel.TJUEFEM_PROSENT_REGEL else Avgiftsberegningsregel.ORDINÆR
        val tap = Trygdeavgiftsperiode(
            periodeFra = periode.start,
            periodeTil = periode.endInclusive,
            trygdeavgiftsbeløpMd = Penger(BigDecimal("1500.00")),
            trygdesats = if (begrenset) null else BigDecimal("6.80"),
            grunnlagMedlemskapsperiode = medlemskapsperiode,
            grunnlagInntekstperiode = lagInntektsperiode(1, periode),
            grunnlagSkatteforholdTilNorge = lagSkatteforhold(periode),
            beregningsregel = beregningsregelOverride ?: defaultBeregningsregel,
            beregningsdetaljer = beregningsdetaljer,
        )

        // Legg til N grunnlag i grunnlagListe
        for (i in 1..antallGrunnlag) {
            val grunnlag = TrygdeavgiftsperiodeGrunnlag(
                trygdeavgiftsperiode = tap,
                medlemskapsperiode = medlemskapsperiode,
                inntektsperiode = if (i == 1) tap.grunnlagInntekstperiode!! else lagInntektsperiode(i, periode),
                skatteforhold = if (i == 1) tap.grunnlagSkatteforholdTilNorge!! else lagSkatteforhold(periode),
            )
            tap.leggTilGrunnlag(grunnlag)
        }

        medlemskapsperiode.trygdeavgiftsperioder.add(tap)

        return br
    }

    private fun lagInntektsperiode(nr: Int, periode: ClosedRange<LocalDate> = PERIODE_2025) = Inntektsperiode().apply {
        fomDato = periode.start
        tomDato = periode.endInclusive
        type = Inntektskildetype.INNTEKT_FRA_UTLANDET
        avgiftspliktigMndInntekt = Penger(BigDecimal("${15000 + nr * 5000}.00"))
        isArbeidsgiversavgiftBetalesTilSkatt = false
    }

    private fun lagSkatteforhold(periode: ClosedRange<LocalDate> = PERIODE_2025) = SkatteforholdTilNorge().apply {
        fomDato = periode.start
        tomDato = periode.endInclusive
        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
    }

    private fun RegistreringsInfo.leggTilRegisteringInfo() {
        registrertDato = Instant.now()
        endretDato = Instant.now()
        endretAv = "test"
    }

    companion object {
        private val PERIODE_2025 = LocalDate.of(2025, 1, 1)..LocalDate.of(2025, 12, 31)
    }
}
