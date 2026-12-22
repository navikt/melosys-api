package no.nav.melosys.integrasjon.pdl;

import java.time.Duration;
import java.util.*;
import java.util.function.Predicate;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectWriter;
import no.nav.melosys.exception.IkkeFunnetException;
import no.nav.melosys.exception.IntegrasjonException;
import no.nav.melosys.integrasjon.felles.graphql.GraphQLError;
import no.nav.melosys.integrasjon.felles.graphql.GraphQLRequest;
import no.nav.melosys.integrasjon.felles.graphql.GraphQLResponse;
import no.nav.melosys.integrasjon.pdl.dto.identer.HentIdenterResponse;
import no.nav.melosys.integrasjon.pdl.dto.identer.Identliste;
import no.nav.melosys.integrasjon.pdl.dto.person.*;
import org.apache.commons.collections4.CollectionUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.reactive.function.client.WebClient;

import static no.nav.melosys.integrasjon.pdl.dto.identer.Query.HENT_IDENTER_MED_HISTORIKK_QUERY;
import static no.nav.melosys.integrasjon.pdl.dto.identer.Query.HENT_IDENTER_QUERY;
import static no.nav.melosys.integrasjon.pdl.dto.person.Query.*;

public class PDLClientImpl implements PDLClient {
    private static final Logger log = LoggerFactory.getLogger(PDLClientImpl.class);
    private static final ObjectWriter JSON_WRITER = new ObjectMapper().writer();
    private static final String CALL_ID = "Nav-Call-Id";
    private static final String HISTORIKK = "historikk";
    private static final String IDENT = "ident";
    private static final Predicate<GraphQLError> NOT_FOUND = e -> e.hasExtension() && e.extensions().hasCode(
        PDLFeilkode.NOT_FOUND);
    private final WebClient webClient;

    public PDLClientImpl(WebClient webClient) {
        this.webClient = webClient;
    }

    @Override
    public Identliste hentIdenter(String ident) {
        return hentIdenter(HENT_IDENTER_QUERY, ident, null);
    }

    @Override
    public Identliste hentIdenterMedHistorikk(String ident) {
        return hentIdenter(HENT_IDENTER_MED_HISTORIKK_QUERY, ident, null);
    }

    @Override
    public Identliste hentIdenterMedHistorikk(String ident, Duration tidsgrense) {
        return hentIdenter(HENT_IDENTER_MED_HISTORIKK_QUERY, ident, tidsgrense);
    }

    private Identliste hentIdenter(String query, String ident, Duration tidsgrense) {
        var graphQLRequest = new GraphQLRequest(query, Map.of(IDENT, ident));

        var svar = webClient
            .post()
            .header(CALL_ID, UUID.randomUUID().toString())
            .bodyValue(graphQLRequest)
            .retrieve()
            .bodyToMono(new ParameterizedTypeReference<GraphQLResponse<HentIdenterResponse>>() {
            });
        GraphQLResponse<HentIdenterResponse> response = tidsgrense == null ? svar.block() : svar.block(tidsgrense);

        håndterFeil(response);
        return response.data().hentIdenter();
    }

    @Override
    public Person hentBarn(String ident) {
        return hentPersondata(HENT_BARN_QUERY, ident, false);
    }

    @Override
    public Person hentForelder(String ident) {
        return hentPersondata(HENT_FORELDER_QUERY, ident, false);
    }

    @Override
    public Person hentFamilierelasjoner(String ident) {
        return hentPersondata(HENT_FAMILIERELASJONER_QUERY, ident, false);
    }

    @Override
    public Person hentPerson(String ident) {
        return hentPersondata(HENT_PERSON_QUERY, ident, false);
    }

    @Override
    public Person hentPersonMedHistorikk(String ident) {
        return hentPersondata(HENT_PERSON_HISTORIKK_QUERY, ident, true);
    }

    @Override
    public Person hentDoedsbo(String ident) {
        return hentPersondata(HENT_DOEDSBO_QUERY, ident, false);
    }

    @Override
    public Person hentEktefelleEllerPartner(String ident) {
        return hentPersondata(HENT_EKTEFELLE_ELLER_PARTNER_QUERY, ident, false);
    }

    @Override
    public Collection<Adressebeskyttelse> hentAdressebeskyttelser(String ident) {
        return hentPersondata(HENT_ADRESSEBESKYTTELSE_QUERY, ident, false).adressebeskyttelse();
    }

    @Override
    public Collection<Adressebeskyttelse> hentAdressebeskyttelser(String ident, Duration tidsgrense) {
        return hentPersondata(HENT_ADRESSEBESKYTTELSE_QUERY, ident, false, tidsgrense).adressebeskyttelse();
    }

    @Override
    public Collection<Navn> hentNavn(String ident) {
        return hentPersondata(HENT_NAVN_QUERY, ident, false).navn();
    }

    @Override
    public Collection<Statsborgerskap> hentStatsborgerskap(String ident) {
        return hentPersondata(HENT_STATSBORGERSKAP_QUERY, ident, true).statsborgerskap();
    }

    private Person hentPersondata(String query, String ident, boolean historikk) throws IkkeFunnetException {
        return hentPersondata(query, ident, historikk, null);
    }

    private Person hentPersondata(String query, String ident, boolean historikk, Duration tidsgrense) throws IkkeFunnetException {
        var graphQLRequest = new GraphQLRequest(query, Map.of(HISTORIKK, historikk, IDENT, ident));

        var svar = webClient.post()
            .header(CALL_ID, UUID.randomUUID().toString())
            .bodyValue(graphQLRequest)
            .retrieve()
            .bodyToMono(new ParameterizedTypeReference<GraphQLResponse<HentPersonResponse>>() {
            });
        GraphQLResponse<HentPersonResponse> response = tidsgrense == null ? svar.block() : svar.block(tidsgrense);

        håndterFeil(response);
        return response.data().hentPerson();
    }

    private void håndterFeil(GraphQLResponse<?> response) {
        if (response == null) {
            throw new IntegrasjonException("Respons fra PDL er null!");
        }
        if (!CollectionUtils.isEmpty(response.errors())) {
            if (response.errors().stream().anyMatch(NOT_FOUND)) {
                throw new IkkeFunnetException("Fant ikke ident i PDL.");
            }
            throw new IntegrasjonException("Kall mot PDL feilet: " + tilJSON(response.errors()));
        }
    }

    private String tilJSON(List<GraphQLError> errors) {
        String graphQLErrorsAsJSON = null;
        try {
            graphQLErrorsAsJSON = JSON_WRITER.writeValueAsString(errors);
        } catch (JacksonException e) {
            log.error("GraphQL feil kunne ikke serialiseres: ", e);
        }
        return graphQLErrorsAsJSON;
    }
}
