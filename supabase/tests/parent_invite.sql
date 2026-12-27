-- Database checks for invite-a-parent (migration 20261226120000_parent_invite.sql, docs/ADR/0003-parent-invite.md).
-- Run on an empty scratch database (it creates Supabase stand-ins for auth and roles), from the repository root:
--   createdb invtest && psql -X -q -d invtest -f supabase/tests/parent_invite.sql && dropdb invtest
-- Every check prints "ok ..." or stops with an error. Not covered: parallel calls racing the attempt limit.
\set ON_ERROR_STOP 1
-- Supabase stand-ins
do $$ begin create role anon nologin; exception when duplicate_object then null; end $$;
do $$ begin create role authenticated nologin; exception when duplicate_object then null; end $$;
create schema auth; create schema extensions;
create extension pgcrypto schema extensions;
create table auth.users (id uuid primary key, email text);
create function auth.uid() returns uuid language sql stable as $$ select nullif(current_setting('test.uid', true), '')::uuid $$;
grant usage on schema auth, extensions to authenticated, anon;
grant execute on all functions in schema auth to authenticated, anon;
create function public.expect(got text, want text, what text) returns void language plpgsql as $$
begin
  if got is distinct from want then raise exception 'FAIL %: got %, want %', what, got, want; end if;
  raise notice 'ok %', what;
end; $$;
grant execute on function public.expect(text, text, text) to authenticated, anon;
\ir ../migrations/20261212200000_curriculum.sql
\ir ../migrations/20261212200100_family.sql
\ir ../migrations/20261212200300_private_helpers.sql
create function private.random_8_digits()
returns text language plpgsql volatile set search_path = '' as $$
declare v bigint;
begin
  loop
    v := ('x' || encode(extensions.gen_random_bytes(4), 'hex'))::bit(32)::bigint;
    exit when v < 4200000000;
  end loop;
  return lpad((v % 100000000)::text, 8, '0');
end; $$;
\ir ../migrations/20261226120000_parent_invite.sql

insert into auth.users values ('00000000-0000-0000-0000-00000000000a'), ('00000000-0000-0000-0000-00000000000b'),
  ('00000000-0000-0000-0000-00000000000c'), ('00000000-0000-0000-0000-00000000000d');
grant select on public.parent to authenticated;
set role authenticated;

-- A creates a family and an invite
set test.uid = '00000000-0000-0000-0000-00000000000a';
select public.create_family('Fam', 'A') as fam \gset
select code, expires_at > now() + interval '23 hours' as ok24 from public.create_parent_invite() \gset
select public.expect(:'ok24', 't', 'code lasts 24 hours');

-- anon and direct table access are refused
do $$ begin perform 1 from public.parent_invite; raise exception 'FAIL table readable'; exception when insufficient_privilege then raise notice 'ok invite table not readable'; end $$;

-- B: bad name, bad code, then join (with spaces/dash in the code)
set test.uid = '00000000-0000-0000-0000-00000000000b';
select public.join_family(:'code', '   ') as r \gset
select public.expect(:'r', 'bad_name', 'blank name refused');
select public.join_family('12345678', 'B') as r \gset
select public.expect(:'r', 'bad_code', 'wrong code refused');
select public.join_family(substr(:'code',1,4) || ' - ' || substr(:'code',5), '  Daddy B ') as r \gset
select public.expect(:'r', 'joined', 'joins with a spaced, dashed code');
select (select family_id from public.parent where auth_user_id = auth.uid()) = :'fam'::uuid as same_family \gset
select public.expect(:'same_family', 't', 'joined the inviting family');
select public.join_family(:'code', 'B') as r \gset
select public.expect(:'r', 'already_parent', 'a parent cannot join again');

-- C: the used code is refused
set test.uid = '00000000-0000-0000-0000-00000000000c';
select public.join_family(:'code', 'C') as r \gset
select public.expect(:'r', 'bad_code', 'used code refused');

