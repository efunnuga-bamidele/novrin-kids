# Novrin Study — design (v0.5.0)

*Approved 26 December 2026 (Windows version added at the parent's request). Decision record: `docs/ADR/0001-novrin-study-separate-app.md`.*

## 1. Scope of the first version

| In | Out (later) |
|---|---|
| JSS1, JSS2 and **JSS3**, all 11 drafted subjects, **term 1, weeks 1–5** | Weeks 7–11, terms 2–3 |
| Lesson notes, worked examples, practice questions, topic test | Spaced-repetition review, mock exams, How-to-Study course |
| Parent approves or rejects each topic on the website | Editing lesson text on the website (edits come back through the repo) |
| "This looks wrong" from the child to the parent | Explain-it recordings, audio |
| Earned fun time from passed topic tests (SHARED_RULES §2) | Focus mode that locks other apps during a session |
| Phones (Android) **and Windows laptops** | KG2 |

**Content size:** 3 classes × 11 subjects × 5 weeks = 165 lesson weeks; English has 2 topics a week, so
**180 topics**. Each topic: short notes, 2 worked examples, 15 practice questions (12 objective, 3 short
answer) and a 10-question topic test: about **4,500 questions** in all.

**JSS3 topic lists** do not exist yet. They are drafted first, for the whole year, in the same format as
JSS1 and JSS2 (`curriculum/nerdc-2025/jss3/*.json`).

## 2. How it fits together

```mermaid
flowchart LR
  subgraph Repo["GitHub repo (public)"]
    J["curriculum/lessons/**.json<br/>reviewed lessons"] --> S["scripts/build-study-bundle.mjs"]
    S --> B["apps/study-bundle/study-lessons.json<br/>shipped inside Novrin Kids"]
  end
  B -->|"bundled in the app,<br/>offline"| K["Novrin Kids<br/>Device Owner"]
  DB[("Supabase<br/>subjects · topics · progress")] -->|"topic ids, chosen subjects"| K
  K -->|"installs, updates,<br/>blocks uninstall"| ST["Novrin Study"]
  ST <-->|"bound service,<br/>signature permission"| K
  K -->|"progress, sessions,<br/>reports"| DB
  DB --> W
```

**Child's path in Novrin Study:** Home (today's topics, earned time) → Subjects → Topic →
Notes → Worked examples → Practice (instant feedback and explanation) → Topic test → result
(≥ 60% = mastered, earned minutes shown).

## 3. Lesson file format (repo)

`curriculum/lessons/nerdc-2025/<class>/<CODE>/t<term>w<week>-<ord>.json`, one file per topic:

```json
{
  "curriculum": "NERDC-2025", "class_level": "JSS1", "subject_code": "MTH",
  "term": 1, "week": 1, "ord": 1,
  "topic_title": "Whole numbers: counting and place value",
  "lessons": [
    { "ord": 1, "title": "Counting in millions and billions", "body": "markdown ..." },
    { "ord": 2, "title": "Worked examples", "body": "markdown ..." }
  ],
  "practice": [
    { "kind": "objective", "body": "...", "options": ["A ...", "B ...", "C ...", "D ..."],
      "answer": "B", "explanation": "...", "difficulty": 1 },
    { "kind": "theory", "body": "...", "answer": "model answer", "explanation": "..." }
  ],
  "topic_test": [ { "kind": "objective", "...": "10 of these" } ]
}
```

Rules checked by `scripts/check-lessons.mjs` (runs in CI): the file's path and fields agree (class,
subject, term, week, ord) and the file name has no leading zeros (`t1w1-1.json`); the topic exists in the
topic list with the same title; at least 1 lesson, each with a title, a body and an `ord` from 1 to 32767,
not repeated; 12–30 practice questions; exactly 10 topic test questions, all objective; objective
questions have exactly 4 options starting `A `, `B `, `C `, `D ` and an answer from A–D; theory
questions have a model answer; every question has an explanation; `difficulty` is 1–3 if given; no
question body appears twice in a topic (ignoring case and spacing). Nigerian names, Naira and local
examples are checked by a reviewer, not code.

