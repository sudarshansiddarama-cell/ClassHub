-- Let a book be hidden from the library and search without deleting it.
alter table public.pdfs
  add column if not exists hidden boolean not null default false;

create index if not exists pdfs_visible_subject_idx
  on public.pdfs(subject, subcategory, created_at desc)
  where hidden = false;
