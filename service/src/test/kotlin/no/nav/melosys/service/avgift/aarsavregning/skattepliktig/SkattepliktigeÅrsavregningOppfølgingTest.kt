package no.nav.melosys.service.avgift.aarsavregning.skattepliktig

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import no.nav.melosys.domain.Behandling
import no.nav.melosys.domain.Behandlingsresultat
import no.nav.melosys.domain.Fagsak
import no.nav.melosys.domain.forTest
import no.nav.melosys.domain.medlemskapsperiodeForTest
import no.nav.melosys.domain.kodeverk.Aktoersroller
import no.nav.melosys.domain.kodeverk.Saksstatuser
import no.nav.melosys.domain.kodeverk.Sakstemaer
import no.nav.melosys.domain.kodeverk.Sakstyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsaarsaktyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsstatus
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstyper
import no.nav.melosys.domain.medBehandlingsårsakType
import no.nav.melosys.domain.årsavregning
import no.nav.melosys.exception.FunksjonellException
import no.nav.melosys.integrasjon.skattehendelser.SkattehendelserClient
import no.nav.melosys.integrasjon.skattehendelser.Skattepliktig
import no.nav.melosys.integrasjon.skattehendelser.SkattepliktigeRespons
import no.nav.melosys.integrasjon.skattehendelser.ÅrFilter
import no.nav.melosys.saksflytapi.ProsessinstansService
import no.nav.melosys.saksflytapi.domain.ProsessStatus
import no.nav.melosys.saksflytapi.domain.ProsessSteg
import no.nav.melosys.saksflytapi.domain.ProsessType
import no.nav.melosys.saksflytapi.domain.Prosessinstans
import no.nav.melosys.service.avgift.TrygdeavgiftMottakerService
import no.nav.melosys.service.avgift.aarsavregning.GjeldendeBehandlingsresultaterForÅrsavregning
import no.nav.melosys.service.avgift.aarsavregning.SkattepliktigAarsavregningOpprettelseService
import no.nav.melosys.service.avgift.aarsavregning.ÅrsavregningService
import no.nav.melosys.service.behandling.BehandlingService
import no.nav.melosys.service.behandling.BehandlingsresultatService
import no.nav.melosys.service.sak.FagsakService
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.transaction.CannotCreateTransactionException
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionStatus
import org.springframework.transaction.UnexpectedRollbackException
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

class SkattepliktigeÅrsavregningOppfølgingTest {

    private val prosessinstansService = mockk<ProsessinstansService>()
    private val fagsakService = mockk<FagsakService>()
    private val årsavregningService = mockk<ÅrsavregningService>()
    private val trygdeavgiftMottakerService = mockk<TrygdeavgiftMottakerService>()
    private val behandlingsresultatService = mockk<BehandlingsresultatService>()
    private val skattehendelserClient = mockk<SkattehendelserClient>()

    private val opprettelseService = SkattepliktigAarsavregningOpprettelseService(
        prosessinstansService,
        fagsakService,
        mockk<BehandlingService>(),
        behandlingsresultatService,
        årsavregningService,
        trygdeavgiftMottakerService,
    )

    private val transactionManager = mockk<PlatformTransactionManager>(relaxed = true)

    private val service = SkattepliktigeÅrsavregningOppfølging(
        skattehendelserClient,
        opprettelseService,
        prosessinstansService,
        transactionManager,
    )

    private var nesteBehandlingId = 100L

    @Test
    fun `henter med fast årsfilter INNTEKTSAAR og starttiden fra kallet`() {
        stubPersoner()

        service.hentOppfølging(ÅR, PUBLISERT_ETTER)

        verify(exactly = 1) { skattehendelserClient.hentSkattepliktige(ÅR, ÅrFilter.INNTEKTSAAR, PUBLISERT_ETTER) }
    }

    @Test
    fun `årsavregning fra skattehendelse etter starttiden er NY_AARSAVREGNING, med prosess og brev`() {
        val ny = årsavregning(Behandlingsstatus.OPPRETTET, registrert = ETTER)
        stubSak(listOf(ny))
        every { prosessinstansService.hentProsessinstanser(ny.id, any()) } returns listOf(
            prosess(ProsessType.OPPRETT_NY_BEHANDLING_AARSAVREGNING, ProsessStatus.FERDIG, ProsessSteg.SEND_INNHENTINGSBREV_AARSAVREGNING),
            prosess(ProsessType.OPPRETT_OG_DISTRIBUER_BREV, ProsessStatus.FERDIG, ProsessSteg.DISTRIBUER_JOURNALPOST),
        )

        val rad = enRad()

        rad.utfall shouldBe OppfølgingUtfall.NY_AARSAVREGNING
        rad.antallNyeForAaret shouldBe 1
        rad.personId shouldBe PERSON_ID
        rad.saksnummer shouldBe SAK
        rad.behandlingId shouldBe ny.id
        rad.behandlingStatus shouldBe "OPPRETTET"
        rad.prosessStatus shouldBe "FERDIG"
        rad.sistFullfortSteg shouldBe "SEND_INNHENTINGSBREV_AARSAVREGNING"
        rad.brev shouldBe BrevStatus.DISTRIBUERT
    }

