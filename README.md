# ClassHub

ClassHub is a single-page class space with notes, papers, case studies, notices,
class chat, community posts, and an AI study assistant. It was independently
created by Sudarshan, who began building it in September 2026 on an Android
phone.

- `index.html` — the entire front-end app.
- `supabase/` — Edge Functions and database migrations.
- `knowledge/classhub/` — verified ClassHub documentation used by AI retrieval.
- `docs/CLASSHUB_ORIGIN_AND_PROJECT_KNOWLEDGE.md` — creator, origin, tools, challenges, verified architecture, AI identity, and future direction.
- `scripts/build-classhub-knowledge.mjs` — regenerates the knowledge bundle.
- `tests/` — Node tests for the AI chat helpers and retrieval.
- `android/` — the ClassHub Android app: the full web app in a WebView plus the
  native alert service that rings through Silent/Do Not Disturb.
- `downloads/ClassHubAlerts.apk` — the signed build published by CI.

## Android app

Install [ClassHub for Android](https://sudarshansiddarama-cell.github.io/ClassHub/downloads/ClassHubAlerts.apk).
One APK contains the whole ClassHub experience — notes, papers, case studies,
notices, timetable, chat, AI assistant and profiles — plus native alerts. Sign
in once with Google; the same Supabase account and class follow you
into the web app. The native service keeps listening in the background and
notifies you about new notices and CR PDF reports with your phone's normal
notification sound (allow notifications, DND override and background running on
the app's home screen). The app checks for a new version when it opens and
installs it with one tap on Android's update screen.

The AI assistant setup (Groq key, Edge Function deployment, migration, knowledge
base) is documented in [AI_CHAT_SETUP.md](AI_CHAT_SETUP.md).

## Classes

One Supabase project hosts every class. A profile carries `class_id`, and RLS
scopes notices, assignments, class chat, community, case studies, class polls
and the class timetable to that class. Assignment completion checkmarks are
class-scoped too: each student sees their own, the CR sees the whole class.
PDF text reports: readers can flag an OCR mistake on a page (usually a wrong shloka) with an optional correction. The report goes to the CR of the reader's class. The CR taps the report to open that PDF right at that page in reading mode, edits the page text inline ("Edit page text"), and saves — nothing changes until the CR saves, and the cleared page cache makes every reader see the fix.
Notes, PDFs, test papers, MCQ practice, progress and the AI assistant are
shared. There is one login for everyone; a new student joins once with an
invite code.

Useful admin SQL:

```sql
-- invite codes
select name, invite_code from public.classes order by name;

-- rename a class
update public.classes set name = 'BAMS 2026' where name = 'Seniors';

-- rotate a leaked code
update public.classes set invite_code = 'SR-NEWCODE1' where name = 'Seniors';

-- make a student the CR of their class
update public.profiles set role = 'cr' where email = 'student@example.com';

-- move a student between classes (admin only; the app blocks this)
update public.profiles set class_id = (select id from public.classes where name = 'Juniors')
where email = 'student@example.com';
```
