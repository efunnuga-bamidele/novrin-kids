// Tests for the SQL that scripts/build-lesson-seed.mjs generates. Run: node --test scripts/build-lesson-seed.test.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { topicBlock } from './build-lesson-seed.mjs';

const HOSTILE = "It's Ada's \\ back\\slash, $$ and $seed$ and 100% '; select 1; --";

const objective = (n, body = `Question ${n}?`) => ({
  kind: 'objective', body, options: ['A 1', 'B 2', 'C 3', 'D 4'], answer: 'A', explanation: 'Because.', difficulty: 1,
});

function topic(over = {}) {
  return {
    curriculum: 'NERDC-2025', class_level: 'JSS1', subject_code: 'MTH', term: 1, week: 1, ord: 1,
    topic_title: 'Whole numbers',
    lessons: [{ ord: 1, title: 'Counting', body: 'Chidi counts.' }],
    practice: Array.from({ length: 12 }, (_, i) => objective(i + 1)),
    topic_test: Array.from({ length: 10 }, (_, i) => objective(i + 101)),
    ...over,
  };
}

// The dollar-quote tag that opens the block (after "do ").
const tagOf = (sql) => /^do (\$[a-z0-9]*\$)$/m.exec(sql)[1];
const sqlLiteral = (s) => `'${s.replace(/'/g, "''")}'`;

test('hostile lesson text is a single SQL literal and cannot end the block', () => {
  const t = topic({ lessons: [{ ord: 1, title: HOSTILE, body: `Body: ${HOSTILE}` }] });
  t.practice[0] = { ...objective(1, HOSTILE), explanation: HOSTILE, options: ['A $seed$', "B it's", 'C 50%', 'D \\'] };
  const sql = topicBlock(t);
  assert.ok(sql.includes(sqlLiteral(HOSTILE)), 'title as an escaped literal');
  assert.ok(sql.includes(sqlLiteral(`Body: ${HOSTILE}`)), 'body as an escaped literal');
  assert.ok(sql.includes(`${sqlLiteral(JSON.stringify(t.practice[0].options))}::jsonb`), 'options as an escaped literal');
  // With those literals taken out, nothing of the hostile text is left outside a literal.
  const rest = [sqlLiteral(`Body: ${HOSTILE}`), sqlLiteral(HOSTILE)].reduce((acc, lit) => acc.split(lit).join('<lit>'), sql);
  assert.ok(!rest.includes('select 1;') && !rest.includes("It''s"), rest);
  const tag = tagOf(sql);
  assert.notEqual(tag, '$seed$', 'a tag the text does not contain');
  assert.equal(sql.split(tag).length, 3, 'the tag appears only where the block opens and closes');
  assert.ok(sql.trimEnd().endsWith(`${tag};`));
});

test('plain text keeps the $seed$ tag', () => {
  const sql = topicBlock(topic());
  assert.equal(tagOf(sql), '$seed$');
  assert.equal(sql.split('$seed$').length, 3);
});

test('a newline in the topic title cannot leave the SQL comment', () => {
  const sql = topicBlock(topic({ topic_title: "Whole numbers\nselect 'x';" }));
  assert.match(sql, /^-- JSS1 MTH term 1 week 1 topic 1: Whole numbers select 'x';$/m);
  assert.ok(!/^select 'x';$/m.test(sql));
});

test('the seed replaces draft and rejected rows and skips approved topics', () => {
  const sql = topicBlock(topic());
  assert.match(sql, /delete from public\.lesson where topic_id = tid and status in \('draft', 'rejected'\);/);
  assert.match(sql, /delete from public\.question where topic_id = tid and status in \('draft', 'rejected'\);/);
  assert.match(sql, /raise notice 'lesson seed: skipped JSS1 MTH term 1 week 1 topic 1: it has approved content'; return;/);
});

test('each question carries its position: practice from 1, topic test from 101', () => {
  const sql = topicBlock(topic());
  assert.deepEqual([...sql.matchAll(/'draft', (\d+)\)/g)].map((m) => Number(m[1])),
    [...Array.from({ length: 12 }, (_, i) => i + 1), ...Array.from({ length: 10 }, (_, i) => i + 101)]);
});

test('class codes that are not plain class codes are rejected', () => {
  for (const cl of ['jss1', 'JSS4', "JSS1'; select 1; --", 'JSS1\n', '../JSS1', '', undefined]) {
    assert.throws(() => topicBlock(topic({ class_level: cl })), /class_level/, String(cl));
  }
  for (const cl of ['JSS1', 'JSS2', 'JSS3', 'SS1', 'PRY6', 'KG2']) assert.doesNotThrow(() => topicBlock(topic({ class_level: cl })));
});

test('subject codes that are not 2-4 capital letters are rejected', () => {
  for (const code of ['mth', 'M', 'MATHS', 'MT1', "MTH'", 'MTH; --', '../MTH', '', undefined]) {
    assert.throws(() => topicBlock(topic({ subject_code: code })), /subject_code/, String(code));
  }
  for (const code of ['EN', 'MTH', 'CCAX']) assert.doesNotThrow(() => topicBlock(topic({ subject_code: code })));
});

test('a term, week or ord that is not a whole number is rejected', () => {
  assert.throws(() => topicBlock(topic({ week: '1; drop table x' })), /week must be a whole number/);
  assert.throws(() => topicBlock(topic({ ord: 1.5 })), /ord must be a whole number/);
});
