package no.nav.melosys.service.innsyn

import no.nav.melosys.service.innsyn.InnsynTabeller.AARSAVREGNING
import no.nav.melosys.service.innsyn.InnsynTabeller.AKTOER
import no.nav.melosys.service.innsyn.InnsynTabeller.AKTOER_AUD
import no.nav.melosys.service.innsyn.InnsynTabeller.AKTOR_DVH
import no.nav.melosys.service.innsyn.InnsynTabeller.ANMODNINGSPERIODE
import no.nav.melosys.service.innsyn.InnsynTabeller.ANMODNINGSPERIODE_SVAR
import no.nav.melosys.service.innsyn.InnsynTabeller.AVKLARTEFAKTA
import no.nav.melosys.service.innsyn.InnsynTabeller.AVKLARTEFAKTA_REGISTRERING
import no.nav.melosys.service.innsyn.InnsynTabeller.BEHANDLING
import no.nav.melosys.service.innsyn.InnsynTabeller.BEHANDLINGSAARSAK
import no.nav.melosys.service.innsyn.InnsynTabeller.BEHANDLINGSNOTAT
import no.nav.melosys.service.innsyn.InnsynTabeller.BEHANDLINGSRESULTAT
import no.nav.melosys.service.innsyn.InnsynTabeller.BEHANDLINGSRES_BEGRUNNELSE
import no.nav.melosys.service.innsyn.InnsynTabeller.BEHANDLING_DVH
import no.nav.melosys.service.innsyn.InnsynTabeller.FAGSAK
import no.nav.melosys.service.innsyn.InnsynTabeller.FAGSAK_DVH
import no.nav.melosys.service.innsyn.InnsynTabeller.FEILLOGG_DVH
import no.nav.melosys.service.innsyn.InnsynTabeller.FULLMAKT
import no.nav.melosys.service.innsyn.InnsynTabeller.FULLMAKT_AUD
import no.nav.melosys.service.innsyn.InnsynTabeller.HELSEUTGIFT_DEKKES_PERIODE
import no.nav.melosys.service.innsyn.InnsynTabeller.INNTEKTSPERIODE
import no.nav.melosys.service.innsyn.InnsynTabeller.KONTAKTOPPLYSNING
import no.nav.melosys.service.innsyn.InnsynTabeller.KONTROLLRESULTAT
import no.nav.melosys.service.innsyn.InnsynTabeller.LOVVALG_PERIODE
import no.nav.melosys.service.innsyn.InnsynTabeller.MEDLEMSKAPSPERIODE
import no.nav.melosys.service.innsyn.InnsynTabeller.MOTTATTEOPPLYSNINGER
import no.nav.melosys.service.innsyn.InnsynTabeller.OPPGAVE_TILBAKELEGGING
import no.nav.melosys.service.innsyn.InnsynTabeller.PROSESSINSTANS
import no.nav.melosys.service.innsyn.InnsynTabeller.SAKSOPPLYSNING
import no.nav.melosys.service.innsyn.InnsynTabeller.SAKSOPPLYSNING_KILDE
import no.nav.melosys.service.innsyn.InnsynTabeller.SKATTEFORHOLD_TIL_NORGE
import no.nav.melosys.service.innsyn.InnsynTabeller.SKJEMA_SAK_MAPPING
import no.nav.melosys.service.innsyn.InnsynTabeller.TIDLIGERE_MEDLEMSPERIODE
import no.nav.melosys.service.innsyn.InnsynTabeller.TRYGDEAVGIFTSPERIODE
import no.nav.melosys.service.innsyn.InnsynTabeller.TRYGDEAVGIFTSPERIODE_GRUNNLAG
import no.nav.melosys.service.innsyn.InnsynTabeller.UTKAST_BREV
import no.nav.melosys.service.innsyn.InnsynTabeller.UTPEKINGSPERIODE
import no.nav.melosys.service.innsyn.InnsynTabeller.VEDTAK_METADATA
import no.nav.melosys.service.innsyn.InnsynTabeller.VILKAARSRESULTAT
import no.nav.melosys.service.innsyn.InnsynTabeller.VILKAAR_BEGRUNNELSE
import org.springframework.stereotype.Service
import tools.jackson.core.JacksonException
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.json.JsonMapper
import java.time.LocalDateTime

