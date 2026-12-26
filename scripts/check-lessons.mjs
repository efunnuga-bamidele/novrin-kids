#!/usr/bin/env node
// Validates lesson files (docs/specs/STUDY_APP.md section 3). Usage:
//   node scripts/check-lessons.mjs            -> every file under curriculum/lessons/nerdc-2025
//   node scripts/check-lessons.mjs <file>...  -> only the given files
//   --root <dir>                              -> treat <dir> as the repository root (used by the tests)
// Exits 1 and prints every problem if any file is invalid; prints "ALL VALID (<n> topics)" otherwise.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

export const LESSONS_DIR = 'curriculum/lessons/nerdc-2025';
const FILE_RE = /^t([1-3])w([1-9]\d?)-([1-9]\d?)\.json$/; // no leading zeros: one name per topic
const LETTERS = ['A', 'B', 'C', 'D'];

export function listLessonFiles(root) {
  const walk = (dir) => {
    if (!fs.existsSync(dir)) return [];
    return fs.readdirSync(dir, { withFileTypes: true }).flatMap((e) => {
      const p = path.join(dir, e.name);
      return e.isDirectory() ? walk(p) : e.name.endsWith('.json') ? [p] : [];
    });
  };
  return walk(path.join(root, LESSONS_DIR)).sort();
}

const nonEmpty = (s) => typeof s === 'string' && s.trim().length > 0;
const isInt = (n) => Number.isInteger(n);
const norm = (s) => String(s).trim().replace(/\s+/g, ' ').toLowerCase();

function checkQuestion(qn, where, errs) {
  if (qn === null || typeof qn !== 'object') return errs.push(`${where}: not an object`);
  if (!['objective', 'theory'].includes(qn.kind)) errs.push(`${where}: kind must be objective or theory`);
  if (!nonEmpty(qn.body)) errs.push(`${where}: empty body`);
  if (qn.kind === 'objective') {
    if (!Array.isArray(qn.options) || qn.options.length !== 4) {
      errs.push(`${where}: objective question needs exactly 4 options`);
    } else {
      qn.options.forEach((o, i) => {
        if (typeof o !== 'string' || !o.startsWith(`${LETTERS[i]} `) || !o.slice(2).trim())
          errs.push(`${where}: option ${i + 1} must start with "${LETTERS[i]} " followed by text`);
      });
    }
    if (!LETTERS.includes(qn.answer)) errs.push(`${where}: answer must be one of A, B, C, D (got ${JSON.stringify(qn.answer)})`);
  } else if (qn.kind === 'theory' && !nonEmpty(qn.answer)) {
    errs.push(`${where}: theory question needs a model answer`);
  }
  if (!nonEmpty(qn.explanation)) errs.push(`${where}: missing explanation`);
  if (qn.difficulty !== undefined && !(isInt(qn.difficulty) && qn.difficulty >= 1 && qn.difficulty <= 3))
    errs.push(`${where}: difficulty must be 1, 2 or 3`);
}

