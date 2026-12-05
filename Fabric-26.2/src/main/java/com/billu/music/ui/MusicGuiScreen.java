package com.billu.music.ui;

import com.billu.music.audio.PlaybackController;
import com.billu.music.core.config.BilluMusicConfig;
import com.billu.music.core.library.LibraryManager;
import com.billu.music.core.model.AudioFormat;
import com.billu.music.core.model.Playlist;
import com.billu.music.core.model.Track;
import com.billu.music.core.playlist.PlaylistManager;
import com.billu.music.fabric.BilluMusicClientMod;
import com.billu.music.integration.MediaBridgeClient;
import com.billu.music.platform.ArtworkManager;
import com.billu.music.platform.PlatformEnv;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Complete 7-page dark/purple/crimson Music Interface for Minecraft 26.2 (Blaze3D).
 * Pages: Now Playing, All Songs, Albums, Artists, Playlists, Streams/URL, Settings.
 */
public class MusicGuiScreen extends Screen {
    private static final int PAGE_NOW = 0;
    private static final int PAGE_ALL = 1;
    private static final int PAGE_ALBUMS = 2;
    private static final int PAGE_ARTISTS = 3;
    private static final int PAGE_PLAYLISTS = 4;
    private static final int PAGE_STREAMS = 5;
    private static final int PAGE_SETTINGS = 6;

    private final PlaybackController playback;
    private final LibraryManager library;
    private final PlaylistManager playlists;
    private final BilluMusicConfig config;
    private final ArtworkManager artwork;
    private final MusicHudRenderer hudRenderer;
    private final MediaBridgeClient bridge;

    private int page = PAGE_NOW;
    private int scroll = 0;
    private String searchQuery = "";
    private String selectedGroup = null;
    private int selectedPlaylistIdx = -1;
    private int draggingPlaylistRow = -1;
    private String streamFeedback = "";
    private int streamFeedbackColor = Theme.TEXT_MUTED;

    private boolean browserOpen = false;
    private boolean browserPickFile = false;
    private File browserDir;
    private final List<File> browserEntries = new ArrayList<>();
    private boolean browserAccessDenied = false;
    private int browserScroll = 0;

    private EditBox searchBox;
    private EditBox playlistNameBox;
    private EditBox streamNameBox;
    private EditBox streamUrlBox;
    private Button playPauseBtn;

    private int px, py, pw, ph;
    private int sidebarW = 86;
    private int contentX, contentY, contentW, contentH;
    private int rowH;