/** Personens identer fra PDL. */
data class Personidenter(
    /** Fødsels- og d-numre, også historiske. */
    val folkeregisteridenter: List<String>,
    val aktørIder: List<String>,
) {
    val alle: Set<String> get() = (folkeregisteridenter + aktørIder).toSet()
}

/**
 * Leser alt Melosys har om personen fra databasen og setter det sammen til [InnsynUttrekk] uten «Om uttrekket». Alt
 * leses med [InnsynRepository], ikke med JPA, så alt som leses inn telles mot grensen og stoppes av fristen: en Fagsak
 * eller Aktoer fra JPA tar med seg behandlingene og de mottatte opplysningene.
 */
@Service
class InnsynUttrekkService(private val repository: InnsynRepository) {
    data class Databaseuttrekk(
        val saker: List<InnsynSak>,
        val fullmektigRoller: List<RolleIAnnenSak>,
        val treffIAndresSøknader: List<SøknadTreff>,
        /** Rader fra sakene der hun er bruker, med tabellnavnet i [TABELL], til søket etter andre personer. */
        val brukerrader: List<Rad>,
        val tegn: Long,
    )

    fun hent(identer: Personidenter, maksTegn: Long, frist: Tidsfrist = Tidsfrist.INGEN): Databaseuttrekk {
        val grense = Uttrekksgrense(maksTegn, frist)
        val saksnumre = repository.hent(AKTOER, listOf("aktoer_id" to identer.aktørIder), grense, "rolle = 'BRUKER'")
            .map { it.getValue("saksnummer") as String }
            .distinct()
            .sorted()

        val sakstabeller = hentSakstabeller(saksnumre, grense)
        val behandlingstabeller = hentBehandlingstabeller(sakstabeller.getValue(BEHANDLING), grense)

        val rollerIAndreSaker = finnRollerIAndreSaker(identer, saksnumre, grense)
        val hennesVersjoner = repository.hentVersjoner(
            AKTOER_AUD,
            listOf(
                "saksnummer" to saksnumre,
                "person_ident" to identer.folkeregisteridenter,
                "aktoer_id" to identer.aktørIder,
            ),
            grense,
        )
        val rolleradIder = (rollerIAndreSaker.map { it.id } +
            hennesVersjoner.filter { it["saksnummer"] !in saksnumre }.map { it.getValue("id") as Long }).distinct()
        val rolleversjoner = repository.hentVersjoner(AKTOER_AUD, listOf("id" to rolleradIder), grense)
            .groupBy { it.getValue("id") as Long }
            .mapValues { (_, versjoner) -> Rolleversjoner(versjoner, identer) }
        val aktørVersjoner = (hennesVersjoner.filter { it["saksnummer"] in saksnumre } +
            rolleversjoner.values.flatMap { it.iHennesTid }
                .sortedWith(compareBy({ it["revisjonstidspunkt"] as LocalDateTime }, { it["id"] as Long })))
            .medTabell(AKTOER_AUD)
        val aktørRadIder = (sakstabeller.getValue(AKTOER) + aktørVersjoner).map { it.getValue("id") as Long } + rollerIAndreSaker.map { it.id }
        val fullmaktVersjoner = repository.hentVersjoner(FULLMAKT_AUD, listOf("aktoer_id" to aktørRadIder.distinct()), grense)
            .medTabell(FULLMAKT_AUD)
        val aktørHistorikk = hentAktørHistorikk(saksnumre, identer, rolleradIder, rolleversjoner, grense)
        val alleFeiledeHistorikkrader = hentFeiledeHistorikkrader(
            behandlingIder = (sakstabeller.getValue(BEHANDLING).map { it["id"] } + sakstabeller.getValue(BEHANDLING_DVH).map { it["behandling_id"] })
                .filterIsInstance<Long>(),
            aktørRadIder = aktørRadIder + aktørHistorikk.map { it.getValue("id") as Long },
            grense = grense,
        )
        val rolleraderIAndreSaker = rolleradIder.toSet() +
            aktørHistorikk.filter { it["saksnummer"] !in saksnumre }.map { it.getValue("id") as Long }
        val feiledeHistorikkrader = alleFeiledeHistorikkrader.filter { rad ->
            rad["kilde_tabell"] != "AKTOER" || rad["kilde_pk"] !in rolleraderIAndreSaker ||
                rolleversjoner[rad["kilde_pk"] as Long]?.iHennesTid(rad.getValue("trans_tid") as LocalDateTime) == true
        }

        val saker = saksnumre.map { saksnummer ->
            lagSak(saksnummer, sakstabeller, behandlingstabeller, aktørVersjoner, fullmaktVersjoner, aktørHistorikk, feiledeHistorikkrader)
        }
        val fullmektigRoller = lagRollerIAndreSaker(
            saksnumre, rollerIAndreSaker, aktørVersjoner, fullmaktVersjoner, aktørHistorikk, feiledeHistorikkrader, grense
        )
        val treff = søkIAndresSøknader(identer.folkeregisteridenter, saksnumre.toSet(), grense)

        val brukerrader = sakstabeller.values.flatten() + behandlingstabeller.values.flatten() +
            (aktørVersjoner + aktørHistorikk).filter { it["saksnummer"] in saksnumre }

        return Databaseuttrekk(saker, fullmektigRoller, treff, brukerrader, grense.tegn)
    }

