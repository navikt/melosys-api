package no.nav.melosys.service.kontroll.feature.ferdigbehandling.kontroll

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import no.nav.melosys.domain.*
import no.nav.melosys.domain.avgift.Trygdeavgiftsperiode
import no.nav.melosys.domain.avgift.forTest
import no.nav.melosys.domain.brev.utkast.UtkastBrev
import no.nav.melosys.domain.dokument.medlemskap.MedlemskapDokument
import no.nav.melosys.domain.dokument.medlemskap.Medlemsperiode
import no.nav.melosys.domain.dokument.medlemskap.Periode
import no.nav.melosys.domain.dokument.organisasjon.OrganisasjonDokument
import no.nav.melosys.domain.dokument.organisasjon.adresse.SemistrukturertAdresse
import no.nav.melosys.domain.kodeverk.*
import no.nav.melosys.domain.kodeverk.Vertslandsavtale_bestemmelser.DET_INTERNASJONALE_BARENTSSEKRETARIATET_ART14
import no.nav.melosys.domain.kodeverk.begrunnelser.Kontroll_begrunnelser
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstema
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstyper
import no.nav.melosys.domain.kodeverk.lovvalgsbestemmelser.Lovvalgbestemmelser_883_2004
import no.nav.melosys.domain.kodeverk.lovvalgsbestemmelser.Lovvalgbestemmelser_konv_efta_storbritannia
import no.nav.melosys.domain.kodeverk.lovvalgsbestemmelser.trygdeavtale.Lovvalgsbestemmelser_trygdeavtale_us
import no.nav.melosys.domain.mottatteopplysninger.MottatteOpplysningerData
import no.nav.melosys.domain.mottatteopplysninger.data.Soeknadsland
import no.nav.melosys.domain.person.Persondata
import no.nav.melosys.exception.KontrolldataFeilType
import no.nav.melosys.service.kontroll.feature.ferdigbehandling.data.*
import no.nav.melosys.service.persondata.PersonopplysningerObjectFactory
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.LocalDate
import java.time.LocalDateTime

class FerdigbehandlingKontrollTest {

    private val DATO: LocalDate = LocalDate.parse("2024-01-01")
    private val FOM = LocalDate.now()
    private val TOM = LocalDate.now().plusMonths(1)
    private val inneværendeÅr = LocalDate.now().year
    private val foregåendeÅr = inneværendeÅr - 1

    @Test
    internal fun utførKontroll_USA_ART5_4PeriodenErMerEnn12Måneder_kontrollfeil() {
        val lovvalgsperiode = Lovvalgsperiode().apply {
            bestemmelse = Lovvalgsbestemmelser_trygdeavtale_us.USA_ART5_4
            fom = DATO
            tom = DATO.plusMonths(12)
        }
        val kontrollData = lagFerdigbehandlingKontrollData(lovvalgsperiode = lovvalgsperiode)

        val kontrollfeil = FerdigbehandlingKontroll.periodeOver12Måneder(kontrollData)


        kontrollfeil.shouldNotBeNull().kode.shouldBe(Kontroll_begrunnelser.MER_ENN_12_MD)
    }

    @Test
    internal fun utførKontroll_USA_ART5_2PeriodenErMerEnn5År_kontrollfeil() {
        val lovvalgsperiode = Lovvalgsperiode().apply {
            bestemmelse = Lovvalgsbestemmelser_trygdeavtale_us.USA_ART5_2
            fom = DATO
            tom = DATO.plusYears(5)
        }
        val kontrollData = lagFerdigbehandlingKontrollData(lovvalgsperiode = lovvalgsperiode)


        val kontrollfeil = FerdigbehandlingKontroll.periodeOverFemÅr(kontrollData)


        kontrollfeil.shouldNotBeNull().kode.shouldBe(Kontroll_begrunnelser.MER_ENN_FEM_ÅR)
    }

    @Test
    internal fun utførKontroll_USA_ART5_6PeriodenErMerEnn5År_ingenKontrollfeil() {
        val lovvalgsperiode = Lovvalgsperiode().apply {
            bestemmelse = Lovvalgsbestemmelser_trygdeavtale_us.USA_ART5_6
            fom = DATO
            tom = DATO.plusYears(5)
        }
        val kontrollData = lagFerdigbehandlingKontrollData(lovvalgsperiode = lovvalgsperiode)


        val kontrollfeil = FerdigbehandlingKontroll.periodeOverFemÅr(kontrollData)


        kontrollfeil.shouldBeNull()
    }

    @Test
    fun `overlappende periode skal gi kontrollfeil uavhengig om det er medlem eller unntaksperiode`() {
        val medlemskapsDokument =
            MedlemskapDokument().apply {
                medlemsperiode = mutableListOf(
                    Medlemsperiode(periode = Periode(LocalDate.now(), LocalDate.now().plusDays(4))).apply {
                        id = 1
                        land = "SWE"
                        status = "GYLD"
                    })
            }

        val lovvalgsperiode = Lovvalgsperiode().apply {
            id = 1
            fom = LocalDate.now()
            tom = LocalDate.now().plusDays(4)
        }
        val kontrollData = lagFerdigbehandlingKontrollData(medlemskapDokument = medlemskapsDokument, lovvalgsperiode = lovvalgsperiode)

        val kontrollfeil = FerdigbehandlingKontroll.overlappendePeriode(kontrollData)

        kontrollfeil.shouldNotBeNull().kode.shouldBe(Kontroll_begrunnelser.OVERLAPPENDE_MEDL_PERIODER)
    }

    @Test
    fun `overlappende periode med forskuddsvis fakturering skal gi advarsel`() {
        val nyeTrygdeavgiftperioder = listOf(
            Trygdeavgiftsperiode.forTest {
                periodeFra = LocalDate.now().plusDays(2)
                periodeTil = LocalDate.now().plusDays(10)
            }
        )

        val tidligereTrygdeavgiftperioder = listOf(
            Trygdeavgiftsperiode.forTest {
                periodeFra = LocalDate.now()
                periodeTil = LocalDate.now().plusDays(10)
            }
        )

        val medlemskapDokument = MedlemskapDokument()

        val kontrollData = lagFerdigbehandlingKontrollData(
            trygdeavgiftperiodeData = TrygdeavgiftsperiodeData(
                nyeTrygdeavgiftperioder,
                tidligereTrygdeavgiftperioder
            ), medlemskapDokument = medlemskapDokument
        )

        val kontrollfeil = FerdigbehandlingKontroll.harOverlappendePeriodeMedForskuddsvisFakturering(kontrollData)

        kontrollfeil.shouldNotBeNull().kode.shouldBe(Kontroll_begrunnelser.OVERLAPPENDE_PERIODE_MED_FORSKUDDSVIS_FAKTURERUNG)
    }

