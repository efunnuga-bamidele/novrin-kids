# ADR 0003: A second parent joins a family by one-time invite code

Status: accepted, 2026-12-26

## Context

The schema already allows several parents per family (`public.parent.family_id`), and every policy grants access by
family, so a second parent sees all children. But the only way in was `create_family`, which makes a new, empty family.
`docs/SETUP_GUIDE.md` told the second parent to "ask them to add you", with no screen to do it.

## Decision

- `create_parent_invite()` (security definer, parent only) makes 8 random digits from `private.random_8_digits()`, valid
  24 hours, single use. Only the SHA-256 hash is stored in `public.parent_invite`, which has RLS and no policies. A new
  code deletes the family's earlier unused code, so at most one is live.
- `join_family(code, name)` (security definer, signed-in user with no family) checks the hash, adds the caller to the
  inviting family and marks the code used. It locks the invite row, so two people cannot use one code.
- It returns a status word (`joined`, `already_parent`, `bad_name`, `bad_code`, `too_many_attempts`) instead of raising,
  so a failed attempt is kept in `public.join_attempt`. Five failures in 15 minutes per user blocks further tries.
  A wrong, used and expired code all read `bad_code`, so the answer does not reveal which. Calls are serialised per
  user (advisory lock) so parallel requests cannot pass the count, and per family when making codes.
- A child device's own sign-in is refused: it must never become a parent.
- Database checks: `supabase/tests/parent_invite.sql` (psql, on a scratch database).
- Website: Settings has "Parents" and "Invite a parent". Onboarding offers "Join a family" next to "Create my family".
  Novrin Parent for Android sends a user without a family to the website's onboarding, so it needs no change.

## Alternatives considered

- Invite by email address: needs an email sender for invitations and fails when the second parent signs in with another
  address. A code works over WhatsApp or SMS, like the device setup codes.
- Sharing one sign-in: no record of which parent approved or changed what.

## Not done yet

- Removing a parent from the family.
- Making an invite from inside Novrin Parent for Android (it can open the website's Settings).
