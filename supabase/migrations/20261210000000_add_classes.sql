-- ClassHub classes (cohorts)
--
-- One backend, two class spaces. Notices, assignments (stored in notices),
-- class chat, community, case studies and class polls are scoped by class_id.
-- Everything else (notes, PDFs, test papers, MCQ, AI, progress) stays shared.
--
-- Students join a class once with an invite code. The class lives on the
-- profile, never in a separate login. RLS is the security boundary.

-- ---------------------------------------------------------------------------
-- 1. Classes
-- ---------------------------------------------------------------------------
create table if not exists public.classes (
  id uuid primary key default gen_random_uuid(),
  name text not null unique,
  invite_code text not null unique,
  created_at timestamptz not null default now(),
  constraint classes_name_len check (char_length(btrim(name)) between 2 and 60),
  constraint classes_code_len check (char_length(btrim(invite_code)) between 4 and 32)
);

-- Seed the two class spaces on first run only. Codes are random; read them:
--   select name, invite_code from public.classes order by name;
-- Renaming a class is safe because this block only seeds an empty table.
do $seed$
begin
  if not exists (select 1 from public.classes) then
    insert into public.classes (name, invite_code)
    values
      ('Seniors', 'SR-' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 8))),
      ('Juniors', 'JR-' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 8)));
  end if;
end;
$seed$;

-- Nobody reads the table directly; class info goes through functions below
-- so the invite codes are never exposed.
alter table public.classes enable row level security;
revoke all on public.classes from anon, authenticated;

-- ---------------------------------------------------------------------------
-- 2. Profile -> class, helpers
-- ---------------------------------------------------------------------------
alter table public.profiles
  add column if not exists class_id uuid references public.classes(id) on delete set null;

create index if not exists profiles_class_idx on public.profiles(class_id);

-- Everyone who already has an account is in the current (senior) batch.
-- New signups get class_id = null and are asked for an invite code.
-- Guard: only backfill on the very first run. Later runs would otherwise
-- pull every not-yet-joined new student into Seniors.
do $guard$
begin
  if not exists (select 1 from public.profiles where class_id is not null) then
    update public.profiles
    set class_id = (select id from public.classes where name = 'Seniors')
    where class_id is null;
  end if;
end;
$guard$;

create or replace function public.current_class_id()
returns uuid
language sql
stable
security definer
set search_path to ''
as $function$
  select p.class_id from public.profiles p where p.id = (select auth.uid());
$function$;

create or replace function public.is_cr()
returns boolean
language sql
stable
security definer
set search_path to ''
as $function$
  select coalesce((
    select p.role = 'cr' from public.profiles p where p.id = (select auth.uid())
  ), false);
$function$;

create or replace function public.my_class()
returns jsonb
language sql
stable
security definer
set search_path to ''
as $function$
  select jsonb_build_object('id', c.id, 'name', c.name)
  from public.profiles p
  join public.classes c on c.id = p.class_id
  where p.id = (select auth.uid());
$function$;

create or replace function public.join_class(p_code text)
returns jsonb
language plpgsql
security definer
set search_path to ''
as $function$
declare
  v_class public.classes;
  v_uid uuid := auth.uid();
begin
  if v_uid is null then
    raise exception 'Please sign in first';
  end if;

  if exists (select 1 from public.profiles where id = v_uid and class_id is not null) then
    raise exception 'You are already in a class';
  end if;

  select * into v_class
  from public.classes
  where upper(btrim(invite_code)) = upper(btrim(coalesce(p_code, '')));

  if not found then
    raise exception 'That class code is not valid';
  end if;

  update public.profiles set class_id = v_class.id where id = v_uid;
  if not found then
    raise exception 'Your profile is not ready yet. Sign out and try again';
  end if;

  return jsonb_build_object('ok', true, 'class_id', v_class.id, 'class_name', v_class.name);
end;
$function$;

-- Students must not be able to edit their own class or role through the API.
-- Only the profile fields the UI edits are writable; class_id and role are
-- changed by SECURITY DEFINER functions (owner privileges), not by clients.
revoke update on public.profiles from anon, authenticated;
grant update (display_name, avatar_url, bio, status) on public.profiles to authenticated;

-- The old role guard hardcoded the original CR's user id and even blocked
-- admin SQL from promoting a CR in another class. Column-level grants are the
-- client boundary now, so drop the hardcoded trigger. The insert guard (new
-- profiles start as student) and the self-change guard stay in place.
drop trigger if exists protect_profile_role_trigger on public.profiles;

