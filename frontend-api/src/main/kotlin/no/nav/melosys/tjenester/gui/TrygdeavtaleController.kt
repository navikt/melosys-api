package no.nav.melosys.tjenester.gui

import io.getunleash.Unleash
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import no.nav.melosys.featuretoggle.ToggleName
import no.nav.melosys.service.behandling.BehandlingService
import no.nav.melosys.service.behandling.BehandlingsresultatService
import no.nav.melosys.service.tilgang.Aksesskontroll
import no.nav.melosys.service.trygdeavtale.TrygdeavtaleService
import no.nav.melosys.sikkerhet.context.SubjectHandler
import no.nav.melosys.tjenester.gui.dto.trygdeavtale.TrygdeavtaleInfoDto
import no.nav.melosys.tjenester.gui.dto.trygdeavtale.TrygdeavtaleResultatDto
import no.nav.security.token.support.core.api.Protected
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Scope
import org.springframework.http.ResponseEntity
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.*
import org.springframework.web.context.WebApplicationContext

@Protected
@RestController
@RequestMapping("/trygdeavtale")
@Tag(name = "trygdeavtale")
@Scope(WebApplicationContext.SCOPE_REQUEST)
class TrygdeavtaleController(
    private val trygdeavtaleService: TrygdeavtaleService,
    private val behandlingService: BehandlingService,
    private val behandlingsresultatService: BehandlingsresultatService,
    private val aksesskontroll: Aksesskontroll,
    private val unleash: Unleash
) {
    private val log = LoggerFactory.getLogger(TrygdeavtaleController::class.java)

    @GetMapping("mottatteopplysninger/{behandlingID}")
    @Transactional
    fun hentTrygdeavtaleMottatteOpplysninger(
        @PathVariable("behandlingID") behandlingId: Long,
        @RequestParam("virksomheter", defaultValue = "false") hentVirksomheter: Boolean,
        @RequestParam("barnEktefeller", defaultValue = "false") hentBarnEktefeller: Boolean
    ): ResponseEntity<TrygdeavtaleInfoDto> {
        val saksbehandler = SubjectHandler.getInstance().userID
        log.debug("Melosys-trygdeavtale henter TrygdeavtaleInfo for behandling {}.", behandlingId)
        aksesskontroll.autoriser(behandlingId)

        val behandling = behandlingService.hentBehandlingMedSaksopplysninger(behandlingId)
        val mottatteOpplysningerData = behandling.finnMottatteOpplysningerData().orElse(null)
        val resultat = behandlingsresultatService.hentBehandlingsresultat(behandlingId)
        return ResponseEntity.ok(
            TrygdeavtaleInfoDto(
                behandling.fagsak.hentBrukersAktørID(),
                behandling.tema.kode,
                behandling.type.kode,
                aksesskontroll.behandlingKanRedigeresAvSaksbehandler(behandling, saksbehandler),
                mottatteOpplysningerData?.periode,
                mottatteOpplysningerData?.soeknadsland?.hentSoeknadslandForTrygdeavtale(),
                if (hentVirksomheter) trygdeavtaleService.hentVirksomheter(behandling) else emptyMap(),
                if (hentBarnEktefeller) trygdeavtaleService.hentFamiliemedlemmer(behandling) else emptyList(),
                resultat.innledningFritekst,
                resultat.begrunnelseFritekst,
                resultat.nyVurderingBakgrunn,
                unleash.isEnabled(ToggleName.MELOSYS_AVTALELAND_FORSKUDDSFAKTURERING)
            )
        )
    }

    @GetMapping("resultat/{behandlingID}")
    @Transactional
    fun hentResultat(@PathVariable("behandlingID") behandlingId: Long): ResponseEntity<TrygdeavtaleResultatDto> {
        val resultat = trygdeavtaleService.hentResultat(behandlingId)
        val behandling = behandlingService.hentBehandlingMedSaksopplysninger(behandlingId)
        val opplysninger = behandling.hentMottatteOpplysninger().mottatteOpplysningerData
        return ResponseEntity.ok(TrygdeavtaleResultatDto.fra(resultat, opplysninger.personOpplysninger.medfolgendeFamilie))
    }

    @PostMapping("resultat/{behandlingID}")
    fun overførTrygdeavtaleResultat(
        @PathVariable("behandlingID") behandlingId: Long,
        @RequestParam("inkluderLovvalgsperiode", defaultValue = "true") inkluderLovvalgsperiode: Boolean,
        @Valid @RequestBody trygdeavtaleResultatDto: TrygdeavtaleResultatDto
    ): ResponseEntity<Void> {
        aksesskontroll.autoriserSkriv(behandlingId)
        trygdeavtaleService.overførResultat(behandlingId, trygdeavtaleResultatDto.til(), inkluderLovvalgsperiode)
        return ResponseEntity.noContent().build()
    }
}
