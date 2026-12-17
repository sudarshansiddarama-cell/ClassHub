-- Case description entered in the single case-study upload form.
alter table public.case_folders add column if not exists description text;

notify pgrst, 'reload schema';