    @Test
    fun `manglende fullmektig, medlem etter vertslandsavtale skal gi advarsel`() {
        val medlemskapDokument = MedlemskapDokument()
        val ikkeOverlappendeMedlemskapsperioder = listOf(
            medlemskapsperiodeForTest {
                fom = LocalDate.now().plusDays(5)
                tom = LocalDate.now().plusDays(10)
                bestemmelse = DET_INTERNASJONALE_BARENTSSEKRETARIATET_ART14
            }
        )

        val kontrollData = lagFerdigbehandlingKontrollData(
            medlemskapDokument = medlemskapDokument,
            medlemskapsperiodeData = MedlemskapsperiodeData(ikkeOverlappendeMedlemskapsperioder, emptyList()),
            fullmektigSomBetalerTrygdeavgift = null,
            trygdeavgiftMottaker = Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
        )

        val kontrollfeil = FerdigbehandlingKontroll.sjekkFullmektigForMedlemEtterVertslandsAvtale(kontrollData)

        kontrollfeil.shouldNotBeNull().kode.shouldBe(Kontroll_begrunnelser.MANGLENDE_FULLMEKTIG_MEDLEM_ETTER_VERTSLANDSAVTALE)
    }

    @Test
    fun `ikke manglende fullmektig, medlem etter vertslandsavtale skal ikke gi advarsel`() {
        val medlemskapDokument = MedlemskapDokument()
        val ikkeOverlappendeMedlemskapsperioder = listOf(
            medlemskapsperiodeForTest {
                fom = LocalDate.now().plusDays(5)
                tom = LocalDate.now().plusDays(10)
                bestemmelse = DET_INTERNASJONALE_BARENTSSEKRETARIATET_ART14
            }
        )



        val kontrollData = lagFerdigbehandlingKontrollData(
            medlemskapDokument = medlemskapDokument,
            medlemskapsperiodeData = MedlemskapsperiodeData(ikkeOverlappendeMedlemskapsperioder, emptyList()),
            fullmektigSomBetalerTrygdeavgift = lagAktoerFullmektigPerson(),
            trygdeavgiftMottaker = Trygdeavgiftmottaker.TRYGDEAVGIFT_BETALES_TIL_NAV
        )

        val kontrollfeil = FerdigbehandlingKontroll.sjekkFullmektigForMedlemEtterVertslandsAvtale(kontrollData)

        kontrollfeil.shouldBeNull()
    }


    @Test
    fun `medlemskapsperioder uten overlapping skal ikke gi kontrollfeil`() {
        val medlemskapsDokument = MedlemskapDokument().apply {
            medlemsperiode = mutableListOf(
                Medlemsperiode(periode = Periode(LocalDate.now(), LocalDate.now().plusDays(4))).apply {
                    id = 1
                    land = "SWE"
                    status = "GYLD"
                }
            )
        }
        val ikkeOverlappendeMedlemskapsperioder = listOf(
            medlemskapsperiodeForTest {
                fom = LocalDate.now().plusDays(5)
                tom = LocalDate.now().plusDays(10)
            }
        )
        val kontrollData = lagFerdigbehandlingKontrollData(
            medlemskapDokument = medlemskapsDokument,
            medlemskapsperiodeData = MedlemskapsperiodeData(ikkeOverlappendeMedlemskapsperioder, emptyList()),
        )


        val kontrollfeil = FerdigbehandlingKontroll.overlappendePeriode(kontrollData)


        kontrollfeil.shouldBeNull()
    }

    @Test
    fun `ingen brevutkast skal gi kontrollfeil`() {
        val kontrollData = lagFerdigbehandlingKontrollData(brevUtkast = emptyList())


        val kontrollfeil = FerdigbehandlingKontroll.åpentUtkastFinnes(kontrollData)


        kontrollfeil.shouldBeNull()
    }

    @Test
    fun `ikke-tom brevutkast liste skal gi kontrollfeil`() {
        val kontrollData = lagFerdigbehandlingKontrollData(brevUtkast = listOf(UtkastBrev(0, 12345, LocalDateTime.now(), "saksbehandler")))


        val kontrollfeil = FerdigbehandlingKontroll.åpentUtkastFinnes(kontrollData)


        kontrollfeil.shouldNotBeNull().run {
            kode.shouldBe(Kontroll_begrunnelser.ÅPENT_UTKAST)
            type.shouldBe(KontrolldataFeilType.FEIL)
            felter.shouldBeEmpty()
        }
    }

    @Test
    fun `storbritannia-konv-lovvalgsbestemmelse brukt for periode før 01-01-2024 skal gi kontrollfeil`() {
        val lovvalgsperiode = Lovvalgsperiode().apply {
            bestemmelse = Lovvalgbestemmelser_konv_efta_storbritannia.KONV_EFTA_STORBRITANNIA_ART14_1
            fom = LocalDate.parse("2023-12-31")
        }
        val kontrollData = lagFerdigbehandlingKontrollData(lovvalgsperiode = lovvalgsperiode)


        val kontrollfeil = FerdigbehandlingKontroll.storbritanniaKonvensjonBruktForTidlig(kontrollData)


        kontrollfeil.shouldNotBeNull().run {
            kode.shouldBe(Kontroll_begrunnelser.STORBRITANNIA_KONV_BRUKT_FOR_TIDLIG)
            type.shouldBe(KontrolldataFeilType.FEIL)
            felter.shouldBeEmpty()
        }
    }

    @Test
    fun `storbritannia-konv-lovvalgsbestemmelse brukt for periode etter 01-01-2024 skal ikke gi kontrollfeil`() {
        val lovvalgsperiode = Lovvalgsperiode().apply {
            bestemmelse = Lovvalgbestemmelser_konv_efta_storbritannia.KONV_EFTA_STORBRITANNIA_ART14_1
            fom = LocalDate.parse("2024-06-01")
        }
        val kontrollData = lagFerdigbehandlingKontrollData(lovvalgsperiode = lovvalgsperiode)


        val kontrollfeil = FerdigbehandlingKontroll.storbritanniaKonvensjonBruktForTidlig(kontrollData)


        kontrollfeil.shouldBeNull()
    }

