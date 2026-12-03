-- Class Polls
--
-- Students can vote and see aggregate results only. Individual ballots are
-- never exposed to classmates: the vote table is readable by its owner and by
-- the CR, and only the CR can call class_poll_votes() to pull the full ballot.

create table if not exists public.class_polls (
  id uuid primary key default gen_random_uuid(),
  question text not null,
  created_by uuid not null references public.profiles(id) on delete cascade,
  created_at timestamp with time zone not null default now(),
  closes_at timestamp with time zone,
  is_closed boolean not null default false,
  constraint class_polls_question_len check (char_length(btrim(question)) between 3 and 240)
);

create table if not exists public.class_poll_options (
  id uuid primary key default gen_random_uuid(),
  poll_id uuid not null references public.class_polls(id) on delete cascade,
  label text not null,
  position integer not null default 0,
  constraint class_poll_options_label_len check (char_length(btrim(label)) between 1 and 160),
  constraint class_poll_options_id_poll_key unique (id, poll_id)
);

create table if not exists public.class_poll_votes (
  poll_id uuid not null references public.class_polls(id) on delete cascade,
  option_id uuid not null,
  user_id uuid not null references public.profiles(id) on delete cascade,
  created_at timestamp with time zone not null default now(),
  primary key (poll_id, user_id),
  constraint class_poll_votes_option_fkey
    foreign key (option_id, poll_id)
    references public.class_poll_options(id, poll_id)
    on delete cascade
);

create index if not exists class_poll_options_poll_idx
  on public.class_poll_options(poll_id, position, id);
create index if not exists class_poll_votes_poll_idx
  on public.class_poll_votes(poll_id);
create index if not exists class_poll_votes_option_idx
  on public.class_poll_votes(option_id);

alter table public.class_polls enable row level security;
alter table public.class_poll_options enable row level security;
alter table public.class_poll_votes enable row level security;

drop policy if exists "Polls are readable by signed-in students" on public.class_polls;
create policy "Polls are readable by signed-in students"
  on public.class_polls for select
  to authenticated
  using (true);

drop policy if exists "Only the CR can manage polls" on public.class_polls;
create policy "Only the CR can manage polls"
  on public.class_polls for all
  to authenticated
  using (auth.uid() = '953bb1d4-b22e-4458-b618-d8d0d8681231'::uuid)
  with check (auth.uid() = '953bb1d4-b22e-4458-b618-d8d0d8681231'::uuid);

drop policy if exists "Poll options are readable by signed-in students" on public.class_poll_options;
create policy "Poll options are readable by signed-in students"
  on public.class_poll_options for select
  to authenticated
  using (true);

drop policy if exists "Only the CR can manage poll options" on public.class_poll_options;
create policy "Only the CR can manage poll options"
  on public.class_poll_options for all
  to authenticated
  using (auth.uid() = '953bb1d4-b22e-4458-b618-d8d0d8681231'::uuid)
  with check (auth.uid() = '953bb1d4-b22e-4458-b618-d8d0d8681231'::uuid);

-- A student may read only their own ballot; the CR may read every ballot.
-- There are deliberately no INSERT/UPDATE policies: votes go through the
-- security-definer function below so the poll's open state is always checked.
drop policy if exists "Students read their own ballot, CR reads all" on public.class_poll_votes;
create policy "Students read their own ballot, CR reads all"
  on public.class_poll_votes for select
  to authenticated
  using (
    user_id = auth.uid()
    or auth.uid() = '953bb1d4-b22e-4458-b618-d8d0d8681231'::uuid
  );

create or replace function public.class_poll_list()
returns table(
  poll_id uuid,
  question text,
  poll_created_at timestamp with time zone,
  closes_at timestamp with time zone,
  is_closed boolean,
  total_votes bigint,
  my_option_id uuid,
  options jsonb,
  creator_name text,
  creator_is_cr boolean,
  can_manage boolean
)
language plpgsql
security definer
set search_path to ''
as $function$
declare
  cr uuid := '953bb1d4-b22e-4458-b618-d8d0d8681231'::uuid;
begin
  if auth.uid() is null then
    raise exception 'Please sign in first';
  end if;

  return query
  select
    p.id,
    p.question,
    p.created_at,
    p.closes_at,
    (p.is_closed or (p.closes_at is not null and p.closes_at <= now())),
    (
      select count(*)
      from public.class_poll_votes as v
      where v.poll_id = p.id
    ),
    (
      select v.option_id
      from public.class_poll_votes as v
      where v.poll_id = p.id and v.user_id = auth.uid()
    ),
    (
      select coalesce(
        jsonb_agg(
          jsonb_build_object(
            'id', o.id,
            'label', o.label,
            'votes', (
              select count(*)
              from public.class_poll_votes as v2
              where v2.poll_id = p.id and v2.option_id = o.id
            )
          )
          order by o.position, o.id
        ),
        '[]'::jsonb
      )
      from public.class_poll_options as o
      where o.poll_id = p.id
    ),
    case
      when p.created_by = cr then coalesce(nullif(btrim(pr.display_name), ''), 'CR')
      else null
    end,
    (p.created_by = cr),
    (auth.uid() = cr)
  from public.class_polls as p
  left join public.profiles as pr on pr.id = p.created_by
  order by
    (p.is_closed or (p.closes_at is not null and p.closes_at <= now())) asc,
    p.created_at desc;
end;
$function$;

create or replace function public.class_poll_vote(p_poll_id uuid, p_option_id uuid)
returns jsonb
language plpgsql
security definer
set search_path to ''
as $function$
declare
  v_poll public.class_polls;
