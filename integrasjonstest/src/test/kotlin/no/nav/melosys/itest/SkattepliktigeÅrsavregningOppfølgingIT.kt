package no.nav.melosys.itest

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.ninjasquad.springmockk.MockkBean
import io.kotest.assertions.assertSoftly
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import no.nav.melosys.Application
import no.nav.melosys.domain.Behandling
import no.nav.melosys.domain.Behandlingsaarsak
import no.nav.melosys.domain.Behandlingsresultat
import no.nav.melosys.domain.Fagsak
import no.nav.melosys.domain.Medlemskapsperiode
import no.nav.melosys.domain.VedtakMetadata
import no.nav.melosys.domain.avgift.Inntektsperiode
import no.nav.melosys.domain.avgift.Penger
import no.nav.melosys.domain.avgift.SkatteforholdTilNorge
import no.nav.melosys.domain.avgift.Trygdeavgiftsperiode
import no.nav.melosys.domain.avgift.Årsavregning
import no.nav.melosys.domain.forTest
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel
import no.nav.melosys.domain.kodeverk.Folketrygdloven_kap2_bestemmelser
import no.nav.melosys.domain.kodeverk.Inntektskildetype
import no.nav.melosys.domain.kodeverk.InnvilgelsesResultat
import no.nav.melosys.domain.kodeverk.Medlemskapstyper
import no.nav.melosys.domain.kodeverk.Saksstatuser
import no.nav.melosys.domain.kodeverk.Sakstemaer
import no.nav.melosys.domain.kodeverk.Sakstyper
import no.nav.melosys.domain.kodeverk.Skatteplikttype
import no.nav.melosys.domain.kodeverk.Trygdedekninger
import no.nav.melosys.domain.kodeverk.Vedtakstyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsaarsaktyper
import no.nav.melosys.domain.Behandlingsmaate
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsresultattyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsstatus
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstema
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstyper
import no.nav.melosys.integrasjon.skattehendelser.SkattehendelserClient
import no.nav.melosys.integrasjon.skattehendelser.Skattepliktig
import no.nav.melosys.integrasjon.skattehendelser.SkattepliktigeRespons
import no.nav.melosys.integrasjon.skattehendelser.ÅrFilter
import no.nav.melosys.repository.BehandlingRepository
import no.nav.melosys.repository.BehandlingsresultatRepository
import no.nav.melosys.repository.FagsakRepository
import no.nav.melosys.saksflyt.ProsessinstansDispatcher
import no.nav.melosys.saksflytapi.ProsessinstansForServiceRepository
import no.nav.melosys.saksflytapi.domain.ProsessStatus
import no.nav.melosys.saksflytapi.domain.ProsessSteg
import no.nav.melosys.saksflytapi.domain.ProsessType
import no.nav.melosys.saksflytapi.domain.Prosessinstans
import no.nav.melosys.service.persondata.PersondataService
import no.nav.melosys.sikkerhet.context.ThreadLocalAccessInfo
import no.nav.security.mock.oauth2.MockOAuth2Server
import no.nav.security.mock.oauth2.token.DefaultOAuth2TokenCallback
import no.nav.security.token.support.spring.test.EnableMockOAuth2Server
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.HttpHeaders
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.kafka.test.context.EmbeddedKafka
import org.springframework.test.annotation.DirtiesContext
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.servlet.HandlerExecutionChain
import tools.jackson.databind.JsonNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.math.BigDecimal
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Hele veien gjennom HTTP-laget og mot ekte database: admin-interceptoren, lazy lasting i
 * lesetransaksjonen, filteret konsumenten bruker og serialiseringen av svaret.
 */
