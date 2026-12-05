package com.billu.music.audio;

import com.billu.music.core.config.BilluMusicConfig;
import com.billu.music.core.library.LibraryManager;
import com.billu.music.core.model.AudioFormat;
import com.billu.music.core.model.Track;
import com.billu.music.core.playlist.PlaylistManager;
import com.billu.music.fabric.BilluMusicClientMod;
import com.billu.music.platform.LogCloseTracker;
import com.billu.music.platform.ZalithProcessChecker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.sounds.SoundSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;

public class PlaybackController {
    private static final Logger LOG = LoggerFactory.getLogger("BilluMusic");

    public enum Status {
        STOPPED, BUFFERING, PLAYING, PAUSED, ERROR
    }

    private final BilluMusicConfig config;
    private final LibraryManager library;
    private final PlaylistManager playlists;
    private final AudioBackend backend;
    private final Random random = new Random();

    private final AudioDecoder mp3Decoder = new Mp3StreamDecoder();
    private final AudioDecoder wavDecoder = new WavStreamDecoder();
    private final AudioDecoder flacDecoder = new FlacStreamDecoder();
    private final AudioDecoder oggDecoder = new OggVorbisStreamDecoder();
    private final HttpMp3StreamDecoder httpDecoder = new HttpMp3StreamDecoder();

    private volatile List<Track> activeContext = new ArrayList<>();
    private volatile int activeIndex = -1;
    private volatile Track currentTrack = null;
    private volatile Status status = Status.STOPPED;
    private volatile String statusMessage = "Ready";
    private volatile long positionMs = 0L;
    private volatile String liveStationName = null;

    private final AtomicBoolean stopFlag = new AtomicBoolean(false);
    private volatile boolean paused = false;
    private volatile boolean pausedByWatchdog = false;
    private volatile long watchdogPausedAtMs = 0L;
    private volatile boolean shuttingDown = false;
    private volatile long lastClientTickMs = 0L;
    private volatile long lastRenderFrameMs = 0L;
    private volatile boolean inWorld = false;
    private volatile boolean everObservedFocused = false;
    private volatile boolean everObservedGlContext = false;
    private volatile boolean lastWindowActive = true;
    private volatile boolean lastWindowIconified = false;
    private volatile boolean lastWindowVisible = true;
    private volatile boolean windowStateInitialized = false;
    private volatile Thread watchdogThread = null;
    private final ZalithProcessChecker processChecker = new ZalithProcessChecker();
    private volatile LogCloseTracker logTracker = null;
    private volatile Thread workerThread = null;
    private int consecutiveErrors = 0;

    private Double savedVanillaVol = null;
    private long lastStateSaveMs = 0L;

    public PlaybackController(BilluMusicConfig config, LibraryManager library,
                              PlaylistManager playlists, AudioBackend backend) {
        this.config = config;
        this.library = library;
        this.playlists = playlists;
        this.backend = backend;
        this.backend.setVolume(config.audio.volume);
        restoreLastTrackState();
    }

    private void restoreLastTrackState() {
        BilluMusicConfig.PlaybackState st = config.loadState();
        if (st != null && st.lastTrackPath != null && !st.lastTrackPath.isEmpty()) {
            Track t = library.getByPath(st.lastTrackPath);
            if (t != null && t.exists()) {
                currentTrack = t;
                positionMs = Math.max(0L, st.lastPositionMs);
                activeContext = library.getAllTracks();
                activeIndex = activeContext.indexOf(t);
                status = Status.STOPPED;
                statusMessage = "Resume ready";
            }
        }
    }

    /**
     * Watches Minecraft's client thread & tick heartbeat so closing/swiping Zalith Launcher 2
     * on Android silences music within ~1.2s even if Android delays killing the child JVM.
     */
    public void attachLogTracker(LogCloseTracker tracker) {
        this.logTracker = tracker;
    }

    public LogCloseTracker getLogTracker() {
        return logTracker;
    }

    private void track(String msg) {
        LogCloseTracker lt = logTracker;
        if (lt != null) lt.record(msg);
        else LOG.info("[BilluMusic-Tracker] {}", msg);
    }

    /**
     * Called from MusicHudRenderer.extract() every rendered frame in-game.
     * Lets the watchdog detect Android SurfaceView pause on minimize even when ClientTick keeps running.
     */
    public void onRenderHeartbeat(boolean playerInWorld) {
        if (shuttingDown) return;
        this.inWorld = playerInWorld;
        this.lastRenderFrameMs = System.currentTimeMillis();
        if (pausedByWatchdog) {
            resumeFromClientFreeze();
        }
    }

