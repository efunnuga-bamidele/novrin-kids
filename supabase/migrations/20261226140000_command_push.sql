-- Wake the child's phone as soon as a parent queues a command. See docs/ADR/0002-instant-push.md and
-- docs/specs/DEVICE_SYNC.md section 3.6.
--
--   * After a queued command is inserted, pg_net calls the push-device edge function with {command_id}. It sends the
--     phone an FCM "sync now" data message (no command content); the phone then fetches its signed commands as usual.
--   * The project URL comes from the Vault secret 'project_url' (e.g. https://<ref>.supabase.co). Without it nothing
--     is sent and the phone keeps its normal polling.
--   * pg_net queues the request inside this transaction and sends it after commit, so a rolled-back insert sends
--     nothing. Any error here is caught: a push problem never stops a command being queued.

create extension if not exists pg_net with schema extensions;

create function private.push_command()
returns trigger
language plpgsql security definer set search_path = '' as $$
declare
  base text;
  secret text;
begin
  begin
    select s.decrypted_secret into base from vault.decrypted_secrets s where s.name = 'project_url' limit 1;
    select s.decrypted_secret into secret from vault.decrypted_secrets s where s.name = 'push_secret' limit 1;
    if coalesce(base, '') <> '' and coalesce(secret, '') <> '' then
      perform net.http_post(
        url     := rtrim(base, '/') || '/functions/v1/push-device',
        body    := jsonb_build_object('command_id', new.id),
        headers := jsonb_build_object('Content-Type', 'application/json', 'x-push-secret', secret)
      );
    end if;
  exception when others then
    raise warning 'push_command: push not sent for command % (%)', new.id, sqlstate;
  end;
  return null;
end;
$$;
revoke execute on function private.push_command() from public, anon, authenticated;

create trigger command_push
  after insert on public.command
  for each row when (new.status = 'queued')
  execute function private.push_command();
