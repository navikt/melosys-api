package no.nav.melosys.itest

import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.optional.shouldBePresent
import io.kotest.matchers.shouldBe
import no.nav.melosys.domain.*
import no.nav.melosys.domain.kodeverk.*
import no.nav.melosys.domain.kodeverk.behandlinger.*
import no.nav.melosys.repository.BehandlingsresultatRepository
import no.nav.melosys.repository.FagsakRepository
import no.nav.melosys.saksflytapi.domain.ProsessType
import no.nav.melosys.service.avgift.aarsavregning.ikkeskattepliktig.ÅrsavregningIkkeSkattepliktigeFinner
import no.nav.melosys.service.avgift.aarsavregning.ikkeskattepliktig.ÅrsavregningIkkeSkattepliktigeProsessGenerator
import no.nav.melosys.sikkerhet.context.ThreadLocalAccessInfo
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneOffset

class ÅrsavregningIkkeSkattepliktigeIT(
    @Autowired private val årsavregningIkkeSkattepliktigeFinner: ÅrsavregningIkkeSkattepliktigeFinner,
    @Autowired private val fagsakRepository: FagsakRepository,
    @Autowired private val behandlingsresultatRepository: BehandlingsresultatRepository,
    @Autowired private val årsavregningIkkeSkattepliktigeProsessGenerator: ÅrsavregningIkkeSkattepliktigeProsessGenerator
) : MockServerTestBaseWithProsessManager() {

    @Nested
    @DisplayName("Prosessgenerering")
    inner class Prosessgenerering {
        @Test
        fun `skal opprette årsavregningsbehandling via prosessinstans når sak oppfyller krav`() {
            val sakSomOppfyllerKrav = "MEL-OPPFYLLER-KRAV"

            lagBehandlingsresultat {
                behandling {
                    tema = Behandlingstema.YRKESAKTIV
                    status = Behandlingsstatus.AVSLUTTET
                    fagsak {
                        saksnummer = sakSomOppfyllerKrav
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                        // Innhentingsbrevet (MELOSYS-8122) sendes til bruker, så saken må ha en bruker-aktør
                        // med et gyldig (mock-kjent) fnr slik at PDL-oppslag i OPPRETT_OPPGAVE og brevsending løser opp.
                        medBruker { aktørId = TEST_FNR }
                    }
                }
                medlemskapsperioder.clear() // TODO, finn en mer elegant måte for dette (Vi vil overstyre kun fom tom under)
                medlemskapsperiode {
                    innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                    fom = FOM.minusYears(1) // Test at periode kan starte før
                    tom = TOM.plusYears(1) // Test at periode kan slutte etter
                    medlemskapstype = Medlemskapstyper.PLIKTIG
                    trygdedekning = Trygdedekninger.FULL_DEKNING_FTRL
                    bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_1
                    trygdeavgiftsperiode {
                        periodeFra = FOM.minusYears(1)
                        periodeTil = TOM.plusYears(1)
                        trygdeavgiftsbeløpMd = BigDecimal(500.0)
                        trygdesats = BigDecimal(50)
                        grunnlagSkatteforholdTilNorge {
                            skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                        }
                    }
                }

                type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            }

            prosessinstansTestManager.executeAndWait(
                mapOf(
                    ProsessType.OPPRETT_NY_BEHANDLING_AARSAVREGNING to 1,
                    // SEND_INNHENTINGSBREV_AARSAVREGNING-steget sender automatisk innhentingsbrev (MELOSYS-8122),
                    // som oppretter en egen OPPRETT_OG_DISTRIBUER_BREV-prosessinstans per mottaker.
                    ProsessType.OPPRETT_OG_DISTRIBUER_BREV to 1
                )
            ) {
                // unngår problem med dobbelt registrering av siden dette også registreres i finnSakerOgLagProsessinstanser
                ThreadLocalAccessInfo.afterExecuteProcess(randomUUID)
                årsavregningIkkeSkattepliktigeProsessGenerator.finnSakerOgLagProsessinstanser(
                    dryrun = false,
                    antallFeilFørStopAvJob = 0,
                    fomDato = FOM,
                    tomDato = TOM,
                )
                ThreadLocalAccessInfo.beforeExecuteProcess(randomUUID, "steg")
            }

            fagsakRepository.findBySaksnummer(sakSomOppfyllerKrav)
                .shouldBePresent().run {
                    withClue("Skal ha både førstegangsbehandling og årsavregning") {
                        behandlinger.shouldHaveSize(2)
                    }

                    val årsavregningsbehandling = behandlinger
                        .firstOrNull { it.type == Behandlingstyper.ÅRSAVREGNING }
                        .shouldNotBeNull()

                    behandlingsresultatRepository.findById(årsavregningsbehandling.id)
                        .shouldBePresent()
                        .årsavregning.shouldNotBeNull()
                        .aar shouldBe ÅRSAVREGNING_ÅR
                }
        }
    }

    @Nested
    @DisplayName("Grunnleggende filtrering")
    inner class GrunnleggendeFiltrering {
        @Test
        fun `skal finne sak som oppfyller krav`() {
            val sakSomOppfyllerKrav = "MEL-OPPFYLLER-KRAV"

            lagBehandlingsresultat {
                behandling {
                    status = Behandlingsstatus.AVSLUTTET
                    fagsak {
                        saksnummer = sakSomOppfyllerKrav
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            }

            val sakerMedBehandlinger = årsavregningIkkeSkattepliktigeFinner.finnSakerMedBehandlinger(FOM, TOM)

            sakerMedBehandlinger.filter { it.sak.saksnummer == sakSomOppfyllerKrav }
                .shouldHaveSize(1)
                .single()
                .sak.saksnummer shouldBe sakSomOppfyllerKrav
        }

        @Test
        fun `skal finne sak med fastsatt årsavregning for året før, registrert i året`() {
            val sakSomOppfyllerKrav = "MEL-FASTSATT-ÅRET-FØR"

            lagBehandlingsresultat {
                behandling {
                    status = Behandlingsstatus.AVSLUTTET
                    fagsak {
                        saksnummer = sakSomOppfyllerKrav
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            }

            lagFastsattÅrsavregning(sakSomOppfyllerKrav, ÅRSAVREGNING_ÅR - 1)

            årsavregningIkkeSkattepliktigeFinner.finnSakerMedBehandlinger(FOM, TOM)
                .filter { it.sak.saksnummer == sakSomOppfyllerKrav }
                .shouldHaveSize(1)
        }

        @Test
        fun `skal ikke finne sak med fastsatt årsavregning for året`() {
            val sakSomIkkeOppfyllerKrav = "MEL-FASTSATT-ÅRET"

            lagBehandlingsresultat {
                behandling {
                    status = Behandlingsstatus.AVSLUTTET
                    fagsak {
                        saksnummer = sakSomIkkeOppfyllerKrav
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            }

            lagFastsattÅrsavregning(sakSomIkkeOppfyllerKrav, ÅRSAVREGNING_ÅR)

            årsavregningIkkeSkattepliktigeFinner.finnSakerMedBehandlinger(FOM, TOM)
                .filter { it.sak.saksnummer == sakSomIkkeOppfyllerKrav }
                .shouldBeEmpty()
        }

        private fun lagFastsattÅrsavregning(saksnummer: String, år: Int) =
            lagBehandlingsresultat {
                årsavregning {
                    aar = år
                }
                behandling {
                    type = Behandlingstyper.ÅRSAVREGNING
                    status = Behandlingsstatus.AVSLUTTET
                    fagsak {
                        this.saksnummer = saksnummer
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                medlemskapsperioder.clear()
                type = Behandlingsresultattyper.FASTSATT_TRYGDEAVGIFT
            }
    }

    @Nested
    @DisplayName("Skattepliktvurdering")
    inner class Skattepliktvurdering {
        /**
         * Scenario: En sak har to vurderinger (behandlinger):
         *   1. Første behandling: IKKE_SKATTEPLIKTIG (eldre)
         *   2. Andre behandling: SKATTEPLIKTIG (nyere)
         *
         * Forventet: Saken skal IKKE inkluderes i årsavregning fordi den nyeste
         * vurderingen har skattepliktig status. Årsavregning for ikke-skattepliktige
         * skal kun gjelde for saker hvor den gjeldende statusen er ikke-skattepliktig.
         */
        @Test
        fun `skal ikke finne sak når nyeste vurdering endrer til skattepliktig`() {
            val sakSomIkkeOppfyllerKrav = "MEL-OPPFYLLER-IKKE-KRAV"

            // Første vurdering: IKKE_SKATTEPLIKTIG
            lagBehandlingsresultat {
                behandling {
                    type = Behandlingstyper.FØRSTEGANG
                    status = Behandlingsstatus.AVSLUTTET
                    fagsak {
                        saksnummer = sakSomIkkeOppfyllerKrav
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                medlemskapsperiode {
                    innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                    fom = FOM.minusYears(1)
                    tom = TOM
                    medlemskapstype = Medlemskapstyper.FRIVILLIG
                    trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
                    bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8_FØRSTE_LEDD_A
                    trygdeavgiftsperiode {
                        trygdeavgiftsbeløpMd = BigDecimal(500.0)
                        trygdesats = BigDecimal(50)
                        grunnlagSkatteforholdTilNorge {
                            skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                        }
                    }
                }
                type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            }

            // Andre vurdering: SKATTEPLIKTIG (nyere - denne gjelder nå)
            lagBehandlingsresultat {
                behandling {
                    type = Behandlingstyper.FØRSTEGANG
                    status = Behandlingsstatus.AVSLUTTET
                    fagsak {
                        saksnummer = sakSomIkkeOppfyllerKrav
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                medlemskapsperiode {
                    innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                    fom = FOM.minusYears(1)
                    tom = TOM
                    medlemskapstype = Medlemskapstyper.FRIVILLIG
                    trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
                    bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8_FØRSTE_LEDD_A
                    trygdeavgiftsperiode {
                        trygdeavgiftsbeløpMd = BigDecimal(500.0)
                        trygdesats = BigDecimal(50)
                        grunnlagSkatteforholdTilNorge {
                            skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                        }
                    }
                }
                type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            }


            val sakerMedBehandlinger = årsavregningIkkeSkattepliktigeFinner.finnSakerMedBehandlinger(FOM, TOM)

            // Verifiser at saken IKKE ble funnet
            sakerMedBehandlinger.filter { it.sak.saksnummer == sakSomIkkeOppfyllerKrav }
                .shouldBeEmpty()
        }

        /**
         * Scenario: En sak har to vurderinger (behandlinger):
         *   1. Første behandling: SKATTEPLIKTIG (eldre)
         *   2. Andre behandling: IKKE_SKATTEPLIKTIG (nyere)
         *
         * Forventet: Saken skal inkluderes i årsavregning fordi den nyeste vurderingen
         * har ikke-skattepliktig status. Dette demonstrerer at logikken kun sjekker
         * gjeldende status, ikke historikk.
         */
        @Test
        fun `skal finne sak når nyeste vurdering endrer til ikke-skattepliktig`() {
            val sakSomOppfyllerKrav = "MEL-OPPFYLLER-KRAV"

            // Første vurdering: SKATTEPLIKTIG (eldre)
            lagBehandlingsresultat {
                behandling {
                    status = Behandlingsstatus.AVSLUTTET
                    type = Behandlingstyper.FØRSTEGANG
                    fagsak {
                        saksnummer = sakSomOppfyllerKrav
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                medlemskapsperiode {
                    innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                    fom = FOM.minusYears(1)
                    tom = TOM
                    medlemskapstype = Medlemskapstyper.FRIVILLIG
                    trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
                    bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8_FØRSTE_LEDD_A
                    trygdeavgiftsperiode {
                        trygdeavgiftsbeløpMd = BigDecimal(500.0)
                        trygdesats = BigDecimal(50)
                        grunnlagSkatteforholdTilNorge {
                            skatteplikttype = Skatteplikttype.SKATTEPLIKTIG
                        }
                    }
                }
                type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            }

            // Andre vurdering: IKKE_SKATTEPLIKTIG (nyere - denne gjelder nå)
            lagBehandlingsresultat {
                behandling {
                    status = Behandlingsstatus.AVSLUTTET
                    type = Behandlingstyper.FØRSTEGANG
                    fagsak {
                        saksnummer = sakSomOppfyllerKrav
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                medlemskapsperiode {
                    innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                    fom = FOM.minusYears(1)
                    tom = TOM
                    medlemskapstype = Medlemskapstyper.FRIVILLIG
                    trygdedekning = Trygdedekninger.FTRL_2_9_FØRSTE_LEDD_C_HELSE_PENSJON
                    bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_8_FØRSTE_LEDD_A
                    trygdeavgiftsperiode {
                        trygdeavgiftsbeløpMd = BigDecimal(500.0)
                        trygdesats = BigDecimal(50)
                        grunnlagSkatteforholdTilNorge {
                            skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                        }
                    }
                }
                type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            }

            val sakerMedBehandlinger = årsavregningIkkeSkattepliktigeFinner.finnSakerMedBehandlinger(FOM, TOM)

            // Verifiser at saken ble funnet
            sakerMedBehandlinger.filter { it.sak.saksnummer == sakSomOppfyllerKrav }
                .shouldHaveSize(1)
                .single()
                .sak.saksnummer shouldBe sakSomOppfyllerKrav
        }
    }

    @Nested
    @DisplayName("Nyeste vedtak dekker året")
    inner class NyesteVedtakDekkerÅret {
        @Test
        fun `skal ikke finne sak når nyeste vedtak har kuttet perioden før året`() {
            val sakSomIkkeOppfyllerKrav = "MEL-KUTTET-FØR-ÅRET"

            // Eldre vedtak: ikke-skattepliktig periode som dekker året
            lagBehandlingsresultat {
                behandling {
                    status = Behandlingsstatus.AVSLUTTET
                    fagsak {
                        saksnummer = sakSomIkkeOppfyllerKrav
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                vedtakMetadata {
                    vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                    vedtaksdato = VEDTAKSDATO_ELDST
                }
                medlemskapsperioder.clear()
                medlemskapsperiode {
                    innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                    fom = FOM.minusYears(1)
                    tom = TOM
                    medlemskapstype = Medlemskapstyper.PLIKTIG
                    trygdedekning = Trygdedekninger.FULL_DEKNING_FTRL
                    bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_1
                    trygdeavgiftsperiode {
                        periodeFra = FOM.minusYears(1)
                        periodeTil = TOM
                        trygdeavgiftsbeløpMd = BigDecimal(500.0)
                        trygdesats = BigDecimal(50)
                        grunnlagSkatteforholdTilNorge {
                            skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                        }
                    }
                }
            }

            // Nyere vedtak (ny vurdering eller delvis opphør): perioden slutter før året
            lagBehandlingsresultat {
                behandling {
                    status = Behandlingsstatus.AVSLUTTET
                    fagsak {
                        saksnummer = sakSomIkkeOppfyllerKrav
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                vedtakMetadata {
                    vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
                    vedtaksdato = VEDTAKSDATO_NYEST
                }
                medlemskapsperioder.clear()
                medlemskapsperiode {
                    innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                    fom = FOM.minusYears(1)
                    tom = FOM.minusDays(1)
                    medlemskapstype = Medlemskapstyper.PLIKTIG
                    trygdedekning = Trygdedekninger.FULL_DEKNING_FTRL
                    bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_1
                    trygdeavgiftsperiode {
                        periodeFra = FOM.minusYears(1)
                        periodeTil = FOM.minusDays(1)
                        trygdeavgiftsbeløpMd = BigDecimal(500.0)
                        trygdesats = BigDecimal(50)
                        grunnlagSkatteforholdTilNorge {
                            skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                        }
                    }
                }
            }

            årsavregningIkkeSkattepliktigeFinner.finnSakerMedBehandlinger(FOM, TOM)
                .filter { it.sak.saksnummer == sakSomIkkeOppfyllerKrav }
                .shouldBeEmpty()
        }
    }

    @Nested
    @DisplayName("Årsavregningsstatus")
    inner class Årsavregningsstatus {
        @Test
        fun `skal ikke finne sak med automatisk opprettet årsavregning for samme år`() {
            val sakSomIkkeOppfyllerKrav = "MEL-OPPFYLLER-IKKE-KRAV"

            lagBehandlingsresultat {
                behandling {
                    type = Behandlingstyper.FØRSTEGANG
                    status = Behandlingsstatus.AVSLUTTET
                    fagsak {
                        saksnummer = sakSomIkkeOppfyllerKrav
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            }

            lagBehandlingsresultat {
                årsavregning {
                    aar = ÅRSAVREGNING_ÅR
                }
                behandling {
                    type = Behandlingstyper.ÅRSAVREGNING
                    status = Behandlingsstatus.OPPRETTET
                    medBehandlingsårsakType(Behandlingsaarsaktyper.AUTOMATISK_OPPRETTELSE)
                    fagsak {
                        saksnummer = sakSomIkkeOppfyllerKrav
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            }


            val sakerMedBehandlinger = årsavregningIkkeSkattepliktigeFinner.finnSakerMedBehandlinger(FOM, TOM)


            sakerMedBehandlinger.filter { it.sak.saksnummer == sakSomIkkeOppfyllerKrav }
                .shouldBeEmpty()
        }

        @Test
        fun `skal ikke finne sak med manuelt opprettet årsavregning for samme år`() {
            val sakSomIkkeOppfyllerKrav = "MEL-MANUELL-ÅRSAVREGNING"

            lagBehandlingsresultat {
                behandling {
                    type = Behandlingstyper.FØRSTEGANG
                    status = Behandlingsstatus.AVSLUTTET
                    fagsak {
                        saksnummer = sakSomIkkeOppfyllerKrav
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            }

            lagBehandlingsresultat {
                årsavregning {
                    aar = ÅRSAVREGNING_ÅR
                }
                behandling {
                    type = Behandlingstyper.ÅRSAVREGNING
                    status = Behandlingsstatus.OPPRETTET
                    medBehandlingsårsakType(Behandlingsaarsaktyper.ANNET)
                    fagsak {
                        saksnummer = sakSomIkkeOppfyllerKrav
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            }


            val sakerMedBehandlinger = årsavregningIkkeSkattepliktigeFinner.finnSakerMedBehandlinger(FOM, TOM)


            sakerMedBehandlinger.filter { it.sak.saksnummer == sakSomIkkeOppfyllerKrav }
                .shouldBeEmpty()
        }

        @Test
        fun `skal ikke finne sak med avsluttet årsavregning for samme år`() {
            val sakSomIkkeOppfyllerKrav = "MEL-AVSLUTTET-ÅRSAVREGNING"

            lagBehandlingsresultat {
                behandling {
                    type = Behandlingstyper.FØRSTEGANG
                    status = Behandlingsstatus.AVSLUTTET
                    fagsak {
                        saksnummer = sakSomIkkeOppfyllerKrav
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            }

            lagBehandlingsresultat {
                årsavregning {
                    aar = ÅRSAVREGNING_ÅR
                }
                behandling {
                    type = Behandlingstyper.ÅRSAVREGNING
                    status = Behandlingsstatus.AVSLUTTET
                    medBehandlingsårsakType(Behandlingsaarsaktyper.AUTOMATISK_OPPRETTELSE)
                    fagsak {
                        saksnummer = sakSomIkkeOppfyllerKrav
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            }


            val sakerMedBehandlinger = årsavregningIkkeSkattepliktigeFinner.finnSakerMedBehandlinger(FOM, TOM)


            sakerMedBehandlinger.filter { it.sak.saksnummer == sakSomIkkeOppfyllerKrav }
                .shouldBeEmpty()
        }
    }

    @Nested
    @DisplayName("Periodeoverlapp")
    inner class Periodeoverlapp {
        @Test
        fun `skal finne sak når medlemskapsperiode starter før søkeperioden`() {
            val sakSomOppfyllerKrav = "MEL-OVERLAPP-TIDLIG-START"

            lagBehandlingsresultat {
                behandling {
                    type = Behandlingstyper.FØRSTEGANG
                    status = Behandlingsstatus.AVSLUTTET
                    fagsak {
                        saksnummer = sakSomOppfyllerKrav
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN

                medlemskapsperiode {
                    innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                    fom = FOM.minusYears(1)
                    tom = TOM
                    medlemskapstype = Medlemskapstyper.PLIKTIG
                    trygdedekning = Trygdedekninger.FULL_DEKNING_FTRL
                    bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_1
                    trygdeavgiftsperiode {
                        trygdeavgiftsbeløpMd = BigDecimal(500.0)
                        trygdesats = BigDecimal(50)
                        grunnlagSkatteforholdTilNorge {
                            skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                        }
                    }
                }
            }

            val sakerMedBehandlinger = årsavregningIkkeSkattepliktigeFinner.finnSakerMedBehandlinger(FOM, TOM)

            sakerMedBehandlinger.single { it.sak.saksnummer == sakSomOppfyllerKrav }
                .sak.saksnummer shouldBe sakSomOppfyllerKrav
        }

        @Test
        fun `skal finne sak når medlemskapsperiode slutter etter søkeperioden`() {
            val sakSomOppfyllerKrav = "MEL-OVERLAPP-SEN-SLUTT"

            lagBehandlingsresultat {
                behandling {
                    type = Behandlingstyper.FØRSTEGANG
                    status = Behandlingsstatus.AVSLUTTET
                    fagsak {
                        saksnummer = sakSomOppfyllerKrav
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN

                medlemskapsperiode {
                    innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                    fom = FOM
                    tom = TOM.plusYears(1)
                    medlemskapstype = Medlemskapstyper.PLIKTIG
                    trygdedekning = Trygdedekninger.FULL_DEKNING_FTRL
                    bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_1
                    trygdeavgiftsperiode {
                        trygdeavgiftsbeløpMd = BigDecimal(500.0)
                        trygdesats = BigDecimal(50)
                        grunnlagSkatteforholdTilNorge {
                            skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                        }
                    }
                }
            }

            val sakerMedBehandlinger = årsavregningIkkeSkattepliktigeFinner.finnSakerMedBehandlinger(FOM, TOM)

            sakerMedBehandlinger.single { it.sak.saksnummer == sakSomOppfyllerKrav }
                .sak.saksnummer shouldBe sakSomOppfyllerKrav
        }

        @Test
        fun `skal finne sak når medlemskapsperiode spenner over flere år`() {
            val sakSomOppfyllerKrav = "MEL-OVERLAPP-FLERE-ÅR"

            lagBehandlingsresultat {
                behandling {
                    type = Behandlingstyper.FØRSTEGANG
                    status = Behandlingsstatus.AVSLUTTET
                    fagsak {
                        saksnummer = sakSomOppfyllerKrav
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN

                medlemskapsperiode {
                    innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                    fom = FOM.minusYears(1)
                    tom = TOM.plusYears(1)
                    medlemskapstype = Medlemskapstyper.PLIKTIG
                    trygdedekning = Trygdedekninger.FULL_DEKNING_FTRL
                    bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_1
                    trygdeavgiftsperiode {
                        trygdeavgiftsbeløpMd = BigDecimal(500.0)
                        trygdesats = BigDecimal(50)
                        grunnlagSkatteforholdTilNorge {
                            skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                        }
                    }
                }
            }

            val sakerMedBehandlinger = årsavregningIkkeSkattepliktigeFinner.finnSakerMedBehandlinger(FOM, TOM)

            sakerMedBehandlinger.single { it.sak.saksnummer == sakSomOppfyllerKrav }
                .sak.saksnummer shouldBe sakSomOppfyllerKrav
        }
    }

    @Nested
    @DisplayName("Behandlinger uten vedtak")
    inner class BehandlingerUtenVedtak {
        @Test
        fun `skal ikke finne sak der eneste behandling mangler vedtak`() {
            val sakUtenVedtak = "MEL-UTEN-VEDTAK"

            lagBehandlingsresultat {
                behandling {
                    status = Behandlingsstatus.AVSLUTTET
                    fagsak {
                        saksnummer = sakUtenVedtak
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                vedtakMetadata = null
            }

            årsavregningIkkeSkattepliktigeFinner.finnSakerMedBehandlinger(FOM, TOM)
                .filter { it.sak.saksnummer == sakUtenVedtak }
                .shouldBeEmpty()
        }

        @Test
        fun `skal ikke finne sak der avgiften for året bare finnes i behandling uten vedtak`() {
            val sakMedAvgiftUtenVedtak = "MEL-AVGIFT-UTEN-VEDTAK"

            // Vedtak med medlemskap for året, men uten trygdeavgift
            lagBehandlingsresultat {
                behandling {
                    status = Behandlingsstatus.AVSLUTTET
                    fagsak {
                        saksnummer = sakMedAvgiftUtenVedtak
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                medlemskapsperioder.clear()
                medlemskapsperiode {
                    innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                    fom = FOM
                    tom = TOM
                    medlemskapstype = Medlemskapstyper.PLIKTIG
                    trygdedekning = Trygdedekninger.FULL_DEKNING_FTRL
                    bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_1
                }
            }

            // Avsluttet fra behandlingsmenyen, med ikke-skattepliktig avgift for året
            lagBehandlingsresultat {
                behandling {
                    status = Behandlingsstatus.AVSLUTTET
                    fagsak {
                        saksnummer = sakMedAvgiftUtenVedtak
                        type = Sakstyper.FTRL
                        status = Saksstatuser.LOVVALG_AVKLART
                    }
                }
                vedtakMetadata = null
            }

            årsavregningIkkeSkattepliktigeFinner.finnSakerMedBehandlinger(FOM, TOM)
                .filter { it.sak.saksnummer == sakMedAvgiftUtenVedtak }
                .shouldBeEmpty()
        }
    }

    private fun lagBehandlingsresultat(block: BehandlingsresultatTestFactory.Builder.() -> Unit = {}) =
        Behandlingsresultat.forTest {
            behandlingsmåte = Behandlingsmaate.MANUELT
            type = Behandlingsresultattyper.MEDLEM_I_FOLKETRYGDEN
            fastsattAvLand = Land_iso2.NO
            utfallUtpeking = Utfallregistreringunntak.IKKE_GODKJENT
            utfallRegistreringUnntak = Utfallregistreringunntak.IKKE_GODKJENT
            trygdeavgiftType = Trygdeavgift_typer.FORELØPIG

            vedtakMetadata {
                vedtakstype = Vedtakstyper.FØRSTEGANGSVEDTAK
            }

            medlemskapsperiode {
                innvilgelsesresultat = InnvilgelsesResultat.INNVILGET
                fom = FOM
                tom = TOM
                medlemskapstype = Medlemskapstyper.PLIKTIG
                trygdedekning = Trygdedekninger.FULL_DEKNING_FTRL
                bestemmelse = Folketrygdloven_kap2_bestemmelser.FTRL_KAP2_2_1
                trygdeavgiftsperiode {
                    periodeFra = FOM
                    periodeTil = TOM
                    trygdeavgiftsbeløpMd = BigDecimal(500.0)
                    trygdesats = BigDecimal(50)
                    grunnlagSkatteforholdTilNorge {
                        skatteplikttype = Skatteplikttype.IKKE_SKATTEPLIKTIG
                    }
                }
            }
            block()
        }.also {
            val fagsak = it.hentBehandling().fagsak
            // Clear bidirectional relationship to prevent Hibernate cascade conflicts
            // when saving Fagsak and Behandlingsresultat separately
            it.hentBehandling().fagsak.behandlinger.clear()

            fagsakRepository.save(fagsak)
            behandlingsresultatRepository.save(it)
        }

    companion object {
        private val FOM = LocalDate.of(LocalDate.now().year, 1, 1)
        private val TOM = LocalDate.of(LocalDate.now().year, 12, 31)
        private val ÅRSAVREGNING_ÅR = FOM.year
        private const val TEST_FNR = "30856910039"
        private val VEDTAKSDATO_ELDST = FOM.minusYears(1).atStartOfDay().toInstant(ZoneOffset.UTC)
        private val VEDTAKSDATO_NYEST = FOM.minusMonths(1).atStartOfDay().toInstant(ZoneOffset.UTC)
    }
}
