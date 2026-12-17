-- Case folders can contain case studies; top-level folders have parent_folder_id null.
alter table public.case_folders
  add column if not exists parent_folder_id uuid references public.case_folders(id) on delete cascade;

create index if not exists case_folders_parent_created_idx
  on public.case_folders(parent_folder_id, created_at desc);

notify pgrst, 'reload schema';
