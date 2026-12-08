package no.nav.melosys.domain.jpa

import jakarta.persistence.AttributeConverter
import jakarta.persistence.Converter
import org.hibernate.annotations.Immutable
import no.nav.melosys.domain.avgift.Beregningsdetaljer
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule
import tools.jackson.module.kotlin.readValue

@Converter
@Immutable
class BeregningsdetaljerKonverter : AttributeConverter<Beregningsdetaljer, String> {

    override fun convertToDatabaseColumn(beregningsdetaljer: Beregningsdetaljer?): String? =
        beregningsdetaljer?.let { objectMapper.writeValueAsString(it) }

    override fun convertToEntityAttribute(json: String?): Beregningsdetaljer? =
        json?.let { objectMapper.readValue<Beregningsdetaljer>(it) }

    companion object {
        private val objectMapper = JsonMapper.builder()
            .addModule(KotlinModule.Builder().build())
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build()
    }
}
