package com.classhub.alerts;

final class Config {
    static final String SUPABASE_URL = "https://oekunhqzhwwjfrcaiuit.supabase.co";
    static final String SUPABASE_KEY = "sb_publishable_EyHZW0-TGp2-LfsS3KHB5w_0mmjSCsY";
    static final String SITE_URL = "https://sudarshansiddarama-cell.github.io/ClassHub/";
    static final String APK_URL = SITE_URL + "downloads/ClassHubAlerts.apk";
    static final String VERSION_URL = SITE_URL + "downloads/version.json";
    static final String AUTH_REDIRECT =
            "https://sudarshansiddarama-cell.github.io/ClassHub/auth-callback.html";
    /** localStorage key used by supabase-js for the signed-in session. */
    static final String AUTH_STORAGE_KEY =
            "sb-oekunhqzhwwjfrcaiuit-auth-token";

    private Config() {}
}
