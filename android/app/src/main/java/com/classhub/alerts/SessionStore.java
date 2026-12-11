package com.classhub.alerts;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

final class SessionStore {
    private static final String PREFS = "classhub_alerts";
    private final SharedPreferences p;

    SessionStore(Context c) {
        p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    boolean isLoggedIn() {
        return !getAccess().isEmpty() && !getRefresh().isEmpty();
    }

    String getAccess() {
        return p.getString("access_token", "");
    }

    String getRefresh() {
        return p.getString("refresh_token", "");
    }

    String getEmail() {
        return p.getString("email", "");
    }

    String getPendingEmail() {
        return p.getString("pending_email", "");
    }

    String getUserId() {
        return p.getString("user_id", "");
    }

    long getExpiresAt() {
        return p.getLong("expires_at", 0L);
    }

    boolean expiresSoon() {
        return System.currentTimeMillis() > getExpiresAt() - 120_000L;
    }

    String getVerifier() {
        return p.getString("code_verifier", "");
    }

    String getLastNotice() {
        return p.getString("last_notice", "");
    }

    String getLastReport() {
        return p.getString("last_report", "");
    }

    void saveSession(AuthClient.Session s) {
        p.edit()
                .putString("access_token", s.accessToken)
                .putString("refresh_token", s.refreshToken)
                .putString("email", s.email)
                .putString("user_id", s.userId)
                .putLong("expires_at", s.expiresAt)
                .apply();
    }

    void updateTokens(AuthClient.Session s) {
        SharedPreferences.Editor e = p.edit()
                .putString("access_token", s.accessToken)
                .putString("refresh_token", s.refreshToken)
                .putLong("expires_at", s.expiresAt);
        if (!s.email.isEmpty()) e.putString("email", s.email);
        if (!s.userId.isEmpty()) e.putString("user_id", s.userId);
        e.apply();
    }

    void setPendingEmail(String email) {
        p.edit().putString("pending_email", email).apply();
    }

    void saveVerifier(String verifier) {
        p.edit().putString("code_verifier", verifier).apply();
    }

    void clearVerifier() {
        p.edit().remove("code_verifier").apply();
    }

    void setLastNotice(String ts) {
        p.edit().putString("last_notice", ts).apply();
    }

    void setLastReport(String ts) {
        p.edit().putString("last_report", ts).apply();
    }

    void initBaseline() {
        String now = isoNow();
        SharedPreferences.Editor e = p.edit();
        if (getLastNotice().isEmpty()) e.putString("last_notice", now);
        if (getLastReport().isEmpty()) e.putString("last_report", now);
        e.apply();
    }

    void clear() {
        p.edit().clear().apply();
    }

    static String isoNow() {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date());
    }
}
