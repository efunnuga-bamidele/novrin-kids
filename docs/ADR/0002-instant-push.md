# ADR 0002: Wake the child's phone with a push when a parent queues a command

Status: accepted, 2026-12-26

## Context

A child's device only sees a new command when it next syncs: every 60 s on Wi-Fi, every 15 minutes on mobile data
(`docs/specs/DEVICE_SYNC.md` section 3). A parent who taps Lock can wait up to 15 minutes, and parents reported it as
"no response". `public.device.push_token` existed but nothing sent to it.

## Decision

- Migration `20261226140000_command_push.sql`: an AFTER INSERT trigger on `public.command`, only for `status = 'queued'`,
  runs `private.push_command()` (security definer, not callable by the apps). It reads the project URL from the Vault
  secrets `project_url` and `push_secret` and queues `net.http_post` (pg_net) to `/functions/v1/push-device` with
  `{command_id}` and the header `x-push-secret`. A missing secret means no call. Every error is caught, so a push problem never stops a command being queued. pg_net sends after commit,
  so the function sees the committed row and a rolled-back insert sends nothing.
- Edge function `push-device` (verify_jwt off, service role): refuses (401) any call whose `x-push-secret` does not
  match its `PUSH_SECRET` secret (SHA-256 digests compared in constant time), so only the database can trigger pushes. It
  reads the command and its device and sends only when the
  command is still queued, at most 2 minutes old, and the device is active with a push token. It then sends an FCM HTTP v1
  data message `{kind: "sync"}`, Android priority HIGH, TTL 120 s, collapse key `sync`, using a Google OAuth token made
  from the `FCM_SERVICE_ACCOUNT` secret (RS256 JWT with WebCrypto, cached until 5 minutes before expiry). A token FCM
  reports dead (404, `UNREGISTERED`, `INVALID_ARGUMENT` about the token) is cleared; other failures answer 502 and are
  not retried. Every accepted call that sends nothing answers the same `{ok: true}`; the reason goes to the function log.
- The push carries no command content. The phone still fetches and verifies its HMAC-signed commands, so a forged or
  repeated push can only cause an extra sync. That is why the function needs no caller authentication.
- Polling stays unchanged as the fallback.
- Checks: `supabase/functions/push-device/decide.test.ts` (node:test, in the `backend` workflow) and
  `supabase/tests/command_push.sql` (psql, on a scratch database).

## Alternatives considered

- Supabase Realtime on the phone: a long-lived socket costs battery and data on mobile and is closed when Android
  dozes; FCM high-priority messages are delivered through doze.
- Putting the command in the push: it would need its own signature and expiry checks on a second path, and FCM payloads
  are visible to Google. A content-free wake-up keeps one path for commands.
- Calling FCM from the parent app: the service-account key would have to be on every parent's phone.
- Retries or a queue: the phone's polling already covers a lost push.

## Not done yet

- Novrin Kids for Android registering an FCM token, sending it as `p_push_token` in the heartbeat, and syncing on `{kind: "sync"}`.
- Windows has no FCM; it keeps polling.
