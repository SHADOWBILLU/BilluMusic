package com.billu.music.forge;

import com.billu.music.audio.PlaybackController;
import com.billu.music.core.config.BilluMusicConfig;
import com.billu.music.integration.MediaBridgeClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import org.lwjgl.input.Keyboard;

/**
 * Registers all 9 configurable BilluMusic keybinds and guards strictly against
 * triggering while chat or any GUI text input is open.
 */
public class KeybindManager {
    private static final String CAT = "BilluMusic";

    public final KeyBinding keyPlayPause = new KeyBinding("Play / Pause", Keyboard.KEY_F9, CAT);
    public final KeyBinding keyNext      = new KeyBinding("Next Song", Keyboard.KEY_F10, CAT);
    public final KeyBinding keyPrev      = new KeyBinding("Previous Song", Keyboard.KEY_F7, CAT);
    public final KeyBinding keyVolUp     = new KeyBinding("Volume Up", Keyboard.KEY_NONE, CAT);
    public final KeyBinding keyVolDown   = new KeyBinding("Volume Down", Keyboard.KEY_NONE, CAT);
    public final KeyBinding keyToggleHud = new KeyBinding("Toggle Music HUD", Keyboard.KEY_NONE, CAT);
    public final KeyBinding keyOpenGui   = new KeyBinding("Open BilluMusic GUI", Keyboard.KEY_F8, CAT);
    public final KeyBinding keyShuffle   = new KeyBinding("Toggle Shuffle", Keyboard.KEY_NONE, CAT);
    public final KeyBinding keyRepeat    = new KeyBinding("Cycle Repeat Mode", Keyboard.KEY_NONE, CAT);

    private final BilluMusicMod mod;
    private final PlaybackController playback;
    private final BilluMusicConfig config;
    private final MediaBridgeClient bridge;

    public KeybindManager(BilluMusicMod mod, PlaybackController playback,
                          BilluMusicConfig config, MediaBridgeClient bridge) {
        this.mod = mod;
        this.playback = playback;
        this.config = config;
        this.bridge = bridge;
    }

    public void registerAll() {
        ClientRegistry.registerKeyBinding(keyOpenGui);
        ClientRegistry.registerKeyBinding(keyPlayPause);
        ClientRegistry.registerKeyBinding(keyNext);
        ClientRegistry.registerKeyBinding(keyPrev);
        ClientRegistry.registerKeyBinding(keyVolUp);
        ClientRegistry.registerKeyBinding(keyVolDown);
        ClientRegistry.registerKeyBinding(keyToggleHud);
        ClientRegistry.registerKeyBinding(keyShuffle);
        ClientRegistry.registerKeyBinding(keyRepeat);
    }

    @SubscribeEvent
    public void onKeyInput(InputEvent.KeyInputEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        // Never fire music keybinds while typing in chat, signs, or any screen
        if (mc.currentScreen != null) return;

        if (keyOpenGui.isPressed()) {
            mod.openMusicGui();
        } else if (keyPlayPause.isPressed()) {
            if (!playback.isActive() && bridge.isBridgeActive()) bridge.sendControlAsync("playpause");
            else playback.togglePlayPause();
        } else if (keyNext.isPressed()) {
            if (!playback.isActive() && bridge.isBridgeActive()) bridge.sendControlAsync("next");
            else playback.next();
        } else if (keyPrev.isPressed()) {
            if (!playback.isActive() && bridge.isBridgeActive()) bridge.sendControlAsync("prev");
            else playback.previous();
        } else if (keyVolUp.isPressed()) {
            playback.adjustVolume(0.10f);
            BilluMusicMod.chat("Volume: " + Math.round(config.audio.volume * 100) + "%");
        } else if (keyVolDown.isPressed()) {
            playback.adjustVolume(-0.10f);
            BilluMusicMod.chat("Volume: " + Math.round(config.audio.volume * 100) + "%");
        } else if (keyToggleHud.isPressed()) {
            config.hud.enabled = !config.hud.enabled;
            config.save();
            BilluMusicMod.chat("HUD " + (config.hud.enabled ? EnumChatFormatting.GREEN + "ON" : EnumChatFormatting.RED + "OFF"));
        } else if (keyShuffle.isPressed()) {
            playback.toggleShuffle();
            BilluMusicMod.chat("Shuffle " + (config.audio.shuffle ? EnumChatFormatting.GREEN + "ON" : EnumChatFormatting.RED + "OFF"));
        } else if (keyRepeat.isPressed()) {
            playback.cycleRepeat();
            String lbl = config.audio.repeatMode == 2 ? "ONE" : (config.audio.repeatMode == 1 ? "ALL" : "OFF");
            BilluMusicMod.chat("Repeat: " + EnumChatFormatting.LIGHT_PURPLE + lbl);
        }
    }
}
