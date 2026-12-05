package com.billu.music.core.config;

import com.billu.music.platform.PlatformEnv;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Portable configuration schema shared across BilluMusic Forge 1.8.9 and Fabric 26.2.
 */
public class BilluMusicConfig {
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public int schemaVersion = 4;

    public HudConfig hud = new HudConfig();
    public AudioConfig audio = new AudioConfig();
    public LibraryConfig library = new LibraryConfig();
    public List<StreamEntry> streams = new ArrayList<StreamEntry>();
    public IntegrationConfig integration = new IntegrationConfig();

    private transient File configDir;

    public static class StreamEntry {
        public String name;
        public String genre;
        public String url;

        public StreamEntry() {}

        public StreamEntry(String name, String genre, String url) {
            this.name = name;
            this.genre = genre;
            this.url = url;
        }
    }

    public static class HudConfig {
        public boolean enabled = true;
        public int x = 10;
        public int y = 10;
        public float scale = 1.0f;
        public float opacity = 0.88f;
        public String backgroundStyle = "FROSTED";
        public boolean compactMode = false;
        public boolean autoHideWhenStopped = false;
        public boolean showArtwork = true;
        public boolean showArtist = true;
        public boolean showProgressBar = true;
        public boolean showTimestamps = true;
        public boolean showControls = true;
        public boolean showVolume = true;
        public boolean showFormatBadge = true;
        public int themeIndex = 0;
    }

    public static class AudioConfig {
        public float volume = 0.75f;
        public boolean shuffle = false;
        public int repeatMode = 1; // 0 = OFF, 1 = ALL, 2 = ONE
        public boolean muteVanillaMusic = true;
        public boolean pauseOnFocusLost = false; // MUST be false on Android LWJGLX
        public boolean autoStopOnBackground = true; // Instant stop when Zalith Launcher closes from background
        public boolean pauseOnLagSpikes = false; // false = ignore <2.5s lag spikes; true = pause at 300ms lag spike and auto-resume
        public boolean stopOnMinimize = true; // Stop song immediately when minimizing Zalith Launcher / Minecraft
        public int openAlBuffers = 6;
    }

    public static class LibraryConfig {
        public List<String> musicFolders = new ArrayList<String>();
        public List<String> individualFiles = new ArrayList<String>();
    }

    public static class IntegrationConfig {
        public boolean mediaBridgeEnabled = false;
        public int mediaBridgePort = 29481;
    }

    public static class PlaybackState {
        public String lastTrackPath = "";
        public long lastPositionMs = 0L;
    }

    public static BilluMusicConfig load(File baseConfigDir) {
        File dir = new File(baseConfigDir, "billumusic");
        if (!dir.exists()) dir.mkdirs();
        File cfgFile = new File(dir, "billumusic-config.json");
        BilluMusicConfig cfg = readJson(cfgFile, BilluMusicConfig.class);
        if (cfg == null) {
            cfg = new BilluMusicConfig();
        }
        cfg.configDir = dir;
        cfg.sanitize();
        cfg.save();
        return cfg;
    }

    public File getConfigDir() {
        return configDir;
    }

    private void sanitize() {
        if (hud == null) hud = new HudConfig();
        if (audio == null) audio = new AudioConfig();
        if (library == null) library = new LibraryConfig();
        if (integration == null) integration = new IntegrationConfig();
        if (library.musicFolders == null) library.musicFolders = new ArrayList<String>();
        if (library.individualFiles == null) library.individualFiles = new ArrayList<String>();
        if (streams == null) streams = new ArrayList<StreamEntry>();

        // Migrate v1/v2 configs where pauseOnFocusLost was defaulted to true on Android
        // (LWJGLX Display.isActive() returns false on Android and immediately pauses audio!)
        if (schemaVersion < 3) {
            if (PlatformEnv.isAndroid()) {
                audio.pauseOnFocusLost = false;
            }
            schemaVersion = 3;
        }
        if (schemaVersion < 4) {
            for (StreamEntry s : streams) {
                if (s != null && "https://radio.nightride.fm/nightride.mp3".equals(s.url)) {
                    s.url = "https://stream.nightride.fm/nightride.mp3";
                }
            }
            schemaVersion = 4;
        }

        if (library.musicFolders.isEmpty()) {
            library.musicFolders.addAll(PlatformEnv.getDefaultMusicFolders());
        } else if (!library.musicFolders.contains("music")) {
            library.musicFolders.add(0, "music");
        }

        if (streams.isEmpty()) {
            streams.add(new StreamEntry("Lofi Beats 24/7", "Chill / Lofi", "https://streams.ilovemusic.de/iloveradio17.mp3"));
            streams.add(new StreamEntry("Chillhop Study", "Chill", "https://stream.zeno.fm/0r0xa792kwzuv"));
            streams.add(new StreamEntry("Phonk & Gaming", "Phonk", "https://streams.ilovemusic.de/iloveradio2.mp3"));
            streams.add(new StreamEntry("Nightride Synthwave", "Synthwave", "https://stream.nightride.fm/nightride.mp3"));
            streams.add(new StreamEntry("Anime / J-Pop", "Anime", "https://listen.moe/fallback"));
        }

        hud.scale = clamp(hud.scale, 0.6f, 1.8f);
        hud.opacity = clamp(hud.opacity, 0.20f, 1.0f);
        if (hud.backgroundStyle == null) hud.backgroundStyle = "FROSTED";
        audio.volume = clamp(audio.volume, 0.0f, 1.0f);
        if (audio.repeatMode < 0 || audio.repeatMode > 2) audio.repeatMode = 1;
        if (audio.openAlBuffers < 4 || audio.openAlBuffers > 8) audio.openAlBuffers = 6;
        if (integration.mediaBridgePort < 1024 || integration.mediaBridgePort > 65535) {
            integration.mediaBridgePort = 29481;
        }
    }

    public void save() {
        if (configDir == null) return;
        writeJson(new File(configDir, "billumusic-config.json"), this);
    }

    public PlaybackState loadState() {
        if (configDir == null) return new PlaybackState();
        PlaybackState st = readJson(new File(configDir, "billumusic-state.json"), PlaybackState.class);
        return st != null ? st : new PlaybackState();
    }

    public void saveState(PlaybackState state) {
        if (configDir == null || state == null) return;
        writeJson(new File(configDir, "billumusic-state.json"), state);
    }

    public static <T> T readJson(File file, Class<T> clazz) {
        if (file == null || !file.isFile()) return null;
        InputStreamReader reader = null;
        try {
            reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8);
            return GSON.fromJson(reader, clazz);
        } catch (Exception ignored) {
            return null;
        } finally {
            if (reader != null) {
                try { reader.close(); } catch (Exception ignored) {}
            }
        }
    }

    public static void writeJson(File file, Object data) {
        if (file == null) return;
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        OutputStreamWriter writer = null;
        try {
            File p = file.getParentFile();
            if (p != null && !p.exists()) p.mkdirs();
            writer = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8);
            GSON.toJson(data, writer);
            writer.flush();
            writer.close();
            writer = null;
            if (file.exists()) file.delete();
            tmp.renameTo(file);
        } catch (Exception ignored) {
        } finally {
            if (writer != null) {
                try { writer.close(); } catch (Exception ignored) {}
            }
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
