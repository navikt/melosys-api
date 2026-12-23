package no.nav.melosys.service.dokument.brev.mapper

import io.getunleash.Unleash
import no.nav.melosys.domain.Behandling
import no.nav.melosys.domain.Behandlingsresultat
import no.nav.melosys.domain.brev.InnvilgelseEftaStorbritanniaBrevbestilling
import no.nav.melosys.domain.dokument.felles.Periode
import no.nav.melosys.domain.kodeverk.Avklartefaktatyper
import no.nav.melosys.domain.kodeverk.Fullmaktstype
import no.nav.melosys.domain.kodeverk.Land_iso2
import no.nav.melosys.domain.kodeverk.Vilkaar
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstema
import no.nav.melosys.domain.kodeverk.yrker.Yrkesgrupper
import no.nav.melosys.featuretoggle.ToggleName
import no.nav.melosys.integrasjon.dokgen.dto.InnvilgelseEftaStorbritannia
import no.nav.melosys.service.LandvelgerService
import no.nav.melosys.service.avgift.MinstebeløpService
import no.nav.melosys.service.avgift.TrygdeavgiftMottakerService
import no.nav.melosys.service.avgift.TrygdeavgiftsberegningService
import no.nav.melosys.service.avgift.skalBetalesTilNav
import no.nav.melosys.service.avklartefakta.AvklarteVirksomheterService
import no.nav.melosys.service.avklartefakta.AvklartefaktaService
import no.nav.melosys.service.behandling.VilkaarsresultatService
import no.nav.melosys.service.dokument.brev.mapper.felles.TrygdeavgiftPerÅr
import no.nav.melosys.service.dokument.brev.mapper.felles.harLavSatsPgaAlderIPerioden
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate
import kotlin.jvm.optionals.getOrNull

