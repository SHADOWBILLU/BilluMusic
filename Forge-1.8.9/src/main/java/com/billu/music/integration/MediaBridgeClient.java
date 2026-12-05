package com.billu.music.integration;

import com.billu.music.core.config.BilluMusicConfig;
import com.google.gson.Gson;

import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Optional External Media-Session Companion Bridge (disabled by default).
 * Connects strictly to localhost (127.0.0.1) to read permitted OS MediaSession metadata
 * (e.g., official YouTube Music app running with YouTube Music Premium) and send standard
 * OS media transport actions (playpause, next, prev). Never extracts streams or bypasses DRM.
 */
public class MediaBridgeClient {
    private static final Gson GSON = new Gson();
    private final BilluMusicConfig config;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile Thread pollThread;
    private volatile ExternalTrackState state = new ExternalTrackState();

    public static class ExternalTrackState {
        public boolean connected = false;
        public boolean playing = false;
        public String sourceApp = "External Media";
        public String title = "";
        public String artist = "";
        public long positionMs = 0L;
        public long durationMs = 0L;
    }

    public MediaBridgeClient(BilluMusicConfig config) {
        this.config = config;
        syncEnabledState();
    }

    public synchronized void syncEnabledState() {
        if (config.integration.mediaBridgeEnabled) {
            startPolling();
        } else {
            stopPolling();
        }
    }

    private void startPolling() {
        if (running.getAndSet(true)) return;
        pollThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (running.get() && config.integration.mediaBridgeEnabled) {
                    pollOnce();
                    try { Thread.sleep(1500L); } catch (InterruptedException ignored) {}
                }
                state = new ExternalTrackState();
            }
        }, "BilluMusic-MediaBridge");
        pollThread.setDaemon(true);
        pollThread.start();
    }

    private void stopPolling() {
        running.set(false);
        Thread t = pollThread;
        if (t != null) t.interrupt();
        pollThread = null;
        state = new ExternalTrackState();
    }

    private void pollOnce() {
        HttpURLConnection conn = null;
        try {
            URL url = new URL("http://127.0.0.1:" + config.integration.mediaBridgePort + "/status");
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(450);
            conn.setReadTimeout(600);
            conn.setRequestMethod("GET");
            if (conn.getResponseCode() == 200) {
                InputStreamReader reader = new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8);
                try {
                    ExternalTrackState parsed = GSON.fromJson(reader, ExternalTrackState.class);
                    if (parsed != null) {
                        parsed.connected = true;
                        this.state = parsed;
                        return;
                    }
                } finally {
                    reader.close();
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        ExternalTrackState disconnected = new ExternalTrackState();
        disconnected.connected = false;
        this.state = disconnected;
    }

    public void sendControlAsync(final String action) {
        if (!config.integration.mediaBridgeEnabled) return;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection conn = null;
                try {
                    URL url = new URL("http://127.0.0.1:" + config.integration.mediaBridgePort + "/control?action=" + action);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(450);
                    conn.setReadTimeout(600);
                    conn.setRequestMethod("POST");
                    conn.getResponseCode();
                } catch (Exception ignored) {
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        }, "BilluMusic-BridgeCmd");
        t.setDaemon(true);
        t.start();
    }

    public ExternalTrackState getState() {
        return state;
    }

    public boolean isBridgeActive() {
        return config.integration.mediaBridgeEnabled && state.connected && state.title != null && !state.title.isEmpty();
    }

    public void shutdown() {
        stopPolling();
    }
}
