package no.nav.melosys.service.behandling

import io.getunleash.Unleash
import no.nav.melosys.domain.*
import no.nav.melosys.domain.avgift.AvgiftspliktigPeriode
import no.nav.melosys.domain.avgift.Inntektsperiode
import no.nav.melosys.domain.avgift.SkatteforholdTilNorge
import no.nav.melosys.domain.avgift.Trygdeavgiftsperiode
import no.nav.melosys.domain.avgift.TrygdeavgiftsperiodeGrunnlag
import no.nav.melosys.domain.avklartefakta.Avklartefakta
import no.nav.melosys.domain.avklartefakta.AvklartefaktaRegistrering
import no.nav.melosys.domain.helseutgiftdekkesperiode.HelseutgiftDekkesPeriode
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingsresultattyper
import no.nav.melosys.domain.kodeverk.behandlinger.Behandlingstyper
import no.nav.melosys.exception.TekniskException
import no.nav.melosys.featuretoggle.ToggleName
import org.apache.commons.beanutils.BeanUtils
import org.hibernate.Hibernate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.lang.reflect.InvocationTargetException
import java.time.LocalDate

@Service
class ReplikerBehandlingsresultatService(
    val behandlingsresultatService: BehandlingsresultatService,
    private val unleash: Unleash
) {

    @Transactional(rollbackFor = [Exception::class])
    fun replikerBehandlingsresultat(tidligsteInaktiveBehandling: Behandling, behandlingReplika: Behandling) {
        val behandlingsresultatOriginal = hentUnproxiet(tidligsteInaktiveBehandling.id)

        val behandlingsresultatReplika = BeanUtils.cloneBean(behandlingsresultatOriginal) as Behandlingsresultat

        behandlingsresultatReplika.behandling = behandlingReplika
        behandlingsresultatReplika.id = null
        behandlingsresultatReplika.vedtakMetadata = null
        behandlingsresultatReplika.utfallRegistreringUnntak = null
        behandlingsresultatReplika.utfallUtpeking = null
        behandlingsresultatReplika.behandlingsmåte = Behandlingsmaate.MANUELT
        behandlingsresultatReplika.type = Behandlingsresultattyper.IKKE_FASTSATT
        behandlingsresultatReplika.medlemskapsperioder = HashSet()
        behandlingsresultatReplika.lovvalgsperioder = HashSet()
        behandlingsresultatReplika.helseutgiftDekkesPerioder = mutableListOf()

        replikerAvklartefakta(behandlingsresultatOriginal, behandlingsresultatReplika)
        replikerLovvalgsperioder(behandlingsresultatOriginal, behandlingsresultatReplika, behandlingReplika.type)
        replikerVilkaarsresultat(behandlingsresultatOriginal, behandlingsresultatReplika)
        replikerAnmodningsperioder(behandlingsresultatOriginal, behandlingsresultatReplika)
        replikerBehandlingsresultatBegrunnelser(behandlingsresultatOriginal, behandlingsresultatReplika)
        replikerKontrollResultater(behandlingsresultatOriginal, behandlingsresultatReplika)
        replikerUtpekingsperioder(behandlingsresultatOriginal, behandlingsresultatReplika)

        if (behandlingReplika.erEøsPensjonist()) {
            replikerHelseutgiftDekkesPerioder(behandlingsresultatOriginal, behandlingsresultatReplika)
            replikerTrygdeavgiftForPensjonist(behandlingsresultatOriginal, behandlingsresultatReplika)
            behandlingsresultatReplika.helseutgiftDekkesPerioder.forEach { it.id = null }
        } else if (behandlingReplika.fagsak.erLovvalg() && behandlingsresultatOriginal.trygdeavgiftsperioder.isNotEmpty()) {
            replikerTrygdeavgift(behandlingsresultatOriginal, behandlingsresultatReplika)
            behandlingsresultatReplika.lovvalgsperioder.onEach { it.id = null }
        } else {
            replikerMedlemAvFolketrygden(behandlingsresultatOriginal, behandlingsresultatReplika, behandlingReplika.type)
        }

        behandlingsresultatService.lagre(behandlingsresultatReplika)
    }

    /**
     * Bygger opp igjen innholdet som [BehandlingsresultatService.tømBehandlingsresultat] nettopp fjernet,
     * ved å replikere på nytt fra behandlingens opprinneligBehandling.
     *
     * I motsetning til [replikerBehandlingsresultat] lages det ingen ny rad: behandlingsresultatet deler
     * primærnøkkel med behandlingen (@MapsId), så raden gjenbrukes og kun barne-samlingene byttes ut.
     *
     * Må kalles rett etter tømBehandlingsresultat, i samme transaksjon.
     *
     * Støtter ikke EØS-pensjonist. tømBehandlingsresultat gjør to bevisste unntak for den gruppen —
     * den beholder avklartefakta og helseutgiftperioder — mens gjenopprettingen her erstatter begge.
     * Se guarden først i metoden.
     */
    @Transactional(rollbackFor = [Exception::class])
    fun gjenopprettBehandlingsresultatTilUtgangspunkt(behandlingID: Long) {
        val behandlingsresultat = behandlingsresultatService.hentBehandlingsresultat(behandlingID)
        val behandling = behandlingsresultat.hentBehandling()

        if (behandling.erEøsPensjonist()) {
            throw TekniskException(
                "Gjenoppretting av behandlingsresultat er ikke implementert for EØS-pensjonist " +
                    "(behandling $behandlingID). tømBehandlingsresultat beholder avklartefakta og " +
                    "helseutgiftperioder for denne gruppen, mens gjenopprettingen erstatter dem."
            )
        }

        val opprinneligBehandling = behandling.opprinneligBehandling
            ?: throw TekniskException(
                "Kan ikke gjenopprette behandlingsresultat for behandling $behandlingID: opprinneligBehandling mangler"
            )

        val behandlingsresultatOriginal = hentUnproxiet(opprinneligBehandling.id)

        // Bygges på et frittstående objekt fordi repliker*-metodene bytter ut selve collection-instansene,
        // noe som ville brutt orphanRemoval på den managed entiteten.
        val behandlingsresultatReplika = Behandlingsresultat().apply { this.behandling = behandling }

        try {
            replikerAvklartefakta(behandlingsresultatOriginal, behandlingsresultatReplika)
            replikerVilkaarsresultat(behandlingsresultatOriginal, behandlingsresultatReplika)

            when {
                // Aldri nådd, jf. guarden først i metoden. Beholdt som utgangspunkt for den dagen
                // MANGLENDE_INNBETALING_TRYGDEAVGIFT åpnes for EØS-pensjonist.
                behandling.erEøsPensjonist() -> {
                    replikerHelseutgiftDekkesPerioder(behandlingsresultatOriginal, behandlingsresultatReplika)
                    replikerTrygdeavgiftForPensjonist(behandlingsresultatOriginal, behandlingsresultatReplika)
                    behandlingsresultatReplika.helseutgiftDekkesPerioder.forEach { it.id = null }
                }

                behandling.fagsak.erLovvalg() && behandlingsresultatOriginal.trygdeavgiftsperioder.isNotEmpty() -> {
                    replikerLovvalgsperioder(behandlingsresultatOriginal, behandlingsresultatReplika, behandling.type)
                    replikerTrygdeavgift(behandlingsresultatOriginal, behandlingsresultatReplika)
                    behandlingsresultatReplika.lovvalgsperioder.onEach { it.id = null }
                }

                else -> {
                    replikerLovvalgsperioder(behandlingsresultatOriginal, behandlingsresultatReplika, behandling.type)
                    replikerMedlemAvFolketrygden(behandlingsresultatOriginal, behandlingsresultatReplika, behandling.type)
                }
            }
        } catch (e: ReflectiveOperationException) {
            throw TekniskException(
                "Klarte ikke gjenopprette behandlingsresultat for behandling $behandlingID " +
                    "fra opprinnelig behandling ${opprinneligBehandling.id}",
                e
            )
        }

        // Slettingene fra tømBehandlingsresultat må nå databasen før de nye radene settes inn, ellers
        // kolliderer replikerte avklartefakta med de gamle på unique(beh_resultat_id, referanse, subjekt).
        behandlingsresultatService.lagreOgFlush(behandlingsresultat)

        behandlingsresultat.overtaInnholdFra(behandlingsresultatReplika)

        behandlingsresultatService.lagre(behandlingsresultat)
    }

    /**
     * Tømmer behandlingsresultatet, og gjenoppretter det deretter fra opprinnelig behandling
     * dersom behandlingen er av type MANGLENDE_INNBETALING_TRYGDEAVGIFT.
     *
     * Tømmingen skal hindre at resultatet blir stående med utdaterte data fra en tidligere
     * tilstand (for eksempel medlemskapsperioder satt av et tidligere valg).
     */
    @Transactional(rollbackFor = [Exception::class])
    fun tilbakestillBehandlingsresultat(behandlingID: Long) {
        val behandlingsresultat = behandlingsresultatService.hentBehandlingsresultat(behandlingID)
        val behandling = behandlingsresultat.hentBehandling()

        behandlingsresultatService.tømBehandlingsresultat(behandlingID)

        if (behandling.erManglendeInnbetalingTrygdeavgift()) {
            gjenopprettBehandlingsresultatTilUtgangspunkt(behandlingID)
        }
    }

    /**
     * Flytter samlingene fra [replika] inn i dette behandlingsresultatet, og setter eierreferansen på
     * hvert element. Samlingsinstansene beholdes, jf. orphanRemoval.
     */
    private fun Behandlingsresultat.overtaInnholdFra(replika: Behandlingsresultat) {
        avklartefakta.erstattMed(replika.avklartefakta) { it.behandlingsresultat = this }
        vilkaarsresultater.erstattMed(replika.vilkaarsresultater) { it.behandlingsresultat = this }
        lovvalgsperioder.erstattMed(replika.lovvalgsperioder) { it.behandlingsresultat = this }
        medlemskapsperioder.erstattMed(replika.medlemskapsperioder) { it.behandlingsresultat = this }
        helseutgiftDekkesPerioder.erstattMed(replika.helseutgiftDekkesPerioder) { it.behandlingsresultat = this }
    }

    private fun hentUnproxiet(behandlingID: Long): Behandlingsresultat = Hibernate.unproxy(
        behandlingsresultatService.hentBehandlingsresultat(behandlingID),
        Behandlingsresultat::class.java
    )

    @Throws(
        InvocationTargetException::class,
        NoSuchMethodException::class,
        InstantiationException::class,
        IllegalAccessException::class
    )
    private fun replikerMedlemAvFolketrygden(
        behandlingsresultatOriginal: Behandlingsresultat,
        behandlingsresultatReplika: Behandlingsresultat,
        behandlingstype: Behandlingstyper
    ) {
        replikerMedlemskapsperioderBasertPåBehandlingstype(behandlingsresultatOriginal, behandlingsresultatReplika, behandlingstype)
        replikerTrygdeavgift(behandlingsresultatOriginal, behandlingsresultatReplika)

        behandlingsresultatReplika.medlemskapsperioder.onEach { it.id = null }
    }

    private fun replikerMedlemskapsperioderBasertPåBehandlingstype(
        behandlingsresultatOriginal: Behandlingsresultat,
        behandlingsresultatReplika: Behandlingsresultat,
        behandlingstype: Behandlingstyper
    ) {
        behandlingsresultatReplika.medlemskapsperioder = HashSet()

        val filtrertMedlemskapsperioderOriginal = if (behandlingstype == Behandlingstyper.MANGLENDE_INNBETALING_TRYGDEAVGIFT) {
            behandlingsresultatOriginal.medlemskapsperioder.filter { it.erInnvilget() || it.erOpphørt() }
        } else {
            behandlingsresultatOriginal.medlemskapsperioder.filter { it.erInnvilget() }
        }

        for (medlemskapsperiodeOriginal in filtrertMedlemskapsperioderOriginal) {
            val medlemskapsperiodeReplika = BeanUtils.cloneBean(medlemskapsperiodeOriginal) as Medlemskapsperiode
            medlemskapsperiodeReplika.behandlingsresultat = behandlingsresultatReplika
            behandlingsresultatReplika.medlemskapsperioder.add(medlemskapsperiodeReplika)
        }
    }

    private fun replikerTrygdeavgift(
        behandlingsresultatOriginal: Behandlingsresultat,
        behandlingsresultatReplika: Behandlingsresultat
    ) {
        val trygdeavgiftsperioderTilReplikering = filtrerTrygdeavgiftsperioder(behandlingsresultatOriginal.trygdeavgiftsperioder)

        // Bruker nye metoder som kloner og justerer datoer
        val inntektsperioderReplika = cloneOgJusterInntektsperioder(trygdeavgiftsperioderTilReplikering)
        val skatteforholdTilNorgeReplika = cloneOgJusterSkatteforhold(trygdeavgiftsperioderTilReplikering)

        behandlingsresultatReplika.finnAvgiftspliktigPerioder().forEach { avgiftspliktigperiodeReplika ->
            when (avgiftspliktigperiodeReplika) {
                is Medlemskapsperiode -> avgiftspliktigperiodeReplika.trygdeavgiftsperioder = HashSet()
                is Lovvalgsperiode -> avgiftspliktigperiodeReplika.trygdeavgiftsperioder = HashSet()
            }
        }

        val inntektMap = inntektsperioderReplika.associateBy { it.id }
        val skatteforholdMap = skatteforholdTilNorgeReplika.associateBy { it.id }
        val avgiftspliktigePerioderReplika = behandlingsresultatReplika.finnAvgiftspliktigPerioder()

        trygdeavgiftsperioderTilReplikering.forEach { trygdeavgiftsperiodeOriginal ->
            val originalGrunnlagId = trygdeavgiftsperiodeOriginal.hentGrunnlagAvgiftsperiode().hentId()
            val grunnlag = avgiftspliktigePerioderReplika
                .find { it.hentId() == originalGrunnlagId }
                ?: error("Grunnlagsperiode med id $originalGrunnlagId ikke funnet")

            delPåÅrForReplikering(trygdeavgiftsperiodeOriginal).forEach { årsperiode ->
                val trygdeavgiftsperiodeReplika = trygdeavgiftsperiodeOriginal.copyEntity(
                    id = null,
                    periodeFra = årsperiode.start,
                    periodeTil = årsperiode.endInclusive,
                    grunnlagInntekstperiode = inntektMap[trygdeavgiftsperiodeOriginal.grunnlagInntekstperiode?.id],
                    grunnlagSkatteforholdTilNorge = skatteforholdMap[trygdeavgiftsperiodeOriginal.grunnlagSkatteforholdTilNorge?.id]
                        ?: throw IllegalStateException("SkatteforholdTilNorge ikke funnet"),
                    grunnlagMedlemskapsperiode = null,
                    grunnlagLovvalgsPeriode = null,
                    grunnlagHelseutgiftDekkesPeriode = null
                )

                trygdeavgiftsperiodeReplika.addGrunnlag(grunnlag)
                grunnlag.addTrygdeavgiftsperiode(trygdeavgiftsperiodeReplika)

                deepCopyGrunnlagListe(
                    trygdeavgiftsperiodeOriginal, trygdeavgiftsperiodeReplika,
                    inntektMap, skatteforholdMap,
                    avgiftspliktigePerioderReplika
                )
            }
        }

        behandlingsresultatReplika.trygdeavgiftsperioder.forEach { trygdeavgiftsperiodeReplika ->
            trygdeavgiftsperiodeReplika.id = null
            trygdeavgiftsperiodeReplika.grunnlagInntekstperiode?.id = null
            trygdeavgiftsperiodeReplika.grunnlagSkatteforholdTilNorge?.id = null
            trygdeavgiftsperiodeReplika.grunnlagMedlemskapsperiode?.id = null
            trygdeavgiftsperiodeReplika.grunnlagListe.forEach {
                it.id = null
                it.inntektsperiode.id = null
                it.skatteforhold.id = null
            }
        }
    }

    private fun replikerTrygdeavgiftForPensjonist(
        behandlingsresultatOriginal: Behandlingsresultat,
        behandlingsresultatReplika: Behandlingsresultat
    ) {
        // Samle alle trygdeavgiftsperioder fra alle originale helseutgift-perioder
        val alleTrygdeavgiftsperioderOriginal = behandlingsresultatOriginal.helseutgiftDekkesPerioder
            .flatMap { it.trygdeavgiftsperioder }

        val trygdeavgiftsperioderTilReplikering = filtrerTrygdeavgiftsperioder(alleTrygdeavgiftsperioderOriginal)

        // Bruker nye metoder som kloner og justerer datoer
        val inntektsperioderReplika = cloneOgJusterInntektsperioder(trygdeavgiftsperioderTilReplikering)
        val skatteforholdTilNorgeReplika = cloneOgJusterSkatteforhold(trygdeavgiftsperioderTilReplikering)

        behandlingsresultatReplika.medlemskapsperioder = HashSet()
        behandlingsresultatReplika.helseutgiftDekkesPerioder.forEach { it.trygdeavgiftsperioder = HashSet() }

        // Bygg mapping fra original helseutgift-periode ID til replica helseutgift-periode
        val origTilReplikaHelseutgiftMap = behandlingsresultatOriginal.helseutgiftDekkesPerioder
            .associate { origPeriode ->
                origPeriode.id to behandlingsresultatReplika.helseutgiftDekkesPerioder
                    .find { it.fomDato == origPeriode.fomDato && it.tomDato == origPeriode.tomDato && it.bostedLandkode == origPeriode.bostedLandkode }
            }

        val inntektMap = inntektsperioderReplika.associateBy { it.id }
        val skatteforholdMap = skatteforholdTilNorgeReplika.associateBy { it.id }

        trygdeavgiftsperioderTilReplikering.forEach { trygdeavgiftsperiodeOriginal ->
            val origHelseutgiftPeriodeId = trygdeavgiftsperiodeOriginal.grunnlagHelseutgiftDekkesPeriode?.id
            val replikaHelseutgiftPeriode = origTilReplikaHelseutgiftMap[origHelseutgiftPeriodeId]
                ?: throw IllegalStateException("Helseutgift dekkes periode ikke funnet for original id $origHelseutgiftPeriodeId")

            delPåÅrForReplikering(trygdeavgiftsperiodeOriginal).forEach { årsperiode ->
                val trygdeavgiftsperiodeReplika = trygdeavgiftsperiodeOriginal.copyEntity(
                    id = null,
                    periodeFra = årsperiode.start,
                    periodeTil = årsperiode.endInclusive,
                    grunnlagHelseutgiftDekkesPeriode = replikaHelseutgiftPeriode,
                    grunnlagInntekstperiode = inntektMap[trygdeavgiftsperiodeOriginal.grunnlagInntekstperiode?.id],
                    grunnlagSkatteforholdTilNorge = skatteforholdMap[trygdeavgiftsperiodeOriginal.grunnlagSkatteforholdTilNorge?.id]
                        ?: throw IllegalStateException("SkatteforholdTilNorge ikke funnet"),
                )

                replikaHelseutgiftPeriode.trygdeavgiftsperioder.add(trygdeavgiftsperiodeReplika)

                deepCopyGrunnlagListe(
                    trygdeavgiftsperiodeOriginal, trygdeavgiftsperiodeReplika,
                    inntektMap, skatteforholdMap,
                    helseutgiftDekkesPeriodeReplika = replikaHelseutgiftPeriode
                )
            }
        }

        behandlingsresultatReplika.helseutgiftDekkesPerioder.flatMap { it.trygdeavgiftsperioder }.forEach { trygdeavgiftsperiodeReplika ->
            trygdeavgiftsperiodeReplika.id = null
            trygdeavgiftsperiodeReplika.grunnlagHelseutgiftDekkesPeriode?.id = null
            trygdeavgiftsperiodeReplika.grunnlagInntekstperiode?.id = null
            trygdeavgiftsperiodeReplika.grunnlagSkatteforholdTilNorge?.id = null
            trygdeavgiftsperiodeReplika.grunnlagListe.forEach {
                it.id = null
                it.inntektsperiode.id = null
                it.skatteforhold.id = null
            }
        }
    }

    /**
     * Sjekker om ny årfiltrerings-logikk skal brukes
     */
    private fun skalBrukeNyÅrfiltrering(): Boolean {
        return unleash.isEnabled(ToggleName.MELOSYS_FAKTURERINGSKOMPONENTEN_IKKE_TIDLIGERE_PERIODER)
    }

    private fun deepCopyGrunnlagListe(
        original: Trygdeavgiftsperiode,
        replika: Trygdeavgiftsperiode,
        inntektMap: Map<Long?, Inntektsperiode>,
        skatteforholdMap: Map<Long?, SkatteforholdTilNorge>,
        avgiftspliktigePerioder: Collection<AvgiftspliktigPeriode> = emptyList(),
        helseutgiftDekkesPeriodeReplika: HelseutgiftDekkesPeriode? = null,
    ) {

        original.grunnlagListe.forEach { orig ->
            val grunnlagReplika = TrygdeavgiftsperiodeGrunnlag(
                trygdeavgiftsperiode = replika,
                medlemskapsperiode = orig.medlemskapsperiode?.let { mp ->
                    avgiftspliktigePerioder.find { it.hentId() == mp.hentId() } as? Medlemskapsperiode
                },
                lovvalgsperiode = orig.lovvalgsperiode?.let { lp ->
                    avgiftspliktigePerioder.find { it.hentId() == lp.hentId() } as? Lovvalgsperiode
                },
                helseutgiftDekkesPeriode = helseutgiftDekkesPeriodeReplika ?: orig.helseutgiftDekkesPeriode,
                inntektsperiode = inntektMap[orig.inntektsperiode.id]
                    ?: error("Inntektsperiode ${orig.inntektsperiode.id} mangler i replika-map — ville koblet replika til original entitet"),
                skatteforhold = skatteforholdMap[orig.skatteforhold.id]
                    ?: error("Skatteforhold ${orig.skatteforhold.id} mangler i replika-map — ville koblet replika til original entitet"),
            )
            replika.leggTilGrunnlag(grunnlagReplika)
        }
    }

    /**
     * Når årfiltrering-togglen er på, replikeres ikke trygdeavgiftsperioder som slutter før inneværende år.
     */
    internal fun filtrerTrygdeavgiftsperioder(trygdeavgiftsperioder: Collection<Trygdeavgiftsperiode>): List<Trygdeavgiftsperiode> {
        return if (skalBrukeNyÅrfiltrering()) {
            val inneværendeÅr = LocalDate.now().year

            trygdeavgiftsperioder.filter { trygdeavgiftsperiode ->
                // Kun perioder som overlapper med inneværende år og fremover
                trygdeavgiftsperiode.periodeTil.year >= inneværendeÅr
            }

        } else {
            trygdeavgiftsperioder.toList()
        }
    }

    /**
     * Trygdeavgiftsperioder vedtatt før årsdelingen kan gå over et årsskifte. Når årfiltrering-togglen er på,
     * deles de per kalenderår og år før inneværende år replikeres ikke, siden de gjøres opp i årsavregningen.
     */
    private fun delPåÅrForReplikering(trygdeavgiftsperiode: Trygdeavgiftsperiode): List<ClosedRange<LocalDate>> {
        val fom = trygdeavgiftsperiode.periodeFra
        val tom = trygdeavgiftsperiode.periodeTil
        if (!skalBrukeNyÅrfiltrering()) return listOf(fom..tom)

        val førsteÅr = maxOf(fom.year, LocalDate.now().year)
        return (førsteÅr..tom.year).map { år ->
            val førsteDagIÅret = LocalDate.of(år, 1, 1)
            val sisteDagIÅret = LocalDate.of(år, 12, 31)
            // Den delen av perioden som faller innenfor dette kalenderåret
            maxOf(fom, førsteDagIÅret)..minOf(tom, sisteDagIÅret)
        }
    }

    /**
     * Clone og justerer inntektsperioder basert på filtrerte trygdeavgiftsperioder
     * Hvis toggle er på, avkorter periodene til å starte tidligst 1. januar inneværende år
     */
    private fun cloneOgJusterInntektsperioder(
        trygdeavgiftsperioderTilReplikering: List<Trygdeavgiftsperiode>
    ): List<Inntektsperiode> {
        val legacyInntekter = trygdeavgiftsperioderTilReplikering.mapNotNull { it.grunnlagInntekstperiode }
        val grunnlagInntekter = trygdeavgiftsperioderTilReplikering.flatMap { it.grunnlagListe }.map { it.inntektsperiode }
        val inntektsperioderTilReplikering = (legacyInntekter + grunnlagInntekter).distinctBy { it.id }

        return if (skalBrukeNyÅrfiltrering()) {
            val førsteJanuar = LocalDate.now().withDayOfYear(1)

            inntektsperioderTilReplikering.map { inntektsperiode ->
                val clone = BeanUtils.cloneBean(inntektsperiode) as Inntektsperiode
                // Avkort periode hvis den starter før 1. januar inneværende år
                if (clone.fomDato.isBefore(førsteJanuar)) {
                    clone.fomDato = førsteJanuar
                }
                clone
            }
        } else {
            inntektsperioderTilReplikering.map {
                BeanUtils.cloneBean(it) as Inntektsperiode
            }
        }
    }

    /**
     * Kloner og justerer skatteforhold basert på filtrerte trygdeavgiftsperioder
     * Hvis toggle er på, avkorter periodene til å starte tidligst 1. januar inneværende år
     */
    private fun cloneOgJusterSkatteforhold(
        trygdeavgiftsperioderTilReplikering: List<Trygdeavgiftsperiode>
    ): List<SkatteforholdTilNorge> {
        val legacySkatteforhold = trygdeavgiftsperioderTilReplikering.mapNotNull { it.grunnlagSkatteforholdTilNorge }
        val grunnlagSkatteforhold = trygdeavgiftsperioderTilReplikering.flatMap { it.grunnlagListe }.map { it.skatteforhold }
        val skatteforholdTilReplikering = (legacySkatteforhold + grunnlagSkatteforhold).distinctBy { it.id }

        return if (skalBrukeNyÅrfiltrering()) {
            val førsteJanuar = LocalDate.now().withDayOfYear(1)

            skatteforholdTilReplikering.map { skatteforhold ->
                val clone = BeanUtils.cloneBean(skatteforhold) as SkatteforholdTilNorge
                // Avkort periode hvis den starter før 1. januar inneværende år
                if (clone.fomDato.isBefore(førsteJanuar)) {
                    clone.fomDato = førsteJanuar
                }
                clone
            }
        } else {
            skatteforholdTilReplikering.map {
                BeanUtils.cloneBean(it) as SkatteforholdTilNorge
            }
        }
    }
}

