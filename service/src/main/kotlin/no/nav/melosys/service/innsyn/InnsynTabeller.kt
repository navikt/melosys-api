package no.nav.melosys.service.innsyn

/**
 * En tabell i innsynsuttrekket: kolonnene som er med, og kolonnene som er utelatt med begrunnelse. Skjematesten
 * (`InnsynSkjemaIT`) feiler når en kolonne verken er med eller utelatt, så nye personopplysninger ikke faller ut stille.
 */
class InnsynTabell(
    val navn: String,
    val kolonner: List<String>,
    val utelatt: Map<String, String> = emptyMap(),
    val sortering: String = kolonner.first(),
)

object InnsynTabeller {
    private const val VERSJON = "versjonsnummer for dataformatet, teknisk"
    private const val LØPENUMMER = "teknisk løpenummer for raden"
    private const val REVISJONSNUMMER = "revisjonsnummer, teknisk; tidspunktet står som revisjonstidspunkt"

    private val REGISTRERINGSINFO = listOf("registrert_dato", "registrert_av", "endret_dato", "endret_av")

    val FAGSAK = InnsynTabell(
        "fagsak",
        listOf("saksnummer", "gsak_saksnummer", "fagsak_type", "tema", "status", "betalingsvalg") + REGISTRERINGSINFO,
    )
    val AKTOER = InnsynTabell(
        "aktoer",
        listOf(
            "id", "saksnummer", "rolle", "aktoer_id", "person_ident", "orgnr", "eu_eos_institusjon_id",
            "trygdemyndighet_land", "utenlandsk_person_id",
        ) + REGISTRERINGSINFO,
    )
    val FULLMAKT = InnsynTabell("fullmakt", listOf("id", "aktoer_id", "type"))
    val KONTAKTOPPLYSNING = InnsynTabell(
        "kontaktopplysning",
        listOf("saksnummer", "orgnr", "kontakt_navn", "kontakt_orgnr", "kontakt_telefon"),
    )
    val SKJEMA_SAK_MAPPING = InnsynTabell(
        "skjema_sak_mapping",
        listOf("skjema_id", "saksnummer", "mottatte_opplysninger_id", "journalpost_id", "innsendt_dato", "opprettet_dato", "original_data"),
        sortering = "opprettet_dato",
    )
    val BEHANDLING = InnsynTabell(
        "behandling",
        listOf(
            "id", "saksnummer", "beh_type", "beh_tema", "status", "behandlingsfrist", "opprinnelig_behandling_id",
            "initierende_journalpost_id", "initierende_dokument_id", "oppgave_id", "siste_opplysninger_hentet_dato",
            "dokumentasjon_svarfrist_dato",
        ) + REGISTRERINGSINFO,
    )
    val BEHANDLINGSAARSAK = InnsynTabell(
        "behandlingsaarsak",
        listOf("behandling_id", "aarsak_type", "aarsak_fritekst", "mottak_dato"),
    )
    val BEHANDLINGSNOTAT = InnsynTabell(
        "behandlingsnotat",
        listOf("id", "behandling_id", "tekst") + REGISTRERINGSINFO,
    )
    val MOTTATTEOPPLYSNINGER = InnsynTabell(
        "mottatteopplysninger",
        listOf(
            "id", "behandling_id", "type", "mottaksdato", "ekstern_referanse_id", "registrert_dato", "endret_dato",
            "data", "original_data",
        ),
        utelatt = mapOf("versjon" to VERSJON),
    )
    val SAKSOPPLYSNING = InnsynTabell(
        "saksopplysning",
        listOf("id", "behandling_id", "opplysning_type", "registrert_dato", "endret_dato", "dokument"),
        utelatt = mapOf("versjon" to VERSJON),
    )
    val SAKSOPPLYSNING_KILDE = InnsynTabell(
        "saksopplysning_kilde",
        listOf("id", "saksopplysning_id", "kildesystem", "mottatt_dokument"),
        utelatt = mapOf("versjon" to VERSJON),
    )
    val BEHANDLINGSRESULTAT = InnsynTabell(
        "behandlingsresultat",
        listOf(
            "behandling_id", "behandlingsmaate", "resultat_type", "fastsatt_av_land", "begrunnelse_fritekst",
            "innledning_fritekst", "ny_vurdering_bakgrunn", "trygdeavgift_fritekst", "trygdeavgift_type",
            "utfall_registrering_unntak", "utfall_utpeking", "fakturaserie_referanse",
        ) + REGISTRERINGSINFO,
    )
    val VEDTAK_METADATA = InnsynTabell(
        "vedtak_metadata",
        listOf("behandlingsresultat_id", "vedtak_type", "vedtak_dato", "vedtak_klagefrist") + REGISTRERINGSINFO,
    )
    val LOVVALG_PERIODE = InnsynTabell(
        "lovvalg_periode",
        listOf(
            "id", "beh_resultat_id", "fom_dato", "tom_dato", "lovvalgsland", "lovvalg_bestemmelse", "tillegg_bestemmelse",
            "innvilgelse_resultat", "medlemskapstype", "trygde_dekning", "medlperiode_id", "kilde",
        ),
    )
    val MEDLEMSKAPSPERIODE = InnsynTabell(
        "medlemskapsperiode",
        listOf(
            "id", "behandlingsresultat_id", "fom_dato", "tom_dato", "innvilgelse_resultat", "medlemskapstype",
            "trygde_dekning", "bestemmelse", "medlperiode_id", "kilde",
        ),
    )
    val ANMODNINGSPERIODE = InnsynTabell(
        "anmodningsperiode",
        listOf(
            "id", "beh_resultat_id", "fom_dato", "tom_dato", "lovvalgsland", "lovvalg_bestemmelse", "tillegg_bestemmelse",
            "unntak_fra_lovvalgsland", "unntak_fra_bestemmelse", "trygde_dekning", "medlperiode_id", "sendt_utland",
            "anmodet_av", "er_fjernarbeid_twfa", "skal_beregne_trygdeavgift",
        ),
    )
    val ANMODNINGSPERIODE_SVAR = InnsynTabell(
        "anmodningsperiode_svar",
        listOf("anmodningsperiode_id", "svar_type", "begrunnelse_fritekst", "innvilget_fom_dato", "innvilget_tom_dato", "registrert_dato"),
    )
    val UTPEKINGSPERIODE = InnsynTabell(
        "utpekingsperiode",
        listOf(
            "id", "beh_resultat_id", "fom_dato", "tom_dato", "lovvalgsland", "lovvalgsbestemmelse", "tilleggsbestemmelse",
            "medlperiode_id", "sendt_utland",
        ),
    )
    val HELSEUTGIFT_DEKKES_PERIODE = InnsynTabell(
        "helseutgift_dekkes_periode",
        listOf("id", "beh_resultat_id", "fom_dato", "tom_dato", "bosted_landkode", "kilde"),
    )
    val TIDLIGERE_MEDLEMSPERIODE = InnsynTabell("tidligere_medlemsperiode", listOf("behandling_id", "periode_id"))
    val VILKAARSRESULTAT = InnsynTabell(
        "vilkaarsresultat",
        listOf("id", "beh_resultat_id", "vilkaar", "oppfylt", "begrunnelse_fritekst", "begrunnelse_fritekst_eessi") + REGISTRERINGSINFO,
    )
    val VILKAAR_BEGRUNNELSE = InnsynTabell(
        "vilkaar_begrunnelse",
        listOf("id", "vilkaar_resultat_id", "kode") + REGISTRERINGSINFO,
    )
    val AVKLARTEFAKTA = InnsynTabell(
        "avklartefakta",
        listOf("id", "beh_resultat_id", "type", "referanse", "subjekt", "fakta", "begrunnelse_fritekst"),
    )
    val AVKLARTEFAKTA_REGISTRERING = InnsynTabell(
        "avklartefakta_registrering",
        listOf("id", "avklartefakta_id", "begrunnelse") + REGISTRERINGSINFO,
    )
    val KONTROLLRESULTAT = InnsynTabell("kontrollresultat", listOf("id", "beh_resultat_id", "begrunnelse"))
    val BEHANDLINGSRES_BEGRUNNELSE = InnsynTabell("behandlingsres_begrunnelse", listOf("id", "beh_resultat_id", "kode"))
    val TRYGDEAVGIFTSPERIODE = InnsynTabell(
        "trygdeavgiftsperiode",
        listOf(
            "id", "periode_fra", "periode_til", "trygdeavgift_beloep_mnd_verdi", "trygdeavgift_beloep_mnd_valuta",
            "trygdesats", "beregningsregel", "avgiftsdel", "medlemskapsperiode_id", "lovvalg_periode_id",
            "helseutgift_dekkes_periode_id", "inntektsperiode_id", "skatteforhold_id", "beregningsdetaljer",
        ),
    )
    val TRYGDEAVGIFTSPERIODE_GRUNNLAG = InnsynTabell(
        "trygdeavgiftsperiode_grunnlag",
        listOf(
            "id", "trygdeavgiftsperiode_id", "medlemskapsperiode_id", "lovvalgsperiode_id", "helseutgift_dekkes_periode_id",
            "inntektsperiode_id", "skatteforhold_id",
        ),
    )
    val INNTEKTSPERIODE = InnsynTabell(
        "inntektsperiode",
        listOf(
            "id", "fom_dato", "tom_dato", "inntektskilde_type", "avgiftspliktig_inntekt_mnd_verdi",
            "avgiftspliktig_inntekt_mnd_valuta", "avgiftspliktig_inntekt_total_verdi", "avgiftspliktig_inntekt_total_valuta",
            "aga_betales_til_skatt",
        ),
    )
    val SKATTEFORHOLD_TIL_NORGE = InnsynTabell(
        "skatteforhold_til_norge",
        listOf("id", "fom_dato", "tom_dato", "skatteplikt_type"),
    )
    val AARSAVREGNING = InnsynTabell(
        "aarsavregning",
        listOf(
            "behandlingsresultat_id", "aar", "tidligere_resultat_id", "tidligere_fakturert_beloep", "beregnet_avgift_belop",
            "til_fakturering_beloep", "har_innbetalt_trygdeavgift", "innbetalt_trygdeavgift", "endelig_avgift_valg",
            "manuelt_avgift_beloep", "har_skjoennsfastsatt_inntektsgrunnlag",
        ),
    )
    val UTKAST_BREV = InnsynTabell(
        "utkast_brev",
        listOf("id", "behandling_id", "lagringsdato", "lagret_av_saksbehandler", "brevbestilling_utkast"),
    )
    val OPPGAVE_TILBAKELEGGING = InnsynTabell(
        "oppgave_tilbakelegging",
        listOf("id", "oppgave_id", "saksbehandler_id", "begrunnelse", "registrert_dato"),
    )
    val PROSESSINSTANS = InnsynTabell(
        "prosessinstans",
        listOf("behandling_id", "prosess_type", "status", "registrert_dato", "endret_dato"),
        utelatt = mapOf(
            "uuid" to "teknisk id for saksflyten",
            "data" to "saksflytens data, teknisk",
            "sist_fullfort_steg" to "saksflytens steg, teknisk",
            "sed_laas_referanse" to "lås, teknisk",
            "prioritet" to "teknisk kø-prioritet",
        ),
        sortering = "registrert_dato",
    )
    val FAGSAK_DVH = InnsynTabell(
        "fagsak_dvh",
        listOf(
            "fagsak_id", "gsak_saksnummer", "fagsak_type", "tema", "status", "dml_flagg", "trans_tid", "registrert_tid",
            "registrert_av", "funksjonell_tid", "funksjonell_av",
        ),
        utelatt = mapOf("trans_id" to LØPENUMMER),
        sortering = "trans_tid, trans_id",
    )
    val BEHANDLING_DVH = InnsynTabell(
        "behandling_dvh",
        listOf(
            "behandling_id", "fagsak_id", "kildetabell", "dml_flagg", "trans_tid", "enhet", "status", "beh_type", "beh_tema",
            "resultat_type", "behandlingsmaate", "fastsatt_av_land", "siste_opplysninger_hentet_dato",
            "dokumentasjon_svarfrist_dato", "initierende_journalpost_id", "initierende_dokument_id", "registrert_tid",
            "registrert_av", "funksjonell_tid", "funksjonell_av",
        ),
        utelatt = mapOf("trans_id" to LØPENUMMER),
        sortering = "trans_tid, trans_id",
    )
    val AKTOR_DVH = InnsynTabell(
        "aktor_dvh",
        listOf(
            "id", "saksnummer", "rolle", "aktoer_id", "orgnr", "eu_eos_institusjon_id", "trygdemyndighet_land",
            "utenlandsk_person_id", "representerer", "dml_flagg", "trans_tid", "registrert_tid", "registrert_av",
            "funksjonell_tid", "funksjonell_av",
        ),
        utelatt = mapOf("trans_id" to LØPENUMMER),
        sortering = "trans_tid, trans_id",
    )
    val FEILLOGG_DVH = InnsynTabell(
        "feillogg_dvh",
        listOf("kilde_tabell", "kilde_pk", "dml_flagg", "trans_tid"),
        utelatt = mapOf(
            "trans_id" to LØPENUMMER,
            "sqlcode" to "feilkoden fra DVH-triggeren, teknisk",
            "sqlerrm" to "feilmeldingen fra DVH-triggeren, teknisk",
        ),
        sortering = "trans_tid, trans_id",
    )
    val AKTOER_AUD = InnsynTabell(
        "aktoer_aud",
        listOf(
            "id", "saksnummer", "rolle", "aktoer_id", "person_ident", "orgnr", "eu_eos_institusjon_id",
            "trygdemyndighet_land", "utenlandsk_person_id", "revtype", "revend_tstmp",
        ) + REGISTRERINGSINFO,
        utelatt = mapOf("rev" to REVISJONSNUMMER, "revend" to REVISJONSNUMMER),
    )
    val FULLMAKT_AUD = InnsynTabell(
        "fullmakt_aud",
        listOf("id", "aktoer_id", "type", "revtype", "revend_tstmp"),
        utelatt = mapOf("rev" to REVISJONSNUMMER, "revend" to REVISJONSNUMMER),
    )