    private fun hentSakstabeller(saksnumre: List<String>, grense: Uttrekksgrense): Map<InnsynTabell, List<Rad>> {
        val aktører = repository.hent(AKTOER, "saksnummer", saksnumre, grense)
        return mapOf(
            FAGSAK to repository.hent(FAGSAK, "saksnummer", saksnumre, grense),
            AKTOER to aktører,
            FULLMAKT to repository.hent(FULLMAKT, "aktoer_id", aktører.map { it.getValue("id")!! }, grense),
            KONTAKTOPPLYSNING to repository.hent(KONTAKTOPPLYSNING, "saksnummer", saksnumre, grense),
            SKJEMA_SAK_MAPPING to repository.hent(SKJEMA_SAK_MAPPING, "saksnummer", saksnumre, grense),
            BEHANDLING to repository.hent(BEHANDLING, "saksnummer", saksnumre, grense),
            FAGSAK_DVH to repository.hent(FAGSAK_DVH, "fagsak_id", saksnumre, grense),
            BEHANDLING_DVH to repository.hent(BEHANDLING_DVH, "fagsak_id", saksnumre, grense),
        ).mapValues { (tabell, rader) -> rader.medTabell(tabell) }
    }

    /**
     * aktor_dvh har ingen kolonne for fødselsnummer, så en rolle hun har med bare fødselsnummer i en annen sak, finnes
     * med id-en til aktørraden og tas med for tiden hun hadde rollen.
     */
    private fun hentAktørHistorikk(
        brukersaker: List<String>,
        identer: Personidenter,
        rolleradIder: List<Long>,
        rolleversjoner: Map<Long, Rolleversjoner>,
        grense: Uttrekksgrense,
    ): List<Rad> {
        val iBrukersakerEllerMedAktørId = repository.hent(
            AKTOR_DVH, listOf("saksnummer" to brukersaker, "aktoer_id" to identer.aktørIder), grense
        )
        val rolleradene = repository.hent(AKTOR_DVH, "id", rolleradIder, grense)
            .filter { it["saksnummer"] !in brukersaker && it["aktoer_id"] !in identer.aktørIder }
            .filter { rolleversjoner[it["id"] as Long]?.iHennesTid(it.getValue("trans_tid") as LocalDateTime) == true }
        return (iBrukersakerEllerMedAktørId + rolleradene).medTabell(AKTOR_DVH)
    }

    /**
     * Endringer DVH-triggerne ikke fikk lagret i historikken. Triggerne for behandling og behandlingsresultat skriver
     * begge kilde_tabell BEHANDLING med behandlingens id. Fagsak-triggeren skriver saksnummeret i den numeriske
     * kilde_pk, så en feil der stopper selve endringen i stedet for å havne her.
     */
    private fun hentFeiledeHistorikkrader(behandlingIder: List<Long>, aktørRadIder: List<Long>, grense: Uttrekksgrense): List<Rad> =
        (repository.hent(FEILLOGG_DVH, listOf("kilde_pk" to behandlingIder), grense, "kilde_tabell = 'BEHANDLING'") +
            repository.hent(FEILLOGG_DVH, listOf("kilde_pk" to aktørRadIder), grense, "kilde_tabell = 'AKTOER'"))
            .sortedWith(compareBy({ it["trans_tid"] as LocalDateTime? }, { it["kilde_tabell"] as String? }, { it["kilde_pk"] as Long? }))
            .medTabell(FEILLOGG_DVH)