/**
 * Bytter ut innholdet i en managed JPA-samling uten å bytte ut selve samlingsinstansen (som ville brutt
 * orphanRemoval). [settEier] settes før elementene legges inn, siden eier inngår i entitetenes hashCode.
 */
private fun <T> MutableCollection<T>.erstattMed(nyeElementer: Collection<T>, settEier: (T) -> Unit) {
    val elementer = nyeElementer.toList().onEach(settEier)
    clear()
    addAll(elementer)
}

private fun replikerUtpekingsperioder(
    behandlingsresultatOrig: Behandlingsresultat,
    behandlingsresultatsReplika: Behandlingsresultat
) {
    behandlingsresultatsReplika.utpekingsperioder = HashSet()
    for (utpekingsperiodeOriginal in behandlingsresultatOrig.utpekingsperioder) {
        val utpekingsperiodeReplika = BeanUtils.cloneBean(utpekingsperiodeOriginal) as Utpekingsperiode
        utpekingsperiodeReplika.behandlingsresultat = behandlingsresultatsReplika
        utpekingsperiodeReplika.id = null
        utpekingsperiodeReplika.medlPeriodeID = null
        utpekingsperiodeReplika.sendtUtland = null
        behandlingsresultatsReplika.utpekingsperioder.add(utpekingsperiodeReplika)
    }
}