    public MusicGuiScreen(PlaybackController playback, LibraryManager library, PlaylistManager playlists,
                          BilluMusicConfig config, ArtworkManager artwork,
                          MusicHudRenderer hudRenderer, MediaBridgeClient bridge) {
        super(Component.literal("BilluMusic"));
        this.playback = playback;
        this.library = library;
        this.playlists = playlists;
        this.config = config;
        this.artwork = artwork;
        this.hudRenderer = hudRenderer;
        this.bridge = bridge;
        this.browserDir = PlatformEnv.getBrowserStartDirectory(library.getMcDataDir());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        rowH = PlatformEnv.isAndroid() ? 22 : 19;
        pw = Math.min(450, this.width - 14);
        ph = Math.min(286, this.height - 14);
        px = (this.width - pw) / 2;
        py = (this.height - ph) / 2;

        sidebarW = Math.min(86, pw / 4);
        contentX = px + sidebarW + 8;
        contentY = py + 32;
        contentW = pw - sidebarW - 16;
        contentH = ph - 74;

        if (browserOpen) {
            refreshBrowserEntries();
            int qy = py + 34;
            addBtn(px + 10, qy, 76, 18, "MC/music", () -> jumpDir(library.getInstanceMusicDir()));
            addBtn(px + 90, qy, 74, 18, "SD/Music", () -> jumpDir(new File("/storage/emulated/0/Music")));
            addBtn(px + 168, qy, 82, 18, "SD/Download", () -> jumpDir(new File("/storage/emulated/0/Download")));
            addBtn(px + 254, qy, 70, 18, "SD/games", () -> jumpDir(new File("/storage/emulated/0/games")));

            addBtn(px + 10, py + ph - 26, 66, 20, "Up Dir", () -> {
                if (browserDir != null && browserDir.getParentFile() != null) {
                    jumpDir(browserDir.getParentFile());
                }
            });
            if (!browserPickFile) {
                addBtn(px + 82, py + ph - 26, 130, 20, "Select This Folder", () -> {
                    if (browserDir != null) library.addFolder(browserDir.getAbsolutePath());
                    browserOpen = false;
                    this.rebuildWidgets();
                });
            }
            addBtn(px + pw - 74, py + ph - 26, 64, 20, "Close", () -> {
                browserOpen = false;
                this.rebuildWidgets();
            });
            return;
        }

        // Sidebar 7-page nav
        String[] nav = new String[]{"Now Playing", "All Songs", "Albums", "Artists", "Playlists", "Streams/URL", "Settings"};
        for (int i = 0; i < nav.length; i++) {
            final int targetPage = i;
            addBtn(px + 6, py + 28 + i * 22, sidebarW - 12, 19, nav[i], () -> {
                page = targetPage;
                scroll = 0;
                selectedGroup = null;
                this.rebuildWidgets();
            });
        }

        // Top right HUD Edit & Rescan
        addBtn(px + pw - 122, py + 7, 56, 18, "HUD Edit", () -> {
            if (this.minecraft != null) this.minecraft.gui.setScreen(new HudEditorScreen(hudRenderer, config, this));
        });
        addBtn(px + pw - 62, py + 7, 54, 18, "Rescan", library::rescanAsync);

        // Search EditBox on All Songs / Albums / Artists
        if (page == PAGE_ALL || page == PAGE_ALBUMS || page == PAGE_ARTISTS) {
            searchBox = new EditBox(this.font, contentX, py + 8, Math.max(90, contentW - 126), 16, Component.empty());
            searchBox.setMaxLength(64);
            searchBox.setValue(searchQuery);
            searchBox.setHint(Component.literal("Search title, artist, album..."));
            searchBox.setResponder(v -> { searchQuery = v; scroll = 0; });
            this.addRenderableWidget(searchBox);
        } else {
            searchBox = null;
        }

        // Bottom global transport bar
        int barY = py + ph - 28;
        int bx = contentX;
        addBtn(bx, barY, 32, 20, "|<", () -> {
            if (!playback.isActive() && bridge.isBridgeActive()) bridge.sendControlAsync("prev");
            else playback.previous();
        });
        playPauseBtn = this.addRenderableWidget(Button.builder(Component.literal(playLabel()), b -> {
            if (!playback.isActive() && bridge.isBridgeActive()) bridge.sendControlAsync("playpause");
            else playback.togglePlayPause();
        }).bounds(bx + 36, barY, 50, 20).build());
        addBtn(bx + 90, barY, 32, 20, ">|", () -> {
            if (!playback.isActive() && bridge.isBridgeActive()) bridge.sendControlAsync("next");
            else playback.next();
        });
        addBtn(bx + 128, barY, 44, 20, config.audio.shuffle ? "Shf:ON" : "Shuf", () -> {
            playback.toggleShuffle();
            this.rebuildWidgets();
        });
        addBtn(bx + 176, barY, 44, 20, repeatLabel(), () -> {
            playback.cycleRepeat();
            this.rebuildWidgets();
        });
        addBtn(px + pw - 86, barY, 22, 20, "-", () -> playback.adjustVolume(-0.10f));
        addBtn(px + pw - 30, barY, 22, 20, "+", () -> playback.adjustVolume(0.10f));

        // Page-specific controls
        if (page == PAGE_NOW) {
            addBtn(contentX + contentW - 76, contentY + 4, 72, 18, "Favorite", () -> {
                if (playback.getCurrentTrack() != null && !playback.getCurrentTrack().isStream()) {
                    playlists.toggleFavorite(playback.getCurrentTrack().path);
                }
            });
            addBtn(contentX + contentW - 76, contentY + 26, 72, 18, "Clear Queue", playlists::clearQueue);
        } else if ((page == PAGE_ALBUMS || page == PAGE_ARTISTS) && selectedGroup != null) {
            addBtn(contentX, contentY, 64, 18, "< Back", () -> {
                selectedGroup = null;
                scroll = 0;
                this.rebuildWidgets();
            });
        } else if (page == PAGE_PLAYLISTS) {
            playlistNameBox = new EditBox(this.font, contentX, contentY, Math.max(80, contentW - 130), 18, Component.empty());
            playlistNameBox.setMaxLength(32);
            playlistNameBox.setHint(Component.literal("New playlist name..."));
            this.addRenderableWidget(playlistNameBox);
            addBtn(contentX + contentW - 124, contentY, 60, 18, "+ Create", () -> {
                playlists.createPlaylist(playlistNameBox.getValue());
                playlistNameBox.setValue("");
                selectedPlaylistIdx = playlists.getPlaylists().size() - 1;
            });
            addBtn(contentX + contentW - 60, contentY, 60, 18, "Delete", () -> {
                if (selectedPlaylistIdx >= 0) {
                    playlists.deletePlaylist(selectedPlaylistIdx);
                    selectedPlaylistIdx = -1;
                }
            });
        } else if (page == PAGE_STREAMS) {
            int nameW = Math.min(95, contentW / 3);
            streamNameBox = new EditBox(this.font, contentX, contentY, nameW, 18, Component.empty());
            streamNameBox.setMaxLength(32);
            streamNameBox.setHint(Component.literal("Station name"));
            this.addRenderableWidget(streamNameBox);

            streamUrlBox = new EditBox(this.font, contentX + nameW + 4, contentY, contentW - nameW - 4, 18, Component.empty());
            streamUrlBox.setMaxLength(256);
            streamUrlBox.setHint(Component.literal("Direct https://...mp3 radio stream URL"));
            this.addRenderableWidget(streamUrlBox);

            addBtn(contentX, contentY + 22, 86, 18, "Paste URL", () -> {
                if (this.minecraft != null) {
                    String clip = this.minecraft.keyboardHandler.getClipboard();
                    if (clip != null && !clip.trim().isEmpty()) {
                        streamUrlBox.setValue(clip.trim());
                        streamFeedback = "Pasted from clipboard. Tap Add & Play.";
                        streamFeedbackColor = Theme.LOSSLESS_GREEN;
                    } else {
                        streamFeedback = "Clipboard is empty.";
                        streamFeedbackColor = Theme.CRIMSON_FAV;
                    }
                }
            });
            addBtn(contentX + 90, contentY + 22, 92, 18, "Add & Play", this::handleAddAndPlayStream);
            addBtn(contentX + contentW - 102, contentY + 22, 102, 18,
                "YT Bridge: " + (config.integration.mediaBridgeEnabled ? "ON" : "OFF"), () -> {
                    config.integration.mediaBridgeEnabled = !config.integration.mediaBridgeEnabled;
                    config.save();
                    bridge.syncEnabledState();
                    this.rebuildWidgets();
                });
        } else if (page == PAGE_SETTINGS) {
            int halfW = (contentW - 8) / 2;
            int sy = contentY + 2;
            addBtn(contentX, sy, halfW, 20, "Add Music Folder", () -> {
                if (!PlatformEnv.openDesktopPicker(library.getMcDataDir(), true, sel -> library.addFolder(sel.getAbsolutePath()))) {
                    browserOpen = true;
                    browserPickFile = false;
                    browserScroll = 0;
                    this.rebuildWidgets();
                }
            });
            addBtn(contentX + halfW + 8, sy, halfW, 20, "Add Single Song", () -> {
                if (!PlatformEnv.openDesktopPicker(library.getMcDataDir(), false, sel -> library.addIndividualFile(sel.getAbsolutePath()))) {
                    browserOpen = true;
                    browserPickFile = true;
                    browserScroll = 0;
                    this.rebuildWidgets();
                }
            });
            addBtn(contentX, sy + 24, halfW, 20, "HUD Overlay: " + (config.hud.enabled ? "ON" : "OFF"), () -> {
                config.hud.enabled = !config.hud.enabled;
                config.save();
                this.rebuildWidgets();
            });
            addBtn(contentX + halfW + 8, sy + 24, halfW, 20, "Customize HUD", () -> {
                if (this.minecraft != null) this.minecraft.gui.setScreen(new HudEditorScreen(hudRenderer, config, this));
            });
            addBtn(contentX, sy + 48, halfW, 20, "Mute MC Music: " + (config.audio.muteVanillaMusic ? "ON" : "OFF"), () -> {
                config.audio.muteVanillaMusic = !config.audio.muteVanillaMusic;
                config.save();
                this.rebuildWidgets();
            });
            addBtn(contentX + halfW + 8, sy + 48, halfW, 20, "Theme: " + Theme.THEME_NAMES[config.hud.themeIndex % Theme.THEME_NAMES.length], () -> {
                config.hud.themeIndex = (config.hud.themeIndex + 1) % Theme.THEME_NAMES.length;
                config.save();
                this.rebuildWidgets();
            });
            addBtn(contentX, sy + 72, halfW, 20, "Test OpenAL Beep", () -> {
                BilluMusicClientMod.chat(playback.runAudioSelfTest());
            });
            addBtn(contentX + halfW + 8, sy + 72, halfW, 20, "YT Bridge: " + (config.integration.mediaBridgeEnabled ? "ON" : "OFF"), () -> {
                config.integration.mediaBridgeEnabled = !config.integration.mediaBridgeEnabled;
                config.save();
                bridge.syncEnabledState();
                this.rebuildWidgets();
            });
        }
    }

