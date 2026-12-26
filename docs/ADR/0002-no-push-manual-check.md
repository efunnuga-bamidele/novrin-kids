# ADR 0002: No push to the child's phone; a pull-down check instead

Status: accepted, 2026-12-26

## Context

A parent's command (lock, unlock, new rules) reached the child's phone only when the phone next synced: every 60 s on
Wi-Fi, every 15 minutes otherwise (`docs/specs/DEVICE_SYNC.md` section 3). On mobile data, or while Android holds the
phone asleep, a command could take up to about 15 minutes. Instant push through Firebase Cloud Messaging was built and
then removed at the owner's request: no Firebase account, SDK or Google service dependency in Novrin.

## Decision

- No Firebase and no other push service. `p_push_token` stays null.
- Commands reach the phone by:
  - the 15-minute WorkManager job (unchanged);
  - the 60 s loop while on Wi-Fi (unchanged);
  - SMS commands from a parent's number for urgent cases (SHARED_RULES 1.3), which work without internet;
  - a new pull-down "check now" on the Novrin Kids status screen: one sync through WorkManager, started at once. It
    uses its own unique job with `ExistingWorkPolicy.KEEP`, so a second pull joins a check already running and never
    cancels it. The screen shows "Last checked HH:mm" (the last sync that reached the server) and, after a pull,
    "Up to date" or "No internet — try again". A released phone starts nothing.
- No foreground service and no shorter schedule: both cost battery and data on the child's phone.

## Consequences

- On mobile data or while the phone is asleep, a command can take up to about 15 minutes, unless someone pulls down the
  status screen or the parent sends it by SMS.

## Alternatives considered

- Firebase Cloud Messaging: near-instant, but declined by the owner (third-party dependency and account).
- Polling every 3 minutes in the background: Android limits periodic work to 15 minutes; a faster loop needs a
  foreground service with a permanent notification, or is stretched by Doze anyway.