    /**
     * Edge-triggered GLFW / Minecraft window focus & minimize checker.
     * Immediately stops playback when Zalith Launcher 2 is minimized or loses window focus.
     */
    public void onWindowState(boolean active, boolean iconified, boolean visible, boolean hasGlContext) {
        if (shuttingDown) return;
        if (hasGlContext) everObservedGlContext = true;
        if (active && !iconified && visible) everObservedFocused = true;

        boolean changed = !windowStateInitialized
            || active != lastWindowActive
            || iconified != lastWindowIconified
            || visible != lastWindowVisible;
        if (changed) {
            windowStateInitialized = true;
            lastWindowActive = active;
            lastWindowIconified = iconified;
            lastWindowVisible = visible;
            track("Window state: active=" + active + " iconified=" + iconified + " visible=" + visible + " glCtx=" + hasGlContext);
        }

        if (!config.audio.stopOnMinimize) return;

        boolean minimized = iconified
            || !visible
            || (everObservedFocused && !active)
            || (everObservedGlContext && !hasGlContext);
        if (minimized && (status == Status.PLAYING || status == Status.BUFFERING)) {
            stopForMinimize("window minimized/unfocused (active=" + active + ", iconified=" + iconified + ", visible=" + visible + ")");
        }
    }

    public synchronized void stopForMinimize(String reason) {
        if (shuttingDown) return;
        if (status != Status.PLAYING && status != Status.BUFFERING && !pausedByWatchdog) return;
        track("STOP (minimize): " + reason);
        watchdogPausedAtMs = 0L;
        pausedByWatchdog = false;
        stopFlag.set(true);
        paused = false;
        status = Status.STOPPED;
        statusMessage = "Stopped (minimized)";
        httpDecoder.abort();
        backend.stopImmediately();
        savePlaybackStateNow();
    }

    public void onLogMinimizeSignal(String line) {
        if (shuttingDown || !config.audio.stopOnMinimize) return;
        if (status != Status.PLAYING && status != Status.BUFFERING) return;
        // Stop immediately on explicit Android pause, OR on socket abort if window/render also stalled
        long now = System.currentTimeMillis();
        boolean renderQuiet = (lastRenderFrameMs > 0L) && ((now - lastRenderFrameMs) > 400L);
        boolean unfocused = !lastWindowActive || lastWindowIconified || !lastWindowVisible;
        if (line.contains("onPause") || line.contains("iconified") || unfocused || renderQuiet) {
            stopForMinimize("log signal: " + line);
        } else if (line.contains("Software caused connection abort")) {
            // On Android 16, Android drops background sockets ~5-10s after minimizing Zalith Launcher
            stopForMinimize("Android background socket abort");
        }
    }

    public void startWatchdog(final Thread clientThread) {
        if (watchdogThread != null) return;
        watchdogThread = new Thread(() -> {
            while (!shuttingDown) {
                try { Thread.sleep(60L); } catch (InterruptedException e) { break; }
                if (shuttingDown) break;

                // 1. Instant kill if client thread exited, OpenAL context tore down, or parent process died
                if ((clientThread != null && !clientThread.isAlive()) || processChecker.isParentGone()) {
                    track("Watchdog CLOSE: client thread or launcher process exited");
                    hardShutdown();
                    break;
                }
                if ((status == Status.PLAYING || status == Status.BUFFERING) && !backend.isContextAlive()) {
                    track("Watchdog CLOSE: OpenAL context destroyed");
                    hardShutdown();
                    break;
                }

                long now = System.currentTimeMillis();
                long lastTick = lastClientTickMs;
                long lastRender = lastRenderFrameMs;

                // 2. Android SurfaceView minimize check: render stops (>900ms) while client ticks keep running
                if (config.audio.stopOnMinimize && status == Status.PLAYING && inWorld
                    && lastRender > 0L && (now - lastRender) > 900L
                    && lastTick > 0L && (now - lastTick) < 500L) {
                    stopForMinimize("Android render surface paused while ticks active");
                    continue;
                }

                if (!config.audio.autoStopOnBackground) continue;

                // 3. Freeze / lag-spike heartbeat check
                long stallLimitMs = config.audio.pauseOnLagSpikes ? 300L : 2500L;
                boolean tickStalled = (lastTick > 0L) && ((now - lastTick) > stallLimitMs);

                if (status == Status.PLAYING && !pausedByWatchdog && tickStalled) {
                    track("Watchdog PAUSE: client ticks stalled >" + stallLimitMs + "ms");
                    pauseForClientFreeze(now);
                } else if (pausedByWatchdog && watchdogPausedAtMs > 0L && (now - watchdogPausedAtMs) > 5000L) {
                    track("Watchdog STOP: client stayed frozen/backgrounded >5s");
                    stopDueToBackgroundClose();
                }
            }
        }, "BilluMusic-Watchdog");
        watchdogThread.setDaemon(true);
        watchdogThread.start();
    }