### Bundled lessons

The lessons ship inside the apps, so they work offline once the device has synced once (to learn the child's
class, subjects and topic ids) and nothing is loaded into the database for them. Every bundled topic for the child's class is visible (no per-topic approval); a
parent can still hide a whole subject (`child_subject.hidden`).

Accepted trade-off: the answers travel with the lessons. They are in this public repository and inside the
Novrin Kids APK; on Windows the agent restricts the bundle file to SYSTEM and Administrators when it starts, so
a child's account cannot open it. Novrin Study itself never receives topic-test answers.

`apps/study-bundle/study-lessons.json` is generated from every lesson file by
`node scripts/build-study-bundle.mjs` (run it after any lesson change and commit the result; it writes
nothing if a lesson file is invalid). CI runs `node scripts/build-study-bundle.mjs --check`, which fails
when the committed file differs from the lesson files. The file is compact JSON with one topic per line,
topics sorted by class, subject, term, week and ord, so a lesson edit changes one line:

```json
{"format":1,"curriculum":"NERDC-2025","topics":[
{"class_level":"JSS1","subject_code":"MTH","term":1,"week":1,"ord":1,"title":"...",
 "lessons":[{"ord":1,"title":"...","body":"markdown ..."}],
 "questions":[{"id":"JSS1-MTH-1-1-1-p01","kind":"objective","body":"...","options":["A ...","B ...","C ...","D ..."],
   "answer":"B","explanation":"...","difficulty":2,"is_topic_test":false,"ord":1}, "..."]}
]}
```

- `questions` holds the practice questions (`is_topic_test` false, `ord` 1..n) and then the topic test
  (`is_topic_test` true, `ord` 101..110), in the lesson file's order.
- Question ids are `<CLASS>-<CODE>-<term>-<week>-<ord>-p<NN>` for practice and `...-t<NN>` for the
  topic test, `NN` being the question's place in its list from `01`. They are stable while the lesson
  file keeps its questions in the same order.
- Theory questions have `"options": null`; a missing `difficulty` becomes 2.
- The server's `topic` rows stay the source of topic ids, so topic progress keeps working. The apps join
  a bundled topic to its row by `class_level` → `subject.class_level`, `subject_code` → `subject.code`
  (curriculum `NERDC-2025`), and `term`, `week`, `ord` → `topic.term`, `topic.week`, `topic.ord`.

## 4. Data model

Existing tables, unchanged in shape:

- `topic` — the topic list (already seeded for JSS1 and JSS2).
- `lesson` (topic_id, ord, title, body markdown, status draft/approved/rejected).
- `question` (topic_id, kind, body, options, answer, explanation, difficulty, is_topic_test, status).
- `topic_progress`, `attempt`, `study_session` — written by Novrin Kids for the child.

## 5. Migration needed (prepared, **not applied** until you approve)

`supabase/migrations/20261227100000_content_review.sql`:

1. `alter table public.parent add column can_review boolean not null default false;` — only parents
   marked as reviewers can see drafts and approve. You set it for yourself once.
2. `alter table public.lesson add column review_note text;` and the same for `question` — the reason for
   a rejection.
3. Policies: a reviewer may **read all** rows of `lesson` and `question` and **update only `status` and
   `review_note`** (through a `review_topic(topic_id, decision, note)` function, `security definer`, that
   checks `can_review` and sets every **draft** lesson and question of the topic at once; approving
   needs at least 12 practice and exactly 10 topic test questions among the drafts and approves the
   topic, rejecting sets the topic back to draft; approved and rejected rows never change). The lesson
   seed skips topics with approved content and otherwise replaces a topic's draft and rejected rows.
4. `request.kind` gains `'content_report'` so "This looks wrong" reaches the parent's Requests page.
5. `question.ord` keeps the lesson file's order: practice questions 1..n, topic-test questions 101..110.

Nothing is removed and no existing row changes.

## 6. Novrin Kids ↔ Novrin Study contract

