#!/usr/bin/env node
// Builds the lesson bundle that Novrin Study ships inside the apps (offline from the first install) from the lesson
// files under curriculum/lessons/nerdc-2025. Format: docs/specs/STUDY_APP.md, "Bundled lessons".
//   node scripts/build-study-bundle.mjs           -> writes apps/study-bundle/study-lessons.json
//   node scripts/build-study-bundle.mjs --check   -> exits 1 if the committed file differs from the lesson files
//   --root <dir>                                  -> treat <dir> as the repository root (used by the tests)
// Runs scripts/check-lessons.mjs first and writes nothing if any lesson file is invalid.
// Output is deterministic: topics sorted by class, subject, term, week, ord; one topic per line, so a lesson edit
// changes one line of the file.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { listLessonFiles, runCheck } from './check-lessons.mjs';

export const BUNDLE_FILE = 'apps/study-bundle/study-lessons.json';
const CUR = 'NERDC-2025';

const question = (qn, id, isTest, ord) => ({
  id,
  kind: qn.kind,
  body: qn.body,
  options: qn.kind === 'objective' ? qn.options : null,
  answer: qn.answer,
  explanation: qn.explanation,
  difficulty: qn.difficulty ?? 2,
  is_topic_test: isTest,
  ord,
});

// Returns the bundle entry for one topic's lesson file (already parsed). Keys are listed in a fixed order.
export function topicEntry(d) {
  const key = `${d.class_level}-${d.subject_code}-${d.term}-${d.week}-${d.ord}`;
  const nn = (i) => String(i + 1).padStart(2, '0');
  return {
    class_level: d.class_level,
    subject_code: d.subject_code,
    term: d.term,
    week: d.week,
    ord: d.ord,
    title: d.topic_title,
    lessons: d.lessons.map((l) => ({ ord: l.ord, title: l.title, body: l.body })),
    questions: [
      ...d.practice.map((qn, i) => question(qn, `${key}-p${nn(i)}`, false, i + 1)),
      ...d.topic_test.map((qn, i) => question(qn, `${key}-t${nn(i)}`, true, i + 101)),
    ],
  };
}

const cmp = (a, b) => (a < b ? -1 : a > b ? 1 : 0);

// Returns the bundle file's text for the given parsed lesson files (any order).
export function renderBundle(lessonFiles) {
  const topics = lessonFiles.map(topicEntry).sort((a, b) =>
    cmp(a.class_level, b.class_level) || cmp(a.subject_code, b.subject_code) ||
    a.term - b.term || a.week - b.week || a.ord - b.ord);
  const lines = topics.map((t) => JSON.stringify(t));
  return `{"format":1,"curriculum":${JSON.stringify(CUR)},"topics":[\n${lines.join(',\n')}\n]}\n`;
}

function main() {
  const args = process.argv.slice(2);
  let root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
  const ri = args.indexOf('--root');
  if (ri !== -1) {
    root = path.resolve(args[ri + 1] ?? '.');
    args.splice(ri, 2);
  }
  const check = args.includes('--check');
  const files = listLessonFiles(root);
  // Only problems are printed; check-lessons.mjs lists every file.
  if (!runCheck(root, files, (line) => { if (!line.startsWith('ok ')) console.log(line); })) {
    console.error('Lesson files are invalid: nothing written.');
    process.exit(1);
  }
  const text = renderBundle(files.map((f) => JSON.parse(fs.readFileSync(f, 'utf8'))));
  const out = path.join(root, BUNDLE_FILE);

  if (check) {
    const current = fs.existsSync(out) ? fs.readFileSync(out, 'utf8') : null;
    if (current !== text) {
      console.error(`${BUNDLE_FILE} is ${current === null ? 'missing' : 'out of date with the lesson files'}. ` +
        'Run: node scripts/build-study-bundle.mjs and commit the result.');
      process.exit(1);
    }
    console.log(`${BUNDLE_FILE} is up to date (${files.length} topics).`);
    return;
  }

  fs.mkdirSync(path.dirname(out), { recursive: true });
  fs.writeFileSync(out, text);
  const b = JSON.parse(text);
  const questions = b.topics.reduce((n, t) => n + t.questions.length, 0);
  console.log(JSON.stringify({ file: BUNDLE_FILE, topics: b.topics.length, questions, bytes: Buffer.byteLength(text) }));
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) main();
