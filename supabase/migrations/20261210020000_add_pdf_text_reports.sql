-- PDF text reports + CR-only PDF text edits.
--
-- Readers can flag an OCR mistake (usually a shloka) on a page. The report
-- goes to the CR of the reporter's class. Only the CR can change the PDF text
-- and close the report.
--
-- This also closes a hole from the original single-CR setup: the
-- "anyone can rescan pdfs" UPDATE policy plus column grants let any visitor
-- (even signed-out) rewrite pdfs.content_text. Text edits are CR-only now.

-- ---------------------------------------------------------------------------
-- 1. Reports
-- ---------------------------------------------------------------------------
create table if not exists public.pdf_text_reports (
  id uuid primary key default gen_random_uuid(),
  pdf_id bigint not null references public.pdfs(id) on delete cascade,
  class_id uuid not null default public.current_class_id()
    references public.classes(id) on delete cascade,
  page_number integer not null check (page_number > 0),
  reported_text text,
  suggested_text text,
  reporter_id uuid not null default auth.uid()
    references public.profiles(id) on delete cascade,
  status text not null default 'open'
    check (status in ('open','fixed','dismissed')),
  resolved_by uuid references public.profiles(id) on delete set null,
  resolved_at timestamptz,
  created_at timestamptz not null default now(),
  constraint pdf_text_reports_reported_len
    check (reported_text is null or char_length(reported_text) <= 2000),
  constraint pdf_text_reports_suggested_len
    check (suggested_text is null or char_length(suggested_text) <= 4000)
);

create index if not exists pdf_text_reports_class_status_idx
  on public.pdf_text_reports(class_id, status, created_at desc);
create index if not exists pdf_text_reports_pdf_page_idx
  on public.pdf_text_reports(pdf_id, page_number);

alter table public.pdf_text_reports enable row level security;
revoke all on public.pdf_text_reports from anon, authenticated;

drop policy if exists "Reporters read own, CR reads class reports"
  on public.pdf_text_reports;
create policy "Reporters read own, CR reads class reports"
  on public.pdf_text_reports for select
  to authenticated
  using (
    reporter_id = (select auth.uid())
    or (public.is_cr() and class_id = public.current_class_id())
  );

drop policy if exists "Class members send reports" on public.pdf_text_reports;
create policy "Class members send reports"
  on public.pdf_text_reports for insert
  to authenticated
  with check (
    reporter_id = (select auth.uid())
    and class_id = public.current_class_id()
    and status = 'open'
    and resolved_by is null
    and resolved_at is null
  );

drop policy if exists "Class CR resolves reports" on public.pdf_text_reports;
create policy "Class CR resolves reports"
  on public.pdf_text_reports for update
  to authenticated
  using (public.is_cr() and class_id = public.current_class_id())
  with check (public.is_cr() and class_id = public.current_class_id());

drop policy if exists "Reporters withdraw, CR deletes" on public.pdf_text_reports;
create policy "Reporters withdraw, CR deletes"
  on public.pdf_text_reports for delete
  to authenticated
  using (
    reporter_id = (select auth.uid())
    or (public.is_cr() and class_id = public.current_class_id())
  );

grant select, insert, update, delete on public.pdf_text_reports to authenticated;

-- ---------------------------------------------------------------------------
-- 2. PDF text editing is CR-only
-- ---------------------------------------------------------------------------
drop policy if exists "anyone can rescan pdfs" on public.pdfs;

drop policy if exists "Class CRs update pdfs" on public.pdfs;
create policy "Class CRs update pdfs"
  on public.pdfs for update
  to authenticated
  using (public.is_cr())
  with check (public.is_cr());

revoke update on public.pdfs from anon;
revoke update (content_text, rescanned) on public.pdfs from anon;

-- The columns the CR editor and the PDF list menus need. RLS still limits
-- these grants to CRs.
grant update (file_name, subject, subcategory, collection_type, folder_id,
              content_text, rescanned, formatted_pages)
  on public.pdfs to authenticated;

notify pgrst, 'reload schema';
