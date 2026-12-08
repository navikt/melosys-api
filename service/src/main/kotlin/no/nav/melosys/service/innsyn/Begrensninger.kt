package no.nav.melosys.service.innsyn

/** Det Melosys ikke kan svare på. Står i «Om uttrekket», så et tomt felt ikke leses som «ingen har endret dette». */
internal object Begrensninger {
    val faste: List<String> = listOf(
        "Endringer: De fleste tabellene lagrer ikke hvem som endret dem. De ni som gjør det, har bare hvem som registrerte " +
            "raden og hvem som endret den sist (registrertAv, registrert, endretAv, endret). Før-verdiene lagres ikke. Av det " +
            "som gjelder personen, har bare aktører og fullmakter versjonshistorikk (aktørVersjoner og fullmaktVersjoner), og " +
            "bare sak, behandling, resultat og aktør har en rad per endring i statushistorikken (historikk).",
        "Overskrevet «endret av» og «registrert av»: En migrering i 2019 satte endretAv = MELOSYS på alle saker og " +
            "behandlinger, og registrertAv = MELOSYS på saker og behandlinger av typene REGISTRERING_UNNTAK_NORSK_TRYGD, " +
            "VURDER_TRYGDETID og ØVRIGE_SED. Hvem det var før, finnes ikke.",
        "Versjonshistorikken er ny: Versjonene av aktører og fullmakter finnes fra 21.12.2023. Endringer og slettinger før " +
            "det etterlater ingen versjoner.",
        "Roller i andres saker: En aktør i en annen sak kan ha blitt endret fra én person eller virksomhet til en annen. " +
            "For en rolle hun har eller har hatt der, er versjonene bare med fra tiden hun hadde rollen, og bare fra " +
            "21.12.2023, da versjonshistorikken startet. Når rollen gikk over til en annen, står bare at det skjedde og når, " +
            "ikke hvem den gikk til. Statushistorikken (aktørHistorikk) for slike roller er bare med når rollen var registrert " +
            "på aktør-id-en hennes, så en fullmektig som er registrert med fødselsnummer, har ingen statushistorikk i " +
            "uttrekket. For slike roller er feiledeHistorikkrader alltid tom, fordi en feilet historikkrad ikke kan knyttes til " +
            "henne.",
        "MELOSYS som navn: Betyr at systemet gjorde endringen, uten innlogget saksbehandler.",
        "Slettinger: De er harde. En slettet periode, avklart faktum, mottatt opplysning eller vedtaksmetadata finnes ikke " +
            "etterpå. Bare aktører og fullmakter (versjonene) og sak, behandling og aktør (rader med dmlFlagg D i historikken) " +
            "etterlater spor. Et slettet vedtaksresultat får aldri en rad i historikken, bare en rad i " +
            "feiledeHistorikkrader som sier at behandlingen eller vedtaksresultatet ble slettet, og når. " +
            "En slettet rad viser når den ble slettet (slettet), men ikke hvem som slettet den (slettetAv er ukjent): " +
            "funksjonellAv og endretAv er den som endret raden sist.",
        "Inntekt og skatteforhold som ikke lenger brukes: Når trygdeavgiften blir beregnet på nytt, fjernet eller flyttet " +
            "til nye perioder, kan inntekt og skatteforhold til Norge som var registrert før, fortsatt være lagret. De kan " +
            "ikke knyttes til personen og er ikke med i uttrekket. Uttrekket har bare inntekt og skatteforhold som de " +
            "lagrede trygdeavgiftsperiodene er beregnet av.",
        "Endringer som mangler i historikken: Når historikken ikke fikk lagret en endring av en behandling, et " +
            "vedtaksresultat eller en aktør, står bare hva slags endring det var og når (feiledeHistorikkrader), ikke hva " +
            "som ble endret. For en behandling skiller ikke Melosys mellom endringer av behandlingen og av vedtaksresultatet.",
        "Hvem som har sett på saken: Står i auditloggen, ikke i Melosys-databasen. Det er logginnsyn.",
        "Henne i andres saker: Søknader i andres saker er søkt slik de kom inn (treffIAndresSøknader), med saksnummer og " +
            "hvor i søknaden identen står. Søknadsdata registrert i Melosys i andres saker er ikke søkt, bare søknadene " +
            "slik de kom inn. Registeropplysninger om henne som er lagret i andres saker, for eksempel familieopplysninger " +
            "fra PDL, er heller ikke søkt.",
        "Tilbakelagte oppgaver: Bare for den nåværende oppgaven på hver behandling; tabellen har ingen kobling til eldre " +
            "oppgaver.",
        "Tekniske data: Saksflytens data, steg og feilmeldinger, feilkøer, låser, versjonsnumre, kodeverk og tekstblokker " +
            "er ikke med. Noe av dette kan inneholde personopplysninger.",
        "melosys-eessi: Lagrer ikke hvem som gjorde noe. Koblingen mellom RINA-sak og fødselsnummer har ikke tidspunkt, og " +
            "sendte SED-er har ikke tidspunkt.",
        "Andre Melosys-tjenester: melosys-skjema-api (digitale søknadsskjemaer, også utkast som aldri ble sendt) og " +
            "melosys-skattehendelser (skattehendelser og inntekt) har egne databaser med personopplysninger. De er ikke med " +
            "i dette uttrekket og krever et eget oppslag.",
        "Andre personer med adressebeskyttelse: Uttrekket kan ha opplysninger om familiemedlemmer og fullmektiger. Har noen " +
            "av dem adressebeskyttelse, er de merket i andrePersoner, og NKS må vurdere dem før noe sendes brukeren.",
        "Innhold i andre systemer: Dokumenter og brev ligger i Joark og ses i Gosys. SED-innhold ligger i RINA og er " +
            "journalført i Joark. Oppgaver ligger i Oppgave, fakturaer i faktureringskomponenten og OEBS, medlemsperioder " +
            "i MEDL. Uttrekket har bare referansene Melosys lagrer.",
    )

    fun ikkeSjekketForAdressebeskyttelse(antall: Int) =
        "Andre personer som ikke er sjekket: $antall av de andre personene i uttrekket kunne ikke slås opp i PDL for " +
            "adressebeskyttelse (adressebeskyttet er tom). NKS må sjekke dem før noe sendes brukeren."
}
