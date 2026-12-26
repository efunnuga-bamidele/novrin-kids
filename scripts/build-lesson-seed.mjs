#!/usr/bin/env node
// Builds idempotent SQL seed files from the lesson files under curriculum/lessons/nerdc-2025, one file per
// subject per class, plus expected.json with the counts per topic.
//   node scripts/build-lesson-seed.mjs
// Output: supabase/seed/lessons/nerdc-2025/<class>-<CODE>.sql, expected.json
// Runs scripts/check-lessons.mjs first and writes nothing if any lesson file is invalid.
//
// Loading a file, per topic in it: a topic that has any approved lesson or question is skipped (a NOTICE says
// so) and nothing of it changes. Otherwise ALL its draft and rejected lessons and questions are deleted and the
// file's rows are inserted as drafts: a redraft supersedes the rejected version.
// Load the topic list seed (supabase/seed/nerdc-2025) first: a topic missing from the database fails the load.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { listLessonFiles, runCheck } from './check-lessons.mjs';

const CUR = 'NERDC-2025';
// The key (from the lesson file's folders, which check-lessons.mjs matches against class_level and subject_code)
// goes into SQL comments, messages and the output file name, so it must be plain.
const CLASS_RE = /^(KG[12]|PRY[1-6]|JSS[1-3]|SS[1-3])$/;
const CODE_RE = /^[A-Z]{2,4}$/;

const q = (s) => (s === null || s === undefined ? 'null' : `'${String(s).replace(/'/g, "''")}'`);

// Returns the SQL block that loads one topic's lesson file (already parsed).
export function topicBlock(d) {
  if (!CLASS_RE.test(d.class_level ?? '')) throw new Error(`class_level ${JSON.stringify(d.class_level)} is not a class code`);
  if (!CODE_RE.test(d.subject_code ?? '')) throw new Error(`subject_code ${JSON.stringify(d.subject_code)} must be 2-4 capital letters`);
  for (const k of ['term', 'week', 'ord']) {
    if (!Number.isInteger(d[k])) throw new Error(`${k} must be a whole number`);
  }
  const key = `${d.class_level} ${d.subject_code} term ${d.term} week ${d.week} topic ${d.ord}`;
  const questions = [
    ...d.practice.map((qn, i) => [qn, false, i + 1]),
    ...d.topic_test.map((qn, i) => [qn, true, i + 101]),
  ];
  const lessonRows = d.lessons.map((l) => `(tid, ${l.ord}, ${q(l.title)}, ${q(l.body)}, 'draft')`);
  const questionRows = questions.map(([qn, isTest, ord]) =>
    `(tid, ${q(qn.kind)}, ${q(qn.body)}, ${qn.kind === 'objective' ? `${q(JSON.stringify(qn.options))}::jsonb` : 'null'}, ` +
    `${q(qn.answer)}, ${q(qn.explanation)}, ${qn.difficulty ?? 2}, ${isTest}, 'draft', ${ord})`);
  const body =
    `declare tid uuid; db_title text;\nbegin\n` +
    `  select t.id, t.title into tid, db_title from public.topic t join public.subject s on s.id = t.subject_id\n` +
    `   where s.curriculum_id = ${q(CUR)} and s.class_level = ${q(d.class_level)} and s.code = ${q(d.subject_code)}\n` +
    `     and t.term = ${d.term} and t.week = ${d.week} and t.ord = ${d.ord};\n` +
    `  if tid is null then raise exception 'lesson seed: topic not found (${key}); load the topic list seed first'; end if;\n` +
    `  if db_title <> ${q(d.topic_title)} then\n` +
    `    raise exception 'lesson seed: topic title in the database differs (${key}): %', db_title;\n  end if;\n` +
    `  if exists (select 1 from public.lesson where topic_id = tid and status = 'approved')\n` +
    `     or exists (select 1 from public.question where topic_id = tid and status = 'approved') then\n` +
    `    raise notice 'lesson seed: skipped ${key}: it has approved content'; return;\n  end if;\n` +
    `  delete from public.lesson where topic_id = tid and status in ('draft', 'rejected');\n` +
    `  delete from public.question where topic_id = tid and status in ('draft', 'rejected');\n` +
    `  insert into public.lesson (topic_id, ord, title, body, status) values\n  ${lessonRows.join(',\n  ')};\n` +
    `  insert into public.question (topic_id, kind, body, options, answer, explanation, difficulty, is_topic_test, status, ord) values\n` +
    `  ${questionRows.join(',\n  ')};\nend\n`;
  // A dollar-quote tag that the block's text cannot contain, so no lesson text can end the block early.
  let tag = '$seed$';
  for (let n = 1; body.includes(tag); n++) tag = `$seed${n}$`;
  return `-- ${key}: ${String(d.topic_title).replace(/\s+/g, ' ')}\n` +
    `-- Skipped (with a NOTICE) when the topic already has approved content; otherwise replaces its drafts and rejected rows.\n` +
    `do ${tag}\n${body}${tag};\n`;
}

function main() {
  const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
  const outDir = path.join(root, 'supabase/seed/lessons/nerdc-2025');
  const files = listLessonFiles(root);
  if (!runCheck(root, files)) {
    console.error('Lesson files are invalid: nothing written.');
    process.exit(1);
  }

  const bySubject = new Map();
  const perTopic = {};
  let lessons = 0, questions = 0;
  for (const f of files) {
    const d = JSON.parse(fs.readFileSync(f, 'utf8'));
    const name = `${d.class_level.toLowerCase()}-${d.subject_code}`;
    if (!bySubject.has(name)) bySubject.set(name, []);
    bySubject.get(name).push(topicBlock(d));
    perTopic[`${d.class_level}|${d.subject_code}|${d.term}|${d.week}|${d.ord}`] =
      { lessons: d.lessons.length, practice: d.practice.length, topic_test: d.topic_test.length };
    lessons += d.lessons.length;
    questions += d.practice.length + d.topic_test.length;
  }

  fs.mkdirSync(outDir, { recursive: true });
  for (const [name, blocks] of bySubject) {
    fs.writeFileSync(path.join(outDir, `${name}.sql`),
      `-- Lesson seed for ${name} (generated by scripts/build-lesson-seed.mjs; do not edit by hand)\n\n${blocks.join('\n')}`);
  }
  const expected = { files: bySubject.size, topics: files.length, lessons, questions, per_topic: perTopic };
  fs.writeFileSync(path.join(outDir, 'expected.json'), JSON.stringify(expected, null, 2) + '\n');
  console.log(JSON.stringify({ files: expected.files, topics: expected.topics, lessons, questions }));
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) main();
