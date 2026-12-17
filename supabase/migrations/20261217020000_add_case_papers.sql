-- Case study papers: one or more PDFs attached to a case-study folder.
create table if not exists public.case_papers (
  id uuid primary key default gen_random_uuid(),
  folder_id uuid not null references public.case_folders(id) on delete cascade,
  file_name text not null,
  file_url text not null,
  created_at timestamptz default now(),
  class_id uuid not null default public.current_class_id()
);

create index if not exists case_papers_folder_id_idx on public.case_papers(folder_id);

alter table public.case_papers enable row level security;

drop policy if exists "Class members read case papers" on public.case_papers;
create policy "Class members read case papers"
  on public.case_papers for select
  to authenticated
  using (class_id = current_class_id());

drop policy if exists "Class members insert case papers" on public.case_papers;
create policy "Class members insert case papers"
  on public.case_papers for insert
  to authenticated
  with check (
    class_id = current_class_id()
    and exists (
      select 1 from public.case_folders f
      where f.id = folder_id and f.class_id = current_class_id()
    )
  );

grant select, insert on public.case_papers to authenticated;

-- Let uploaders clean up their own case-study objects if a database insert fails.
drop policy if exists "Case study photo cleanup" on storage.objects;
create policy "Case study photo cleanup"
  on storage.objects for delete
  to authenticated
  using (
    bucket_id = 'photos'
    and (storage.foldername(name))[1] = 'case-studies'
    and owner = auth.uid()
  );

drop policy if exists "Case study paper cleanup" on storage.objects;
create policy "Case study paper cleanup"
  on storage.objects for delete
  to authenticated
  using (
    bucket_id = 'pdfs'
    and (storage.foldername(name))[1] = 'case-studies'
    and owner = auth.uid()
  );

do $$
begin
  alter publication supabase_realtime add table public.case_papers;
exception
  when duplicate_object then null;
end $$;

notify pgrst, 'reload schema';
