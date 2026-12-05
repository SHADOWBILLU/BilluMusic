package com.billu.music.ui;

import com.billu.music.audio.PlaybackController;
import com.billu.music.core.config.BilluMusicConfig;
import com.billu.music.core.library.LibraryManager;
import com.billu.music.core.model.AudioFormat;
import com.billu.music.core.model.Playlist;
import com.billu.music.core.model.Track;
import com.billu.music.core.playlist.PlaylistManager;
import com.billu.music.integration.MediaBridgeClient;
import com.billu.music.platform.ArtworkManager;
import com.billu.music.platform.PlatformEnv;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Mouse;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Full Lunar-inspired dark/purple/crimson Music Interface.
 * Pages: Now Playing, All Songs, Albums, Artists, Playlists, Streams (URL + Bridge), Settings.
 * Includes Android 16 permission diagnostics, quick-jump Folder Browser, and Clipboard URL Paste.
 */
public class MusicGuiScreen extends GuiScreen {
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
    private String selectedGroup = null;
    private int selectedPlaylistIdx = -1;
    private int draggingPlaylistRow = -1;
    private String streamFeedback = "";
    private int streamFeedbackColor = Theme.TEXT_MUTED;

    // Touch Folder / File Browser overlay
    private boolean browserOpen = false;
    private boolean browserPickFile = false;
    private File browserDir;
    private List<File> browserEntries = new ArrayList<File>();
    private boolean browserAccessDenied = false;
    private int browserScroll = 0;

    private GuiTextField searchField;
    private GuiTextField playlistNameField;
    private GuiTextField streamNameField;
    private GuiTextField streamUrlField;

    private int px, py, pw, ph;
    private int sidebarW = 84;
    private int contentX, contentY, contentW, contentH;
    private int rowH;

