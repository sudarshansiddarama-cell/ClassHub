-- CR visual PDF editing.
--
-- The visual editor writes a new PDF into the public "pdfs" bucket and points
-- the existing row at it. The CR row policy already limits updates to the CR,
-- but column grants did not include file_url, so the update was rejected.
grant update (file_url) on public.pdfs to authenticated;

notify pgrst, 'reload schema';
