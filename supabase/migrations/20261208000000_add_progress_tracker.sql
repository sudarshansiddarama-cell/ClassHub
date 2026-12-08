-- ClassHub progress tracker
--
-- syllabus_topics: shared, CR-managed checklist. Every student sees the same
-- topics but only their own ticks are stored in progress_topic_status.
-- study_logs: one private row per student per day, used for streaks.

create table if not exists public.syllabus_topics (
  id uuid primary key default gen_random_uuid(),
  subject text not null,
  topic text not null,
  position integer not null default 0,
  created_by uuid references auth.users(id) on delete set null,
  created_at timestamptz not null default now(),
  constraint syllabus_topics_subject_check check (char_length(btrim(subject)) between 1 and 80),
  constraint syllabus_topics_topic_check check (char_length(btrim(topic)) between 1 and 160),
  constraint syllabus_topics_subject_topic_key unique (subject, topic)
);

create index if not exists syllabus_topics_order_idx
  on public.syllabus_topics(subject, position, created_at);

create table if not exists public.progress_topic_status (
  user_id uuid not null references auth.users(id) on delete cascade,
  topic_id uuid not null references public.syllabus_topics(id) on delete cascade,
  status text not null,
  updated_at timestamptz not null default now(),
  primary key (user_id, topic_id),
  constraint progress_topic_status_check check (status in ('done','revised'))
);

create table if not exists public.study_logs (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  log_date date not null default current_date,
  minutes integer,
  created_at timestamptz not null default now(),
  constraint study_logs_minutes_check check (minutes is null or (minutes between 1 and 1440)),
  constraint study_logs_user_date_key unique (user_id, log_date)
);

alter table public.syllabus_topics enable row level security;
alter table public.progress_topic_status enable row level security;
alter table public.study_logs enable row level security;

grant select on public.syllabus_topics to authenticated;
grant insert, update, delete on public.syllabus_topics to authenticated;
grant select, insert, update, delete on public.progress_topic_status to authenticated;
grant select, insert, update, delete on public.study_logs to authenticated;

drop policy if exists "Students read syllabus topics" on public.syllabus_topics;
create policy "Students read syllabus topics"
  on public.syllabus_topics for select
  to authenticated
  using (true);

drop policy if exists "Only the CR manages syllabus topics" on public.syllabus_topics;
create policy "Only the CR manages syllabus topics"
  on public.syllabus_topics for all
  to authenticated
  using ((select auth.uid()) = '953bb1d4-b22e-4458-b618-d8d0d8681231'::uuid)
  with check ((select auth.uid()) = '953bb1d4-b22e-4458-b618-d8d0d8681231'::uuid);

drop policy if exists "Students manage own topic progress" on public.progress_topic_status;
create policy "Students manage own topic progress"
  on public.progress_topic_status for all
  to authenticated
  using (user_id = (select auth.uid()))
  with check (user_id = (select auth.uid()));

drop policy if exists "Students manage own study logs" on public.study_logs;
create policy "Students manage own study logs"
  on public.study_logs for all
  to authenticated
  using (user_id = (select auth.uid()))
  with check (user_id = (select auth.uid()));

-- Starter chapters so the tracker is usable immediately. Only seeded when the
-- table is empty; deleting or editing them stays possible for the CR.
insert into public.syllabus_topics (subject, topic, position)
select v.subject, v.topic, v.position
from (values
  ('Sanskrit', 'Varnamala, Sandhi & Shabda', 1),
  ('Sanskrit', 'Dhatu, Kridanta & Taddhita', 2),
  ('Sanskrit', 'Translation & Applied Grammar', 3),
  ('Padarth Vijnana', 'Darshana & Padartha', 1),
  ('Padarth Vijnana', 'Pramana (Valid Knowledge)', 2),
  ('Padarth Vijnana', 'Guna, Karma & Samanya-Vishesha', 3),
  ('Samhita Adhyayan-1', 'Charak Samhita - Sutrasthana', 1),
  ('Samhita Adhyayan-1', 'Ashtanga Hridaya - Sutrasthana', 2),
  ('Samhita Adhyayan-1', 'Ayurveda History & Methodology', 3),
  ('Rachana Sharira', 'Sharira Terminology & Principles', 1),
  ('Rachana Sharira', 'Asthi, Sandhi & Snayu', 2),
  ('Rachana Sharira', 'Sira, Dhamani, Srotas & Marma', 3),
  ('Kriya Sharira', 'Dosha, Dhatu & Mala', 1),
  ('Kriya Sharira', 'Agni, Ama & Metabolism', 2),
  ('Kriya Sharira', 'Prana, Ojas & Immunity', 3)
) as v(subject, topic, position)
where not exists (select 1 from public.syllabus_topics);
