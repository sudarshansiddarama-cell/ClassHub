# ClassHub — Push Notifications setup

The Android app (`downloads/ClassHubAlerts.apk`) contains the full ClassHub web
app and a native alert service. The native service polls Supabase in the
background and rings through Silent/Do Not Disturb; the sections below cover
the Web Push fallback used when ClassHub runs in a browser.

ClassHub uses Web Push for alerts when the app is closed:

- new notices and assignments → everyone in that notice's class;
- new PDF text reports → the class CR only.

Every notification carries a vibration pattern, so the phone buzzes even when
the ringer is silent. Android still decides whether Silent/Do Not Disturb
allows the vibration — see "Buzz in silent mode" below.

The Supabase CLI cannot run on Android, so use the Management API script:

```bash
# 1. Create a personal access token at
#    https://supabase.com/dashboard/account/tokens
echo 'sbp_...' > ~/.supabase_access_token
chmod 600 ~/.supabase_access_token

# 2. Deploy everything (migrations + secrets + functions + triggers)
node scripts/deploy-supabase.mjs
```

The script:

1. verifies the token and project `oekunhqzhwwjfrcaiuit`;
2. applies the migrations in `supabase/migrations/` (including
   `20261211000000_push_buzz_and_report_alerts.sql`);
3. sets `VAPID_PRIVATE_KEY`, `VAPID_PUBLIC_KEY`, `VAPID_EMAIL` secrets;
4. deploys `send-push`, `format-pdf` and `map-pdf-topics`;
5. creates the notices trigger and stores the current server secret
   (`sb_secret_...`, or the legacy `service_role` JWT on older projects) in
   Supabase Vault.

Useful flags: `--dry-run`, `--skip-sql`, `--skip-secrets`,
`--skip-function`, `--skip-webhook`.

## Edge Function entrypoints

Functions must call `Deno.serve(...)`. A plain `export default` handler is
accepted by the deploy API but never starts, so requests hang. `send-push`,
`format-pdf` and `map-pdf-topics` all end with `Deno.serve(handler);`.

## Verify

1. Open ClassHub, sign in, go to **Notices**.
2. Under **Alert buzz**, tap **Enable alert buzz** and allow notifications.
3. Close the tab.
4. Publish a notice as CR (or insert a row into `notices`).
5. The service worker (`sw.js`) shows the notification and buzzes; tapping it
   opens the class notices (or the CR report inbox for a report alert).

The service worker is registered relatively (`sw.js`), so it works under the
GitHub Pages `/ClassHub/` subpath.

## Buzz in silent mode

No website can force notification **sound** while Android is on Silent or Do
Not Disturb; the OS owns the ringer. What this app does instead is notify with
a vibration pattern:

- Android normally allows vibration in plain Silent mode.
- In Do Not Disturb, the user must allow it once:
  Android Settings → Apps → ClassHub (or Chrome) → Notifications → enable
  **Vibrate**, and allow **Override Do Not Disturb** if offered.

If the phone is on "Mute" with vibration disabled, Android blocks the buzz too.