begin
  if auth.uid() is null then
    raise exception 'Please sign in first';
  end if;

  select * into v_poll
  from public.class_polls
  where id = p_poll_id
  for update;

  if not found then
    raise exception 'That poll no longer exists';
  end if;

  if v_poll.is_closed or (v_poll.closes_at is not null and v_poll.closes_at <= now()) then
    raise exception 'This poll has ended';
  end if;

  if not exists (
    select 1
    from public.class_poll_options
    where id = p_option_id and poll_id = p_poll_id
  ) then
    raise exception 'That option does not belong to this poll';
  end if;

  insert into public.class_poll_votes (poll_id, option_id, user_id)
  values (p_poll_id, p_option_id, auth.uid())
  on conflict (poll_id, user_id)
  do update set option_id = excluded.option_id, created_at = now();

  return jsonb_build_object('ok', true);
end;
$function$;

create or replace function public.class_poll_create(p_question text, p_options text[])
returns uuid
language plpgsql
security definer
set search_path to ''
as $function$
declare
  cr uuid := '953bb1d4-b22e-4458-b618-d8d0d8681231'::uuid;
  v_poll_id uuid;
  v_label text;
  v_labels text[] := '{}';
  i integer;
begin
  if auth.uid() is null then
    raise exception 'Please sign in first';
  end if;

  if auth.uid() <> cr then
    raise exception 'Only the CR can create class polls';
  end if;

  p_question := btrim(coalesce(p_question, ''));

  if char_length(p_question) < 3 then
    raise exception 'Write a poll question';
  end if;

  if char_length(p_question) > 240 then
    raise exception 'The poll question is too long';
  end if;

  if p_options is null then
    raise exception 'Add at least two options';
  end if;

  foreach v_label in array p_options loop
    v_label := btrim(coalesce(v_label, ''));
    if v_label = '' then continue; end if;
    if v_label = any(v_labels) then continue; end if;
    if char_length(v_label) > 160 then
      raise exception 'An option is too long';
    end if;
    v_labels := array_append(v_labels, v_label);
  end loop;

  if coalesce(array_length(v_labels, 1), 0) < 2 then
    raise exception 'Add at least two options';
  end if;

  if array_length(v_labels, 1) > 6 then
    raise exception 'A poll can have at most 6 options';
  end if;

  insert into public.class_polls (question, created_by)
  values (p_question, auth.uid())
  returning id into v_poll_id;

  for i in 1..array_length(v_labels, 1) loop
    insert into public.class_poll_options (poll_id, label, position)
    values (v_poll_id, v_labels[i], i - 1);
  end loop;

  return v_poll_id;
end;
$function$;

create or replace function public.class_poll_set_closed(p_poll_id uuid, p_closed boolean)
returns jsonb
language plpgsql
security definer
set search_path to ''
as $function$
declare
  cr uuid := '953bb1d4-b22e-4458-b618-d8d0d8681231'::uuid;
begin
  if auth.uid() is null then
    raise exception 'Please sign in first';
  end if;

  if auth.uid() <> cr then
    raise exception 'Only the CR can end class polls';
  end if;

  update public.class_polls
  set is_closed = p_closed,
      closes_at = case when p_closed then closes_at else null end
  where id = p_poll_id;

  if not found then
    raise exception 'That poll no longer exists';
  end if;

  return jsonb_build_object('ok', true, 'is_closed', p_closed);
end;
$function$;

create or replace function public.class_poll_votes(p_poll_id uuid)
returns table(
  voter_id uuid,
  display_name text,
  voter_email text,
  option_id uuid,
  option_label text,
  voted_at timestamp with time zone
)
language plpgsql
security definer
set search_path to ''
as $function$
declare
  cr uuid := '953bb1d4-b22e-4458-b618-d8d0d8681231'::uuid;
begin
  if auth.uid() is null then
    raise exception 'Please sign in first';
  end if;

  if auth.uid() <> cr then
    raise exception 'Only the CR can pull poll votes';
  end if;

  return query
  select
    v.user_id,
    coalesce(
      nullif(
        case
          when lower(btrim(coalesce(pr.display_name, ''))) = 'student' then ''
          else btrim(coalesce(pr.display_name, ''))
        end,
        ''
      ),
      nullif(split_part(coalesce(pr.email, ''), '@', 1), ''),
      'Student'
    ),
    pr.email,
    v.option_id,
    o.label,
    v.created_at
  from public.class_poll_votes as v
  join public.class_poll_options as o
    on o.id = v.option_id and o.poll_id = v.poll_id
  left join public.profiles as pr on pr.id = v.user_id
  where v.poll_id = p_poll_id
  order by o.position, v.created_at;
end;
$function$;

revoke all on function public.class_poll_list() from public, anon;
revoke all on function public.class_poll_vote(uuid, uuid) from public, anon;
revoke all on function public.class_poll_create(text, text[]) from public, anon;
revoke all on function public.class_poll_set_closed(uuid, boolean) from public, anon;
revoke all on function public.class_poll_votes(uuid) from public, anon;

grant execute on function public.class_poll_list() to authenticated;
grant execute on function public.class_poll_vote(uuid, uuid) to authenticated;
grant execute on function public.class_poll_create(text, text[]) to authenticated;
grant execute on function public.class_poll_set_closed(uuid, boolean) to authenticated;
grant execute on function public.class_poll_votes(uuid) to authenticated;

notify pgrst, 'reload schema';
