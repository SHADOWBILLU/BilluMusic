package com.billu.music.forge;

import com.billu.music.audio.PlaybackController;
import com.billu.music.core.config.BilluMusicConfig;
import com.billu.music.core.library.LibraryManager;
import com.billu.music.integration.MediaBridgeClient;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.EnumChatFormatting;

import java.util.Collections;
import java.util.List;

public class MusicCommand extends CommandBase {
    private final BilluMusicMod mod;
    private final PlaybackController playback;
    private final LibraryManager library;
    private final BilluMusicConfig config;
    private final MediaBridgeClient bridge;

    public MusicCommand(BilluMusicMod mod, PlaybackController playback, LibraryManager library,
                        BilluMusicConfig config, MediaBridgeClient bridge) {
        this.mod = mod;
        this.playback = playback;
        this.library = library;
        this.config = config;
        this.bridge = bridge;
    }

    @Override
    public String getCommandName() { return "bmusic"; }

    @Override
    public List<String> getCommandAliases() { return Collections.singletonList("bm"); }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/bmusic [gui|editor|hud|play|next|prev|stop|vol <0-100>|test|shuffle|repeat|rescan|dir <path>|file <path>|bridge on|off]";
    }

    @Override
    public int getRequiredPermissionLevel() { return 0; }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) { return true; }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (args.length == 0 || "gui".equalsIgnoreCase(args[0])) {
            mod.scheduleOpenGui();
            return;
        }
        String sub = args[0].toLowerCase();
        if ("editor".equals(sub)) {
            mod.scheduleOpenHudEditor();
        } else if ("hud".equals(sub)) {
            config.hud.enabled = !config.hud.enabled;
            config.save();
            BilluMusicMod.chat("HUD " + (config.hud.enabled ? EnumChatFormatting.GREEN + "ON" : EnumChatFormatting.RED + "OFF"));
        } else if ("play".equals(sub) || "pause".equals(sub)) {
            playback.togglePlayPause();
        } else if ("next".equals(sub)) {
            playback.next();
        } else if ("prev".equals(sub)) {
            playback.previous();
        } else if ("log".equals(sub)) {
            com.billu.music.platform.LogCloseTracker lt = playback.getLogTracker();
            if (lt == null) {
                BilluMusicMod.chat("Log tracker not initialized.");
            } else {
                java.util.List<String> lines = lt.getRecentEvents(8);
                BilluMusicMod.chat("--- Last " + lines.size() + " Tracker Events ---");
                for (String ln : lines) BilluMusicMod.chat(ln);
            }
        } else if ("minstop".equals(sub)) {
            config.audio.stopOnMinimize = !config.audio.stopOnMinimize;
            config.save();
            BilluMusicMod.chat("Stop on Minimize: " + (config.audio.stopOnMinimize ? "ON" : "OFF"));
        } else if ("lagpause".equals(sub)) {
            config.audio.pauseOnLagSpikes = !config.audio.pauseOnLagSpikes;
            config.save();
            BilluMusicMod.chat("Pause on Lag Spikes (300ms): " + (config.audio.pauseOnLagSpikes ? "ON" : "OFF (2.5s safe delay)"));
        } else if ("autostop".equals(sub)) {
            config.audio.autoStopOnBackground = !config.audio.autoStopOnBackground;
            config.save();
            BilluMusicMod.chat("Background Close Checker: " + (config.audio.autoStopOnBackground ? "ON" : "OFF"));
        } else if ("test".equals(sub)) {
            BilluMusicMod.chat(playback.runAudioSelfTest());
        } else if ("stop".equals(sub)) {
            playback.stop();
            BilluMusicMod.chat("Playback stopped.");
        } else if ("shuffle".equals(sub)) {
            playback.toggleShuffle();
            BilluMusicMod.chat("Shuffle " + (config.audio.shuffle ? "ON" : "OFF"));
        } else if ("repeat".equals(sub)) {
            playback.cycleRepeat();
            BilluMusicMod.chat("Repeat mode updated.");
        } else if ("rescan".equals(sub)) {
            library.rescanAsync();
            BilluMusicMod.chat("Rescanning music library...");
        } else if ("vol".equals(sub) && args.length >= 2) {
            try {
                playback.setVolume(Integer.parseInt(args[1]) / 100.0f);
                BilluMusicMod.chat("Volume set to " + Math.round(config.audio.volume * 100) + "%");
            } catch (NumberFormatException e) {
                BilluMusicMod.chat("Usage: /bmusic vol <0-100>");
            }
        } else if ("dir".equals(sub) && args.length >= 2) {
            String path = joinArgs(args, 1);
            library.addFolder(path);
            BilluMusicMod.chat("Added music folder: " + path);
        } else if ("file".equals(sub) && args.length >= 2) {
            String path = joinArgs(args, 1);
            if (library.addIndividualFile(path)) BilluMusicMod.chat("Added song: " + path);
            else BilluMusicMod.chat("Unsupported or missing file: " + path);
        } else if ("bridge".equals(sub) && args.length >= 2) {
            config.integration.mediaBridgeEnabled = "on".equalsIgnoreCase(args[1]);
            config.save();
            bridge.syncEnabledState();
            BilluMusicMod.chat("External Media Bridge " + (config.integration.mediaBridgeEnabled ? "ON" : "OFF"));
        } else {
            BilluMusicMod.chat(getCommandUsage(sender));
        }
    }

    private static String joinArgs(String[] args, int from) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < args.length; i++) {
            if (i > from) sb.append(' ');
            sb.append(args[i]);
        }
        return sb.toString().trim();
    }
}