    private fun hentBehandlingstabeller(behandlinger: List<Rad>, grense: Uttrekksgrense): Map<InnsynTabell, List<Rad>> {
        val ider = behandlinger.map { it.getValue("id")!! }
        val saksopplysninger = repository.hent(SAKSOPPLYSNING, "behandling_id", ider, grense)
        val anmodningsperioder = repository.hent(ANMODNINGSPERIODE, "beh_resultat_id", ider, grense)
        val vilkårsresultater = repository.hent(VILKAARSRESULTAT, "beh_resultat_id", ider, grense)
        val avklarteFakta = repository.hent(AVKLARTEFAKTA, "beh_resultat_id", ider, grense)
        val lovvalgsperioder = repository.hent(LOVVALG_PERIODE, "beh_resultat_id", ider, grense)
        val medlemskapsperioder = repository.hent(MEDLEMSKAPSPERIODE, "behandlingsresultat_id", ider, grense)
        val helseutgiftDekkesPerioder = repository.hent(HELSEUTGIFT_DEKKES_PERIODE, "beh_resultat_id", ider, grense)
        val trygdeavgiftsperioder = repository.hent(
            TRYGDEAVGIFTSPERIODE,
            listOf(
                "medlemskapsperiode_id" to medlemskapsperioder.map { it.getValue("id")!! },
                "lovvalg_periode_id" to lovvalgsperioder.map { it.getValue("id")!! },
                "helseutgift_dekkes_periode_id" to helseutgiftDekkesPerioder.map { it.getValue("id")!! },
            ),
            grense,
        )
        val grunnlag = repository.hent(
            TRYGDEAVGIFTSPERIODE_GRUNNLAG, "trygdeavgiftsperiode_id", trygdeavgiftsperioder.map { it.getValue("id")!! }, grense
        )
        val avgiftsrader = trygdeavgiftsperioder + grunnlag
        return mapOf(
            BEHANDLINGSAARSAK to repository.hent(BEHANDLINGSAARSAK, "behandling_id", ider, grense),
            BEHANDLINGSNOTAT to repository.hent(BEHANDLINGSNOTAT, "behandling_id", ider, grense),
            MOTTATTEOPPLYSNINGER to repository.hent(MOTTATTEOPPLYSNINGER, "behandling_id", ider, grense),
            SAKSOPPLYSNING to saksopplysninger,
            SAKSOPPLYSNING_KILDE to repository.hent(
                SAKSOPPLYSNING_KILDE, "saksopplysning_id", saksopplysninger.map { it.getValue("id")!! }, grense
            ),
            BEHANDLINGSRESULTAT to repository.hent(BEHANDLINGSRESULTAT, "behandling_id", ider, grense),
            VEDTAK_METADATA to repository.hent(VEDTAK_METADATA, "behandlingsresultat_id", ider, grense),
            LOVVALG_PERIODE to lovvalgsperioder,
            MEDLEMSKAPSPERIODE to medlemskapsperioder,
            ANMODNINGSPERIODE to anmodningsperioder,
            ANMODNINGSPERIODE_SVAR to repository.hent(
                ANMODNINGSPERIODE_SVAR, "anmodningsperiode_id", anmodningsperioder.map { it.getValue("id")!! }, grense
            ),
            UTPEKINGSPERIODE to repository.hent(UTPEKINGSPERIODE, "beh_resultat_id", ider, grense),
            HELSEUTGIFT_DEKKES_PERIODE to helseutgiftDekkesPerioder,
            TIDLIGERE_MEDLEMSPERIODE to repository.hent(TIDLIGERE_MEDLEMSPERIODE, "behandling_id", ider, grense),
            VILKAARSRESULTAT to vilkårsresultater,
            VILKAAR_BEGRUNNELSE to repository.hent(
                VILKAAR_BEGRUNNELSE, "vilkaar_resultat_id", vilkårsresultater.map { it.getValue("id")!! }, grense
            ),
            AVKLARTEFAKTA to avklarteFakta,
            AVKLARTEFAKTA_REGISTRERING to repository.hent(
                AVKLARTEFAKTA_REGISTRERING, "avklartefakta_id", avklarteFakta.map { it.getValue("id")!! }, grense
            ),
            KONTROLLRESULTAT to repository.hent(KONTROLLRESULTAT, "beh_resultat_id", ider, grense),
            BEHANDLINGSRES_BEGRUNNELSE to repository.hent(BEHANDLINGSRES_BEGRUNNELSE, "beh_resultat_id", ider, grense),
            TRYGDEAVGIFTSPERIODE to trygdeavgiftsperioder,
            TRYGDEAVGIFTSPERIODE_GRUNNLAG to grunnlag,
            INNTEKTSPERIODE to repository.hent(
                INNTEKTSPERIODE, "id", avgiftsrader.mapNotNull { it["inntektsperiode_id"] }, grense
            ),
            SKATTEFORHOLD_TIL_NORGE to repository.hent(
                SKATTEFORHOLD_TIL_NORGE, "id", avgiftsrader.mapNotNull { it["skatteforhold_id"] }, grense
            ),
            AARSAVREGNING to repository.hent(AARSAVREGNING, "behandlingsresultat_id", ider, grense),
            UTKAST_BREV to repository.hent(UTKAST_BREV, "behandling_id", ider, grense),
            OPPGAVE_TILBAKELEGGING to repository.hent(
                OPPGAVE_TILBAKELEGGING, "oppgave_id", behandlinger.mapNotNull { it["oppgave_id"] }, grense
            ),
            PROSESSINSTANS to repository.hent(PROSESSINSTANS, "behandling_id", ider, grense),
        ).mapValues { (tabell, rader) -> rader.medTabell(tabell) }
    }