    private void handleAddAndPlayStream() {
        String url = (streamUrlBox != null) ? streamUrlBox.getValue().trim() : "";
        String stName = (streamNameBox != null) ? streamNameBox.getValue().trim() : "";
        if (url.isEmpty() || (!url.startsWith("http://") && !url.startsWith("https://"))) {
            streamFeedback = "Enter a valid http:// or https:// direct MP3/Radio stream URL.";
            streamFeedbackColor = Theme.CRIMSON_FAV;
            return;
        }
        String low = url.toLowerCase();
        if (low.contains("youtube.com") || low.contains("youtu.be") || low.contains("spotify.com")) {
            streamFeedback = "YouTube/Spotify DRM links cannot be extracted directly. Use YT Bridge ON or local MP3/FLAC.";
            streamFeedbackColor = Theme.CRIMSON_FAV;
            return;
        }
        if (stName.isEmpty()) stName = "Custom Stream " + (config.streams.size() + 1);
        config.streams.add(0, new BilluMusicConfig.StreamEntry(stName, "Custom URL", url));
        config.save();
        streamNameBox.setValue("");
        streamUrlBox.setValue("");
        List<Track> streams = playback.getStreamTracks();
        if (!streams.isEmpty()) playback.playTrack(streams.get(0), streams);
        streamFeedback = "Added & streaming: " + stName;
        streamFeedbackColor = Theme.LOSSLESS_GREEN;
    }

    private void jumpDir(File dir) {
        browserDir = dir;
        if (dir.equals(library.getInstanceMusicDir()) && !dir.exists()) dir.mkdirs();
        browserScroll = 0;
        refreshBrowserEntries();
    }

    private void addBtn(int x, int y, int w, int h, String label, Runnable onClick) {
        this.addRenderableWidget(Button.builder(Component.literal(label), b -> onClick.run()).bounds(x, y, w, h).build());
    }

    private String playLabel() {
        return (playback.getStatus() == PlaybackController.Status.PLAYING) ? "Pause" : "Play";
    }

    private String repeatLabel() {
        if (config.audio.repeatMode == 2) return "Rep:1";
        if (config.audio.repeatMode == 1) return "Rep:All";
        return "Rep:Off";
    }

