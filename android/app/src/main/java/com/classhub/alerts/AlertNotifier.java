package com.classhub.alerts;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

final class AlertNotifier {
    static final String CHANNEL_SERVICE = "classhub_service_v1";
    static final String CHANNEL_ALERTS = "classhub_alerts_v3";
    private static final String OLD_CHANNEL_ALERTS_V2 = "classhub_alerts_v2";
    private static final String OLD_CHANNEL_ALERTS_V1 = "classhub_alerts_v1";
    private static final long SOUND_MS = 8_000L;

    private static final AtomicInteger IDS = new AtomicInteger(1000);
    private static final Set<Integer> ALERT_IDS = Collections.synchronizedSet(new HashSet<>());

    private static MediaPlayer player;
    private static Handler stopHandler;
    private static PowerManager.WakeLock wakeLock;
    private static AudioManager audioManager;
    private static int savedAlarmVolume = -1;

    private AlertNotifier() {}

    static void createChannels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;

        NotificationChannel service = new NotificationChannel(
                CHANNEL_SERVICE, "Background listener", NotificationManager.IMPORTANCE_LOW);
        service.setDescription("Keeps ClassHub alerts connected");
        service.setShowBadge(false);
        nm.createNotificationChannel(service);

        NotificationChannel alerts = new NotificationChannel(
                CHANNEL_ALERTS, "Class alerts", NotificationManager.IMPORTANCE_HIGH);
        alerts.setDescription("Plays your phone's notification tone for new notices and PDF reports");
        // The tone is played by the app on the alarm stream so it is still heard in Silent mode.
        alerts.setSound(null, null);
        alerts.enableVibration(true);
        alerts.setVibrationPattern(new long[]{0, 400, 250, 400});
        try {
            alerts.setBypassDnd(true);
        } catch (Exception ignored) {
            // The user can grant DND access later; ensureBypassDnd recreates it.
        }
        alerts.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(alerts);

        try {
            nm.deleteNotificationChannel(OLD_CHANNEL_ALERTS_V2);
            nm.deleteNotificationChannel(OLD_CHANNEL_ALERTS_V1);
        } catch (Exception ignored) {
            // Nothing to clean up.
        }
    }

    static void ensureBypassDnd(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null || !nm.isNotificationPolicyAccessGranted()) return;
        NotificationChannel existing = nm.getNotificationChannel(CHANNEL_ALERTS);
        if (existing == null) {
            createChannels(c);
        } else if (!existing.canBypassDnd()) {
            nm.deleteNotificationChannel(CHANNEL_ALERTS);
            createChannels(c);
        }
    }

    static void alert(Context c, String title, String body, String url) {
        createChannels(c);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;

        int id = IDS.incrementAndGet();
        Intent open = new Intent(c, WebActivity.class);
        open.putExtra(WebActivity.EXTRA_URL, url);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPi = PendingIntent.getActivity(c, id, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent clear = new Intent(c, ClearAlertsReceiver.class);
        PendingIntent clearPi = PendingIntent.getBroadcast(c, 9002, clear,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification n = new Notification.Builder(c, CHANNEL_ALERTS)
                .setSmallIcon(R.drawable.ic_stat_alert)
                .setColor(0xFF0B6BCB)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setPriority(Notification.PRIORITY_HIGH)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(openPi)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_menu_close_clear_cancel,
                        "Clear all", clearPi).build())
                .build();
        nm.notify(id, n);
        ALERT_IDS.add(id);
        playSound(c);
    }

    static void testAlert(Context c) {
        alert(c,
                "Test notification",
                "This is your phone's notification tone, played even in Silent mode.",
                Config.SITE_URL);
    }

    static void clearAlerts(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        synchronized (ALERT_IDS) {
            for (int id : ALERT_IDS) nm.cancel(id);
            ALERT_IDS.clear();
        }
        stopSound();
    }

    private static synchronized void playSound(Context c) {
        stopSound();
        Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        if (uri == null) uri = Settings.System.DEFAULT_NOTIFICATION_URI;
        if (uri == null) return;

        boolean silent = false;
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        if (am != null && am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) {
            silent = true;
        }
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null && nm.getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL) {
            silent = true;
        }

        if (silent && am != null) {
            int max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
            int current = am.getStreamVolume(AudioManager.STREAM_ALARM);
            int wanted = Math.max(1, Math.round(max * 0.8f));
            if (current < wanted) {
                audioManager = am;
                savedAlarmVolume = current;
                try {
                    am.setStreamVolume(AudioManager.STREAM_ALARM, wanted, 0);
                } catch (Exception ignored) {
                    audioManager = null;
                    savedAlarmVolume = -1;
                }
            }
        }

        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(silent ? AudioAttributes.USAGE_ALARM : AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();

        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ClassHubAlerts:sound");
            wakeLock.acquire(SOUND_MS + 5_000L);
        }

        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(attrs);
            mp.setDataSource(c, uri);
            mp.setLooping(false);
            mp.setOnCompletionListener(p -> stopSound());
            mp.prepare();
            mp.start();
            player = mp;
        } catch (Exception e) {
            stopSound();
            return;
        }

        stopHandler = new Handler(Looper.getMainLooper());
        stopHandler.postDelayed(AlertNotifier::stopSound, SOUND_MS);
    }

    static synchronized void stopSound() {
        if (stopHandler != null) {
            stopHandler.removeCallbacksAndMessages(null);
            stopHandler = null;
        }
        if (player != null) {
            try {
                if (player.isPlaying()) player.stop();
            } catch (Exception ignored) {
                // Already stopped.
            }
            player.release();
            player = null;
        }
        if (wakeLock != null) {
            if (wakeLock.isHeld()) wakeLock.release();
            wakeLock = null;
        }
        if (audioManager != null && savedAlarmVolume != -1) {
            try {
                audioManager.setStreamVolume(AudioManager.STREAM_ALARM, savedAlarmVolume, 0);
            } catch (Exception ignored) {
                // Volume changed by the user.
            }
            audioManager = null;
            savedAlarmVolume = -1;
        }
    }
}