    @Test
    fun `ikke storbritannia-konv-lovvalgsbestemmelse brukt for periode før 01-01-2024 skal ikke gi kontrollfeil`() {
        val lovvalgsperiode = Lovvalgsperiode().apply {
            bestemmelse = Lovvalgbestemmelser_883_2004.FO_883_2004_ART12_1
            fom = LocalDate.parse("2023-12-31")
        }
        val kontrollData = lagFerdigbehandlingKontrollData(lovvalgsperiode = lovvalgsperiode)


        val kontrollfeil = FerdigbehandlingKontroll.storbritanniaKonvensjonBruktForTidlig(kontrollData)


        kontrollfeil.shouldBeNull()
    }

    @Test
    fun `medlemskapsperioder med overlapping skal gi kontrollfeil`() {
        val medlemskapsDokument = MedlemskapDokument().apply {
            medlemsperiode = mutableListOf(
                Medlemsperiode(periode = Periode(LocalDate.now(), LocalDate.now().plusDays(4))).apply {
                    id = 1
                    land = "SWE"
                    status = "GYLD"
                }
            )
        }
        val overlappendeMedlemskapsperioder = listOf(
            medlemskapsperiodeForTest {
                fom = LocalDate.now().plusDays(1)
                tom = LocalDate.now().plusDays(10)
                bestemmelse = DET_INTERNASJONALE_BARENTSSEKRETARIATET_ART14
            }
        )
        val kontrollData = lagFerdigbehandlingKontrollData(
            medlemskapDokument = medlemskapsDokument,
            medlemskapsperiodeData = MedlemskapsperiodeData(overlappendeMedlemskapsperioder, emptyList()),
        )


        val kontrollfeil = FerdigbehandlingKontroll.overlappendePeriode(kontrollData)


        kontrollfeil.shouldNotBeNull().run {
            kode.shouldBe(Kontroll_begrunnelser.OVERLAPPENDE_MEDL_PERIODER)
            type.shouldBe(KontrolldataFeilType.FEIL)
        }
    }

    @Test
    fun `medlemskapsperioder med overlapping, men som hører til samme fagsak skal ikke gi kontrollfeil`() {
        val medlemskapsDokument = MedlemskapDokument().apply {
            medlemsperiode = mutableListOf(
                Medlemsperiode(periode = Periode(LocalDate.now(), LocalDate.now().plusDays(4))).apply {
                    id = 12345
                    land = "SWE"
                    status = "GYLD"
                }
            )
        }
        val overlappendeMedlemskapsperioder = listOf(
            medlemskapsperiodeForTest {
                fom = LocalDate.now().plusDays(1)
                tom = LocalDate.now().plusDays(10)
            }
        )
        val tidligereMedlemskapsperioder = listOf(
            medlemskapsperiodeForTest {
                fom = LocalDate.now().plusDays(1)
                tom = LocalDate.now().plusDays(10)
                medlPeriodeID = 12345
            }
        )
        val kontrollData = lagFerdigbehandlingKontrollData(
            medlemskapDokument = medlemskapsDokument,
            medlemskapsperiodeData = MedlemskapsperiodeData(overlappendeMedlemskapsperioder, tidligereMedlemskapsperioder),
        )


        val kontrollfeil = FerdigbehandlingKontroll.overlappendePeriode(kontrollData)


        kontrollfeil.shouldBeNull()
    }

    @Test
    fun `tidligere trygdeavgiftsperioder som avsluttes dagen før en ny trygdeavgiftsperiode, skal gi kontrollfeil`() {
        val medlemskapsDokument = MedlemskapDokument().apply {
            medlemsperiode = mutableListOf(
                Medlemsperiode(periode = Periode(LocalDate.now(), LocalDate.now().plusDays(4))).apply {
                    id = 12345
                    land = "SWE"
                    status = "GYLD"
                }
            )
        }

        val nyeTrygdeavgiftperioder = listOf(
            Trygdeavgiftsperiode.forTest {
                periodeFra = LocalDate.now().plusDays(2)
                periodeTil = LocalDate.now().plusDays(10)
            }
        )

        val tidligereTrygdeavgiftperioder = listOf(
            Trygdeavgiftsperiode.forTest {
                periodeFra = LocalDate.now()
                periodeTil = LocalDate.now().plusDays(1)
            }
        )

        val kontrollData = lagFerdigbehandlingKontrollData(
            medlemskapDokument = medlemskapsDokument,
            medlemskapsperiodeData = MedlemskapsperiodeData(emptyList(), emptyList()),
            trygdeavgiftperiodeData = TrygdeavgiftsperiodeData(nyeTrygdeavgiftperioder, tidligereTrygdeavgiftperioder),
        )

        val kontrollfeil = FerdigbehandlingKontroll.direkteForutgåendePeriode(kontrollData)

        kontrollfeil.shouldNotBeNull().run {
            kode.shouldBe(Kontroll_begrunnelser.DIREKTE_FORUTGÅENDE_PERIODE)
            type.shouldBe(KontrolldataFeilType.ADVARSEL)
        }
    }

    @Test
    fun `tidligere trygdeavgiftsperioder som ikke avsluttes dagen før en ny trygdeavgiftsperiode, skal ikke gi kontrollfeil`() {
        val nyeTrygdeavgiftperioder = listOf(Trygdeavgiftsperiode.forTest {
            periodeFra = LocalDate.now().plusDays(3)
            periodeTil = LocalDate.now().plusDays(10)
        }
        )

        val tidligereTrygdeavgiftperioder = listOf(
            Trygdeavgiftsperiode.forTest {
                periodeFra = LocalDate.now()
                periodeTil = LocalDate.now().plusDays(1)
            }
        )

        val kontrollData = lagFerdigbehandlingKontrollData(
            medlemskapsperiodeData = MedlemskapsperiodeData(emptyList(), emptyList()),
            trygdeavgiftperiodeData = TrygdeavgiftsperiodeData(nyeTrygdeavgiftperioder, tidligereTrygdeavgiftperioder),
        )

        val kontrollfeil = FerdigbehandlingKontroll.direkteForutgåendePeriode(kontrollData)

        kontrollfeil.shouldBeNull()
    }

