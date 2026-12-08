package no.nav.melosys.integrasjon.pdl.dto.identer;

import static no.nav.melosys.integrasjon.pdl.dto.identer.IdentGruppe.AKTORID;
import static no.nav.melosys.integrasjon.pdl.dto.identer.IdentGruppe.FOLKEREGISTERIDENT;

/** {@code historisk} er bare satt når spørringen ber om historikk. */
public record Ident(String ident, IdentGruppe gruppe, Boolean historisk) {
    public boolean erAktørID() {
        return gruppe == AKTORID;
    }

    public boolean erFolkeregisterIdent() {
        return gruppe == FOLKEREGISTERIDENT;
    }
}