    private synchronized void pauseForClientFreeze(long nowMs) {
        if (status == Status.PLAYING && !shuttingDown) {
            pausedByWatchdog = true;
            watchdogPausedAtMs = nowMs;
            paused = true;
            backend.setPaused(true);
        }
    }

    private synchronized void stopDueToBackgroundClose() {
        if (pausedByWatchdog && !shuttingDown) {
            watchdogPausedAtMs = 0L;
            pausedByWatchdog = false;
            stopFlag.set(true);
            paused = false;
            status = Status.STOPPED;
            statusMessage = "Stopped (background)";
            httpDecoder.abort();
            backend.stopImmediately();
        }
    }

    private synchronized void resumeFromClientFreeze() {
        if (pausedByWatchdog && !shuttingDown) {
            pausedByWatchdog = false;
            watchdogPausedAtMs = 0L;
            if (status == Status.PLAYING) {
                paused = false;
                backend.setPaused(false);
            }
        }
    }

    public String runAudioSelfTest() {
        stop();
        String res = backend.playTestBeep();
        statusMessage = res;
        return res;
    }

    public List<Track> getStreamTracks() {
        List<Track> out = new ArrayList<>();
        for (BilluMusicConfig.StreamEntry e : config.streams) {
            if (e != null && e.url != null && !e.url.trim().isEmpty()) {
                out.add(Track.createStream(
                    e.name != null && !e.name.isEmpty() ? e.name : "Online Stream",
                    e.genre != null && !e.genre.isEmpty() ? e.genre : "Live Radio",
                    e.url.trim()
                ));
            }
        }
        return out;
    }

    public synchronized void playTrack(Track track, List<Track> context) {
        if (track == null) return;
        if (context != null && !context.isEmpty()) {
            this.activeContext = new ArrayList<>(context);
        } else if (this.activeContext.isEmpty()) {
            this.activeContext = new ArrayList<>(library.getAllTracks());
        }
        this.activeIndex = this.activeContext.indexOf(track);
        this.consecutiveErrors = 0;
        startPlayback(track, 0L);
    }

    public synchronized void seekToMs(long targetMs) {
        if (currentTrack == null || currentTrack.isStream()) return;
        long clamped = Math.max(0L, targetMs);
        if (currentTrack.durationMs > 0) {
            clamped = Math.min(clamped, Math.max(0L, currentTrack.durationMs - 1000L));
        }
        startPlayback(currentTrack, clamped);
    }

