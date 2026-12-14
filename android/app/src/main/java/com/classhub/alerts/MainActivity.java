package com.classhub.alerts;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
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
    private EditText pasteInput;
    private Button notifBtn;
    private Button dndBtn;
    private Button batteryBtn;
    private Button restartBtn;

    private boolean launching;
    private boolean autoOpened;
    private boolean profileFetched;
    private long profileAt;
    private boolean hasClass;
    private String className = "";
    private String role = "";
    private boolean updateChecked;
    private boolean updateChecking;
    private boolean updatePromptShowing;
    private File pendingUpdateApk;
    private boolean installerLaunched;

    /* Opening screen: plays the ClassHub intro, then opens the app. */
    private FrameLayout introBox;
    private ScrollView homeScroll;
    private IntroAnimationView introAnimation;
    private MediaPlayer introSound;
    private boolean introPlaying;
    private boolean introAnimationDone;
    private boolean introSoundDone;
    private UpdateManager.UpdateInfo pendingUpdate;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new SessionStore(this);
        buildUi();
        boolean returning = getIntent() != null && getIntent().hasExtra(EXTRA_STATUS);
        if (savedInstanceState == null && !returning) startIntro();
        handleAuthIntent(getIntent());
        applyHomeStatus(getIntent());
    }

    private void buildUi() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Color.rgb(0, 1, 8));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.WHITE);
        homeScroll = scroll;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(26), dp(22), dp(32));
        scroll.addView(root);

        root.addView(text("ClassHub", 28, COLOR_TEXT, true));
        root.addView(text("Notes, PDFs, timetable and class alerts — all in one app.", 15, COLOR_MUTED, false));
        root.addView(text("Get a notification for new notices and CR PDF reports.", 13, COLOR_MUTED, false));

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

        authBox.addView(text("Sign in with your Google account to continue. No email links or codes needed.", 13, COLOR_MUTED, false));
        Button googleBtn = primary("Continue with Google");
        googleBtn.setOnClickListener(v -> signInWithGoogle());
        authBox.addView(googleBtn);

        Button pasteToggle = secondary("Browser didn't return to the app? Paste the link here");
        pasteToggle.setOnClickListener(v -> pasteBox.setVisibility(
                pasteBox.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        authBox.addView(pasteToggle);

        pasteBox = new LinearLayout(this);
        pasteBox.setOrientation(LinearLayout.VERTICAL);
        pasteBox.setVisibility(View.GONE);
        pasteInput = new EditText(this);
        pasteInput.setHint("Paste the classhubalerts:// link from the browser");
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

        Button testBtn = primary("Test notification sound");
        testBtn.setOnClickListener(v -> {
            AlertNotifier.testAlert(this);
            setStatus("Test notification sent. The phone's notification tone should play, even in Silent.", false);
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

        root.addView(text("For reliable alerts on Vivo/Android: allow notifications, allow DND override (so alerts can come through Do Not Disturb), exempt battery use, and enable Autostart for ClassHub. Keep notification volume up.", 12, COLOR_MUTED, false));

        frame.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        introBox = new FrameLayout(this);
        introBox.setBackgroundColor(Color.rgb(0, 1, 8));
        introBox.setClickable(true);
        introBox.setOnClickListener(v -> finishIntro());
        introBox.setVisibility(View.GONE);

        frame.addView(introBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(frame);
    }

    /* Opening screen: play the ClassHub intro animation, then open the app. */
    private void startIntro() {
        introPlaying = true;
        introAnimationDone = false;
        introSoundDone = true;
        introBox.setVisibility(View.VISIBLE);
        // Signed-in launches never need the sign-in / permission page behind the intro.
        if (store.isLoggedIn() && homeScroll != null) {
            homeScroll.setVisibility(View.INVISIBLE);
        }
        setIntroBarsHidden(true);

        // Prepare the sound before the first frame so playback and animation
        // start together and the clip is never cut off by the hand-off.
        prepareIntroSound();
        introAnimation = new IntroAnimationView(this, this::onIntroAnimationFinished);
        introBox.addView(introAnimation, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // The sound is already prepared, so both can start from one timestamp.
        long startAt = SystemClock.uptimeMillis();
        introAnimation.startAt(startAt);
        startIntroSound();

        // Safety net in case the animation or the sound never reports completion.
        ui.postDelayed(this::finishIntro, 9000);
    }

    /** Preloads the intro sound so it can start with the first animation frame. */
    private void prepareIntroSound() {
        releaseIntroSound();
        introSoundDone = true;
        // Like a notification, stay quiet while the phone is silenced.
        AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (audio != null && audio.getRingerMode() == AudioManager.RINGER_MODE_SILENT) return;
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            introSound = MediaPlayer.create(this, R.raw.classhub_intro_sound, attrs, 0);
            if (introSound == null) return;
            introSound.setVolume(0.6f, 0.6f);
            introSound.setOnCompletionListener(mp -> {
                introSoundDone = true;
                maybeFinishIntro();
            });
            introSound.setOnErrorListener((mp, what, extra) -> {
                introSoundDone = true;
                maybeFinishIntro();
                return true;
            });
            introSoundDone = false;
        } catch (Exception e) {
            releaseIntroSound();
            introSoundDone = true;
        }
    }

    private void startIntroSound() {
        if (introSound == null) {
            introSoundDone = true;
            return;
        }
        try {
            introSound.start();
        } catch (Exception e) {
            introSoundDone = true;
            releaseIntroSound();
        }
    }

    private void onIntroAnimationFinished() {
        introAnimationDone = true;
        maybeFinishIntro();
    }

    private void maybeFinishIntro() {
        if (!introPlaying || !introAnimationDone || !introSoundDone) return;
        finishIntro();
    }

    private void releaseIntroSound() {
        if (introSound == null) return;
        try {
            introSound.stop();
        } catch (Exception ignored) {
            // Already completed or released.
        }
        try {
            introSound.release();
        } catch (Exception ignored) {
            // Nothing left to release.
        }
        introSound = null;
    }

    private void finishIntro() {
        if (!introPlaying) return;
        introPlaying = false;
        releaseIntroSound();

        if (!store.isLoggedIn()) {
            hideIntro();
            render();
            return;
        }

        if (pendingUpdate != null) {
            UpdateManager.UpdateInfo info = pendingUpdate;
            pendingUpdate = null;
            showUpdateDialog(info);
            return;
        }

        // Keep the logo on screen while the version check started with the intro finishes.
        if (updateChecking) return;

        maybeAutoLaunch();
    }

    private void hideIntro() {
        releaseIntroSound();
        setIntroBarsHidden(false);
        if (introBox != null) introBox.setVisibility(View.GONE);
        if (introAnimation != null) introAnimation.stop();
    }

    private void setIntroBarsHidden(boolean hidden) {
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            // Lay out edge to edge while the intro is showing, so the logo is
            // centred on the real screen and not on the inset content area.
            window.setDecorFitsSystemWindows(!hidden);
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                if (hidden) {
                    controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                    controller.setSystemBarsBehavior(
                            WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                } else {
                    controller.show(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                }
            }
        } else {
            View decor = window.getDecorView();
            if (hidden) {
                decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            } else {
                decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
            }
        }
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.layoutInDisplayCutoutMode = hidden
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT;
            window.setAttributes(lp);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();

        if (installerLaunched) {
            // We are back without the app being replaced: the install was cancelled.
            installerLaunched = false;
            updatePromptShowing = false;
        }

        if (pendingUpdateApk != null) {
            if (getPackageManager().canRequestPackageInstalls()) {
                File apk = pendingUpdateApk;
                pendingUpdateApk = null;
                launchInstaller(apk);
            } else {
                // Came back from settings without granting the install permission.
                pendingUpdateApk = null;
                updatePromptShowing = false;
                setStatus("Update skipped. Tap the app again to update later.", false);
            }
        }

        if (!updateChecked && !updateChecking) {
            checkForUpdates();
        }

        if (!store.isLoggedIn()) {
            return;
        }
        AlertNotifier.ensureBypassDnd(this);
        startAlerts();
        if (!profileFetched || System.currentTimeMillis() - profileAt > 60_000L) {
            fetchProfile();
        }
        if (!autoOpened) maybeAutoLaunch();
    }

    private void checkForUpdates() {
        if (updateChecked || updateChecking) return;
        updateChecking = true;
        io.execute(() -> {
            UpdateManager.UpdateInfo found = null;
            try {
                found = UpdateManager.fetch(this);
            } catch (Exception ignored) {
                // No network or bad metadata: open the app normally.
            }
            final UpdateManager.UpdateInfo info = found;
            ui.post(() -> {
                updateChecking = false;
                updateChecked = true;
                if (info == null) {
                    maybeAutoLaunch();
                } else if (introPlaying) {
                    // Do not cover the intro with the update prompt; show it after the clip.
                    pendingUpdate = info;
                } else {
                    showUpdateDialog(info);
                }
            });
        });
    }

    private void maybeAutoLaunch() {
        if (!store.isLoggedIn() || autoOpened || launching || introPlaying) return;
        if (!updateChecked || updateChecking || updatePromptShowing) return;
        startLaunchFlow();
    }

    private void showUpdateDialog(UpdateManager.UpdateInfo info) {
        if (isFinishing()) return;
        updatePromptShowing = true;
        new AlertDialog.Builder(this)
                .setTitle("Update available")
                .setMessage("ClassHub " + info.versionName
                        + " is available. Install it to keep alerts working.")
                .setPositiveButton("Update now", (d, w) -> downloadUpdate(info))
                .setNegativeButton("Later", (d, w) -> {
                    updatePromptShowing = false;
                    maybeAutoLaunch();
                })
                .setOnCancelListener(d -> {
                    updatePromptShowing = false;
                    maybeAutoLaunch();
                })
                .show();
    }

    private void downloadUpdate(UpdateManager.UpdateInfo info) {
        updatePromptShowing = true;
        AlertDialog progress = new AlertDialog.Builder(this)
                .setTitle("Downloading update")
                .setMessage("Please wait a moment…")
                .setCancelable(false)
                .show();

        io.execute(() -> {
            try {
                File apk = UpdateManager.download(this, info);
                ui.post(() -> {
                    progress.dismiss();
                    if (getPackageManager().canRequestPackageInstalls()) {
                        launchInstaller(apk);
                    } else {
                        pendingUpdateApk = apk;
                        askInstallPermission();
                    }
                });
            } catch (Exception e) {
                ui.post(() -> {
                    progress.dismiss();
                    new AlertDialog.Builder(this)
                            .setTitle("Update failed")
                            .setMessage(e.getMessage() == null
                                    ? "Could not download the update."
                                    : e.getMessage())
                            .setPositiveButton("Try again", (d, w) -> downloadUpdate(info))
                            .setNegativeButton("Later", (d, w) -> {
                                updatePromptShowing = false;
                                maybeAutoLaunch();
                            })
                            .setOnCancelListener(d -> {
                                updatePromptShowing = false;
                                maybeAutoLaunch();
                            })
                            .show();
                });
            }
        });
    }

    private void askInstallPermission() {
        new AlertDialog.Builder(this)
                .setTitle("Allow ClassHub updates")
                .setMessage("Android asks for this once. Allow ClassHub to install apps, "
                        + "then updates install with one tap.")
                .setPositiveButton("Open settings", (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + getPackageName())));
                    } catch (Exception e) {
                        pendingUpdateApk = null;
                        updatePromptShowing = false;
                        toast("Open Settings > Apps > ClassHub > Install unknown apps.");
                        maybeAutoLaunch();
                    }
                })
                .setNegativeButton("Later", (d, w) -> {
                    pendingUpdateApk = null;
                    updatePromptShowing = false;
                    maybeAutoLaunch();
                })
                .setOnCancelListener(d -> {
                    pendingUpdateApk = null;
                    updatePromptShowing = false;
                    maybeAutoLaunch();
                })
                .show();
    }

    private void launchInstaller(File apk) {
        updatePromptShowing = true;
        try {
            UpdateManager.install(this, apk);
            installerLaunched = true;
            setStatus("Confirm the update on the next screen.", false);
        } catch (Exception e) {
            updatePromptShowing = false;
            new AlertDialog.Builder(this)
                    .setTitle("Could not start the update")
                    .setMessage(String.valueOf(e.getMessage()))
                    .setPositiveButton("Open download page", (d, w) -> {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Config.APK_URL)));
                        } catch (Exception ignored) {
                            // Nothing else to do.
                        }
                        updatePromptShowing = false;
                        maybeAutoLaunch();
                    })
                    .setNegativeButton("Later", (d, w) -> {
                        updatePromptShowing = false;
                        maybeAutoLaunch();
                    })
                    .setOnCancelListener(d -> {
                        updatePromptShowing = false;
                        maybeAutoLaunch();
                    })
                    .show();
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
        if (message != null && !message.isEmpty()) {
            if (homeScroll != null) homeScroll.setVisibility(View.VISIBLE);
            setStatus(message, false);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIF) {
            render();
        }
    }

    @Override
    protected void onDestroy() {
        releaseIntroSound();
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

    private void signInWithGoogle() {
        try {
            String verifier = randomVerifier();
            store.saveVerifier(verifier);
            String challenge = AuthClient.sha256Challenge(verifier);
            String url = Config.SUPABASE_URL + "/auth/v1/authorize?provider=google"
                    + "&redirect_to=" + Uri.encode(Config.AUTH_REDIRECT)
                    + "&code_challenge=" + Uri.encode(challenge)
                    + "&code_challenge_method=s256";
            setStatus("Finish signing in with Google in your browser, then tap \"Open ClassHub\".", false);
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            setStatus("Could not open Google sign-in: " + e.getMessage(), true);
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
                setStatus("Email links are no longer used. Sign in with Google instead.", true);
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
        setStatus("Signed in. Opening ClassHub…", false);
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

    /** Already signed in: open ClassHub directly — no permission screens on launch. */
    private void startLaunchFlow() {
        if (launching || autoOpened || !store.isLoggedIn() || introPlaying) return;
        launching = true;
        authBox.setVisibility(View.GONE);
        signedBox.setVisibility(View.GONE);
        setStatus("Opening ClassHub…", false);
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
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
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
        // Leave the intro on screen until WebActivity paints its own splash.
        // Hiding it first exposes the sign-in / permission home page for a frame.
        if (homeScroll != null) homeScroll.setVisibility(View.INVISIBLE);
        try {
            startActivity(new Intent(this, WebActivity.class));
            // Hand over instantly so the logo never slides or shifts.
            overridePendingTransition(0, 0);
            finish();
        } catch (Exception e) {
            if (homeScroll != null) homeScroll.setVisibility(View.VISIBLE);
            hideIntro();
            toast("Could not open ClassHub: " + e.getMessage());
        }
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
