package com.billu.music.fabric;

import com.billu.music.audio.PlaybackController;
import com.billu.music.core.config.BilluMusicConfig;
import com.billu.music.integration.MediaBridgeClient;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/**
 * Registers all 9 configurable keybinds via Fabric 26.2 KeyMappingHelper.
 * Polls with while (consumeClick()) and never triggers while any Screen/Chat is open.
 */
public class KeybindManager {
    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
        Identifier.fromNamespaceAndPath("billumusic", "controls")
    );

    private final KeyMapping keyOpenGui;
    private final KeyMapping keyPlayPause;
    private final KeyMapping keyNext;
    private final KeyMapping keyPrev;
    private final KeyMapping keyVolUp;
    private final KeyMapping keyVolDown;
    private final KeyMapping keyToggleHud;
    private final KeyMapping keyShuffle;
    private final KeyMapping keyRepeat;

    private final BilluMusicClientMod mod;
    private final PlaybackController playback;
    private final BilluMusicConfig config;
    private final MediaBridgeClient bridge;

    public KeybindManager(BilluMusicClientMod mod, PlaybackController playback,
                          BilluMusicConfig config, MediaBridgeClient bridge) {
        this.mod = mod;
        this.playback = playback;
        this.config = config;
        this.bridge = bridge;

        int unbound = InputConstants.UNKNOWN.getValue();
        this.keyOpenGui   = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.billumusic.open_gui", InputConstants.KEY_F8, CATEGORY));
        this.keyPlayPause = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.billumusic.play_pause", InputConstants.KEY_F9, CATEGORY));
        this.keyNext      = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.billumusic.next", InputConstants.KEY_F10, CATEGORY));
        this.keyPrev      = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.billumusic.prev", InputConstants.KEY_F7, CATEGORY));
        this.keyVolUp     = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.billumusic.vol_up", unbound, CATEGORY));
        this.keyVolDown   = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.billumusic.vol_down", unbound, CATEGORY));
        this.keyToggleHud = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.billumusic.toggle_hud", unbound, CATEGORY));
        this.keyShuffle   = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.billumusic.shuffle", unbound, CATEGORY));
        this.keyRepeat    = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.billumusic.repeat", unbound, CATEGORY));
    }

    public void pollKeys(Minecraft mc) {
        if (mc == null || mc.gui.screen() != null) return;

        while (keyOpenGui.consumeClick()) {
            mod.openMusicGui();
        }
        while (keyPlayPause.consumeClick()) {
            if (!playback.isActive() && bridge.isBridgeActive()) bridge.sendControlAsync("playpause");
            else playback.togglePlayPause();
        }
        while (keyNext.consumeClick()) {
            if (!playback.isActive() && bridge.isBridgeActive()) bridge.sendControlAsync("next");
            else playback.next();
        }
        while (keyPrev.consumeClick()) {
            if (!playback.isActive() && bridge.isBridgeActive()) bridge.sendControlAsync("prev");
            else playback.previous();
        }
        while (keyVolUp.consumeClick()) {
            playback.adjustVolume(0.10f);
            BilluMusicClientMod.chat("Volume: " + Math.round(config.audio.volume * 100) + "%");
        }
        while (keyVolDown.consumeClick()) {
            playback.adjustVolume(-0.10f);
            BilluMusicClientMod.chat("Volume: " + Math.round(config.audio.volume * 100) + "%");
        }
        while (keyToggleHud.consumeClick()) {
            config.hud.enabled = !config.hud.enabled;
            config.save();
            BilluMusicClientMod.chat("HUD " + (config.hud.enabled ? "ON" : "OFF"));
        }
        while (keyShuffle.consumeClick()) {
            playback.toggleShuffle();
            BilluMusicClientMod.chat("Shuffle " + (config.audio.shuffle ? "ON" : "OFF"));
        }
        while (keyRepeat.consumeClick()) {
            playback.cycleRepeat();
            String lbl = config.audio.repeatMode == 2 ? "ONE" : (config.audio.repeatMode == 1 ? "ALL" : "OFF");
            BilluMusicClientMod.chat("Repeat: " + lbl);
        }
    }
}
