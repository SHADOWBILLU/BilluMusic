package com.billu.music.ui;

import com.billu.music.audio.PlaybackController;
import com.billu.music.core.config.BilluMusicConfig;
import com.billu.music.core.model.Track;
import com.billu.music.integration.MediaBridgeClient;
import com.billu.music.platform.ArtworkManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/**
 * Lunar Client-inspired customizable Music HUD.
 * Supports Compact & Expanded modes, album artwork, reactive equalizer, cached timestamps,
 * transparency, 4 background styles, auto-hide when stopped, and mouse/touch button clicks.
 */
public class MusicHudRenderer {
    public static final int EXPANDED_W = 188;
    public static final int EXPANDED_H = 52;
    public static final int COMPACT_W = 164;
    public static final int COMPACT_H = 26;

    private final PlaybackController playback;
    private final BilluMusicConfig config;
    private final ArtworkManager artwork;
    private final MediaBridgeClient bridge;

    private float smoothLevel = 0.0f;
    private float smoothProgress = 0.0f;
    private long lastCachedSec = -1L;
    private String cachedTimeLine = "0:00 / --:--";

    public MusicHudRenderer(PlaybackController playback, BilluMusicConfig config,
                            ArtworkManager artwork, MediaBridgeClient bridge) {
        this.playback = playback;
        this.config = config;
        this.artwork = artwork;
        this.bridge = bridge;
    }

    public int getCardWidth() {
        return config.hud.compactMode ? COMPACT_W : EXPANDED_W;
    }

    public int getCardHeight() {
        return config.hud.compactMode ? COMPACT_H : EXPANDED_H;
    }

    @SubscribeEvent
    public void onRenderOverlay(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) return;
        Minecraft mc = Minecraft.getMinecraft();
        artwork.processPendingUploads(mc);

        if (!config.hud.enabled) return;
        if (mc.gameSettings.hideGUI || mc.gameSettings.showDebugInfo) return;
        if (mc.currentScreen instanceof MusicGuiScreen || mc.currentScreen instanceof HudEditorScreen) return;

        boolean localActive = playback.isActive();
        boolean bridgeActive = !localActive && bridge.isBridgeActive();
        if (config.hud.autoHideWhenStopped && !localActive && !bridgeActive) return;
        if (playback.getCurrentTrack() == null && !bridgeActive && config.hud.autoHideWhenStopped) return;