    private fun lagSak(
        saksnummer: String,
        sakstabeller: Map<InnsynTabell, List<Rad>>,
        behandlingstabeller: Map<InnsynTabell, List<Rad>>,
        aktørVersjoner: List<Rad>,
        fullmaktVersjoner: List<Rad>,
        aktørHistorikk: List<Rad>,
        feiledeHistorikkrader: List<Rad>,
    ): InnsynSak {
        fun sakens(tabell: InnsynTabell, kolonne: String = "saksnummer") = sakstabeller.getValue(tabell).filter { it[kolonne] == saksnummer }

        val fagsak = sakens(FAGSAK).single()
        val aktører = sakens(AKTOER)
        val aktørIder = aktører.map { it["id"] }.toSet()
        val behandlinger = sakens(BEHANDLING)
        val versjoner = aktørVersjoner.filter { it["saksnummer"] == saksnummer }
        val versjonIder = versjoner.map { it["id"] }.toSet()
        val historikk = aktørHistorikk.filter { it["saksnummer"] == saksnummer }
        val behandlingIder = (behandlinger.map { it["id"] } + sakens(BEHANDLING_DVH, "fagsak_id").map { it["behandling_id"] }).toSet()
        val alleAktørIder = aktørIder + versjonIder + historikk.map { it["id"] }

        return InnsynSak(
            saksnummer = saksnummer,
            gsakSaksnummer = fagsak["gsak_saksnummer"] as Long?,
            fagsak = tilUttrekksrad(fagsak),
            aktører = aktører.map(::tilUttrekksrad),
            fullmakter = sakstabeller.getValue(FULLMAKT).filter { it["aktoer_id"] in aktørIder }.map(::tilUttrekksrad),
            kontaktopplysninger = sakens(KONTAKTOPPLYSNING).map(::tilUttrekksrad),
            digitaleSøknader = sakens(SKJEMA_SAK_MAPPING).map(::tilUttrekksrad),
            behandlinger = behandlinger.map { lagBehandling(it, behandlingstabeller) },
            historikk = Sakshistorikk(
                fagsak = sakens(FAGSAK_DVH, "fagsak_id").map(::tilUttrekksrad),
                behandlinger = sakens(BEHANDLING_DVH, "fagsak_id").map(::tilUttrekksrad),
                aktører = historikk.map(::tilUttrekksrad),
                feiledeHistorikkrader = feiledeHistorikkrader(feiledeHistorikkrader, behandlingIder, alleAktørIder),
                aktørVersjoner = versjoner.map(::tilUttrekksrad),
                fullmaktVersjoner = fullmaktVersjoner.filter { it["aktoer_id"] in versjonIder || it["aktoer_id"] in aktørIder }
                    .map(::tilUttrekksrad),
            ),
        )
    }