-- A new code replaces the old unused one
set test.uid = '00000000-0000-0000-0000-00000000000a';
select code as c1 from public.create_parent_invite() \gset
select code as c2 from public.create_parent_invite() \gset
set test.uid = '00000000-0000-0000-0000-00000000000c';
select public.join_family(:'c1', 'C') as r \gset
select public.expect(:'r', 'bad_code', 'replaced code refused');

-- Expired code
reset role;
update public.parent_invite set expires_at = now() - interval '1 second' where used_at is null;
set role authenticated;
select public.join_family(:'c2', 'C') as r \gset
select public.expect(:'r', 'bad_code', 'expired code refused');

-- Throttle: C has 2 failures; 3 more then locked out even with a valid code
select public.expect(public.join_family('00000000', 'C'), 'bad_code', '4th wrong code'), public.expect(public.join_family('00000001', 'C'), 'bad_code', '5th wrong code');
set test.uid = '00000000-0000-0000-0000-00000000000a';
select code as c3 from public.create_parent_invite() \gset
set test.uid = '00000000-0000-0000-0000-00000000000c';
select public.join_family(:'c3', 'C') as r \gset
select public.expect(:'r', 'too_many_attempts', 'blocked after 5 wrong codes');

-- D (fresh) can use it; a parent who is not signed in is refused
set test.uid = '00000000-0000-0000-0000-00000000000d';
select public.join_family(:'c3', 'D') as r \gset
select public.expect(:'r', 'joined', 'another person can use a fresh code');
set test.uid = '';
do $$ begin perform public.create_parent_invite(); raise exception 'FAIL signed-out invite'; exception when raise_exception then
  if sqlerrm like 'FAIL%' then raise; end if; raise notice 'ok signed-out user refused'; end $$;
reset role;
select public.expect((select count(*)::text from public.parent where family_id = :'fam'::uuid), '3', 'three parents in the family');
select public.expect((select count(*)::text from public.parent_invite where encode(code_hash,'escape') ~ '^\d{8}$'), '0', 'no code stored in plain text');
-- Two codes in a row leave only one live code
set role authenticated;
set test.uid = '00000000-0000-0000-0000-00000000000a';
select public.create_parent_invite(); select public.create_parent_invite();
reset role;
select public.expect((select count(*)::text from public.parent_invite where used_at is null), '1', 'one live code per family');
-- A child device's sign-in cannot join
insert into auth.users values ('00000000-0000-0000-0000-0000000000ee');
insert into public.curriculum_version values ('T', 'Test') on conflict do nothing;
insert into public.class_level values ('T1', 'Test', 'JSS', 99) on conflict do nothing;
insert into public.child (family_id, name, profile_type, current_class_level, curriculum_id) select :'fam'::uuid, 'Kid', 'senior', (select code from public.class_level limit 1), (select id from public.curriculum_version limit 1);
insert into public.device (child_id, platform, auth_user_id) select id, 'android', '00000000-0000-0000-0000-0000000000ee' from public.child limit 1;
set role authenticated;
set test.uid = '00000000-0000-0000-0000-0000000000ee';
do $$ begin perform public.join_family('12345678', 'Phone'); raise exception 'FAIL device joined'; exception when raise_exception then
  if sqlerrm like 'FAIL%' then raise; end if; raise notice 'ok device sign-in refused'; end $$;
reset role;
-- ...and so is a device sign-in whose device row was removed
insert into auth.users values ('00000000-0000-0000-0000-0000000000ef', 'device-0001@devices.novrin.invalid');
set role authenticated;
set test.uid = '00000000-0000-0000-0000-0000000000ef';
do $$ begin perform public.join_family('12345678', 'Old phone'); raise exception 'FAIL old device joined'; exception when raise_exception then
  if sqlerrm like 'FAIL%' then raise; end if; raise notice 'ok removed device sign-in refused'; end $$;
reset role;
set role anon;
do $$ begin perform public.join_family('1','x'); raise exception 'FAIL anon'; exception when insufficient_privilege then raise notice 'ok anon refused'; end $$;