        renderHud(mc, config.hud.x, config.hud.y, config.hud.scale, false);
    }

    public void renderHud(Minecraft mc, int x, int y, float scale, boolean editorMode) {
        ScaledResolution sr = new ScaledResolution(mc);
        int w = getCardWidth();
        int h = getCardHeight();
        int maxX = Math.max(0, (int) (sr.getScaledWidth() - w * scale));
        int maxY = Math.max(0, (int) (sr.getScaledHeight() - h * scale));
        int cx = Math.max(0, Math.min(x, maxX));
        int cy = Math.max(0, Math.min(y, maxY));

        BilluMusicConfig.HudConfig hc = config.hud;
        int accent = Theme.primary(hc.themeIndex);
        int accent2 = Theme.secondary(hc.themeIndex);

        // Determine active source (Built-In Local vs Optional External Bridge)
        Track localTrack = playback.getCurrentTrack();
        boolean useBridge = !playback.isActive() && bridge.isBridgeActive();
        MediaBridgeClient.ExternalTrackState ext = bridge.getState();

        String title = useBridge ? ext.title : (localTrack != null ? localTrack.getDisplayTitle() : "BilluMusic");
        String artist = useBridge ? (ext.artist + " (" + ext.sourceApp + ")")
            : (localTrack != null ? localTrack.getDisplayArtist() : "Press F8 or /bmusic");
        long posMs = useBridge ? ext.positionMs : playback.getPositionMs();
        long durMs = useBridge ? ext.durationMs : (localTrack != null ? localTrack.durationMs : -1L);
        boolean isPlaying = useBridge ? ext.playing : (playback.getStatus() == PlaybackController.Status.PLAYING);

        // Smooth exponential animation independent of FPS
        float targetLvl = isPlaying ? Math.max(0.22f, playback.getAudioLevel()) : 0.0f;
        smoothLevel += (targetLvl - smoothLevel) * 0.25f;

        float targetProg = (durMs > 0) ? Math.min(1.0f, Math.max(0.0f, posMs / (float) durMs)) : 0.0f;
        smoothProgress += (targetProg - smoothProgress) * 0.30f;

        long curSec = posMs / 1000L;
        if (curSec != lastCachedSec) {
            lastCachedSec = curSec;
            cachedTimeLine = Theme.formatTime(posMs) + " / " + Theme.formatTime(durMs);
        }

        GlStateManager.pushMatrix();
        GlStateManager.translate(cx, cy, 0.0f);
        GlStateManager.scale(scale, scale, 1.0f);

        // Background style
        drawHudBackground(w, h, hc.backgroundStyle, hc.opacity, accent, accent2, editorMode);

        FontRenderer fr = mc.fontRendererObj;
        if (hc.compactMode) {
            renderCompact(mc, fr, w, h, localTrack, useBridge, title, artist, isPlaying, accent, accent2);
        } else {
            renderExpanded(mc, fr, w, h, localTrack, useBridge, title, artist, isPlaying, accent, accent2);
        }

        GlStateManager.popMatrix();
    }

    private void drawHudBackground(int w, int h, String style, float opacity, int accent, int accent2, boolean editorMode) {
        if (!"NONE".equals(style)) {
            int bgRgb = "SOLID".equals(style) ? 0x0D0E14 : ("MINIMAL".equals(style) ? 0x0A0A0F : 0x11121B);
            float alpha = "SOLID".equals(style) ? Math.max(0.85f, opacity)
                : ("MINIMAL".equals(style) ? opacity * 0.55f : opacity * 0.85f);
            Gui.drawRect(0, 0, w, h, Theme.withAlpha(bgRgb, alpha));
        }
        int borderCol = editorMode ? 0xFFFFFFFF : Theme.withAlpha(accent, 0.45f);
        if (!"NONE".equals(style) || editorMode) {
            Gui.drawRect(0, 0, w, 1, borderCol);
            Gui.drawRect(0, h - 1, w, h, Theme.withAlpha(accent2, 0.45f));
            Gui.drawRect(0, 0, 1, h, borderCol);
            Gui.drawRect(w - 1, 0, w, h, borderCol);
            // Dual-tone left accent strip (purple top, crimson bottom)
            Gui.drawRect(0, 0, 3, h / 2, accent);
            Gui.drawRect(0, h / 2, 3, h, accent2);
        }
    }

    private void renderCompact(Minecraft mc, FontRenderer fr, int w, int h, Track track, boolean useBridge,
                               String title, String artist, boolean isPlaying, int accent, int accent2) {
        int textX = 7;
        if (config.hud.showArtwork) {
            drawArtOrEqualizer(mc, track, useBridge, 6, 4, 18, isPlaying, accent, accent2);
            textX = 28;
        }
        int rightLimit = w - 6;
        if (config.hud.showFormatBadge) {
            String badge = useBridge ? "EXT" : (track != null ? (track.lossless ? "LOSSLESS" : track.format.badge) : "IDLE");
            int bw = fr.getStringWidth(badge) + 6;
            int bCol = useBridge ? Theme.CRIMSON_FAV : (track != null && track.lossless ? Theme.LOSSLESS_GREEN : accent);
            Gui.drawRect(w - bw - 4, 4, w - 4, 14, bCol);
            fr.drawString(badge, w - bw - 1, 5, 0xFFFFFFFF);
            rightLimit = w - bw - 8;
        }
        fr.drawStringWithShadow(Theme.marquee(fr, title, rightLimit - textX), textX, 5, Theme.TEXT_MAIN);

        if (config.hud.showProgressBar) {
            int barW = w - textX - 6;
            Gui.drawRect(textX, 18, textX + barW, 21, 0xFF27273A);
            Gui.drawRect(textX, 18, textX + (int) (barW * smoothProgress), 21, accent);
        }
    }

    private void renderExpanded(Minecraft mc, FontRenderer fr, int w, int h, Track track, boolean useBridge,
                                String title, String artist, boolean isPlaying, int accent, int accent2) {
        int textX = 8;
        if (config.hud.showArtwork) {
            drawArtOrEqualizer(mc, track, useBridge, 7, 7, 36, isPlaying, accent, accent2);
            textX = 48;
        }

        int titleRight = w - 6;
        if (config.hud.showFormatBadge) {
            String badge = useBridge ? "EXT" : (track != null ? (track.lossless ? "FLAC/WAV" : track.format.badge) : "IDLE");
            if (track != null && track.lossless) badge = track.format.badge;
            int bw = fr.getStringWidth(badge) + 6;
            int bCol = useBridge ? Theme.CRIMSON_FAV : (track != null && track.lossless ? Theme.LOSSLESS_GREEN : accent);
            Gui.drawRect(w - bw - 5, 6, w - 5, 16, bCol);
            fr.drawString(badge, w - bw - 2, 7, 0xFFFFFFFF);
            titleRight = w - bw - 9;
        }

        fr.drawStringWithShadow(Theme.marquee(fr, title, titleRight - textX), textX, 7, Theme.TEXT_MAIN);

        if (config.hud.showArtist) {
            fr.drawString(Theme.trim(fr, artist, w - textX - 6), textX, 18, Theme.TEXT_MUTED);
        }

        // Progress bar
        if (config.hud.showProgressBar) {
            int barW = w - textX - 6;
            Gui.drawRect(textX, 29, textX + barW, 32, 0xFF27273A);
            int fillW = (int) (barW * smoothProgress);
            Gui.drawRect(textX, 29, textX + fillW, 32, accent);
            if (fillW > 2) {
                Gui.drawRect(textX + fillW - 2, 28, textX + fillW, 33, accent2);
            }
        }

        // Bottom row: Timestamps + Controls + Volume
        int bottomY = 37;
        if (config.hud.showTimestamps) {
            fr.drawString(cachedTimeLine, textX, bottomY, Theme.TEXT_DIM);
        }
        if (config.hud.showControls) {
            String ctrl = isPlaying ? "|<  ||  >|" : "|<  >  >|";
            int cw = fr.getStringWidth(ctrl);
            int cx = config.hud.showVolume ? (w - cw - 34) : (w - cw - 6);
            fr.drawString(ctrl, cx, bottomY, Theme.TEXT_MAIN);
        }
        if (config.hud.showVolume) {
            String vol = Math.round(config.audio.volume * 100) + "%";
            int vw = fr.getStringWidth(vol);
            fr.drawString(vol, w - vw - 5, bottomY, accent);
        }
    }

    private void drawArtOrEqualizer(Minecraft mc, Track track, boolean useBridge,
                                    int x, int y, int size, boolean isPlaying, int accent, int accent2) {
        ResourceLocation artLoc = (!useBridge && track != null && artwork != null && !artwork.isShuttingDown()) ? artwork.getArtwork(track) : null;
        if (artLoc != null) {
            GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);
            mc.getTextureManager().bindTexture(artLoc);
            Gui.drawModalRectWithCustomSizedTexture(x, y, 0, 0, size, size, size, size);
            return;
        }
        Gui.drawRect(x, y, x + size, y + size, 0xFF1A1B27);
        long t = System.currentTimeMillis();
        int bars = 4;
        int pad = Math.max(2, size / 7);
        int barW = Math.max(2, (size - pad * 2 - (bars - 1) * 2) / bars);
        int maxH = size - pad * 2;
        for (int i = 0; i < bars; i++) {
            int bh;
            if (!isPlaying) {
                bh = Math.max(2, maxH / 6);
            } else {
                double wave = (Math.sin(t / 135.0 + i * 1.4) + 1.0) * 0.5;
                bh = Math.max(3, (int) (wave * smoothLevel * maxH));
            }
            int bx = x + pad + i * (barW + 2);
            Gui.drawRect(bx, y + size - pad - bh, bx + barW, y + size - pad, (i % 2 == 0) ? accent : accent2);
        }
    }

    /**
     * Handles interactive clicks on the HUD controls when mouse cursor is active (e.g., in HUD Editor).
     */
    public boolean handleClick(int mouseX, int mouseY) {
        if (!config.hud.enabled || config.hud.compactMode || !config.hud.showControls) return false;
        float sc = config.hud.scale;
        int localX = (int) ((mouseX - config.hud.x) / sc);
        int localY = (int) ((mouseY - config.hud.y) / sc);
        if (localY < 34 || localY > EXPANDED_H) return false;
        int ctrlStart = config.hud.showVolume ? (EXPANDED_W - 84) : (EXPANDED_W - 56);
        if (localX >= ctrlStart && localX < ctrlStart + 16) {
            if (!playback.isActive() && bridge.isBridgeActive()) bridge.sendControlAsync("prev");
            else playback.previous();
            return true;
        } else if (localX >= ctrlStart + 16 && localX < ctrlStart + 34) {
            if (!playback.isActive() && bridge.isBridgeActive()) bridge.sendControlAsync("playpause");
            else playback.togglePlayPause();
            return true;
        } else if (localX >= ctrlStart + 34 && localX < ctrlStart + 52) {
            if (!playback.isActive() && bridge.isBridgeActive()) bridge.sendControlAsync("next");
            else playback.next();
            return true;
        }
        return false;
    }
}