private fun replikerAnmodningsperioder(
    behandlingsresultatOrig: Behandlingsresultat,
    behandlingsresultatReplika: Behandlingsresultat
) {
    behandlingsresultatReplika.anmodningsperioder = HashSet()
    for (anmodningsperiodeOriginal in behandlingsresultatOrig.anmodningsperioder) {
        val anmodningsperiodeReplika = BeanUtils.cloneBean(anmodningsperiodeOriginal) as Anmodningsperiode
        anmodningsperiodeReplika.behandlingsresultat = behandlingsresultatReplika
        anmodningsperiodeReplika.id = null
        anmodningsperiodeReplika.medlPeriodeID = null
        anmodningsperiodeReplika.setSendtUtland(false)
        anmodningsperiodeReplika.anmodningsperiodeSvar = null
        // BeanUtils.cloneBean kopierer alt. Flagget beskriver anmodningen som faktisk ble sendt, ikke perioden,
        // og replikaen har ingen sendt anmodning ennå. Uten nullingen ville revurderingen blitt telt som en
        // ekstra sak i rammeavtale-uttrekket, siden replikaen får sin egen behandling_id og sitt eget vedtak.
        anmodningsperiodeReplika.erFjernarbeidTWFA = null
        // skalBeregneTrygdeavgift beholdes, slik at ny vurdering får samme valg om trygdeavgift som originalen.
        behandlingsresultatReplika.anmodningsperioder.add(anmodningsperiodeReplika)
    }
}