drop policy if exists "Students create their own profile" on public.profiles;
create policy "Students create their own profile"
  on public.profiles for insert
  to authenticated
  with check (
    id = (select auth.uid())
    and class_id is null
    and role = 'student'
  );

-- ---------------------------------------------------------------------------
-- 3. Add class_id to the class-scoped tables
-- ---------------------------------------------------------------------------
alter table public.notices add column if not exists class_id uuid;
alter table public.chat_messages add column if not exists class_id uuid;
alter table public.community_posts add column if not exists class_id uuid;
alter table public.case_folders add column if not exists class_id uuid;
alter table public.photos add column if not exists class_id uuid;
alter table public.class_polls add column if not exists class_id uuid;

alter table public.notices alter column class_id set default public.current_class_id();
alter table public.chat_messages alter column class_id set default public.current_class_id();
alter table public.community_posts alter column class_id set default public.current_class_id();
alter table public.case_folders alter column class_id set default public.current_class_id();
alter table public.photos alter column class_id set default public.current_class_id();
alter table public.class_polls alter column class_id set default public.current_class_id();

-- Existing content belongs to the current (senior) class. First run only:
-- after this migration class_id is NOT NULL, so no null rows can appear later.
do $backfill$
declare
  v_seniors uuid;
begin
  select id into v_seniors from public.classes where name = 'Seniors';
  if v_seniors is null then
    return;
  end if;

  update public.notices set class_id = v_seniors where class_id is null;
  update public.chat_messages set class_id = v_seniors where class_id is null;
  update public.community_posts set class_id = v_seniors where class_id is null;
  update public.case_folders set class_id = v_seniors where class_id is null;
  update public.photos set class_id = v_seniors where class_id is null;
  update public.class_polls set class_id = v_seniors where class_id is null;
end;
$backfill$;

alter table public.notices alter column class_id set not null;
alter table public.chat_messages alter column class_id set not null;
alter table public.community_posts alter column class_id set not null;
alter table public.case_folders alter column class_id set not null;
alter table public.photos alter column class_id set not null;
alter table public.class_polls alter column class_id set not null;

create index if not exists notices_class_created_idx on public.notices(class_id, created_at desc);
create index if not exists chat_messages_class_created_idx on public.chat_messages(class_id, created_at desc);
create index if not exists community_posts_class_created_idx on public.community_posts(class_id, created_at desc);
create index if not exists case_folders_class_created_idx on public.case_folders(class_id, created_at desc);
create index if not exists photos_class_created_idx on public.photos(class_id, created_at desc);
create index if not exists class_polls_class_created_idx on public.class_polls(class_id, created_at desc);

-- ---------------------------------------------------------------------------
-- 4. Policies: notices (also assignments)
-- ---------------------------------------------------------------------------
-- Re-create cleanly on every deploy (this repo replays all migrations).
drop policy if exists "Class members read notices" on public.notices;
drop policy if exists "Class CR publishes notices" on public.notices;
drop policy if exists "Class CR deletes notices" on public.notices;
drop policy if exists "notices_read_all" on public.notices;
drop policy if exists "cr_insert_notices" on public.notices;
drop policy if exists "cr_delete_notices" on public.notices;

create policy "Class members read notices"
  on public.notices for select
  to authenticated
  using (class_id = public.current_class_id());

create policy "Class CR publishes notices"
  on public.notices for insert
  to authenticated
  with check (public.is_cr() and class_id = public.current_class_id());

create policy "Class CR deletes notices"
  on public.notices for delete
  to authenticated
  using (public.is_cr() and class_id = public.current_class_id());

-- ---------------------------------------------------------------------------
-- 5. Policies: class chat
-- ---------------------------------------------------------------------------
drop policy if exists "Class members read chat" on public.chat_messages;
drop policy if exists "Class members send chat" on public.chat_messages;
drop policy if exists "Anyone can read chat" on public.chat_messages;
drop policy if exists "Anyone can send chat" on public.chat_messages;

create policy "Class members read chat"
  on public.chat_messages for select
  to authenticated
  using (class_id = public.current_class_id());

create policy "Class members send chat"
  on public.chat_messages for insert
  to authenticated
  with check (
    class_id = public.current_class_id()
    and char_length(btrim(sender_name)) between 1 and 60
    and char_length(btrim(message)) between 1 and 2000
  );