    val alle: List<InnsynTabell> = listOf(
        FAGSAK, AKTOER, FULLMAKT, KONTAKTOPPLYSNING, SKJEMA_SAK_MAPPING, BEHANDLING, BEHANDLINGSAARSAK, BEHANDLINGSNOTAT,
        MOTTATTEOPPLYSNINGER, SAKSOPPLYSNING, SAKSOPPLYSNING_KILDE, BEHANDLINGSRESULTAT, VEDTAK_METADATA, LOVVALG_PERIODE,
        MEDLEMSKAPSPERIODE, ANMODNINGSPERIODE, ANMODNINGSPERIODE_SVAR, UTPEKINGSPERIODE, HELSEUTGIFT_DEKKES_PERIODE,
        TIDLIGERE_MEDLEMSPERIODE, VILKAARSRESULTAT, VILKAAR_BEGRUNNELSE, AVKLARTEFAKTA, AVKLARTEFAKTA_REGISTRERING,
        KONTROLLRESULTAT, BEHANDLINGSRES_BEGRUNNELSE, TRYGDEAVGIFTSPERIODE, TRYGDEAVGIFTSPERIODE_GRUNNLAG, INNTEKTSPERIODE,
        SKATTEFORHOLD_TIL_NORGE, AARSAVREGNING, UTKAST_BREV, OPPGAVE_TILBAKELEGGING, PROSESSINSTANS, FAGSAK_DVH,
        BEHANDLING_DVH, AKTOR_DVH, FEILLOGG_DVH, AKTOER_AUD, FULLMAKT_AUD,
    )