private fun replikerVilkaarsresultat(
    behandlingsresultatOrig: Behandlingsresultat,
    behandlingsresultatReplika: Behandlingsresultat
) {
    behandlingsresultatReplika.vilkaarsresultater = HashSet()
    for (vilkaarsresultatOriginal in behandlingsresultatOrig.vilkaarsresultater) {
        val vilkaarsresultatReplika = BeanUtils.cloneBean(vilkaarsresultatOriginal) as Vilkaarsresultat
        vilkaarsresultatReplika.behandlingsresultat = behandlingsresultatReplika
        vilkaarsresultatReplika.id = null
        vilkaarsresultatReplika.begrunnelser = HashSet()
        for (vilkaarBegrunnelseOriginal in vilkaarsresultatOriginal.begrunnelser) {
            val vilkaarBegrunnelsesReplika = BeanUtils.cloneBean(vilkaarBegrunnelseOriginal) as VilkaarBegrunnelse
            vilkaarBegrunnelsesReplika.vilkaarsresultat = vilkaarsresultatReplika
            vilkaarBegrunnelsesReplika.id = null
            vilkaarsresultatReplika.begrunnelser.add(vilkaarBegrunnelsesReplika)
        }
        behandlingsresultatReplika.vilkaarsresultater.add(vilkaarsresultatReplika)
    }
}

