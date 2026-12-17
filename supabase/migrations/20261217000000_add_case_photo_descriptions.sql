-- Case study photos: optional description shown below each photo.
alter table public.photos add column if not exists description text;

drop policy if exists "Class members update case photos" on public.photos;
create policy "Class members update case photos"
  on public.photos for update
  to authenticated
  using (class_id = current_class_id())
  with check (class_id = current_class_id());
