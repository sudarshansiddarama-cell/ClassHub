package com.classhub.alerts;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Base64;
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

    String getUserJson() {
        return p.getString("user_json", "");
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
        SharedPreferences.Editor e = p.edit()
                .putString("access_token", s.accessToken)
                .putString("refresh_token", s.refreshToken)
                .putString("email", s.email)
                .putString("user_id", s.userId)
                .putLong("expires_at", s.expiresAt);
        if (s.userJson != null && !s.userJson.isEmpty()) e.putString("user_json", s.userJson);
        e.apply();
    }

    void updateTokens(AuthClient.Session s) {
        SharedPreferences.Editor e = p.edit()
                .putString("access_token", s.accessToken)
                .putString("refresh_token", s.refreshToken)
                .putLong("expires_at", s.expiresAt);
        if (!s.email.isEmpty()) e.putString("email", s.email);
        if (!s.userId.isEmpty()) e.putString("user_id", s.userId);
        if (s.userJson != null && !s.userJson.isEmpty()) e.putString("user_json", s.userJson);
        e.apply();
    }

    void saveUserJson(String userJson) {
        if (userJson != null && !userJson.isEmpty()) {
            p.edit().putString("user_json", userJson).apply();
        }
    }

    /**
     * The exact localStorage session shape used by supabase-js. The WebView
     * shell injects this so the page boots already signed in, and the native
     * alert service remains the single owner of the refresh token.
     */
    String sessionJson() {
        if (!isLoggedIn()) return "";
        try {
            JSONObject o = new JSONObject();
            long expiresAt = getExpiresAt();
            long now = System.currentTimeMillis();
            o.put("access_token", getAccess());
            o.put("token_type", "bearer");
            o.put("expires_at", expiresAt > 0 ? expiresAt / 1000L : (now / 1000L) + 3600L);
            o.put("expires_in", expiresAt > now ? (expiresAt - now) / 1000L : 0L);
            o.put("refresh_token", getRefresh());

            String rawUser = getUserJson();
            if (!rawUser.isEmpty()) {
                o.put("user", new JSONObject(rawUser));
            } else {
                JSONObject u = new JSONObject();
                u.put("id", getUserId());
                u.put("email", getEmail());
                u.put("aud", "authenticated");
                u.put("role", "authenticated");
                u.put("user_metadata", new JSONObject());
                o.put("user", u);
            }
            return o.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Persist a session written by supabase-js inside the WebView. */
    void saveWebSession(String json) {
        if (json == null || json.isEmpty()) return;
        try {
            JSONObject o = new JSONObject(json);
            String access = o.optString("access_token", "");
            String refresh = o.optString("refresh_token", "");
            if (access.isEmpty() || refresh.isEmpty()) return;

            // Never replace the stored session with an older one (for example
            // when the web view saves a session that the native service has
            // already refreshed and rotated).
            long incomingExp = jwtExpiry(access);
            long storedExp = jwtExpiry(getAccess());
            if (incomingExp > 0 && storedExp > 0 && incomingExp < storedExp) return;

            long expires = o.optLong("expires_at", 0L);
            if (expires > 0 && expires < 10_000_000_000L) expires *= 1000L;

            String email = getEmail();
            String userId = getUserId();
            String userJson = getUserJson();
            JSONObject u = o.optJSONObject("user");
            if (u != null) {
                userJson = u.toString();
                email = u.optString("email", email);
                userId = u.optString("id", userId);
            }

            SharedPreferences.Editor e = p.edit()
                    .putString("access_token", access)
                    .putString("refresh_token", refresh)
                    .putLong("expires_at", expires);
            if (!email.isEmpty()) e.putString("email", email);
            if (!userId.isEmpty()) e.putString("user_id", userId);
            if (!userJson.isEmpty()) e.putString("user_json", userJson);
            e.apply();
        } catch (Exception ignored) {
            // Ignore malformed web sessions; the native session stays in use.
        }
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

    /** Unix expiry (seconds) from a Supabase access token, or 0 if unreadable. */
    private static long jwtExpiry(String token) {
        try {
            String[] parts = token.split("\\.");
            if (parts.length < 2) return 0;
            JSONObject payload = new JSONObject(new String(
                    Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));
            return payload.optLong("exp", 0L);
        } catch (Exception e) {
            return 0L;
        }
    }
}