// Returns the list of problems with one lesson file (empty when valid).
export function checkLessonFile(file, root) {
  const errs = [];
  const rel = path.relative(path.join(root, LESSONS_DIR), file).split(path.sep);
  const m = rel.length === 3 ? FILE_RE.exec(rel[2]) : null;
  if (!m || rel[0].startsWith('..')) {
    return [`path must be ${LESSONS_DIR}/<class>/<CODE>/t<term>w<week>-<ord>.json`];
  }
  const [dirClass, dirCode] = [rel[0], rel[1]];
  const [fTerm, fWeek, fOrd] = [Number(m[1]), Number(m[2]), Number(m[3])];

  let d;
  try {
    d = JSON.parse(fs.readFileSync(file, 'utf8'));
  } catch (e) {
    return [`not valid JSON: ${e.message}`];
  }
  if (d === null || typeof d !== 'object' || Array.isArray(d)) return ['top level must be an object'];

  if (d.curriculum !== 'NERDC-2025') errs.push('curriculum must be "NERDC-2025"');
  if (d.class_level !== dirClass.toUpperCase()) errs.push(`class_level ${d.class_level} does not match folder ${dirClass}`);
  if (d.subject_code !== dirCode) errs.push(`subject_code ${d.subject_code} does not match folder ${dirCode}`);
  if (d.term !== fTerm) errs.push(`term ${d.term} does not match file name (t${fTerm})`);
  if (d.week !== fWeek) errs.push(`week ${d.week} does not match file name (w${fWeek})`);
  if (d.ord !== fOrd) errs.push(`ord ${d.ord} does not match file name (-${fOrd})`);
  if (!nonEmpty(d.topic_title)) errs.push('missing topic_title');

  // The topic must exist in the topic list, with the same title, at that term/week/ord.
  const listFile = path.join(root, 'curriculum/nerdc-2025', dirClass, `${dirCode}.json`);
  if (!fs.existsSync(listFile)) {
    errs.push(`no topic list at ${path.relative(root, listFile)}`);
  } else {
    let list = null;
    try {
      list = JSON.parse(fs.readFileSync(listFile, 'utf8'));
    } catch (e) {
      errs.push(`topic list ${path.relative(root, listFile)} is not valid JSON: ${e.message}`);
    }
    if (list) {
      const week = list.terms?.find((t) => t.term === fTerm)?.weeks?.find((w) => w.week === fWeek);
      const topic = week?.topics?.[fOrd - 1];
      if (!topic) errs.push(`topic list has no topic ${fOrd} in term ${fTerm} week ${fWeek}`);
      else if (topic.title !== d.topic_title)
        errs.push(`topic_title "${d.topic_title}" differs from the topic list ("${topic.title}")`);
    }
  }

  // Lessons
  if (!Array.isArray(d.lessons) || d.lessons.length < 1) {
    errs.push('need at least 1 lesson');
  } else {
    const ords = new Set();
    d.lessons.forEach((l, i) => {
      const where = `lessons[${i}]`;
      if (!isInt(l?.ord) || l.ord < 1 || l.ord > 32767) errs.push(`${where}: ord must be a whole number from 1 to 32767`);
      else if (ords.has(l.ord)) errs.push(`${where}: duplicate ord ${l.ord}`);
      else ords.add(l.ord);
      if (!nonEmpty(l?.title)) errs.push(`${where}: missing title`);
      if (!nonEmpty(l?.body)) errs.push(`${where}: empty body`);
    });
  }

  // Questions
  const practice = Array.isArray(d.practice) ? d.practice : null;
  const test = Array.isArray(d.topic_test) ? d.topic_test : null;
  if (!practice) errs.push('practice must be an array');
  else if (practice.length < 12 || practice.length > 30) errs.push(`need 12-30 practice questions (got ${practice.length})`);
  if (!test) errs.push('topic_test must be an array');
  else if (test.length !== 10) errs.push(`need exactly 10 topic_test questions (got ${test.length})`);
  (practice ?? []).forEach((qn, i) => checkQuestion(qn, `practice[${i}]`, errs));
  (test ?? []).forEach((qn, i) => {
    checkQuestion(qn, `topic_test[${i}]`, errs);
    if (qn?.kind !== 'objective') errs.push(`topic_test[${i}]: topic test questions must be objective`);
  });
  const seen = new Map();
  [...(practice ?? []).map((qn, i) => [qn, `practice[${i}]`]), ...(test ?? []).map((qn, i) => [qn, `topic_test[${i}]`])]
    .forEach(([qn, where]) => {
      if (!nonEmpty(qn?.body)) return;
      const k = norm(qn.body);
      if (seen.has(k)) errs.push(`${where}: same question as ${seen.get(k)}`);
      else seen.set(k, where);
    });
  return errs;
}

// Checks the files and prints the result. Returns true when every file is valid.
export function runCheck(root, files, log = console.log) {
  let bad = 0;
  for (const f of files) {
    const errs = checkLessonFile(f, root);
    const rel = path.relative(root, f);
    if (errs.length) {
      bad++;
      log(`FAIL ${rel}`);
      errs.forEach((e) => log(`  - ${e}`));
    } else {
      log(`ok   ${rel}`);
    }
  }
  log(bad ? `${bad} FILE(S) INVALID` : `ALL VALID (${files.length} topics)`);
  return bad === 0;
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  const args = process.argv.slice(2);
  let root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
  const ri = args.indexOf('--root');
  if (ri !== -1) {
    root = path.resolve(args[ri + 1] ?? '.');
    args.splice(ri, 2);
  }
  const files = args.length ? args.map((f) => path.resolve(f)) : listLessonFiles(root);
  process.exit(runCheck(root, files) ? 0 : 1);
}
