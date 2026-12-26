# Novrin Study — design (v0.5.0)

*Proposed 26 December 2026. Decision record: `docs/ADR/0001-novrin-study-separate-app.md`.*

## 1. Scope of the first version

| In | Out (later) |
|---|---|
| JSS1, JSS2 and **JSS3**, all 11 drafted subjects, **term 1, weeks 1–5** | Weeks 7–11, terms 2–3 |
| Lesson notes, worked examples, practice questions, topic test | Spaced-repetition review, mock exams, How-to-Study course |
| Parent approves or rejects each topic on the website | Editing lesson text on the website (edits come back through the repo) |
| "This looks wrong" from the child to the parent | Explain-it recordings, audio |
| Earned fun time from passed topic tests (SHARED_RULES §2) | Focus mode that locks other apps during a session |
| Phones (Android) | Windows study window, KG2 |

**Content size:** 3 classes × 11 subjects × 5 weeks = 165 lesson weeks; English has 2 topics a week, so
**180 topics**. Each topic: short notes, 2 worked examples, 15 practice questions (12 objective, 3 short
answer) and a 10-question topic test: about **4,500 questions** in all.

**JSS3 topic lists** do not exist yet. They are drafted first, for the whole year, in the same format as
JSS1 and JSS2 (`curriculum/nerdc-2025/jss3/*.json`).

## 2. How it fits together

```mermaid
flowchart LR
  subgraph Repo["GitHub repo (public)"]
    J["curriculum/lessons/**.json<br/>drafted lessons"] --> S["scripts/build-lesson-seed.mjs"]
    S --> SQL["supabase/seed/lessons/*.sql"]
  end
  SQL -->|"loaded once per batch<br/>status = draft"| DB[("Supabase<br/>topic · lesson · question")]
  W["Parent website<br/>Review page"] -->|"approve / reject"| DB
  DB -->|"approved rows only (RLS)"| K["Novrin Kids<br/>Device Owner"]
  K -->|"installs, updates,<br/>blocks uninstall"| ST["Novrin Study"]
  ST <-->|"bound service,<br/>signature permission"| K
  K -->|"attempts, progress,<br/>sessions, reports"| DB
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

Rules checked by `scripts/check-lessons.mjs` (runs in CI): the topic exists in the topic list; 12–30
practice questions; exactly 10 objective test questions; 4 options each; answer is one of A–D; every
question has an explanation; Nigerian names, Naira and local examples (checked by a reviewer, not code).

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
   checks `can_review` and sets every lesson and question of the topic at once).
4. `request.kind` gains `'content_report'` so "This looks wrong" reaches the parent's Requests page.

Nothing is removed and no existing row changes.

## 6. Novrin Kids ↔ Novrin Study contract

Bound service `org.novrin.kids.study.StudyService`, permission `org.novrin.kids.permission.STUDY`
(`protectionLevel="signature"`). Messenger/AIDL interface, version 1:

| Call | Returns / effect |
|---|---|
| `apiVersion()` | `1` |
| `profile()` | first name, class level, chosen subject codes, term-1 start date |
| `topics(subjectCode)` | approved topics for the child's class: id, term, week, title, mastered, best score |
| `topic(topicId)` | approved lessons and questions of one topic (answers included; offline) |
| `recordAttempt(questionId, correct, seconds)` | queued `attempt` row |
| `finishSession(subjectCode, topicId, activeMinutes, testScore)` | queued `study_session`, `topic_progress` update; returns earned minutes (§2 rules) |
| `reportProblem(topicId, questionId?, note)` | queued `request` of kind `content_report` |

Novrin Kids caches approved content in its own Room database so everything works offline; it refreshes
on each sync.

## 7. File tree (new and changed)

```
apps/android/study/                     NEW  Novrin Study (Compose)
  build.gradle.kts, src/main/AndroidManifest.xml
  src/main/kotlin/org/novrin/study/...  ui/, data/KidsClient.kt, domain/Quiz.kt
  src/test/...                          quiz scoring, mastery, earned-minute display
apps/android/app/.../study/             NEW  StudyService, ContentCache (Room), StudyInstaller
apps/android/settings.gradle.kts        include(":study")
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
5. Novrin Study app screens.
6. The remaining lessons, one class and subject at a time, each checked by a fresh reviewer.
7. One release (v0.5.0) when everything above is tested.

## 9. Acceptance criteria

- A topic that is not approved never appears in Novrin Study (tested on the service and by RLS).
- Novrin Study works with no internet once Novrin Kids has synced once.
- A topic test ≥ 60% marks the topic mastered and adds earned minutes; < 60% adds none.
- The child cannot uninstall Novrin Study; an app with another signature cannot call the service.
- The parent can approve or reject a whole topic in one tap and sees "This looks wrong" reports.
- All 180 topic files pass `check-lessons.mjs`, and each subject has had a fresh content review.