    private synchronized void startPlayback(final Track track, final long startMs) {
        stopWorkerOnly();
        this.currentTrack = track;
        this.positionMs = startMs;
        this.paused = false;
        this.liveStationName = null;
        this.stopFlag.set(false);
        this.status = Status.BUFFERING;
        this.statusMessage = track.isStream() ? "Connecting stream..." : ("Loading " + track.getDisplayTitle());

        if (!track.isStream()) {
            playlists.recordPlayed(track.path);
            savePlaybackStateNow();
        }

        workerThread = new Thread(() -> {
            boolean finishedNaturally = false;
            try {
                if (!backend.prepareForTrack()) {
                    Thread.sleep(450L);
                    if (!backend.prepareForTrack()) {
                        status = Status.ERROR;
                        statusMessage = "OpenAL audio not ready";
                        BilluMusicClientMod.chat("Audio error: OpenAL not ready. Check Master Volume.");
                        return;
                    }
                }

                AudioDecoder.PcmSink sink = (pcm16LE, len, channels, sampleRate) -> {
                    backend.queuePcm16(pcm16LE, len, channels, sampleRate, stopFlag, () -> paused);
                    consecutiveErrors = 0;
                    long bytesPerSec = (long) sampleRate * channels * 2L;
                    if (bytesPerSec > 0) {
                        positionMs += (len * 1000L) / bytesPerSec;
                    }
                };

                if (track.isStream()) {
                    status = Status.PLAYING;
                    statusMessage = "LIVE Stream";
                    LOG.info("[BilluMusic] Streaming URL: {}", track.path);
                    httpDecoder.decodeUrl(track.path, sink, stopFlag, icyName -> liveStationName = icyName);
                } else {
                    File f = track.toFile();
                    if (f == null || !f.isFile()) {
                        throw new IllegalStateException("File missing");
                    }
                    AudioDecoder decoder = selectDecoder(track.format);
                    if (decoder == null) {
                        throw new IllegalStateException("Unsupported codec: " + track.format);
                    }
                    status = Status.PLAYING;
                    statusMessage = track.lossless ? "Lossless " + track.format.badge : track.format.badge;
                    LOG.info("[BilluMusic] Playing local track: {} ({})", track.getDisplayTitle(), track.format.badge);
                    decoder.decode(f, startMs, sink, stopFlag);
                }

                if (!stopFlag.get()) {
                    backend.drain(stopFlag);
                    finishedNaturally = !stopFlag.get();
                }
            } catch (Throwable err) {
                if (!stopFlag.get()) {
                    String reason = (err.getMessage() != null && !err.getMessage().isEmpty())
                        ? err.getMessage() : err.getClass().getSimpleName();
                    status = Status.ERROR;
                    statusMessage = "Error: " + reason;
                    LOG.warn("[BilluMusic] Playback failed for {}: {}", track.path, err.toString());
                    BilluMusicClientMod.chat("Could not play " + track.getDisplayTitle() + ": " + reason);
                    if (!track.isStream() && !(err instanceof Error)) {
                        consecutiveErrors++;
                        List<Track> ctx = activeContext.isEmpty() ? library.getAllTracks() : activeContext;
                        if (consecutiveErrors < 2 && ctx.size() > 1) {
                            advanceAfterTrackEnd(true);
                        }
                    }
                }
            } finally {
                if (finishedNaturally && !stopFlag.get() && !track.isStream()) {
                    advanceAfterTrackEnd(false);
                } else if (!stopFlag.get() && status != Status.ERROR) {
                    status = Status.STOPPED;
                }
            }
        }, "BilluMusic-Playback");
        workerThread.setDaemon(true);
        workerThread.setPriority(Thread.NORM_PRIORITY + 1);
        workerThread.start();
    }

    private AudioDecoder selectDecoder(AudioFormat format) {
        return switch (format) {
            case MP3 -> mp3Decoder;
            case WAV -> wavDecoder;
            case FLAC -> flacDecoder;
            case OGG -> oggDecoder;
            default -> null;
        };
    }

    private void advanceAfterTrackEnd(boolean dueToError) {
        if (!dueToError && config.audio.repeatMode == 2 && currentTrack != null) {
            startPlayback(currentTrack, 0L);
            return;
        }
        Track queued = playlists.popQueue();
        if (queued != null) {
            startPlayback(queued, 0L);
            return;
        }
        List<Track> list = activeContext.isEmpty() ? library.getAllTracks() : activeContext;
        if (list.isEmpty()) {
            status = Status.STOPPED;
            return;
        }
        if (!dueToError && config.audio.repeatMode == 0 && !config.audio.shuffle && activeIndex + 1 >= list.size()) {
            status = Status.STOPPED;
            statusMessage = "Playlist finished";
            positionMs = 0L;
            return;
        }
        next();
    }

    public synchronized void togglePlayPause() {
        if (status == Status.PLAYING || status == Status.BUFFERING) {
            paused = true;
            status = Status.PAUSED;
            statusMessage = "Paused";
            backend.setPaused(true);
            savePlaybackStateNow();
        } else if (status == Status.PAUSED) {
            paused = false;
            status = Status.PLAYING;
            statusMessage = currentTrack != null ? currentTrack.format.badge : "Playing";
            backend.setPaused(false);
        } else if (currentTrack != null && currentTrack.exists()) {
            startPlayback(currentTrack, currentTrack.isStream() ? 0L : positionMs);
        } else {
            List<Track> all = library.getAllTracks();
            if (!all.isEmpty()) {
                playTrack(all.get(0), all);
            } else {
                List<Track> streams = getStreamTracks();
                if (!streams.isEmpty()) {
                    playTrack(streams.get(0), streams);
                } else {
                    statusMessage = "Add music in Settings";
                }
            }
        }
    }

    public synchronized void next() {
        Track queued = playlists.popQueue();
        if (queued != null) {
            startPlayback(queued, 0L);
            return;
        }
        List<Track> list = activeContext.isEmpty() ? library.getAllTracks() : activeContext;
        if (list.isEmpty()) list = getStreamTracks();
        if (list.isEmpty()) return;
        int nextIdx;
        if (config.audio.shuffle && list.size() > 1) {
            do {
                nextIdx = random.nextInt(list.size());
            } while (nextIdx == activeIndex);
        } else {
            nextIdx = (activeIndex + 1) % list.size();
        }
        activeContext = list;
        activeIndex = nextIdx;
        consecutiveErrors = 0;
        startPlayback(list.get(nextIdx), 0L);
    }

