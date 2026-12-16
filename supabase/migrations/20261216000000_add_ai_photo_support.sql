-- AI chat photos: private storage bucket + per-message path.
alter table public.ai_messages
  add column if not exists image_path text;

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
  'ai-media',
  'ai-media',
  false,
  8388608,
  array['image/jpeg','image/png','image/webp','image/gif']
)
on conflict (id) do update
  set public = false,
      file_size_limit = 8388608,
      allowed_mime_types = array['image/jpeg','image/png','image/webp','image/gif'];

drop policy if exists "AI media upload own folder" on storage.objects;
create policy "AI media upload own folder" on storage.objects
  for insert to authenticated
  with check (
    bucket_id = 'ai-media'
    and (storage.foldername(name))[1] = (select auth.uid())::text
  );

drop policy if exists "AI media read own folder" on storage.objects;
create policy "AI media read own folder" on storage.objects
  for select to authenticated
  using (
    bucket_id = 'ai-media'
    and (storage.foldername(name))[1] = (select auth.uid())::text
  );

drop policy if exists "AI media delete own folder" on storage.objects;
create policy "AI media delete own folder" on storage.objects
  for delete to authenticated
  using (
    bucket_id = 'ai-media'
    and (storage.foldername(name))[1] = (select auth.uid())::text
  );

comment on column public.ai_messages.image_path
  is 'Private ai-media storage object for a user message photo.';

-- A photo-only message has empty text, so relax the non-empty text check.
alter table public.ai_messages drop constraint if exists ai_messages_content_check;
alter table public.ai_messages add constraint ai_messages_content_check
  check (
    (char_length(content) >= 1 and char_length(content) <= 20000)
    or (char_length(content) = 0 and image_path is not null)
  );