    private fun lagBehandling(behandling: Rad, tabeller: Map<InnsynTabell, List<Rad>>): InnsynBehandling {
        val id = behandling.getValue("id")
        fun rader(tabell: InnsynTabell, kolonne: String) = tabeller.getValue(tabell).filter { it[kolonne] == id }
        fun barn(tabell: InnsynTabell, kolonne: String, foreldre: List<Rad>): List<Rad> {
            val forelderIder = foreldre.map { it["id"] }.toSet()
            return tabeller.getValue(tabell).filter { it[kolonne] in forelderIder }
        }

        val saksopplysninger = rader(SAKSOPPLYSNING, "behandling_id")
        val anmodningsperioder = rader(ANMODNINGSPERIODE, "beh_resultat_id")
        val vilkårsresultater = rader(VILKAARSRESULTAT, "beh_resultat_id")
        val avklarteFakta = rader(AVKLARTEFAKTA, "beh_resultat_id")
        val medlemskapsperiodeIder = rader(MEDLEMSKAPSPERIODE, "behandlingsresultat_id").map { it["id"] }.toSet()
        val lovvalgsperiodeIder = rader(LOVVALG_PERIODE, "beh_resultat_id").map { it["id"] }.toSet()
        val helseutgiftDekkesPeriodeIder = rader(HELSEUTGIFT_DEKKES_PERIODE, "beh_resultat_id").map { it["id"] }.toSet()
        // Periodetabellene har hver sin id-sekvens, så samme id kan finnes i flere av dem.
        val trygdeavgiftsperioder = tabeller.getValue(TRYGDEAVGIFTSPERIODE).filter {
            it["medlemskapsperiode_id"] in medlemskapsperiodeIder || it["lovvalg_periode_id"] in lovvalgsperiodeIder ||
                it["helseutgift_dekkes_periode_id"] in helseutgiftDekkesPeriodeIder
        }
        val grunnlag = barn(TRYGDEAVGIFTSPERIODE_GRUNNLAG, "trygdeavgiftsperiode_id", trygdeavgiftsperioder)
        val avgiftsrader = trygdeavgiftsperioder + grunnlag
        val inntektsperiodeIder = avgiftsrader.mapNotNull { it["inntektsperiode_id"] }.toSet()
        val skatteforholdIder = avgiftsrader.mapNotNull { it["skatteforhold_id"] }.toSet()

        return InnsynBehandling(
            behandling = tilUttrekksrad(behandling),
            behandlingsårsaker = rader(BEHANDLINGSAARSAK, "behandling_id").map(::tilUttrekksrad),
            notater = rader(BEHANDLINGSNOTAT, "behandling_id").map(::tilUttrekksrad),
            mottatteOpplysninger = rader(MOTTATTEOPPLYSNINGER, "behandling_id").map(::tilUttrekksrad),
            saksopplysninger = saksopplysninger.map(::tilUttrekksrad),
            saksopplysningKilder = barn(SAKSOPPLYSNING_KILDE, "saksopplysning_id", saksopplysninger).map(::tilUttrekksrad),
            behandlingsresultat = rader(BEHANDLINGSRESULTAT, "behandling_id").singleOrNull()?.let(::tilUttrekksrad),
            vedtakMetadata = rader(VEDTAK_METADATA, "behandlingsresultat_id").singleOrNull()?.let(::tilUttrekksrad),
            lovvalgsperioder = rader(LOVVALG_PERIODE, "beh_resultat_id").map(::tilUttrekksrad),
            medlemskapsperioder = rader(MEDLEMSKAPSPERIODE, "behandlingsresultat_id").map(::tilUttrekksrad),
            anmodningsperioder = anmodningsperioder.map(::tilUttrekksrad),
            anmodningsperiodeSvar = barn(ANMODNINGSPERIODE_SVAR, "anmodningsperiode_id", anmodningsperioder).map(::tilUttrekksrad),
            utpekingsperioder = rader(UTPEKINGSPERIODE, "beh_resultat_id").map(::tilUttrekksrad),
            helseutgiftDekkesPerioder = rader(HELSEUTGIFT_DEKKES_PERIODE, "beh_resultat_id").map(::tilUttrekksrad),
            tidligereMedlemsperioder = rader(TIDLIGERE_MEDLEMSPERIODE, "behandling_id").map(::tilUttrekksrad),
            vilkårsresultater = vilkårsresultater.map(::tilUttrekksrad),
            vilkårBegrunnelser = barn(VILKAAR_BEGRUNNELSE, "vilkaar_resultat_id", vilkårsresultater).map(::tilUttrekksrad),
            avklarteFakta = avklarteFakta.map(::tilUttrekksrad),
            avklarteFaktaRegistreringer = barn(AVKLARTEFAKTA_REGISTRERING, "avklartefakta_id", avklarteFakta).map(::tilUttrekksrad),
            kontrollresultater = rader(KONTROLLRESULTAT, "beh_resultat_id").map(::tilUttrekksrad),
            behandlingsresultatBegrunnelser = rader(BEHANDLINGSRES_BEGRUNNELSE, "beh_resultat_id").map(::tilUttrekksrad),
            trygdeavgiftsperioder = trygdeavgiftsperioder.map(::tilUttrekksrad),
            trygdeavgiftsperiodeGrunnlag = grunnlag.map(::tilUttrekksrad),
            inntektsperioder = tabeller.getValue(INNTEKTSPERIODE).filter { it["id"] in inntektsperiodeIder }.map(::tilUttrekksrad),
            skatteforhold = tabeller.getValue(SKATTEFORHOLD_TIL_NORGE).filter { it["id"] in skatteforholdIder }.map(::tilUttrekksrad),
            årsavregninger = rader(AARSAVREGNING, "behandlingsresultat_id").map(::tilUttrekksrad),
            utkastBrev = rader(UTKAST_BREV, "behandling_id").map(::tilUttrekksrad),
            oppgaveTilbakelegginger = behandling["oppgave_id"]?.let { oppgaveId ->
                tabeller.getValue(OPPGAVE_TILBAKELEGGING).filter { it["oppgave_id"] == oppgaveId }
            }.orEmpty().map(::tilUttrekksrad),
            prosessinstanser = rader(PROSESSINSTANS, "behandling_id").map(::tilUttrekksrad),
        )
    }

