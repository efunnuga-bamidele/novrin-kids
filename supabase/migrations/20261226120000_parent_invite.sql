-- Invite a second parent into a family by one-time code. See docs/ADR/0001-parent-invite.md.
--
--   * A parent calls create_parent_invite(): 8 random digits, valid 24 hours, single use. Only the SHA-256 hash is
--     stored, and a new code replaces the family's previous unused one.
--   * The invited person signs in with their own email and calls join_family(code, name) instead of create_family.
--     It returns a status word rather than raising, so a failed attempt is recorded for throttling (a raise would roll
--     the record back).

create table public.parent_invite (
  id          uuid primary key default gen_random_uuid(),
  family_id   uuid not null references public.family(id) on delete cascade,
  created_by  uuid references public.parent(id) on delete set null,
  code_hash   bytea not null unique,
  expires_at  timestamptz not null,
  used_at     timestamptz,
  used_by     uuid references public.parent(id) on delete set null,
  created_at  timestamptz not null default now()
);
create index parent_invite_family_idx on public.parent_invite(family_id);
alter table public.parent_invite enable row level security;   -- no policies: reached only through the functions below

-- Failed join attempts per signed-in user, for throttling (written only by join_family).
create table public.join_attempt (
  id            bigint generated always as identity primary key,
  auth_user_id  uuid not null,
  at            timestamptz not null default now()
);
create index join_attempt_user_at_idx on public.join_attempt(auth_user_id, at);
alter table public.join_attempt enable row level security;    -- no policies

-- Parent: a fresh invite code for their own family.
create function public.create_parent_invite()
returns table (code text, expires_at timestamptz)
language plpgsql security definer set search_path = '' as $$
declare
  me   public.parent%rowtype;
  c    text;
  exp  timestamptz := now() + interval '24 hours';
begin
  if (select auth.uid()) is null then raise exception 'not signed in'; end if;
  select * into me from public.parent where auth_user_id = (select auth.uid());
  if not found then raise exception 'not a parent'; end if;

  -- Serialise per family, so two parents making codes at once still leave only one live code.
  perform 1 from public.family where id = me.family_id for update;
  delete from public.parent_invite where family_id = me.family_id and used_at is null;
  c := private.random_8_digits();
  insert into public.parent_invite (family_id, created_by, code_hash, expires_at)
  values (me.family_id, me.id, extensions.digest(c, 'sha256'), exp);

  return query select c, exp;
end;
$$;

-- Signed-in user with no family: join the family that made the code.
-- Returns 'joined', 'already_parent', 'bad_name', 'bad_code' (wrong, used or expired) or 'too_many_attempts'.
create function public.join_family(p_code text, p_parent_name text)
returns text
language plpgsql security definer set search_path = '' as $$
declare
  uid   uuid := (select auth.uid());
  c     text := regexp_replace(coalesce(p_code, ''), '[\s-]', '', 'g');
  nm    text := btrim(coalesce(p_parent_name, ''));
  inv   public.parent_invite%rowtype;
  pid   uuid;
begin
  if uid is null then raise exception 'not signed in'; end if;
  -- Serialise per user, so parallel calls cannot all pass the attempt count below.
  perform pg_advisory_xact_lock(hashtextextended('join_family:' || uid::text, 0));
  -- A child device's own sign-in must never become a parent, including one whose device row has since been removed
  -- (enrol-device signs devices in as device-<id>@devices.<brand>.invalid).
  if exists (select 1 from public.device where auth_user_id = uid)
     or exists (select 1 from auth.users where id = uid and email like 'device-%@devices.%.invalid') then
    raise exception 'device accounts cannot join a family';
  end if;
  if exists (select 1 from public.parent where auth_user_id = uid) then return 'already_parent'; end if;
  if char_length(nm) < 1 or char_length(nm) > 60 then return 'bad_name'; end if;
  if (select count(*) from public.join_attempt where auth_user_id = uid and at > now() - interval '15 minutes') >= 5 then
    return 'too_many_attempts';
  end if;

  if c ~ '^\d{8}$' then
    select * into inv from public.parent_invite
     where code_hash = extensions.digest(c, 'sha256') and used_at is null and expires_at > now()
     for update;
  end if;
  if inv.id is null then
    insert into public.join_attempt (auth_user_id) values (uid);
    return 'bad_code';
  end if;

  insert into public.parent (family_id, auth_user_id, name) values (inv.family_id, uid, nm) returning id into pid;
  update public.parent_invite set used_at = now(), used_by = pid where id = inv.id;
  return 'joined';
end;
$$;

revoke execute on function public.create_parent_invite(), public.join_family(text, text) from public, anon;
grant execute on function public.create_parent_invite(), public.join_family(text, text) to authenticated;
