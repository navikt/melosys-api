package no.nav.melosys.integrasjon.dokgen;

import java.util.ArrayList;
import java.util.List;
import jakarta.annotation.Nullable;

import no.nav.melosys.domain.Kontaktopplysning;
import no.nav.melosys.domain.adresse.StrukturertAdresse;
import no.nav.melosys.domain.brev.DokgenBrevbestilling;
import no.nav.melosys.domain.brev.Postadresse;
import no.nav.melosys.domain.dokument.organisasjon.OrganisasjonDokument;
import no.nav.melosys.domain.kodeverk.Mottakerroller;
import no.nav.melosys.domain.person.Dødsbo;
import no.nav.melosys.domain.person.Persondata;
import no.nav.melosys.integrasjon.dokgen.dto.felles.Mottaker;

import static org.springframework.util.StringUtils.hasText;

public final class DokgenAdresseMapper {

    private DokgenAdresseMapper() {
    }

    public static String mapNavn(OrganisasjonDokument org, Persondata persondata) {
        if (org != null) {
            return org.getNavn();
        }
        Dødsbo dødsbo = finnDødsboMedGyldigKontakt(persondata);
        return dødsbo != null ? dødsbo.getMottakernavn() : persondata.getSammensattNavn();
    }

    // Brev til døde personer sendes til kontakten for dødsboet, så brevet skal vise samme adresse (MELOSYS-8392).
    private static Postadresse hentPostadresse(Persondata persondata) {
        Dødsbo dødsbo = finnDødsboMedGyldigKontakt(persondata);
        return dødsbo != null ? dødsbo.getPostadresse() : persondata.hentGjeldendePostadresse();
    }

    @Nullable
    private static Dødsbo finnDødsboMedGyldigKontakt(Persondata persondata) {
        Dødsbo dødsbo = persondata.finnDødsbo();
        return dødsbo != null && dødsbo.harGyldigKontakt() ? dødsbo : null;
    }

    @Nullable
    public static List<String> mapAdresselinjer(OrganisasjonDokument org, String kontaktperson,
                                                Kontaktopplysning kontaktopplysning, Persondata persondata) {
        List<String> adresselinjer;
        if (org == null) {
            Postadresse postadresse = hentPostadresse(persondata);
            adresselinjer = postadresse != null ? postadresse.adresselinjer() : null;
        } else {
            StrukturertAdresse orgAdresse = org.hentTilgjengeligAdresse();
            adresselinjer = new ArrayList<>();
            if (hasText(kontaktperson)) {
                adresselinjer.add("Att: " + kontaktperson);
            } else if (kontaktopplysning != null && hasText(kontaktopplysning.getKontaktNavn())) {
                adresselinjer.add("Att: " + kontaktopplysning.getKontaktNavn());
            }

            adresselinjer.add(orgAdresse.getGatenavn() +
                ((orgAdresse.getHusnummerEtasjeLeilighet() == null) ? "" : " " + orgAdresse.getHusnummerEtasjeLeilighet()));
        }
        return adresselinjer;
    }

    public static String mapPostnr(OrganisasjonDokument org, Persondata persondata) {
        String postNr;
        if (org == null) {
            Postadresse postadresse = hentPostadresse(persondata);
            postNr = postadresse != null ? postadresse.postnr() : null;
        } else {
            StrukturertAdresse orgAdresse = org.hentTilgjengeligAdresse();
            postNr = orgAdresse.getPostnummer();
        }
        return postNr;
    }

    public static String mapPoststed(OrganisasjonDokument org) {
        return mapPoststed(org, null);
    }

    public static String mapPoststed(OrganisasjonDokument org, Persondata persondata) {
        String poststed;
        if (org == null) {
            Postadresse postadresse = hentPostadresse(persondata);
            poststed = postadresse != null ? postadresse.poststed() : null;
        } else {
            StrukturertAdresse orgAdresse = org.hentTilgjengeligAdresse();
            poststed = orgAdresse.getPoststed();
        }
        return poststed;
    }

    @Nullable
    public static String mapLandForAdresse(OrganisasjonDokument org, Persondata persondata) {
        String landkode;
        if (org == null) {
            Postadresse postadresse = hentPostadresse(persondata);
            landkode = postadresse != null ? postadresse.landkode() : null;
        } else {
            StrukturertAdresse orgAdresse = org.hentTilgjengeligAdresse();
            landkode = orgAdresse.getLandkode() != null ? orgAdresse.getLandkode() : null;
        }
        return landkode;
    }

    public static String mapRegionForAdresse(OrganisasjonDokument org, Persondata persondata) {
        String region;
        if (org == null) {
            Postadresse postadresse = hentPostadresse(persondata);
            region = postadresse != null ? postadresse.region() : null;
        } else {
            StrukturertAdresse orgAdresse = org.hentTilgjengeligAdresse();
            region = orgAdresse.getRegion() != null ? orgAdresse.getRegion() : null;
        }
        return region;
    }

    public static Mottaker mapMottaker(DokgenBrevbestilling brevbestilling, Mottakerroller mottakerType) {
        if (mottakerType == Mottakerroller.UTENLANDSK_TRYGDEMYNDIGHET && brevbestilling.getUtenlandskMyndighet() != null) {
            var utenlandskMyndighet = brevbestilling.getUtenlandskMyndighet();
            return new Mottaker(
                utenlandskMyndighet.getNavn(),
                utenlandskMyndighet.getGateadresseAsList(),
                utenlandskMyndighet.getPostnummer(),
                utenlandskMyndighet.getPoststed(),
                utenlandskMyndighet.getLand(),
                mottakerType.getKode(),
                null
            );
        }

        OrganisasjonDokument org = brevbestilling.getOrg();
        Persondata personMottaker = brevbestilling.getPersonMottaker();
        return new Mottaker(
            mapNavn(org, personMottaker),
            mapAdresselinjer(org, brevbestilling.getKontaktpersonNavn(), brevbestilling.getKontaktopplysning(), personMottaker),
            mapPostnr(org, personMottaker),
            mapPoststed(org, personMottaker),
            mapLandForAdresse(org, personMottaker),
            mottakerType.getKode(),
            mapRegionForAdresse(org, personMottaker)
        );
    }
}