    private data class AktørRad(val id: Long, val saksnummer: String)

    /** Nåværende aktørrader for henne i saker der hun ikke er bruker. */
    private fun finnRollerIAndreSaker(identer: Personidenter, brukersaker: List<String>, grense: Uttrekksgrense): List<AktørRad> =
        repository.hent(AKTOER, listOf("person_ident" to identer.folkeregisteridenter, "aktoer_id" to identer.aktørIder), grense)
            .map { AktørRad(it.getValue("id") as Long, it.getValue("saksnummer") as String) }
            .filter { it.saksnummer !in brukersaker }
            .distinct()

    private fun lagRollerIAndreSaker(
        brukersaker: List<String>,
        roller: List<AktørRad>,
        aktørVersjoner: List<Rad>,
        fullmaktVersjoner: List<Rad>,
        aktørHistorikk: List<Rad>,
        feiledeHistorikkrader: List<Rad>,
        grense: Uttrekksgrense,
    ): List<RolleIAnnenSak> {
        val aktører = repository.hent(AKTOER, "id", roller.map { it.id }, grense).medTabell(AKTOER)
        val fullmakter = repository.hent(FULLMAKT, "aktoer_id", roller.map { it.id }, grense)
        val versjoner = aktørVersjoner.filter { it["saksnummer"] !in brukersaker }
        val historikk = aktørHistorikk.filter { it["saksnummer"] !in brukersaker }
        val saksnumre = (aktører.map { it["saksnummer"] } + versjoner.map { it["saksnummer"] } + historikk.map { it["saksnummer"] })
            .filterIsInstance<String>().distinct().sorted()

        return saksnumre.map { saksnummer ->
            val sakensAktører = aktører.filter { it["saksnummer"] == saksnummer }
            val sakensVersjoner = versjoner.filter { it["saksnummer"] == saksnummer }
            val sakensHistorikk = historikk.filter { it["saksnummer"] == saksnummer }
            val aktørRadIder = (sakensAktører + sakensVersjoner).map { it["id"] }.toSet()
            RolleIAnnenSak(
                saksnummer = saksnummer,
                aktører = sakensAktører.map(::tilUttrekksrad),
                fullmakter = fullmakter.filter { it["aktoer_id"] in aktørRadIder }.map(::tilUttrekksrad),
                aktørVersjoner = sakensVersjoner.map(::tilUttrekksrad),
                fullmaktVersjoner = fullmaktVersjoner.filter { it["aktoer_id"] in aktørRadIder }.map(::tilUttrekksrad),
                aktørHistorikk = sakensHistorikk.map(::tilUttrekksrad),
                feiledeHistorikkrader = feiledeHistorikkrader(
                    feiledeHistorikkrader, emptySet(), aktørRadIder + sakensHistorikk.map { it["id"] }
                ),
            )
        }
    }

