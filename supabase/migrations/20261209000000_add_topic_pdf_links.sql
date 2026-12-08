-- ClassHub: link syllabus topics to notes PDF pages
--
-- After a notes PDF is uploaded, the map-pdf-topics Edge Function uses AI to
-- read the book and match each NCISM topic to the page where it appears.
-- syllabus_topics.linked_pdf_id / linked_page store that match, so tapping a
-- topic in the Progress Tracker opens the PDF at exactly that page.
-- Re-running is safe (add column if not exists).

alter table public.syllabus_topics
  add column if not exists linked_pdf_id bigint references public.pdfs(id) on delete set null,
  add column if not exists linked_page integer;

create index if not exists syllabus_topics_linked_pdf_idx
  on public.syllabus_topics(linked_pdf_id);

-- A topic can only be linked to one page in one PDF (simple, predictable UX).
-- The CR can clear a link by setting linked_pdf_id to null.