    @Test
    fun `medlemskapsperioder med overlapping, men som ikke hører til samme fagsak skal gi kontrollfeil`() {
        val medlemskapsDokument = MedlemskapDokument().apply {
            medlemsperiode = mutableListOf(
                Medlemsperiode(periode = Periode(LocalDate.now(), LocalDate.now().plusDays(4))).apply {
                    id = 12345
                    land = "SWE"
                    status = "GYLD"
                }
            )
        }

        val overlappendeMedlemskapsperioder = listOf(
            medlemskapsperiodeForTest {
                fom = LocalDate.now().plusDays(1)
                tom = LocalDate.now().plusDays(10)
            }
        )

        val tidligereMedlemskapsperioder = listOf(
            medlemskapsperiodeForTest {
                fom = LocalDate.now().plusDays(1)
                tom = LocalDate.now().plusDays(10)
                medlPeriodeID = 666
            }
        )

        val kontrollData = lagFerdigbehandlingKontrollData(
            medlemskapDokument = medlemskapsDokument,
            medlemskapsperiodeData = MedlemskapsperiodeData(overlappendeMedlemskapsperioder, tidligereMedlemskapsperioder),
        )


        val kontrollfeil = FerdigbehandlingKontroll.overlappendePeriode(kontrollData)

        kontrollfeil.shouldNotBeNull().run {
            kode.shouldBe(Kontroll_begrunnelser.OVERLAPPENDE_MEDL_PERIODER)
            type.shouldBe(KontrolldataFeilType.FEIL)
        }
    }

    @Test
    fun `medlemskapsperioder med overlapping skal gi kontrollfeil med adversel for visse behandlingstema`() {
        val medlemskapsDokument = MedlemskapDokument().apply {
            medlemsperiode = mutableListOf(
                Medlemsperiode(periode = Periode(LocalDate.now(), LocalDate.now().plusDays(4))).apply {
                    id = 1
                    land = "SWE"
                    status = "GYLD"
                }
            )
        }

        val overlappendeMedlemskapsperioder = listOf(
            medlemskapsperiodeForTest {
                fom = LocalDate.now().plusDays(1)
                tom = LocalDate.now().plusDays(10)
            }
        )

        val lovvalgsperiode = Lovvalgsperiode().apply {
            id = 1
            fom = LocalDate.now()
            tom = LocalDate.now().plusDays(4)
            innvilgelsesresultat = InnvilgelsesResultat.AVSLAATT
        }
        val kontrollData = lagFerdigbehandlingKontrollData(
            medlemskapDokument = medlemskapsDokument,
            lovvalgsperiode = lovvalgsperiode,
            behandlingstema = Behandlingstema.UTSENDT_ARBEIDSTAKER,
            medlemskapsperiodeData = MedlemskapsperiodeData(overlappendeMedlemskapsperioder, emptyList()),
        )


        val kontrollfeil = FerdigbehandlingKontroll.overlappendePeriode(kontrollData)


        kontrollfeil.shouldNotBeNull().run {
            kode.shouldBe(Kontroll_begrunnelser.OVERLAPPENDE_MEDL_PERIODER)
            type.shouldBe(KontrolldataFeilType.FEIL)
        }
    }

    @Test
    fun `avslag skal gi kontrollfeil med adversel for visse behandlingstema, dersom overlapper med unntaksperiode`() {
        val medlemskapsDokument = MedlemskapDokument().apply {
            medlemsperiode = mutableListOf(
                Medlemsperiode(periode = Periode(LocalDate.now(), LocalDate.now().plusDays(4))).apply {
                    id = 1
                    land = "SWE"
                    status = "GYLD"
                }
            )
        }
        val lovvalgsperiode = Lovvalgsperiode().apply {
            id = 1
            fom = LocalDate.now()
            tom = LocalDate.now().plusDays(4)
            innvilgelsesresultat = InnvilgelsesResultat.AVSLAATT
        }
        val kontrollData = lagFerdigbehandlingKontrollData(
            medlemskapDokument = medlemskapsDokument,
            lovvalgsperiode = lovvalgsperiode,
            behandlingstema = Behandlingstema.UTSENDT_ARBEIDSTAKER,
        )

        val kontrollfeil = FerdigbehandlingKontroll.overlappendePeriode(kontrollData)

        kontrollfeil.shouldNotBeNull().run {
            kode.shouldBe(Kontroll_begrunnelser.OVERLAPPENDE_UNNTAK_PERIODER)
            type.shouldBe(KontrolldataFeilType.ADVARSEL)
        }
    }


    @Test
    fun `overlappende medlemskapsperiode skal gi kontrollfeil`() {
        val medlemskapsDokument =
            MedlemskapDokument().apply {
                medlemsperiode = mutableListOf(
                    Medlemsperiode(periode = Periode(LocalDate.now(), LocalDate.now().plusDays(4))).apply {
                        id = 1
                        land = "NOR"
                        status = "GYLD"
                    })
            }

        val lovvalgsperiode = Lovvalgsperiode().apply {
            id = 1
            fom = LocalDate.now()
            tom = LocalDate.now().plusDays(4)
        }
        val kontrollData = lagFerdigbehandlingKontrollData(
            medlemskapDokument = medlemskapsDokument,
            lovvalgsperiode = lovvalgsperiode,
        )


        val kontrollfeil = FerdigbehandlingKontroll.overlappendeMedlemskapsperiode(kontrollData)


        kontrollfeil.shouldNotBeNull().kode.shouldBe(Kontroll_begrunnelser.OVERLAPPENDE_MEDLEMSKAPSPERIODER)
    }

    @Test
    fun `overlappende unntaksperiodeperiode skal gi kontrollfeil`() {
        val medlemskapsDokument =
            MedlemskapDokument().apply {
                medlemsperiode = mutableListOf(
                    Medlemsperiode(periode = Periode(LocalDate.now(), LocalDate.now().plusDays(4))).apply {
                        id = 1
                        land = "SWE"
                        status = "GYLD"
                    })
            }

        val lovvalgsperiode = Lovvalgsperiode().apply {
            id = 1
            fom = LocalDate.now()
            tom = LocalDate.now().plusDays(4)
        }
        val kontrollData = lagFerdigbehandlingKontrollData(
            medlemskapDokument = medlemskapsDokument,
            lovvalgsperiode = lovvalgsperiode,
        )


        val kontrollfeil = FerdigbehandlingKontroll.overlappendeUnntaksperiode(kontrollData)


        kontrollfeil.shouldNotBeNull().kode.shouldBe(Kontroll_begrunnelser.OVERLAPPENDE_UNNTAK_PERIODER)
    }

    @Test
    fun `person uten registrert adresse skal gi kontrollfeil`() {
        val kontrollData = lagFerdigbehandlingKontrollData(
            persondata = PersonopplysningerObjectFactory.lagPersonopplysningerUtenAdresser(),
            mottatteOpplysningerData = lagMottatteOpplysningerdata(),
        )


        val kontrollfeil = FerdigbehandlingKontroll.adresseRegistrert(kontrollData)


        kontrollfeil.shouldNotBeNull().kode.shouldBe(Kontroll_begrunnelser.MANGLENDE_REGISTRERTE_ADRESSE_BRUKER)
    }