    private fun feiledeHistorikkrader(rader: List<Rad>, behandlingIder: Set<Any?>, aktørIder: Set<Any?>): List<Uttrekksrad> =
        rader.filter {
            when (it["kilde_tabell"]) {
                "BEHANDLING" -> it["kilde_pk"] in behandlingIder
                "AKTOER" -> it["kilde_pk"] in aktørIder
                else -> false
            }
        }.map { rad ->
            tilUttrekksrad(
                mapOf(
                    "kildetabell" to rad["kilde_tabell"],
                    "kilde_id" to rad["kilde_pk"],
                    "dml_flagg" to rad["dml_flagg"],
                    "trans_tid" to rad["trans_tid"],
                    "beskrivelse" to beskrivFeiletHistorikkrad(rad["kilde_tabell"] as String, rad["dml_flagg"] as String?),
                )
            )
        }

    private fun beskrivFeiletHistorikkrad(kildetabell: String, dmlFlagg: String?): String {
        val hva = if (kildetabell == "AKTOER") "Aktøren" else "Behandlingen eller vedtaksresultatet"
        val endring = when (dmlFlagg) {
            "I" -> "ble opprettet"
            "D" -> "ble slettet"
            else -> "ble endret"
        }
        return "$hva $endring, men endringen ble ikke lagret i historikken."
    }

    private fun søkIAndresSøknader(identer: List<String>, brukersaker: Set<String>, grense: Uttrekksgrense): List<SøknadTreff> {
        val mottatte = repository.søkICLob(
            fra = "mottatteopplysninger m join behandling b on b.id = m.behandling_id",
            kolonne = "m.original_data",
            felt = listOf("m.id", "m.behandling_id", "b.saksnummer"),
            identer = identer,
            grense = grense,
        ).map { Treffrad(it, MOTTATTEOPPLYSNINGER.navn, it["id"].toString(), it["behandling_id"] as Long?) }
        val skjemaer = repository.søkICLob(
            fra = "skjema_sak_mapping",
            kolonne = "original_data",
            felt = listOf("skjema_id", "saksnummer"),
            identer = identer,
            grense = grense,
        ).map { Treffrad(it, SKJEMA_SAK_MAPPING.navn, it["skjema_id"].toString(), null) }

        return (mottatte + skjemaer)
            .filter { it.saksnummer !in brukersaker }
            .mapNotNull { treff ->
                Identsøk.finn(treff.innhold, identer)?.let {
                    SøknadTreff(treff.saksnummer, treff.tabell, "original_data", treff.radId, treff.behandlingId, it.format, it.stier)
                }
            }
            .sortedWith(compareBy({ it.saksnummer }, { it.tabell }, { it.radId }))
    }

    private class Treffrad(rad: Rad, val tabell: String, val radId: String, val behandlingId: Long?) {
        val saksnummer = rad.getValue("saksnummer") as String
        val innhold = (rad.getValue("innhold") as Tekstdokument).tekst
    }

    companion object {
        private val jsonMapper = JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build()

        internal fun tilUttrekksrad(rad: Rad): Uttrekksrad = buildMap {
            rad.forEach { (kolonne, verdi) ->
                if (kolonne == TABELL) return@forEach
                put(feltnavn(kolonne), if (verdi is Tekstdokument) jsonEllerTekst(verdi.tekst) else verdi)
            }
            val slettet = when {
                rad["dml_flagg"] == "D" -> rad["trans_tid"]
                rad["revtype"] == "DEL" -> rad["revisjonstidspunkt"]
                else -> null
            }
            if (slettet != null) {
                put("slettet", slettet)
                put("slettetAv", "ukjent")
            }
        }

        private fun feltnavn(kolonne: String): String = when (kolonne) {
            "registrert_dato" -> "registrert"
            "endret_dato" -> "endret"
            else -> kolonne.split('_').mapIndexed { i, del -> if (i == 0) del else del.replaceFirstChar { it.uppercase() } }.joinToString("")
        }

        private fun jsonEllerTekst(tekst: String): Any {
            val trimmet = tekst.trimStart()
            if (!trimmet.startsWith("{") && !trimmet.startsWith("[")) return tekst
            return try {
                jsonMapper.readTree(tekst)
            } catch (_: JacksonException) {
                tekst
            }
        }

        /** Intern nøkkel med tabellnavnet, så søket etter andre personer vet hvor en ident står. Tas bort i svaret. */
        internal const val TABELL = "\$tabell"

        private fun List<Rad>.medTabell(tabell: InnsynTabell): List<Rad> = map { it + (TABELL to tabell.navn) }

        internal val Rad.tabellnavn: String? get() = this[TABELL] as String?
    }
}
