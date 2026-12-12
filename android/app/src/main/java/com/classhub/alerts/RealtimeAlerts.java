package com.classhub.alerts;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/**
 * Keeps a Supabase Realtime WebSocket open while the alert service runs, so a
 * new notice or PDF report reaches the phone in well under a second instead
 * of waiting for the next REST poll. The polling loop in AlertService stays as
 * a safety net when the socket cannot connect.
 */
final class RealtimeAlerts {
    interface Listener {
        void onRealtimeNotice(JSONObject record);
        void onRealtimeReport(JSONObject record);
        void onRealtimeConnected();
    }

    private static final String TAG = "ClassHubRealtime";
    private static final String TOPIC = "realtime:classhub-alerts";
    private static final String URL =
            "wss://oekunhqzhwwjfrcaiuit.supabase.co/realtime/v1/websocket"
                    + "?apikey=" + Config.SUPABASE_KEY + "&vsn=1.0.0";
    private static final long HEARTBEAT_MS = 25_000L;
    /* Re-join before the one-hour access token expires. */
    private static final long REJOIN_MS = 45 * 60_000L;

    private final SessionStore store;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build();

    private volatile WebSocket socket;
    private volatile boolean connected;
    private volatile boolean stopped = true;
    private boolean started;
    private int attempts;
    private long ref;
    private String joinRef = "";

    private final Runnable retry = this::connectNow;
    private final Runnable rejoin = this::connectNow;
    private final Runnable heartbeat = this::sendHeartbeat;

    RealtimeAlerts(SessionStore store, Listener listener) {
        this.store = store;
        this.listener = listener;
    }

    boolean isConnected() {
        return connected;
    }

    void start() {
        if (started) return;
        started = true;
        stopped = false;
        connectNow();
    }

    void stop() {
        started = false;
        stopped = true;
        handler.removeCallbacksAndMessages(null);
        closeSocket();
        io.shutdownNow();
        client.dispatcher().executorService().shutdown();
        client.connectionPool().evictAll();
    }

    private void connectNow() {
        if (stopped || !store.isLoggedIn()) return;
        handler.removeCallbacks(retry);
        closeSocket();
        io.execute(() -> {
            String token;
            try {
                token = AuthClient.freshToken(store);
            } catch (Exception error) {
                Log.w(TAG, "Could not get a token: " + error.getMessage());
                scheduleRetry();
                return;
            }
            if (stopped) return;
            Request request = new Request.Builder().url(URL).build();
            final String accessToken = token;
            try {
                socket = client.newWebSocket(request, new WebSocketListener() {
                    @Override
                    public void onOpen(WebSocket webSocket, Response response) {
                        handler.post(() -> onSocketOpen(webSocket, accessToken));
                    }

                    @Override
                    public void onMessage(WebSocket webSocket, String text) {
                        handler.post(() -> handleMessage(webSocket, text));
                    }

                    @Override
                    public void onFailure(WebSocket webSocket, Throwable error, Response response) {
                        handler.post(() -> onSocketGone(webSocket, error));
                    }

                    @Override
                    public void onClosed(WebSocket webSocket, int code, String reason) {
                        handler.post(() -> onSocketGone(webSocket, null));
                    }
                });
            } catch (Exception error) {
                Log.w(TAG, "Could not open the realtime socket: " + error.getMessage());
                scheduleRetry();
            }
        });
    }

    private void onSocketOpen(WebSocket webSocket, String accessToken) {
        if (stopped || webSocket != socket) {
            webSocket.close(1000, "stale");
            return;
        }
        try {
            long join = ++ref;
            joinRef = Long.toString(join);
            socket.send(joinMessage(joinRef, accessToken));
            attempts = 0;
            handler.removeCallbacks(heartbeat);
            handler.postDelayed(heartbeat, HEARTBEAT_MS);
            handler.removeCallbacks(rejoin);
            handler.postDelayed(rejoin, REJOIN_MS);
        } catch (Exception error) {
            Log.w(TAG, "Join failed: " + error.getMessage());
            scheduleRetry();
        }
    }