-- ---------------------------------------------------------------------------
-- 6. Policies: community
-- ---------------------------------------------------------------------------
drop policy if exists "Class members read posts" on public.community_posts;
drop policy if exists "Class members create posts" on public.community_posts;
drop policy if exists "Owners and class CR delete posts" on public.community_posts;
drop policy if exists "Authenticated students can read posts" on public.community_posts;
drop policy if exists "CR can delete community posts" on public.community_posts;
drop policy if exists "Post owners can delete" on public.community_posts;
drop policy if exists "Post owners can insert" on public.community_posts;

create policy "Class members read posts"
  on public.community_posts for select
  to authenticated
  using (class_id = public.current_class_id());

create policy "Class members create posts"
  on public.community_posts for insert
  to authenticated
  with check (author_id = (select auth.uid()) and class_id = public.current_class_id());

create policy "Owners and class CR delete posts"
  on public.community_posts for delete
  to authenticated
  using (
    class_id = public.current_class_id()
    and (author_id = (select auth.uid()) or public.is_cr())
  );

drop policy if exists "Class members read comments" on public.post_comments;
drop policy if exists "Class members add comments" on public.post_comments;
drop policy if exists "Students delete their own comments" on public.post_comments;
drop policy if exists "Anyone can read comments" on public.post_comments;
drop policy if exists "Students can add their own comments" on public.post_comments;
drop policy if exists "Students can delete their own comments" on public.post_comments;
drop policy if exists "Students can read comments" on public.post_comments;

create policy "Class members read comments"
  on public.post_comments for select
  to authenticated
  using (
    exists (
      select 1 from public.community_posts p
      where p.id = post_comments.post_id
        and p.class_id = public.current_class_id()
    )
  );

create policy "Class members add comments"
  on public.post_comments for insert
  to authenticated
  with check (
    user_id = (select auth.uid())
    and exists (
      select 1 from public.community_posts p
      where p.id = post_comments.post_id
        and p.class_id = public.current_class_id()
    )
  );

create policy "Students delete their own comments"
  on public.post_comments for delete
  to authenticated
  using (
    user_id = (select auth.uid())
    and exists (
      select 1 from public.community_posts p
      where p.id = post_comments.post_id
        and p.class_id = public.current_class_id()
    )
  );

drop policy if exists "Class members read likes" on public.post_likes;
drop policy if exists "Class members add likes" on public.post_likes;
drop policy if exists "Students remove their own likes" on public.post_likes;
drop policy if exists "Anyone authenticated can read likes" on public.post_likes;
drop policy if exists "Anyone can read likes" on public.post_likes;
drop policy if exists "Students can add their own likes" on public.post_likes;
drop policy if exists "Students can read likes" on public.post_likes;
drop policy if exists "Students can remove their own likes" on public.post_likes;
drop policy if exists "Users can add their own like" on public.post_likes;
drop policy if exists "Users can remove their own like" on public.post_likes;

create policy "Class members read likes"
  on public.post_likes for select
  to authenticated
  using (
    exists (
      select 1 from public.community_posts p
      where p.id = post_likes.post_id
        and p.class_id = public.current_class_id()
    )
  );

create policy "Class members add likes"
  on public.post_likes for insert
  to authenticated
  with check (
    user_id = (select auth.uid())
    and exists (
      select 1 from public.community_posts p
      where p.id = post_likes.post_id
        and p.class_id = public.current_class_id()
    )
  );

create policy "Students remove their own likes"
  on public.post_likes for delete
  to authenticated
  using (
    user_id = (select auth.uid())
    and exists (
      select 1 from public.community_posts p
      where p.id = post_likes.post_id
        and p.class_id = public.current_class_id()
    )
  );

-- ---------------------------------------------------------------------------
-- 7. Policies: case studies (folders + photos)
-- ---------------------------------------------------------------------------
drop policy if exists "Class members read case folders" on public.case_folders;
drop policy if exists "Class members create case folders" on public.case_folders;
drop policy if exists "Class members delete case folders" on public.case_folders;
drop policy if exists "case_folders_select" on public.case_folders;
drop policy if exists "case_folders_insert" on public.case_folders;
drop policy if exists "case_folders_delete" on public.case_folders;

create policy "Class members read case folders"
  on public.case_folders for select
  to authenticated
  using (class_id = public.current_class_id());

