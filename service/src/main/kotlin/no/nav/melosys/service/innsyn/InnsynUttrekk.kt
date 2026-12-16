package no.nav.melosys.service.innsyn

import java.time.LocalDateTime

/** En rad i svaret: kolonnenavnene i camelCase, og `registrertAv`, `registrert`, `endretAv`, `endret` der tabellen har dem. */
typealias Uttrekksrad = Map<String, Any?>

// toString i klassene under viser ingen identer eller referanse, fordi Spring logger forespørsel og svar på DEBUG.
data class InnsynForespørsel(
    val ident: String?,
    val referanse: String?,
) {
    override fun toString() = "InnsynForespørsel(ident=***, referanse=***)"
}

data class InnsynUttrekk(
    val omUttrekket: OmUttrekket,
    val saker: List<InnsynSak>,
    val rollerIAndreSaker: List<RolleIAnnenSak>,
    val treffIAndresSøknader: List<SøknadTreff>,
) {
    override fun toString() =
        "InnsynUttrekk(omUttrekket=$omUttrekket, saker=${saker.size}, rollerIAndreSaker=${rollerIAndreSaker.size}, " +
            "treffIAndresSøknader=${treffIAndresSøknader.size})"
}

data class OmUttrekket(
    val tidspunkt: LocalDateTime,
    val referanse: String,
    /** Fødsels- og d-numrene personen har hatt ifølge PDL, også historiske. melosys-eessi søker på dem. */
    val identer: List<String>,
    val aktørIder: List<String>,
    val begrensninger: List<String>,
    val andrePersoner: List<AnnenPerson>,
) {
    override fun toString() =
        "OmUttrekket(tidspunkt=$tidspunkt, referanse=***, identer=${identer.size}, aktørIder=${aktørIder.size}, " +
            "begrensninger=${begrensninger.size}, andrePersoner=$andrePersoner)"
}

/** En annen person i uttrekket, for eksempel familie i søknaden eller en fullmektig. */
data class AnnenPerson(
    val ident: String,
    val funnetI: List<String>,
    /** `null` når PDL ikke kunne svare. */
    val adressebeskyttet: Boolean?,
    val gradering: String,
) {
    override fun toString() = "AnnenPerson(ident=***, funnetI=$funnetI, adressebeskyttet=$adressebeskyttet, gradering=$gradering)"
}

/** En sak der personen er bruker. */
data class InnsynSak(
    val saksnummer: String,
    val gsakSaksnummer: Long?,
    val fagsak: Uttrekksrad,
    val aktører: List<Uttrekksrad>,
    val fullmakter: List<Uttrekksrad>,
    val kontaktopplysninger: List<Uttrekksrad>,
    val digitaleSøknader: List<Uttrekksrad>,
    val behandlinger: List<InnsynBehandling>,
    val historikk: Sakshistorikk,
)

data class InnsynBehandling(
    val behandling: Uttrekksrad,
    val behandlingsårsaker: List<Uttrekksrad>,
    val notater: List<Uttrekksrad>,
    val mottatteOpplysninger: List<Uttrekksrad>,
    val saksopplysninger: List<Uttrekksrad>,
    val saksopplysningKilder: List<Uttrekksrad>,
    val behandlingsresultat: Uttrekksrad?,
    val vedtakMetadata: Uttrekksrad?,
    val lovvalgsperioder: List<Uttrekksrad>,
    val medlemskapsperioder: List<Uttrekksrad>,
    val anmodningsperioder: List<Uttrekksrad>,
    val anmodningsperiodeSvar: List<Uttrekksrad>,
    val utpekingsperioder: List<Uttrekksrad>,
    val helseutgiftDekkesPerioder: List<Uttrekksrad>,
    val tidligereMedlemsperioder: List<Uttrekksrad>,
    val vilkårsresultater: List<Uttrekksrad>,
    val vilkårBegrunnelser: List<Uttrekksrad>,
    val avklarteFakta: List<Uttrekksrad>,
    val avklarteFaktaRegistreringer: List<Uttrekksrad>,
    val kontrollresultater: List<Uttrekksrad>,
    val behandlingsresultatBegrunnelser: List<Uttrekksrad>,
    val trygdeavgiftsperioder: List<Uttrekksrad>,
    val trygdeavgiftsperiodeGrunnlag: List<Uttrekksrad>,
    val inntektsperioder: List<Uttrekksrad>,
    val skatteforhold: List<Uttrekksrad>,
    val årsavregninger: List<Uttrekksrad>,
    val utkastBrev: List<Uttrekksrad>,
    val oppgaveTilbakelegginger: List<Uttrekksrad>,
    val prosessinstanser: List<Uttrekksrad>,
)

/** Radene per endring: DVH-tabellene og versjonene av aktører og fullmakter. */
data class Sakshistorikk(
    val fagsak: List<Uttrekksrad>,
    val behandlinger: List<Uttrekksrad>,
    val aktører: List<Uttrekksrad>,
    val feiledeHistorikkrader: List<Uttrekksrad>,
    val aktørVersjoner: List<Uttrekksrad>,
    val fullmaktVersjoner: List<Uttrekksrad>,
)

/** En sak der personen ikke er bruker, men er eller har vært fullmektig, representant eller bruker. */
data class RolleIAnnenSak(
    val saksnummer: String,
    val aktører: List<Uttrekksrad>,
    val fullmakter: List<Uttrekksrad>,
    val aktørVersjoner: List<Uttrekksrad>,
    val fullmaktVersjoner: List<Uttrekksrad>,
    val aktørHistorikk: List<Uttrekksrad>,
    val feiledeHistorikkrader: List<Uttrekksrad>,
)

/** Identen står i en søknad i en annen persons sak. Bare hvor, ikke innholdet, som gjelder den andre personen. */
data class SøknadTreff(
    val saksnummer: String,
    val tabell: String,
    val kolonne: String,
    val radId: String,
    val behandlingId: Long?,
    val format: String,
    val stier: List<String>,
)
