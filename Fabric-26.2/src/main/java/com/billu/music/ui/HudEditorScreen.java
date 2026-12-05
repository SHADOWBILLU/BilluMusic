package com.billu.music.ui;

import com.billu.music.core.config.BilluMusicConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Mouse & touchscreen HUD drag-and-drop customization screen for Minecraft 26.2.
 */
public class HudEditorScreen extends Screen {
    private static final String[] BG_STYLES = new String[]{"FROSTED", "SOLID", "MINIMAL", "NONE"};

    private final MusicHudRenderer hudRenderer;
    private final BilluMusicConfig config;
    private final Screen parent;

    private boolean dragging = false;
    private int dragOffX = 0;
    private int dragOffY = 0;

    public HudEditorScreen(MusicHudRenderer hudRenderer, BilluMusicConfig config, Screen parent) {
        super(Component.literal("BilluMusic HUD Editor"));
        this.hudRenderer = hudRenderer;
        this.config = config;
        this.parent = parent;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        config.save();
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(parent);
        }
    }

    @Override
    protected void init() {
        int bw = 114;
        int bh = 20;
        int gap = 6;
        int totalW = bw * 3 + gap * 2;
        int startX = (this.width - totalW) / 2;
        int baseY = this.height - 96;
        BilluMusicConfig.HudConfig h = config.hud;

        addBtn(startX, baseY, bw, bh, "Mode: " + (h.compactMode ? "Compact" : "Expanded"), () -> {
            h.compactMode = !h.compactMode;
            saveAndRefresh();
        });
        addBtn(startX + bw + gap, baseY, bw, bh, "BG: " + h.backgroundStyle, () -> {
            int next = 0;
            for (int i = 0; i < BG_STYLES.length; i++) {
                if (BG_STYLES[i].equals(h.backgroundStyle)) { next = (i + 1) % BG_STYLES.length; break; }
            }
            h.backgroundStyle = BG_STYLES[next];
            saveAndRefresh();
        });
        addBtn(startX + (bw + gap) * 2, baseY, bw, bh, "AutoHide: " + (h.autoHideWhenStopped ? "ON" : "OFF"), () -> {
            h.autoHideWhenStopped = !h.autoHideWhenStopped;
            saveAndRefresh();
        });

        addBtn(startX, baseY + 24, bw, bh, "Scale: " + Math.round(h.scale * 100) + "%", () -> {
            h.scale += 0.2f;
            if (h.scale > 1.65f) h.scale = 0.6f;
            saveAndRefresh();
        });
        addBtn(startX + bw + gap, baseY + 24, bw, bh, "Opacity: " + Math.round(h.opacity * 100) + "%", () -> {
            h.opacity += 0.15f;
            if (h.opacity > 1.01f) h.opacity = 0.25f;
            saveAndRefresh();
        });
        addBtn(startX + (bw + gap) * 2, baseY + 24, bw, bh, "Art:" + onOff(h.showArtwork) + " Artist:" + onOff(h.showArtist), () -> {
            if (h.showArtwork && h.showArtist) h.showArtist = false;
            else if (h.showArtwork) { h.showArtwork = false; h.showArtist = true; }
            else if (h.showArtist) { h.showArtwork = false; h.showArtist = false; }
            else { h.showArtwork = true; h.showArtist = true; }
            saveAndRefresh();
        });

        addBtn(startX, baseY + 48, bw, bh, "Bar:" + onOff(h.showProgressBar) + " Time:" + onOff(h.showTimestamps), () -> {
            if (h.showProgressBar && h.showTimestamps) h.showTimestamps = false;
            else if (h.showProgressBar) { h.showProgressBar = false; h.showTimestamps = false; }
            else { h.showProgressBar = true; h.showTimestamps = true; }
            saveAndRefresh();
        });
        addBtn(startX + bw + gap, baseY + 48, bw, bh, "Ctrl:" + onOff(h.showControls) + " Vol:" + onOff(h.showVolume), () -> {
            if (h.showControls && h.showVolume) h.showVolume = false;
            else if (h.showControls) { h.showControls = false; h.showVolume = false; }
            else { h.showControls = true; h.showVolume = true; }
            saveAndRefresh();
        });
        addBtn(startX + (bw + gap) * 2, baseY + 48, bw, bh, "Done & Save", this::onClose);
    }

    private void addBtn(int x, int y, int w, int h, String label, Runnable onClick) {
        this.addRenderableWidget(Button.builder(Component.literal(label), b -> onClick.run()).bounds(x, y, w, h).build());
    }

    private void saveAndRefresh() {
        config.save();
        this.rebuildWidgets();
    }

    private static String onOff(boolean b) {
        return b ? "ON" : "OFF";
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, this.width, this.height, 0x6606070B);
        Theme.drawCenteredText(graphics, this.font,
            "BilluMusic HUD Editor — Drag the HUD card anywhere (Mouse or Touch)",
            this.width / 2, 12, Theme.TEXT_MAIN);
        if (this.minecraft != null) {
            hudRenderer.renderHud(graphics, this.minecraft, config.hud.x, config.hud.y, config.hud.scale, true);
        }
        super.extractRenderState(graphics, mouseX, mouseY, delta);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (super.mouseClicked(event, doubled)) return true;
        int mx = (int) event.x();
        int my = (int) event.y();
        int w = (int) (hudRenderer.getCardWidth() * config.hud.scale);
        int h = (int) (hudRenderer.getCardHeight() * config.hud.scale);
        if (mx >= config.hud.x && mx <= config.hud.x + w && my >= config.hud.y && my <= config.hud.y + h) {
            dragging = true;
            dragOffX = mx - config.hud.x;
            dragOffY = my - config.hud.y;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (dragging) {
            config.hud.x = Math.max(0, (int) event.x() - dragOffX);
            config.hud.y = Math.max(0, (int) event.y() - dragOffY);
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragging) {
            dragging = false;
            config.save();
            return true;
        }
        return super.mouseReleased(event);
    }
}