create policy "Class members create case folders"
  on public.case_folders for insert
  to authenticated
  with check (class_id = public.current_class_id());

create policy "Class members delete case folders"
  on public.case_folders for delete
  to authenticated
  using (class_id = public.current_class_id());

drop policy if exists "Class members read case photos" on public.photos;
drop policy if exists "Class members insert case photos" on public.photos;
drop policy if exists "Allow public photo inserts" on public.photos;
drop policy if exists "Allow public photo reads" on public.photos;
drop policy if exists "photos insert signed in" on public.photos;
drop policy if exists "photos read all" on public.photos;

create policy "Class members read case photos"
  on public.photos for select
  to authenticated
  using (class_id = public.current_class_id());

create policy "Class members insert case photos"
  on public.photos for insert
  to authenticated
  with check (class_id = public.current_class_id());

-- ---------------------------------------------------------------------------
-- 8. Policies: class polls
-- ---------------------------------------------------------------------------
drop policy if exists "Class members read polls" on public.class_polls;
drop policy if exists "Class CR manages polls" on public.class_polls;
drop policy if exists "Class members read poll options" on public.class_poll_options;
drop policy if exists "Class CR manages poll options" on public.class_poll_options;
drop policy if exists "Students read own ballot, class CR reads all" on public.class_poll_votes;
drop policy if exists "Polls are readable by signed-in students" on public.class_polls;
drop policy if exists "Only the CR can manage polls" on public.class_polls;
drop policy if exists "Poll options are readable by signed-in students" on public.class_poll_options;
drop policy if exists "Only the CR can manage poll options" on public.class_poll_options;
drop policy if exists "Students read their own ballot, CR reads all" on public.class_poll_votes;

create policy "Class members read polls"
  on public.class_polls for select
  to authenticated
  using (class_id = public.current_class_id());

create policy "Class CR manages polls"
  on public.class_polls for all
  to authenticated
  using (public.is_cr() and class_id = public.current_class_id())
  with check (public.is_cr() and class_id = public.current_class_id());

create policy "Class members read poll options"
  on public.class_poll_options for select
  to authenticated
  using (
    exists (
      select 1 from public.class_polls p
      where p.id = class_poll_options.poll_id
        and p.class_id = public.current_class_id()
    )
  );

create policy "Class CR manages poll options"
  on public.class_poll_options for all
  to authenticated
  using (
    public.is_cr()
    and exists (
      select 1 from public.class_polls p
      where p.id = class_poll_options.poll_id
        and p.class_id = public.current_class_id()
    )
  )
  with check (
    public.is_cr()
    and exists (
      select 1 from public.class_polls p
      where p.id = class_poll_options.poll_id
        and p.class_id = public.current_class_id()
    )
  );

create policy "Students read own ballot, class CR reads all"
  on public.class_poll_votes for select
  to authenticated
  using (
    exists (
      select 1 from public.class_polls p
      where p.id = class_poll_votes.poll_id
        and p.class_id = public.current_class_id()
    )
    and (user_id = (select auth.uid()) or public.is_cr())
  );

-- ---------------------------------------------------------------------------
-- 9. Community feed: filter by class, CR read from profile role
-- ---------------------------------------------------------------------------
create or replace function public.community_get_feed()
returns table(
  post_id uuid,
  post_content text,
  anonymous boolean,
  post_created_at timestamp with time zone,
  media_url text,
  media_type text,
  like_count bigint,
  liked_by_me boolean,
  comments jsonb,
  author_id uuid,
  is_mine boolean,
  can_delete boolean
)
language plpgsql
security definer
set search_path to ''
as $function$
declare
  v_class uuid;
  v_is_cr boolean;
begin
  if auth.uid() is null then
    raise exception 'Please sign in first';
  end if;

  select p.class_id, (p.role = 'cr')
    into v_class, v_is_cr
  from public.profiles p
  where p.id = auth.uid();

  if v_class is null then
    raise exception 'Join your class first';
  end if;

  return query
  select
    p.id,
    p.content,
    p.is_anonymous,
    p.created_at,
    p.media_url,
    p.media_type,
    (
      select count(*)
      from public.post_likes as l
      where l.post_id = p.id
    ),
    exists (
      select 1
      from public.post_likes as l
      where l.post_id = p.id
        and l.user_id = auth.uid()
    ),
    (
      select coalesce(
        jsonb_agg(
          jsonb_build_object(
            'id', c.id,
            'content', c.content,
            'created_at', c.created_at,
            'is_cr', coalesce(cp.role = 'cr', false),
            'author_name', case
              when cp.role = 'cr' then coalesce(nullif(btrim(cp.display_name), ''), 'CR')
              else null
            end
          )
          order by c.created_at
        ),
        '[]'::jsonb
      )
      from public.post_comments as c
      left join public.profiles as cp on cp.id = c.user_id
      where c.post_id = p.id
    ),
    case when ap.role = 'cr' then p.author_id else null::uuid end,
    (p.author_id = auth.uid()),
    (p.author_id = auth.uid() or v_is_cr)
  from public.community_posts as p
  left join public.profiles as ap on ap.id = p.author_id
  where p.class_id = v_class
  order by p.created_at desc;