    private void refreshBrowserEntries() {
        browserEntries.clear();
        browserAccessDenied = false;
        if (browserDir == null || !browserDir.exists()) {
            browserDir = PlatformEnv.getBrowserStartDirectory(library.getMcDataDir());
        }
        File[] files = browserDir.listFiles();
        if (files == null) {
            browserAccessDenied = true;
            return;
        }
        Arrays.sort(files, Comparator.comparing(File::isDirectory).reversed().thenComparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        for (File f : files) {
            if (f.getName().startsWith(".")) continue;
            if (f.isDirectory() || (browserPickFile && AudioFormat.isSupported(f.getName()))) {
                browserEntries.add(f);
            }
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        int accent = Theme.primary(config.hud.themeIndex);
        int accent2 = Theme.secondary(config.hud.themeIndex);

        Theme.drawBorderedRect(g, px, py, pw, ph, Theme.BG_DEEP, Theme.withAlpha(accent, 0.55f));
        g.fill(px, py, px + pw, py + 2, accent);
        g.fill(px, py + ph - 2, px + pw, py + ph, accent2);

        if (browserOpen) {
            drawBrowserOverlay(g, mouseX, mouseY, accent);
            super.extractRenderState(g, mouseX, mouseY, delta);
            return;
        }

        if (playPauseBtn != null) {
            playPauseBtn.setMessage(Component.literal(playLabel()));
        }

        g.fill(px + 1, py + 2, px + sidebarW, py + ph - 2, Theme.BG_PANEL);
        g.text(this.font, "BilluMusic 1.2.6", px + 8, py + 10, accent, true);
        g.text(this.font, library.getAllTracks().size() + " tracks", px + 10, py + ph - 22, Theme.TEXT_DIM, false);
        g.fill(px + 2, py + 28 + page * 22, px + 5, py + 47 + page * 22, accent2);

        if (page != PAGE_ALL && page != PAGE_ALBUMS && page != PAGE_ARTISTS) {
            String hdr = switch (page) {
                case PAGE_NOW -> "Now Playing";
                case PAGE_PLAYLISTS -> "Playlists & Favorites";
                case PAGE_STREAMS -> "Online Streams & YouTube Bridge";
                default -> "Settings (" + PlatformEnv.getPlatformLabel() + ")";
            };
            g.text(this.font, hdr, contentX, py + 12, Theme.TEXT_MAIN, true);
        }

        switch (page) {
            case PAGE_NOW -> drawNowPlayingPage(g, accent, accent2);
            case PAGE_ALL -> drawAllSongsPage(g, mouseX, mouseY, accent);
            case PAGE_ALBUMS -> drawGroupPage(g, library.getAlbums(), mouseX, mouseY, accent);
            case PAGE_ARTISTS -> drawGroupPage(g, library.getArtists(), mouseX, mouseY, accent);
            case PAGE_PLAYLISTS -> drawPlaylistsPage(g, mouseX, mouseY, accent, accent2);
            case PAGE_STREAMS -> drawStreamsPage(g, mouseX, mouseY, accent, accent2);
            case PAGE_SETTINGS -> drawSettingsPage(g);
        }

        String volTxt = Math.round(config.audio.volume * 100) + "%";
        Theme.drawCenteredText(g, this.font, volTxt, px + pw - 47, py + ph - 22, Theme.TEXT_MAIN);

        super.extractRenderState(g, mouseX, mouseY, delta);
    }

    private void drawAllSongsPage(GuiGraphicsExtractor g, int mouseX, int mouseY, int accent) {
        List<Track> list = library.search(searchQuery);
        if (list.isEmpty() && !library.isScanning()) {
            g.fill(contentX, contentY, contentX + contentW, contentY + contentH, Theme.BG_PANEL);
            int cy = contentY + 14;
            if (library.isStoragePermissionBlocked()) {
                g.text(this.font, "Android blocked /storage/emulated/0/Music!", contentX + 8, cy, Theme.CRIMSON_FAV, true);
                g.text(this.font, "Fix 1: Android Settings -> Zalith Launcher 2 -> All Files Access.", contentX + 8, cy + 16, Theme.TEXT_MAIN, false);
                g.text(this.font, "Fix 2: Copy .mp3/.flac/.wav/.ogg into:", contentX + 8, cy + 32, Theme.LOSSLESS_GREEN, false);
                g.text(this.font, Theme.trim(this.font, library.getInstanceMusicDir().getAbsolutePath(), contentW - 16), contentX + 8, cy + 44, accent, false);
            } else {
                g.text(this.font, "No local .mp3 / .flac / .wav / .ogg songs found.", contentX + 8, cy, Theme.TEXT_MAIN, true);
                g.text(this.font, "Copy songs to /storage/emulated/0/Music/ or:", contentX + 8, cy + 18, Theme.TEXT_MUTED, false);
                g.text(this.font, Theme.trim(this.font, library.getInstanceMusicDir().getAbsolutePath(), contentW - 16), contentX + 8, cy + 30, accent, false);
                g.text(this.font, "Or open Streams/URL for instant 24/7 radio streams.", contentX + 8, cy + 48, Theme.TEXT_MUTED, false);
            }
            return;
        }
        drawTrackList(g, list, contentX, contentY, contentW, contentH, mouseX, mouseY, false, accent);
    }

    private void drawStreamsPage(GuiGraphicsExtractor g, int mouseX, int mouseY, int accent, int accent2) {
        int infoY = contentY + 44;
        if (!streamFeedback.isEmpty()) {
            g.text(this.font, Theme.trim(this.font, streamFeedback, contentW), contentX, infoY, streamFeedbackColor, false);
        } else {
            g.text(this.font, Theme.trim(this.font, "Direct MP3/Radio streams play inside MC. YT Music uses YT Bridge.", contentW), contentX, infoY, Theme.TEXT_DIM, false);
        }

        int listY = infoY + 12;
        int listH = (contentY + contentH) - listY;
        List<Track> streams = playback.getStreamTracks();
        g.fill(contentX, listY, contentX + contentW, listY + listH, Theme.BG_PANEL);

        int vis = Math.max(1, listH / rowH);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, streams.size() - vis)));
        Track cur = playback.getCurrentTrack();