    public synchronized void previous() {
        if (positionMs > 4000L && currentTrack != null && !currentTrack.isStream()) {
            startPlayback(currentTrack, 0L);
            return;
        }
        List<Track> list = activeContext.isEmpty() ? library.getAllTracks() : activeContext;
        if (list.isEmpty()) list = getStreamTracks();
        if (list.isEmpty()) return;
        int prevIdx = (activeIndex - 1 + list.size()) % list.size();
        activeContext = list;
        activeIndex = prevIdx;
        consecutiveErrors = 0;
        startPlayback(list.get(prevIdx), 0L);
    }

    public synchronized void stop() {
        stopWorkerOnly();
        status = Status.STOPPED;
        statusMessage = "Stopped";
        positionMs = 0L;
        savePlaybackStateNow();
    }

    private void stopWorkerOnly() {
        stopFlag.set(true);
        paused = false;
        pausedByWatchdog = false;
        httpDecoder.abort();
        backend.fadeOutAndStop();
        Thread t = workerThread;
        if (t != null && t != Thread.currentThread()) {
            t.interrupt();
            try { t.join(120L); } catch (InterruptedException ignored) {}
        }
        workerThread = null;
    }

    public void setVolume(float vol) {
        config.audio.volume = Math.max(0.0f, Math.min(1.0f, vol));
        backend.setVolume(config.audio.volume);
        config.save();
    }

    public void adjustVolume(float delta) {
        setVolume(config.audio.volume + delta);
    }

    public void toggleShuffle() {
        config.audio.shuffle = !config.audio.shuffle;
        config.save();
    }

    public void cycleRepeat() {
        config.audio.repeatMode = (config.audio.repeatMode + 1) % 3;
        config.save();
    }

    public void onClientTick(Minecraft mc) {
        if (shuttingDown || mc == null || mc.options == null) return;
        lastClientTickMs = System.currentTimeMillis();
        if (pausedByWatchdog) {
            resumeFromClientFreeze();
        }
        boolean active = (status == Status.PLAYING);
        try {
            OptionInstance<Double> musicOpt = mc.options.getSoundSourceOptionInstance(SoundSource.MUSIC);
            if (config.audio.muteVanillaMusic && active) {
                Double cur = musicOpt.get();
                if (cur != null && cur > 0.0) {
                    savedVanillaVol = cur;
                    musicOpt.set(0.0);
                }
            } else if (savedVanillaVol != null) {
                musicOpt.set(savedVanillaVol);
                savedVanillaVol = null;
            }
        } catch (Throwable ignored) {
        }

        long now = System.currentTimeMillis();
        if (active && currentTrack != null && !currentTrack.isStream() && now - lastStateSaveMs > 15000L) {
            lastStateSaveMs = now;
            savePlaybackStateNow();
        }
    }

    private void savePlaybackStateNow() {
        if (currentTrack != null && currentTrack.isStream()) return;
        BilluMusicConfig.PlaybackState st = new BilluMusicConfig.PlaybackState();
        st.lastTrackPath = (currentTrack != null) ? currentTrack.path : "";
        st.lastPositionMs = positionMs;
        config.saveState(st);
    }

    public void hardShutdown() {
        if (!shuttingDown) track("HardShutdown: stopping OpenAL and streams");
        shuttingDown = true;
        stopFlag.set(true);
        paused = false;
        pausedByWatchdog = false;
        status = Status.STOPPED;
        httpDecoder.abort();
        backend.shutdown();
        Thread wt = watchdogThread;
        if (wt != null && wt != Thread.currentThread()) wt.interrupt();
        Thread t = workerThread;
        if (t != null && t != Thread.currentThread()) {
            t.interrupt();
            try { t.join(50L); } catch (InterruptedException ignored) {}
        }
        workerThread = null;
        savePlaybackStateNow();
    }

    public void shutdown() {
        hardShutdown();
    }

    public Track getCurrentTrack() { return currentTrack; }
    public Status getStatus() { return status; }
    public String getStatusMessage() { return statusMessage; }
    public long getPositionMs() { return positionMs; }
    public String getLiveStationName() { return liveStationName; }
    public float getAudioLevel() { return (status == Status.PLAYING) ? backend.getAudioLevel() : 0.0f; }
    public boolean isActive() { return status == Status.PLAYING || status == Status.BUFFERING || status == Status.PAUSED; }
}
