-- ClassHub push alerts: class-scoped notices + CR alerts for PDF text reports.
--
-- Every push carries a vibration pattern (see sw.js), so the phone buzzes even
-- when the ringer is silent. Android still decides whether Silent/Do Not
-- Disturb allows the vibration; no website can force sound in silent mode.
--
-- The send-push Edge Function filters subscriptions by class_id and role, so a
-- Juniors notice never reaches Seniors and a report only reaches the CR.

create extension if not exists pg_net;

-- ---------------------------------------------------------------------------
-- 1. Notices / assignments -> whole class
-- ---------------------------------------------------------------------------
create or replace function public.classhub_push_on_notice()
returns trigger
language plpgsql
security definer
set search_path = public
as $function$
declare
  service_key text;
begin
  select decrypted_secret into service_key
  from vault.decrypted_secrets
  where name = 'classhub_service_role'
  limit 1;
  if service_key is null then
    return new;
  end if;
  perform net.http_post(
    url := 'https://oekunhqzhwwjfrcaiuit.supabase.co/functions/v1/send-push',
    headers := jsonb_build_object(
      'Content-Type', 'application/json',
      'Authorization', 'Bearer ' || service_key
    ),
    body := jsonb_build_object(
      'title', case
                 when new.title like '[Assignment] %' then 'New assignment'
                 else new.title
               end,
      'body', case
                when new.title like '[Assignment] %' then substr(new.title, 14)
                else left(coalesce(new.content, ''), 400)
              end,
      'tag', 'classhub-notice',
      'url', 'https://sudarshansiddarama-cell.github.io/ClassHub/#notices',
      'class_id', new.class_id
    ),
    timeout_milliseconds := 5000
  );
  return new;
end;
$function$;

drop trigger if exists classhub_push_on_notice on public.notices;
create trigger classhub_push_on_notice
after insert on public.notices
for each row execute function public.classhub_push_on_notice();

-- ---------------------------------------------------------------------------
-- 2. New PDF text report -> the class CR only
-- ---------------------------------------------------------------------------
create or replace function public.classhub_push_on_pdf_report()
returns trigger
language plpgsql
security definer
set search_path = public
as $function$
declare
  service_key text;
  reporter_name text;
begin
  if new.status <> 'open' then
    return new;
  end if;

  select decrypted_secret into service_key
  from vault.decrypted_secrets
  where name = 'classhub_service_role'
  limit 1;
  if service_key is null then
    return new;
  end if;

  select coalesce(nullif(btrim(p.display_name), ''), 'A classmate')
  into reporter_name
  from public.profiles p
  where p.id = new.reporter_id;

  perform net.http_post(
    url := 'https://oekunhqzhwwjfrcaiuit.supabase.co/functions/v1/send-push',
    headers := jsonb_build_object(
      'Content-Type', 'application/json',
      'Authorization', 'Bearer ' || service_key
    ),
    body := jsonb_build_object(
      'title', 'PDF text report',
      'body', coalesce(reporter_name, 'A classmate')
              || ' reported page ' || new.page_number
              || case
                   when new.reported_text is null
                        or btrim(new.reported_text) = '' then ''
                   else ': ' || left(new.reported_text, 180)
                 end,
      'tag', 'classhub-report-' || new.id,
      'url', 'https://sudarshansiddarama-cell.github.io/ClassHub/#pdf-reports',
      'class_id', new.class_id,
      'role', 'cr'
    ),
    timeout_milliseconds := 5000
  );
  return new;
end;
$function$;

drop trigger if exists classhub_push_on_pdf_report on public.pdf_text_reports;
create trigger classhub_push_on_pdf_report
after insert on public.pdf_text_reports
for each row execute function public.classhub_push_on_pdf_report();
