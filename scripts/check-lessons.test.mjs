// Tests for scripts/check-lessons.mjs. Run: node --test scripts/check-lessons.test.mjs
// Each test builds a small repository tree (topic list + one lesson file) in its own temp dir and runs the
// checker as CI does, with --root pointing at that tree.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const script = path.join(path.dirname(fileURLToPath(import.meta.url)), 'check-lessons.mjs');
const TITLE = 'Whole numbers: counting and writing numbers';

const objective = (n) => ({
  kind: 'objective',
  body: `Question ${n}: what is ${n} + ${n}?`,
  options: [`A ${2 * n}`, `B ${2 * n + 1}`, `C ${2 * n + 2}`, `D ${2 * n + 3}`],
  answer: 'A',
  explanation: `${n} + ${n} = ${2 * n}.`,
  difficulty: 1,
});

function validTopic() {
  return {
    curriculum: 'NERDC-2025', class_level: 'JSS1', subject_code: 'MTH', term: 1, week: 1, ord: 1,
    topic_title: TITLE,
    lessons: [{ ord: 1, title: 'Counting in millions', body: 'Chidi counts ₦1,000,000 ...' }],
    practice: [
      ...Array.from({ length: 11 }, (_, i) => objective(i + 1)),
      { kind: 'theory', body: 'Write 2,500,000 in words.', answer: 'Two million, five hundred thousand', explanation: '2 millions and 5 hundred-thousands.' },
    ],
    topic_test: Array.from({ length: 10 }, (_, i) => objective(i + 101)),
  };
}

function run(topic) {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'check-lessons-'));
  try {
    const listDir = path.join(root, 'curriculum/nerdc-2025/jss1');
    fs.mkdirSync(listDir, { recursive: true });
    fs.writeFileSync(path.join(listDir, 'MTH.json'), JSON.stringify({
      curriculum: 'NERDC-2025', class_level: 'JSS1', subject_code: 'MTH',
      terms: [{ term: 1, weeks: [{ week: 1, kind: 'lesson', topics: [{ title: TITLE, subtopics: ['a', 'b'] }] }] }],
    }));
    const lessonDir = path.join(root, 'curriculum/lessons/nerdc-2025/jss1/MTH');
    fs.mkdirSync(lessonDir, { recursive: true });
    fs.writeFileSync(path.join(lessonDir, 't1w1-1.json'), JSON.stringify(topic));
    const r = spawnSync(process.execPath, [script, '--root', root], { encoding: 'utf8' });
    return { code: r.status, out: r.stdout + r.stderr };
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
}

test('a valid topic passes', () => {
  const r = run(validTopic());
  assert.equal(r.code, 0, r.out);
  assert.match(r.out, /ALL VALID \(1 topics\)/);
});

test('an answer letter outside A-D fails', () => {
  const t = validTopic();
  t.practice[0].answer = 'E';
  const r = run(t);
  assert.equal(r.code, 1, r.out);
  assert.match(r.out, /practice\[0\]: answer must be one of A, B, C, D/);
});

test('9 topic test questions fail', () => {
  const t = validTopic();
  t.topic_test.pop();
  const r = run(t);
  assert.equal(r.code, 1, r.out);
  assert.match(r.out, /need exactly 10 topic_test questions \(got 9\)/);
});

test('a missing explanation fails', () => {
  const t = validTopic();
  delete t.topic_test[3].explanation;
  const r = run(t);
  assert.equal(r.code, 1, r.out);
  assert.match(r.out, /topic_test\[3\]: missing explanation/);
});

test('a title that differs from the topic list fails', () => {
  const t = validTopic();
  t.topic_title = 'Whole numbers';
  const r = run(t);
  assert.equal(r.code, 1, r.out);
  assert.match(r.out, /differs from the topic list/);
});

test('a theory question in the topic test fails', () => {
  const t = validTopic();
  t.topic_test[0] = { kind: 'theory', body: 'Explain place value.', answer: 'Model answer', explanation: 'Because.' };
  const r = run(t);
  assert.equal(r.code, 1, r.out);
  assert.match(r.out, /topic_test\[0\]: topic test questions must be objective/);
});

test('a repeated question body fails', () => {
  const t = validTopic();
  t.topic_test[0].body = `  ${t.practice[0].body.toUpperCase()} `;
  const r = run(t);
  assert.equal(r.code, 1, r.out);
  assert.match(r.out, /topic_test\[0\]: same question as practice\[0\]/);
});

test('11 practice questions fail', () => {
  const t = validTopic();
  t.practice.pop();
  const r = run(t);
  assert.equal(r.code, 1, r.out);
  assert.match(r.out, /need 12-30 practice questions \(got 11\)/);
});

test('31 practice questions fail', () => {
  const t = validTopic();
  for (let i = 0; i < 19; i++) t.practice.push(objective(i + 201));
  const r = run(t);
  assert.equal(r.code, 1, r.out);
  assert.match(r.out, /need 12-30 practice questions \(got 31\)/);
});

test('an objective question with 3 options fails', () => {
  const t = validTopic();
  t.practice[2].options.pop();
  const r = run(t);
  assert.equal(r.code, 1, r.out);
  assert.match(r.out, /practice\[2\]: objective question needs exactly 4 options/);
});

test('an option without its letter prefix fails', () => {
  const t = validTopic();
  t.topic_test[1].options[0] = t.topic_test[1].options[0].slice(2);
  const r = run(t);
  assert.equal(r.code, 1, r.out);
  assert.match(r.out, /topic_test\[1\]: option 1 must start with "A " followed by text/);
});

test('a week that differs from the file name fails', () => {
  const t = validTopic();
  t.week = 2;
  const r = run(t);
  assert.equal(r.code, 1, r.out);
  assert.match(r.out, /week 2 does not match file name \(w1\)/);
});

test('difficulty 4 fails', () => {
  const t = validTopic();
  t.practice[4].difficulty = 4;
  const r = run(t);
  assert.equal(r.code, 1, r.out);
  assert.match(r.out, /practice\[4\]: difficulty must be 1, 2 or 3/);
});

test('a lesson ord above 32767 fails', () => {
  const t = validTopic();
  t.lessons[0].ord = 32768;
  const r = run(t);
  assert.equal(r.code, 1, r.out);
  assert.match(r.out, /lessons\[0\]: ord must be a whole number from 1 to 32767/);
});
