package no.nav.melosys.service.dokument.brev.mapper

import tools.jackson.databind.JsonNode
import tools.jackson.databind.SerializationFeature
import tools.jackson.module.kotlin.jacksonObjectMapper
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import no.nav.melosys.domain.*
import no.nav.melosys.domain.brev.IkkeYrkesaktivBrevbestilling
import no.nav.melosys.domain.kodeverk.Land_iso2
import no.nav.melosys.domain.kodeverk.Mottatteopplysningertyper
import no.nav.melosys.domain.kodeverk.Sakstyper
import no.nav.melosys.domain.kodeverk.begrunnelser.Ikkeyrkesaktivsituasjontype
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsresultattyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsstatus
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstema
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstyper
import no.nav.melosys.domain.kodeverk.lovvalgsbestemmelser.Tilleggsbestemmelser_883_2004
import no.nav.melosys.domain.kodeverk.lovvalgsbestemmelser.trygdeavtale.Lovvalgsbestemmelser_trygdeavtale_ca_qc
import no.nav.melosys.domain.mottatteopplysninger.MottatteOpplysninger
import no.nav.melosys.domain.mottatteopplysninger.SøknadIkkeYrkesaktiv
import no.nav.melosys.domain.mottatteopplysninger.SøknadNorgeEllerUtenforEØS
import no.nav.melosys.domain.mottatteopplysninger.data.Soeknadsland
import no.nav.melosys.exception.FunksjonellException
import no.nav.melosys.service.dokument.DokgenTestData
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.LocalDate

@ExtendWith(MockKExtension::class)
class DokgenMalMapperIkkeYrkesaktivTest {

    @MockK
    private lateinit var mockDokgenMapperDatahenter: DokgenMapperDatahenter

    @MockK
    private lateinit var mockTrygdeavtaleMapper: TrygdeavtaleMapper

    @MockK
    private lateinit var mockOrienteringAnmodningUnntakMapper: OrienteringAnmodningUnntakMapper

    @MockK
    private lateinit var mockOrienteringTilArbeidsgiverOmVedtakMapper: OrienteringTilArbeidsgiverOmVedtakMapper

    @MockK
    private lateinit var mockInnhentingAvInntektsopplysningerMapper: InnhentingAvInntektsopplysningerMapper

    @MockK
    private lateinit var mockInnvilgelseEftaStorbritanniaMapper: InnvilgelseEftaStorbritanniaMapper

    @MockK
    private lateinit var mockInnvilgelseFtrlMapper: InnvilgelseFtrlMapper

    @MockK
    private lateinit var mockÅrsavregningVedtakMapper: ÅrsavregningVedtakMapper

    @MockK
    private lateinit var mockInformasjonTrygdeavgiftMapper: InformasjonTrygdeavgiftMapper

    private lateinit var dokgenMalMapper: DokgenMalMapper

    @BeforeEach
    fun beforEach() {
        dokgenMalMapper = DokgenMalMapper(
            mockDokgenMapperDatahenter,
            mockInnvilgelseFtrlMapper,
            mockInnvilgelseEftaStorbritanniaMapper,
            mockInnhentingAvInntektsopplysningerMapper,
            mockTrygdeavtaleMapper,
            mockOrienteringAnmodningUnntakMapper,
            mockOrienteringTilArbeidsgiverOmVedtakMapper,
            mockÅrsavregningVedtakMapper,
            mockInformasjonTrygdeavgiftMapper
        )
    }

    @Test
    fun `skal mappe dokgenbrev for ikke-yrkesaktiv student`() {
        val behandling = Behandling.forTest {
            id = 1L
            tema = Behandlingstema.IKKE_YRKESAKTIV
            type = Behandlingstyper.FØRSTEGANG
            status = Behandlingsstatus.UNDER_BEHANDLING
            mottatteOpplysninger = MottatteOpplysninger().apply {
                mottatteOpplysningerData =
                    SøknadIkkeYrkesaktiv().apply {
                        ikkeYrkesaktivSituasjontype = Ikkeyrkesaktivsituasjontype.STUDENT
                        soeknadsland = Soeknadsland(listOf(Land_iso2.CA.kode), false)
                    }
            }
            fagsak = Fagsak.forTest()
        }

        val behandlingsresultat = Behandlingsresultat().apply {
            id = 1L
            type = Behandlingsresultattyper.IKKE_FASTSATT
            this.behandling = behandling
            lovvalgsperioder = mutableSetOf(Lovvalgsperiode().apply {
                fom = LocalDate.of(2020, 1, 1)
                tom = LocalDate.of(2021, 2, 1)
                lovvalgsland = Land_iso2.NO
                bestemmelse = Tilleggsbestemmelser_883_2004.FO_883_2004_ART11_2
            })
            innledningFritekst = "innledningFritekst"
            begrunnelseFritekst = "begrunnelseFritekst"
            nyVurderingBakgrunn = "nyVurderingBakgrunn"
        }

        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(any()) } returns behandlingsresultat

