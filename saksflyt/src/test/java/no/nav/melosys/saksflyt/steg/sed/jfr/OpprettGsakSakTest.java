package no.nav.melosys.saksflyt.steg.sed.jfr;

import no.nav.melosys.domain.Behandling;
import no.nav.melosys.domain.Fagsak;
import no.nav.melosys.domain.ProsessDataKey;
import no.nav.melosys.domain.Prosessinstans;
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstyper;
import no.nav.melosys.exception.MelosysException;
import no.nav.melosys.service.oppgave.OppgaveService;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@RunWith(MockitoJUnitRunner.class)
public class OpprettGsakSakTest {

    @Mock
    private OppgaveService oppgaveService;

    private OpprettGsakSak opprettGsakSak;

    @Before
    public void setup() {
        opprettGsakSak = new OpprettGsakSak(oppgaveService);
    }

    @Test
    public void utfør() throws MelosysException {

        String saksnummer = "saksnr";
        Behandlingstyper behandlingstype = Behandlingstyper.REGISTRERING_UNNTAK_NORSK_TRYGD_UTSTASJONERING;
        String aktørID = "aktør";
        Long gsakSaksnummer = 12233L;

        Fagsak fagsak = new Fagsak();
        fagsak.setSaksnummer(saksnummer);

        Behandling behandling = new Behandling();
        behandling.setType(behandlingstype);
        behandling.setFagsak(fagsak);

        Prosessinstans prosessinstans = new Prosessinstans();
        prosessinstans.setBehandling(behandling);
        prosessinstans.setData(ProsessDataKey.AKTØR_ID, aktørID);

        when(oppgaveService.opprettSakForFagsak(any(), any(), anyString())).thenReturn(gsakSaksnummer);
        opprettGsakSak.utfør(prosessinstans);

        assertThat(prosessinstans.getData(ProsessDataKey.GSAK_SAK_ID, Long.class)).isEqualTo(gsakSaksnummer);
    }

}