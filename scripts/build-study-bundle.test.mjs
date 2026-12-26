// Tests for scripts/build-study-bundle.mjs. Run: node --test scripts/build-study-bundle.test.mjs
// The command-line tests build a small repository tree (topic list + lesson files) in their own temp dir and run
// the script with --root pointing at that tree.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { topicEntry, renderBundle, BUNDLE_FILE } from './build-study-bundle.mjs';

const script = path.join(path.dirname(fileURLToPath(import.meta.url)), 'build-study-bundle.mjs');

const objective = (n) => ({
  kind: 'objective', body: `Question ${n}: what is ${n} + ${n}?`,
  options: [`A ${2 * n}`, `B ${2 * n + 1}`, `C ${2 * n + 2}`, `D ${2 * n + 3}`],
  answer: 'A', explanation: `${n} + ${n} = ${2 * n}.`, difficulty: 1,
});

function topic(over = {}) {
  const { week = 1, ord = 1 } = over;
  return {
    curriculum: 'NERDC-2025', class_level: 'JSS1', subject_code: 'MTH', term: 1, week, ord,
    topic_title: `Topic w${week} ${ord}`,
    lessons: [{ ord: 1, title: 'Counting', body: 'Chidi counts.' }, { ord: 2, title: 'Worked examples', body: 'Ada adds.' }],
    practice: [
      ...Array.from({ length: 11 }, (_, i) => objective(i + 1)),
      { kind: 'theory', body: 'Write 2,500,000 in words.', answer: 'Two million, five hundred thousand', explanation: 'Read the groups.' },
    ],
    topic_test: Array.from({ length: 10 }, (_, i) => objective(i + 101)),
    ...over,
  };
}

test('question ids, ord and is_topic_test follow the lesson file', () => {
  const e = topicEntry(topic({ week: 3, ord: 2 }));
  assert.deepEqual(Object.keys(e), ['class_level', 'subject_code', 'term', 'week', 'ord', 'title', 'lessons', 'questions']);
  assert.equal(e.title, 'Topic w3 2');
  assert.deepEqual(e.lessons.map((l) => [l.ord, l.title]), [[1, 'Counting'], [2, 'Worked examples']]);
  assert.equal(e.questions.length, 22);
  assert.deepEqual(e.questions.map((q) => q.id), [
    ...Array.from({ length: 12 }, (_, i) => `JSS1-MTH-1-3-2-p${String(i + 1).padStart(2, '0')}`),
    ...Array.from({ length: 10 }, (_, i) => `JSS1-MTH-1-3-2-t${String(i + 1).padStart(2, '0')}`),
  ]);
  assert.deepEqual(e.questions.map((q) => q.ord), [...Array.from({ length: 12 }, (_, i) => i + 1), ...Array.from({ length: 10 }, (_, i) => i + 101)]);
  assert.deepEqual(e.questions.map((q) => q.is_topic_test), [...Array(12).fill(false), ...Array(10).fill(true)]);
  assert.deepEqual(Object.keys(e.questions[0]),
    ['id', 'kind', 'body', 'options', 'answer', 'explanation', 'difficulty', 'is_topic_test', 'ord']);
  assert.deepEqual(e.questions[0], { id: 'JSS1-MTH-1-3-2-p01', ...objective(1), is_topic_test: false, ord: 1 });
  const theory = e.questions[11];
  assert.equal(theory.kind, 'theory');
  assert.equal(theory.options, null);
  assert.equal(theory.difficulty, 2, 'difficulty defaults to 2');
});

test('the bundle is the same whatever order the files are read in, sorted with week 10 after week 2', () => {
  const files = [topic({ week: 10 }), topic({ week: 2, ord: 2 }), topic({ class_level: 'JSS2', week: 1 }),
    topic({ subject_code: 'ENG', week: 5 }), topic({ week: 2, ord: 1 })];
  const a = renderBundle(files);
  assert.equal(renderBundle([...files].reverse()), a);
  assert.equal(renderBundle(structuredClone(files)), a);
  const b = JSON.parse(a);
  assert.deepEqual(Object.keys(b), ['format', 'curriculum', 'topics']);
  assert.equal(b.format, 1);
  assert.equal(b.curriculum, 'NERDC-2025');
  assert.deepEqual(b.topics.map((t) => `${t.class_level} ${t.subject_code} ${t.week}-${t.ord}`),
    ['JSS1 ENG 5-1', 'JSS1 MTH 2-1', 'JSS1 MTH 2-2', 'JSS1 MTH 10-1', 'JSS2 MTH 1-1']);
  // One topic per line between the opening and closing lines, ending in a newline.
  const lines = a.split('\n');
  assert.equal(lines.length, files.length + 3);
  assert.equal(lines.at(-1), '');
});

