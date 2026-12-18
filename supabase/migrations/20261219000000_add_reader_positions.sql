-- Per-account reading positions for the PDF reading mode.
-- One row per user and book URL; max_page tracks the furthest page read.
create table if not exists public.reader_positions (
  user_id uuid not null references auth.users(id) on delete cascade,
  book_key text not null,
  page integer not null default 1,
  scroll_offset real not null default 0,
  max_page integer not null default 1,
  updated_at timestamptz not null default now(),
  primary key (user_id, book_key)
);

alter table public.reader_positions enable row level security;

drop policy if exists "users manage their own reader positions" on public.reader_positions;
create policy "users manage their own reader positions"
  on public.reader_positions for all
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);

create index if not exists reader_positions_user_updated_idx
  on public.reader_positions(user_id, updated_at desc);
