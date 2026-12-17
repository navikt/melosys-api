package no.nav.melosys.service.persondata;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import no.nav.melosys.domain.Behandling;
import no.nav.melosys.domain.person.Dødsbo;
import no.nav.melosys.domain.person.Informasjonsbehov;
import no.nav.melosys.domain.person.PersonMedHistorikk;
import no.nav.melosys.domain.person.Persondata;
import no.nav.melosys.domain.person.Personopplysninger;
import no.nav.melosys.domain.person.Statsborgerskap;
import no.nav.melosys.domain.person.familie.Familiemedlem;
import no.nav.melosys.exception.IkkeFunnetException;
import no.nav.melosys.integrasjon.pdl.PDLClient;
import no.nav.melosys.integrasjon.pdl.dto.HarMetadata;
import no.nav.melosys.integrasjon.pdl.dto.identer.Ident;
import no.nav.melosys.integrasjon.pdl.dto.person.Adressebeskyttelse;
import no.nav.melosys.integrasjon.pdl.dto.person.Person;
import no.nav.melosys.service.behandling.BehandlingService;
import no.nav.melosys.service.kodeverk.KodeverkService;
import no.nav.melosys.service.persondata.familie.FamiliemedlemService;
import no.nav.melosys.service.persondata.mapping.DødsboOversetter;
import no.nav.melosys.service.persondata.mapping.NavnOversetter;
import no.nav.melosys.service.persondata.mapping.PersonMedHistorikkOversetter;
import no.nav.melosys.service.persondata.mapping.PersonopplysningerOversetter;
import no.nav.melosys.service.persondata.mapping.StatsborgerskapOversetter;
import no.nav.melosys.service.saksopplysninger.SaksopplysningerService;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

@Service
@Primary
public class PersondataService implements PersondataFasade {

    private static final Logger log = LoggerFactory.getLogger(PersondataService.class);
    private final BehandlingService behandlingService;
    private final KodeverkService kodeverkService;
    private final PDLClient pdlClient;
    private final SaksopplysningerService saksopplysningerService;
    private final FamiliemedlemService familiemedlemService;

    public static final String PDL_PERSOPL_VERSJON = "1.0";
    public static final String PDL_PERS_SAKS_VERSJON = "1.0";

    public PersondataService(BehandlingService behandlingService,
                             KodeverkService kodeverkService,
                             PDLClient pdlClient,
                             SaksopplysningerService saksopplysningerService,
                             FamiliemedlemService familiemedlemService) {
        this.behandlingService = behandlingService;
        this.kodeverkService = kodeverkService;
        this.pdlClient = pdlClient;
        this.saksopplysningerService = saksopplysningerService;
        this.familiemedlemService = familiemedlemService;
    }

    @Override
    @Cacheable("aktoerID")
    public String hentAktørIdForIdent(String ident) {
        return pdlClient.hentIdenter(ident).identer()
            .stream().filter(Ident::erAktørID)
            .findFirst().map(Ident::ident)
            .orElseThrow(() -> new IkkeFunnetException("Finner ikke aktørID!"));
    }

    @Override
    @Cacheable("folkeregisterIdent")
    public Optional<String> finnFolkeregisterident(String ident) {
        return pdlClient.hentIdenter(ident).identer()
            .stream().filter(Ident::erFolkeregisterIdent)
            .findFirst().map(Ident::ident);
    }

    /** Alle folkeregisteridenter personen har hatt, også historiske. Uten cache, så svaret er ferskt. */
    public List<Ident> hentFolkeregisteridenterMedHistorikk(String ident) {
        return pdlClient.hentIdenterMedHistorikk(ident).identer()
            .stream().filter(Ident::erFolkeregisterIdent)
            .toList();
    }

    /**
     * Alle identer personen har hatt, også historiske, med aktør-id-ene. Uten cache, så svaret er ferskt.
     * Ett forsøk, avbrutt etter tidsgrensen.
     */
    public List<Ident> hentIdenterMedHistorikk(String ident, Duration tidsgrense) {
        return List.copyOf(pdlClient.hentIdenterMedHistorikk(ident, tidsgrense).identer());
    }

    /** Ett forsøk, avbrutt etter tidsgrensen. */
    public List<Adressebeskyttelse> hentAdressebeskyttelser(String ident, Duration tidsgrense) {
        return List.copyOf(pdlClient.hentAdressebeskyttelser(ident, tidsgrense));
    }