    public MusicGuiScreen(PlaybackController playback, LibraryManager library, PlaylistManager playlists,
                          BilluMusicConfig config, ArtworkManager artwork,
                          MusicHudRenderer hudRenderer, MediaBridgeClient bridge) {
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
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void initGui() {
        this.buttonList.clear();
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
            // Quick-jump bar for Android & Desktop
            int qy = py + 34;
            this.buttonList.add(new GuiButton(410, px + 10, qy, 76, 18, "MC/music"));
            this.buttonList.add(new GuiButton(411, px + 90, qy, 74, 18, "SD/Music"));
            this.buttonList.add(new GuiButton(412, px + 168, qy, 82, 18, "SD/Download"));
            this.buttonList.add(new GuiButton(413, px + 254, qy, 70, 18, "SD/games"));

            this.buttonList.add(new GuiButton(401, px + 10, py + ph - 26, 66, 20, "Up Dir"));
            if (!browserPickFile) {
                this.buttonList.add(new GuiButton(402, px + 82, py + ph - 26, 130, 20, "Select This Folder"));
            }
            this.buttonList.add(new GuiButton(403, px + pw - 74, py + ph - 26, 64, 20, "Close"));
            return;
        }

        // Sidebar 7-page navigation (compact 22px spacing fits 286px panel cleanly)
        String[] nav = new String[]{"Now Playing", "All Songs", "Albums", "Artists", "Playlists", "Streams/URL", "Settings"};
        for (int i = 0; i < nav.length; i++) {
            this.buttonList.add(new GuiButton(10 + i, px + 6, py + 28 + i * 22, sidebarW - 12, 19, nav[i]));
        }

        // Top right HUD Editor & Rescan shortcuts
        this.buttonList.add(new GuiButton(20, px + pw - 122, py + 7, 56, 18, "HUD Edit"));
        this.buttonList.add(new GuiButton(21, px + pw - 62, py + 7, 54, 18, "Rescan"));

        // Search box
        searchField = new GuiTextField(90, this.fontRendererObj, contentX, py + 8, Math.max(90, contentW - 126), 16);
        searchField.setMaxStringLength(64);

        // Bottom global transport bar
        int barY = py + ph - 28;
        int bx = contentX;
        this.buttonList.add(new GuiButton(30, bx, barY, 32, 20, "|<"));
        this.buttonList.add(new GuiButton(31, bx + 36, barY, 50, 20, playLabel()));
        this.buttonList.add(new GuiButton(32, bx + 90, barY, 32, 20, ">|"));
        this.buttonList.add(new GuiButton(33, bx + 128, barY, 44, 20, config.audio.shuffle ? "Shf:ON" : "Shuf"));
        this.buttonList.add(new GuiButton(34, bx + 176, barY, 44, 20, repeatLabel()));
        this.buttonList.add(new GuiButton(35, px + pw - 86, barY, 22, 20, "-"));
        this.buttonList.add(new GuiButton(36, px + pw - 30, barY, 22, 20, "+"));

        if (page == PAGE_NOW) {
            this.buttonList.add(new GuiButton(50, contentX + contentW - 76, contentY + 4, 72, 18, "Favorite"));
            this.buttonList.add(new GuiButton(51, contentX + contentW - 76, contentY + 26, 72, 18, "Clear Queue"));
        } else if ((page == PAGE_ALBUMS || page == PAGE_ARTISTS) && selectedGroup != null) {
            this.buttonList.add(new GuiButton(55, contentX, contentY, 64, 18, "< Back"));
        } else if (page == PAGE_PLAYLISTS) {
            playlistNameField = new GuiTextField(91, this.fontRendererObj, contentX, contentY, Math.max(80, contentW - 130), 18);
            playlistNameField.setMaxStringLength(32);
            this.buttonList.add(new GuiButton(60, contentX + contentW - 124, contentY, 60, 18, "+ Create"));
            this.buttonList.add(new GuiButton(61, contentX + contentW - 60, contentY, 60, 18, "Delete"));
        } else if (page == PAGE_STREAMS) {
            int nameW = Math.min(95, contentW / 3);
            streamNameField = new GuiTextField(92, this.fontRendererObj, contentX, contentY, nameW, 18);
            streamNameField.setMaxStringLength(32);
            streamUrlField = new GuiTextField(93, this.fontRendererObj, contentX + nameW + 4, contentY, contentW - nameW - 4, 18);
            streamUrlField.setMaxStringLength(256);

            this.buttonList.add(new GuiButton(80, contentX, contentY + 22, 86, 18, "Paste URL"));
            this.buttonList.add(new GuiButton(81, contentX + 90, contentY + 22, 92, 18, "Add & Play"));
            this.buttonList.add(new GuiButton(82, contentX + contentW - 102, contentY + 22, 102, 18,
                "YT Bridge: " + (config.integration.mediaBridgeEnabled ? "ON" : "OFF")));
        } else if (page == PAGE_SETTINGS) {
            int halfW = (contentW - 8) / 2;
            int sy = contentY + 2;
            this.buttonList.add(new GuiButton(70, contentX, sy, halfW, 20, "Add Music Folder"));
            this.buttonList.add(new GuiButton(71, contentX + halfW + 8, sy, halfW, 20, "Add Single Song"));
            this.buttonList.add(new GuiButton(72, contentX, sy + 24, halfW, 20, "HUD Overlay: " + (config.hud.enabled ? "ON" : "OFF")));
            this.buttonList.add(new GuiButton(73, contentX + halfW + 8, sy + 24, halfW, 20, "Customize HUD"));
            this.buttonList.add(new GuiButton(74, contentX, sy + 48, halfW, 20, "Mute MC Music: " + (config.audio.muteVanillaMusic ? "ON" : "OFF")));
            this.buttonList.add(new GuiButton(75, contentX + halfW + 8, sy + 48, halfW, 20, "Theme: " + Theme.THEME_NAMES[config.hud.themeIndex % Theme.THEME_NAMES.length]));
            this.buttonList.add(new GuiButton(76, contentX, sy + 72, halfW, 20, "Test OpenAL Beep"));
            this.buttonList.add(new GuiButton(77, contentX + halfW + 8, sy + 72, halfW, 20, "YT Bridge: " + (config.integration.mediaBridgeEnabled ? "ON" : "OFF")));
        }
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
        Arrays.sort(files, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        for (File f : files) {
            if (f.getName().startsWith(".")) continue;
            if (f.isDirectory() || (browserPickFile && AudioFormat.isSupported(f.getName()))) {
                browserEntries.add(f);
            }
        }
    }

    @Override
    protected void actionPerformed(GuiButton btn) {
        if (browserOpen) {
            if (btn.id == 410) {
                browserDir = library.getInstanceMusicDir();
                if (!browserDir.exists()) browserDir.mkdirs();
                browserScroll = 0;
                refreshBrowserEntries();
            } else if (btn.id == 411) {
                browserDir = new File("/storage/emulated/0/Music");
                browserScroll = 0;
                refreshBrowserEntries();
            } else if (btn.id == 412) {
                browserDir = new File("/storage/emulated/0/Download");
                browserScroll = 0;
                refreshBrowserEntries();
            } else if (btn.id == 413) {
                browserDir = new File("/storage/emulated/0/games");
                browserScroll = 0;
                refreshBrowserEntries();
            } else if (btn.id == 401 && browserDir != null && browserDir.getParentFile() != null) {
                browserDir = browserDir.getParentFile();
                browserScroll = 0;
                refreshBrowserEntries();
            } else if (btn.id == 402 && browserDir != null) {
                library.addFolder(browserDir.getAbsolutePath());
                browserOpen = false;
                initGui();
            } else if (btn.id == 403) {
                browserOpen = false;
                initGui();
            }
            return;
        }

        if (btn.id >= 10 && btn.id <= 16) {
            page = btn.id - 10;
            scroll = 0;
            selectedGroup = null;
            initGui();
            return;
        }
        switch (btn.id) {
            case 20:
            case 73:
                this.mc.displayGuiScreen(new HudEditorScreen(hudRenderer, config, this));
                return;
            case 21:
                library.rescanAsync();
                return;
            case 30:
                if (!playback.isActive() && bridge.isBridgeActive()) bridge.sendControlAsync("prev");
                else playback.previous();
                return;
            case 31:
                if (!playback.isActive() && bridge.isBridgeActive()) bridge.sendControlAsync("playpause");
                else playback.togglePlayPause();
                return;
            case 32:
                if (!playback.isActive() && bridge.isBridgeActive()) bridge.sendControlAsync("next");
                else playback.next();
                return;
            case 33:
                playback.toggleShuffle();
                btn.displayString = config.audio.shuffle ? "Shf:ON" : "Shuf";
                return;
            case 34:
                playback.cycleRepeat();
                btn.displayString = repeatLabel();
                return;
            case 35:
                playback.adjustVolume(-0.10f);
                return;
            case 36:
                playback.adjustVolume(0.10f);
                return;
            case 50:
                if (playback.getCurrentTrack() != null && !playback.getCurrentTrack().isStream()) {
                    playlists.toggleFavorite(playback.getCurrentTrack().path);
                }
                return;
            case 51:
                playlists.clearQueue();
                return;
            case 55:
                selectedGroup = null;
                scroll = 0;
                initGui();
                return;
            case 60:
                String name = (playlistNameField != null) ? playlistNameField.getText() : "";
                playlists.createPlaylist(name);
                if (playlistNameField != null) playlistNameField.setText("");
                selectedPlaylistIdx = playlists.getPlaylists().size() - 1;
                return;
            case 61:
                if (selectedPlaylistIdx >= 0) {
                    playlists.deletePlaylist(selectedPlaylistIdx);
                    selectedPlaylistIdx = -1;
                }
                return;
            case 80: { // Paste URL from Android/Desktop clipboard
                String clip = GuiScreen.getClipboardString();
                if (clip != null && clip.trim().length() > 0 && streamUrlField != null) {
                    streamUrlField.setText(clip.trim());
                    streamFeedback = "Pasted from clipboard. Tap Add & Play.";
                    streamFeedbackColor = Theme.LOSSLESS_GREEN;
                } else {
                    streamFeedback = "Clipboard is empty.";
                    streamFeedbackColor = Theme.CRIMSON_FAV;
                }
                return;
            }
            case 81: { // Add & Play direct stream URL
                String url = (streamUrlField != null) ? streamUrlField.getText().trim() : "";
                String stName = (streamNameField != null) ? streamNameField.getText().trim() : "";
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
                if (streamNameField != null) streamNameField.setText("");
                if (streamUrlField != null) streamUrlField.setText("");
                List<Track> streams = playback.getStreamTracks();
                if (!streams.isEmpty()) {
                    playback.playTrack(streams.get(0), streams);
                }
                streamFeedback = "Added & streaming: " + stName;
                streamFeedbackColor = Theme.LOSSLESS_GREEN;
                return;
            }
            case 82:
            case 77:
                config.integration.mediaBridgeEnabled = !config.integration.mediaBridgeEnabled;
                config.save();
                bridge.syncEnabledState();
                initGui();
                return;
            case 70:
                if (!PlatformEnv.openDesktopPicker(library.getMcDataDir(), true, new PlatformEnv.PathCallback() {
                    @Override
                    public void onSelected(File selected) {
                        library.addFolder(selected.getAbsolutePath());
                    }
                })) {
                    browserOpen = true;
                    browserPickFile = false;
                    browserScroll = 0;
                    initGui();
                }
                return;
            case 71:
                if (!PlatformEnv.openDesktopPicker(library.getMcDataDir(), false, new PlatformEnv.PathCallback() {
                    @Override
                    public void onSelected(File selected) {
                        library.addIndividualFile(selected.getAbsolutePath());
                    }
                })) {
                    browserOpen = true;
                    browserPickFile = true;
                    browserScroll = 0;
                    initGui();
                }
                return;
            case 72:
                config.hud.enabled = !config.hud.enabled;
                config.save();
                initGui();
                return;
            case 74:
                config.audio.muteVanillaMusic = !config.audio.muteVanillaMusic;
                config.save();
                initGui();
                return;
            case 75:
                config.hud.themeIndex = (config.hud.themeIndex + 1) % Theme.THEME_NAMES.length;
                config.save();
                initGui();
                return;
            case 76:
                com.billu.music.forge.BilluMusicMod.chat(playback.runAudioSelfTest());
                return;
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        int accent = Theme.primary(config.hud.themeIndex);
        int accent2 = Theme.secondary(config.hud.themeIndex);

        Theme.drawBorderedRect(px, py, pw, ph, Theme.BG_DEEP, Theme.withAlpha(accent, 0.55f));
        Gui.drawRect(px, py, pw + px, py + 2, accent);
        Gui.drawRect(px, py + ph - 2, pw + px, py + ph, accent2);

        if (browserOpen) {
            drawBrowserOverlay(mouseX, mouseY, accent);
            super.drawScreen(mouseX, mouseY, partialTicks);
            return;
        }

        for (GuiButton b : this.buttonList) {
            if (b.id == 31) b.displayString = playLabel();
        }

        Gui.drawRect(px + 1, py + 2, px + sidebarW, py + ph - 2, Theme.BG_PANEL);
        this.fontRendererObj.drawStringWithShadow("BilluMusic 1.2.6", px + 8, py + 10, accent);
        this.fontRendererObj.drawString(library.getAllTracks().size() + " tracks", px + 10, py + ph - 22, Theme.TEXT_DIM);

        // Active page indicator pill
        Gui.drawRect(px + 2, py + 28 + page * 22, px + 5, py + 47 + page * 22, accent2);

        if (page == PAGE_ALL || page == PAGE_ALBUMS || page == PAGE_ARTISTS) {
            searchField.drawTextBox();
            if (searchField.getText().isEmpty() && !searchField.isFocused()) {
                this.fontRendererObj.drawString("Search title, artist, album...", searchField.xPosition + 4, searchField.yPosition + 4, Theme.TEXT_DIM);
            }
        } else {
            String hdr;
            if (page == PAGE_NOW) hdr = "Now Playing";
            else if (page == PAGE_PLAYLISTS) hdr = "Playlists & Favorites";
            else if (page == PAGE_STREAMS) hdr = "Online Streams & YouTube Bridge";
            else hdr = "Settings (" + PlatformEnv.getPlatformLabel() + ")";
            this.fontRendererObj.drawStringWithShadow(hdr, contentX, py + 12, Theme.TEXT_MAIN);
        }

        if (page == PAGE_NOW) drawNowPlayingPage(mouseX, mouseY, accent, accent2);
        else if (page == PAGE_ALL) drawAllSongsPage(mouseX, mouseY, accent);
        else if (page == PAGE_ALBUMS) drawGroupPage(library.getAlbums(), mouseX, mouseY, accent);
        else if (page == PAGE_ARTISTS) drawGroupPage(library.getArtists(), mouseX, mouseY, accent);
        else if (page == PAGE_PLAYLISTS) drawPlaylistsPage(mouseX, mouseY, accent, accent2);
        else if (page == PAGE_STREAMS) drawStreamsPage(mouseX, mouseY, accent, accent2);
        else if (page == PAGE_SETTINGS) drawSettingsPage(mouseX, mouseY, accent);

        String volTxt = Math.round(config.audio.volume * 100) + "%";
        drawCenteredString(this.fontRendererObj, volTxt, px + pw - 47, py + ph - 22, Theme.TEXT_MAIN);

        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    private void drawAllSongsPage(int mouseX, int mouseY, int accent) {
        List<Track> list = library.search(searchField.getText());
        if (list.isEmpty() && !library.isScanning()) {
            Gui.drawRect(contentX, contentY, contentX + contentW, contentY + contentH, Theme.BG_PANEL);
            int cy = contentY + 14;
            if (library.isStoragePermissionBlocked()) {
                this.fontRendererObj.drawStringWithShadow("Android blocked /storage/emulated/0/Music!", contentX + 8, cy, Theme.CRIMSON_FAV);
                this.fontRendererObj.drawString("Fix 1: Android Settings -> Apps -> Zalith Launcher 2", contentX + 8, cy + 16, Theme.TEXT_MAIN);
                this.fontRendererObj.drawString("       -> Permissions -> Allow All Files Access.", contentX + 8, cy + 28, Theme.TEXT_MAIN);
                this.fontRendererObj.drawString("Fix 2 (No permission needed): Copy .mp3/.flac into:", contentX + 8, cy + 46, Theme.LOSSLESS_GREEN);
                String localPath = library.getInstanceMusicDir().getAbsolutePath();
                this.fontRendererObj.drawString(Theme.trim(this.fontRendererObj, localPath, contentW - 16), contentX + 8, cy + 58, accent);
                this.fontRendererObj.drawString("Then tap Rescan at the top right.", contentX + 8, cy + 76, Theme.TEXT_MUTED);
            } else if (library.getUnsupportedFilesSeen() > 0) {
                this.fontRendererObj.drawStringWithShadow("Found " + library.getUnsupportedFilesSeen() + " unsupported audio file(s) (.m4a/.aac).", contentX + 8, cy, Theme.CRIMSON_FAV);
                this.fontRendererObj.drawString("BilluMusic plays .mp3, .flac, .wav, and .ogg natively.", contentX + 8, cy + 16, Theme.TEXT_MAIN);
                this.fontRendererObj.drawString("Place supported files in Music or tap Streams/URL.", contentX + 8, cy + 30, Theme.TEXT_MUTED);
            } else {
                this.fontRendererObj.drawStringWithShadow("No local .mp3 / .flac / .wav / .ogg songs found.", contentX + 8, cy, Theme.TEXT_MAIN);
                this.fontRendererObj.drawString("1. Copy songs into /storage/emulated/0/Music/ or:", contentX + 8, cy + 18, Theme.TEXT_MUTED);
                this.fontRendererObj.drawString(Theme.trim(this.fontRendererObj, library.getInstanceMusicDir().getAbsolutePath(), contentW - 16), contentX + 8, cy + 30, accent);
                this.fontRendererObj.drawString("2. Or open Streams/URL for instant 24/7 radio streams.", contentX + 8, cy + 48, Theme.TEXT_MUTED);
            }
            return;
        }
        drawTrackList(list, contentX, contentY, contentW, contentH, mouseX, mouseY, false, accent);
    }

    private void drawStreamsPage(int mouseX, int mouseY, int accent, int accent2) {
        if (streamNameField != null) {
            streamNameField.drawTextBox();
            if (streamNameField.getText().isEmpty() && !streamNameField.isFocused()) {
                this.fontRendererObj.drawString("Station name", streamNameField.xPosition + 4, streamNameField.yPosition + 5, Theme.TEXT_DIM);
            }
        }
        if (streamUrlField != null) {
            streamUrlField.drawTextBox();
            if (streamUrlField.getText().isEmpty() && !streamUrlField.isFocused()) {
                this.fontRendererObj.drawString("Direct https://...mp3 radio stream URL", streamUrlField.xPosition + 4, streamUrlField.yPosition + 5, Theme.TEXT_DIM);
            }
        }

        int infoY = contentY + 44;
        if (!streamFeedback.isEmpty()) {
            this.fontRendererObj.drawString(Theme.trim(this.fontRendererObj, streamFeedback, contentW), contentX, infoY, streamFeedbackColor);
        } else {
            this.fontRendererObj.drawString(Theme.trim(this.fontRendererObj, "Direct MP3/Radio streams play inside MC. YT Music uses YT Bridge.", contentW), contentX, infoY, Theme.TEXT_DIM);
        }

        int listY = infoY + 12;
        int listH = (contentY + contentH) - listY;
        List<Track> streams = playback.getStreamTracks();
        Gui.drawRect(contentX, listY, contentX + contentW, listY + listH, Theme.BG_PANEL);

        int vis = Math.max(1, listH / rowH);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, streams.size() - vis)));
        Track cur = playback.getCurrentTrack();

        for (int i = 0; i < vis && (scroll + i) < streams.size(); i++) {
            Track t = streams.get(scroll + i);
            int ry = listY + i * rowH;
            boolean isCur = (cur != null && cur.path.equals(t.path));
            boolean hov = mouseX >= contentX && mouseX <= contentX + contentW && mouseY >= ry && mouseY < ry + rowH;
            Gui.drawRect(contentX + 1, ry + 1, contentX + contentW - 1, ry + rowH - 1,
                isCur ? Theme.withAlpha(accent, 0.35f) : (hov ? Theme.BG_HOVER : Theme.BG_ELEVATED));
            int ty = ry + (rowH - 8) / 2;
            this.fontRendererObj.drawStringWithShadow(Theme.trim(this.fontRendererObj, t.getDisplayTitle() + " (" + t.getDisplayArtist() + ")", contentW - 60), contentX + 6, ty, isCur ? 0xFFFFFFFF : Theme.TEXT_MAIN);
            this.fontRendererObj.drawString("LIVE", contentX + contentW - 44, ty, accent2);
            this.fontRendererObj.drawString("X", contentX + contentW - 14, ty, Theme.CRIMSON_FAV);
        }
    }

