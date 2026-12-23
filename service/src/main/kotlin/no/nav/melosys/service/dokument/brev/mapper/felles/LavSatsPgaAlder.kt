package no.nav.melosys.service.dokument.brev.mapper.felles

import java.time.LocalDate

/** Alderen regnes per kalenderår: lav sats til og med året bruker fyller 16, og fra og med året bruker fyller 69. */
internal fun harLavSatsPgaAlderIPerioden(fødselsdato: LocalDate, fom: LocalDate, tom: LocalDate?): Boolean =
    listOfNotNull(fom, tom).any { it.year - fødselsdato.year !in 17..68 }
