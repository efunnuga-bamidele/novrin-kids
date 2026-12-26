# ADR 0001: Novrin Study is a separate Android app, fed and guarded by Novrin Kids

*Status: accepted, 26 December 2026.*

## Context

The children need lessons, practice and topic tests on their phones, working offline. The parent chose a
**separate app** rather than adding the study screens to Novrin Kids, so study changes can ship without
touching the control app, which runs as Device Owner on phones that cannot be factory reset.

## Decision

1. **Novrin Study** is a new Android module (`apps/android/study`, package `org.novrin.study`), signed
   with the same release key as Novrin Kids and shipped in the same GitHub Release.
2. **Novrin Kids installs, updates and protects it.** It installs the APK with its existing
   PackageInstaller self-update code after the same SHA-256 check. It blocks uninstalling Novrin Study
   (`setUninstallBlocked`) and treats it as a **Study** app, which is always allowed during study modes.
3. **Novrin Study has no Supabase account and no internet permission.** Everything goes through Novrin
   Kids over a bound service protected by a `signature`-level permission, so only apps signed with our key
   can call it:
   - read the child's profile (first name, class, chosen subjects, term calendar);
   - read **approved** lessons and questions for the child's class;
   - write study records (attempts, topic progress, study sessions, "This looks wrong" reports). Novrin
     Kids queues these in its existing sync.
4. **Earned time stays in Novrin Kids**, which applies SHARED_RULES §2 to the study sessions it receives.
   A fake Study app could not report sessions, because it would not carry our signature.
5. **Content lives in the database tables that already exist** (`topic`, `lesson`, `question`). It is
   drafted in the repo as JSON, turned into seed SQL by a script (as the topic lists are today), and loaded
   with status `draft`. Children's devices can only read `approved` rows (current row-level security).

6. **Windows gets the same design**: a Novrin Study WPF app that talks only to the Novrin Agent service
   over a `NovrinStudy` named pipe which accepts only the installed executable. Grading and session timing
   happen in the service on both platforms, never in the study app.

## Consequences

- One new database migration (listed in `docs/specs/STUDY_APP.md` §5) so parents can read drafts and
  approve or reject them. It must be approved by the parent before it is applied.
- Two APKs to keep in step. Novrin Study checks the service's version and shows "Please wait, Novrin is
  updating" if Novrin Kids is too old.
- Novrin Study can be released alone in a later version without changing Novrin Kids' behaviour.
- Topic progress uses the existing `topic_progress` and `attempt` tables, so the parent's reports work
  without new tables.

## Options considered

| Option | Why not chosen |
|---|---|
| Study screens inside Novrin Kids | The parent chose a separate app. |
| Study app with its own Supabase sign-in | A second device account to link, and earned time could be forged by any app that has the token. |
| Web study app | Offline use is less reliable; focus mode and earned time are harder to tie to the phone's controls. |
