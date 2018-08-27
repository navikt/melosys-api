package no.nav.melosys.domain.dokument.person;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import javax.xml.bind.annotation.XmlRootElement;
import javax.xml.bind.annotation.XmlTransient;
import javax.xml.bind.annotation.adapters.XmlJavaTypeAdapter;

import no.nav.melosys.domain.dokument.SaksopplysningDokument;
import no.nav.melosys.domain.dokument.felles.Land;
import no.nav.melosys.domain.dokument.jaxb.LocalDateXmlAdapter;

/**
 * Representerer svar fra personregisteret (TPS)
 * 
 * TODO (Farjam 2017-09-19): Trenger revisjon, se EESSI2-279.
 *  
 */
@XmlRootElement
public class PersonDokument extends SaksopplysningDokument {

    public String fnr;

    public Sivilstand sivilstand;

    /** Kodeverk: Landkoder */
    public Land statsborgerskap;

    /** Kodeverk: Kjønnstyper */
    public KjoennsType kjønn;

    public String sammensattNavn;

    public List<Familiemedlem> familiemedlemmer = new ArrayList<>();

    @XmlJavaTypeAdapter(LocalDateXmlAdapter.class)
    public LocalDate fødselsdato;

    @XmlJavaTypeAdapter(LocalDateXmlAdapter.class)
    public LocalDate dødsdato;

    public Diskresjonskode diskresjonskode;

    public Personstatus personstatus;

    public LocalDate statsborgerskapDato;

    public Bostedsadresse bostedsadresse = new Bostedsadresse();

    public UstrukturertAdresse postadresse = new UstrukturertAdresse();

    public MidlertidigPostadresse midlertidigPostadresse = new MidlertidigPostadresse();

    @XmlTransient
    public boolean erEgenAnsatt; // FIXME : MELOSYS-1580

}