@Throws(
    IllegalAccessException::class,
    InstantiationException::class,
    InvocationTargetException::class,
    NoSuchMethodException::class
)
private fun replikerLovvalgsperioder(
    behandlingsresultatOrig: Behandlingsresultat,
    behandlingsresultatReplika: Behandlingsresultat,
    behandlingstype: Behandlingstyper
) {
    behandlingsresultatReplika.lovvalgsperioder = HashSet()
    // harTrygdeavgift er til for å sjekke om lovvalgsperiodene som blir replikert har trygdeavgiftsperioder,
    // og bruker det for å sette lovvalgsperiode id til null eller ikke. Hvis de har trygdeavgift kan vi ikke sette
    // null helt enda. Det gjøres etter at trygdeavgiftsperiodene er replikert.
    val harTrygdeavgift =
        behandlingsresultatOrig.trygdeavgiftsperioder.isNotEmpty() && behandlingsresultatOrig.trygdeavgiftsperioder.all { it.grunnlagLovvalgsPeriode != null }
    var filtrertLovvalgsperioderOriginal = behandlingsresultatOrig.lovvalgsperioder.toList()

    if (harTrygdeavgift) {
        filtrertLovvalgsperioderOriginal = if (behandlingstype == Behandlingstyper.MANGLENDE_INNBETALING_TRYGDEAVGIFT) {
            behandlingsresultatOrig.lovvalgsperioder.filter { it.erInnvilget() || it.erOpphørt() }
        } else {
            behandlingsresultatOrig.lovvalgsperioder.filter { it.erInnvilget() }
        }
    }

    for (lovvalgsperiodeOriginal in filtrertLovvalgsperioderOriginal) {
        val lovvalgsperiodeReplika = BeanUtils.cloneBean(lovvalgsperiodeOriginal) as Lovvalgsperiode
        lovvalgsperiodeReplika.behandlingsresultat = behandlingsresultatReplika
        lovvalgsperiodeReplika.trygdeavgiftsperioder = HashSet()
        if (!harTrygdeavgift) {
            lovvalgsperiodeReplika.id = null
        }
        behandlingsresultatReplika.lovvalgsperioder.add(lovvalgsperiodeReplika)
    }
}