    @Test
    fun `person med registrert adresse skal ikke gi kontrollfeil`() {
        val kontrollData = lagFerdigbehandlingKontrollData(
            persondata = PersonopplysningerObjectFactory.lagPersonopplysninger(),
            mottatteOpplysningerData = lagMottatteOpplysningerdata(),
        )


        val kontrollfeil = FerdigbehandlingKontroll.adresseRegistrert(kontrollData)


        kontrollfeil.shouldBeNull()

    }

    @Test
    fun `person uten registrert adresse med fullmakt med gyldig adresse skal ikke gi kontrollfeil`() {
        val kontrollData = lagFerdigbehandlingKontrollData(
            persondata = PersonopplysningerObjectFactory.lagPersonopplysningerUtenAdresser(),
            mottatteOpplysningerData = lagMottatteOpplysningerdata(),
            fullmektig = lagAktoerFullmektigPerson(),
            persondataTilFullmektig = PersonopplysningerObjectFactory.lagPersonopplysninger(),
        )


        val kontrollfeil = FerdigbehandlingKontroll.adresseRegistrert(kontrollData)


        kontrollfeil.shouldBeNull()
    }

    @Test
    fun `person uten registrert adresse med fullmektig organisasjon med adresse skal ikke gi kontrollfeil`() {
        val kontrollData = lagFerdigbehandlingKontrollData(
            persondata = PersonopplysningerObjectFactory.lagPersonopplysningerUtenAdresser(),
            mottatteOpplysningerData = lagMottatteOpplysningerdata(),
            fullmektig = lagAktoerFullmektigOrganisasjon(),
            organisasjonDokument = lagOrganisasjonDokument("1111", "Testegate 4", "2222", "Testegate 5"),
        )


        val kontrollfeil = FerdigbehandlingKontroll.adresseRegistrert(kontrollData)


        kontrollfeil.shouldBeNull()
    }

    @Test
    fun `person uten registrert adresse med fullmektig organisasjon uten adresse skal gi kontrollfeil`() {
        val kontrollData = lagFerdigbehandlingKontrollData(
            persondata = PersonopplysningerObjectFactory.lagPersonopplysningerUtenAdresser(),
            mottatteOpplysningerData = lagMottatteOpplysningerdata(),
            fullmektig = lagAktoerFullmektigOrganisasjon(),
            organisasjonDokument = lagOrganisasjonDokument("", "Testegate 4", "", "NO"),
        )


        val kontrollfeil = FerdigbehandlingKontroll.adresseRegistrert(kontrollData)


        kontrollfeil.shouldNotBeNull().kode.shouldBe(Kontroll_begrunnelser.MANGLENDE_REGISTRERTE_ADRESSE_REPRESENTANT)
    }

    @ParameterizedTest
    @EnumSource(
        value = Behandlingstema::class,
        names = ["UTSENDT_ARBEIDSTAKER", "UTSENDT_SELVSTENDIG", "ARBEID_FLERE_LAND", "ARBEID_TJENESTEPERSON_ELLER_FLY"]
    )
    fun `bruker uten adresse med fullmektig person skal gi kontrollfeil`(behandlingstema: Behandlingstema) {
        val kontrollData = lagFerdigbehandlingKontrollData(
            persondata = PersonopplysningerObjectFactory.lagPersonopplysningerUtenAdresser(),
            mottatteOpplysningerData = lagMottatteOpplysningerdata(),
            behandlingstema = behandlingstema,
            fullmektig = lagAktoerFullmektigPerson(),
            persondataTilFullmektig = PersonopplysningerObjectFactory.lagPersonopplysninger(),
        )


        val kontrollfeil = FerdigbehandlingKontroll.brukerAdresseRegistrertNårFullmektigFinnes(kontrollData)


        kontrollfeil.shouldNotBeNull().kode.shouldBe(Kontroll_begrunnelser.MANGLENDE_REGISTRERTE_ADRESSE_BRUKER)
    }

    @Test
    fun `bruker uten adresse med fullmektig organisasjon skal gi kontrollfeil`() {
        val kontrollData = lagFerdigbehandlingKontrollData(
            persondata = PersonopplysningerObjectFactory.lagPersonopplysningerUtenAdresser(),
            mottatteOpplysningerData = lagMottatteOpplysningerdata(),
            behandlingstema = Behandlingstema.UTSENDT_ARBEIDSTAKER,
            fullmektig = lagAktoerFullmektigOrganisasjon(),
            organisasjonDokument = lagOrganisasjonDokument("1111", "Testegate 4", "2222", "Testegate 5"),
        )


        val kontrollfeil = FerdigbehandlingKontroll.brukerAdresseRegistrertNårFullmektigFinnes(kontrollData)


        kontrollfeil.shouldNotBeNull().kode.shouldBe(Kontroll_begrunnelser.MANGLENDE_REGISTRERTE_ADRESSE_BRUKER)
    }

    @Test
    fun `bruker med adresse og fullmektig skal ikke gi kontrollfeil`() {
        val kontrollData = lagFerdigbehandlingKontrollData(
            persondata = PersonopplysningerObjectFactory.lagPersonopplysninger(),
            mottatteOpplysningerData = lagMottatteOpplysningerdata(),
            behandlingstema = Behandlingstema.UTSENDT_ARBEIDSTAKER,
            fullmektig = lagAktoerFullmektigPerson(),
            persondataTilFullmektig = PersonopplysningerObjectFactory.lagPersonopplysninger(),
        )


        val kontrollfeil = FerdigbehandlingKontroll.brukerAdresseRegistrertNårFullmektigFinnes(kontrollData)


        kontrollfeil.shouldBeNull()
    }

    @Test
    fun `bruker uten adresse uten fullmektig skal ikke gi kontrollfeil fordi adresseRegistrert dekker det`() {
        val kontrollData = lagFerdigbehandlingKontrollData(
            persondata = PersonopplysningerObjectFactory.lagPersonopplysningerUtenAdresser(),
            mottatteOpplysningerData = lagMottatteOpplysningerdata(),
            behandlingstema = Behandlingstema.UTSENDT_ARBEIDSTAKER,
        )


        val kontrollfeil = FerdigbehandlingKontroll.brukerAdresseRegistrertNårFullmektigFinnes(kontrollData)


        kontrollfeil.shouldBeNull()
    }

