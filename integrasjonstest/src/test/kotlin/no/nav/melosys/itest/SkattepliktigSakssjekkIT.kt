package no.nav.melosys.itest

import com.ninjasquad.springmockk.MockkBean
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import no.nav.melosys.Application
import no.nav.melosys.domain.Behandling
import no.nav.melosys.domain.Behandlingsmaate
import no.nav.melosys.domain.Behandlingsresultat
import no.nav.melosys.domain.Fagsak
import no.nav.melosys.domain.Medlemskapsperiode
import no.nav.melosys.domain.VedtakMetadata
import no.nav.melosys.domain.avgift.Avgiftsberegningsregel
import no.nav.melosys.domain.avgift.Inntektsperiode
import no.nav.melosys.domain.avgift.Penger
import no.nav.melosys.domain.avgift.SkatteforholdTilNorge
import no.nav.melosys.domain.avgift.Trygdeavgiftsperiode
import no.nav.melosys.domain.avgift.TrygdeavgiftsperiodeGrunnlag
import no.nav.melosys.domain.avgift.Årsavregning
import no.nav.melosys.domain.forTest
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
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsresultattyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsstatus
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstema
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstyper
import no.nav.melosys.integrasjon.pdl.dto.identer.Ident
import no.nav.melosys.integrasjon.pdl.dto.identer.IdentGruppe
import no.nav.melosys.integrasjon.skattehendelser.IdentForOppslag
import no.nav.melosys.integrasjon.skattehendelser.PersonoppslagPeriode
import no.nav.melosys.integrasjon.skattehendelser.PersonoppslagPublisering
import no.nav.melosys.integrasjon.skattehendelser.PersonoppslagRad
import no.nav.melosys.integrasjon.skattehendelser.SkattehendelserClient
import no.nav.melosys.repository.BehandlingRepository
import no.nav.melosys.repository.BehandlingsresultatRepository
import no.nav.melosys.repository.FagsakRepository
import no.nav.melosys.saksflyt.ProsessinstansDispatcher
import no.nav.melosys.service.persondata.PersondataService
import no.nav.security.mock.oauth2.MockOAuth2Server
import no.nav.security.mock.oauth2.token.DefaultOAuth2TokenCallback
import no.nav.security.token.support.spring.test.EnableMockOAuth2Server
import org.junit.jupiter.api.Test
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.JsonNodeType
import tools.jackson.databind.node.JsonNodeType.ARRAY
import tools.jackson.databind.node.JsonNodeType.BOOLEAN
import tools.jackson.databind.node.JsonNodeType.NUMBER
import tools.jackson.databind.node.JsonNodeType.OBJECT
import tools.jackson.databind.node.JsonNodeType.STRING
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.math.BigDecimal
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Hele veien gjennom HTTP-laget og mot ekte database: lat lasting av medlemskapsperioder og grunnlagListe i
 * lesetransaksjonen, at én sak som feiler ikke tar med seg de andre, og at svaret aldri har ident.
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
class SkattepliktigSakssjekkIT(
    @Autowired val mockMvc: MockMvc,
    @Autowired val mockOAuth2Server: MockOAuth2Server,
    @Autowired val fagsakRepository: FagsakRepository,
    @Autowired val behandlingRepository: BehandlingRepository,
    @Autowired val behandlingsresultatRepository: BehandlingsresultatRepository,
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
    fun `gir utfall per sak med lat lastede perioder og grunnlag, uten fødselsnummer eller aktør-id, og endrer ingenting`() {
        lagSak("MEL-1", AKTØR_1, sammenslått = false)
        lagSak("MEL-2", AKTØR_2, sammenslått = true)
        stubPersoner()
        val endretFør = jdbcTemplate.queryForObject("SELECT MAX(endret_dato) FROM behandling", Timestamp::class.java)

        val tekst = kall(get(ENDEPUNKT).param("saksnummer", "MEL-1,MEL-2")).andExpect(status().isOk)
            .andReturn().response.contentAsString

        val svar = jacksonObjectMapper().readTree(tekst).associateBy { it["saksnummer"].asString() }
        svar.getValue("MEL-1")["utfall"].asString() shouldBe "IKKE_SKATTEPLIKTIG"
        // grunnlagListe har et skattepliktig skatteforhold, så den må være lastet for at saken skal gå videre.
        with(svar.getValue("MEL-2")) {
            this["utfall"].asString() shouldBe "SKULLE_HATT_AARSAVREGNING"
            this["personIder"].values().map { it.asLong() } shouldBe listOf(PERSON_ID)
            this["perioderForAaret"].single()["publisertForAaret"].asBoolean() shouldBe true
        }
        listOf(FNR_2, AKTØR_1, AKTØR_2).forEach { tekst shouldNotContain it }
        jdbcTemplate.queryForObject("SELECT MAX(endret_dato) FROM behandling", Timestamp::class.java) shouldBe endretFør
    }

    /** WebConfig sin MelosysModule skriver ellers Kodeverk-enumer som `{kode, term}`, mens melosys-console venter strenger. */
    @Test
    fun `hvert felt i svaret har JSON-typen melosys-console venter`() {
        val fagsak = lagSak("MEL-2", AKTØR_2, sammenslått = true)
        val henlagt = lagÅrsavregning(fagsak, Behandlingsresultattyper.HENLEGGELSE)
        stubPersoner(sigrunHarInntektForAaret = true)

        val sak = hentSvar(get(ENDEPUNKT).param("saksnummer", "MEL-2")).single()

        sak.felttyper() shouldBe mapOf(
            "saksnummer" to STRING,
            "gjelderAar" to NUMBER,
            "utfall" to STRING,
            "forklaring" to STRING,
            "nesteSteg" to STRING,
            "personIder" to ARRAY,
            "perioderForAaret" to ARRAY,
            "sigrunHarInntektForAaret" to OBJECT,
            "aarsavregninger" to ARRAY,
            "sisteVedtakMedAvgiftBehandlingId" to NUMBER,
            "sisteVedtakMedAvgiftspliktigPeriodeBehandlingId" to NUMBER,
        )
        sak["utfall"].asString() shouldBe "SKULLE_HATT_AARSAVREGNING"
        sak["personIder"].values().map { it.nodeType } shouldBe listOf(NUMBER)
        sak["perioderForAaret"].single().felttyper() shouldBe mapOf(
            "personId" to NUMBER,
            "fom" to STRING,
            "tom" to STRING,
            "publisertForAaret" to BOOLEAN,
            "sisteHendelseTid" to STRING,
        )
        with(sak["perioderForAaret"].single()) {
            this["fom"].asString() shouldBe "$ÅR-01-01"
            this["tom"].asString() shouldBe "$ÅR-12-31"
            this["sisteHendelseTid"].asString() shouldBe "2026-05-04T03:02:01"
        }
        sak["sigrunHarInntektForAaret"].felttyper() shouldBe mapOf(PERSON_ID.toString() to BOOLEAN)
        sak["aarsavregninger"].single().felttyper() shouldBe mapOf(
            "behandlingId" to NUMBER,
            "behandlingStatus" to STRING,
            "resultattype" to STRING,
        )
        with(sak["aarsavregninger"].single()) {
            this["behandlingId"].asLong() shouldBe henlagt.id
            this["behandlingStatus"].asString() shouldBe "AVSLUTTET"
            this["resultattype"].asString() shouldBe "HENLEGGELSE"
        }
    }

    @Test
    fun `sak med ugyldige data gir FEIL_I_OPPSLAG alene, og neste sak får sin egen transaksjon`() {
        lagSak("MEL-2", AKTØR_2, sammenslått = true)
        lagSak("MEL-3", AKTØR_2, sammenslått = true)
        jdbcTemplate.update(
            """
            UPDATE behandlingsresultat SET utfall_utpeking = 'UGYLDIG_KODE'
            WHERE behandling_id IN (SELECT id FROM behandling WHERE saksnummer = 'MEL-3')
            """.trimIndent()
        )
        stubPersoner()

        val svar = hentSvar(get(ENDEPUNKT).param("saksnummer", "MEL-3,MEL-2")).associateBy { it["saksnummer"].asString() }

        svar.getValue("MEL-3")["utfall"].asString() shouldBe "FEIL_I_OPPSLAG"
        svar.getValue("MEL-3")["forklaring"].asString() shouldContain "UGYLDIG_KODE"
        svar.getValue("MEL-2")["utfall"].asString() shouldBe "SKULLE_HATT_AARSAVREGNING"
    }

    @Test
    fun `kommaseparert og gjentatt saksnummer gir samme svar`() {
        lagSak("MEL-1", AKTØR_1, sammenslått = false)
        lagSak("MEL-2", AKTØR_2, sammenslått = true)
        stubPersoner()

        val kommaseparert = hentSvar(get(ENDEPUNKT).param("saksnummer", "MEL-1,MEL-2"))
        val gjentatt = hentSvar(get(ENDEPUNKT).param("saksnummer", "MEL-1").param("saksnummer", "MEL-2"))

        gjentatt shouldBe kommaseparert
        kommaseparert.values().map { it["saksnummer"].asString() } shouldBe listOf("MEL-1", "MEL-2")
    }

    @Test
    fun `51 saksnumre gir 400`() {
        val saksnumre = (1..51).joinToString(",") { "MEL-$it" }

        kall(get(ENDEPUNKT).param("saksnummer", saksnumre)).andExpect(status().isBadRequest)
            .andReturn().response.contentAsString shouldContain "1 til 50 saksnumre"
    }

    @Test
    fun `saksnummer med fødselsnummer gir 400 uten å gjenta det, mens et vanlig saksnummer gir 200`() {
        lagSak("MEL-1", AKTØR_1, sammenslått = false)
        val fødselsnumre = listOf("12345678901", "23456789012")

        val svar = kall(get(ENDEPUNKT).param("saksnummer", fødselsnumre.joinToString(",")))
            .andReturn().response

        svar.status shouldBe 400
        svar.contentAsString shouldContain "saksnummer kan ikke inneholde fødselsnummer eller aktør-id"
        fødselsnumre.forEach { svar.contentAsString shouldNotContain it }
        kall(get(ENDEPUNKT).param("saksnummer", "MEL-1")).andExpect(status().isOk)
    }

    @Test
    fun `gjelderAar utenfor 2000 til neste år gir 400`() {
        listOf(0, 25, 1999, LocalDate.now().year + 2, 20255).forEach { år ->
            kall(get(ENDEPUNKT).param("saksnummer", "MEL-1"), år).andExpect(status().isBadRequest)
                .andReturn().response.contentAsString shouldContain "gjelderAar må være"
        }
    }

    @Test
    fun `gjelderAar 2000 og neste år gir 200`() {
        lagSak("MEL-1", AKTØR_1, sammenslått = false)

        listOf(2000, LocalDate.now().year + 1).forEach { år ->
            kall(get(ENDEPUNKT).param("saksnummer", "MEL-1"), år).andExpect(status().isOk)
        }
    }

    @Test
    fun `operasjonen ligger i admin-gruppa med egen operationId, slik at melosys-console finner den`() {
        val dokumentasjon = mockMvc.perform(get("/api-docs/admin")).andExpect(status().isOk).andReturn().response.contentAsString

        val operasjon = jacksonObjectMapper().readTree(dokumentasjon)["paths"][ENDEPUNKT]["get"]

        operasjon["operationId"].asString() shouldBe "sjekkSkattepliktigSak"
    }

    private fun JsonNode.felttyper(): Map<String, JsonNodeType> = properties().associate { it.key to it.value.nodeType }

    private fun stubPersoner(sigrunHarInntektForAaret: Boolean? = null) {
        every { persondataService.hentFolkeregisteridenterMedHistorikk(AKTØR_2) } returns
            listOf(Ident(FNR_2, IdentGruppe.FOLKEREGISTERIDENT, false))
        every { skattehendelserClient.slåOppPersoner(ÅR, listOf(IdentForOppslag(FNR_2, true))) } returns listOf(
            PersonoppslagRad(
                personId = PERSON_ID,
                registrertPaaGjeldendeIdent = true,
                sigrunHarInntektForAaret = sigrunHarInntektForAaret,
                perioder = listOf(
                    PersonoppslagPeriode(
                        LocalDate.of(ÅR, 1, 1),
                        LocalDate.of(ÅR, 12, 31),
                        listOf(PersonoppslagPublisering(ÅR.toString(), LocalDateTime.of(2026, 5, 4, 3, 2, 1))),
                    )
                ),
                inntektsaarMedInntekt = listOf(ÅR.toString()),
                inntektsaarSlettet = emptyList(),
            )
        )
    }

    private fun kall(forespørsel: MockHttpServletRequestBuilder, år: Int = ÅR) = mockMvc.perform(
        forespørsel.param("gjelderAar", år.toString()).header(HttpHeaders.AUTHORIZATION, "Bearer ${maskintoken()}")
    )

    private fun hentSvar(forespørsel: MockHttpServletRequestBuilder): JsonNode =
        jacksonObjectMapper().readTree(kall(forespørsel).andExpect(status().isOk).andReturn().response.contentAsString)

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

    private fun lagSak(saksnummer: String, aktørId: String, sammenslått: Boolean): Fagsak = transaksjon.execute {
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
        behandlingsresultatRepository.save(lagVedtattResultat(vedtatt, sammenslått))
        fagsak
    }!!

    private fun lagÅrsavregning(fagsak: Fagsak, resultattype: Behandlingsresultattyper): Behandling = transaksjon.execute {
        val behandling = behandlingRepository.save(
            Behandling.forTest {
                id = 0L
                this.fagsak = fagsak
                status = Behandlingsstatus.AVSLUTTET
                type = Behandlingstyper.ÅRSAVREGNING
                tema = Behandlingstema.YRKESAKTIV
            }
        )
        val resultat = Behandlingsresultat().apply {
            this.behandling = behandling
            behandlingsmåte = Behandlingsmaate.MANUELT
            type = resultattype
        }
        resultat.årsavregning = Årsavregning(behandlingsresultat = resultat, aar = ÅR)
        behandlingsresultatRepository.save(resultat)
        behandling
    }!!

    /**
     * Ikke-skattepliktig etter grunnlagSkatteforholdTilNorge. Med [sammenslått] har grunnlagListe også et
     * skattepliktig skatteforhold, slik 25 %-regelen gir det.
     */
    private fun lagVedtattResultat(behandling: Behandling, sammenslått: Boolean): Behandlingsresultat {
        val resultat = Behandlingsresultat().apply {
            this.behandling = behandling
            behandlingsmåte = Behandlingsmaate.MANUELT
            type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
        }
        resultat.vedtakMetadata = VedtakMetadata().apply {
            vedtaksdato = Instant.parse("2025-02-01T10:00:00Z")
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
        val trygdeavgiftsperiode = Trygdeavgiftsperiode(
            periodeFra = LocalDate.of(ÅR, 1, 1),
            periodeTil = LocalDate.of(ÅR, 12, 31),
            trygdeavgiftsbeløpMd = Penger(BigDecimal("1500.00")),
            trygdesats = BigDecimal("6.80"),
            grunnlagMedlemskapsperiode = medlemskapsperiode,
            grunnlagInntekstperiode = inntekt(),
            grunnlagSkatteforholdTilNorge = skatteforhold(Skatteplikttype.IKKE_SKATTEPLIKTIG),
            beregningsregel = Avgiftsberegningsregel.ORDINÆR,
        )
        if (sammenslått) {
            listOf(Skatteplikttype.SKATTEPLIKTIG, Skatteplikttype.IKKE_SKATTEPLIKTIG).forEach {
                trygdeavgiftsperiode.leggTilGrunnlag(
                    TrygdeavgiftsperiodeGrunnlag(trygdeavgiftsperiode = trygdeavgiftsperiode, inntektsperiode = inntekt(), skatteforhold = skatteforhold(it))
                )
            }
        }
        medlemskapsperiode.trygdeavgiftsperioder.add(trygdeavgiftsperiode)
        return resultat
    }

    private fun inntekt() = Inntektsperiode().apply {
        fomDato = LocalDate.of(ÅR, 1, 1)
        tomDato = LocalDate.of(ÅR, 12, 31)
        type = Inntektskildetype.INNTEKT_FRA_UTLANDET
        avgiftspliktigMndInntekt = Penger(BigDecimal("20000.00"))
        isArbeidsgiversavgiftBetalesTilSkatt = false
    }

    private fun skatteforhold(skatteplikttype: Skatteplikttype) = SkatteforholdTilNorge().apply {
        fomDato = LocalDate.of(ÅR, 1, 1)
        tomDato = LocalDate.of(ÅR, 12, 31)
        this.skatteplikttype = skatteplikttype
    }

    companion object {
        private const val ENDEPUNKT = "/admin/aarsavregninger/saker/skattepliktige/sakssjekk"
        private const val ÅR = 2025
        private const val PERSON_ID = 4592L
        private const val AKTØR_1 = "1000000000001"
        private const val AKTØR_2 = "1000000000002"
        private const val FNR_2 = "22222222222"
    }
}
