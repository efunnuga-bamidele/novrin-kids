-- Novrin Study: a parent reviews drafted lessons and questions before children see them
-- (docs/specs/STUDY_APP.md section 5). Prepared, not applied until approved.
-- Nothing is removed and no existing row changes: new columns have defaults or are null.

-- 1. Reviewers. Set once by the project owner in the SQL editor:
--      update public.parent set can_review = true where auth_user_id = '<your auth user id>';
alter table public.parent add column can_review boolean not null default false;

-- Parents may update their own parent row ("parents update own name"), so without this guard any parent
-- could make themselves a reviewer. Only roles other than the API roles (SQL editor, service role) may change it.
create function private.guard_parent_can_review()
returns trigger language plpgsql set search_path = '' as $$
begin
  if new.can_review is distinct from old.can_review and current_user in ('anon', 'authenticated') then
    raise exception 'can_review can only be changed by the project owner';
  end if;
  return new;
end;
$$;
create trigger parent_can_review_guard before update of can_review on public.parent
  for each row execute function private.guard_parent_can_review();

-- security definer so policies can look up the caller's parent row without recursive RLS checks.
create function private.is_reviewer()
returns boolean language sql stable security definer set search_path = '' as $$
  select exists (
    select 1 from public.parent p
    where p.auth_user_id = (select auth.uid()) and p.can_review
  );
$$;
revoke execute on function private.is_reviewer() from public, anon;
grant execute on function private.is_reviewer() to authenticated;

-- 2. The reason for a rejection.
alter table public.lesson   add column review_note text;
alter table public.question add column review_note text;
-- The question's position in the lesson file: practice 1..n, topic test 101..110 (set by the lesson seed).
alter table public.question add column ord smallint not null default 0;

-- 3. Reviewers read every lesson and question, whatever its status. Status and review_note change only
--    through review_topic below: there are still no update policies on these tables.
create policy "reviewers read all" on public.lesson   for select to authenticated using (private.is_reviewer());
create policy "reviewers read all" on public.question for select to authenticated using (private.is_reviewer());

-- Approve or reject the DRAFT lessons and questions of one topic at once. Rows already approved or rejected
-- are never changed, so approving a redraft cannot re-publish a rejected version (the lesson seed deletes
-- rejected rows when it loads a redraft). Approving also approves the topic; topic.status has no 'rejected'
-- value, so a rejection sets it back to 'draft'.
create function public.review_topic(p_topic uuid, p_decision text, p_note text)
returns void language plpgsql security definer set search_path = '' as $$
declare
  n_practice integer;
  n_test integer;
begin
  if not private.is_reviewer() then raise exception 'not a reviewer'; end if;
  if p_decision is null or p_decision not in ('approved', 'rejected') then
    raise exception 'decision must be approved or rejected';
  end if;
  if not exists (select 1 from public.lesson where topic_id = p_topic and status = 'draft') then
    raise exception 'topic not found or has no draft lessons';
  end if;
  if p_decision = 'approved' then
    select count(*) filter (where not is_topic_test), count(*) filter (where is_topic_test)
      into n_practice, n_test
      from public.question where topic_id = p_topic and status = 'draft';
    if n_practice < 12 or n_test <> 10 then
      raise exception 'cannot approve: the draft has % practice questions (need at least 12) and % topic test questions (need exactly 10)',
        n_practice, n_test;
    end if;
  end if;

  update public.lesson   set status = p_decision, review_note = p_note where topic_id = p_topic and status = 'draft';
  update public.question set status = p_decision, review_note = p_note where topic_id = p_topic and status = 'draft';
  update public.topic set status = case when p_decision = 'approved' then 'approved' else 'draft' end where id = p_topic;
end;
$$;
revoke execute on function public.review_topic(uuid, text, text) from public, anon;
grant execute on function public.review_topic(uuid, text, text) to authenticated;

-- 4. "This looks wrong" from Novrin Study reaches the parent's Requests page. Same constraint as
--    20261212200200_records_and_controls.sql, plus 'content_report'. Dropped without "if exists" so a different
--    name fails loudly instead of leaving the old check in place.
alter table public.request drop constraint request_kind_check;
alter table public.request add constraint request_kind_check
  check (kind in ('more_time','install_app','skip_topic','more_data','reply_whatsapp','content_report'));