        val vedtaksbrev = dokgenMalMapper.lagIkkeYrkesaktivVedtaksbrev(
            IkkeYrkesaktivBrevbestilling.Builder()
                .medPersonMottaker(DokgenTestData.lagPersondata())
                .medPersonDokument(DokgenTestData.lagPersondata())
                .medBehandling(behandling)
                .build()
        )


        vedtaksbrev.toJsonNode.apply {
            get("oppholdsland").asText().shouldBe("Canada")
            get("sakstype").asText().shouldBe("EU_EOS")
            get("artikkel").asText().shouldBe("Rfo. 883/2004 art.11(2)")
            get("bestemmelse").asText().shouldBe("FO_883_2004_ART11_2")
            get("periode").apply {
                get("fom").asText().shouldBe("2020-01-01")
                get("tom").asText().shouldBe("2021-02-01")
            }
            get("innvilgelse").apply {
                get("innledningFritekst").asText().shouldBe("innledningFritekst")
                get("begrunnelseFritekst").asText().shouldBe("begrunnelseFritekst")
                get("nyVurderingBakgrunn").asText().shouldBe("nyVurderingBakgrunn")
            }
            get("ikkeYrkesaktivSituasjontype").asText().shouldBe("STUDENT")
        }

        // vedtaksbrev.toJsonNode.toPrettyString().also(::println)
    }


    @Test
    fun `test at artikkel blir splittet opp riktig fra bestemmelsesbeskrivelsen`() {
        val behandling = Behandling.forTest {
            id = 2L
            tema = Behandlingstema.IKKE_YRKESAKTIV
            type = Behandlingstyper.FØRSTEGANG
            mottatteOpplysninger = MottatteOpplysninger().apply {
                mottatteOpplysningerData =
                    SøknadIkkeYrkesaktiv().apply {
                        soeknadsland = Soeknadsland(listOf(Land_iso2.CA_QC.kode), false)
                    }
            }
            fagsak {
                type = Sakstyper.TRYGDEAVTALE
            }
        }

        val behandlingsresultat = Behandlingsresultat().apply {
            id = 2L
            type = Behandlingsresultattyper.IKKE_FASTSATT
            this.behandling = behandling
            lovvalgsperioder = mutableSetOf(Lovvalgsperiode().apply {
                fom = LocalDate.of(2020, 1, 1)
                tom = LocalDate.of(2021, 2, 1)
                lovvalgsland = Land_iso2.NO
                bestemmelse = Lovvalgsbestemmelser_trygdeavtale_ca_qc.QUE_ART7_3
            })
        }

        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(any()) } returns behandlingsresultat

        val vedtaksbrev = dokgenMalMapper.lagIkkeYrkesaktivVedtaksbrev(
            IkkeYrkesaktivBrevbestilling.Builder()
                .medPersonMottaker(DokgenTestData.lagPersondata())
                .medPersonDokument(DokgenTestData.lagPersondata())
                .medBehandling(behandling)
                .build()
        )


        vedtaksbrev.toJsonNode.apply {
            get("artikkel").asText().shouldBe("artikkel 7 nr. 3")
        }

        // vedtaksbrev.toJsonNode.toPrettyString().also(::println)
    }

    @Test
    fun `gir forståelig feil når mottatteopplysningene ikke er SøknadIkkeYrkesaktiv`() {
        val behandling = Behandling.forTest {
            id = 3L
            tema = Behandlingstema.IKKE_YRKESAKTIV
            type = Behandlingstyper.NY_VURDERING
            mottatteOpplysninger = MottatteOpplysninger().apply {
                type = Mottatteopplysningertyper.SØKNAD_YRKESAKTIVE_NORGE_ELLER_UTENFOR_EØS
                mottatteOpplysningerData = SøknadNorgeEllerUtenforEØS()
            }
            fagsak {
                type = Sakstyper.TRYGDEAVTALE
            }
        }
        every { mockDokgenMapperDatahenter.hentBehandlingsresultat(any()) } returns Behandlingsresultat().apply {
            id = 3L
            this.behandling = behandling
            lovvalgsperioder = mutableSetOf(Lovvalgsperiode().apply {
                fom = LocalDate.of(2020, 1, 1)
                tom = LocalDate.of(2021, 2, 1)
                bestemmelse = Lovvalgsbestemmelser_trygdeavtale_ca_qc.QUE_ART7_3
            })
        }

        shouldThrow<FunksjonellException> {
            dokgenMalMapper.lagIkkeYrkesaktivVedtaksbrev(
                IkkeYrkesaktivBrevbestilling.Builder()
                    .medPersonMottaker(DokgenTestData.lagPersondata())
                    .medPersonDokument(DokgenTestData.lagPersondata())
                    .medBehandling(behandling)
                    .build()
            )
        }.message.shouldContain("Opplysningene passer ikke til behandlingstemaet")
    }


    private val Any.toJsonNode: JsonNode
        get() {
            return jacksonObjectMapper()
                .valueToTree(this)
        }
}