    @Test
    fun `starttiden er norsk tid, så en årsavregning registrert 12_30 norsk tid er etter 12_00`() {
        // 11:30 UTC er 12:30 norsk tid 29.10, men før 12:00 hvis starttiden ble lest som UTC.
        stubSak(listOf(årsavregning(Behandlingsstatus.OPPRETTET, registrert = Instant.parse("2026-10-29T11:30:00Z"))))

        enRad().utfall shouldBe OppfølgingUtfall.NY_AARSAVREGNING
    }

    @Test
    fun `årsavregning etter starttiden med annen årsak er ikke NY_AARSAVREGNING`() {
        stubSak(listOf(årsavregning(Behandlingsstatus.OPPRETTET, registrert = ETTER, årsak = Behandlingsaarsaktyper.AUTOMATISK_OPPRETTELSE)))

        val rad = enRad()

        rad.utfall shouldBe OppfølgingUtfall.AAPEN_UENDRET
        rad.antallNyeForAaret shouldBe 0
    }

    @Test
    fun `årsavregning fra skattehendelse før starttiden er ikke NY_AARSAVREGNING`() {
        stubSak(listOf(årsavregning(Behandlingsstatus.OPPRETTET, registrert = FØR)))

        val rad = enRad()

        rad.utfall shouldBe OppfølgingUtfall.AAPEN_UENDRET
        rad.antallNyeForAaret shouldBe 0
    }

    @Test
    fun `to nye åpne for samme år gir FEIL_I_OPPSLAG med antallNyeForAaret 2, og den nyeste vises`() {
        val eldst = årsavregning(Behandlingsstatus.OPPRETTET, registrert = ETTER)
        val nyest = årsavregning(Behandlingsstatus.OPPRETTET, registrert = ETTER.plusSeconds(60))
        stubSak(listOf(eldst, nyest))

        val rad = enRad()

        rad.utfall shouldBe OppfølgingUtfall.FEIL_I_OPPSLAG
        rad.antallNyeForAaret shouldBe 2
        rad.behandlingId shouldBe nyest.id
        rad.feilmelding!! shouldContain "Flere aktive årsavregninger"
    }

    @Test
    fun `ny og eldre åpen for samme år gir FEIL_I_OPPSLAG, for konsumenten kaster på neste hendelse`() {
        val eldre = årsavregning(Behandlingsstatus.OPPRETTET, registrert = FØR)
        val ny = årsavregning(Behandlingsstatus.OPPRETTET, registrert = ETTER)
        stubSak(listOf(eldre, ny))

        val rad = enRad()

        rad.utfall shouldBe OppfølgingUtfall.FEIL_I_OPPSLAG
        rad.antallNyeForAaret shouldBe 1
        rad.behandlingId shouldBe ny.id
        rad.feilmelding!! shouldContain "Flere aktive årsavregninger"
    }

    @Test
    fun `åpen i VURDER_DOKUMENT endret etter starttiden er AAPEN_VURDER_DOKUMENT`() {
        stubSak(listOf(årsavregning(Behandlingsstatus.VURDER_DOKUMENT, registrert = FØR, endret = ETTER)))

        enRad().utfall shouldBe OppfølgingUtfall.AAPEN_VURDER_DOKUMENT
    }

    @Test
    fun `åpen allerede i VURDER_DOKUMENT er AAPEN_UENDRET`() {
        stubSak(listOf(årsavregning(Behandlingsstatus.VURDER_DOKUMENT, registrert = FØR, endret = FØR)))

        enRad().utfall shouldBe OppfølgingUtfall.AAPEN_UENDRET
    }

    @Test
    fun `åpen i OPPRETTET er AAPEN_UENDRET, for konsumenten lar den stå`() {
        stubSak(listOf(årsavregning(Behandlingsstatus.OPPRETTET, registrert = FØR, endret = ETTER)))

        enRad().utfall shouldBe OppfølgingUtfall.AAPEN_UENDRET
    }

    @ParameterizedTest
    @EnumSource(Tidspunkt::class)
    fun `åpen i annen status er AAPEN_ANNEN_STATUS, også når den er endret etter starttiden`(endret: Tidspunkt) {
        stubSak(listOf(årsavregning(Behandlingsstatus.UNDER_BEHANDLING, registrert = FØR, endret = endret.verdi)))

        enRad().utfall shouldBe OppfølgingUtfall.AAPEN_ANNEN_STATUS
    }

