-- Database checks for the command push trigger (migration 20261226140000_command_push.sql, docs/ADR/0002-instant-push.md).
-- Run on an empty scratch database (it creates Supabase stand-ins for auth, roles, Vault and pg_net), from the
-- repository root:
--   createdb pushtest && psql -X -q -d pushtest -f supabase/tests/command_push.sql && dropdb pushtest
-- pg_net is not in plain PostgreSQL, so the migration is loaded without its "create extension pg_net" line and
-- net.http_post below records each call instead of sending it. Every check prints "ok ..." or stops with an error.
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
create schema vault;
create table vault.secret_stub (name text primary key, decrypted_secret text);
create view vault.decrypted_secrets as select name, decrypted_secret from vault.secret_stub;
create schema net;
create table net.calls (n bigint generated always as identity, url text, body jsonb, headers jsonb);
create function net.http_post(url text, body jsonb, headers jsonb) returns bigint language plpgsql as $$
declare n bigint;
begin
  if current_setting('test.http_fails', true) = 'on' then raise exception 'pg_net stand-in: failing on purpose'; end if;
  insert into net.calls (url, body, headers) values (url, body, headers) returning calls.n into n;
  return n;
end; $$;
\ir ../migrations/20261212200000_curriculum.sql
\ir ../migrations/20261212200100_family.sql
\ir ../migrations/20261212200200_records_and_controls.sql
\ir ../migrations/20261212200300_private_helpers.sql
\set push_migration `grep -v '^create extension if not exists pg_net' supabase/migrations/20261226140000_command_push.sql`
:push_migration

-- A parent with one child and an active phone; the parent queues commands through row-level security, as the apps do.
insert into auth.users values ('00000000-0000-0000-0000-00000000000a');
set test.uid = '00000000-0000-0000-0000-00000000000a';
select public.create_family('Fam', 'A') as fam \gset
insert into public.child (family_id, name, profile_type, current_class_level)
  values (:'fam', 'Kid', 'early', 'PRY1') returning id as child \gset
insert into public.device (child_id, platform, owner_status, push_token)
  values (:'child', 'android', 'active', 'tok') returning id as dev \gset
grant select, insert on public.command to authenticated;
grant select on public.device, public.parent to authenticated;
insert into vault.secret_stub values ('project_url', 'https://example.supabase.co/'), ('push_secret', 'test-push-secret');

-- 1. A queued command calls push-device once, with only its id
set role authenticated;
insert into public.command (device_id, kind, payload, signature) values (:'dev', 'lock', '{}', 'sig') returning id as cmd \gset
reset role;
select public.expect((select count(*) from net.calls)::text, '1', 'queued command: one call');
select public.expect((select url from net.calls), 'https://example.supabase.co/functions/v1/push-device', 'calls push-device');
select public.expect((select body::text from net.calls), jsonb_build_object('command_id', :'cmd'::uuid)::text, 'body is just the command id');
select public.expect((select headers->>'Content-Type' from net.calls), 'application/json', 'JSON content type');
select public.expect((select headers->>'x-push-secret' from net.calls), 'test-push-secret', 'sends the push secret');
select public.expect(has_function_privilege('authenticated', 'private.push_command()', 'execute')::text, 'false', 'apps cannot call the trigger function');

-- 2. A command that is not queued calls nothing
insert into public.command (device_id, kind, payload, signature, status) values (:'dev', 'lock', '{}', 'sig', 'done');
select public.expect((select count(*) from net.calls)::text, '1', 'non-queued command: no call');

-- 3. A failing pg_net call still lets the command be queued
set test.http_fails = 'on';
set role authenticated;
insert into public.command (device_id, kind, payload, signature) values (:'dev', 'unlock', '{}', 'sig') returning id as cmd3 \gset
reset role;
set test.http_fails = 'off';
select public.expect((select count(*) from public.command where id = :'cmd3')::text, '1', 'failing push: command still queued');
select public.expect((select count(*) from net.calls)::text, '1', 'failing push: nothing recorded');

-- 3b. Without the push_secret nothing is called and the command is still queued
delete from vault.secret_stub where name = 'push_secret';
set role authenticated;
insert into public.command (device_id, kind, payload, signature) values (:'dev', 'lock', '{}', 'sig') returning id as cmd5 \gset
reset role;
select public.expect((select count(*) from public.command where id = :'cmd5')::text, '1', 'no push_secret: command still queued');
select public.expect((select count(*) from net.calls)::text, '1', 'no push_secret: no call');

-- 4. Without the project_url secret nothing is called and the command is still queued
delete from vault.secret_stub;
set role authenticated;
insert into public.command (device_id, kind, payload, signature) values (:'dev', 'lock', '{}', 'sig') returning id as cmd4 \gset
reset role;
select public.expect((select count(*) from public.command where id = :'cmd4')::text, '1', 'no project_url: command still queued');
select public.expect((select count(*) from net.calls)::text, '1', 'no project_url: no call');