@Component
class InnvilgelseEftaStorbritanniaMapper(
    private val vilkaarsresultatService: VilkaarsresultatService,
    private val dokgenMapperDatahenter: DokgenMapperDatahenter,
    private val virksomheterService: AvklarteVirksomheterService,
    private val avklartefaktaService: AvklartefaktaService,
    private val landvelgerService: LandvelgerService,
    private val trygdeavgiftMottakerService: TrygdeavgiftMottakerService,
    private val trygdeavgiftsberegningService: TrygdeavgiftsberegningService,
    private val minstebeløpService: MinstebeløpService,
    private val trygdeavgiftsgrunnlagVedleggMapper: TrygdeavgiftsgrunnlagVedleggMapper,
    private val unleash: Unleash,
) {
    @Transactional(readOnly = true)
    internal fun mapInnvilgelseEftaStorbritannia(brevbestilling: InnvilgelseEftaStorbritanniaBrevbestilling): InnvilgelseEftaStorbritannia {
        val behandlingsresultat = dokgenMapperDatahenter.hentBehandlingsresultat(brevbestilling.behandlingId)
        val behandling = behandlingsresultat.hentBehandling()
        val lovvalgsperiode = behandlingsresultat.hentLovvalgsperiode()
        val anmodningsperiode = behandlingsresultat.finnAnmodningsperiode()
        val erNorskSkip = vilkaarsresultatService.finnVilkaarsresultat(behandlingsresultat.hentId(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP)
        val erUnntakTuristskip = vilkaarsresultatService.oppfyllerVilkaar(behandlingsresultat.hentId(), Vilkaar.FTRL_2_12_UNNTAK_TURISTSKIP)
        val bostedsland = landvelgerService.hentBostedsland(behandling).landkodeobjekt
        val sedAvsenderlandKode = behandling.finnSedDokument().getOrNull()?.avsenderLandkode
        val søknadsland = behandling.finnMottatteOpplysningerData().getOrNull()?.soeknadsland
        val er11_3_a_og_flereArbeidsland = (søknadsland?.landkoder?.size ?: 0) > 1 && lovvalgsperiode.erArtikkel11_3_a()

        val alleVirksomheterNorge = virksomheterService.hentAlleNorskeVirksomheter(behandling)
        val alleVirksomheterUtlandet = virksomheterService.hentUtenlandskeVirksomheter(behandling)
        val alleVirksomheter = alleVirksomheterNorge + alleVirksomheterUtlandet

        val navnVirksomheter = alleVirksomheter.stream().map { it.navn }.distinct().toList()

        val erOrdinaerYrkesgruppe =
            behandlingsresultat.avklartefakta.find { it.type == Avklartefaktatyper.YRKESGRUPPE && it.fakta == Yrkesgrupper.ORDINAER.name } != null

        val arbeidINorge = bostedsland.kode == Land_iso2.NO.name && erOrdinaerYrkesgruppe

        val er11_3_a_eller_13_a_arbeid_norge = if (arbeidINorge) {
            lovvalgsperiode.erArtikkel11_3_a_eller_13_3a()
        } else {
            lovvalgsperiode.erArtikkel11_3_a() && behandling.erNorgeUtpekt() && !er11_3_a_og_flereArbeidsland
        }

        val erArbeidKunNorge = behandling.tema == Behandlingstema.ARBEID_KUN_NORGE
        val harMedlemskapsperioderIForegåendeÅr = erArbeidKunNorge && utledHarMedlemskapsperioderIForegåendeÅr(behandlingsresultat)
        // Uten beregnet avgift er det bare togglen som skiller saker med trygdeavgiftssteg fra dem som skal ha den gamle teksten.
        val harKunMedlemskapsperioderIForegåendeÅr = erArbeidKunNorge &&
            unleash.isEnabled(ToggleName.MELOSYS_ARBEID_KUN_NORGE_FORSKUDDSFAKTURERING) &&
            utledHarKunMedlemskapsperioderIForegåendeÅr(behandlingsresultat)
        val trygdeavgiftsperioder = if (erArbeidKunNorge && !harKunMedlemskapsperioderIForegåendeÅr) {
            behandlingsresultat.trygdeavgiftsperioder
        } else {
            emptySet()
        }
        val trygdeavgiftMottaker = if (trygdeavgiftsperioder.isNotEmpty()) {
            trygdeavgiftMottakerService.getTrygdeavgiftMottaker(trygdeavgiftsperioder.toList())
        } else {
            null
        }
        val skalBetalesTilNav = trygdeavgiftMottaker?.skalBetalesTilNav() == true
        val trygdeavgiftPerÅr = if (skalBetalesTilNav) {
            TrygdeavgiftPerÅr.av(
                trygdeavgiftsperioder,
                ikkeTidligerePerioder = unleash.isEnabled(ToggleName.MELOSYS_FAKTURERINGSKOMPONENTEN_IKKE_TIDLIGERE_PERIODER),
            )
        } else {
            null
        }
        val minstebeløp = trygdeavgiftPerÅr?.minstebeløpÅr?.let(minstebeløpService::hentMinstebeløp)
        val harLavSatsPgaAlder = if (skalBetalesTilNav) {
            dokgenMapperDatahenter.hentPersondata(behandling).hentFødselsdato().let { fødselsdato ->
                harLavSatsPgaAlderIPerioden(fødselsdato, lovvalgsperiode.hentFom(), lovvalgsperiode.tom)
            }
        } else {
            false
        }
        val fullmektigTrygdeavgift = if (skalBetalesTilNav) finnFullmektigTrygdeavgift(behandling) else null
        val trygdeavgiftsgrunnlag = trygdeavgiftsgrunnlagVedleggMapper.mapNårAvgiftBetalesTilNav(trygdeavgiftsperioder, trygdeavgiftMottaker)

        return InnvilgelseEftaStorbritannia(
            brevbestilling = brevbestilling,
            navnVirksomheter = navnVirksomheter,
            behandlingstype = behandling.type,
            behandlingstema = behandling.tema,
            sedAvsenderlandKode?.beskrivelse,
            nyVurderingBakgrunn = if (brevbestilling.nyVurderingBakgrunn.isNullOrEmpty()) behandlingsresultat.nyVurderingBakgrunn else brevbestilling.nyVurderingBakgrunn,
            lovvalgsbestemmelse = lovvalgsperiode.hentBestemmelse().name(),
            erUnntakTuristskip = erUnntakTuristskip,
            erNorskSkip = erNorskSkip != null,
            lovvalgsperiode = Periode(lovvalgsperiode.hentFom(), lovvalgsperiode.tom),
            tilleggsbestemmelse = lovvalgsperiode.tilleggsbestemmelse?.name() ?: "",
            erArtikkel11_3_a_eller_13_3_a_arbeid_norge = er11_3_a_eller_13_a_arbeid_norge,
            erArtikkel13_3_a_eller_13_4 = if (!arbeidINorge) lovvalgsperiode.erArtikkel13_3_a_eller_13_4() else false,
            erArtikkel14_1_eller_14_2 = lovvalgsperiode.erArtikkel14_1_eller_14_2(),
            erArtikkel16_1_eller_16_3 = lovvalgsperiode.erArtikkel16_1_eller_16_3(),
            erArtikkel18_1 = lovvalgsperiode.erArtikkel18_1(),
            bosted = bostedsland.beskrivelse,
            anmodningsperiodeSvarType = anmodningsperiode.getOrNull()?.anmodningsperiodeSvar?.anmodningsperiodeSvarType?.name ?: "",
            innvilgelseFritekst = brevbestilling.innvilgelseFritekst,
            innledningFritekst = brevbestilling.innledningFritekst,
            begrunnelseFritekst = if (brevbestilling.begrunnelseFritekst.isNullOrEmpty()) behandlingsresultat.begrunnelseFritekst else brevbestilling.begrunnelseFritekst,
            erArtikkel11_3_a_og_flereArbeidsland = er11_3_a_og_flereArbeidsland,
            trygdeavgiftMottaker = trygdeavgiftMottaker,
            fullmektigTrygdeavgift = fullmektigTrygdeavgift,
            // Tom tekst i bestillingen betyr at saksbehandler har tømt feltet. Dokgen avviser tom tekst.
            trygdeavgiftFritekst = if (erArbeidKunNorge) {
                (brevbestilling.trygdeavgiftFritekst ?: behandlingsresultat.trygdeavgiftFritekst)?.ifEmpty { null }
            } else {
                null
            },
            harLavSatsPgaAlder = harLavSatsPgaAlder,
            harMedlemskapsperioderIForegåendeÅr = harMedlemskapsperioderIForegåendeÅr,
            harKunMedlemskapsperioderIForegåendeÅr = harKunMedlemskapsperioderIForegåendeÅr,
            minstebelopVerdi = minstebeløp?.beloep,
            minstebelopAar = minstebeløp?.aar,
            trygdeavgiftsgrunnlag = trygdeavgiftsgrunnlag,
            trygdeavgiftFørsteÅr = trygdeavgiftPerÅr?.førsteÅr,
            trygdeavgiftAndreÅr = trygdeavgiftPerÅr?.andreÅr,
        )
    }

    private fun finnFullmektigTrygdeavgift(behandling: Behandling): String? {
        if (behandling.fagsak.finnFullmektig(Fullmaktstype.FULLMEKTIG_TRYGDEAVGIFT) == null) return null
        return trygdeavgiftsberegningService.finnFakturamottakerNavn(behandling.id)
    }

    private fun utledHarMedlemskapsperioderIForegåendeÅr(behandlingsresultat: Behandlingsresultat): Boolean =
        unleash.isEnabled(ToggleName.MELOSYS_FAKTURERINGSKOMPONENTEN_IKKE_TIDLIGERE_PERIODER) &&
            behandlingsresultat.utledAvgiftspliktigperioderFom()?.let { it.year < LocalDate.now().year } == true

    private fun utledHarKunMedlemskapsperioderIForegåendeÅr(behandlingsresultat: Behandlingsresultat): Boolean =
        unleash.isEnabled(ToggleName.MELOSYS_FAKTURERINGSKOMPONENTEN_IKKE_TIDLIGERE_PERIODER) &&
            behandlingsresultat.utledAvgiftspliktigperioderTom()?.let { it.year < LocalDate.now().year } == true
}