private fun replikerHelseutgiftDekkesPerioder(
    behandlingsresultatOrig: Behandlingsresultat,
    behandlingsresultatReplika: Behandlingsresultat
) {
    behandlingsresultatReplika.clearHelseutgiftDekkesPerioder()

    for (orig in behandlingsresultatOrig.helseutgiftDekkesPerioder) {
        val helseutgiftDekkesPeriodeReplika = HelseutgiftDekkesPeriode(
            behandlingsresultat = behandlingsresultatReplika,
            fomDato = orig.fomDato,
            tomDato = orig.tomDato,
            bostedLandkode = orig.bostedLandkode
        ).apply {
            id = null
        }

        behandlingsresultatReplika.addHelseutgiftDekkesPeriode(helseutgiftDekkesPeriodeReplika)
    }
}

@Throws(
    IllegalAccessException::class,
    InstantiationException::class,
    InvocationTargetException::class,
    NoSuchMethodException::class
)
private fun replikerBehandlingsresultatBegrunnelser(
    behandlingsresultatOrig: Behandlingsresultat,
    behandlingsresultatReplika: Behandlingsresultat
) {
    behandlingsresultatReplika.behandlingsresultatBegrunnelser = HashSet()
    for (behandlingsresultatBegrunnelseOriginal in behandlingsresultatOrig.behandlingsresultatBegrunnelser) {
        val behandlingsresultatBegrunnelseReplika =
            BeanUtils.cloneBean(behandlingsresultatBegrunnelseOriginal) as BehandlingsresultatBegrunnelse
        behandlingsresultatBegrunnelseReplika.behandlingsresultat = behandlingsresultatReplika
        behandlingsresultatBegrunnelseReplika.id = null
        behandlingsresultatReplika.behandlingsresultatBegrunnelser.add(behandlingsresultatBegrunnelseReplika)
    }
}

