package com.billu.music.ui;

import com.billu.music.audio.PlaybackController;
import com.billu.music.core.config.BilluMusicConfig;
import com.billu.music.core.model.Track;
import com.billu.music.integration.MediaBridgeClient;
import com.billu.music.platform.ArtworkManager;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2fStack;

/**
 * Blaze3D Lunar-style customizable Music HUD for Minecraft 26.2.
 * Attached via HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, ...)
 * so it automatically respects F1 hide-HUD and works with both OpenGL & Vulkan backends.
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

    public void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        playback.onRenderHeartbeat(mc.player != null);
        artwork.processPendingUploads(mc);

        if (!config.hud.enabled) return;
        if (mc.player == null) return;
        if (mc.gui.screen() instanceof MusicGuiScreen || mc.gui.screen() instanceof HudEditorScreen) return;

        boolean localActive = playback.isActive();
        boolean bridgeActive = !localActive && bridge.isBridgeActive();
        if (config.hud.autoHideWhenStopped && !localActive && !bridgeActive) return;

        renderHud(graphics, mc, config.hud.x, config.hud.y, config.hud.scale, false);
    }

    public void renderHud(GuiGraphicsExtractor g, Minecraft mc, int x, int y, float scale, boolean editorMode) {
        int w = getCardWidth();
        int h = getCardHeight();
        int maxX = Math.max(0, (int) (g.guiWidth() - w * scale));
        int maxY = Math.max(0, (int) (g.guiHeight() - h * scale));
        int cx = Math.max(0, Math.min(x, maxX));
        int cy = Math.max(0, Math.min(y, maxY));

        BilluMusicConfig.HudConfig hc = config.hud;
        int accent = Theme.primary(hc.themeIndex);
        int accent2 = Theme.secondary(hc.themeIndex);

        Track localTrack = playback.getCurrentTrack();
        boolean useBridge = !playback.isActive() && bridge.isBridgeActive();
        MediaBridgeClient.ExternalTrackState ext = bridge.getState();

        String title = useBridge ? ext.title : (localTrack != null ? localTrack.getDisplayTitle() : "BilluMusic");
        String artist = useBridge ? (ext.artist + " (" + ext.sourceApp + ")")
            : (localTrack != null
                ? (localTrack.isStream() && playback.getLiveStationName() != null ? playback.getLiveStationName() : localTrack.getDisplayArtist())
                : "Press F8 or /bmusic");
        long posMs = useBridge ? ext.positionMs : playback.getPositionMs();
        long durMs = useBridge ? ext.durationMs : (localTrack != null ? localTrack.durationMs : -1L);
        boolean isPlaying = useBridge ? ext.playing : (playback.getStatus() == PlaybackController.Status.PLAYING);

        float targetLvl = isPlaying ? Math.max(0.22f, playback.getAudioLevel()) : 0.0f;
        smoothLevel += (targetLvl - smoothLevel) * 0.25f;

        float targetProg = (durMs > 0) ? Math.min(1.0f, Math.max(0.0f, posMs / (float) durMs))
            : (localTrack != null && localTrack.isStream() ? 1.0f : 0.0f);
        smoothProgress += (targetProg - smoothProgress) * 0.30f;

        long curSec = posMs / 1000L;
        if (curSec != lastCachedSec) {
            lastCachedSec = curSec;
            cachedTimeLine = Theme.formatTime(posMs) + " / " + (localTrack != null && localTrack.isStream() ? "LIVE" : Theme.formatTime(durMs));
        }

        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(cx, cy);
        pose.scale(scale, scale);

        drawHudBackground(g, w, h, hc.backgroundStyle, hc.opacity, accent, accent2, editorMode);

        Font font = mc.font;
        if (hc.compactMode) {
            renderCompact(g, font, w, h, localTrack, useBridge, title, isPlaying, accent, accent2);
        } else {
            renderExpanded(g, font, w, h, localTrack, useBridge, title, artist, isPlaying, accent, accent2);
        }

        pose.popMatrix();
    }

    private void drawHudBackground(GuiGraphicsExtractor g, int w, int h, String style,
                                   float opacity, int accent, int accent2, boolean editorMode) {
        if (!"NONE".equals(style)) {
            int bgRgb = "SOLID".equals(style) ? 0x0D0E14 : ("MINIMAL".equals(style) ? 0x0A0A0F : 0x11121B);
            float alpha = "SOLID".equals(style) ? Math.max(0.85f, opacity)
                : ("MINIMAL".equals(style) ? opacity * 0.55f : opacity * 0.85f);
            g.fill(0, 0, w, h, Theme.withAlpha(bgRgb, alpha));
        }
        int borderCol = editorMode ? 0xFFFFFFFF : Theme.withAlpha(accent, 0.50f);
        if (!"NONE".equals(style) || editorMode) {
            g.outline(0, 0, w, h, borderCol);
            g.fill(0, 0, 3, h / 2, accent);
            g.fill(0, h / 2, 3, h, accent2);
        }
    }

    private void renderCompact(GuiGraphicsExtractor g, Font font, int w, int h, Track track, boolean useBridge,
                               String title, boolean isPlaying, int accent, int accent2) {
        int textX = 7;
        if (config.hud.showArtwork) {
            drawArtOrEqualizer(g, track, useBridge, 6, 4, 18, isPlaying, accent, accent2);
            textX = 28;
        }
        int rightLimit = w - 6;
        if (config.hud.showFormatBadge) {
            String badge = useBridge ? "EXT" : (track != null ? track.format.badge : "IDLE");
            int bw = font.width(badge) + 6;
            int bCol = useBridge ? Theme.CRIMSON_FAV : (track != null && track.lossless ? Theme.LOSSLESS_GREEN : accent);
            g.fill(w - bw - 4, 4, w - 4, 14, bCol);
            g.text(font, badge, w - bw - 1, 5, 0xFFFFFFFF, false);
            rightLimit = w - bw - 8;
        }
        g.text(font, Theme.marquee(font, title, rightLimit - textX), textX, 5, Theme.TEXT_MAIN, true);

        if (config.hud.showProgressBar) {
            int barW = w - textX - 6;
            g.fill(textX, 18, textX + barW, 21, 0xFF27273A);
            g.fill(textX, 18, textX + (int) (barW * smoothProgress), 21, accent);
        }
    }

    private void renderExpanded(GuiGraphicsExtractor g, Font font, int w, int h, Track track, boolean useBridge,
                                String title, String artist, boolean isPlaying, int accent, int accent2) {
        int textX = 8;
        if (config.hud.showArtwork) {
            drawArtOrEqualizer(g, track, useBridge, 7, 7, 36, isPlaying, accent, accent2);
            textX = 48;
        }

        int titleRight = w - 6;
        if (config.hud.showFormatBadge) {
            String badge = useBridge ? "EXT" : (track != null ? track.format.badge : "IDLE");
            int bw = font.width(badge) + 6;
            int bCol = useBridge ? Theme.CRIMSON_FAV : (track != null && track.lossless ? Theme.LOSSLESS_GREEN : accent);
            g.fill(w - bw - 5, 6, w - 5, 16, bCol);
            g.text(font, badge, w - bw - 2, 7, 0xFFFFFFFF, false);
            titleRight = w - bw - 9;
        }

        g.text(font, Theme.marquee(font, title, titleRight - textX), textX, 7, Theme.TEXT_MAIN, true);

        if (config.hud.showArtist) {
            g.text(font, Theme.trim(font, artist, w - textX - 6), textX, 18, Theme.TEXT_MUTED, false);
        }

        if (config.hud.showProgressBar) {
            int barW = w - textX - 6;
            g.fill(textX, 29, textX + barW, 32, 0xFF27273A);
            int fillW = (int) (barW * smoothProgress);
            g.fill(textX, 29, textX + fillW, 32, accent);
            if (fillW > 2) {
                g.fill(textX + fillW - 2, 28, textX + fillW, 33, accent2);
            }
        }

        int bottomY = 37;
        if (config.hud.showTimestamps) {
            g.text(font, cachedTimeLine, textX, bottomY, Theme.TEXT_DIM, false);
        }
        if (config.hud.showControls) {
            String ctrl = isPlaying ? "|<  ||  >|" : "|<  >  >|";
            int cw = font.width(ctrl);
            int cx = config.hud.showVolume ? (w - cw - 34) : (w - cw - 6);
            g.text(font, ctrl, cx, bottomY, Theme.TEXT_MAIN, false);
        }
        if (config.hud.showVolume) {
            String vol = Math.round(config.audio.volume * 100) + "%";
            int vw = font.width(vol);
            g.text(font, vol, w - vw - 5, bottomY, accent, false);
        }
    }

    private void drawArtOrEqualizer(GuiGraphicsExtractor g, Track track, boolean useBridge,
                                    int x, int y, int size, boolean isPlaying, int accent, int accent2) {
        Identifier artId = (!useBridge && track != null && !track.isStream() && artwork != null && !artwork.isShuttingDown()) ? artwork.getArtwork(track) : null;
        if (artId != null) {
            g.blit(RenderPipelines.GUI_TEXTURED, artId, x, y, 0, 0, size, size, size, size);
            return;
        }
        g.fill(x, y, x + size, y + size, 0xFF1A1B27);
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
            g.fill(bx, y + size - pad - bh, bx + barW, y + size - pad, (i % 2 == 0) ? accent : accent2);
        }
    }
}
