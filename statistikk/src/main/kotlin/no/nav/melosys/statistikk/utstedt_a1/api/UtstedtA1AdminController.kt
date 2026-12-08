package no.nav.melosys.statistikk.utstedt_a1.api

import io.swagger.v3.oas.annotations.tags.Tag
import io.swagger.v3.oas.annotations.tags.Tags
import mu.KotlinLogging
import no.nav.melosys.repository.VedtakMetadataRepository
import no.nav.melosys.statistikk.utstedt_a1.service.UtstedtA1Service
import no.nav.security.token.support.core.api.Protected
import org.springframework.context.annotation.Scope
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.WebApplicationContext
import java.time.LocalDate
import java.time.ZoneId

private val log = KotlinLogging.logger { }

@Protected
@RestController
@RequestMapping("/admin/utstedtA1")
@Tags(Tag(name = "utstedtA1"), Tag(name = "admin"))
@Scope(value = WebApplicationContext.SCOPE_REQUEST)
class UtstedtA1AdminController(
    private val utstedtA1Service: UtstedtA1Service,
    private val vedtakMetadataRepository: VedtakMetadataRepository,
) {

    @PostMapping("/{behandlingID}/publiserMelding")
    fun publiserMelding(@PathVariable behandlingID: Long): ResponseEntity<Void> {
        log.info { "Forsøker å produsere melding om utstedt A1 for behandling $behandlingID" }
        utstedtA1Service.sendMeldingOmUtstedtA1(behandlingID)
        return ResponseEntity.noContent().build()
    }

    @PostMapping("/publiserMelding/eksisterendeBehandlinger")
    fun publiserEksisterendeBehandlinger(
        @RequestParam("fom") @DateTimeFormat(pattern = "yyyy-MM-dd") fom: LocalDate,
    ): ResponseEntity<Map<String, Set<Long>>> {
        val behandlinger = vedtakMetadataRepository.findBehandlingsresultatIdByRegistrertDatoIsGreaterThanEqual(
            fom.atStartOfDay(ZoneId.systemDefault()).toInstant()
        )
        return ResponseEntity.ok(publiserEksisterendeBehandlinger(behandlinger))
    }

    private fun publiserEksisterendeBehandlinger(behandlinger: Collection<Long>): Map<String, Set<Long>> {
        val sendteBehandlinger = mutableSetOf<Long>()
        val hoppetOverBehandlinger = mutableSetOf<Long>()
        val feiledeBehandlinger = mutableSetOf<Long>()
        for (behandlingID in behandlinger) {
            try {
                if (utstedtA1Service.sendMeldingOmUtstedtA1(behandlingID)) {
                    sendteBehandlinger.add(behandlingID)
                } else {
                    hoppetOverBehandlinger.add(behandlingID)
                }
            } catch (e: Exception) {
                feiledeBehandlinger.add(behandlingID)
                log.error(e) { "Melding om utstedt A1 for behandling $behandlingID ble ikke sendt" }
            }
        }

        log.info { "Sendt melding om utstedt A1 for ${sendteBehandlinger.size} behandlinger" }
        log.info { "Hoppet over ${hoppetOverBehandlinger.size} behandlinger som ikke gir A1" }
        log.info { "Melding om utstedt A1 feilet for ${feiledeBehandlinger.size} behandlinger" }
        return mapOf(
            "sendteBehandlinger" to sendteBehandlinger,
            "hoppetOverBehandlinger" to hoppetOverBehandlinger,
            "feiledeBehandlinger" to feiledeBehandlinger,
        )
    }
}