    @Override
    @Cacheable("folkeregisterIdent")
    public String hentFolkeregisterident(String ident) {
        return finnFolkeregisterident(ident)
            .orElseThrow(() -> new IkkeFunnetException("Finner ikke folkeregisterident!"));
    }

    @Override
    public Persondata hentPerson(String ident) {
        return hentPerson(ident, Informasjonsbehov.STANDARD);
    }

    @Override
    public Persondata hentPerson(String ident, Informasjonsbehov informasjonsbehov) {
        return switch (informasjonsbehov) {
            case INGEN, STANDARD -> PersonopplysningerOversetter.oversett(pdlClient.hentPerson(ident),
                kodeverkService);
            case MED_FAMILIERELASJONER -> lagPersondataMedFamilie(ident);
        };
    }

    private Persondata lagPersondataMedFamilie(String ident) {
        final Person person = pdlClient.hentPerson(ident);
        return PersonopplysningerOversetter.oversettMedFamilie(person,
            familiemedlemService.hentFamiliemedlemmer(person),
            kodeverkService);
    }

    @Override
    public Persondata hentPersonMedDødsbo(String ident) {
        final Personopplysninger personopplysninger = PersonopplysningerOversetter.oversett(pdlClient.hentPerson(ident), kodeverkService);
        if (!personopplysninger.erPersonDød()) {
            return personopplysninger;
        }
        final Dødsbo dødsbo = DødsboOversetter.oversett(pdlClient.hentDoedsbo(ident), personopplysninger.getNavn(),
            this::finnNavnPåKontaktForDødsbo, kodeverkService);
        return personopplysninger.medDødsbo(dødsbo);
    }

    private String finnNavnPåKontaktForDødsbo(String ident) {
        try {
            return pdlClient.hentNavn(ident).stream()
                .max(Comparator.comparing(n -> n.metadata().datoSistRegistrert()))
                .map(n -> Stream.of(n.fornavn(), n.mellomnavn(), n.etternavn())
                    .filter(StringUtils::isNotBlank)
                    .collect(Collectors.joining(" ")))
                .orElse(null);
        } catch (IkkeFunnetException e) {
            return null;
        }
    }

    @Override
    public PersonMedHistorikk hentPersonMedHistorikk(long behandlingID) {
        final Behandling behandling = behandlingService.hentBehandling(behandlingID);
        final String ident = behandling.getFagsak().hentBrukersAktørID();
        if (behandling.erAktiv()) {
            return hentPersonMedHistorikk(ident);
        }

        return saksopplysningerService.finnPdlPersonhistorikkTilSaksbehandler(behandlingID)
            .orElseGet(() -> PersonMedHistorikkOversetter.lagHistorikkFraTpsData(saksopplysningerService.hentTpsPersonopplysninger(behandlingID), kodeverkService));
    }

    @Override
    public PersonMedHistorikk hentPersonMedHistorikk(String ident) {
        log.debug("Henter person med historikk ved bruk av ident");
        return PersonMedHistorikkOversetter.oversett(pdlClient.hentPersonMedHistorikk(ident), kodeverkService);
    }

    @Override
    public Set<Familiemedlem> hentFamiliemedlemmerFraBehandlingID(long behandlingID) {
        return familiemedlemService.hentFamiliemedlemmerFraBehandlingID(behandlingID);
    }

    @Override
    public Set<Familiemedlem> hentFamiliemedlemmerFraIdent(String ident) {
        return familiemedlemService.hentFamiliemedlemmerFraIdent(ident);
    }

    @Override
    public String hentSammensattNavn(String ident) {
        return pdlClient.hentNavn(ident).stream()
            .max(Comparator.comparing(n -> n.metadata().datoSistRegistrert()))
            .map(NavnOversetter::tilSammensattNavn)
            .orElse(NavnOversetter.UKJENT);
    }

    @Override
    public Set<Statsborgerskap> hentStatsborgerskap(String ident) {
        return pdlClient.hentStatsborgerskap(ident).stream()
            .filter(HarMetadata::erGyldig)
            .map(StatsborgerskapOversetter::oversett)
            .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public boolean harStrengtFortroligAdresse(String ident) {
        return pdlClient.hentAdressebeskyttelser(ident).stream().anyMatch(Adressebeskyttelse::erStrengtFortrolig);
    }
}
