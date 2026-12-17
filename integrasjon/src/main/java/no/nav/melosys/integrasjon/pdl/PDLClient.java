package no.nav.melosys.integrasjon.pdl;

import java.time.Duration;
import java.util.Collection;

import no.nav.melosys.integrasjon.pdl.dto.identer.Identliste;
import no.nav.melosys.integrasjon.pdl.dto.person.Adressebeskyttelse;
import no.nav.melosys.integrasjon.pdl.dto.person.Navn;
import no.nav.melosys.integrasjon.pdl.dto.person.Person;
import no.nav.melosys.integrasjon.pdl.dto.person.Statsborgerskap;
import org.springframework.retry.annotation.Retryable;

@Retryable
public interface PDLClient {
    Identliste hentIdenter(String ident);

    /** Også historiske identer, for eksempel et d-nummer personen har fått fødselsnummer for. */
    Identliste hentIdenterMedHistorikk(String ident);

    /** Ett forsøk, avbrutt etter tidsgrensen, for den som må holde en frist selv. */
    @Retryable(maxAttempts = 1)
    Identliste hentIdenterMedHistorikk(String ident, Duration tidsgrense);

    Person hentBarn(String ident);

    Person hentForelder(String ident);

    Person hentFamilierelasjoner(String ident);

    Person hentPerson(String ident);

    Person hentPersonMedHistorikk(String ident);

    Person hentDoedsbo(String ident);

    Person hentEktefelleEllerPartner(String ident);

    Collection<Adressebeskyttelse> hentAdressebeskyttelser(String ident);

    /** Ett forsøk, avbrutt etter tidsgrensen, for den som må holde en frist selv. */
    @Retryable(maxAttempts = 1)
    Collection<Adressebeskyttelse> hentAdressebeskyttelser(String ident, Duration tidsgrense);

    Collection<Navn> hentNavn(String fnr);

    Collection<Statsborgerskap> hentStatsborgerskap(String ident);
}