        for (int i = 0; i < vis && (scroll + i) < streams.size(); i++) {
            Track t = streams.get(scroll + i);
            int ry = listY + i * rowH;
            boolean isCur = (cur != null && cur.path.equals(t.path));
            boolean hov = mouseX >= contentX && mouseX <= contentX + contentW && mouseY >= ry && mouseY < ry + rowH;
            g.fill(contentX + 1, ry + 1, contentX + contentW - 1, ry + rowH - 1,
                isCur ? Theme.withAlpha(accent, 0.35f) : (hov ? Theme.BG_HOVER : Theme.BG_ELEVATED));
            int ty = ry + (rowH - 8) / 2;
            g.text(this.font, Theme.trim(this.font, t.getDisplayTitle() + " (" + t.getDisplayArtist() + ")", contentW - 60),
                contentX + 6, ty, isCur ? 0xFFFFFFFF : Theme.TEXT_MAIN, true);
            g.text(this.font, "LIVE", contentX + contentW - 44, ty, accent2, false);
            g.text(this.font, "X", contentX + contentW - 14, ty, Theme.CRIMSON_FAV, false);
        }
    }

    private void drawNowPlayingPage(GuiGraphicsExtractor g, int accent, int accent2) {
        Track cur = playback.getCurrentTrack();
        int artSize = 64;
        int ax = contentX;
        int ay = contentY + 2;

        Identifier artId = (cur != null && !cur.isStream() && artwork != null && !artwork.isShuttingDown()) ? artwork.getArtwork(cur) : null;
        if (artId != null) {
            g.blit(RenderPipelines.GUI_TEXTURED, artId, ax, ay, 0, 0, artSize, artSize, artSize, artSize);
        } else {
            Theme.drawBorderedRect(g, ax, ay, artSize, artSize, Theme.BG_ELEVATED, Theme.BORDER_SUB);
            Theme.drawCenteredText(g, this.font, cur != null ? cur.format.badge : "LOCAL", ax + artSize / 2, ay + artSize / 2 - 4, accent);
        }

        int infoX = ax + artSize + 10;
        int infoW = contentW - artSize - 92;
        String title = (cur != null) ? cur.getDisplayTitle() : "Nothing Playing";
        String artist = (cur != null)
            ? (cur.isStream() && playback.getLiveStationName() != null ? playback.getLiveStationName() : cur.getDisplayArtist())
            : "Open All Songs or Streams/URL";
        String album = (cur != null) ? cur.getDisplayAlbum() : playback.getStatusMessage();

        g.text(this.font, Theme.trim(this.font, title, infoW), infoX, ay + 4, Theme.TEXT_MAIN, true);
        g.text(this.font, Theme.trim(this.font, artist, infoW), infoX, ay + 17, Theme.TEXT_MUTED, false);
        g.text(this.font, Theme.trim(this.font, album, infoW), infoX, ay + 29, Theme.TEXT_DIM, false);

        if (cur != null) {
            String badge = cur.lossless ? ("LOSSLESS " + cur.format.badge) : cur.format.badge;
            Theme.drawPill(g, this.font, badge, infoX, ay + 44, cur.lossless ? Theme.LOSSLESS_GREEN : (cur.isStream() ? accent2 : accent), 0xFFFFFFFF);
            if (!cur.isStream() && playlists.isFavorite(cur.path)) {
                Theme.drawPill(g, this.font, "FAV", infoX + this.font.width(badge) + 12, ay + 44, Theme.CRIMSON_FAV, 0xFFFFFFFF);
            }
        }

        int barY = ay + artSize + 10;
        g.fill(contentX, barY, contentX + contentW, barY + 6, Theme.BG_ELEVATED);
        long pos = playback.getPositionMs();
        long dur = (cur != null) ? cur.durationMs : -1L;
        float prog = (dur > 0) ? Math.min(1.0f, pos / (float) dur) : (cur != null && cur.isStream() ? 1.0f : 0.0f);
        g.fill(contentX, barY, contentX + (int) (contentW * prog), barY + 6, accent);
        g.text(this.font, Theme.formatTime(pos), contentX, barY + 9, Theme.TEXT_DIM, false);
        String durStr = (cur != null && cur.isStream()) ? "LIVE" : Theme.formatTime(dur);
        g.text(this.font, durStr, contentX + contentW - this.font.width(durStr), barY + 9, Theme.TEXT_DIM, false);

        int qTop = barY + 24;
        if (config.integration.mediaBridgeEnabled) {
            MediaBridgeClient.ExternalTrackState ext = bridge.getState();
            String bTxt = ext.connected
                ? ("External Bridge (" + ext.sourceApp + "): " + ext.title + " - " + ext.artist)
                : ("YT Bridge: waiting on 127.0.0.1:" + config.integration.mediaBridgePort);
            g.text(this.font, Theme.trim(this.font, bTxt, contentW), contentX, qTop, accent2, false);
            qTop += 13;
        }

        List<Track> q = playlists.getQueueSnapshot();
        g.text(this.font, "Up Next Queue (" + q.size() + ")", contentX, qTop, Theme.TEXT_MAIN, true);
        int qListY = qTop + 12;
        int qAvailH = (contentY + contentH) - qListY;
        g.fill(contentX, qListY, contentX + contentW, qListY + Math.max(20, qAvailH), Theme.BG_PANEL);
        if (q.isEmpty()) {
            g.text(this.font, "Status: " + playback.getStatusMessage(), contentX + 6, qListY + 6, Theme.TEXT_DIM, false);
        } else {
            int maxRows = Math.max(1, qAvailH / 16);
            for (int i = 0; i < Math.min(maxRows, q.size()); i++) {
                Track qt = q.get(i);
                g.text(this.font, (i + 1) + ". " + Theme.trim(this.font, qt.getDisplayTitle() + " - " + qt.getDisplayArtist(), contentW - 14),
                    contentX + 6, qListY + 4 + i * 16, Theme.TEXT_MUTED, false);
            }
        }
    }

    private void drawGroupPage(GuiGraphicsExtractor g, Map<String, List<Track>> groups, int mouseX, int mouseY, int accent) {
        if (selectedGroup != null) {
            List<Track> groupTracks = groups.get(selectedGroup);
            g.text(this.font, Theme.trim(this.font, selectedGroup, contentW - 74), contentX + 70, contentY + 5, Theme.TEXT_MAIN, true);
            if (groupTracks != null) {
                drawTrackList(g, groupTracks, contentX, contentY + 22, contentW, contentH - 22, mouseX, mouseY, false, accent);
            }
            return;
        }
        List<String> keys = new ArrayList<>();
        String q = searchQuery.trim().toLowerCase();
        for (String k : groups.keySet()) {
            if (q.isEmpty() || k.toLowerCase().contains(q)) keys.add(k);
        }
        g.fill(contentX, contentY, contentX + contentW, contentY + contentH, Theme.BG_PANEL);
        int vis = Math.max(1, contentH / rowH);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, keys.size() - vis)));
        for (int i = 0; i < vis && (scroll + i) < keys.size(); i++) {
            String name = keys.get(scroll + i);
            int ry = contentY + i * rowH;
            boolean hov = mouseX >= contentX && mouseX <= contentX + contentW && mouseY >= ry && mouseY < ry + rowH;
            g.fill(contentX + 1, ry + 1, contentX + contentW - 1, ry + rowH - 1, hov ? Theme.BG_HOVER : Theme.BG_ELEVATED);
            int cnt = groups.get(name).size();
            String right = cnt + (cnt == 1 ? " song" : " songs");
            g.text(this.font, Theme.trim(this.font, name, contentW - 70), contentX + 6, ry + (rowH - 8) / 2, Theme.TEXT_MAIN, true);
            g.text(this.font, right, contentX + contentW - this.font.width(right) - 6, ry + (rowH - 8) / 2, accent, false);
        }
    }

    private void drawPlaylistsPage(GuiGraphicsExtractor g, int mouseX, int mouseY, int accent, int accent2) {
        int splitY = contentY + 22;
        int leftW = Math.min(108, contentW / 3);
        int rightX = contentX + leftW + 6;
        int rightW = contentW - leftW - 6;
        int areaH = contentH - 22;

        g.fill(contentX, splitY, contentX + leftW, splitY + areaH, Theme.BG_PANEL);
        List<Playlist> custom = playlists.getPlaylists();
        drawPlaylistTabRow(g, "Favorites", -1, contentX, splitY, leftW, mouseX, mouseY, accent2);
        drawPlaylistTabRow(g, "Recent", -2, contentX, splitY + 20, leftW, mouseX, mouseY, accent);
        for (int i = 0; i < custom.size() && (40 + i * 20) + 18 <= areaH; i++) {
            drawPlaylistTabRow(g, custom.get(i).name, i, contentX, splitY + 40 + i * 20, leftW, mouseX, mouseY, accent);
        }

        List<Track> shown = (selectedPlaylistIdx == -1) ? playlists.getFavoriteTracks(library)
            : (selectedPlaylistIdx == -2 ? playlists.getRecentlyPlayedTracks(library)
            : playlists.getPlaylistTracks(selectedPlaylistIdx, library));
        drawTrackList(g, shown, rightX, splitY, rightW, areaH, mouseX, mouseY, selectedPlaylistIdx >= 0, accent);
    }

    private void drawPlaylistTabRow(GuiGraphicsExtractor g, String label, int id, int x, int y, int w, int mx, int my, int accent) {
        boolean sel = (selectedPlaylistIdx == id);
        boolean hov = mx >= x && mx <= x + w && my >= y && my < y + 19;
        g.fill(x + 1, y + 1, x + w - 1, y + 19, sel ? Theme.withAlpha(accent, 0.35f) : (hov ? Theme.BG_HOVER : Theme.BG_ELEVATED));
        g.text(this.font, Theme.trim(this.font, label, w - 8), x + 4, y + 6, sel ? 0xFFFFFFFF : Theme.TEXT_MUTED, false);
    }

    private void drawTrackList(GuiGraphicsExtractor g, List<Track> tracks, int x, int y, int w, int h, int mx, int my, boolean playlistReorder, int accent) {
        g.fill(x, y, x + w, y + h, Theme.BG_PANEL);
        if (tracks.isEmpty()) {
            Theme.drawCenteredText(g, this.font, library.isScanning() ? "Scanning folders..." : "No tracks here yet.", x + w / 2, y + h / 2 - 4, Theme.TEXT_DIM);
            return;
        }
        int vis = Math.max(1, h / rowH);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, tracks.size() - vis)));
        Track cur = playback.getCurrentTrack();

        for (int i = 0; i < vis && (scroll + i) < tracks.size(); i++) {
            Track t = tracks.get(scroll + i);
            int ry = y + i * rowH;
            boolean isCur = (cur != null && cur.path.equals(t.path));
            boolean hov = mx >= x && mx <= x + w && my >= ry && my < ry + rowH;
            int bg = isCur ? Theme.withAlpha(accent, 0.35f) : (hov ? Theme.BG_HOVER : ((i % 2 == 0) ? Theme.BG_ELEVATED : Theme.BG_PANEL));
            g.fill(x + 1, ry + 1, x + w - 1, ry + rowH - 1, bg);

            int ty = ry + (rowH - 8) / 2;
            int actionReserve = playlistReorder ? 58 : 74;
            String line = t.getDisplayTitle() + " - " + t.getDisplayArtist();
            g.text(this.font, Theme.trim(this.font, line, w - actionReserve - 8), x + 5, ty, isCur ? 0xFFFFFFFF : Theme.TEXT_MAIN, true);

            if (playlistReorder) {
                g.text(this.font, "^", x + w - 48, ty, Theme.TEXT_MUTED, false);
                g.text(this.font, "v", x + w - 34, ty, Theme.TEXT_MUTED, false);
                g.text(this.font, "x", x + w - 18, ty, Theme.CRIMSON_FAV, false);
            } else {
                g.text(this.font, t.format.badge, x + w - 70, ty, t.lossless ? Theme.LOSSLESS_GREEN : accent, false);
                g.text(this.font, "+Q", x + w - 44, ty, Theme.TEXT_MUTED, false);
                g.text(this.font, "+P", x + w - 26, ty, Theme.TEXT_MUTED, false);
                boolean fav = playlists.isFavorite(t.path);
                g.text(this.font, "*", x + w - 10, ty, fav ? Theme.CRIMSON_FAV : Theme.TEXT_DIM, false);
            }
        }
    }

    private void drawSettingsPage(GuiGraphicsExtractor g) {
        int fy = contentY + 96;
        g.text(this.font, "Saved Music Folders (" + library.getScanStatus() + "):", contentX, fy, Theme.TEXT_MAIN, true);
        int boxY = fy + 12;
        int boxH = Math.max(30, (contentY + contentH) - boxY);
        g.fill(contentX, boxY, contentX + contentW, boxY + boxH, Theme.BG_PANEL);

        List<String> dirs = config.library.musicFolders;
        int maxRows = Math.max(1, boxH / 16);
        for (int i = 0; i < Math.min(maxRows, dirs.size()); i++) {
            int ry = boxY + 2 + i * 16;
            g.text(this.font, Theme.trim(this.font, dirs.get(i), contentW - 26), contentX + 5, ry + 2, Theme.TEXT_MUTED, false);
            g.text(this.font, "X", contentX + contentW - 14, ry + 2, Theme.CRIMSON_FAV, false);
        }
    }

    private void drawBrowserOverlay(GuiGraphicsExtractor g, int mx, int my, int accent) {
        g.text(this.font, browserPickFile ? "Select Audio File (.mp3/.flac/.wav/.ogg)" : "Select Music Folder", px + 10, py + 10, accent, true);
        String curPath = browserDir != null ? browserDir.getAbsolutePath() : "/";
        g.text(this.font, Theme.trim(this.font, curPath, pw - 20), px + 10, py + 22, Theme.TEXT_MUTED, false);

        int lx = px + 10, ly = py + 56, lw = pw - 20, lh = ph - 88;
        g.fill(lx, ly, lx + lw, ly + lh, Theme.BG_PANEL);

        if (browserAccessDenied) {
            g.text(this.font, "Android denied read access to this folder!", lx + 8, ly + 10, Theme.CRIMSON_FAV, true);
            g.text(this.font, "Grant 'All Files Access' to Zalith Launcher 2 in Android Settings,", lx + 8, ly + 26, Theme.TEXT_MAIN, false);
            g.text(this.font, "OR tap [MC/music] above (always readable on Android).", lx + 8, ly + 40, Theme.LOSSLESS_GREEN, false);
            return;
        }
        if (browserEntries.isEmpty()) {
            Theme.drawCenteredText(g, this.font, "Folder is empty (no subfolders or supported audio files).", lx + lw / 2, ly + lh / 2 - 4, Theme.TEXT_DIM);
            return;
        }

        int vis = Math.max(1, lh / rowH);
        browserScroll = Math.max(0, Math.min(browserScroll, Math.max(0, browserEntries.size() - vis)));
        for (int i = 0; i < vis && (browserScroll + i) < browserEntries.size(); i++) {
            File f = browserEntries.get(browserScroll + i);
            int ry = ly + i * rowH;
            boolean hov = mx >= lx && mx <= lx + lw && my >= ry && my < ry + rowH;
            g.fill(lx + 1, ry + 1, lx + lw - 1, ry + rowH - 1, hov ? Theme.BG_HOVER : Theme.BG_ELEVATED);
            String prefix = f.isDirectory() ? "[DIR] " : "[AUDIO] ";
            int col = f.isDirectory() ? accent : Theme.LOSSLESS_GREEN;
            g.text(this.font, prefix + Theme.trim(this.font, f.getName(), lw - 55), lx + 6, ry + (rowH - 8) / 2, col, false);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (super.mouseClicked(event, doubled)) return true;
        if (event.button() != 0) return false;
        int mouseX = (int) event.x();
        int mouseY = (int) event.y();

        if (browserOpen) {
            int lx = px + 10, ly = py + 56, lw = pw - 20, lh = ph - 88;
            if (mouseX >= lx && mouseX <= lx + lw && mouseY >= ly && mouseY <= ly + lh) {
                int idx = browserScroll + (mouseY - ly) / rowH;
                if (idx >= 0 && idx < browserEntries.size()) {
                    File chosen = browserEntries.get(idx);
                    if (chosen.isDirectory()) {
                        jumpDir(chosen);
                    } else if (browserPickFile) {
                        library.addIndividualFile(chosen.getAbsolutePath());
                        browserOpen = false;
                        this.rebuildWidgets();
                    }
                    return true;
                }
            }
            return false;
        }

        if (page == PAGE_NOW) {
            int barY = contentY + 2 + 64 + 10;
            if (mouseX >= contentX && mouseX <= contentX + contentW && mouseY >= barY - 3 && mouseY <= barY + 9) {
                Track cur = playback.getCurrentTrack();
                if (cur != null && !cur.isStream() && cur.durationMs > 0) {
                    float ratio = (mouseX - contentX) / (float) contentW;
                    playback.seekToMs((long) (cur.durationMs * Math.max(0f, Math.min(1f, ratio))));
                    return true;
                }
            }
        } else if (page == PAGE_ALL) {
            return handleTrackListClick(library.search(searchQuery), contentX, contentY, contentW, contentH, mouseX, mouseY, false);
        } else if (page == PAGE_ALBUMS) {
            return handleGroupClick(library.getAlbums(), mouseX, mouseY);
        } else if (page == PAGE_ARTISTS) {
            return handleGroupClick(library.getArtists(), mouseX, mouseY);
        } else if (page == PAGE_PLAYLISTS) {
            return handlePlaylistsClick(mouseX, mouseY);
        } else if (page == PAGE_STREAMS) {
            int listY = contentY + 56;
            int listH = (contentY + contentH) - listY;
            if (mouseX >= contentX && mouseX <= contentX + contentW && mouseY >= listY && mouseY <= listY + listH) {
                int idx = scroll + (mouseY - listY) / rowH;
                List<Track> streams = playback.getStreamTracks();
                if (idx >= 0 && idx < streams.size()) {
                    if (mouseX >= contentX + contentW - 22) {
                        config.streams.remove(idx);
                        config.save();
                    } else {
                        playback.playTrack(streams.get(idx), streams);
                    }
                    return true;
                }
            }
        } else if (page == PAGE_SETTINGS) {
            int boxY = contentY + 108;
            if (mouseX >= contentX + contentW - 20 && mouseX <= contentX + contentW && mouseY >= boxY) {
                int idx = (mouseY - boxY) / 16;
                if (idx >= 0 && idx < config.library.musicFolders.size()) {
                    library.removeFolder(config.library.musicFolders.get(idx));
                    return true;
                }
            }
        }
        return false;
    }

    private boolean handleGroupClick(Map<String, List<Track>> groups, int mx, int my) {
        if (selectedGroup != null) {
            List<Track> list = groups.get(selectedGroup);
            return list != null && handleTrackListClick(list, contentX, contentY + 22, contentW, contentH - 22, mx, my, false);
        }
        if (mx < contentX || mx > contentX + contentW || my < contentY || my > contentY + contentH) return false;
        List<String> keys = new ArrayList<>();
        String q = searchQuery.trim().toLowerCase();
        for (String k : groups.keySet()) {
            if (q.isEmpty() || k.toLowerCase().contains(q)) keys.add(k);
        }
        int idx = scroll + (my - contentY) / rowH;
        if (idx >= 0 && idx < keys.size()) {
            selectedGroup = keys.get(idx);
            scroll = 0;
            this.rebuildWidgets();
            return true;
        }
        return false;
    }

    private boolean handlePlaylistsClick(int mx, int my) {
        int splitY = contentY + 22;
        int leftW = Math.min(108, contentW / 3);
        int rightX = contentX + leftW + 6;
        int rightW = contentW - leftW - 6;
        int areaH = contentH - 22;

        if (mx >= contentX && mx <= contentX + leftW && my >= splitY && my <= splitY + areaH) {
            int row = (my - splitY) / 20;
            if (row == 0) selectedPlaylistIdx = -1;
            else if (row == 1) selectedPlaylistIdx = -2;
            else if (row - 2 < playlists.getPlaylists().size()) selectedPlaylistIdx = row - 2;
            scroll = 0;
            return true;
        }
        List<Track> shown = (selectedPlaylistIdx == -1) ? playlists.getFavoriteTracks(library)
            : (selectedPlaylistIdx == -2 ? playlists.getRecentlyPlayedTracks(library)
            : playlists.getPlaylistTracks(selectedPlaylistIdx, library));
        return handleTrackListClick(shown, rightX, splitY, rightW, areaH, mx, my, selectedPlaylistIdx >= 0);
    }

    private boolean handleTrackListClick(List<Track> tracks, int x, int y, int w, int h, int mx, int my, boolean playlistReorder) {
        if (mx < x || mx > x + w || my < y || my > y + h) return false;
        int idx = scroll + (my - y) / rowH;
        if (idx < 0 || idx >= tracks.size()) return false;
        Track t = tracks.get(idx);

        if (playlistReorder) {
            if (mx >= x + w - 54 && mx < x + w - 38) {
                playlists.moveTrack(selectedPlaylistIdx, idx, idx - 1);
            } else if (mx >= x + w - 38 && mx < x + w - 22) {
                playlists.moveTrack(selectedPlaylistIdx, idx, idx + 1);
            } else if (mx >= x + w - 22) {
                playlists.removeTrackFromPlaylist(selectedPlaylistIdx, idx);
            } else {
                draggingPlaylistRow = idx;
                playback.playTrack(t, tracks);
            }
            return true;
        }

        if (mx >= x + w - 48 && mx < x + w - 30) {
            playlists.addToQueue(t);
        } else if (mx >= x + w - 30 && mx < x + w - 14) {
            if (playlists.getPlaylists().isEmpty()) playlists.createPlaylist("My Playlist");
            int targetPl = (selectedPlaylistIdx >= 0 && selectedPlaylistIdx < playlists.getPlaylists().size()) ? selectedPlaylistIdx : 0;
            playlists.addTrackToPlaylist(targetPl, t.path);
        } else if (mx >= x + w - 14) {
            playlists.toggleFavorite(t.path);
        } else {
            playback.playTrack(t, tracks);
        }
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (draggingPlaylistRow >= 0 && page == PAGE_PLAYLISTS && selectedPlaylistIdx >= 0) {
            int splitY = contentY + 22;
            int targetIdx = scroll + ((int) event.y() - splitY) / rowH;
            if (targetIdx != draggingPlaylistRow) {
                playlists.moveTrack(selectedPlaylistIdx, draggingPlaylistRow, targetIdx);
            }
        }
        draggingPlaylistRow = -1;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY != 0) {
            int step = (scrollY > 0) ? -2 : 2;
            if (browserOpen) browserScroll = Math.max(0, browserScroll + step);
            else scroll = Math.max(0, scroll + step);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }
}