    private void drawNowPlayingPage(int mouseX, int mouseY, int accent, int accent2) {
        Track cur = playback.getCurrentTrack();
        int artSize = 64;
        int ax = contentX;
        int ay = contentY + 2;

        ResourceLocation artLoc = (cur != null && !cur.isStream() && artwork != null && !artwork.isShuttingDown()) ? artwork.getArtwork(cur) : null;
        if (artLoc != null) {
            GlStateManager.color(1f, 1f, 1f, 1f);
            this.mc.getTextureManager().bindTexture(artLoc);
            Gui.drawModalRectWithCustomSizedTexture(ax, ay, 0, 0, artSize, artSize, artSize, artSize);
        } else {
            Theme.drawBorderedRect(ax, ay, artSize, artSize, Theme.BG_ELEVATED, Theme.BORDER_SUB);
            drawCenteredString(this.fontRendererObj, cur != null ? cur.format.badge : "LOCAL", ax + artSize / 2, ay + artSize / 2 - 4, accent);
        }

        int infoX = ax + artSize + 10;
        int infoW = contentW - artSize - 92;
        String title = (cur != null) ? cur.getDisplayTitle() : "Nothing Playing";
        String artist = (cur != null)
            ? (cur.isStream() && playback.getLiveStationName() != null ? playback.getLiveStationName() : cur.getDisplayArtist())
            : "Open All Songs or Streams/URL";
        String album = (cur != null) ? cur.getDisplayAlbum() : playback.getStatusMessage();

        this.fontRendererObj.drawStringWithShadow(Theme.trim(this.fontRendererObj, title, infoW), infoX, ay + 4, Theme.TEXT_MAIN);
        this.fontRendererObj.drawString(Theme.trim(this.fontRendererObj, artist, infoW), infoX, ay + 17, Theme.TEXT_MUTED);
        this.fontRendererObj.drawString(Theme.trim(this.fontRendererObj, album, infoW), infoX, ay + 29, Theme.TEXT_DIM);

        if (cur != null) {
            String badge = cur.lossless ? ("LOSSLESS " + cur.format.badge) : cur.format.badge;
            Theme.drawPill(this.fontRendererObj, badge, infoX, ay + 44, cur.lossless ? Theme.LOSSLESS_GREEN : (cur.isStream() ? accent2 : accent), 0xFFFFFFFF);
            if (!cur.isStream() && playlists.isFavorite(cur.path)) {
                Theme.drawPill(this.fontRendererObj, "FAV", infoX + this.fontRendererObj.getStringWidth(badge) + 12, ay + 44, Theme.CRIMSON_FAV, 0xFFFFFFFF);
            }
        }

        int barY = ay + artSize + 10;
        Gui.drawRect(contentX, barY, contentX + contentW, barY + 6, Theme.BG_ELEVATED);
        long pos = playback.getPositionMs();
        long dur = (cur != null) ? cur.durationMs : -1L;
        float prog = (dur > 0) ? Math.min(1.0f, pos / (float) dur) : (cur != null && cur.isStream() ? 1.0f : 0.0f);
        Gui.drawRect(contentX, barY, contentX + (int) (contentW * prog), barY + 6, accent);
        this.fontRendererObj.drawString(Theme.formatTime(pos), contentX, barY + 9, Theme.TEXT_DIM);
        String durStr = (cur != null && cur.isStream()) ? "LIVE" : Theme.formatTime(dur);
        this.fontRendererObj.drawString(durStr, contentX + contentW - this.fontRendererObj.getStringWidth(durStr), barY + 9, Theme.TEXT_DIM);

        int qTop = barY + 24;
        if (config.integration.mediaBridgeEnabled) {
            MediaBridgeClient.ExternalTrackState ext = bridge.getState();
            String bTxt = ext.connected
                ? ("External Bridge (" + ext.sourceApp + "): " + ext.title + " - " + ext.artist)
                : ("YT Bridge: waiting on 127.0.0.1:" + config.integration.mediaBridgePort);
            this.fontRendererObj.drawString(Theme.trim(this.fontRendererObj, bTxt, contentW), contentX, qTop, accent2);
            qTop += 13;
        }

        List<Track> q = playlists.getQueueSnapshot();
        this.fontRendererObj.drawStringWithShadow("Up Next Queue (" + q.size() + ")", contentX, qTop, Theme.TEXT_MAIN);
        int qListY = qTop + 12;
        int qAvailH = (contentY + contentH) - qListY;
        Gui.drawRect(contentX, qListY, contentX + contentW, qListY + Math.max(20, qAvailH), Theme.BG_PANEL);
        if (q.isEmpty()) {
            this.fontRendererObj.drawString("Status: " + playback.getStatusMessage(), contentX + 6, qListY + 6, Theme.TEXT_DIM);
        } else {
            int maxRows = Math.max(1, qAvailH / 16);
            for (int i = 0; i < Math.min(maxRows, q.size()); i++) {
                Track qt = q.get(i);
                this.fontRendererObj.drawString(
                    (i + 1) + ". " + Theme.trim(this.fontRendererObj, qt.getDisplayTitle() + " - " + qt.getDisplayArtist(), contentW - 14),
                    contentX + 6, qListY + 4 + i * 16, Theme.TEXT_MUTED);
            }
        }
    }

