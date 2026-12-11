package com.classhub.alerts;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.os.Build;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/** Checks the published APK version and installs updates with the system installer. */
final class UpdateManager {
    static final class UpdateInfo {
        int versionCode;
        String versionName = "";
        String url = Config.APK_URL;
        String sha256 = "";
    }

    private UpdateManager() {}

    /** Returns the new version, or null when this install is already up to date. */
    static UpdateInfo fetch(Context c) throws Exception {
        HttpURLConnection conn = open(Config.VERSION_URL + "?t=" + System.currentTimeMillis(),
                2500, 2500);
        String body;
        try {
            body = readAll(conn.getInputStream());
        } finally {
            conn.disconnect();
        }

        JSONObject o = new JSONObject(body);
        UpdateInfo info = new UpdateInfo();
        info.versionCode = o.optInt("versionCode", 0);
        info.versionName = o.optString("versionName", "");
        info.url = o.optString("url", Config.APK_URL);
        info.sha256 = o.optString("sha256", "");
        if (info.versionCode <= 0) throw new IOException("Invalid update information.");

        PackageInfo installed = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
        if (info.versionCode <= installed.versionCode) return null;
        if (info.versionName.isEmpty()) info.versionName = "1.0." + info.versionCode;
        return info;
    }

    /** Downloads and verifies the APK, returning the local file. */
    static File download(Context c, UpdateInfo info) throws Exception {
        File dir = new File(c.getCacheDir(), "updates");
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("Cannot create the update folder.");
        File tmp = new File(dir, "update.tmp");
        File apk = new File(dir, "ClassHubAlerts.apk");

        HttpURLConnection conn = open(info.url, 10000, 30000);
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = conn.getInputStream();
             FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                digest.update(buffer, 0, read);
            }
        } finally {
            conn.disconnect();
        }

        String sha = hex(digest.digest());
        if (!info.sha256.isEmpty() && !sha.equalsIgnoreCase(info.sha256)) {
            tmp.delete();
            throw new IOException("The download was incomplete. Try again.");
        }

        PackageInfo archive = c.getPackageManager().getPackageArchiveInfo(tmp.getAbsolutePath(), 0);
        if (archive == null
                || !c.getPackageName().equals(archive.packageName)
                || archive.versionCode < info.versionCode) {
            tmp.delete();
            throw new IOException("The downloaded file is not a valid ClassHub update.");
        }

        if (apk.exists() && !apk.delete()) throw new IOException("Cannot replace the old update file.");
        if (!tmp.renameTo(apk)) throw new IOException("Cannot save the update file.");
        return apk;
    }

    /** Hands the APK to Android's package installer, which shows the Update button. */
    static void install(Context c, File apk) throws Exception {
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(c.getPackageName());
        int sessionId = installer.createSession(params);

        Intent result = new Intent(c, InstallResultReceiver.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
        PendingIntent pending = PendingIntent.getBroadcast(c, 4301, result, flags);

        try (PackageInstaller.Session session = installer.openSession(sessionId);
             InputStream in = new FileInputStream(apk)) {
            try (OutputStream out = session.openWrite("classhub-update", 0, apk.length())) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
                session.fsync(out);
            }
            session.commit(pending.getIntentSender());
        }
    }

    static void cleanup(Context c) {
        deleteTree(new File(c.getCacheDir(), "updates"));
    }

    private static HttpURLConnection open(String url, int connectMs, int readMs) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(connectMs);
        conn.setReadTimeout(readMs);
        conn.setUseCaches(false);
        conn.setRequestProperty("Cache-Control", "no-cache");
        conn.setRequestProperty("Accept", "application/json, application/vnd.android.package-archive");
        return conn;
    }

    private static String readAll(InputStream in) throws IOException {
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            return out.toString("UTF-8");
        } finally {
            in.close();
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteTree(child);
        }
        file.delete();
    }
}