end;
$function$;

-- ---------------------------------------------------------------------------
-- 10. Poll functions: class-scoped
-- ---------------------------------------------------------------------------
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
  v_class uuid;
  v_is_cr boolean;
begin
  if auth.uid() is null then
    raise exception 'Please sign in first';
  end if;

  select p.class_id, (p.role = 'cr')
    into v_class, v_is_cr
  from public.profiles p
  where p.id = auth.uid();

  if v_class is null then
    raise exception 'Join your class first';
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
      when pr.role = 'cr' then coalesce(nullif(btrim(pr.display_name), ''), 'CR')
      else null
    end,
    (pr.role = 'cr'),
    v_is_cr
  from public.class_polls as p
  left join public.profiles as pr on pr.id = p.created_by
  where p.class_id = v_class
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
  v_class uuid;
begin
  if auth.uid() is null then
    raise exception 'Please sign in first';
  end if;

  v_class := public.current_class_id();
  if v_class is null then
    raise exception 'Join your class first';
  end if;

  select * into v_poll
  from public.class_polls
  where id = p_poll_id and class_id = v_class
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
  v_class uuid;
  v_poll_id uuid;
  v_label text;
  v_labels text[] := '{}';
  i integer;
begin
  if auth.uid() is null then
    raise exception 'Please sign in first';
  end if;

  v_class := public.current_class_id();
  if v_class is null then
    raise exception 'Join your class first';
  end if;

  if not public.is_cr() then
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

  insert into public.class_polls (question, created_by, class_id)
  values (p_question, auth.uid(), v_class)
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
begin
  if auth.uid() is null then
    raise exception 'Please sign in first';
  end if;

  if not public.is_cr() then
    raise exception 'Only the CR can end class polls';
  end if;

  update public.class_polls
  set is_closed = p_closed,
      closes_at = case when p_closed then closes_at else null end
  where id = p_poll_id
    and class_id = public.current_class_id();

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
begin
  if auth.uid() is null then
    raise exception 'Please sign in first';
  end if;

  if not public.is_cr() then
    raise exception 'Only the CR can pull poll votes';
  end if;

  if not exists (
    select 1 from public.class_polls
    where id = p_poll_id
      and class_id = public.current_class_id()
  ) then
    raise exception 'That poll no longer exists';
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

-- ---------------------------------------------------------------------------
-- 11. Grants + schema reload
-- ---------------------------------------------------------------------------
revoke all on function public.current_class_id() from public, anon;
revoke all on function public.is_cr() from public, anon;
revoke all on function public.my_class() from public, anon;
revoke all on function public.join_class(text) from public, anon;

grant execute on function public.current_class_id() to authenticated;
grant execute on function public.is_cr() to authenticated;
grant execute on function public.my_class() to authenticated;
grant execute on function public.join_class(text) to authenticated;

revoke all on function public.community_get_feed() from public, anon;
revoke all on function public.class_poll_list() from public, anon;
revoke all on function public.class_poll_vote(uuid, uuid) from public, anon;
revoke all on function public.class_poll_create(text, text[]) from public, anon;
revoke all on function public.class_poll_set_closed(uuid, boolean) from public, anon;
revoke all on function public.class_poll_votes(uuid) from public, anon;

grant execute on function public.community_get_feed() to authenticated;
grant execute on function public.class_poll_list() to authenticated;
grant execute on function public.class_poll_vote(uuid, uuid) to authenticated;
grant execute on function public.class_poll_create(text, text[]) to authenticated;
grant execute on function public.class_poll_set_closed(uuid, boolean) to authenticated;
grant execute on function public.class_poll_votes(uuid) to authenticated;

notify pgrst, 'reload schema';
