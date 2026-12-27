# Changelog

All notable changes to Novrin. Versions follow the release tags (`vX.Y.Z`).

## v0.5.0 (unreleased)

### Novrin Study (new app, phones and laptops)
- **Novrin Study** is a separate app for lessons, practice and topic tests, installed and protected by Novrin Kids on
  Android and shipped with Novrin Kids for Windows (opened from the tray: right-click, **Study**). Design:
  `docs/ADR/0001-novrin-study-separate-app.md` and `docs/specs/STUDY_APP.md`.
- **Lessons for JSS1 and JSS2**, term 1 weeks 1-5, in every subject (120 topics: notes, worked examples, 15 practice
  questions and a 10-question topic test each), following the NERDC 2025 curriculum. Every topic was checked by a
  separate reviewer for wrong answers, facts, safety and fairness to every religion and region. The lessons ship
  inside the apps and work offline once the device has synced once (on Wi-Fi or mobile data): every topic for the child's class is visible without
  loading anything into the database (a parent can still hide a whole subject). Migration
  `20261227100000_content_review.sql` was applied on 26 December 2026.
- Earning screen time by studying: minutes studied on the first pass of the day, +10 the first time a topic is mastered
  (score 60 or more), at most 3 topic-test tries a day, one open study session per child. The same rules on Android
  and Windows, with topic progress merged on the server.

### Updates
- Novrin Kids' status screen shows its version and a **Check for updates** button that checks at once and says the
  result in plain words (at most one check every 2 minutes). It is the same check as the hourly one, on any network.
  Novrin Parent's **Check for updates** stays in Settings (v0.4.1).
- Novrin Kids makes sure its hourly update check is scheduled on every background sync, so phones that block start-up
  broadcasts (Xiaomi without Autostart) still update.
- Pulling down the status screen again and again no longer uses up GitHub's 60-an-hour limit for the home (which made
  the hourly update check and Novrin Parent fail on the same Wi-Fi): the pull-down and **Check for updates** share one
  2-minute cooldown for update checks. The pull-down still checks for the parent's commands at once, every time.
- Decision records: the invite-a-parent ADR is now `docs/ADR/0003-parent-invite.md` (two ADRs were numbered 0001).

### Linking a device
- `enrol-device`: a device that retries its setup within 5 minutes now gets its own sign-in email back, so it can sign
  in (before, it was given a new email that did not match). Already deployed.

### Windows
- Install guide: how to create the child's Standard account during install, and why the password must be typed in the
  same window (not through `powershell -File`).

## v0.4.1 (2026-12-26)

### Parents
- Website: **Invite a parent**. Settings lists the family's parents and makes a one-time 8-digit code (24 hours, used
  once). The other parent signs in with their own email and chooses **Join a family** on the first screen, so both
  see and manage every child. Codes are stored hashed; 5 wrong codes in 15 minutes blocks more tries; a child device's sign-in can never join. Database checks:
  `supabase/tests/parent_invite.sql`. See
  `docs/ADR/0003-parent-invite.md`. **Needs applying once**: migration `20261226120000_parent_invite.sql`.
- Novrin Parent (Android): **Invite a parent** in Settings (Share or Copy the code) and **Join a family** on the
  first screen for a parent who has no family yet.

### Novrin Parent updates
- Novrin Parent (Android) checks for an update every time it opens or comes back to the front, on any network
  including mobile data (no Wi-Fi-only rule, no once-a-day limit). Automatic checks are at most one every 10 minutes,
  to stay under GitHub's limit of 60 unauthenticated requests an hour. Settings has **Check for updates**, which checks
  at once and says "Checking…", "You have the latest version (vX.Y.Z)", "Update vX.Y.Z available" (then the usual
  download and install), or "Couldn't check — no internet". The checksum check and Android's install confirmation are
  unchanged. Checks: `apps/android/parent/src/test/kotlin/org/novrin/parent/update/UpdateLogicTest.kt`.

### Child's phone (Novrin Kids)
- Pull down the status screen to check for the parent's commands now; it shows "Last checked HH:mm" and "Up to date"
  or "No internet — try again". No push: see `docs/ADR/0002-no-push-manual-check.md`.
- Updates on any network, Wi-Fi or mobile data: the phone checks for a new release every hour (was once a day, on
  Wi-Fi only), after each restart or enrolment, and on every pull down of the status screen. Phones that already had
  the daily Wi-Fi check move to the hourly one by themselves. The SHA-256 check and the Device Owner silent install
  are unchanged.

## v0.4.0 (2026-12-26)

### Linking a device
- Website and Novrin Parent: "Add a device" reuses a device that is still waiting and renews its code. The code is shown as
  `1234 5678` with a countdown, an "Expired" state, "Get a new code", Copy, and a "Linked" state once the device joins.
  Windows shows the one install line to copy.
- Plain-English error messages for every way linking can fail, on the website, in Novrin Parent, on the phone and in
  the Windows installer.
- `enrol-device` edge function: reads everything before acting, survives a lost reply (a retry within 5 minutes gets the
  same device back), counts failed attempts safely, and gives each attempt its own device sign-in. Its rules are unit
  tested in the new `backend` workflow. **Needs deploying once**: `supabase functions deploy enrol-device --no-verify-jwt`.
- Novrin Parent: after "Add a device" from a child's page, Back returns to that child.

### Child's phone (Novrin Kids)
- SMS STATUS reply to a parent's number, rate-limited.
- Tamper alerts by SMS to the parents (wrong codes, bad signatures), queued and retried, old ones dropped, late ones
  say when they happened.
- Mobile-data warning at 80% and when used up, saying when data comes back.
- Ask to install: the child asks for an app; a parent's approval lets the child install one new app within the hour.

### Windows
- Bedtime and parent-lock screen in the child's session; while locked, every program except always-allowed ones is
  closed. Screen readers, the touch keyboard and speech stay available. The parent's account is never locked.
- Tray guardian: the tray is started again if a child ends it; tamper alerts only when it was really closed.
- Self-update from verified GitHub releases (SHA-256 checked), with health check, rollback, and recovery after a
  restart mid-update. Laptops installed before this version need the installer run once more to get it.

### Website
- Commands and Messages pages.
