package com.classhub.alerts;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.util.Patterns;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.net.URLDecoder;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    static final String EXTRA_STATUS = "classhub_home_status";
    private static final int REQ_NOTIF = 41;
    private static final int COLOR_PRIMARY = Color.rgb(11, 107, 203);
    private static final int COLOR_TEXT = Color.rgb(21, 32, 45);
    private static final int COLOR_MUTED = Color.rgb(95, 107, 124);
    private static final int COLOR_ERROR = Color.rgb(160, 35, 35);
    private static final int COLOR_CARD = Color.rgb(242, 246, 252);

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private SessionStore store;
    private TextView status;
    private TextView account;
    private TextView classLine;
    private LinearLayout authBox;
    private LinearLayout signedBox;
    private LinearLayout pasteBox;
    private EditText emailInput;
    private EditText pasteInput;
    private Button sendBtn;
    private Button notifBtn;
    private Button dndBtn;
    private Button batteryBtn;
    private Button restartBtn;

    private boolean busy;
    private boolean launching;
    private boolean autoOpened;
    private boolean pumpQueued;
    private boolean profileFetched;
    private long profileAt;
    private boolean hasClass;
    private String className = "";
    private String role = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new SessionStore(this);
        buildUi();
        handleAuthIntent(getIntent());
        applyHomeStatus(getIntent());
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(26), dp(22), dp(32));
        scroll.addView(root);

        root.addView(text("ClassHub", 28, COLOR_TEXT, true));
        root.addView(text("Notes, PDFs, timetable and class alerts — all in one app.", 15, COLOR_MUTED, false));
        root.addView(text("Alerts ring even when your phone is Silent. PDF reports go only to your CR.", 13, COLOR_MUTED, false));

        status = text("", 14, COLOR_TEXT, false);
        GradientDrawable statusBg = new GradientDrawable();
        statusBg.setColor(COLOR_CARD);
        statusBg.setCornerRadius(dp(10));
        status.setBackground(statusBg);
        status.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = dp(16);
        root.addView(status, statusLp);

        authBox = new LinearLayout(this);
        authBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(authBox);

        authBox.addView(label("Gmail address"));
        emailInput = new EditText(this);
        emailInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        emailInput.setHint("you@gmail.com");
        emailInput.setSingleLine(true);
        authBox.addView(emailInput);

        sendBtn = primary("Email me a sign-in link");
        sendBtn.setOnClickListener(v -> sendLink());
        authBox.addView(sendBtn);
        authBox.addView(text("Tap the link in that email. It opens this app and signs you in.", 13, COLOR_MUTED, false));

        Button pasteToggle = secondary("Link didn't open the app? Paste it here");
        pasteToggle.setOnClickListener(v -> pasteBox.setVisibility(
                pasteBox.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        authBox.addView(pasteToggle);

        pasteBox = new LinearLayout(this);
        pasteBox.setOrientation(LinearLayout.VERTICAL);
        pasteBox.setVisibility(View.GONE);
        pasteInput = new EditText(this);
        pasteInput.setHint("Paste the link from the email or browser");
        pasteInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        pasteInput.setMinLines(2);
        pasteInput.setMaxLines(4);
        pasteBox.addView(pasteInput);
        Button pasteBtn = secondary("Use pasted link");
        pasteBtn.setOnClickListener(v -> {
            String raw = pasteInput.getText().toString().trim().replace("&amp;", "&");
            if (raw.isEmpty()) {
                toast("Paste a link first.");
                return;
            }
            handleAuthUri(Uri.parse(raw));
        });
        pasteBox.addView(pasteBtn);
        authBox.addView(pasteBox);

        signedBox = new LinearLayout(this);
        signedBox.setOrientation(LinearLayout.VERTICAL);
        signedBox.setVisibility(View.GONE);
        root.addView(signedBox);

        account = text("", 16, COLOR_TEXT, true);
        signedBox.addView(account);
        classLine = text("", 14, COLOR_MUTED, false);
        signedBox.addView(classLine);

        Button openBtn = primary("Open ClassHub");
        openBtn.setOnClickListener(v -> openClassHub());
        signedBox.addView(openBtn);

        notifBtn = secondary("Allow notifications");
        notifBtn.setOnClickListener(v -> requestNotifications());
        signedBox.addView(notifBtn);

        dndBtn = secondary("Allow Do Not Disturb override");
        dndBtn.setOnClickListener(v -> openDndSettings());
        signedBox.addView(dndBtn);

        batteryBtn = secondary("Keep running in background");
        batteryBtn.setOnClickListener(v -> requestBatteryExemption());
        signedBox.addView(batteryBtn);

        Button testBtn = primary("Test ring (even in Silent)");
        testBtn.setOnClickListener(v -> {
            AlertNotifier.testRing(this);
            setStatus("Test ring playing for 8 seconds. Turn Silent on to hear it.", false);
        });
        signedBox.addView(testBtn);

        restartBtn = secondary("Start alert listener");
        restartBtn.setOnClickListener(v -> {
            startAlerts();
            setStatus("Alert listener started. It checks every 20 seconds.", false);
        });
        signedBox.addView(restartBtn);

        Button signOutBtn = secondary("Sign out");
        signOutBtn.setOnClickListener(v -> signOut());
        signedBox.addView(signOutBtn);

        root.addView(text("For reliable alerts on Vivo/Android: allow notifications, allow DND override (it briefly lifts DND while an alert rings), exempt battery use, and enable Autostart for ClassHub. Keep Alarm volume up.", 12, COLOR_MUTED, false));

        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
        if (!store.isLoggedIn()) {
            return;
        }
        AlertNotifier.ensureBypassDnd(this);
        startAlerts();
        if (!profileFetched || System.currentTimeMillis() - profileAt > 60_000L) {
            fetchProfile();
        }
        if (launching) {
            schedulePermissions();
        } else if (!autoOpened) {
            startLaunchFlow();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleAuthIntent(intent);
        applyHomeStatus(intent);
    }

    private void applyHomeStatus(Intent intent) {
        if (intent == null || status == null) return;
        String message = intent.getStringExtra(EXTRA_STATUS);
        if (message != null && !message.isEmpty()) setStatus(message, false);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIF) {
            render();
            if (launching) schedulePermissions();
        }
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    private void render() {
        boolean logged = store.isLoggedIn();
        authBox.setVisibility(logged || launching ? View.GONE : View.VISIBLE);
        signedBox.setVisibility(logged && !launching ? View.VISIBLE : View.GONE);

        if (launching) return;

        if (!logged) {
            if (status.getText().length() == 0) setStatus("Sign in to open ClassHub.", false);
            return;
        }

        account.setText("Signed in as " + store.getEmail());
        if (!profileFetched) {
            classLine.setText("Checking your class…");
        } else if (!hasClass) {
            classLine.setText("No class yet. Join with your invite code inside ClassHub.");
        } else {
            classLine.setText("Class: " + className + ("cr".equals(role) ? " · CR" : ""));
        }

        boolean notif = notificationsAllowed();
        notifBtn.setText(notif ? "Notifications allowed ✓" : "Allow notifications");
        notifBtn.setEnabled(!notif);

        boolean dnd = dndAllowed();
        dndBtn.setText(dnd ? "DND override allowed ✓" : "Allow Do Not Disturb override");
        dndBtn.setEnabled(!dnd);

        boolean battery = batteryAllowed();
        batteryBtn.setText(battery ? "Background running allowed ✓" : "Keep running in background");
        batteryBtn.setEnabled(!battery);

        restartBtn.setText(AlertService.running ? "Restart alert listener" : "Start alert listener");
        if (status.getText().length() == 0) setStatus("ClassHub is ready. Alerts are on.", false);
    }

    private void sendLink() {
        String email = emailInput.getText().toString().trim();
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            toast("Enter a valid email address.");
            return;
        }
        if (busy) return;
        busy = true;
        sendBtn.setEnabled(false);
        setStatus("Sending sign-in link…", false);
        store.setPendingEmail(email);

        try {
            String verifier = randomVerifier();
            store.saveVerifier(verifier);
            String challenge = AuthClient.sha256Challenge(verifier);
            io.execute(() -> {
                try {
                    AuthClient.sendMagicLink(email, challenge);
                    ui.post(() -> {
                        busy = false;
                        sendBtn.setEnabled(true);
                        setStatus("Check " + email + ". Tap the link in the email; it opens this app and signs you in.", false);
                    });
                } catch (Exception e) {
                    ui.post(() -> {
                        busy = false;
                        sendBtn.setEnabled(true);
                        setStatus("Could not send link: " + e.getMessage(), true);
                    });
                }
            });
        } catch (Exception e) {
            busy = false;
            sendBtn.setEnabled(true);
            setStatus("Could not send link: " + e.getMessage(), true);
        }
    }

    private void handleAuthIntent(Intent intent) {
        if (intent == null) return;
        Uri data = intent.getData();
        if (data != null && "classhubalerts".equals(data.getScheme())) {
            handleAuthUri(data);
        }
    }

    private void handleAuthUri(Uri uri) {
        Map<String, String> p = parseParams(uri);
        String err = p.get("error_description");
        if (err == null || err.isEmpty()) err = p.get("error");
        if (err != null && !err.isEmpty()) {
            setStatus("Sign-in failed: " + err, true);
            return;
        }

        String access = p.get("access_token");
        if (access != null && !access.isEmpty()) {
            long expires = 3600L;
            try {
                expires = Long.parseLong(p.getOrDefault("expires_in", "3600"));
            } catch (Exception ignored) {
                // Default to one hour.
            }
            AuthClient.Session s = AuthClient.fromImplicit(access, p.get("refresh_token"), expires);
            if (s.email.isEmpty()) s.email = store.getPendingEmail();
            if (s.userId.isEmpty()) s.userId = store.getUserId();
            finishLogin(s);
            return;
        }

        String code = p.get("code");
        if (code != null && !code.isEmpty()) {
            String verifier = store.getVerifier();
            if (verifier.isEmpty()) {
                setStatus("This link was not requested by this app. Request a new link.", true);
                return;
            }
            setStatus("Finishing sign-in…", false);
            io.execute(() -> {
                try {
                    AuthClient.Session s = AuthClient.exchangeCode(code, verifier);
                    if (s.email.isEmpty()) s.email = store.getPendingEmail();
                    ui.post(() -> finishLogin(s));
                } catch (Exception e) {
                    ui.post(() -> setStatus("Sign-in failed: " + e.getMessage() + " Request a new link.", true));
                }
            });
            return;
        }

        String token = p.get("token");
        if (token != null && !token.isEmpty()) {
            String email = store.getPendingEmail();
            if (email.isEmpty()) email = store.getEmail();
            if (email.isEmpty()) {
                setStatus("Enter your email in the app first, then paste the link.", true);
                return;
            }
            final String mail = email;
            setStatus("Checking sign-in link…", false);
            io.execute(() -> {
                try {
                    AuthClient.Session s = AuthClient.verifyEmailToken(mail, token);
                    if (s.email.isEmpty()) s.email = mail;
                    ui.post(() -> finishLogin(s));
                } catch (Exception e) {
                    ui.post(() -> setStatus("That link was already used or expired. Request a new one.", true));
                }
            });
            return;
        }

        setStatus("That link did not contain a sign-in code. Request a new link.", true);
    }

    private void finishLogin(AuthClient.Session s) {
        if (s.accessToken.isEmpty() || s.refreshToken.isEmpty()) {
            setStatus("Sign-in did not return a session. Request a new link.", true);
            return;
        }
        store.saveSession(s);
        store.initBaseline();
        store.clearVerifier();
        profileFetched = false;
        setStatus("Signed in. Setting up alerts…", false);
        render();
        startAlerts();
        fetchProfile();
        startLaunchFlow();
    }

    private void startAlerts() {
        if (!store.isLoggedIn()) return;
        try {
            startForegroundService(new Intent(this, AlertService.class));
        } catch (Exception e) {
            setStatus("Could not start alerts: " + e.getMessage(), true);
        }
    }

    /** Already signed in: ask for the alert permissions, then go straight into ClassHub. */
    private void startLaunchFlow() {
        if (launching || autoOpened || !store.isLoggedIn()) return;
        launching = true;
        authBox.setVisibility(View.GONE);
        signedBox.setVisibility(View.GONE);
        setStatus("Setting up ClassHub — allow the prompts to keep alerts working.", false);
        advancePermissions();
    }

    private void schedulePermissions() {
        if (pumpQueued) return;
        pumpQueued = true;
        ui.postDelayed(() -> {
            pumpQueued = false;
            advancePermissions();
        }, 400);
    }

    private void advancePermissions() {
        if (!launching || autoOpened || isFinishing()) return;

        if (Build.VERSION.SDK_INT >= 33
                && !permAsked("notifications")
                && !notificationsAllowed()) {
            markPermAsked("notifications");
            setStatus("Allow notifications so ClassHub alerts can ring.", false);
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
            return;
        }

        if (!permAsked("dnd") && !dndAllowed()) {
            markPermAsked("dnd");
            setStatus("Allow ClassHub under Do Not Disturb access.", false);
            if (openDndSettings()) return;
        }

        if (!permAsked("battery") && !batteryAllowed()) {
            markPermAsked("battery");
            setStatus("Allow ClassHub to keep running in the background.", false);
            if (requestBatteryExemption()) return;
        }

        launching = false;
        openClassHub();
    }

    private boolean permAsked(String name) {
        return getSharedPreferences("classhub_permissions", MODE_PRIVATE)
                .getBoolean(name, false);
    }

    private void markPermAsked(String name) {
        getSharedPreferences("classhub_permissions", MODE_PRIVATE)
                .edit().putBoolean(name, true).apply();
    }

    private void fetchProfile() {
        if (!store.isLoggedIn()) return;
        final String uid = store.getUserId();
        io.execute(() -> {
            try {
                String token = AuthClient.freshToken(store);
                AuthClient.Profile p = AuthClient.getProfile(token, uid);
                ui.post(() -> {
                    profileFetched = true;
                    profileAt = System.currentTimeMillis();
                    hasClass = p.hasClass;
                    className = p.className;
                    role = p.role;
                    render();
                });
            } catch (Exception e) {
                ui.post(() -> {
                    profileFetched = true;
                    profileAt = System.currentTimeMillis();
                    render();
                });
            }
        });
    }

    private void signOut() {
        stopService(new Intent(this, AlertService.class));
        AlertNotifier.stop();
        store.clear();
        profileFetched = false;
        hasClass = false;
        className = "";
        role = "";
        render();
        setStatus("Signed out.", false);
    }

    private void requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33
                && !permAsked("notifications")
                && !notificationsAllowed()) {
            markPermAsked("notifications");
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        } catch (Exception e) {
            toast("Open Android Settings > Apps > ClassHub > Notifications.");
        }
    }

    private boolean openDndSettings() {
        try {
            Intent intent;
            if (Build.VERSION.SDK_INT >= 30) {
                intent = new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS);
                intent.putExtra(Settings.EXTRA_NOTIFICATION_POLICY_ACCESS_PACKAGE, getPackageName());
            } else {
                intent = new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
            }
            startActivity(intent);
            return true;
        } catch (Exception e) {
            toast("Open Settings > Notifications > Do Not Disturb.");
            return false;
        }
    }

    private boolean requestBatteryExemption() {
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
            return true;
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                return true;
            } catch (Exception e2) {
                toast("Open Settings > Apps > ClassHub > Battery > Unrestricted.");
                return false;
            }
        }
    }

    private boolean notificationsAllowed() {
        if (Build.VERSION.SDK_INT >= 33) {
            return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        return nm == null || nm.areNotificationsEnabled();
    }

    private boolean dndAllowed() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        return nm != null && nm.isNotificationPolicyAccessGranted();
    }

    private boolean batteryAllowed() {
        PowerManager pm = getSystemService(PowerManager.class);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private void openClassHub() {
        if (!store.isLoggedIn()) {
            toast("Sign in first.");
            return;
        }
        autoOpened = true;
        startActivity(new Intent(this, WebActivity.class));
    }

    private void setStatus(String message, boolean error) {
        status.setText(message);
        status.setTextColor(error ? COLOR_ERROR : COLOR_TEXT);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private TextView text(String value, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setPadding(0, dp(8), 0, dp(2));
        return t;
    }

    private TextView label(String value) {
        return text(value, 13, COLOR_MUTED, true);
    }

    private Button primary(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(Color.WHITE);
        b.setBackgroundTintList(ColorStateList.valueOf(COLOR_PRIMARY));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private Button secondary(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(COLOR_PRIMARY);
        b.setBackgroundTintList(ColorStateList.valueOf(Color.rgb(232, 238, 247)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static Map<String, String> parseParams(Uri uri) {
        Map<String, String> out = new LinkedHashMap<>();
        addParams(out, uri.getEncodedQuery());
        addParams(out, uri.getEncodedFragment());
        return out;
    }

    private static void addParams(Map<String, String> out, String raw) {
        if (raw == null) return;
        for (String pair : raw.split("&")) {
            int i = pair.indexOf('=');
            if (i <= 0) continue;
            try {
                String key = URLDecoder.decode(pair.substring(0, i).replace("+", "%2B"), "UTF-8");
                String value = URLDecoder.decode(pair.substring(i + 1).replace("+", "%2B"), "UTF-8");
                out.put(key, value);
            } catch (Exception ignored) {
                // Skip malformed pairs.
            }
        }
    }

    private static String randomVerifier() {
        byte[] bytes = new byte[48];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
