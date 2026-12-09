package no.nav.melosys.service.innsyn

/** Det Melosys ikke kan svare på. Står i «Om uttrekket», så et tomt felt ikke leses som «ingen har endret dette». */
internal object Begrensninger {
    val faste: List<String> = listOf(
        "Endringer: De fleste tabellene lagrer ikke hvem som endret dem. Ni tabeller har hvem som registrerte raden " +
            "og hvem som endret den sist (registrertAv, registrert, endretAv, endret). Utkast til brev og " +
            "tilbakelagte oppgaver har hvem som lagret utkastet eller la oppgaven tilbake. anmodetAv på " +
            "anmodningsperioder kan mangle, og i en behandling som er kopiert fra en tidligere, kan den vise hvem " +
            "som sendte anmodningen i den tidligere. Utenom statushistorikken, versjonene og digitale søknader slik " +
            "de kom inn (originalData), lagres ikke før-verdiene. Av det som gjelder personen, har bare aktører og " +
            "fullmakter versjonshistorikk (aktørVersjoner og fullmaktVersjoner), og bare sak, behandling, resultat " +
            "og aktør har en rad per endring i statushistorikken (historikk). Migreringer har senere skrevet om " +
            "koder i gamle historikkrader, blant annet behandlingstype, behandlingstema, resultattype, " +
            "behandlingsmåte og rolle.",
        "Overskrevet «endret av» og «registrert av»: En migrering i desember 2019 satte endretAv = MELOSYS på alle " +
            "saker og behandlinger som fantes da. Den satte også registrertAv = MELOSYS på behandlinger som da " +
            "gjaldt forespørsel om trygdetid eller øvrige SED-er (i dag behandlingstema TRYGDETID og " +
            "FORESPØRSEL_TRYGDEMYNDIGHET), og på sakene deres. Navn fra før desember 2019, også i statushistorikken " +
            "(historikk), kan være feil: en feil i Melosys kunne lagre navnet på en saksbehandler som ikke gjorde " +
            "endringen, og det var grunnen til at navnene ble overskrevet. Senere migreringer satte også MELOSYS på " +
            "vedtaksmetadata (2019), på inngangsvilkåret i EU/EØS-saker (2020) og som endretAv på noen " +
            "vedtaksresultater (2022).",
        "Versjonshistorikken er ny: Versjonene av aktører og fullmakter finnes fra 4.1.2024. Endringer og slettinger før " +
            "det etterlater ingen versjoner, og aktører og fullmakter som ikke er endret siden, har ingen versjoner.",
        "Roller i andres saker: En aktør i en annen sak kan ha blitt endret fra én person eller virksomhet til en " +
            "annen. For en rolle personen har eller har hatt der, er versjonene bare med fra tiden personen hadde " +
            "rollen, og bare fra 4.1.2024, da versjonshistorikken startet. Når rollen gikk over til en annen, står " +
            "bare at det skjedde, når og hvem som gjorde endringen, ikke hvem rollen gikk til. Statushistorikken " +
            "(aktørHistorikk) for slike roller er bare med når rollen var registrert på personens aktør-id, så en " +
            "fullmektig som er registrert med fødselsnummer, har ingen statushistorikk i uttrekket. For slike " +
            "roller er feiledeHistorikkrader alltid tom, fordi en feilet historikkrad bare viser hvilken aktørrad " +
            "det gjaldt, ikke hvem som hadde rollen da.",
        "Navn i registrertAv og endretAv: MELOSYS betyr at systemet gjorde endringen uten at en saksbehandler var " +
            "knyttet til den, for eksempel ved mottak av en SED, eller at en migrering skrev over navnet. En NAV-ident " +
            "betyr ikke alltid at saksbehandleren gjorde endringen selv: steg i saksflyten som en saksbehandler startet, " +
            "får saksbehandlerens ident. Et applikasjonsnavn betyr at en annen tjeneste gjorde endringen. " +
            "MELOSYS-8174-PATCH og MELOSYS-8351-PATCH betyr at en datafiks laget raden.",
        "Slettinger: De er harde. En slettet periode, avklart faktum, mottatt opplysning eller vedtaksmetadata " +
            "finnes ikke etterpå. Bare aktører og fullmakter (versjonene) og sak, behandling og aktør (rader med " +
            "dmlFlagg D i historikken) etterlater spor. Et slettet vedtaksresultat får aldri en rad i historikken, " +
            "bare en rad i feiledeHistorikkrader som sier at behandlingen eller vedtaksresultatet ble slettet, og " +
            "når. En slettet rad viser når den ble slettet (slettet), men ikke hvem som slettet den (slettetAv er " +
            "ukjent): funksjonellAv og endretAv er den som endret raden sist. Fullmakter lagrer ikke hvem som " +
            "endret dem, så en slettet fullmakt viser når den ble slettet, men ikke hvem.",
        "Inntekt og skatteforhold som ikke lenger brukes: Når trygdeavgiften blir beregnet på nytt, fjernet eller flyttet " +
            "til nye perioder, kan inntekt og skatteforhold til Norge som var registrert før, fortsatt være lagret. De kan " +
            "ikke knyttes til personen og er ikke med i uttrekket. Uttrekket har bare inntekt og skatteforhold som de " +
            "lagrede trygdeavgiftsperiodene er beregnet av.",
        "Endringer som mangler i historikken: Når historikken ikke fikk lagret en endring av en behandling, et " +
            "vedtaksresultat eller en aktør, står bare hva slags endring det var og når (feiledeHistorikkrader), ikke hva " +
            "som ble endret. I feiledeHistorikkrader skilles det ikke mellom endringer av behandlingen og av " +
            "vedtaksresultatet.",
        "Hvem som har sett på saken: Står i auditloggen, ikke i Melosys-databasen. Det er logginnsyn. Auditloggen " +
            "har bare noen av oppslagene i Melosys, blant annet når en behandling eller et dokument åpnes og ved " +
            "søk på sak eller person. Oppslaget logges på brukeren i saken eller dokumentet, ikke på andre personer " +
            "i saken. Oppslag direkte i databasen står ikke der.",
        "Personen i andres saker: Digitale søknader i andres saker er søkt slik de kom inn (treffIAndresSøknader), med " +
            "saksnummer og hvor i søknaden identen står. Søknader som ble registrert for hånd, og søknadsdata " +
            "registrert i Melosys i andres saker, er ikke søkt. Registeropplysninger som er lagret i andres saker og " +
            "nevner personen, for eksempel familieopplysninger fra PDL, er heller ikke søkt.",
        "Tilbakelagte oppgaver: Bare for den nåværende oppgaven på hver behandling; tabellen har ingen kobling til eldre " +
            "oppgaver.",
        "Tekniske data: Saksflytens data, steg og feilmeldinger, låser, versjonsnumre, kodeverk og tekstblokker er " +
            "ikke med. Noe av dette kan inneholde personopplysninger. Saksflytens type, status og tidspunkter er " +
            "med for saksflyter som er knyttet til en behandling i personens saker (prosessinstanser). Saksflyter som " +
            "ikke er knyttet til en behandling, er ikke med.",
        "melosys-eessi: Lagrer ikke hvem som gjorde noe. Koblingen mellom RINA-sak og fødselsnummer har ikke tidspunkt, og " +
            "sendte SED-er har ikke tidspunkt.",
        "Andre Melosys-tjenester: melosys-skjema-api (digitale søknadsskjemaer, også utkast som aldri ble sendt), " +
            "melosys-skattehendelser (skattehendelser og inntekt) og faktureringskomponenten (fakturaserier) har egne " +
            "databaser med personopplysninger. De er ikke med " +
            "i dette uttrekket og krever et eget oppslag.",
        "Andre personer med adressebeskyttelse: Uttrekket kan ha opplysninger om andre personer, for eksempel " +
            "familiemedlemmer og fullmektiger. Melosys finner dem ved aktørene i personens saker og ved fødselsnumre " +
            "og d-numre (11 sifre) andre steder i det som er lagret, og slår dem opp i PDL. Personer som bare står " +
            "med navn, med aktør-id utenfor aktørene, eller med et utenlandsk nummer, blir ikke funnet. Et " +
            "utenlandsk nummer som ser ut som et fødselsnummer, kan bli slått opp. De som har adressebeskyttelse, " +
            "er merket i andrePersoner, og NKS må vurdere dem før noe sendes brukeren.",
        "Innhold i andre systemer: Dokumenter og brev ligger i Joark og ses i Gosys. SED-innhold ligger i RINA, og de " +
            "fleste SED-er er også journalført i Joark. Oppgaver ligger i Oppgave og fakturaer i faktureringskomponenten og " +
            "OEBS. Medlemskaps- og unntaksperioder ligger i MEDL, der også andre enn Melosys kan ha registrert perioder. " +
            "Uttrekket har referansene og kopiene Melosys selv har lagret (saksopplysninger og mottatteOpplysninger), men " +
            "ikke selve dokumentene, brevene eller fakturaene.",
    )

    fun ikkeSjekketForAdressebeskyttelse(antall: Int) =
        "Andre personer som ikke er sjekket: $antall av de andre personene i uttrekket er ikke sjekket for " +
            "adressebeskyttelse (adressebeskyttet er tom): enten ble de ikke slått opp eller oppslaget feilet " +
            "(gradering IKKE_SJEKKET), eller så fant ikke PDL dem (IKKE_FUNNET_I_PDL). NKS må sjekke dem før noe sendes " +
            "brukeren."
}