    @ParameterizedTest
    @EnumSource(
        value = Behandlingstema::class,
        names = ["UTSENDT_ARBEIDSTAKER", "UTSENDT_SELVSTENDIG", "ARBEID_FLERE_LAND", "ARBEID_TJENESTEPERSON_ELLER_FLY"],
        mode = EnumSource.Mode.EXCLUDE
    )
    fun `bruker uten adresse med fullmektig og annet behandlingstema skal ikke gi kontrollfeil`(behandlingstema: Behandlingstema) {
        val kontrollData = lagFerdigbehandlingKontrollData(
            persondata = PersonopplysningerObjectFactory.lagPersonopplysningerUtenAdresser(),
            mottatteOpplysningerData = lagMottatteOpplysningerdata(),
            behandlingstema = behandlingstema,
            fullmektig = lagAktoerFullmektigPerson(),
            persondataTilFullmektig = PersonopplysningerObjectFactory.lagPersonopplysninger(),
        )


        val kontrollfeil = FerdigbehandlingKontroll.brukerAdresseRegistrertNårFullmektigFinnes(kontrollData)


        kontrollfeil.shouldBeNull()
    }

    @Test
    fun `innvilget medlemsskapsperiode over 24 måneder med lovvalgsbestemmelse KONV_EFTA_STORBRITANNIA_ART14_1 skal gi kontrollfeil`() {
        val lovvalgsperiode = Lovvalgsperiode().apply {
            id = 1
            fom = LocalDate.now()
            tom = LocalDate.now().plusMonths(25)
            innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
            bestemmelse = Lovvalgbestemmelser_konv_efta_storbritannia.KONV_EFTA_STORBRITANNIA_ART14_1
        }
        val kontrollData = lagFerdigbehandlingKontrollData(
            lovvalgsperiode = lovvalgsperiode,
        )

        val kontrollfeil = FerdigbehandlingKontroll.periodeOver24Mnd(kontrollData)

        kontrollfeil.shouldNotBeNull().kode.shouldBe(Kontroll_begrunnelser.PERIODEN_OVER_24_MD)
    }

    @Test
    fun `avslått medlemsskapsperiode over 24 måneder med lovvalgsbestemmelse KONV_EFTA_STORBRITANNIA_ART14_1 skal ikke gi kontrollfeil`() {
        val lovvalgsperiode = Lovvalgsperiode().apply {
            id = 1
            fom = LocalDate.now()
            tom = LocalDate.now().plusMonths(25)
            innvilgelsesresultat = InnvilgelsesResultat.AVSLAATT
            bestemmelse = Lovvalgbestemmelser_konv_efta_storbritannia.KONV_EFTA_STORBRITANNIA_ART14_1
        }
        val kontrollData = lagFerdigbehandlingKontrollData(
            lovvalgsperiode = lovvalgsperiode,
        )

        val kontrollfeil = FerdigbehandlingKontroll.periodeOver24Mnd(kontrollData)

        kontrollfeil.shouldBeNull()
    }

    @Test
    fun `innvilget medlemsskapsperiode over 24 måneder med lovvalgsbestemmelse KONV_EFTA_STORBRITANNIA_ART16_3 skal ikke gi kontrollfeil`() {
        val lovvalgsperiode = Lovvalgsperiode().apply {
            id = 1
            fom = LocalDate.now()
            tom = LocalDate.now().plusMonths(25)
            innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
            bestemmelse = Lovvalgbestemmelser_konv_efta_storbritannia.KONV_EFTA_STORBRITANNIA_ART16_3
        }

        val kontrollData = lagFerdigbehandlingKontrollData(
            lovvalgsperiode = lovvalgsperiode,
        )

        val kontrollfeil = FerdigbehandlingKontroll.periodeOver24Mnd(kontrollData)

        kontrollfeil.shouldBeNull()
    }

    @Test
    fun `EØS behandling med behandlingstema UTSENDT_SELVSTENDIG og to avklarte virksomheter skal gi kontrollfeil`() {
        val kontrollData = lagFerdigbehandlingKontrollData(
            antallArbeidsgivere = 2,
            behandlingstema = Behandlingstema.UTSENDT_SELVSTENDIG
        )

        val kontrollfeil = FerdigbehandlingKontroll.kunEnAvklartVirksomhet(kontrollData)

        kontrollfeil.shouldNotBeNull().kode.shouldBe(Kontroll_begrunnelser.IKKE_KUN_EN_VIRKSOMHET_BREV)
    }

    @Test
    fun `EØS behandling med behandlingstema UTSENDT_SELVSTENDIG og en avklart virksomhet skal ikke gi kontrollfeil`() {
        val kontrollData = lagFerdigbehandlingKontrollData(
            antallArbeidsgivere = 1,
            behandlingstema = Behandlingstema.UTSENDT_SELVSTENDIG
        )

        val kontrollfeil = FerdigbehandlingKontroll.kunEnAvklartVirksomhet(kontrollData)

        kontrollfeil.shouldBeNull()
    }

    @Test
    fun `EØS behandling med behandlingstema ARBEID_FLERE_LAND og to avklarte virksomheter skal ikke gi kontrollfeil`() {
        val kontrollData = lagFerdigbehandlingKontrollData(
            antallArbeidsgivere = 2,
            behandlingstema = Behandlingstema.ARBEID_FLERE_LAND
        )

        val kontrollfeil = FerdigbehandlingKontroll.kunEnAvklartVirksomhet(kontrollData)

        kontrollfeil.shouldBeNull()
    }

    @Test
    fun `Trygdeavgift med NY_VURDERING og årsavregning skal gi kontrollfeil ved endring tilbake i tid`() {
        val trygdeavgiftsperiode = listOf(
            Trygdeavgiftsperiode.forTest {
                periodeFra = LocalDate.of(foregåendeÅr, 1, 1)
                periodeTil = LocalDate.of(inneværendeÅr, 1, 1)
            }
        )

        val trygdeavgiftsperiodeTidligere = listOf(
            Trygdeavgiftsperiode.forTest {
                periodeFra = LocalDate.of(foregåendeÅr, 6, 1)
                periodeTil = LocalDate.of(inneværendeÅr, 1, 1)
            }
        )

        val kontrollData = lagFerdigbehandlingKontrollData(
            behandlingstyper = Behandlingstyper.NY_VURDERING,
            trygdeavgiftperiodeData = TrygdeavgiftsperiodeData(trygdeavgiftsperiode, emptyList()),
            trygdeavgiftsperioderTidligereBehandling = trygdeavgiftsperiodeTidligere,
            harFattetÅrsavregningPåSak = true
        )


        FerdigbehandlingKontroll.behandlingHarEndretTrygdeavgiftITidligereÅr(kontrollData)
            .shouldNotBeNull()
            .kode.shouldBe(Kontroll_begrunnelser.TRYGDEAVGIFT_ENDRET)
    }

