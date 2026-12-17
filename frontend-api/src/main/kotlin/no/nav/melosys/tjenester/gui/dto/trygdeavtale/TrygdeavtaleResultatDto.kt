package no.nav.melosys.tjenester.gui.dto.trygdeavtale

import com.fasterxml.jackson.annotation.JsonIgnore
import jakarta.validation.constraints.AssertTrue
import no.nav.melosys.domain.mottatteopplysninger.data.MedfolgendeFamilie
import no.nav.melosys.domain.mottatteopplysninger.data.MedfolgendeFamilie.Relasjonsrolle
import no.nav.melosys.domain.person.familie.AvklarteMedfolgendeFamilie
import no.nav.melosys.domain.person.familie.IkkeOmfattetFamilie
import no.nav.melosys.domain.person.familie.OmfattetFamilie
import no.nav.melosys.service.trygdeavtale.TrygdeavtaleResultat
import no.nav.melosys.tjenester.gui.dto.MedfolgendeFamilieDto
import java.time.LocalDate

data class TrygdeavtaleResultatDto(
    val virksomhet: String? = null,
    val bestemmelse: String? = null,
    val tilleggsbestemmelse: String? = null,
    val lovvalgsperiodeFom: LocalDate? = null,
    val lovvalgsperiodeTom: LocalDate? = null,
    val barn: List<MedfolgendeFamilieDto?>,
    val ektefelle: MedfolgendeFamilieDto? = null
) {
    @JsonIgnore
    @AssertTrue(message = "Du må oppgi om hvert medfølgende familiemedlem er omfattet av norsk trygd.")
    fun isFamilieVurdert(): Boolean = familiemedlemmer().all { it.omfattet() != null }

    private fun familiemedlemmer() = (barn + ektefelle).filterNotNull()

    fun til() = TrygdeavtaleResultat(
        virksomhet, bestemmelse, tilleggsbestemmelse, lovvalgsperiodeFom, lovvalgsperiodeTom,
        lagAvklarteMedfolgendeFamilie()
    )

    private fun lagAvklarteMedfolgendeFamilie(): AvklarteMedfolgendeFamilie {
        val (omfattet, ikkeOmfattet) = familiemedlemmer().partition { requireNotNull(it.omfattet()) }
        return AvklarteMedfolgendeFamilie(
            omfattet.mapTo(mutableSetOf()) { OmfattetFamilie(it.uuid()) },
            ikkeOmfattet.mapTo(mutableSetOf()) { IkkeOmfattetFamilie(it.uuid(), it.begrunnelseKode(), it.begrunnelseFritekst()) }
        )
    }

    companion object {
        fun fra(resultat: TrygdeavtaleResultat, familie: List<MedfolgendeFamilie>): TrygdeavtaleResultatDto {
            val avklarte = resultat.familie()
            val vurderinger = buildList {
                avklarte.familieOmfattetAvNorskTrygd.forEach { add(MedfolgendeFamilieDto(it.uuid, true, null, null)) }
                avklarte.familieIkkeOmfattetAvNorskTrygd.forEach {
                    add(MedfolgendeFamilieDto(it.uuid, false, it.begrunnelse, it.begrunnelseFritekst))
                }
            }.groupBy { it.uuid() }

            fun vurderingerFor(rolle: Relasjonsrolle) = familie.filter { it.relasjonsrolle == rolle }
                .flatMap { vurderinger[it.uuid].orEmpty() }

            return TrygdeavtaleResultatDto(
                virksomhet = resultat.virksomhet(),
                bestemmelse = resultat.bestemmelse(),
                tilleggsbestemmelse = resultat.tilleggsbestemmelse(),
                lovvalgsperiodeFom = resultat.lovvalgsperiodeFom(),
                lovvalgsperiodeTom = resultat.lovvalgsperiodeTom(),
                barn = vurderingerFor(Relasjonsrolle.BARN),
                ektefelle = vurderingerFor(Relasjonsrolle.EKTEFELLE_SAMBOER).firstOrNull()
            )
        }
    }
}