// Builds a repository tree holding the given lesson files and their topic list.
function makeRoot(topics) {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'study-bundle-'));
  const weeks = [...new Set(topics.map((t) => t.week))].sort((x, y) => x - y).map((week) => ({
    week, kind: 'lesson',
    topics: topics.filter((t) => t.week === week).sort((x, y) => x.ord - y.ord).map((t) => ({ title: t.topic_title, subtopics: ['a'] })),
  }));
  fs.mkdirSync(path.join(root, 'curriculum/nerdc-2025/jss1'), { recursive: true });
  fs.writeFileSync(path.join(root, 'curriculum/nerdc-2025/jss1/MTH.json'), JSON.stringify({
    curriculum: 'NERDC-2025', class_level: 'JSS1', subject_code: 'MTH', terms: [{ term: 1, weeks }],
  }));
  const lessonDir = path.join(root, 'curriculum/lessons/nerdc-2025/jss1/MTH');
  fs.mkdirSync(lessonDir, { recursive: true });
  for (const t of topics) writeLesson(root, t);
  return root;
}
const lessonPath = (root, t) => path.join(root, 'curriculum/lessons/nerdc-2025/jss1/MTH', `t${t.term}w${t.week}-${t.ord}.json`);
const writeLesson = (root, t) => fs.writeFileSync(lessonPath(root, t), JSON.stringify(t, null, 2));
function run(root, ...args) {
  const r = spawnSync(process.execPath, [script, '--root', root, ...args], { encoding: 'utf8' });
  return { code: r.status, out: r.stdout + r.stderr };
}

test('--check passes on a fresh bundle and fails when a lesson changes without a rebuild', () => {
  const t = topic({ week: 2 });
  const root = makeRoot([topic(), t]);
  try {
    const out = path.join(root, BUNDLE_FILE);
    let r = run(root, '--check');
    assert.equal(r.code, 1, r.out);
    assert.match(r.out, /missing/);
    r = run(root);
    assert.equal(r.code, 0, r.out);
    assert.match(r.out, /"topics":2,"questions":44/);
    const built = fs.readFileSync(out, 'utf8');
    r = run(root, '--check');
    assert.equal(r.code, 0, r.out);
    assert.match(r.out, /up to date \(2 topics\)/);

    writeLesson(root, { ...t, lessons: [{ ...t.lessons[0], body: 'Chidi counts!' }, t.lessons[1]] });
    r = run(root, '--check');
    assert.equal(r.code, 1, r.out);
    assert.match(r.out, /out of date with the lesson files.*node scripts\/build-study-bundle\.mjs/s);
    assert.equal(fs.readFileSync(out, 'utf8'), built, '--check writes nothing');
    assert.equal(run(root).code, 0);
    assert.match(fs.readFileSync(out, 'utf8'), /Chidi counts!/);
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test('an invalid lesson file stops the build and nothing is written', () => {
  const bad = topic({ week: 2 });
  bad.practice[0] = { ...bad.practice[0], answer: 'E' };
  const root = makeRoot([topic(), bad]);
  try {
    let r = run(root);
    assert.equal(r.code, 1, r.out);
    assert.match(r.out, /FAIL .*t1w2-1\.json/);
    assert.match(r.out, /practice\[0\]: answer must be one of A, B, C, D/);
    assert.match(r.out, /nothing written/);
    assert.ok(!/^ok /m.test(r.out), 'valid files are not listed');
    assert.ok(!fs.existsSync(path.join(root, BUNDLE_FILE)));
    r = run(root, '--check');
    assert.equal(r.code, 1, r.out);
    assert.match(r.out, /nothing written/);
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});
