package com.classhub.alerts;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

final class AuthClient {
    static final class Session {
        String accessToken = "";
        String refreshToken = "";
        String email = "";
        String userId = "";
        String userJson = "";
        long expiresAt = 0L;
    }

    static final class Profile {
        boolean hasClass = false;
        String className = "";
        String displayName = "";
        String role = "";
    }

    static final class ApiException extends Exception {
        final int status;

        ApiException(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    private AuthClient() {}

    static void sendMagicLink(String email, String challenge) throws Exception {
        JSONObject b = new JSONObject();
        b.put("email", email);
        b.put("create_user", true);
        b.put("code_challenge", challenge);
        b.put("code_challenge_method", "s256");
        req("POST", "/auth/v1/otp?redirect_to=" + enc(Config.AUTH_REDIRECT), b.toString(), null);
    }

    static Session exchangeCode(String code, String verifier) throws Exception {
        JSONObject b = new JSONObject();
        b.put("auth_code", code);
        b.put("code_verifier", verifier);
        return parseSession(req("POST", "/auth/v1/token?grant_type=pkce", b.toString(), null));
    }

    static Session verifyEmailToken(String email, String token) throws Exception {
        JSONObject b = new JSONObject();
        b.put("type", "magiclink");
        b.put("email", email);
        b.put("token", token);
        return parseSession(req("POST", "/auth/v1/verify", b.toString(), null));
    }

    static Session refresh(String refreshToken) throws Exception {
        JSONObject b = new JSONObject();
        b.put("refresh_token", refreshToken);
        return parseSession(req("POST", "/auth/v1/token?grant_type=refresh_token", b.toString(), null));
    }

    static Session fromImplicit(String access, String refresh, long expiresIn) {
        Session s = new Session();
        s.accessToken = access;
        s.refreshToken = refresh == null ? "" : refresh;
        s.expiresAt = System.currentTimeMillis() + expiresIn * 1000L;
        try {
            String[] parts = access.split("\\.");
            JSONObject o = new JSONObject(new String(
                    Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));
            s.userId = o.optString("sub", "");
            s.email = o.optString("email", "");
        } catch (Exception ignored) {
            // The session still works; the user id is only needed to skip own reports.
        }
        return s;
    }

    private static final Object REFRESH_LOCK = new Object();

    static String freshToken(SessionStore store) throws Exception {
        synchronized (REFRESH_LOCK) {
            if (!store.expiresSoon()) return store.getAccess();
            return refreshLocked(store);
        }
    }

    /** Refreshes even when the access token does not look expired (after a 401). */
    static String forceToken(SessionStore store) throws Exception {
        synchronized (REFRESH_LOCK) {
            return refreshLocked(store);
        }
    }

    private static String refreshLocked(SessionStore store) throws Exception {
        String used = store.getRefresh();
        if (used.isEmpty()) throw new ApiException(401, "No refresh token.");
        try {
            return applyRefresh(store, used);
        } catch (ApiException e) {
            boolean rejected = e.status == 400 || e.status == 401 || e.status == 403;
            String latest = store.getRefresh();
            // The web view can rotate the token while this request is in flight.
            if (rejected && !latest.isEmpty() && !latest.equals(used)) {
                return applyRefresh(store, latest);
            }
            throw e;
        }
    }

    private static String applyRefresh(SessionStore store, String refreshToken) throws Exception {
        Session s = refresh(refreshToken);
        if (s.email.isEmpty()) s.email = store.getEmail();
        if (s.userId.isEmpty()) s.userId = store.getUserId();
        store.updateTokens(s);
        return s.accessToken;
    }

    static Profile getProfile(String token, String userId) throws Exception {
        Profile p = new Profile();
        String path = "/rest/v1/profiles?id=eq." + enc(userId)
                + "&select=display_name,role,class_id";
        JSONArray arr = new JSONArray(req("GET", path, null, token));
        if (arr.length() > 0) {
            JSONObject o = arr.getJSONObject(0);
            p.displayName = o.optString("display_name", "");
            p.role = o.optString("role", "");
            p.hasClass = !o.isNull("class_id") && !o.optString("class_id", "").isEmpty();
        }
        String raw = req("POST", "/rest/v1/rpc/my_class", "{}", token).trim();
        if (!raw.isEmpty() && !raw.equals("null")) {
            JSONObject c = new JSONObject(raw);
            p.className = c.optString("name", "");
            p.hasClass = !p.className.isEmpty();
        }
        return p;
    }

    static String getUserJson(String token) throws Exception {
        return req("GET", "/auth/v1/user", null, token);
    }

    static JSONArray pollNotices(String token, String since) throws Exception {
        String path = "/rest/v1/notices?select=id,title,content,created_at"
                + "&created_at=gt." + enc(since)
                + "&order=created_at.asc&limit=10";
        return new JSONArray(req("GET", path, null, token));
    }

    static JSONArray pollReports(String token, String since) throws Exception {
        String path = "/rest/v1/pdf_text_reports?select=id,pdf_id,page_number,reported_text,reporter_id,created_at"
                + "&status=eq.open&created_at=gt." + enc(since)
                + "&order=created_at.asc&limit=10";
        return new JSONArray(req("GET", path, null, token));
    }

    private static Session parseSession(String json) throws Exception {
        JSONObject o = new JSONObject(json);
        Session s = new Session();
        s.accessToken = o.optString("access_token", "");
        s.refreshToken = o.optString("refresh_token", "");
        s.expiresAt = System.currentTimeMillis() + o.optLong("expires_in", 3600L) * 1000L;
        JSONObject u = o.optJSONObject("user");
        if (u != null) {
            s.userId = u.optString("id", "");
            s.email = u.optString("email", "");
            s.userJson = u.toString();
        }
        if (s.accessToken.isEmpty() || s.refreshToken.isEmpty()) {
            throw new ApiException(500, "Sign-in did not return a session. Request a new link.");
        }
        return s;
    }

    private static String req(String method, String path, String body, String token) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(Config.SUPABASE_URL + path).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(15_000);
        c.setReadTimeout(20_000);
        c.setRequestProperty("apikey", Config.SUPABASE_KEY);
        c.setRequestProperty("Accept", "application/json");
        if (token != null && !token.isEmpty()) {
            c.setRequestProperty("Authorization", "Bearer " + token);
        }
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }
        }
        int code = c.getResponseCode();
        InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
        StringBuilder sb = new StringBuilder();
        if (is != null) {
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
        }
        String text = sb.toString();
        if (code >= 400) {
            throw new ApiException(code, errorMessage(text, code));
        }
        return text;
    }

    private static String errorMessage(String text, int code) {
        try {
            JSONObject o = new JSONObject(text);
            Object err = o.opt("error");
            if (err instanceof JSONObject) {
                String m = ((JSONObject) err).optString("message", "");
                if (!m.isEmpty()) return m;
            }
            String m = o.optString("msg", "");
            if (m.isEmpty()) m = o.optString("message", "");
            if (m.isEmpty()) m = o.optString("error_description", "");
            if (!m.isEmpty()) return m;
        } catch (Exception ignored) {
            // Fall through to the status line.
        }
        return "Request failed (HTTP " + code + ")";
    }

    private static String enc(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return value;
        }
    }

    static String sha256Challenge(String verifier) throws Exception {
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest(verifier.getBytes(StandardCharsets.US_ASCII));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    }
}
