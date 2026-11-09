// Fordeler IT-klassene i integrasjonstest på shards etter målt tid, for plan-jobben i
// pull-request.yml. Fordelingen er LPT, som shard-plan.mjs i melosys-e2e-tests: lengste
// klasse først, til shardet med minst estimert tid.
//
// Bruk: node it-shard-plan.mjs <kildemappe> <tider: mappe, fil eller -> <antall shards>
// Planen skrives som JSON på stdout: { shards: [{ shard, klasser, sekunder, itTest }], ... }
//
// itTest er verdien shardet gir -Dit.test. Siste shard kjører failsafes navnemønster minus
// klassene i de andre shardene, så en IT-klasse klassesøket i kildekoden ikke fant, kjører der.
// Med -Dit.test gjelder ikke failsafes standard-eksklusjon av nøstede klasser (**/*$*), så en
// nøstet klasse med IT-navn kjører også der.
//
// Tidene er it-timings.json fra samlejobben i tidligere kjøringer, én fil per kjøring i mappa.
// En klasse får medianen av sine tider: den første klassen i hver JVM bærer oppstarten av den
// første Spring-konteksten, og hvilken klasse det blir, varierer mellom kjøringer. En klasse uten
// tid, eller med negativ tid, får medianen av de kjente.

import { appendFileSync, readdirSync, readFileSync, realpathSync, statSync } from 'node:fs';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { finnItKlasser } from './it-rapport.mjs';

const STANDARD_SEKUNDER = 30;

function median(verdier) {
  if (verdier.length === 0) return STANDARD_SEKUNDER;
  const sortert = [...verdier].sort((a, b) => a - b);
  const midt = Math.floor(sortert.length / 2);
  return sortert.length % 2 ? sortert[midt] : (sortert[midt - 1] + sortert[midt]) / 2;
}

const erGyldigTid = (sekunder) => Number.isFinite(sekunder) && sekunder >= 0;

export function medianPerKlasse(kjøringer) {
  const perKlasse = new Map();
  for (const tider of kjøringer) {
    for (const [klasse, sekunder] of Object.entries(tider)) {
      if (erGyldigTid(sekunder)) perKlasse.set(klasse, [...(perKlasse.get(klasse) ?? []), sekunder]);
    }
  }
  return Object.fromEntries([...perKlasse].map(([klasse, sekunder]) => [klasse, median(sekunder)]));
}

const etterNavn = (a, b) => (a < b ? -1 : a > b ? 1 : 0);

// Failsafes standardutvalg. Et filter med bare eksklusjoner tar med alle testklasser, også *Test.
const FAILSAFE_UTVALG = ['**/IT*', '**/*IT', '**/*ITCase'];

// `!X$*` utelater nøstede klasser med IT-navn (X$NoeIT), som inkluderingene ellers tar med, og
// som da ville kjørt både her og i shardet til X.
export function itTest(shards, shard) {
  if (shard.shard !== shards.length) return shard.klasser.join(',');
  const andre = shards.filter((s) => s !== shard).flatMap((s) => s.klasser);
  return [...FAILSAFE_UTVALG, ...andre.flatMap((klasse) => [`!${klasse}`, `!${klasse}$*`])].join(',');
}

// Samme inndata gir samme plan: like lange klasser sorteres på navn.
export function planlegg(klasser, tider, ønsketAntall) {
  const erMålt = (klasse) => erGyldigTid(tider[klasse]);
  const kjente = klasser.filter(erMålt);
  const reserve = median(kjente.map((klasse) => tider[klasse]));
  const antall = Math.max(1, Math.min(Math.floor(Number(ønsketAntall)) || 1, klasser.length));
  const shards = Array.from({ length: antall }, (_, i) => ({ shard: i + 1, klasser: [], sekunder: 0 }));

  const ordnet = klasser
    .map((klasse) => ({ klasse, sekunder: erMålt(klasse) ? tider[klasse] : reserve }))
    .sort((a, b) => b.sekunder - a.sekunder || etterNavn(a.klasse, b.klasse));
  for (const { klasse, sekunder } of ordnet) {
    // Ved lik tid vinner shardet med færrest klasser, så ingen shard står tomt når klasser har tid 0.
    const mål = shards.reduce((min, s) =>
      s.sekunder < min.sekunder || (s.sekunder === min.sekunder && s.klasser.length < min.klasser.length) ? s : min,
    );
    mål.klasser.push(klasse);
    mål.sekunder += sekunder;
  }

  const ferdige = shards.map((s) => ({ ...s, klasser: s.klasser.sort(etterNavn), sekunder: Math.round(s.sekunder) }));
  return {
    klasser: klasser.length,
    kjente: kjente.length,
    shards: ferdige.map((s) => ({ ...s, itTest: itTest(ferdige, s) })),
  };
}

// Ugyldige tider stopper ikke CI: plan-jobben feiler da i hver kjøring, også i merge queue,
// og ingen ny grønn kjøring kan erstatte artefaktet.
function lesTidsfil(tidsfil) {
  try {
    const tider = JSON.parse(readFileSync(tidsfil, 'utf8'));
    if (tider && typeof tider === 'object' && !Array.isArray(tider)) return tider;
  } catch {
    // Faller gjennom til advarselen under.
  }
  console.error(`::warning::Kunne ikke lese tidene i ${tidsfil}; filen hoppes over.`);
  return null;
}

function lesTider(kilde) {
  const filer = kilde === '-'
    ? []
    : statSync(kilde, { throwIfNoEntry: false })?.isDirectory()
      ? readdirSync(kilde).filter((navn) => navn.endsWith('.json')).sort().map((navn) => join(kilde, navn))
      : [kilde];
  const kjøringer = filer.map(lesTidsfil).filter(Boolean);
  if (kjøringer.length === 0) {
    console.error('::warning::Fant ingen tider fra en tidligere kjøring; alle klasser får samme estimat.');
  }
  return medianPerKlasse(kjøringer);
}

function oppsummering(plan) {
  return [
    '## Fordeling av IT-klasser',
    '',
    `${plan.klasser} klasser, ${plan.kjente} med målt tid. Estimert testtid per shard:`,
    '',
    '| Shard | Klasser | Sekunder |',
    '|---|---|---|',
    ...plan.shards.map((s) => `| ${s.shard} | ${s.klasser.length} | ${s.sekunder} |`),
    '',
  ].join('\n');
}

function main([kildemappe, tidsfil, antall]) {
  if (!kildemappe || !tidsfil || !antall) {
    console.error('Bruk: node it-shard-plan.mjs <kildemappe> <tider: mappe, fil eller -> <antall shards>');
    return 2;
  }
  const klasser = finnItKlasser(kildemappe);
  if (klasser.length === 0) {
    console.error(`::error::Fant ingen IT-klasser i ${kildemappe}.`);
    return 1;
  }
  const tider = lesTider(tidsfil);
  const plan = planlegg(klasser, tider, antall);
  if (process.env.GITHUB_STEP_SUMMARY) appendFileSync(process.env.GITHUB_STEP_SUMMARY, oppsummering(plan));
  console.log(JSON.stringify(plan));
  return 0;
}

// Node gir import.meta.url med symlenker løst opp, så argv[1] må løses opp før sammenligningen.
if (process.argv[1] && import.meta.url === pathToFileURL(realpathSync(process.argv[1])).href) {
  process.exitCode = main(process.argv.slice(2));
}
