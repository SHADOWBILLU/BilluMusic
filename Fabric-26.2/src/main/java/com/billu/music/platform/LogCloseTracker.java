package com.billu.music.platform;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;

/**
 * Real-time Minecraft latest.log tracker and BilluMusic lifecycle logger.
 * 1. Records all BilluMusic playback, minimize, focus, and shutdown events to latest.log,
 *    config/billumusic/billumusic-tracker.log, and an in-memory buffer (/bmusic log).
 * 2. Tails logs/latest.log asynchronously (zero-copy byte offset) to detect Minecraft /
 *    OpenAL / Zalith Launcher shutdown lines immediately and stop playback.
 */
public class LogCloseTracker {
    private static final int MAX_RING = 40;
    private static final long MAX_LOG_BYTES = 131072L; // 128 KB cap

    public interface Callback {
        void onLogCloseDetected(String matchedLine);
        void onLogMinimizeDetected(String matchedLine);
        void onForwardLog(String message);
    }

    private final File latestLogFile;
    private final File trackerLogFile;
    private final Callback callback;
    private final LinkedList<String> recentEvents = new LinkedList<String>();
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT);

    private volatile boolean running = false;
    private volatile Thread tailThread = null;

    public LogCloseTracker(File mcDataDir, File configDir, Callback callback) {
        this.latestLogFile = new File(new File(mcDataDir, "logs"), "latest.log");
        this.trackerLogFile = new File(configDir, "billumusic-tracker.log");
        this.callback = callback;
    }

    public void start() {
        if (running) return;
        running = true;
        record("LogTracker started (watching " + latestLogFile.getAbsolutePath() + ")");

        tailThread = new Thread(new Runnable() {
            @Override
            public void run() {
                long pointer = latestLogFile.isFile() ? latestLogFile.length() : 0L;
                StringBuilder partial = new StringBuilder();
                byte[] buf = new byte[4096];

                while (running) {
                    try {
                        Thread.sleep(100L);
                    } catch (InterruptedException e) {
                        break;
                    }
                    if (!running) break;

                    if (!latestLogFile.isFile()) {
                        pointer = 0L;
                        continue;
                    }

                    long len = latestLogFile.length();
                    if (len < pointer) {
                        // Log file rotated/truncated
                        pointer = 0L;
                        partial.setLength(0);
                    }
                    if (len == pointer) continue;

                    RandomAccessFile raf = null;
                    try {
                        raf = new RandomAccessFile(latestLogFile, "r");
                        raf.seek(pointer);
                        int read;
                        while (running && (read = raf.read(buf)) > 0) {
                            pointer += read;
                            String chunk = new String(buf, 0, read, StandardCharsets.UTF_8);
                            int start = 0;
                            for (int i = 0; i < chunk.length(); i++) {
                                char c = chunk.charAt(i);
                                if (c == '\n' || c == '\r') {
                                    if (i > start) partial.append(chunk, start, i);
                                    if (partial.length() > 0) {
                                        inspectLine(partial.toString());
                                        partial.setLength(0);
                                    }
                                    start = i + 1;
                                }
                            }
                            if (start < chunk.length()) {
                                partial.append(chunk, start, chunk.length());
                                if (partial.length() > 1024) partial.setLength(0);
                            }
                        }
                    } catch (Exception ignored) {
                    } finally {
                        if (raf != null) {
                            try { raf.close(); } catch (Exception ignored) {}
                        }
                    }
                }
            }
        }, "BilluMusic-LogTracker");
        tailThread.setDaemon(true);
        tailThread.start();
    }

    private void inspectLine(String line) {
        if (line == null || line.isEmpty()) return;
        // Never self-trigger on BilluMusic's own log lines
        if (line.contains("[BilluMusic]") || line.contains("[BilluMusic-")) return;

        // 1. Definite game/sound/window shutdown signals
        if (line.contains("Stopping!")
            || line.contains("SoundSystem shutting down")
            || line.contains("Sound engine stopping")
            || line.contains("Shutting down client")
            || line.contains("GLFW: Destroy")
            || line.contains("surfaceDestroyed")
            || line.contains("onDestroy")) {
            record("latest.log CLOSE trigger: " + trimLine(line));
            if (callback != null) {
                callback.onLogCloseDetected(trimLine(line));
            }
            return;
        }

        // 2. Android background/minimize signals (Zalith/Pojav Activity pause or socket abort on minimize)
        if (line.contains("onPause")
            || line.contains("Window iconified")
            || line.contains("Software caused connection abort")) {
            record("latest.log MINIMIZE/NET signal: " + trimLine(line));
            if (callback != null) {
                callback.onLogMinimizeDetected(trimLine(line));
            }
        }
    }

    private static String trimLine(String s) {
        return (s.length() > 120) ? s.substring(0, 120) : s;
    }

    public void record(String message) {
        String ts;
        synchronized (timeFmt) {
            ts = timeFmt.format(new Date());
        }
        String entry = "[" + ts + "] " + message;
        synchronized (recentEvents) {
            recentEvents.addLast(entry);
            while (recentEvents.size() > MAX_RING) {
                recentEvents.removeFirst();
            }
        }
        appendToDisk(entry);
        if (callback != null) {
            callback.onForwardLog("[BilluMusic-Tracker] " + message);
        }
    }

    private synchronized void appendToDisk(String line) {
        OutputStreamWriter writer = null;
        try {
            File p = trackerLogFile.getParentFile();
            if (p != null && !p.exists()) p.mkdirs();
            boolean append = !trackerLogFile.exists() || trackerLogFile.length() < MAX_LOG_BYTES;
            writer = new OutputStreamWriter(new FileOutputStream(trackerLogFile, append), StandardCharsets.UTF_8);
            writer.write(line);
            writer.write('\n');
            writer.flush();
        } catch (Exception ignored) {
        } finally {
            if (writer != null) {
                try { writer.close(); } catch (Exception ignored) {}
            }
        }
    }

    public List<String> getRecentEvents(int maxCount) {
        synchronized (recentEvents) {
            int size = recentEvents.size();
            int from = Math.max(0, size - Math.max(1, maxCount));
            return new ArrayList<String>(recentEvents.subList(from, size));
        }
    }

    public void shutdown() {
        running = false;
        Thread t = tailThread;
        if (t != null && t != Thread.currentThread()) {
            t.interrupt();
        }
        tailThread = null;
    }
}
