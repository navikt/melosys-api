package no.nav.melosys.domain.dokument.inntekt.tillegsinfo;

import no.nav.melosys.domain.ErPeriode;
import no.nav.melosys.domain.HarPeriode;
import no.nav.melosys.domain.dokument.inntekt.Periode;

import javax.xml.bind.annotation.XmlAccessType;
import javax.xml.bind.annotation.XmlAccessorType;
import javax.xml.bind.annotation.XmlType;
import java.math.BigDecimal;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "AldersUfoereEtterlatteAvtalefestetOgKrigspensjon")
public class AldersUfoereEtterlatteAvtalefestetOgKrigspensjon extends TilleggsinformasjonDetaljer implements HarPeriode {

    public BigDecimal grunnpensjonbeloep;

    public BigDecimal heravEtterlattepensjon;

    public Integer pensjonsgrad;

    public Periode tidsrom;

    public BigDecimal tillegspensjonbeloep;

    public Integer ufoeregradpensjonsgrad;

    @Override
    public ErPeriode getPeriode() {
        return tidsrom;
    }
}
