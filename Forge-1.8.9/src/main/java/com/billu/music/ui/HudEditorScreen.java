package com.billu.music.ui;

import com.billu.music.core.config.BilluMusicConfig;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

import java.io.IOException;

/**
 * Interactive mouse & touchscreen HUD customization screen.
 */
public class HudEditorScreen extends GuiScreen {
    private static final String[] BG_STYLES = new String[]{"FROSTED", "SOLID", "MINIMAL", "NONE"};

    private final MusicHudRenderer hudRenderer;
    private final BilluMusicConfig config;
    private final GuiScreen parent;

    private boolean dragging = false;
    private int dragOffX = 0;
    private int dragOffY = 0;

    public HudEditorScreen(MusicHudRenderer hudRenderer, BilluMusicConfig config, GuiScreen parent) {
        this.hudRenderer = hudRenderer;
        this.config = config;
        this.parent = parent;
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void initGui() {
        this.buttonList.clear();
        int bw = 112;
        int bh = 20;
        int gap = 6;
        int totalW = bw * 3 + gap * 2;
        int startX = (this.width - totalW) / 2;
        int baseY = this.height - 96;

        BilluMusicConfig.HudConfig h = config.hud;
        this.buttonList.add(new GuiButton(1, startX, baseY, bw, bh, "Mode: " + (h.compactMode ? "Compact" : "Expanded")));
        this.buttonList.add(new GuiButton(2, startX + bw + gap, baseY, bw, bh, "BG: " + h.backgroundStyle));
        this.buttonList.add(new GuiButton(3, startX + (bw + gap) * 2, baseY, bw, bh, "AutoHide: " + (h.autoHideWhenStopped ? "ON" : "OFF")));

        this.buttonList.add(new GuiButton(4, startX, baseY + 24, bw, bh, "Scale: " + Math.round(h.scale * 100) + "%"));
        this.buttonList.add(new GuiButton(5, startX + bw + gap, baseY + 24, bw, bh, "Opacity: " + Math.round(h.opacity * 100) + "%"));
        this.buttonList.add(new GuiButton(6, startX + (bw + gap) * 2, baseY + 24, bw, bh, "Art: " + onOff(h.showArtwork) + " | Artst: " + onOff(h.showArtist)));

        this.buttonList.add(new GuiButton(7, startX, baseY + 48, bw, bh, "Bar: " + onOff(h.showProgressBar) + " | Time: " + onOff(h.showTimestamps)));
        this.buttonList.add(new GuiButton(8, startX + bw + gap, baseY + 48, bw, bh, "Ctrl: " + onOff(h.showControls) + " | Vol: " + onOff(h.showVolume)));
        this.buttonList.add(new GuiButton(9, startX + (bw + gap) * 2, baseY + 48, bw, bh, "Done & Save"));
    }

    private String onOff(boolean b) {
        return b ? "ON" : "OFF";
    }

    @Override
    protected void actionPerformed(GuiButton btn) {
        BilluMusicConfig.HudConfig h = config.hud;
        switch (btn.id) {
            case 1:
                h.compactMode = !h.compactMode;
                break;
            case 2:
                int next = 0;
                for (int i = 0; i < BG_STYLES.length; i++) {
                    if (BG_STYLES[i].equals(h.backgroundStyle)) {
                        next = (i + 1) % BG_STYLES.length;
                        break;
                    }
                }
                h.backgroundStyle = BG_STYLES[next];
                break;
            case 3:
                h.autoHideWhenStopped = !h.autoHideWhenStopped;
                break;
            case 4:
                h.scale += 0.2f;
                if (h.scale > 1.65f) h.scale = 0.6f;
                break;
            case 5:
                h.opacity += 0.15f;
                if (h.opacity > 1.01f) h.opacity = 0.25f;
                break;
            case 6:
                if (h.showArtwork && h.showArtist) h.showArtist = false;
                else if (h.showArtwork) { h.showArtwork = false; h.showArtist = true; }
                else if (h.showArtist) { h.showArtwork = false; h.showArtist = false; }
                else { h.showArtwork = true; h.showArtist = true; }
                break;
            case 7:
                if (h.showProgressBar && h.showTimestamps) h.showTimestamps = false;
                else if (h.showProgressBar) { h.showProgressBar = false; h.showTimestamps = false; }
                else { h.showProgressBar = true; h.showTimestamps = true; }
                break;
            case 8:
                if (h.showControls && h.showVolume) h.showVolume = false;
                else if (h.showControls) { h.showControls = false; h.showVolume = false; }
                else { h.showControls = true; h.showVolume = true; }
                break;
            case 9:
                config.save();
                this.mc.displayGuiScreen(parent);
                return;
        }
        config.save();
        initGui();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        Gui.drawRect(0, 0, this.width, this.height, 0x6606070B);
        drawCenteredString(this.fontRendererObj, "BilluMusic HUD Editor — Drag the HUD card anywhere (Mouse or Touch)", this.width / 2, 12, Theme.TEXT_MAIN);
        hudRenderer.renderHud(this.mc, config.hud.x, config.hud.y, config.hud.scale, true);
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        super.mouseClicked(mouseX, mouseY, mouseButton);
        int w = (int) (hudRenderer.getCardWidth() * config.hud.scale);
        int h = (int) (hudRenderer.getCardHeight() * config.hud.scale);
        if (mouseX >= config.hud.x && mouseX <= config.hud.x + w
            && mouseY >= config.hud.y && mouseY <= config.hud.y + h) {
            dragging = true;
            dragOffX = mouseX - config.hud.x;
            dragOffY = mouseY - config.hud.y;
        }
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        super.mouseClickMove(mouseX, mouseY, clickedMouseButton, timeSinceLastClick);
        if (dragging) {
            config.hud.x = Math.max(0, mouseX - dragOffX);
            config.hud.y = Math.max(0, mouseY - dragOffY);
        }
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        super.mouseReleased(mouseX, mouseY, state);
        if (dragging) {
            dragging = false;
            config.save();
        }
    }
}