Bound service `org.novrin.kids.study.StudyService`, permission `org.novrin.kids.permission.STUDY`
(`protectionLevel="signature"`). Messenger/AIDL interface, version 1:

| Call | Returns / effect |
|---|---|
| `apiVersion()` | `1` |
| `profile()` | first name, class level, chosen subject codes, term-1 start date |
| `topics(subjectCode)` | bundled topics for the child's class (joined to server topic rows): id, term, week, title, mastered, best score |
| `topic(topicId)` | bundled lessons and practice questions (with answers and explanations) and the topic-test questions **without answers** |
| `startSession(topicId)` | session id; the service notes the start time itself |
| `recordAttempt(sessionId, questionId, chosen)` | practice: returns correct/explanation (no `attempt` row: bundled question ids are not database rows) |
| `submitTest(sessionId, answers[10])` | **the service grades** against answers only it holds; queued `study_session` and `record_topic_progress`; returns score, mastered, earned minutes (§2) |
| `reportProblem(topicId, questionId?, note)` | queued `request` of kind `content_report` |

Lessons and questions ship inside Novrin Kids (section "Bundled lessons"), so they work offline from the first
install; each sync refreshes only the child's class, chosen subjects, topic ids and progress. Active minutes are measured by the service between `startSession` and `submitTest` (capped
at 60 per session), never taken from the client, so neither score nor time can be made up by the study app.

### 6.1 Earning rules for study (both platforms)

These stop a child from farming fun time by retaking a test until the answers are known, or by leaving a
session open:

- A passed topic test (≥ 60%) earns minutes (SHARED_RULES §2.1) **only for the first pass of that topic on a
  calendar day**. Later passes the same day are recorded as attempts and progress but earn 0.
- The **first time ever** a topic is mastered, the "topic mastered +10" bonus (SHARED_RULES §2) is added once.
- A session must include at least one practice answer or 2 minutes of notes before its test earns anything;
  otherwise earned = 0 (the score still counts for mastery).
- A parent's BLOCKED category for Novrin Study is respected; bedtime and parent lock always apply.
- **One open session per child.** Starting a session closes any other open session of that child, which earns
  nothing.
- **No time is credited twice.** A session's active seconds run from the later of its start and the end of the
  last credited session (the device keeps `last_credit_end`), to the submit; then SHARED_RULES §2.1 clamps them
  to 0..60 minutes. So earned minutes can never exceed real time spent.
- **At most 3 topic-test submits per topic per calendar day.** The 4th is refused with `try_tomorrow`, so the
  returned score cannot be used to find the answer key by trial.
- When Novrin Study is BLOCKED, the service refuses every op with `blocked` and credits nothing.
- Calendar day means the rules' time zone (Africa/Lagos by default). Accepted gap: the +10 mastery bonus is
  decided per device from its cache, so a topic first mastered on two devices within one refresh window can pay
  it once on each.

### 6.2 Topic progress is merged on the server

Phones and laptops can study the same topic, and a device's cache may be hours old, so a device never
writes `topic_progress` directly. It queues a call to `record_topic_progress(p_child, p_enrolment, p_topic,
p_minutes, p_score, p_mastered, p_session)` (in the content_review migration). The server adds the minutes, keeps
the best score, and keeps the first mastery date. `p_session` is the study session id: the server records each
session once, so a call resent after a lost reply adds nothing.

## 6a. Windows version

Same design, same contract, on the parts the laptop already has:

| Android | Windows |
|---|---|
| Novrin Kids (Device Owner) | Novrin Agent (Windows service, LocalSystem), already has the device account and sync |
| Novrin Study app | **Novrin Study** (`apps/windows/src/Novrin.Study`, WPF, .NET 10), installed in `Program Files\Novrin` with the agent and updated by the existing self-update (same zip, same SHA-256 check) |
| Bound service + signature permission | Named pipe `NovrinStudy` (messages up to 1 MB). The agent accepts a client only if its process image is the installed `Novrin.Study.exe` under `Program Files\Novrin`, which a standard user cannot change |
| Content cache in Room (app-private) | Cache in `ProgramData\Novrin\study` with a SYSTEM/Administrators-only ACL, so topic-test answers cannot be read by the child |
| Study app always allowed in study modes | `ProcessPolicy` treats `Novrin.Study.exe` as a Study app; closed by bedtime and parent lock like everything else |