    @Test
    fun `sak med avgift uten årsavregning for året er MANGLER, uten behandlingsfelter`() {
        stubSak(emptyList())

        val rad = enRad()

        rad.utfall shouldBe OppfølgingUtfall.MANGLER
        rad.behandlingId.shouldBeNull()
        rad.brev.shouldBeNull()
        rad.hadAvsluttetFraFoer shouldBe false
    }

    @Test
    fun `årsavregning for et annet år teller ikke`() {
        stubSak(listOf(årsavregning(Behandlingsstatus.OPPRETTET, registrert = ETTER, år = ÅR - 1)))

        val rad = enRad()

        rad.utfall shouldBe OppfølgingUtfall.MANGLER
        rad.behandlingId.shouldBeNull()
    }

    @Test
    fun `avsluttet årsavregning fra før gir MANGLER med hadAvsluttetFraFoer, og viser behandlingen`() {
        val avsluttet = årsavregning(Behandlingsstatus.AVSLUTTET, registrert = FØR, endret = FØR)
        stubSak(listOf(avsluttet))

        val rad = enRad()

        rad.utfall shouldBe OppfølgingUtfall.MANGLER
        rad.hadAvsluttetFraFoer shouldBe true
        rad.behandlingId shouldBe avsluttet.id
    }

    @Test
    fun `MANGLER viser ikke prosess og brev fra den gamle årsavregningen, som ikke hører til denne kjøringen`() {
        val avsluttet = årsavregning(Behandlingsstatus.AVSLUTTET, registrert = FØR, endret = FØR)
        stubSak(listOf(avsluttet))
        every { prosessinstansService.hentProsessinstanser(avsluttet.id, any()) } returns listOf(
            prosess(ProsessType.OPPRETT_NY_BEHANDLING_AARSAVREGNING, ProsessStatus.FERDIG, ProsessSteg.SEND_INNHENTINGSBREV_AARSAVREGNING),
            prosess(ProsessType.OPPRETT_OG_DISTRIBUER_BREV, ProsessStatus.FERDIG, ProsessSteg.DISTRIBUER_JOURNALPOST),
        )

        val rad = enRad()

        rad.utfall shouldBe OppfølgingUtfall.MANGLER
        rad.behandlingId shouldBe avsluttet.id
        rad.behandlingStatus shouldBe "AVSLUTTET"
        rad.prosessStatus.shouldBeNull()
        rad.sistFullfortSteg.shouldBeNull()
        rad.brev.shouldBeNull()
    }

    @Test
    fun `ny årsavregning ved siden av en avsluttet viser at konsumenten opprettet en ny`() {
        stubSak(
            listOf(
                årsavregning(Behandlingsstatus.AVSLUTTET, registrert = FØR, endret = FØR),
                årsavregning(Behandlingsstatus.OPPRETTET, registrert = ETTER),
            )
        )

        val rad = enRad()

        rad.utfall shouldBe OppfølgingUtfall.NY_AARSAVREGNING
        rad.hadAvsluttetFraFoer shouldBe true
    }

    @Test
    fun `årsavregning avsluttet etter starttiden var ikke avsluttet fra før`() {
        stubSak(listOf(årsavregning(Behandlingsstatus.AVSLUTTET, registrert = FØR, endret = ETTER)))

        enRad().hadAvsluttetFraFoer shouldBe false
    }

