package com.classhub.alerts;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full ClassHub experience: the existing web app, signed in with the same
 * Supabase user as the native alert service. The service stays the only owner
 * of the refresh token; the page receives the session and asks the bridge for
 * a newer one when the service refreshes it.
 */
public class WebActivity extends Activity {
    static final String EXTRA_URL = "classhub_url";

    private static final int REQ_FILE = 51;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private SessionStore store;
    private WebView webView;
    private FrameLayout root;
    private FrameLayout splash;
    private LinearLayout errorBox;
    private TextView errorText;
    private Button retryBtn;

    private String sessionJson = "";
    private String pendingUrl = Config.SITE_URL;
    private boolean injected;
    private boolean postInjectionLoaded;
    private boolean pageReady;
    private boolean loadFailed;
    private boolean leaving;
    private boolean splashHidden;
    private long lastBackAt;

    private ValueCallback<Uri[]> fileCallback;
    private WebChromeClient.FileChooserParams fileParams;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new SessionStore(this);
        if (!store.isLoggedIn()) {
            goToHome("Sign in to open ClassHub.");
            return;
        }

        getWindow().setStatusBarColor(Color.rgb(0, 1, 8));
        getWindow().setNavigationBarColor(Color.rgb(0, 1, 8));
        buildUi();
        setBarsHidden(true);
        startAlerts();
        pendingUrl = normalizeUrl(getIntent().getStringExtra(EXTRA_URL));
        prepareSession();
    }

    private void buildUi() {
        root = new FrameLayout(this);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.WHITE);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setVerticalScrollBarEnabled(false);
        root.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        splash = new FrameLayout(this);
        splash.setBackgroundColor(Color.rgb(0, 1, 8));
        splash.setClickable(true);

        // Freeze the intro animation on its last frame so the logo does not
        // move, resize, or switch to a different image while the page loads.
        splash.addView(new IntroAnimationView(this),
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root.addView(splash, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        errorBox = new LinearLayout(this);
        errorBox.setOrientation(LinearLayout.VERTICAL);
        errorBox.setGravity(Gravity.CENTER);
        errorBox.setBackgroundColor(Color.WHITE);
        errorBox.setPadding(dp(26), dp(26), dp(26), dp(26));
        errorBox.setVisibility(View.GONE);
        errorText = new TextView(this);
        errorText.setTextSize(15);
        errorText.setTextColor(Color.rgb(21, 32, 45));
        errorText.setGravity(Gravity.CENTER);
        errorBox.addView(errorText, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        retryBtn = new Button(this);
        retryBtn.setText("Retry");
        retryBtn.setAllCaps(false);
        retryBtn.setOnClickListener(v -> retry());
        LinearLayout.LayoutParams retryLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        retryLp.topMargin = dp(18);
        errorBox.addView(retryBtn, retryLp);
        Button signInBtn = new Button(this);
        signInBtn.setText("Sign in again");
        signInBtn.setAllCaps(false);
        signInBtn.setOnClickListener(v -> resetSignIn());
        errorBox.addView(signInBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(errorBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);

        webView.setWebViewClient(new Client());
        webView.setWebChromeClient(new Chrome());
        webView.addJavascriptInterface(new Bridge(), "ClassHubNative");
        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) -> {
            if (url == null || url.startsWith("blob:") || url.startsWith("data:")) {
                Toast.makeText(this, "This download is not supported in the app.", Toast.LENGTH_SHORT).show();
                return;
            }
            openExternal(url);
        });
    }

    private String freshPageUrl(String url) {
        String base = url == null ? Config.SITE_URL : url;
        return base + (base.contains("?") ? "&" : "?") + "_=" + System.currentTimeMillis();
    }

    private void prepareSession() {
        sessionJson = "";
        loadFailed = false;
        io.execute(() -> {
            try {
                String token = AuthClient.freshToken(store);
                if (store.getUserJson().isEmpty()) {
                    try {
                        store.saveUserJson(AuthClient.getUserJson(token));
                    } catch (Exception ignored) {
                        // The minimal user built from the JWT is enough for the page.
                    }
                }
                String json = store.sessionJson();
                if (json.isEmpty()) throw new Exception("Your session is empty. Sign in again.");
                ui.post(() -> {
                    if (isFinishing()) return;
                    sessionJson = json;
                    webView.loadUrl(freshPageUrl(pendingUrl));
                });
            } catch (AuthClient.ApiException e) {
                ui.post(() -> {
                    if (isFinishing()) return;
                    if (e.status == 400 || e.status == 401 || e.status == 403) {
                        // Keep the saved login; a temporary refresh failure is
                        // not a reason to sign the user out.
                        showError("Could not refresh your sign-in. Tap Retry. Your session is kept.", true);
                    } else {
                        showError("Could not refresh your session: " + e.getMessage(), true);
                    }
                });
            } catch (Exception e) {
                ui.post(() -> {
                    if (isFinishing()) return;
                    showError("Could not open ClassHub: " + e.getMessage(), true);
                });
            }
        });
    }

    private void handlePageFinished(WebView view, String url) {
        if (loadFailed) return;

        if (!injected) {
            injected = true;
            if (sessionJson == null || sessionJson.isEmpty()) {
                goToHome("Your session expired. Please sign in again.");
                return;
            }
            view.evaluateJavascript(injectSessionJs(sessionJson), null);
            return;
        }

        if (!postInjectionLoaded) {
            postInjectionLoaded = true;
            view.clearHistory();
        }
        pageReady = true;
        view.evaluateJavascript(bridgeJs(), null);
        hideSplash();
    }

    private String injectSessionJs(String json) {
        return "(function(){try{"
                + "localStorage.setItem(" + JSONObject.quote(Config.AUTH_STORAGE_KEY)
                + "," + JSONObject.quote(json) + ");"
                + "localStorage.setItem('classhub_notify_enable_dismissed','1');"
                + "}catch(e){}"
                + "location.reload();"
                + "})()";
    }

    private String bridgeJs() {
        String key = JSONObject.quote(Config.AUTH_STORAGE_KEY);
        return "(function(){"
                + "if(window.__classhubBridgeInstalled)return;"
                + "window.__classhubBridgeInstalled=true;"
                + "var key=" + key + ";"
                + "var set=Storage.prototype.setItem;"
                + "Storage.prototype.setItem=function(k,v){"
                + "set.call(this,k,v);"
                + "if(k===key){try{if(v)ClassHubNative.onSession(String(v));else ClassHubNative.onSignedOut();}catch(e){}}"
                + "};"
                + "var rem=Storage.prototype.removeItem;"
                + "Storage.prototype.removeItem=function(k){"
                + "rem.call(this,k);"
                + "if(k===key){try{ClassHubNative.onSignedOut();}catch(e){}}"
                + "};"
                + "var clr=Storage.prototype.clear;"
                + "Storage.prototype.clear=function(){"
                + "var had=false;try{had=this.getItem(key)!==null;}catch(e){}"
                + "clr.call(this);"
                + "if(had){try{ClassHubNative.onSignedOut();}catch(e){}}"
                + "};"
                + "window.__classhubSyncSession=function(){"
                + "try{"
                + "var raw=ClassHubNative.currentSession();"
                + "if(!raw)return;"
                + "var s=JSON.parse(raw);"
                + "if(!s||!s.access_token)return;"
                + "var c=window.__classhubDb;"
                + "if(!c)return;"
                + "var exp=function(t){try{var b=t.split('.')[1];b=b.replace(/-/g,'+').replace(/_/g,'/');var p=JSON.parse(atob(b));return p.exp||0;}catch(e){return 0;}};"
                + "var nativeExp=exp(s.access_token);"
                + "c.auth.getSession().then(function(r){"
                + "var cur=r&&r.data&&r.data.session;"
                + "var curExp=cur?exp(cur.access_token):0;"
                + "if(!cur||nativeExp>curExp+30){"
                + "var p={access_token:s.access_token,refresh_token:s.refresh_token};"
                + "if(s.user)p.user=s.user;"
                + "c.auth.setSession(p).catch(function(){});"
                + "}"
                + "}).catch(function(){});"
                + "}catch(e){}"
                + "};"
                + "window.__classhubSyncSession();"
                + "if(!window.__classhubSessionTimer)window.__classhubSessionTimer=setInterval(window.__classhubSyncSession,60000);"
                + "})()";
    }

    private void hideSplash() {
        if (splash == null || splashHidden) return;
        splashHidden = true;
        if (webView != null) webView.setVisibility(View.VISIBLE);
        getWindow().setStatusBarColor(Color.rgb(11, 107, 203));
        getWindow().setNavigationBarColor(Color.WHITE);
        splash.animate().alpha(0f).setDuration(220).withEndAction(() -> {
            if (splash != null) {
                splash.setVisibility(View.GONE);
                splash.setAlpha(1f);
            }
            // The frozen logo has finished fading; reveal the real app screen.
            setBarsHidden(false);
        }).start();
    }

    private void showError(String message, boolean retry) {
        if (isFinishing()) return;
        if (splash != null) splash.setVisibility(View.GONE);
        setBarsHidden(false);
        getWindow().setStatusBarColor(Color.rgb(11, 107, 203));
        getWindow().setNavigationBarColor(Color.WHITE);
        errorText.setText(message);
        retryBtn.setVisibility(retry ? View.VISIBLE : View.GONE);
        errorBox.setVisibility(View.VISIBLE);
    }

    private void retry() {
        if (webView == null) return;
        errorBox.setVisibility(View.GONE);
        splashHidden = false;
        splash.setAlpha(1f);
        splash.setVisibility(View.VISIBLE);
        webView.setVisibility(View.INVISIBLE);
        setBarsHidden(true);
        getWindow().setStatusBarColor(Color.rgb(0, 1, 8));
        getWindow().setNavigationBarColor(Color.rgb(0, 1, 8));
        injected = false;
        postInjectionLoaded = false;
        pageReady = false;
        loadFailed = false;
        prepareSession();
    }

    /** Keeps the frozen logo identical to the fullscreen intro in MainActivity. */
    private void setBarsHidden(boolean hidden) {
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            // Edge to edge while the logo is showing: the frozen frame must be
            // centred on the real screen exactly like the intro animation.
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

    private void startAlerts() {
        if (!store.isLoggedIn()) return;
        try {
            startForegroundService(new Intent(this, AlertService.class));
        } catch (Exception ignored) {
            // The service is already running or the OS refused a background start.
        }
    }

    private void goToHome(String message) {
        if (leaving || isFinishing()) return;
        leaving = true;
        String status = message == null || message.isEmpty()
                ? "Sign in to open ClassHub." : message;
        if (message != null && !message.isEmpty()) {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        }
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(MainActivity.EXTRA_STATUS, status);
        startActivity(intent);
        finish();
    }

    private void resetSignIn() {
        stopService(new Intent(this, AlertService.class));
        store.clear();
        goToHomeSignedOut("Signed out. Request a new sign-in link.");
    }

    private void goToHomeSignedOut(String message) {
        if (leaving || isFinishing()) return;
        leaving = true;
        String status = message == null || message.isEmpty() ? "Signed out." : message;
        Toast.makeText(this, status, Toast.LENGTH_SHORT).show();
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(MainActivity.EXTRA_STATUS, status);
        startActivity(intent);
        finish();
    }

    private void handleWebSignOut() {
        if (store.isLoggedIn()) {
            stopService(new Intent(this, AlertService.class));
                store.clear();
        }
        goToHomeSignedOut("Signed out of ClassHub.");
    }

    private String normalizeUrl(String url) {
        if (url == null || url.isEmpty()) return Config.SITE_URL;
        if (url.startsWith(Config.SITE_URL)) return url;
        return Config.SITE_URL;
    }

    private void openExternal(Uri uri) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (Exception e) {
            Toast.makeText(this, "Could not open that link.", Toast.LENGTH_SHORT).show();
        }
    }

    private void openExternal(String url) {
        try {
            openExternal(Uri.parse(url));
        } catch (Exception e) {
            Toast.makeText(this, "Could not open that link.", Toast.LENGTH_SHORT).show();
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!store.isLoggedIn()) {
            goToHome(null);
            return;
        }
        if (webView != null && pageReady) {
            webView.evaluateJavascript(
                    "window.__classhubSyncSession&&window.__classhubSyncSession();", null);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String url = normalizeUrl(intent.getStringExtra(EXTRA_URL));
        if (webView == null) return;
        if (pageReady) {
            if (!url.equals(webView.getUrl())) webView.loadUrl(url);
        } else {
            pendingUrl = url;
        }
    }

    @Override
    public void onBackPressed() {
        if (webView == null) {
            super.onBackPressed();
            return;
        }
        webView.evaluateJavascript(
                "(function(){"
                        + "try{"
                        + "var sheet=document.getElementById('moreSheet');"
                        + "if(sheet&&sheet.classList.contains('open')){closeMoreSheet(false);return 'overlay';}"
                        + "var ed=document.getElementById('pdfEditor');"
                        + "if(ed&&ed.classList.contains('open')){closePdfEditor();return 'overlay';}"
                        + "var pdf=document.getElementById('pdfViewer');"
                        + "if(pdf&&pdf.classList.contains('open')){"
                        + "var rs=document.getElementById('rdSettings');"
                        + "if(rs&&!rs.hidden){readerToggleSettings(false);}else{closePdfViewer();}"
                        + "return 'overlay';}"
                        + "var ai=document.getElementById('aiHistory');"
                        + "if(ai&&ai.classList.contains('show')){closeAiHistory();return 'overlay';}"
                        + "var poll=document.getElementById('pollVotesOverlay');"
                        + "if(poll&&poll.classList.contains('open')){closePollVotes();return 'overlay';}"
                        + "var notify=document.getElementById('notifyEnableOverlay');"
                        + "if(notify&&notify.style.display!=='none'){dismissNotifyEnable('back');return 'overlay';}"
                        + "if(typeof classhubBack==='function'&&classhubBack()){return 'overlay';}"
                        + "return (document.body&&document.body.dataset.page)||'home';"
                        + "}catch(e){return 'home';}"
                        + "})()",
                this::handleBack);
    }

    private void handleBack(String result) {
        if (isFinishing() || webView == null) return;
        String page = result == null ? "" : result.replace("\"", "").trim();
        if ("overlay".equals(page)) return;
        if (page.isEmpty() || "null".equals(page)) page = "home";
        if (!"home".equals(page)) {
            webView.evaluateJavascript("openSection('home');", null);
            lastBackAt = 0;
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastBackAt < 2000L) {
            lastBackAt = 0;
            finish();
            return;
        }
        lastBackAt = now;
        Toast.makeText(this, "Press back again to exit ClassHub", Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_FILE) {
            if (fileCallback == null) return;
            Uri[] results = null;
            if (resultCode == RESULT_OK && data != null) {
                ClipData clip = data.getClipData();
                if (clip != null) {
                    ArrayList<Uri> picked = new ArrayList<>();
                    for (int i = 0; i < clip.getItemCount(); i++) {
                        Uri uri = clip.getItemAt(i).getUri();
                        if (uri != null) picked.add(uri);
                    }
                    if (!picked.isEmpty()) results = picked.toArray(new Uri[0]);
                }
                if (results == null && data.getData() != null) {
                    results = new Uri[]{data.getData()};
                }
                if (results == null && fileParams != null) {
                    try {
                        results = fileParams.parseResult(resultCode, data);
                    } catch (Exception ignored) {
                        results = null;
                    }
                }
            }
            fileCallback.onReceiveValue(results);
            fileCallback = null;
            fileParams = null;
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        if (webView != null) {
            webView.removeJavascriptInterface("ClassHubNative");
            webView.loadUrl("about:blank");
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    private class Client extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return handleUrl(request.getUrl());
        }

        @Override
        @SuppressWarnings("deprecation")
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            return handleUrl(Uri.parse(url));
        }

        private boolean handleUrl(Uri uri) {
            if (uri == null) return false;
            String scheme = uri.getScheme() == null ? "" : uri.getScheme();
            String host = uri.getHost() == null ? "" : uri.getHost();

            if (("https".equals(scheme) || "http".equals(scheme))
                    && "sudarshansiddarama-cell.github.io".equals(host)) {
                String path = uri.getPath() == null ? "" : uri.getPath();
                if (path.startsWith("/ClassHub")) return false;
            }

            if ("https".equals(scheme)
                    && (host.endsWith("google.com") || host.endsWith("supabase.co"))
                    && (host.contains("accounts.google.com")
                    || uri.toString().contains("/auth/v1/authorize"))) {
                Toast.makeText(WebActivity.this,
                        "Sign in from the ClassHub home screen.", Toast.LENGTH_LONG).show();
                return true;
            }

            openExternal(uri);
            return true;
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            handlePageFinished(view, url);
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (request.isForMainFrame()) {
                loadFailed = true;
                showError("Could not open ClassHub. Check your internet connection.", true);
            }
        }
    }

    private class Chrome extends WebChromeClient {
        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                         FileChooserParams params) {
            if (fileCallback != null) fileCallback.onReceiveValue(null);
            fileCallback = callback;
            fileParams = params;
            try {
                Intent intent = params.createIntent();
                if (params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
                    intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                }
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivityForResult(intent, REQ_FILE);
                return true;
            } catch (Exception e) {
                fileCallback = null;
                fileParams = null;
                return false;
            }
        }

        @Override
        public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
            new AlertDialog.Builder(WebActivity.this)
                    .setMessage(message)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> result.confirm())
                    .setOnCancelListener(dialog -> result.cancel())
                    .show();
            return true;
        }

        @Override
        public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
            new AlertDialog.Builder(WebActivity.this)
                    .setMessage(message)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> result.confirm())
                    .setNegativeButton(android.R.string.cancel, (dialog, which) -> result.cancel())
                    .setOnCancelListener(dialog -> result.cancel())
                    .show();
            return true;
        }

        @Override
        public boolean onJsPrompt(WebView view, String url, String message, String defaultValue,
                                  JsPromptResult result) {
            EditText input = new EditText(WebActivity.this);
            input.setInputType(InputType.TYPE_CLASS_TEXT);
            input.setText(defaultValue == null ? "" : defaultValue);
            new AlertDialog.Builder(WebActivity.this)
                    .setMessage(message)
                    .setView(input)
                    .setPositiveButton(android.R.string.ok,
                            (dialog, which) -> result.confirm(input.getText().toString()))
                    .setNegativeButton(android.R.string.cancel, (dialog, which) -> result.cancel())
                    .setOnCancelListener(dialog -> result.cancel())
                    .show();
            return true;
        }

        @Override
        public boolean onConsoleMessage(android.webkit.ConsoleMessage message) {
            Log.d("ClassHubWeb", message.message() + " @" + message.lineNumber());
            return true;
        }
    }

    public class Bridge {
        @JavascriptInterface
        public boolean isNative() {
            return true;
        }

        @JavascriptInterface
        public String currentSession() {
            return store.sessionJson();
        }

        @JavascriptInterface
        public void onSession(String json) {
            store.saveWebSession(json);
            if (store.isLoggedIn()) startAlerts();
        }

        @JavascriptInterface
        public void onSignedOut() {
            ui.post(WebActivity.this::handleWebSignOut);
        }
    }
}
