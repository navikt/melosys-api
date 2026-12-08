package no.nav.melosys.integrasjon.pdl.dto.identer;

public final class Query {
    public static final String HENT_IDENTER_QUERY = """
            query($ident: ID!) {
              hentIdenter(ident: $ident) {
                  identer {
                      ident,
                      gruppe
                  }
              }
            }
            """;

    public static final String HENT_IDENTER_MED_HISTORIKK_QUERY = """
            query($ident: ID!) {
              hentIdenter(ident: $ident, historikk: true) {
                  identer {
                      ident,
                      gruppe,
                      historisk
                  }
              }
            }
            """;

    private Query() {
        throw new UnsupportedOperationException();
    }
}
