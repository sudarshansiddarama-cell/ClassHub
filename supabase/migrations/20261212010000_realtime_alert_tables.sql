-- Realtime alert tables for the Android alert service.
--
-- The native app keeps a Supabase Realtime WebSocket open so a new notice or
-- PDF text report reaches every phone in under a second. Postgres Changes only
-- streams tables that are in the supabase_realtime publication. Notices was
-- added in the dashboard earlier; this makes both alert tables explicit and
-- idempotent for every environment.

do $realtime$
declare
  t text;
begin
  foreach t in array array['notices', 'pdf_text_reports'] loop
    if not exists (
      select 1
      from pg_publication_tables
      where pubname = 'supabase_realtime'
        and schemaname = 'public'
        and tablename = t
    ) then
      execute format('alter publication supabase_realtime add table public.%I', t);
    end if;
  end loop;
end;
$realtime$;