The tray menu gets **Study**, which opens Novrin Study full screen. Lessons are rendered from markdown
with Markdig into a WPF FlowDocument (no browser engine needed).

Shared rules for grading, mastery (≥ 60%) and earned minutes go into `docs/specs/SHARED_RULES.md` §2 with
new test vectors in `shared/test-vectors/study.json`, checked by the Kotlin rules module, `Novrin.Rules`
and the reference verifier, so phone and laptop always agree.

Known limit: a determined child could tamper with the running Novrin Study process on Windows (same user).
Because grading and timing happen in the agent, that can at most fake *practice* feedback, not scores or
earned time.

## 7. File tree (new and changed)

```
apps/android/study/                     NEW  Novrin Study (Compose)
  build.gradle.kts, src/main/AndroidManifest.xml
  src/main/kotlin/org/novrin/study/...  ui/, data/KidsClient.kt, domain/Quiz.kt
  src/test/...                          quiz scoring, mastery, earned-minute display
apps/android/app/.../study/             NEW  StudyService, ContentCache (Room), StudyInstaller
apps/android/settings.gradle.kts        include(":study")
apps/windows/src/Novrin.Study/          NEW  Novrin Study for Windows (WPF)
apps/windows/src/Novrin.Agent.Core/Study*.cs  NEW  study pipe protocol, content cache, grading
apps/windows/src/Novrin.Agent/StudyWorker.cs  NEW  NovrinStudy pipe server with caller check
apps/windows/install/                   CHANGED  installs Novrin.Study.exe; tray menu entry
shared/test-vectors/study.json          NEW  grading / mastery / earned-minute vectors
apps/parent/app/(app)/review/           NEW  topic review page (approve / reject with note)
curriculum/nerdc-2025/jss3/*.json       NEW  JSS3 topic lists
curriculum/lessons/nerdc-2025/**        NEW  180 topic files
scripts/check-lessons.mjs               NEW  lesson file rules (CI)
scripts/build-lesson-seed.mjs           NEW  lesson seed SQL
scripts/build-curriculum-seed.mjs       CHANGED  adds JSS3
supabase/migrations/20261227100000_content_review.sql  NEW (needs your approval)
.github/workflows/android-release.yml   CHANGED  builds and checksums NovrinStudy APK
docs/ADR/0001-novrin-study-separate-app.md, PROJECT_STATE.md, CHANGELOG.md
```

## 8. Order of work

1. JSS3 topic lists (full year) and seed update.
2. Lesson file format, checker and seed builder; first subject (JSS1 Mathematics) drafted as the sample
   for you to look at.
3. Migration (after your approval) and the website Review page.
4. Novrin Kids: StudyService, content cache, installing and protecting Novrin Study.
5. Novrin Study app screens on Android, and the Windows agent study pipe and Novrin Study for Windows, built side by side.
6. The remaining lessons, one class and subject at a time, each checked by a fresh reviewer.
7. One release (v0.5.0) when everything above is tested.

## 9. Acceptance criteria

- Only bundled topics of the child's class and chosen (not hidden) subjects appear in Novrin Study.
- Novrin Study works with no internet once Novrin Kids has synced once.
- A topic test ≥ 60% marks the topic mastered and adds earned minutes; < 60% adds none.
- The child cannot uninstall Novrin Study; an app with another signature cannot call the service.
- On Windows, a program other than the installed `Novrin.Study.exe` is refused by the `NovrinStudy` pipe, and
  the child's account cannot read the study cache.
- Phone and laptop give the same score, mastery and earned minutes for the shared test vectors.
- The parent can approve or reject a whole topic in one tap and sees "This looks wrong" reports.
- All 180 topic files pass `check-lessons.mjs`, and each subject has had a fresh content review.
