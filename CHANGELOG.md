# Changelog

All notable changes to Novrin. Versions follow the release tags (`vX.Y.Z`).

## v0.4.0 (unreleased)

### Parents
- Website: **Invite a parent**. Settings lists the family's parents and makes a one-time 8-digit code (24 hours, used
  once). The other parent signs in with their own email and chooses **Join a family** on the first screen, so both
  see and manage every child. Codes are stored hashed; 5 wrong codes in 15 minutes blocks more tries; a child device's sign-in can never join. Database checks:
  `supabase/tests/parent_invite.sql`. See
  `docs/ADR/0001-parent-invite.md`. **Needs applying once**: migration `20261226120000_parent_invite.sql`.

### Instant commands
- Server: when a parent queues a command, the child's phone gets an FCM "sync now" push and runs it within seconds
  instead of at its next poll (up to 15 minutes on mobile data). The push carries no command content; polling stays as
  the fallback. See `docs/ADR/0002-instant-push.md`. Checks: `supabase/functions/push-device/decide.test.ts`,
  `supabase/tests/command_push.sql`. **Needs once**: migration `20261226140000_command_push.sql`;
  `supabase functions deploy push-device --no-verify-jwt`; the edge function secret `FCM_SERVICE_ACCOUNT` (the Firebase
  service-account JSON); a Vault secret `project_url` set to the project URL (`https://<ref>.supabase.co`); and one
  random value stored twice, as the Vault secret `push_secret` and the edge function secret `PUSH_SECRET` (calls
  without it are refused).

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
