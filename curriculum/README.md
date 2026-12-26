# Curriculum topic lists

The structure of every subject, class and term, before any lessons are written.

```
curriculum/
  subjects.json                     subject list per curriculum version
  nerdc-2025/<class>/<CODE>.json    one file per subject per class, e.g. nerdc-2025/jss1/MTH.json
```

## Subject file format

```json
{
  "curriculum": "NERDC-2025",
  "class_level": "JSS1",
  "subject_code": "MTH",
  "subject_name": "Mathematics",
  "status": "draft",
  "sources": ["https://..."],
  "notes": "optional free text",
  "terms": [
    {
      "term": 1,
      "weeks": [
        { "week": 1, "kind": "lesson", "topics": [
          { "title": "Whole numbers: counting and place value",
            "subtopics": ["Counting in millions, billions and trillions", "Place value of digits"] }
        ] },
        { "week": 6, "kind": "midterm_break", "topics": [] },
        { "week": 12, "kind": "revision", "topics": [] },
        { "week": 13, "kind": "exam", "topics": [] }
      ]
    }
  ]
}
```

**Standard term pattern** (used by every file so far): weeks 1–5 `lesson`, week 6 `midterm_break`, weeks 7–11 `lesson`, week 12 `revision`, week 13 `exam` — 10 lesson weeks per term.

## Loading into the database

```
node scripts/validate-curriculum.mjs      # must print ALL VALID
node scripts/build-curriculum-seed.mjs    # writes supabase/seed/nerdc-2025/*.sql and expected.json
```

Run `00-subjects.sql` first, then the subject files. The seed can be re-run: it replaces draft topics. Before any topic is approved or has lessons or progress, the seed must be changed to leave approved topics untouched. Review notes for the current drafts: `docs/CURRICULUM_REVIEW.md`.

Rules (checked by `node scripts/validate-curriculum.mjs`):

- 3 terms, numbered 1–3; each term has weeks 1–13 in order, no gaps.
- `kind` is one of `lesson`, `revision`, `midterm_break`, `exam`.
- Each term has at least 9 `lesson` weeks.
- Every `lesson` week has at least 1 topic; every topic has a `title` and at least 2 `subtopics`.
- Non-lesson weeks have no topics.
- `status` is `draft` until a parent or teacher has reviewed the file, then `approved`.
- At least one `sources` URL.

All files start as **drafts**. They must be checked against the child's school scheme of work before lessons are written.

## Lessons

Lessons, practice questions and the topic test for one topic live in one file (format in `docs/specs/STUDY_APP.md` section 3):

```
curriculum/lessons/nerdc-2025/<class>/<CODE>/t<term>w<week>-<ord>.json    e.g. lessons/nerdc-2025/jss1/MTH/t1w1-1.json
```

`ord` is the topic's position in that week of the topic list (1 for the first topic). The file's `class_level`, `subject_code`, `term`, `week` and `ord` must agree with its path, and `topic_title` must equal the title in `curriculum/nerdc-2025/<class>/<CODE>.json`.

```
node scripts/check-lessons.mjs            # must print ALL VALID (<n> topics); also runs in CI
node scripts/build-lesson-seed.mjs        # writes supabase/seed/lessons/nerdc-2025/<class>-<CODE>.sql and expected.json
```

Rules checked by `check-lessons.mjs`: at least 1 lesson, each with a title and a non-empty body; 12–30 practice questions; exactly 10 topic test questions, all objective; objective questions have exactly 4 options starting `A `, `B `, `C `, `D ` and an answer from A–D; theory questions have a model answer; every question has an explanation; `difficulty` is 1–3 if given; lesson `ord` is a whole number from 1 to 32767 and not repeated; no question appears twice in a topic; file names have no leading zeros (`t1w1-1.json`, not `t1w01-1.json`). Nigerian names, Naira and local examples are checked by the reviewer, not by code.

Load the topic list seed first, then the lesson seed. Every lesson and question loads as a **draft**. Re-running the seed skips any topic that already has approved content; for any other topic it deletes the topic's draft and rejected lessons and questions and loads the file's version as drafts (a redraft replaces a rejected version). A parent marked as a reviewer approves or rejects a topic's drafts, a whole topic at a time, on the parent website. Children see only approved lessons and questions: drafts and rejected content are never shown.