@Throws(
    IllegalAccessException::class,
    InstantiationException::class,
    InvocationTargetException::class,
    NoSuchMethodException::class
)
private fun replikerAvklartefakta(
    behandlingsresultatOrig: Behandlingsresultat,
    behandlingsresultatReplika: Behandlingsresultat
) {
    behandlingsresultatReplika.avklartefakta = HashSet()
    for (avklartefaktaOriginal in behandlingsresultatOrig.avklartefakta) {
        val avklartefaktaReplika = BeanUtils.cloneBean(avklartefaktaOriginal) as Avklartefakta
        avklartefaktaReplika.behandlingsresultat = behandlingsresultatReplika
        avklartefaktaReplika.id = null
        avklartefaktaReplika.registreringer = HashSet()
        for (avklartefaktaRegistreringOriginal in avklartefaktaOriginal.registreringer) {
            val avklartefaktaRegistreringReplika =
                BeanUtils.cloneBean(avklartefaktaRegistreringOriginal) as AvklartefaktaRegistrering
            avklartefaktaRegistreringReplika.avklartefakta = avklartefaktaReplika
            avklartefaktaRegistreringReplika.id = null
            avklartefaktaReplika.registreringer.add(avklartefaktaRegistreringReplika)
        }
        behandlingsresultatReplika.avklartefakta.add(avklartefaktaReplika)
    }
}

private fun replikerKontrollResultater(
    behandlingsresultatOrig: Behandlingsresultat,
    behandlingsresultatReplika: Behandlingsresultat
) {
    behandlingsresultatReplika.kontrollresultater = HashSet()
    for (kontrollresultatOriginal in behandlingsresultatOrig.kontrollresultater) {
        val kontrollresultatReplika = BeanUtils.cloneBean(kontrollresultatOriginal) as Kontrollresultat
        kontrollresultatReplika.behandlingsresultat = behandlingsresultatReplika
        kontrollresultatReplika.id = null
        behandlingsresultatReplika.kontrollresultater.add(kontrollresultatReplika)
    }
}