    @Test
    fun `Trygdeavgift med NY_VURDERING kan endres hvis det ikke er en årsavregning på saken`() {
        val trygdeavgiftsperiode = listOf(
            Trygdeavgiftsperiode.forTest {
                periodeFra = LocalDate.of(foregåendeÅr, 1, 1)
                periodeTil = LocalDate.of(inneværendeÅr, 1, 1)
            }
        )

        val trygdeavgiftsperiodeTidligere = listOf(
            Trygdeavgiftsperiode.forTest {
                periodeFra = LocalDate.of(foregåendeÅr, 6, 1)
                periodeTil = LocalDate.of(inneværendeÅr, 1, 1)
            }
        )

        val kontrollData = lagFerdigbehandlingKontrollData(
            behandlingstyper = Behandlingstyper.NY_VURDERING,
            trygdeavgiftperiodeData = TrygdeavgiftsperiodeData(trygdeavgiftsperiode, emptyList()),
            trygdeavgiftsperioderTidligereBehandling = trygdeavgiftsperiodeTidligere,
            harFattetÅrsavregningPåSak = false
        )


        FerdigbehandlingKontroll.behandlingHarEndretTrygdeavgiftITidligereÅr(kontrollData).shouldBeNull()
    }

    @Test
    fun `Trygdeavgift med årsavregning kan endres for tidligere år hvis behandling ikke er NY_VURDERING`() {
        val trygdeavgiftsperiode = listOf(
            Trygdeavgiftsperiode.forTest {
                periodeFra = LocalDate.of(foregåendeÅr, 1, 1)
                periodeTil = LocalDate.of(inneværendeÅr, 1, 1)
            }
        )

        val trygdeavgiftsperiodeTidligere = listOf(
            Trygdeavgiftsperiode.forTest {
                periodeFra = LocalDate.of(foregåendeÅr, 6, 1)
                periodeTil = LocalDate.of(inneværendeÅr, 1, 1)
            }
        )

        val kontrollData = lagFerdigbehandlingKontrollData(
            behandlingstyper = Behandlingstyper.SATSENDRING,
            trygdeavgiftperiodeData = TrygdeavgiftsperiodeData(trygdeavgiftsperiode, emptyList()),
            trygdeavgiftsperioderTidligereBehandling = trygdeavgiftsperiodeTidligere,
            harFattetÅrsavregningPåSak = true
        )


        FerdigbehandlingKontroll.behandlingHarEndretTrygdeavgiftITidligereÅr(kontrollData).shouldBeNull()
    }

    @Test
    fun `EØS Pensjonist med overlappende helseutgift dekkes periode skal gi kontrollfeil`() {
        val behandlingsresultat = Behandlingsresultat.forTest {
            helseutgiftDekkesPeriode {
                fomDato = FOM
                tomDato = TOM
            }
        }

        val behandlingsresultatForTidligereHelsedekkesPeriode = Behandlingsresultat.forTest {
            helseutgiftDekkesPeriode {
                fomDato = FOM
                tomDato = TOM
            }
        }

        val kontrollData = lagFerdigbehandlingKontrollData(
            helseutgiftDekkesPeriodeData = HelseutgiftDekkesPeriodeData(
                nyeHelseutgiftDekkesPerioder = behandlingsresultat.helseutgiftDekkesPerioder.toList(),
                tidligereHelseutgiftDekkesPerioder = behandlingsresultatForTidligereHelsedekkesPeriode.helseutgiftDekkesPerioder.toList()
            ),
        )


        val kontrollfeil = FerdigbehandlingKontroll.overlappendePeriodeEøsPensjonist(kontrollData)


        kontrollfeil.shouldNotBeNull().kode.shouldBe(Kontroll_begrunnelser.OVERLAPPENDE_HELSEUTGIFT_DEKKES_PERIODE)
    }

    @Test
    fun `EØS Pensjonist med overlappende MEDL periode skal gi kontrollfeil`() {
        val medlemskapsDokument =
            MedlemskapDokument().apply {
                medlemsperiode = mutableListOf(
                    Medlemsperiode(periode = Periode(FOM, TOM.plusDays(4))).apply {
                        id = 1
                        land = "SWE"
                        status = "GYLD"
                    })
            }

        val behandlingsresultat = Behandlingsresultat.forTest {
            helseutgiftDekkesPeriode {
                fomDato = FOM
                tomDato = TOM
            }
        }

        val kontrollData = lagFerdigbehandlingKontrollData(
            medlemskapDokument = medlemskapsDokument,
            helseutgiftDekkesPeriodeData = HelseutgiftDekkesPeriodeData(nyeHelseutgiftDekkesPerioder = behandlingsresultat.helseutgiftDekkesPerioder.toList()),
        )


        val kontrollfeil = FerdigbehandlingKontroll.overlappendePeriodeEøsPensjonist(kontrollData)


        kontrollfeil.shouldNotBeNull().kode.shouldBe(Kontroll_begrunnelser.OVERLAPPENDE_MEDL_PERIODER)
    }

    @Test
    fun `EØS Pensjonist når trygdeavgiftperiode(r) overlapper med trygdeavgiftperiode(r) fra perioder i MEDL skal gi advarsel`() {
        val behandlingsresultat = Behandlingsresultat.forTest {
            behandling {
                tema = Behandlingstema.PENSJONIST
                fagsak {
                    saksnummer = "test"
                    tema = Sakstemaer.TRYGDEAVGIFT
                    status = Saksstatuser.OPPRETTET
                    type = Sakstyper.EU_EOS
                }
            }
            helseutgiftDekkesPeriode {
                fomDato = FOM
                tomDato = TOM
                trygdeavgiftsperiode {
                    periodeFra = FOM
                    periodeTil = TOM
                }
            }
        }

        val tidligereTrygdeavgiftsperioderIkkeEøsPensjonist = listOf(
            Trygdeavgiftsperiode.forTest {
                periodeFra = FOM
                periodeTil = TOM
            }
        )

        val kontrollData = lagFerdigbehandlingKontrollData(
            trygdeavgiftperiodeData = TrygdeavgiftsperiodeData(
                nyeTrygdeavgiftsperioder = behandlingsresultat.eøsPensjonistTrygdeavgiftsperioder.toList(),
                tidligereTrygdeavgiftsperioderIkkeEøsPensjonist = tidligereTrygdeavgiftsperioderIkkeEøsPensjonist
            ),
            erEøsPensjonist = behandlingsresultat.hentBehandling().erEøsPensjonist()
        )


        val kontrollfeil = FerdigbehandlingKontroll.harOverlappendePeriodeMedForskuddsvisFakturering(kontrollData)


        kontrollfeil.shouldNotBeNull().kode.shouldBe(Kontroll_begrunnelser.OVERLAPPENDE_PERIODE_MED_FORSKUDDSVIS_FAKTURERUNG)
    }