    private void drawGroupPage(Map<String, List<Track>> groups, int mouseX, int mouseY, int accent) {
        if (selectedGroup != null) {
            List<Track> groupTracks = groups.get(selectedGroup);
            this.fontRendererObj.drawStringWithShadow(Theme.trim(this.fontRendererObj, selectedGroup, contentW - 74), contentX + 70, contentY + 5, Theme.TEXT_MAIN);
            if (groupTracks != null) {
                drawTrackList(groupTracks, contentX, contentY + 22, contentW, contentH - 22, mouseX, mouseY, false, accent);
            }
            return;
        }

        List<String> keys = new ArrayList<String>();
        String q = searchField.getText().trim().toLowerCase();
        for (String k : groups.keySet()) {
            if (q.isEmpty() || k.toLowerCase().contains(q)) keys.add(k);
        }
        Gui.drawRect(contentX, contentY, contentX + contentW, contentY + contentH, Theme.BG_PANEL);
        int vis = Math.max(1, contentH / rowH);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, keys.size() - vis)));
        for (int i = 0; i < vis && (scroll + i) < keys.size(); i++) {
            String name = keys.get(scroll + i);
            int ry = contentY + i * rowH;
            boolean hov = mouseX >= contentX && mouseX <= contentX + contentW && mouseY >= ry && mouseY < ry + rowH;
            Gui.drawRect(contentX + 1, ry + 1, contentX + contentW - 1, ry + rowH - 1, hov ? Theme.BG_HOVER : Theme.BG_ELEVATED);
            int cnt = groups.get(name).size();
            String right = cnt + (cnt == 1 ? " song" : " songs");
            this.fontRendererObj.drawStringWithShadow(Theme.trim(this.fontRendererObj, name, contentW - 70), contentX + 6, ry + (rowH - 8) / 2, Theme.TEXT_MAIN);
            this.fontRendererObj.drawString(right, contentX + contentW - this.fontRendererObj.getStringWidth(right) - 6, ry + (rowH - 8) / 2, accent);
        }
    }

    private void drawPlaylistsPage(int mouseX, int mouseY, int accent, int accent2) {
        if (playlistNameField != null) {
            playlistNameField.drawTextBox();
            if (playlistNameField.getText().isEmpty() && !playlistNameField.isFocused()) {
                this.fontRendererObj.drawString("New playlist name...", playlistNameField.xPosition + 4, playlistNameField.yPosition + 5, Theme.TEXT_DIM);
            }
        }

        int splitY = contentY + 22;
        int leftW = Math.min(108, contentW / 3);
        int rightX = contentX + leftW + 6;
        int rightW = contentW - leftW - 6;
        int areaH = contentH - 22;

        Gui.drawRect(contentX, splitY, contentX + leftW, splitY + areaH, Theme.BG_PANEL);
        List<Playlist> custom = playlists.getPlaylists();
        drawPlaylistTabRow("Favorites", -1, contentX, splitY, leftW, mouseX, mouseY, accent2);
        drawPlaylistTabRow("Recent", -2, contentX, splitY + 20, leftW, mouseX, mouseY, accent);
        for (int i = 0; i < custom.size() && (40 + i * 20) + 18 <= areaH; i++) {
            drawPlaylistTabRow(custom.get(i).name, i, contentX, splitY + 40 + i * 20, leftW, mouseX, mouseY, accent);
        }

        List<Track> shown;
        if (selectedPlaylistIdx == -1) shown = playlists.getFavoriteTracks(library);
        else if (selectedPlaylistIdx == -2) shown = playlists.getRecentlyPlayedTracks(library);
        else shown = playlists.getPlaylistTracks(selectedPlaylistIdx, library);

        drawTrackList(shown, rightX, splitY, rightW, areaH, mouseX, mouseY, selectedPlaylistIdx >= 0, accent);
    }

    private void drawPlaylistTabRow(String label, int id, int x, int y, int w, int mx, int my, int accent) {
        boolean sel = (selectedPlaylistIdx == id);
        boolean hov = mx >= x && mx <= x + w && my >= y && my < y + 19;
        Gui.drawRect(x + 1, y + 1, x + w - 1, y + 19, sel ? Theme.withAlpha(accent, 0.35f) : (hov ? Theme.BG_HOVER : Theme.BG_ELEVATED));
        this.fontRendererObj.drawString(Theme.trim(this.fontRendererObj, label, w - 8), x + 4, y + 6, sel ? 0xFFFFFFFF : Theme.TEXT_MUTED);
    }

    private void drawTrackList(List<Track> tracks, int x, int y, int w, int h, int mx, int my, boolean playlistReorder, int accent) {
        Gui.drawRect(x, y, x + w, y + h, Theme.BG_PANEL);
        if (tracks.isEmpty()) {
            String msg = library.isScanning() ? "Scanning folders..." : "No tracks here yet.";
            drawCenteredString(this.fontRendererObj, msg, x + w / 2, y + h / 2 - 4, Theme.TEXT_DIM);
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
            Gui.drawRect(x + 1, ry + 1, x + w - 1, ry + rowH - 1, bg);

            int ty = ry + (rowH - 8) / 2;
            int actionReserve = playlistReorder ? 58 : 74;
            String line = t.getDisplayTitle() + " - " + t.getDisplayArtist();
            this.fontRendererObj.drawStringWithShadow(Theme.trim(this.fontRendererObj, line, w - actionReserve - 8), x + 5, ty, isCur ? 0xFFFFFFFF : Theme.TEXT_MAIN);

            if (playlistReorder) {
                this.fontRendererObj.drawString("^", x + w - 48, ty, Theme.TEXT_MUTED);
                this.fontRendererObj.drawString("v", x + w - 34, ty, Theme.TEXT_MUTED);
                this.fontRendererObj.drawString("x", x + w - 18, ty, Theme.CRIMSON_FAV);
            } else {
                String bdg = t.format.badge;
                int bCol = t.lossless ? Theme.LOSSLESS_GREEN : accent;
                this.fontRendererObj.drawString(bdg, x + w - 70, ty, bCol);
                this.fontRendererObj.drawString("+Q", x + w - 44, ty, Theme.TEXT_MUTED);
                this.fontRendererObj.drawString("+P", x + w - 26, ty, Theme.TEXT_MUTED);
                boolean fav = playlists.isFavorite(t.path);
                this.fontRendererObj.drawString("*", x + w - 10, ty, fav ? Theme.CRIMSON_FAV : Theme.TEXT_DIM);
            }
        }
    }

    private void drawSettingsPage(int mouseX, int mouseY, int accent) {
        int fy = contentY + 96;
        this.fontRendererObj.drawStringWithShadow("Saved Music Folders (" + library.getScanStatus() + "):", contentX, fy, Theme.TEXT_MAIN);
        int boxY = fy + 12;
        int boxH = Math.max(30, (contentY + contentH) - boxY);
        Gui.drawRect(contentX, boxY, contentX + contentW, boxY + boxH, Theme.BG_PANEL);

        List<String> dirs = config.library.musicFolders;
        int maxRows = Math.max(1, boxH / 16);
        for (int i = 0; i < Math.min(maxRows, dirs.size()); i++) {
            int ry = boxY + 2 + i * 16;
            this.fontRendererObj.drawString(Theme.trim(this.fontRendererObj, dirs.get(i), contentW - 26), contentX + 5, ry + 2, Theme.TEXT_MUTED);
            this.fontRendererObj.drawString("X", contentX + contentW - 14, ry + 2, Theme.CRIMSON_FAV);
        }
    }

    private void drawBrowserOverlay(int mx, int my, int accent) {
        this.fontRendererObj.drawStringWithShadow(browserPickFile ? "Select Audio File (.mp3/.flac/.wav/.ogg)" : "Select Music Folder", px + 10, py + 10, accent);
        String curPath = browserDir != null ? browserDir.getAbsolutePath() : "/";
        this.fontRendererObj.drawString(Theme.trim(this.fontRendererObj, curPath, pw - 20), px + 10, py + 22, Theme.TEXT_MUTED);

        int lx = px + 10, ly = py + 56, lw = pw - 20, lh = ph - 88;
        Gui.drawRect(lx, ly, lx + lw, ly + lh, Theme.BG_PANEL);

        if (browserAccessDenied) {
            this.fontRendererObj.drawStringWithShadow("Android denied read access to this folder!", lx + 8, ly + 10, Theme.CRIMSON_FAV);
            this.fontRendererObj.drawString("Grant 'All Files Access' to Zalith Launcher 2 in Android Settings,", lx + 8, ly + 26, Theme.TEXT_MAIN);
            this.fontRendererObj.drawString("OR tap [MC/music] above (always readable on Android 16).", lx + 8, ly + 40, Theme.LOSSLESS_GREEN);
            return;
        }
        if (browserEntries.isEmpty()) {
            drawCenteredString(this.fontRendererObj, "Folder is empty (no subfolders or supported audio files).", lx + lw / 2, ly + lh / 2 - 4, Theme.TEXT_DIM);
            return;
        }

        int vis = Math.max(1, lh / rowH);
        browserScroll = Math.max(0, Math.min(browserScroll, Math.max(0, browserEntries.size() - vis)));

        for (int i = 0; i < vis && (browserScroll + i) < browserEntries.size(); i++) {
            File f = browserEntries.get(browserScroll + i);
            int ry = ly + i * rowH;
            boolean hov = mx >= lx && mx <= lx + lw && my >= ry && my < ry + rowH;
            Gui.drawRect(lx + 1, ry + 1, lx + lw - 1, ry + rowH - 1, hov ? Theme.BG_HOVER : Theme.BG_ELEVATED);
            String prefix = f.isDirectory() ? "[DIR] " : "[AUDIO] ";
            int col = f.isDirectory() ? accent : Theme.LOSSLESS_GREEN;
            this.fontRendererObj.drawString(prefix + Theme.trim(this.fontRendererObj, f.getName(), lw - 55), lx + 6, ry + (rowH - 8) / 2, col);
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        super.mouseClicked(mouseX, mouseY, mouseButton);

        if (browserOpen) {
            int lx = px + 10, ly = py + 56, lw = pw - 20, lh = ph - 88;
            if (mouseButton == 0 && mouseX >= lx && mouseX <= lx + lw && mouseY >= ly && mouseY <= ly + lh) {
                int idx = browserScroll + (mouseY - ly) / rowH;
                if (idx >= 0 && idx < browserEntries.size()) {
                    File chosen = browserEntries.get(idx);
                    if (chosen.isDirectory()) {
                        browserDir = chosen;
                        browserScroll = 0;
                        refreshBrowserEntries();
                    } else if (browserPickFile) {
                        library.addIndividualFile(chosen.getAbsolutePath());
                        browserOpen = false;
                        initGui();
                    }
                }
            }
            return;
        }

        if (page == PAGE_ALL || page == PAGE_ALBUMS || page == PAGE_ARTISTS) {
            searchField.mouseClicked(mouseX, mouseY, mouseButton);
        }
        if (page == PAGE_PLAYLISTS && playlistNameField != null) {
            playlistNameField.mouseClicked(mouseX, mouseY, mouseButton);
        }
        if (page == PAGE_STREAMS) {
            if (streamNameField != null) streamNameField.mouseClicked(mouseX, mouseY, mouseButton);
            if (streamUrlField != null) streamUrlField.mouseClicked(mouseX, mouseY, mouseButton);
        }
        if (mouseButton != 0) return;

        if (page == PAGE_NOW) {
            int barY = contentY + 2 + 64 + 10;
            if (mouseX >= contentX && mouseX <= contentX + contentW && mouseY >= barY - 3 && mouseY <= barY + 9) {
                Track cur = playback.getCurrentTrack();
                if (cur != null && !cur.isStream() && cur.durationMs > 0) {
                    float ratio = (mouseX - contentX) / (float) contentW;
                    playback.seekToMs((long) (cur.durationMs * Math.max(0f, Math.min(1f, ratio))));
                }
            }
        } else if (page == PAGE_ALL) {
            handleTrackListClick(library.search(searchField.getText()), contentX, contentY, contentW, contentH, mouseX, mouseY, false);
        } else if (page == PAGE_ALBUMS) {
            handleGroupClick(library.getAlbums(), mouseX, mouseY);
        } else if (page == PAGE_ARTISTS) {
            handleGroupClick(library.getArtists(), mouseX, mouseY);
        } else if (page == PAGE_PLAYLISTS) {
            handlePlaylistsClick(mouseX, mouseY);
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
                }
            }
        } else if (page == PAGE_SETTINGS) {
            int boxY = contentY + 108;
            if (mouseX >= contentX + contentW - 20 && mouseX <= contentX + contentW && mouseY >= boxY) {
                int idx = (mouseY - boxY) / 16;
                if (idx >= 0 && idx < config.library.musicFolders.size()) {
                    library.removeFolder(config.library.musicFolders.get(idx));
                }
            }
        }
    }

    private void handleGroupClick(Map<String, List<Track>> groups, int mx, int my) {
        if (selectedGroup != null) {
            List<Track> list = groups.get(selectedGroup);
            if (list != null) handleTrackListClick(list, contentX, contentY + 22, contentW, contentH - 22, mx, my, false);
            return;
        }
        if (mx < contentX || mx > contentX + contentW || my < contentY || my > contentY + contentH) return;
        List<String> keys = new ArrayList<String>();
        String q = searchField.getText().trim().toLowerCase();
        for (String k : groups.keySet()) {
            if (q.isEmpty() || k.toLowerCase().contains(q)) keys.add(k);
        }
        int idx = scroll + (my - contentY) / rowH;
        if (idx >= 0 && idx < keys.size()) {
            selectedGroup = keys.get(idx);
            scroll = 0;
            initGui();
        }
    }

    private void handlePlaylistsClick(int mx, int my) {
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
            return;
        }

        List<Track> shown = (selectedPlaylistIdx == -1) ? playlists.getFavoriteTracks(library)
            : (selectedPlaylistIdx == -2 ? playlists.getRecentlyPlayedTracks(library)
            : playlists.getPlaylistTracks(selectedPlaylistIdx, library));
        handleTrackListClick(shown, rightX, splitY, rightW, areaH, mx, my, selectedPlaylistIdx >= 0);
    }

    private void handleTrackListClick(List<Track> tracks, int x, int y, int w, int h, int mx, int my, boolean playlistReorder) {
        if (mx < x || mx > x + w || my < y || my > y + h) return;
        int idx = scroll + (my - y) / rowH;
        if (idx < 0 || idx >= tracks.size()) return;
        Track t = tracks.get(idx);

        if (playlistReorder) {
            if (mx >= x + w - 54 && mx < x + w - 38) {
                playlists.moveTrack(selectedPlaylistIdx, idx, idx - 1);
                return;
            } else if (mx >= x + w - 38 && mx < x + w - 22) {
                playlists.moveTrack(selectedPlaylistIdx, idx, idx + 1);
                return;
            } else if (mx >= x + w - 22) {
                playlists.removeTrackFromPlaylist(selectedPlaylistIdx, idx);
                return;
            }
            draggingPlaylistRow = idx;
            playback.playTrack(t, tracks);
            return;
        }

        if (mx >= x + w - 48 && mx < x + w - 30) {
            playlists.addToQueue(t);
        } else if (mx >= x + w - 30 && mx < x + w - 14) {
            if (playlists.getPlaylists().isEmpty()) {
                playlists.createPlaylist("My Playlist");
            }
            int targetPl = (selectedPlaylistIdx >= 0 && selectedPlaylistIdx < playlists.getPlaylists().size()) ? selectedPlaylistIdx : 0;
            playlists.addTrackToPlaylist(targetPl, t.path);
        } else if (mx >= x + w - 14) {
            playlists.toggleFavorite(t.path);
        } else {
            playback.playTrack(t, tracks);
        }
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        super.mouseReleased(mouseX, mouseY, state);
        if (draggingPlaylistRow >= 0 && page == PAGE_PLAYLISTS && selectedPlaylistIdx >= 0) {
            int splitY = contentY + 22;
            int targetIdx = scroll + (mouseY - splitY) / rowH;
            if (targetIdx != draggingPlaylistRow) {
                playlists.moveTrack(selectedPlaylistIdx, draggingPlaylistRow, targetIdx);
            }
        }
        draggingPlaylistRow = -1;
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            if (browserOpen) {
                browserScroll = Math.max(0, browserScroll + (wheel > 0 ? -2 : 2));
            } else {
                scroll = Math.max(0, scroll + (wheel > 0 ? -2 : 2));
            }
        }
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (!browserOpen) {
            if ((page == PAGE_ALL || page == PAGE_ALBUMS || page == PAGE_ARTISTS)
                && searchField != null && searchField.isFocused()) {
                if (searchField.textboxKeyTyped(typedChar, keyCode)) {
                    scroll = 0;
                    return;
                }
            }
            if (page == PAGE_PLAYLISTS && playlistNameField != null && playlistNameField.isFocused()) {
                if (playlistNameField.textboxKeyTyped(typedChar, keyCode)) return;
            }
            if (page == PAGE_STREAMS) {
                if (streamNameField != null && streamNameField.isFocused() && streamNameField.textboxKeyTyped(typedChar, keyCode)) return;
                if (streamUrlField != null && streamUrlField.isFocused() && streamUrlField.textboxKeyTyped(typedChar, keyCode)) return;
            }
        }
        super.keyTyped(typedChar, keyCode);
    }
}