    @Test
    fun `person uten sak med avgift gir én rad uten saksnummer`() {
        stubPersoner(PERSON)
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, IDENT) } returns listOf(lagFagsak(SAK, emptyList()))
        every { årsavregningService.hentGjeldendeBehandlingsresultaterForÅrsavregning(SAK, ÅR) } returns null

        val rad = service.hentOppfølging(ÅR, PUBLISERT_ETTER).rader.single()

        rad.utfall shouldBe OppfølgingUtfall.INGEN_SAK_MED_AVGIFT
        rad.saksnummer.shouldBeNull()
        rad.personId shouldBe PERSON_ID
    }

    @Test
    fun `oppslag som kaster i vurderingen av saken er FEIL_I_OPPSLAG på saken, ikke INGEN_SAK_MED_AVGIFT`() {
        stubPersoner(PERSON)
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, IDENT) } returns listOf(lagFagsak(SAK, emptyList()))
        every { årsavregningService.hentGjeldendeBehandlingsresultaterForÅrsavregning(SAK, ÅR) } throws RuntimeException("oppslag feilet")

        val rad = service.hentOppfølging(ÅR, PUBLISERT_ETTER).rader.single()

        rad.utfall shouldBe OppfølgingUtfall.FEIL_I_OPPSLAG
        rad.saksnummer shouldBe SAK
        rad.feilmelding shouldBe "oppslag feilet"
    }

    @Test
    fun `flere eldre åpne for året gir FEIL_I_OPPSLAG, for konsumenten kaster på neste hendelse`() {
        val eldst = årsavregning(Behandlingsstatus.OPPRETTET, registrert = FØR)
        val nyest = årsavregning(Behandlingsstatus.OPPRETTET, registrert = FØR.plusSeconds(60))
        stubSak(listOf(nyest, eldst))

        val rad = enRad()

        rad.utfall shouldBe OppfølgingUtfall.FEIL_I_OPPSLAG
        rad.saksnummer shouldBe SAK
        rad.behandlingId shouldBe nyest.id
        rad.antallNyeForAaret shouldBe 0
        rad.feilmelding!! shouldContain "Flere aktive årsavregninger"
    }

    @Test
    fun `person der oppslaget feiler gir FEIL_I_OPPSLAG uten saksnummer, og de andre personene vurderes`() {
        val annen = PERSON.copy(identifikator = "22222222222", personId = PERSON_ID + 1)
        stubPersoner(PERSON, annen)
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, IDENT) } throws RuntimeException("PDL svarte ikke")
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, annen.identifikator) } returns emptyList()

        val svar = service.hentOppfølging(ÅR, PUBLISERT_ETTER)

        svar.rader.map { it.personId to it.utfall } shouldContainExactly listOf(
            PERSON_ID to OppfølgingUtfall.FEIL_I_OPPSLAG,
            PERSON_ID + 1 to OppfølgingUtfall.INGEN_SAK_MED_AVGIFT,
        )
        svar.rader.first().saksnummer.shouldBeNull()
    }

    @Test
    fun `rollback-only ved commit beholder radene, for en lesetransaksjon har ingenting å rulle tilbake`() {
        stubPersoner(PERSON)
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, IDENT) } returns listOf(lagFagsak(SAK, emptyList()))
        every { årsavregningService.hentGjeldendeBehandlingsresultaterForÅrsavregning(SAK, ÅR) } throws RuntimeException("ugyldig kode")
        every { transactionManager.commit(any()) } throws UnexpectedRollbackException("rollback-only")

        val rad = service.hentOppfølging(ÅR, PUBLISERT_ETTER).rader.single()

        rad.utfall shouldBe OppfølgingUtfall.FEIL_I_OPPSLAG
        rad.saksnummer shouldBe SAK
        rad.feilmelding shouldBe "ugyldig kode"
    }

    @Test
    fun `transaksjon som ikke kan startes gir FEIL_I_OPPSLAG uten saksnummer, og de andre personene vurderes`() {
        val annen = PERSON.copy(identifikator = "22222222222", personId = PERSON_ID + 1)
        stubPersoner(PERSON, annen)
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, any()) } returns emptyList()
        every { transactionManager.getTransaction(any()) } throws CannotCreateTransactionException("ingen tilkobling") andThen mockk<TransactionStatus>(relaxed = true)

        val svar = service.hentOppfølging(ÅR, PUBLISERT_ETTER)

        svar.rader.map { it.personId to it.utfall } shouldContainExactly listOf(
            PERSON_ID to OppfølgingUtfall.FEIL_I_OPPSLAG,
            PERSON_ID + 1 to OppfølgingUtfall.INGEN_SAK_MED_AVGIFT,
        )
        svar.rader.first().saksnummer.shouldBeNull()
    }

    @Test
    fun `svaret inneholder ikke fødselsnummer, heller ikke i feilmeldinger`() {
        val aktørId = "1234567890123"
        val annen = PERSON.copy(identifikator = "22222222222", personId = PERSON_ID + 1)
        stubPersoner(PERSON, annen)
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, IDENT) } throws
            RuntimeException("PDL: fant ikke $IDENT med aktør $aktørId")
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, annen.identifikator) } returns listOf(lagFagsak(SAK, emptyList()))
        stubTrygdeavgift()
        every { prosessinstansService.hentProsessinstanser(any(), any()) } returns emptyList()

        val json = jacksonObjectMapper().writeValueAsString(service.hentOppfølging(ÅR, PUBLISERT_ETTER))

        json shouldNotContain IDENT
        json shouldNotContain annen.identifikator
        json shouldNotContain aktørId
        json shouldNotContain "identifikator"
        json shouldContain "personId"
    }

    @Test
    fun `sak som to identer gir, tas én gang og står på personen med lavest id`() {
        val annen = PERSON.copy(identifikator = "22222222222", personId = PERSON_ID + 1)
        stubPersoner(annen, PERSON)
        val fagsak = lagFagsak(SAK, emptyList())
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, any()) } returns listOf(fagsak)
        stubTrygdeavgift()

        val svar = service.hentOppfølging(ÅR, PUBLISERT_ETTER)

        svar.rader shouldHaveSize 1
        svar.rader.single().personId shouldBe PERSON_ID
        svar.antallPersoner shouldBe 2
    }

    @Test
    fun `feil hos den andre personen i en delt sak går foran utfallet til den første`() {
        val andre = PERSON.copy(identifikator = "22222222222", personId = PERSON_ID + 1)
        stubPersoner(PERSON, andre)
        stubTrygdeavgift()
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, PERSON.identifikator) } returns listOf(lagFagsak(SAK, emptyList()))
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, andre.identifikator) } returns listOf(lagFagsak(SAK, toÅpne()))

        val svar = service.hentOppfølging(ÅR, PUBLISERT_ETTER)

        val rad = svar.rader.single()
        rad.personId shouldBe andre.personId
        rad.utfall shouldBe OppfølgingUtfall.FEIL_I_OPPSLAG
        rad.feilmelding!! shouldContain "Flere aktive årsavregninger"
        svar.antallPerUtfall[OppfølgingUtfall.FEIL_I_OPPSLAG] shouldBe 1
        svar.antallPerUtfall[OppfølgingUtfall.MANGLER] shouldBe 0
        svar.antallPersoner shouldBe 2
    }

    @Test
    fun `feil hos den første personen i en delt sak står, selv om den andre har utfall`() {
        val andre = PERSON.copy(identifikator = "22222222222", personId = PERSON_ID + 1)
        stubPersoner(PERSON, andre)
        stubTrygdeavgift()
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, PERSON.identifikator) } returns listOf(lagFagsak(SAK, toÅpne()))
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, andre.identifikator) } returns listOf(lagFagsak(SAK, emptyList()))

        val rad = enRad()

        rad.personId shouldBe PERSON_ID
        rad.utfall shouldBe OppfølgingUtfall.FEIL_I_OPPSLAG
    }

    @Test
    fun `to feil i en delt sak gir én rad, på personen med lavest id`() {
        val andre = PERSON.copy(identifikator = "22222222222", personId = PERSON_ID + 1)
        stubPersoner(PERSON, andre)
        stubTrygdeavgift()
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, any()) } answers { listOf(lagFagsak(SAK, toÅpne())) }

        val rad = enRad()

        rad.personId shouldBe PERSON_ID
        rad.utfall shouldBe OppfølgingUtfall.FEIL_I_OPPSLAG
    }

    @Test
    fun `feil som går foran endrer ikke rekkefølgen eller andre rader`() {
        val alle = personer(4)
        stubPersoner(*alle)
        stubTrygdeavgift()
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, alle[0].identifikator) } returns listOf(lagFagsak(SAK, emptyList()))
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, alle[1].identifikator) } returns emptyList()
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, alle[2].identifikator) } returns listOf(lagFagsak(SAK, toÅpne()))
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, alle[3].identifikator) } returns listOf(lagFagsak("MEL-2", emptyList()))

        val svar = service.hentOppfølging(ÅR, PUBLISERT_ETTER)

        svar.rader.map { it.personId to it.utfall } shouldContainExactly listOf(
            2L to OppfølgingUtfall.INGEN_SAK_MED_AVGIFT,
            3L to OppfølgingUtfall.FEIL_I_OPPSLAG,
            4L to OppfølgingUtfall.MANGLER,
        )
    }

    @Test
    fun `antallPerUtfall har alle utfall, også de uten treff`() {
        stubSak(emptyList())

        val tall = service.hentOppfølging(ÅR, PUBLISERT_ETTER).antallPerUtfall

        tall.keys shouldBe OppfølgingUtfall.entries.toSet()
        tall[OppfølgingUtfall.MANGLER] shouldBe 1
        tall[OppfølgingUtfall.NY_AARSAVREGNING] shouldBe 0
    }

    @Test
    fun `400 personer er én side uten nestePersonId`() {
        stubPersoner(*personer(400))
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, any()) } returns emptyList()

        val svar = service.hentOppfølging(ÅR, PUBLISERT_ETTER)

        svar.rader shouldHaveSize 400
        svar.antallPersoner shouldBe 400
        svar.antallPersonerTotalt shouldBe 400
        svar.nestePersonId.shouldBeNull()
    }

    @Test
    fun `401 personer gir første side med 400, og den siste personen slås ikke opp`() {
        val alle = personer(401)
        stubPersoner(*alle)
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, any()) } returns emptyList()

        val svar = service.hentOppfølging(ÅR, PUBLISERT_ETTER)

        svar.rader shouldHaveSize 400
        svar.antallPersoner shouldBe 400
        svar.antallPersonerTotalt shouldBe 401
        svar.nestePersonId shouldBe alle[399].personId
        verify(exactly = 0) { fagsakService.hentFagsakerMedAktør(any(), alle[400].identifikator) }
    }

    @Test
    fun `markøren går gjennom alle sidene uten hull eller dobbel person, også når lista kommer usortert`() {
        val alle = personer(805)
        stubPersoner(*alle.reversedArray())
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, any()) } returns emptyList()

        val sider = generateSequence(service.hentOppfølging(ÅR, PUBLISERT_ETTER)) { forrige ->
            forrige.nestePersonId?.let { service.hentOppfølging(ÅR, PUBLISERT_ETTER, fraPersonId = it) }
        }.toList()

        sider.map { it.antallPersoner } shouldContainExactly listOf(400, 400, 5)
        sider.map { it.antallPersonerTotalt }.toSet() shouldBe setOf(805)
        sider.flatMap { it.rader }.map { it.personId } shouldContainExactly alle.map { it.personId }
        sider.last().nestePersonId.shouldBeNull()
    }

    @Test
    fun `fraPersonId er eksklusiv`() {
        stubPersoner(*personer(3))
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, any()) } returns emptyList()

        val svar = service.hentOppfølging(ÅR, PUBLISERT_ETTER, fraPersonId = 2)

        svar.rader.map { it.personId } shouldContainExactly listOf(3L)
        svar.antallPersoner shouldBe 1
        svar.antallPersonerTotalt shouldBe 3
        svar.fraPersonId shouldBe 2
    }

    @Test
    fun `fraPersonId etter siste person gir tom side, med totalen`() {
        stubPersoner(*personer(3))

        val svar = service.hentOppfølging(ÅR, PUBLISERT_ETTER, fraPersonId = 3)

        svar.rader.shouldBeEmpty()
        svar.antallPersoner shouldBe 0
        svar.antallPersonerTotalt shouldBe 3
        svar.nestePersonId.shouldBeNull()
    }

    @Test
    fun `sak som to identer deler kommer på begge sidene, og tellerne gjelder bare siden`() {
        val alle = personer(401)
        stubPersoner(*alle)
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, any()) } returns emptyList()
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, alle[399].identifikator) } returns listOf(lagFagsak(SAK, emptyList()))
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, alle[400].identifikator) } returns listOf(lagFagsak(SAK, emptyList()))
        stubTrygdeavgift()

        val førsteSide = service.hentOppfølging(ÅR, PUBLISERT_ETTER)
        val andreSide = service.hentOppfølging(ÅR, PUBLISERT_ETTER, fraPersonId = førsteSide.nestePersonId)

        førsteSide.rader.count { it.saksnummer == SAK } shouldBe 1
        andreSide.rader.single().saksnummer shouldBe SAK
        førsteSide.antallPerUtfall[OppfølgingUtfall.MANGLER] shouldBe 1
        førsteSide.antallPerUtfall[OppfølgingUtfall.INGEN_SAK_MED_AVGIFT] shouldBe 399
        andreSide.antallPerUtfall[OppfølgingUtfall.MANGLER] shouldBe 1
        andreSide.antallPerUtfall[OppfølgingUtfall.INGEN_SAK_MED_AVGIFT] shouldBe 0
    }

    @Test
    fun `publisertFoer er eksklusiv og filtrerer på siste publisering, før telling`() {
        val publisertFoer = PUBLISERT_ETTER.plusHours(1)
        val rettFør = PERSON.copy(identifikator = "22222222222", personId = 1, sisteHendelseTid = publisertFoer.minusNanos(1000))
        val påGrensen = PERSON.copy(identifikator = "33333333333", personId = 2, sisteHendelseTid = publisertFoer)
        val publisertPåNytt = PERSON.copy(identifikator = "44444444444", personId = 3, sisteHendelseTid = publisertFoer.plusDays(1))
        stubPersoner(rettFør, påGrensen, publisertPåNytt)
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, any()) } returns emptyList()

        val svar = service.hentOppfølging(ÅR, PUBLISERT_ETTER, publisertFoer = publisertFoer)

        svar.rader.map { it.personId } shouldContainExactly listOf(1L)
        svar.antallPersonerTotalt shouldBe 1
        svar.publisertFoer shouldBe publisertFoer
        verify(exactly = 0) { fagsakService.hentFagsakerMedAktør(any(), påGrensen.identifikator) }
        verify(exactly = 0) { fagsakService.hentFagsakerMedAktør(any(), publisertPåNytt.identifikator) }
    }

    @Test
    fun `publisertFoer virker før sidedelingen, så personer utenfor tidsrommet ikke gir en ekstra side`() {
        val publisertFoer = PUBLISERT_ETTER.plusHours(1)
        val innenfor = personer(400)
        val utenfor = personer(100).map { it.copy(personId = it.personId + 400, sisteHendelseTid = publisertFoer.plusMinutes(1)) }
        stubPersoner(*innenfor, *utenfor.toTypedArray())
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, any()) } returns emptyList()

        val svar = service.hentOppfølging(ÅR, PUBLISERT_ETTER, publisertFoer = publisertFoer)

        svar.antallPersonerTotalt shouldBe 400
        svar.nestePersonId.shouldBeNull()
    }

    @Test
    fun `publisertFoer avgrenser personene, ikke utfallet, så en årsavregning registrert etter grensen er NY_AARSAVREGNING`() {
        stubSak(listOf(årsavregning(Behandlingsstatus.OPPRETTET, registrert = ETTER)))
        val publisertFoer = PUBLISERT_ETTER.plusMinutes(50)

        val rad = service.hentOppfølging(ÅR, PUBLISERT_ETTER, publisertFoer = publisertFoer).rader.single()

        rad.utfall shouldBe OppfølgingUtfall.NY_AARSAVREGNING
    }

    @Test
    fun `publisertFoer avgrenser personene, ikke utfallet, så en endring etter grensen er AAPEN_VURDER_DOKUMENT`() {
        stubSak(listOf(årsavregning(Behandlingsstatus.VURDER_DOKUMENT, registrert = FØR, endret = ETTER)))
        val publisertFoer = PUBLISERT_ETTER.plusMinutes(50)

        val rad = service.hentOppfølging(ÅR, PUBLISERT_ETTER, publisertFoer = publisertFoer).rader.single()

        rad.utfall shouldBe OppfølgingUtfall.AAPEN_VURDER_DOKUMENT
    }

    @Test
    fun `publisertFoer gjelder ikke hadAvsluttetFraFoer, så en årsavregning avsluttet før grensen var ikke avsluttet fra før`() {
        stubSak(listOf(årsavregning(Behandlingsstatus.AVSLUTTET, registrert = FØR, endret = ETTER)))
        val publisertFoer = PUBLISERT_ETTER.plusMinutes(90)

        val rad = service.hentOppfølging(ÅR, PUBLISERT_ETTER, publisertFoer = publisertFoer).rader.single()

        rad.hadAvsluttetFraFoer shouldBe false
    }

    @ParameterizedTest
    @ValueSource(longs = [0, -1])
    fun `publisertFoer som ikke er etter publisertEtter avvises før kallet mot melosys-skattehendelser`(minutter: Long) {
        val feil = shouldThrow<FunksjonellException> {
            service.hentOppfølging(ÅR, PUBLISERT_ETTER, publisertFoer = PUBLISERT_ETTER.plusMinutes(minutter))
        }

        feil.message!! shouldContain "publisertFoer"
        verify(exactly = 0) { skattehendelserClient.hentSkattepliktige(any(), any(), any()) }
    }

    @Test
    fun `tomt svar fra melosys-skattehendelser gir tomt svar`() {
        stubPersoner()

        service.hentOppfølging(ÅR, PUBLISERT_ETTER).rader.shouldBeEmpty()
    }

    @ParameterizedTest
    @EnumSource(BrevTilfelle::class)
    fun `brevstatus følger brevprosessene på behandlingen`(tilfelle: BrevTilfelle) {
        val ny = årsavregning(Behandlingsstatus.OPPRETTET, registrert = ETTER)
        stubSak(listOf(ny))
        every { prosessinstansService.hentProsessinstanser(ny.id, any()) } returns tilfelle.prosesser.map { (status, steg) ->
            prosess(ProsessType.OPPRETT_OG_DISTRIBUER_BREV, status, steg)
        }

        enRad().brev shouldBe tilfelle.forventet
    }

    enum class Tidspunkt(val verdi: Instant) { FØR_START(FØR), ETTER_START(ETTER) }

    enum class BrevTilfelle(val prosesser: List<Pair<ProsessStatus, ProsessSteg?>>, val forventet: BrevStatus) {
        DISTRIBUERT(listOf(ProsessStatus.FERDIG to ProsessSteg.DISTRIBUER_JOURNALPOST), BrevStatus.DISTRIBUERT),
        FEILET(listOf(ProsessStatus.FEILET to ProsessSteg.OPPRETT_OG_JOURNALFØR_BREV), BrevStatus.FEILET),
        FERDIG_UTEN_SISTE_STEG(listOf(ProsessStatus.FERDIG to ProsessSteg.OPPRETT_OG_JOURNALFØR_BREV), BrevStatus.FEILET),
        KLAR(listOf(ProsessStatus.KLAR to null), BrevStatus.PAAGAAR),
        UNDER_BEHANDLING(listOf(ProsessStatus.UNDER_BEHANDLING to null), BrevStatus.PAAGAAR),
        PÅ_VENT(listOf(ProsessStatus.PÅ_VENT to null), BrevStatus.PAAGAAR),
        RESTARTET(listOf(ProsessStatus.RESTARTET to ProsessSteg.OPPRETT_OG_JOURNALFØR_BREV), BrevStatus.PAAGAAR),
        INGEN(emptyList(), BrevStatus.INGEN_PROSESS),
        FEIL_SKJULES_IKKE_AV_ET_ANNET_BREV(
            listOf(ProsessStatus.FERDIG to ProsessSteg.DISTRIBUER_JOURNALPOST, ProsessStatus.FEILET to null),
            BrevStatus.FEILET,
        ),
        PÅGÅENDE_VED_SIDEN_AV_DISTRIBUERT(
            listOf(ProsessStatus.FERDIG to ProsessSteg.DISTRIBUER_JOURNALPOST, ProsessStatus.KLAR to null),
            BrevStatus.PAAGAAR,
        ),
    }

    /** Id 1..antall, med unik ident og publisert i tidsrommet. */
    private fun personer(antall: Int): Array<Skattepliktig> =
        Array(antall) { PERSON.copy(identifikator = "ident-${it + 1}", personId = it + 1L) }

    private fun enRad(): SakOppfølging = service.hentOppfølging(ÅR, PUBLISERT_ETTER).rader.single()

    // Flere åpne for året er en ekte tilstand som gir FEIL_I_OPPSLAG.
    private fun toÅpne(): List<Behandling> = listOf(
        årsavregning(Behandlingsstatus.OPPRETTET, registrert = FØR),
        årsavregning(Behandlingsstatus.OPPRETTET, registrert = FØR),
    )

    private fun stubPersoner(vararg personer: Skattepliktig) {
        every { skattehendelserClient.hentSkattepliktige(ÅR, ÅrFilter.INNTEKTSAAR, PUBLISERT_ETTER) } returns
            SkattepliktigeRespons(ÅR, personer.size, personer.toList())
    }

    private fun stubSak(årsavregninger: List<Behandling>) {
        stubPersoner(PERSON)
        every { fagsakService.hentFagsakerMedAktør(Aktoersroller.BRUKER, IDENT) } returns listOf(lagFagsak(SAK, årsavregninger))
        stubTrygdeavgift()
        every { prosessinstansService.hentProsessinstanser(any(), any()) } returns emptyList()
    }

    private fun stubTrygdeavgift() {
        val behandlingsresultat = Behandlingsresultat.forTest { }
        val nyesteVedtakSomDekkerÅret = Behandlingsresultat.forTest {
            medlemskapsperioder.add(
                medlemskapsperiodeForTest {
                    fom = LocalDate.of(ÅR, 1, 1)
                    tom = LocalDate.of(ÅR, 12, 31)
                }
            )
        }
        every { årsavregningService.hentGjeldendeBehandlingsresultaterForÅrsavregning(any(), ÅR) } returns
            GjeldendeBehandlingsresultaterForÅrsavregning(
                nyesteVedtakSomDekkerÅret,
                sisteBehandlingsresultatMedAvgift = behandlingsresultat,
                sisteÅrsavregning = behandlingsresultat,
            )
        every { trygdeavgiftMottakerService.skalBetalesTilNav(behandlingsresultat) } returns true
    }

    private fun årsavregning(
        status: Behandlingsstatus,
        registrert: Instant,
        endret: Instant = registrert,
        år: Int = ÅR,
        årsak: Behandlingsaarsaktyper = Behandlingsaarsaktyper.MELDING_FRA_SKATT,
    ): Behandling {
        val behandlingId = nesteBehandlingId++
        every { behandlingsresultatService.hentBehandlingsresultat(behandlingId) } returns
            Behandlingsresultat.forTest { årsavregning { aar = år } }
        return Behandling.forTest {
            id = behandlingId
            type = Behandlingstyper.ÅRSAVREGNING
            this.status = status
            registrertDato = registrert
            endretDato = endret
            medBehandlingsårsakType(årsak)
        }
    }

    private fun lagFagsak(saksnummer: String, årsavregninger: List<Behandling>) = Fagsak.forTest {
        this.saksnummer = saksnummer
        type = Sakstyper.FTRL
        tema = Sakstemaer.TRYGDEAVGIFT
        status(Saksstatuser.LOVVALG_AVKLART)
        behandlinger(årsavregninger)
    }

    private fun prosess(type: ProsessType, status: ProsessStatus, steg: ProsessSteg?) = Prosessinstans(
        type = type,
        status = status,
        sistFullførtSteg = steg,
        registrertDato = LocalDateTime.now(),
        endretDato = LocalDateTime.now(),
    )

    companion object {
        const val ÅR = 2025
        const val SAK = "MEL-984615"
        const val IDENT = "11111111111"
        const val PERSON_ID = 4592L
        val PUBLISERT_ETTER: LocalDateTime = LocalDateTime.parse("2026-10-29T12:00:00")
        val FØR: Instant = Instant.parse("2026-10-29T08:00:00Z")
        val ETTER: Instant = Instant.parse("2026-10-29T12:00:00Z")
        val PERSON = Skattepliktig(ÅR.toString(), IDENT, PERSON_ID, PUBLISERT_ETTER.plusMinutes(49), listOf(ÅR.toString()), 1)
    }
}