@ActiveProfiles("test")
@SpringBootTest(
    classes = [Application::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT
)
@EmbeddedKafka
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@DirtiesContext
@EnableMockOAuth2Server
@AutoConfigureMockMvc
class SkattepliktigeÅrsavregningOppfølgingIT(
    @Autowired val mockMvc: MockMvc,
    @Autowired val mockOAuth2Server: MockOAuth2Server,
    @Autowired val fagsakRepository: FagsakRepository,
    @Autowired val behandlingRepository: BehandlingRepository,
    @Autowired val behandlingsresultatRepository: BehandlingsresultatRepository,
    @Autowired val prosessinstansRepository: ProsessinstansForServiceRepository,
    @Autowired val jdbcTemplate: JdbcTemplate,
    @Autowired transactionManager: PlatformTransactionManager,
) : OracleTestContainerBase() {

    @MockkBean(relaxed = true)
    private lateinit var prosessinstansDispatcher: ProsessinstansDispatcher

    @MockkBean
    private lateinit var skattehendelserClient: SkattehendelserClient

    // Den konkrete klassen, som i EndreAktoerIdIT: andre bønner injiserer PersondataService direkte.
    @MockkBean(relaxed = true)
    private lateinit var persondataService: PersondataService

    private val transaksjon = TransactionTemplate(transactionManager)

    @Test
    fun `viser utfall, prosess og brev per sak uten fødselsnummer, og endrer ingenting`() {
        val ny = lagSak("MEL-1", AKTØR_NY, avgiftTilNav = true).let { fagsak ->
            lagÅrsavregning(fagsak, Behandlingsstatus.OPPRETTET, Behandlingsaarsaktyper.MELDING_FRA_SKATT).also {
                lagProsess(it, ProsessType.OPPRETT_NY_BEHANDLING_AARSAVREGNING, ProsessStatus.FERDIG, ProsessSteg.SEND_INNHENTINGSBREV_AARSAVREGNING)
                lagProsess(it, ProsessType.OPPRETT_OG_DISTRIBUER_BREV, ProsessStatus.FERDIG, ProsessSteg.DISTRIBUER_JOURNALPOST)
            }
        }
        val åpen = lagSak("MEL-2", AKTØR_ÅPEN, avgiftTilNav = true).let { fagsak ->
            lagÅrsavregning(fagsak, Behandlingsstatus.OPPRETTET, Behandlingsaarsaktyper.MELDING_FRA_SKATT, registrert = FØR_START)
        }
        lagSak("MEL-3", AKTØR_MANGLER, avgiftTilNav = true)
        lagSak("MEL-4", AKTØR_TIL_SKATT, avgiftTilNav = false)
        stubPersoner()
        val endretFør = jdbcTemplate.queryForObject("SELECT MAX(endret_dato) FROM behandling", Timestamp::class.java)

        val svar = hentSvar()

        val rader = svar["rader"].associateBy { it["personId"].asLong() }
        with(rader.getValue(PERSON_NY)) {
            this["saksnummer"].asString() shouldBe "MEL-1"
            this["utfall"].asString() shouldBe "NY_AARSAVREGNING"
            this["behandlingId"].asLong() shouldBe ny.id
            this["prosessStatus"].asString() shouldBe "FERDIG"
            this["brev"].asString() shouldBe "DISTRIBUERT"
            this["antallNyeForAaret"].asInt() shouldBe 1
        }
        with(rader.getValue(PERSON_ÅPEN)) {
            this["utfall"].asString() shouldBe "AAPEN_UENDRET"
            this["behandlingId"].asLong() shouldBe åpen.id
            this["brev"].asString() shouldBe "INGEN_PROSESS"
        }
        rader.getValue(PERSON_MANGLER)["utfall"].asString() shouldBe "MANGLER"
        rader.getValue(PERSON_TIL_SKATT)["utfall"].asString() shouldBe "INGEN_SAK_MED_AVGIFT"
        rader.getValue(PERSON_UTEN_SAK)["utfall"].asString() shouldBe "INGEN_SAK_MED_AVGIFT"
        svar["antallPersoner"].asInt() shouldBe 5
        svar["antallPerUtfall"]["INGEN_SAK_MED_AVGIFT"].asInt() shouldBe 2

        jdbcTemplate.queryForObject("SELECT MAX(endret_dato) FROM behandling", Timestamp::class.java) shouldBe endretFør
    }

    @Test
    fun `svaret på HTTP inneholder personId, men aldri identifikator`() {
        lagSak("MEL-1", AKTØR_MANGLER, avgiftTilNav = true)
        stubPersoner()

        val svar = kall().andExpect(status().isOk).andReturn().response.contentAsString

        svar shouldContain "personId"
        svar shouldNotContain "identifikator"
        svar shouldNotContain AKTØR_MANGLER
        identer.values.forEach { svar shouldNotContain it }
    }

    /** Tjenesten kan ikke bruke runAsSystem her: det tømmer request-konteksten, og afterCompletion kaster. */
    @Test
    fun `kallet bruker systemtoken og lar request-konteksten stå til requesten er ferdig`() {
        var bruktSystemtoken = false
        every { skattehendelserClient.hentSkattepliktige(any(), any(), any()) } answers {
            bruktSystemtoken = ThreadLocalAccessInfo.shouldUseSystemToken()
            SkattepliktigeRespons(ÅR, 0, emptyList())
        }
        val logger = LoggerFactory.getLogger(HandlerExecutionChain::class.java) as Logger
        val logg = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(logg)

        try {
            kall().andExpect(status().isOk)
        } finally {
            logger.detachAppender(logg)
        }

        bruktSystemtoken shouldBe true
        logg.list.map { it.formattedMessage }.shouldBeEmpty()
    }

    @Test
    fun `publisertEtter er påkrevd`() {
        stubPersoner()

        mockMvc.perform(
            get(ENDEPUNKT).param("gjelderAar", ÅR.toString()).header(HttpHeaders.AUTHORIZATION, "Bearer ${maskintoken()}")
        ).andExpect(status().isBadRequest)
    }

    @ParameterizedTest
    @ValueSource(strings = ["2026-10-29T11:49:00Z", "2026-10-29T12:49:00+01:00"])
    fun `publisertEtter med tidssone avvises, for sonen ville blitt forkastet og starttiden feil`(medSone: String) {
        every { skattehendelserClient.hentSkattepliktige(any(), any(), any()) } returns SkattepliktigeRespons(ÅR, 0, emptyList())

        mockMvc.perform(
            get(ENDEPUNKT)
                .param("gjelderAar", ÅR.toString())
                .param("publisertEtter", medSone)
                .header(HttpHeaders.AUTHORIZATION, "Bearer ${maskintoken()}")
        ).andExpect(status().isBadRequest)
            .andReturn().response.contentAsString shouldContain "norsk tid uten tidssone"
    }

    @Test
    fun `publisertEtter med brøkdeler av sekunder virker, for startedAt i jobbstatus har det`() {
        every { skattehendelserClient.hentSkattepliktige(ÅR, ÅrFilter.INNTEKTSAAR, LocalDateTime.parse("2026-10-29T12:49:03.123456")) } returns
            SkattepliktigeRespons(ÅR, 0, emptyList())

        mockMvc.perform(
            get(ENDEPUNKT)
                .param("gjelderAar", ÅR.toString())
                .param("publisertEtter", "2026-10-29T12:49:03.123456")
                .header(HttpHeaders.AUTHORIZATION, "Bearer ${maskintoken()}")
        ).andExpect(status().isOk)
    }

    /** Spring Data-repoet gjør lesetransaksjonen rollback-only, så commit kaster selv om feilen er fanget. */
    @Test
    fun `sak med ugyldige data feiler alene, og den friske saken til personen vises med den egentlige feilen`() {
        lagSak("MEL-1", AKTØR_MANGLER, avgiftTilNav = true)
        lagSak("MEL-2", AKTØR_MANGLER, avgiftTilNav = true)
        jdbcTemplate.update(
            """
            UPDATE behandlingsresultat SET utfall_utpeking = 'UGYLDIG_KODE'
            WHERE behandling_id IN (SELECT id FROM behandling WHERE saksnummer = 'MEL-2')
            """.trimIndent()
        )
        stubPersoner()

        val rader = hentSvar()["rader"].filter { it["personId"].asLong() == PERSON_MANGLER }.associateBy { it["saksnummer"].asString() }

        rader.keys shouldBe setOf("MEL-1", "MEL-2")
        rader.getValue("MEL-1")["utfall"].asString() shouldBe "MANGLER"
        rader.getValue("MEL-2")["utfall"].asString() shouldBe "FEIL_I_OPPSLAG"
        rader.getValue("MEL-2")["feilmelding"].asString() shouldContain "UGYLDIG_KODE"
    }

    @Test
    fun `401 personer gir første side, og nestePersonId henter resten`() {
        every { skattehendelserClient.hentSkattepliktige(any(), any(), any()) } returns SkattepliktigeRespons(
            ÅR, 401, (1L..401L).map { Skattepliktig(ÅR.toString(), "ident-$it", it, START.plusMinutes(1), listOf(ÅR.toString()), 1) }
        )

        val førsteSide = hentSvar()
        val andreSide = hentSvar("fraPersonId" to førsteSide["nestePersonId"].asString())

        førsteSide["rader"].size() shouldBe 400
        førsteSide["antallPersoner"].asInt() shouldBe 400
        førsteSide["antallPersonerTotalt"].asInt() shouldBe 401
        førsteSide["nestePersonId"].asLong() shouldBe 400L

        andreSide["rader"].single()["personId"].asLong() shouldBe 401L
        andreSide["antallPersoner"].asInt() shouldBe 1
        andreSide["antallPersonerTotalt"].asInt() shouldBe 401
        andreSide["nestePersonId"].isNull shouldBe true
    }

    @Test
    fun `publisertFoer filtrerer på siste publisering og står i svaret`() {
        val publisertFoer = START.plusMinutes(30)
        every { skattehendelserClient.hentSkattepliktige(ÅR, ÅrFilter.INNTEKTSAAR, START) } returns SkattepliktigeRespons(
            ÅR, 2,
            listOf(
                Skattepliktig(ÅR.toString(), "ident-1", 1L, publisertFoer.minusMinutes(1), listOf(ÅR.toString()), 1),
                Skattepliktig(ÅR.toString(), "ident-2", 2L, publisertFoer, listOf(ÅR.toString()), 2),
            ),
        )

        val svar = hentSvar("publisertFoer" to publisertFoer.toString())

        // values(): JsonNode.map er en egen metode i Jackson 3 og itererer ikke over arrayet.
        svar["rader"].values().map { it["personId"].asLong() } shouldBe listOf(1L)
        svar["antallPersonerTotalt"].asInt() shouldBe 1
        LocalDateTime.parse(svar["publisertFoer"].asString()) shouldBe publisertFoer
    }

    @Test
    fun `publisertFoer med tidssone avvises med navnet på parameteren`() {
        kall("publisertFoer" to "2026-10-29T11:49:00Z").andExpect(status().isBadRequest)
            .andReturn().response.contentAsString shouldContain "publisertFoer må være norsk tid uten tidssone"
    }

    @Test
    fun `publisertFoer før publisertEtter gir 400`() {
        kall("publisertFoer" to START.minusMinutes(1).toString()).andExpect(status().isBadRequest)
            .andReturn().response.contentAsString shouldContain "må være etter publisertEtter"
    }

    @Test
    fun `operasjonen ligger i admin-gruppa med egen operationId, slik at melosys-console finner den`() {
        val dokumentasjon = mockMvc.perform(get("/api-docs/admin")).andExpect(status().isOk).andReturn().response.contentAsString

        val operasjon = jacksonObjectMapper().readTree(dokumentasjon)["paths"]["$ENDEPUNKT"]["get"]

        operasjon["operationId"].asString() shouldBe "hentSkattehendelseOppfolging"
        assertSoftly(operasjon["description"].asString()) {
            this shouldContain "høyst 400 personer om gangen"
            this shouldContain "`antallPersoner` og `antallPerUtfall` gjelder bare siden"
            this shouldContain "En sak kan komme på to sider"
            this shouldContain "publisert på nytt etter `publisertFoer`, faller derfor ut"
            this shouldContain "Tell rader med `saksnummer` én gang per `saksnummer`, og rader uten `saksnummer` hver for seg"
            this shouldContain "Hver side har én rad per sak. Har to identer samme sak, går en rad med `FEIL_I_OPPSLAG` foran de andre, også over sider"
            this shouldContain "Ellers gjelder raden fra den sist hentede siden"
            this shouldContain "Feilen kan være en ekte tilstand, for eksempel flere åpne årsavregninger for året"
            this shouldContain "En forbigående feil er borte når alle sidene hentes på nytt"
            this shouldContain "`publisertFoer` avgrenser bare hvilke personer som tas med. Utfall og andre felt på radene bruker ikke grensen"
            this shouldContain "så en årsavregning registrert etter `publisertFoer` kan gi `NY_AARSAVREGNING`"
        }
    }


    private val identer = mapOf(
        AKTØR_NY to "11111111111",
        AKTØR_ÅPEN to "22222222222",
        AKTØR_MANGLER to "33333333333",
        AKTØR_TIL_SKATT to "44444444444",
    )

    private fun stubPersoner() {
        val personer = listOf(
            Triple(PERSON_NY, identer.getValue(AKTØR_NY), AKTØR_NY),
            Triple(PERSON_ÅPEN, identer.getValue(AKTØR_ÅPEN), AKTØR_ÅPEN),
            Triple(PERSON_MANGLER, identer.getValue(AKTØR_MANGLER), AKTØR_MANGLER),
            Triple(PERSON_TIL_SKATT, identer.getValue(AKTØR_TIL_SKATT), AKTØR_TIL_SKATT),
            Triple(PERSON_UTEN_SAK, "55555555555", "aktør-uten-sak"),
        )
        personer.forEach { (_, ident, aktør) -> every { persondataService.hentAktørIdForIdent(ident) } returns aktør }
        every { skattehendelserClient.hentSkattepliktige(ÅR, ÅrFilter.INNTEKTSAAR, START) } returns SkattepliktigeRespons(
            ÅR,
            personer.size,
            personer.map { (id, ident, _) -> Skattepliktig(ÅR.toString(), ident, id, START.plusMinutes(1), listOf(ÅR.toString()), 1) },
        )
    }

    private fun kall(vararg ekstra: Pair<String, String>) = mockMvc.perform(
        get(ENDEPUNKT)
            .param("gjelderAar", ÅR.toString())
            .param("publisertEtter", START.toString())
            .apply { ekstra.forEach { (navn, verdi) -> param(navn, verdi) } }
            .header(HttpHeaders.AUTHORIZATION, "Bearer ${maskintoken()}")
    )

    private fun hentSvar(vararg ekstra: Pair<String, String>): JsonNode =
        jacksonObjectMapper().readTree(kall(*ekstra).andExpect(status().isOk).andReturn().response.contentAsString)

    private fun maskintoken(): String = mockOAuth2Server.issueToken(
        "issuer1",
        "test-azp",
        DefaultOAuth2TokenCallback(
            issuerId = "issuer1",
            subject = "test-app-oid",
            audience = listOf("dumbdumb"),
            claims = mapOf(
                "oid" to "test-app-oid",
                "azp_name" to "test-cluster:teammelosys:melosys-console",
                "idtyp" to "app",
                "roles" to listOf("access_as_application"),
            ),
        ),
    ).serialize()

    private fun lagSak(saksnummer: String, aktørId: String, avgiftTilNav: Boolean): Fagsak = transaksjon.execute {
        val fagsak = fagsakRepository.save(
            Fagsak.forTest {
                this.saksnummer = saksnummer
                type = Sakstyper.FTRL
                tema = Sakstemaer.TRYGDEAVGIFT
                status(Saksstatuser.LOVVALG_AVKLART)
                medBruker { this.aktørId = aktørId }
            }
        )
        val vedtatt = behandlingRepository.save(
            Behandling.forTest {
                id = 0L
                this.fagsak = fagsak
                status = Behandlingsstatus.AVSLUTTET
                type = Behandlingstyper.FØRSTEGANG
                tema = Behandlingstema.YRKESAKTIV
            }
        )
        behandlingsresultatRepository.save(lagVedtattResultat(vedtatt, avgiftTilNav))
        fagsak
    }!!

    private fun lagVedtattResultat(behandling: Behandling, avgiftTilNav: Boolean): Behandlingsresultat {
        val resultat = Behandlingsresultat().apply {
            this.behandling = behandling
            behandlingsmåte = Behandlingsmaate.MANUELT
            type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
        }
        resultat.vedtakMetadata = VedtakMetadata().apply {
            vedtaksdato = FØR_START
            vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
            behandlingsresultat = resultat
        }
        val medlemskapsperiode = Medlemskapsperiode().apply {
            behandlingsresultat = resultat
            innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
            fom = LocalDate.of(ÅR, 1, 1)
            tom = LocalDate.of(ÅR, 12, 31)
            medlemskapstype = Medlemskapstyper.FRIVILLIG
            trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
            bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8_FØRSTE_LEDD_A
        }
        resultat.addMedlemskapsperiode(medlemskapsperiode)
        medlemskapsperiode.trygdeavgiftsperioder.add(
            Trygdeavgiftsperiode(
                periodeFra = LocalDate.of(ÅR, 1, 1),
                periodeTil = LocalDate.of(ÅR, 12, 31),
                trygdeavgiftsbeløpMd = Penger(BigDecimal("1500.00")),
                trygdesats = BigDecimal("6.80"),
                grunnlagMedlemskapsperiode = medlemskapsperiode,
                grunnlagInntekstperiode = Inntektsperiode().apply {
                    fomDato = LocalDate.of(ÅR, 1, 1)
                    tomDato = LocalDate.of(ÅR, 12, 31)
                    type = Inntektskildetype.INNTEKT_FRA_UTLANDET
                    avgiftspliktigMndInntekt = Penger(BigDecimal("20000.00"))
                    isArbeidsgiversavgiftBetalesTilSkatt = !avgiftTilNav
                },
                grunnlagSkatteforholdTilNorge = SkatteforholdTilNorge().apply {
                    fomDato = LocalDate.of(ÅR, 1, 1)
                    tomDato = LocalDate.of(ÅR, 12, 31)
                    skatteplikttype = if (avgiftTilNav) Skatteplikttype.IKKE_SKATTEPLIKTIG else Skatteplikttype.SKATTEPLIKTIG
                },
                beregningsregel = Avgiftsberegningsregel.ORDINÆR,
            )
        )
        return resultat
    }

    private fun lagÅrsavregning(
        fagsak: Fagsak,
        status: Behandlingsstatus,
        årsak: Behandlingsaarsaktyper,
        registrert: Instant? = null,
    ): Behandling {
        val behandling = transaksjon.execute {
            val lagret = behandlingRepository.save(
                Behandling.forTest {
                    id = 0L
                    this.fagsak = fagsak
                    this.status = status
                    type = Behandlingstyper.ÅRSAVREGNING
                    tema = Behandlingstema.YRKESAKTIV
                    medBehandlingsårsak(Behandlingsaarsak(årsak, "", LocalDate.now()))
                }
            )
            val resultat = Behandlingsresultat().apply {
                this.behandling = lagret
                behandlingsmåte = Behandlingsmaate.MANUELT
                type = Behandlingsresultattyper.IKKE_FASTSATT
            }
            resultat.årsavregning = Årsavregning(behandlingsresultat = resultat, aar = ÅR)
            behandlingsresultatRepository.save(resultat)
            lagret
        }!!
        registrert?.let {
            jdbcTemplate.update(
                "UPDATE behandling SET registrert_dato = ?, endret_dato = ? WHERE id = ?",
                Timestamp.from(it), Timestamp.from(it), behandling.id,
            )
        }
        return behandling
    }

    private fun lagProsess(behandling: Behandling, type: ProsessType, status: ProsessStatus, steg: ProsessSteg) {
        prosessinstansRepository.save(
            Prosessinstans(
                type = type,
                status = status,
                behandling = behandling,
                sistFullførtSteg = steg,
                registrertDato = LocalDateTime.now(),
                endretDato = LocalDateTime.now(),
            )
        )
    }

    companion object {
        private const val ENDEPUNKT = "/admin/aarsavregninger/saker/skattepliktige/oppfolging"
        private const val ÅR = 2025

        private const val PERSON_NY = 1L
        private const val PERSON_ÅPEN = 2L
        private const val PERSON_MANGLER = 3L
        private const val PERSON_TIL_SKATT = 4L
        private const val PERSON_UTEN_SAK = 5L

        private const val AKTØR_NY = "1000000000001"
        private const val AKTØR_ÅPEN = "1000000000002"
        private const val AKTØR_MANGLER = "1000000000003"
        private const val AKTØR_TIL_SKATT = "1000000000004"

        private val START: LocalDateTime = LocalDateTime.now(ZoneId.of("Europe/Oslo")).minusHours(1).withNano(0)
        private val FØR_START: Instant = START.atZone(ZoneId.of("Europe/Oslo")).toInstant().minusSeconds(3600)
    }
}
