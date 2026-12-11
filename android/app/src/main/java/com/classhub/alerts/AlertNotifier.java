package com.classhub.alerts;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.RingtoneManager;
import android.net.Uri;
import android.provider.Settings;

import java.util.concurrent.atomic.AtomicInteger;

final class AlertNotifier {
    static final String CHANNEL_SERVICE = "classhub_service_v1";
    static final String CHANNEL_ALERTS = "classhub_alerts_v2";
    private static final String OLD_CHANNEL_ALERTS = "classhub_alerts_v1";

    private static final AtomicInteger IDS = new AtomicInteger(1000);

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
        alerts.setDescription("Plays your phone's default notification sound for new notices and PDF reports");
        Uri sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        if (sound == null) sound = Settings.System.DEFAULT_NOTIFICATION_URI;
        if (sound != null) alerts.setSound(sound, null);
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
            // The old channel played no sound because the app rang separately.
            nm.deleteNotificationChannel(OLD_CHANNEL_ALERTS);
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
                .build();
        nm.notify(id, n);
    }

    static void testAlert(Context c) {
        alert(c,
                "Test notification",
                "This is your phone's normal notification sound.",
                Config.SITE_URL);
    }
}
