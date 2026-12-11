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
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;

import java.util.concurrent.atomic.AtomicInteger;

final class AlertNotifier {
    static final String CHANNEL_SERVICE = "classhub_service_v1";
    static final String CHANNEL_ALERTS = "classhub_alerts_v1";

    private static final AtomicInteger IDS = new AtomicInteger(1000);
    private static MediaPlayer player;
    private static Ringtone ringtone;
    private static Handler stopHandler;
    private static PowerManager.WakeLock wakeLock;
    private static NotificationManager notificationManager;
    private static AudioManager audioManager;
    private static int savedFilter = -1;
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
        alerts.setDescription("Rings for new notices and PDF reports, even in Silent mode");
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

        Intent stop = new Intent(c, StopAlarmReceiver.class);
        PendingIntent stopPi = PendingIntent.getBroadcast(c, 9001, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification n = new Notification.Builder(c, CHANNEL_ALERTS)
                .setSmallIcon(R.drawable.ic_stat_alert)
                .setColor(0xFF0B6BCB)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_ALARM)
                .setPriority(Notification.PRIORITY_MAX)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(openPi)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_media_pause, "Stop ringing", stopPi).build())
                .build();
        nm.notify(id, n);
    }

    static void testRing(Context c) {
        alert(c,
                "Test ring",
                "If you can hear this while the phone is Silent, real alerts will ring too.",
                Config.SITE_URL);
        ring(c, 8_000L);
    }

    static synchronized void ring(Context c, long ms) {
        stop();
        Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        if (uri == null) uri = Settings.System.DEFAULT_ALARM_ALERT_URI;
        if (uri == null) return;

        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();

        // Lift DND and raise the alarm stream only for the ring, then restore both.
        try {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            if (nm != null && nm.isNotificationPolicyAccessGranted()) {
                int filter = nm.getCurrentInterruptionFilter();
                if (filter > NotificationManager.INTERRUPTION_FILTER_ALL) {
                    notificationManager = nm;
                    savedFilter = filter;
                    nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL);
                }
            }
        } catch (Exception ignored) {
            // DND access can be revoked at any time.
        }
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                int volume = am.getStreamVolume(AudioManager.STREAM_ALARM);
                int max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
                int wanted = Math.max(1, (max * 3) / 4);
                if (volume < wanted) {
                    audioManager = am;
                    savedAlarmVolume = volume;
                    am.setStreamVolume(AudioManager.STREAM_ALARM, wanted, 0);
                }
            }
        } catch (Exception ignored) {
            // Some devices lock stream volume; the current volume is used.
        }

        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ClassHubAlerts:ring");
            wakeLock.acquire(ms + 10_000L);
        }

        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(attrs);
            mp.setDataSource(c, uri);
            mp.setLooping(true);
            mp.prepare();
            mp.start();
            player = mp;
        } catch (Exception e) {
            try {
                Ringtone r = RingtoneManager.getRingtone(c, uri);
                if (r != null) {
                    r.setAudioAttributes(attrs);
                    r.play();
                    ringtone = r;
                }
            } catch (Exception ignored) {
                // No alarm sound available on this device.
            }
        }

        stopHandler = new Handler(Looper.getMainLooper());
        stopHandler.postDelayed(AlertNotifier::stop, ms);
    }

    static synchronized void stop() {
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
        if (ringtone != null) {
            try {
                if (ringtone.isPlaying()) ringtone.stop();
            } catch (Exception ignored) {
                // Already stopped.
            }
            ringtone = null;
        }
        if (wakeLock != null) {
            if (wakeLock.isHeld()) wakeLock.release();
            wakeLock = null;
        }
        if (notificationManager != null && savedFilter != -1) {
            try {
                notificationManager.setInterruptionFilter(savedFilter);
            } catch (Exception ignored) {
                // DND access was revoked.
            }
            notificationManager = null;
            savedFilter = -1;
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
