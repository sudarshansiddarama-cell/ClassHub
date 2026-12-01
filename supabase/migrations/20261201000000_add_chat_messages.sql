-- Chat messages table for ClassHub class chat
create table if not exists chat_messages (
  id bigint generated always as identity primary key,
  user_id uuid not null references auth.users(id) on delete cascade,
  sender_name text not null,
  message text not null,
  created_at timestamptz default now()
);

-- Enable RLS
alter table chat_messages enable row level security;

-- Anyone authenticated can insert their own messages
create policy "Authenticated users can insert own messages"
  on chat_messages for insert to authenticated
  with check (auth.uid() = user_id);

-- Anyone authenticated can read all messages (class chat is public to class)
create policy "Authenticated users can read all messages"
  on chat_messages for select to authenticated
  using (true);

-- Index for ordering by created_at
create index if not exists chat_messages_created_at_idx
  on chat_messages (created_at desc);

-- Realtime for live chat updates
alter publication supabase_realtime add table chat_messages;