    private const val KODEVERK = "kodeverk, teknisk"
    private const val TEKSTBLOKK = "tekstblokker, teknisk"

    /** Tabeller som ikke er med i uttrekket, med begrunnelse. */
    val utelatteTabeller: Map<String, String> = mapOf(
        "behandlingsaarsak_type" to KODEVERK,
        "behandlingsmaate" to KODEVERK,
        "behandlingsresultat_type" to KODEVERK,
        "behandling_status" to KODEVERK,
        "behandling_tema" to KODEVERK,
        "behandling_type" to KODEVERK,
        "fagsak_status" to KODEVERK,
        "fagsak_tema" to KODEVERK,
        "fagsak_type" to KODEVERK,
        "mottatteopplysninger_type" to KODEVERK,
        "prosess_steg" to KODEVERK,
        "prosess_type" to KODEVERK,
        "rolle_type" to KODEVERK,
        "saksopplysning_kildesystem" to KODEVERK,
        "saksopplysning_type" to KODEVERK,
        "vedtak_type" to KODEVERK,
        "tekstblokk" to TEKSTBLOKK,
        "tekstblokk_aud" to TEKSTBLOKK,
        "tekstblokk_behandlingstema" to TEKSTBLOKK,
        "tekstblokk_behandlingstema_aud" to TEKSTBLOKK,
        "tekstblokk_sakstema" to TEKSTBLOKK,
        "tekstblokk_sakstema_aud" to TEKSTBLOKK,
        "tekstblokk_sakstype" to TEKSTBLOKK,
        "tekstblokk_sakstype_aud" to TEKSTBLOKK,
        "tekstblokk_tag" to TEKSTBLOKK,
        "tekstblokk_tag_aud" to TEKSTBLOKK,
        "preferanse" to "kodeverk for utenlandske myndigheters preferanser, ingen personopplysninger",
        "utenlandsk_myndighet" to "oppslagsdata om utenlandske myndigheter, ingen personopplysninger",
        "utenlandsk_myndighet_pref" to "oppslagsdata om utenlandske myndigheter, ingen personopplysninger",
        "prosessinstans_hendelser" to "saksflytens steg og feilmeldinger, teknisk",
        "shedlock" to "låser, teknisk",
        "revinfo" to "revisjonstidspunktet står i radene fra aktoer_aud og fullmakt_aud",
        "flyway_schema_history" to "databasemigreringer, teknisk",
    )
}
