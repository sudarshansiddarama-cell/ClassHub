-- Class timetable + assignment completion tracking.
--
-- Both tables are class-scoped: RLS reads class_id from the signed-in
-- student's profile, so one class never sees the other class's schedule,
-- deadlines, or completion progress.

-- ---------------------------------------------------------------------------
-- 1. Class timetable
-- ---------------------------------------------------------------------------
create table if not exists public.class_timetable (
  id uuid primary key default gen_random_uuid(),
  class_id uuid not null references public.classes(id) on delete cascade,
  day_of_week smallint not null check (day_of_week between 1 and 7),
  start_time time not null,
  end_time time not null,
  subject text not null,
  room text,
  created_by uuid references public.profiles(id) on delete set null,
  created_at timestamptz not null default now(),
  constraint class_timetable_subject_len
    check (char_length(btrim(subject)) between 1 and 80),
  constraint class_timetable_time_order check (end_time > start_time)
);

create index if not exists class_timetable_class_day_idx
  on public.class_timetable(class_id, day_of_week, start_time);

-- Fall back to the signed-in student's class, same as the other class tables.
alter table public.class_timetable
  alter column class_id set default public.current_class_id();

alter table public.class_timetable enable row level security;
revoke all on public.class_timetable from anon, authenticated;

drop policy if exists "Class members read timetable" on public.class_timetable;
create policy "Class members read timetable"
  on public.class_timetable for select
  to authenticated
  using (class_id = public.current_class_id());

drop policy if exists "Class CR manages timetable" on public.class_timetable;
create policy "Class CR manages timetable"
  on public.class_timetable for all
  to authenticated
  using (public.is_cr() and class_id = public.current_class_id())
  with check (public.is_cr() and class_id = public.current_class_id());

grant select, insert, update, delete on public.class_timetable to authenticated;

-- ---------------------------------------------------------------------------
-- 2. Assignment completions
-- ---------------------------------------------------------------------------
-- Assignments are stored in notices with an "[Assignment] " title prefix, so
-- the foreign key points at the notice row. A student can only see their own
-- checkmark; the class CR can see the whole class to know who is pending.
create table if not exists public.assignment_completions (
  assignment_id bigint not null references public.notices(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  done_at timestamptz not null default now(),
  primary key (assignment_id, user_id)
);

create index if not exists assignment_completions_user_idx
  on public.assignment_completions(user_id);

alter table public.assignment_completions enable row level security;
revoke all on public.assignment_completions from anon, authenticated;

drop policy if exists "Students read own completion, CR reads class"
  on public.assignment_completions;
create policy "Students read own completion, CR reads class"
  on public.assignment_completions for select
  to authenticated
  using (
    user_id = (select auth.uid())
    or (
      public.is_cr()
      and exists (
        select 1 from public.notices n
        where n.id = assignment_completions.assignment_id
          and n.class_id = public.current_class_id()
      )
    )
  );

drop policy if exists "Students mark their assignments done"
  on public.assignment_completions;
create policy "Students mark their assignments done"
  on public.assignment_completions for insert
  to authenticated
  with check (
    user_id = (select auth.uid())
    and exists (
      select 1 from public.notices n
      where n.id = assignment_completions.assignment_id
        and n.class_id = public.current_class_id()
        and n.title like '[Assignment] %'
    )
  );

drop policy if exists "Students unmark their own completions"
  on public.assignment_completions;
create policy "Students unmark their own completions"
  on public.assignment_completions for delete
  to authenticated
  using (user_id = (select auth.uid()));

grant select, insert, delete on public.assignment_completions to authenticated;

notify pgrst, 'reload schema';
