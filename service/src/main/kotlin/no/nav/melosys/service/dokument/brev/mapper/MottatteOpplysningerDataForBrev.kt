package no.nav.melosys.service.dokument.brev.mapper

import mu.KotlinLogging
import no.nav.melosys.domain.Behandling
import no.nav.melosys.domain.mottatteopplysninger.MottatteOpplysningerData
import no.nav.melosys.exception.FunksjonellException
import kotlin.reflect.KClass
import kotlin.reflect.safeCast

private val log = KotlinLogging.logger { }

internal fun <T : MottatteOpplysningerData> Behandling.hentMottatteOpplysningerDataForBrev(forventetType: KClass<T>): T {
    val mottatteOpplysninger = hentMottatteOpplysninger()
    return forventetType.safeCast(mottatteOpplysninger.mottatteOpplysningerData) ?: run {
        log.warn {
            "Mottatteopplysninger av type ${mottatteOpplysninger.type} for behandling $id passer ikke til " +
                "tema $tema, forventet ${forventetType.simpleName}"
        }
        throw FunksjonellException(
            "Opplysningene passer ikke til behandlingstemaet. Bytt tema via Endre behandling og tilbake. " +
                "Registrerte opplysninger og vurderinger må da fylles inn på nytt."
        )
    }
}
