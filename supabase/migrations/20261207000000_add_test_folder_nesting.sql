-- Test-paper folders can live inside another folder (e.g. Current Year >
-- 1st year 25-26 > a new folder the CR creates).
alter table public.test_paper_folders
  add column if not exists parent_id bigint
  references public.test_paper_folders(id) on delete cascade;

create index if not exists test_paper_folders_parent_idx
  on public.test_paper_folders(parent_id, category);

-- The folder-rename button was added without an UPDATE policy, so the update
-- silently matched zero rows. Allow only the CR to rename folders.
drop policy if exists "Only the CR can update test paper folders" on public.test_paper_folders;
create policy "Only the CR can update test paper folders"
  on public.test_paper_folders for update
  to authenticated
  using ((select auth.uid()) = '953bb1d4-b22e-4458-b618-d8d0d8681231'::uuid)
  with check ((select auth.uid()) = '953bb1d4-b22e-4458-b618-d8d0d8681231'::uuid);