    @Test
    fun `Trygdeavgiftsperioder fra tidliger kalenderår og ny vurdering skal gi kontrollfeil`() {
        val fomTidligereKalenderår = FOM.minusYears(1)
        val behandlingsresultat = Behandlingsresultat.forTest {
            helseutgiftDekkesPeriode {
                fomDato = fomTidligereKalenderår
                tomDato = TOM
                trygdeavgiftsperiode {
                    periodeFra = fomTidligereKalenderår
                    periodeTil = TOM
                }
            }
        }

        val tidligereTrygdeavgiftsperioderIkkeEøsPensjonist = listOf(
            Trygdeavgiftsperiode.forTest {
                periodeFra = FOM
                periodeTil = TOM
            }
        )

        val kontrollData = lagFerdigbehandlingKontrollData(
            trygdeavgiftperiodeData = TrygdeavgiftsperiodeData(
                nyeTrygdeavgiftsperioder = behandlingsresultat.eøsPensjonistTrygdeavgiftsperioder.toList(),
                tidligereTrygdeavgiftsperioderIkkeEøsPensjonist = tidligereTrygdeavgiftsperioderIkkeEøsPensjonist
            ),
            behandlingstyper = Behandlingstyper.NY_VURDERING,
            skalIkkeHaTrygdeavgiftTidligereÅr = true
        )


        val kontrollfeil = FerdigbehandlingKontroll.harTrygdeavgiftForTidligereÅr(kontrollData)


        kontrollfeil.shouldNotBeNull().kode.shouldBe(Kontroll_begrunnelser.TRYGDEAVGIFT_ÅRSSKIFTE)
    }

    private fun lagAktoerFullmektigOrganisasjon(): Aktoer {
        val aktoer = Aktoer()
        aktoer.rolle = Aktoersroller.FULLMEKTIG
        aktoer.orgnr = "123456789"
        return aktoer
    }

    private fun lagAktoerFullmektigPerson(): Aktoer {
        val aktoer = Aktoer()
        aktoer.rolle = Aktoersroller.FULLMEKTIG
        aktoer.personIdent = "12345678911"
        return aktoer
    }

    private fun lagOrganisasjonDokument(
        forretningsPostnr: String,
        forretningsGatenavn: String,
        postadressePostnr: String,
        postadresseLand: String
    ): OrganisasjonDokument {
        val forretningsadresse = SemistrukturertAdresse().apply {
            adresselinje1 = forretningsGatenavn
            postnr = forretningsPostnr
            poststed = "Forretningspoststed"
            landkode = "NO"
            gyldighetsperiode = no.nav.melosys.domain.dokument.felles.Periode(
                LocalDate.now().minusDays(1),
                LocalDate.now().plusDays(1)
            )
        }
        val postadresse = SemistrukturertAdresse().apply {
            adresselinje1 = "Postgatenavn"
            postnr = postadressePostnr
            poststed = "Postpoststed"
            landkode = postadresseLand
            gyldighetsperiode = no.nav.melosys.domain.dokument.felles.Periode(
                LocalDate.now().minusDays(1),
                LocalDate.now().plusDays(1)
            )
        }
        val organisasjonsDetaljer = OrganisasjonsDetaljerTestFactory.builder()
            .forretningsadresse(forretningsadresse)
            .postadresse(postadresse)
            .build()
        return OrganisasjonDokumentTestFactory.builder()
            .organisasjonsDetaljer(organisasjonsDetaljer)
            .build()
    }

    private fun lagMottatteOpplysningerdata(): MottatteOpplysningerData {
        val mottatteOpplysningerData = MottatteOpplysningerData()
        mottatteOpplysningerData.soeknadsland = Soeknadsland(listOf("AT"), false)
        return mottatteOpplysningerData
    }


    private fun lagFerdigbehandlingKontrollData(
        medlemskapDokument: MedlemskapDokument? = null,
        helseutgiftDekkesPeriodeData: HelseutgiftDekkesPeriodeData? = null,
        persondata: Persondata = PersonopplysningerObjectFactory.lagPersonopplysninger(),
        mottatteOpplysningerData: MottatteOpplysningerData? = null,
        lovvalgsperiode: Lovvalgsperiode? = null,
        opprinneligLovvalgsperiode: Lovvalgsperiode? = null,
        saksopplysningerData: SaksopplysningerData? = null,
        behandlingstema: Behandlingstema? = null,
        fullmektig: Aktoer? = null,
        organisasjonDokument: OrganisasjonDokument? = null,
        persondataTilFullmektig: Persondata? = null,
        medlemskapsperiodeData: MedlemskapsperiodeData? = null,
        brevUtkast: List<UtkastBrev> = emptyList(),
        antallArbeidsgivere: Int = 1,
        trygdeavgiftperiodeData: TrygdeavgiftsperiodeData? = null,
        trygdeavgiftMottaker: Trygdeavgiftmottaker? = null,
        fullmektigSomBetalerTrygdeavgift: Aktoer? = null,
        trygdeavgiftsperioderTidligereBehandling: List<Trygdeavgiftsperiode> = emptyList(),
        behandlingstyper: Behandlingstyper? = null,
        harFattetÅrsavregningPåSak: Boolean? = null,
        erEøsPensjonist: Boolean = false,
        skalIkkeHaTrygdeavgiftTidligereÅr: Boolean = false
    ) = FerdigbehandlingKontrollData(
        medlemskapDokument,
        helseutgiftDekkesPeriodeData,
        persondata,
        mottatteOpplysningerData,
        lovvalgsperiode,
        opprinneligLovvalgsperiode,
        saksopplysningerData,
        behandlingstema,
        fullmektig,
        organisasjonDokument,
        persondataTilFullmektig,
        medlemskapsperiodeData,
        brevUtkast,
        antallArbeidsgivere,
        trygdeavgiftperiodeData,
        trygdeavgiftMottaker,
        fullmektigSomBetalerTrygdeavgift,
        trygdeavgiftsperioderTidligereBehandling,
        behandlingstyper,
        harFattetÅrsavregningPåSak,
        erEøsPensjonist,
        skalIkkeHaTrygdeavgiftTidligereÅr
    )
}
