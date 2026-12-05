package com.billu.music.fabric;

import com.billu.music.audio.PlaybackController;
import com.billu.music.core.config.BilluMusicConfig;
import com.billu.music.core.library.LibraryManager;
import com.billu.music.integration.MediaBridgeClient;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;

public class MusicCommand {
    public static void register(BilluMusicClientMod mod, PlaybackController playback,
                                LibraryManager library, BilluMusicConfig config, MediaBridgeClient bridge) {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> {
            dispatcher.register(buildRoot("bmusic", mod, playback, library, config, bridge));
            dispatcher.register(buildRoot("bm", mod, playback, library, config, bridge));
        });
    }

    private static LiteralArgumentBuilder<FabricClientCommandSource> buildRoot(
            String name, BilluMusicClientMod mod, PlaybackController playback,
            LibraryManager library, BilluMusicConfig config, MediaBridgeClient bridge) {
        return ClientCommands.literal(name)
            .executes(ctx -> { mod.scheduleOpenGui(); return 1; })
            .then(ClientCommands.literal("gui").executes(ctx -> { mod.scheduleOpenGui(); return 1; }))
            .then(ClientCommands.literal("editor").executes(ctx -> { mod.scheduleOpenHudEditor(); return 1; }))
            .then(ClientCommands.literal("hud").executes(ctx -> {
                config.hud.enabled = !config.hud.enabled;
                config.save();
                BilluMusicClientMod.chat("HUD " + (config.hud.enabled ? "ON" : "OFF"));
                return 1;
            }))
            .then(ClientCommands.literal("play").executes(ctx -> { playback.togglePlayPause(); return 1; }))
            .then(ClientCommands.literal("pause").executes(ctx -> { playback.togglePlayPause(); return 1; }))
            .then(ClientCommands.literal("next").executes(ctx -> { playback.next(); return 1; }))
            .then(ClientCommands.literal("prev").executes(ctx -> { playback.previous(); return 1; }))
            .then(ClientCommands.literal("stop").executes(ctx -> {
                playback.stop();
                BilluMusicClientMod.chat("Playback stopped.");
                return 1;
            }))
            .then(ClientCommands.literal("log").executes(ctx -> {
                var lt = playback.getLogTracker();
                if (lt == null) {
                    BilluMusicClientMod.chat("Log tracker not initialized.");
                } else {
                    var lines = lt.getRecentEvents(8);
                    BilluMusicClientMod.chat("--- Last " + lines.size() + " Tracker Events ---");
                    for (String ln : lines) BilluMusicClientMod.chat(ln);
                }
                return 1;
            }))
            .then(ClientCommands.literal("minstop").executes(ctx -> {
                config.audio.stopOnMinimize = !config.audio.stopOnMinimize;
                config.save();
                BilluMusicClientMod.chat("Stop on Minimize: " + (config.audio.stopOnMinimize ? "ON" : "OFF"));
                return 1;
            }))
            .then(ClientCommands.literal("lagpause").executes(ctx -> {
                config.audio.pauseOnLagSpikes = !config.audio.pauseOnLagSpikes;
                config.save();
                BilluMusicClientMod.chat("Pause on Lag Spikes (300ms): " + (config.audio.pauseOnLagSpikes ? "ON" : "OFF (2.5s safe delay)"));
                return 1;
            }))
            .then(ClientCommands.literal("autostop").executes(ctx -> {
                config.audio.autoStopOnBackground = !config.audio.autoStopOnBackground;
                config.save();
                BilluMusicClientMod.chat("Background Close Checker: " + (config.audio.autoStopOnBackground ? "ON" : "OFF"));
                return 1;
            }))
            .then(ClientCommands.literal("test").executes(ctx -> {
                BilluMusicClientMod.chat(playback.runAudioSelfTest());
                return 1;
            }))
            .then(ClientCommands.literal("shuffle").executes(ctx -> {
                playback.toggleShuffle();
                BilluMusicClientMod.chat("Shuffle " + (config.audio.shuffle ? "ON" : "OFF"));
                return 1;
            }))
            .then(ClientCommands.literal("repeat").executes(ctx -> {
                playback.cycleRepeat();
                BilluMusicClientMod.chat("Repeat mode updated.");
                return 1;
            }))
            .then(ClientCommands.literal("rescan").executes(ctx -> {
                library.rescanAsync();
                BilluMusicClientMod.chat("Rescanning music library...");
                return 1;
            }))
            .then(ClientCommands.literal("vol")
                .then(ClientCommands.argument("percent", IntegerArgumentType.integer(0, 100))
                    .executes(ctx -> {
                        int pct = IntegerArgumentType.getInteger(ctx, "percent");
                        playback.setVolume(pct / 100.0f);
                        BilluMusicClientMod.chat("Volume set to " + Math.round(config.audio.volume * 100) + "%");
                        return 1;
                    })))
            .then(ClientCommands.literal("dir")
                .then(ClientCommands.argument("path", StringArgumentType.greedyString())
                    .executes(ctx -> {
                        String path = StringArgumentType.getString(ctx, "path");
                        library.addFolder(path);
                        BilluMusicClientMod.chat("Added music folder: " + path);
                        return 1;
                    })))
            .then(ClientCommands.literal("file")
                .then(ClientCommands.argument("path", StringArgumentType.greedyString())
                    .executes(ctx -> {
                        String path = StringArgumentType.getString(ctx, "path");
                        if (library.addIndividualFile(path)) BilluMusicClientMod.chat("Added song: " + path);
                        else BilluMusicClientMod.chat("Unsupported or missing file: " + path);
                        return 1;
                    })))
            .then(ClientCommands.literal("bridge")
                .then(ClientCommands.literal("on").executes(ctx -> {
                    config.integration.mediaBridgeEnabled = true;
                    config.save();
                    bridge.syncEnabledState();
                    BilluMusicClientMod.chat("External Media Bridge ON");
                    return 1;
                }))
                .then(ClientCommands.literal("off").executes(ctx -> {
                    config.integration.mediaBridgeEnabled = false;
                    config.save();
                    bridge.syncEnabledState();
                    BilluMusicClientMod.chat("External Media Bridge OFF");
                    return 1;
                })));
    }
}