    private String joinMessage(String refValue, String accessToken) throws Exception {
        JSONArray changes = new JSONArray();
        changes.put(new JSONObject()
                .put("event", "INSERT")
                .put("schema", "public")
                .put("table", "notices"));
        changes.put(new JSONObject()
                .put("event", "INSERT")
                .put("schema", "public")
                .put("table", "pdf_text_reports"));

        JSONObject payload = new JSONObject();
        payload.put("config", new JSONObject()
                .put("broadcast", new JSONObject().put("self", false))
                .put("presence", new JSONObject().put("key", ""))
                .put("postgres_changes", changes));
        payload.put("access_token", accessToken);

        return new JSONObject()
                .put("topic", TOPIC)
                .put("event", "phx_join")
                .put("payload", payload)
                .put("ref", refValue)
                .toString();
    }

    private void handleMessage(WebSocket webSocket, String text) {
        if (stopped || webSocket != socket) return;
        try {
            JSONObject message = new JSONObject(text);
            String event = message.optString("event", "");

            if ("phx_reply".equals(event)) {
                if (joinRef.equals(message.optString("ref", ""))) {
                    JSONObject payload = message.optJSONObject("payload");
                    String status = payload == null ? "" : payload.optString("status", "");
                    if ("ok".equals(status)) {
                        markConnected();
                    } else {
                        Log.w(TAG, "Realtime join rejected: " + text);
                        scheduleRetry();
                    }
                }
                return;
            }

            if (!"postgres_changes".equals(event)) return;
            JSONObject payload = message.optJSONObject("payload");
            if (payload == null) return;
            JSONObject data = payload.optJSONObject("data");
            JSONObject record = data == null
                    ? payload.optJSONObject("record")
                    : data.optJSONObject("record");
            if (record == null) return;
            String table = data == null
                    ? payload.optString("table", "")
                    : data.optString("table", "");
            if ("notices".equals(table)) {
                listener.onRealtimeNotice(record);
            } else if ("pdf_text_reports".equals(table)) {
                listener.onRealtimeReport(record);
            }
        } catch (Exception error) {
            Log.w(TAG, "Bad realtime message: " + error.getMessage());
        }
    }

    private void markConnected() {
        if (connected) return;
        connected = true;
        listener.onRealtimeConnected();
    }

    private void sendHeartbeat() {
        if (stopped) return;
        WebSocket webSocket = socket;
        if (webSocket == null) return;
        try {
            webSocket.send(new JSONObject()
                    .put("topic", "phoenix")
                    .put("event", "heartbeat")
                    .put("payload", new JSONObject())
                    .put("ref", Long.toString(++ref))
                    .toString());
        } catch (Exception error) {
            Log.w(TAG, "Heartbeat failed: " + error.getMessage());
        }
        handler.postDelayed(heartbeat, HEARTBEAT_MS);
    }

    private void onSocketGone(WebSocket webSocket, Throwable error) {
        if (stopped || webSocket != socket) return;
        if (error != null) Log.w(TAG, "Realtime lost: " + error.getMessage());
        socket = null;
        connected = false;
        handler.removeCallbacks(heartbeat);
        handler.removeCallbacks(rejoin);
        scheduleRetry();
    }

    private void scheduleRetry() {
        if (stopped) return;
        connected = false;
        handler.removeCallbacks(retry);
        long delay = Math.min(30_000L, 2_000L << Math.min(attempts, 4));
        attempts++;
        handler.postDelayed(retry, delay);
    }

    private void closeSocket() {
        WebSocket webSocket = socket;
        socket = null;
        connected = false;
        handler.removeCallbacks(heartbeat);
        handler.removeCallbacks(rejoin);
        if (webSocket != null) {
            try {
                webSocket.close(1000, "reconnect");
            } catch (Exception ignored) {
            }
        }
    }
}
