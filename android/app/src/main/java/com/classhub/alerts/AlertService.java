package com.classhub.alerts;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AlertService extends Service {
    static volatile boolean running;
    /* Fast path is the Realtime socket. Polling is the fallback when it is
       down: every 5 seconds until the socket reconnects. */
    private static final long POLL_MS = 5_000L;
    private static final long POLL_MS_CONNECTED = 60_000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Runnable tick = this::pollNow;
    private final Set<Long> seenNotices = new LinkedHashSet<>();
    private final Set<Long> seenReports = new LinkedHashSet<>();
    private SessionStore store;
    private RealtimeAlerts realtime;
    private volatile boolean polling;
    private long lastErrorAt;
    private long authRetryAt;

    private final RealtimeAlerts.Listener realtimeListener = new RealtimeAlerts.Listener() {
        @Override
        public void onRealtimeNotice(JSONObject record) {
            notifyNotice(record);
        }

        @Override
        public void onRealtimeReport(JSONObject record) {
            notifyReport(record);
        }

        @Override
        public void onRealtimeConnected() {
            /* Catch up on anything published while the socket was down. */
            pollNow();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        store = new SessionStore(this);
        realtime = new RealtimeAlerts(store, realtimeListener);
        AlertNotifier.createChannels(this);
        running = true;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (store == null) store = new SessionStore(this);
        if (!store.isLoggedIn()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        AlertNotifier.ensureBypassDnd(this);
        startInForeground();
        schedule(0);
        if (realtime != null) realtime.start();
        return START_STICKY;
    }

    private void startInForeground() {
        Intent open = new Intent(this, WebActivity.class);
        open.putExtra(WebActivity.EXTRA_URL, Config.SITE_URL);
        open.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 10, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, AlertNotifier.CHANNEL_SERVICE)
                .setSmallIcon(R.drawable.ic_stat_alert)
                .setContentTitle("ClassHub is on")
                .setContentText("Listening for class notices and PDF reports")
                .setOngoing(true)
                .setContentIntent(pi)
                .setCategory(Notification.CATEGORY_SERVICE)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(1, n);
        }
    }

    private void schedule(long delay) {
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, delay);
    }

    private void pollNow() {
        if (!store.isLoggedIn()) {
            stopSelf();
            return;
        }
        if (polling) {
            schedule(POLL_MS);
            return;
        }
        polling = true;
        io.execute(() -> {
            try {
                pollOnce();
                lastErrorAt = 0;
                authRetryAt = 0;
            } catch (AuthClient.ApiException e) {
                if (e.status == 400 || e.status == 401 || e.status == 403) {
                    // Never sign the user out from the background. The session
                    // is kept and retried quietly; opening the app can renew it.
                    authRetryAt = System.currentTimeMillis() + 5 * 60_000L;
                } else {
                    quietError("Alerts paused: " + e.getMessage());
                }
            } catch (Exception ignored) {
                // Network hiccup. Keep the listener alive and retry.
            } finally {
                polling = false;
                long delay = realtime != null && realtime.isConnected()
                        ? POLL_MS_CONNECTED : POLL_MS;
                if (authRetryAt > System.currentTimeMillis()) {
                    delay = authRetryAt - System.currentTimeMillis();
                }
                schedule(delay);
            }
        });
    }

    private void pollOnce() throws Exception {
        try {
            pollWithToken(AuthClient.freshToken(store));
        } catch (AuthClient.ApiException e) {
            if (e.status != 400 && e.status != 401 && e.status != 403) throw e;
            // The token may have been rotated elsewhere. Get a fresh one and retry once.
            pollWithToken(AuthClient.forceToken(store));
        }
    }

    private void pollWithToken(String token) throws Exception {
        String sinceNotice = store.getLastNotice();
        if (sinceNotice.isEmpty()) {
            store.setLastNotice(SessionStore.isoNow());
        } else {
            JSONArray notices = AuthClient.pollNotices(token, sinceNotice);
            for (int i = 0; i < notices.length(); i++) {
                notifyNotice(notices.getJSONObject(i));
            }
        }

        String sinceReport = store.getLastReport();
        if (sinceReport.isEmpty()) {
            store.setLastReport(SessionStore.isoNow());
        } else {
            JSONArray reports = AuthClient.pollReports(token, sinceReport);
            for (int i = 0; i < reports.length(); i++) {
                notifyReport(reports.getJSONObject(i));
            }
        }
    }

    private void notifyNotice(JSONObject o) {
        long id = o.optLong("id", 0);
        if (!remember(seenNotices, id)) return;

        String ts = o.optString("created_at", "");
        if (!ts.isEmpty()) {
            String last = store.getLastNotice();
            if (last.isEmpty() || ts.compareTo(last) > 0) store.setLastNotice(ts);
        }

        String title = o.isNull("title") ? "New notice" : o.optString("title", "New notice");
        String content = o.isNull("content") ? "" : o.optString("content", "");
        if (title.startsWith("[Assignment]")) {
            title = "New assignment: " + title.substring(13).trim();
        } else {
            title = "New notice: " + title;
        }
        String body = clean(content, 240);
        if (body.isEmpty()) body = "Open ClassHub to read it.";
        AlertNotifier.alert(this, title, body, Config.SITE_URL + "#notices");
    }

    private void notifyReport(JSONObject o) {
        long id = o.optLong("id", 0);
        if (!remember(seenReports, id)) return;

        String ts = o.optString("created_at", "");
        if (!ts.isEmpty()) {
            String last = store.getLastReport();
            if (last.isEmpty() || ts.compareTo(last) > 0) store.setLastReport(ts);
        }

        if (o.has("status") && !"open".equals(o.optString("status", "open"))) return;
        String reporter = o.optString("reporter_id", "");
        if (!reporter.isEmpty() && reporter.equals(store.getUserId())) return;

        int page = o.optInt("page_number", 0);
        String text = o.isNull("reported_text") ? "" : clean(o.optString("reported_text", ""), 180);
        String body = "Page " + page + (text.isEmpty() ? "" : ": " + text);
        AlertNotifier.alert(this, "PDF text report", body, Config.SITE_URL + "#pdf-reports");
    }

    /** Realtime and the REST poll must not alert twice for the same row. */
    private static boolean remember(Set<Long> seen, long id) {
        if (id <= 0) return true;
        synchronized (seen) {
            if (!seen.add(id)) return false;
            if (seen.size() > 300) {
                Iterator<Long> it = seen.iterator();
                it.next();
                it.remove();
            }
        }
        return true;
    }

    private void quietError(String message) {
        long now = System.currentTimeMillis();
        if (now - lastErrorAt < 15 * 60_000L) return;
        lastErrorAt = now;
        AlertNotifier.alert(this, "ClassHub", message, Config.SITE_URL);
    }

    private static String clean(String s, int max) {
        if (s == null) return "";
        String oneLine = s.replaceAll("\\s+", " ").trim();
        return oneLine.length() > max ? oneLine.substring(0, max - 1) + "…" : oneLine;
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacks(tick);
        if (realtime != null) realtime.stop();
        io.shutdownNow();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
