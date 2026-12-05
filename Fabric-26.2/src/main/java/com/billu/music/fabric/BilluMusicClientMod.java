package com.billu.music.fabric;

import com.billu.music.audio.Lwjgl3OpenAlBackend;
import com.billu.music.audio.PlaybackController;
import com.billu.music.core.config.BilluMusicConfig;
import com.billu.music.core.library.LibraryManager;
import com.billu.music.core.playlist.PlaylistManager;
import com.billu.music.integration.MediaBridgeClient;
import com.billu.music.platform.ArtworkManager;
import com.billu.music.platform.LogCloseTracker;
import com.billu.music.platform.PlatformEnv;
import com.billu.music.ui.HudEditorScreen;
import com.billu.music.ui.MusicGuiScreen;
import com.billu.music.ui.MusicHudRenderer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

public class BilluMusicClientMod implements ClientModInitializer {
    public static final String MODID = "billumusic";
    public static final String VERSION = "1.2.6";
    private static final Logger LOG = LoggerFactory.getLogger("BilluMusic");

    private BilluMusicConfig config;
    private LibraryManager library;
    private PlaylistManager playlists;
    private PlaybackController playback;
    private ArtworkManager artwork;
    private MediaBridgeClient bridge;
    private MusicHudRenderer hudRenderer;
    private KeybindManager keybinds;
    private LogCloseTracker logTracker;

    private final AtomicBoolean shutdownDone = new AtomicBoolean(false);
    private boolean openGuiNextTick = false;
    private boolean openEditorNextTick = false;

    private Method cachedWindowActiveMethod = null;
    private boolean windowActiveChecked = false;

    @Override
    public void onInitializeClient() {
        config = BilluMusicConfig.load(FabricLoader.getInstance().getConfigDir().toFile());
        library = new LibraryManager(config, FabricLoader.getInstance().getGameDir().toFile());
        playlists = new PlaylistManager(config);
        artwork = new ArtworkManager();
        bridge = new MediaBridgeClient(config);

        Lwjgl3OpenAlBackend backend = new Lwjgl3OpenAlBackend(config.audio.openAlBuffers);
        playback = new PlaybackController(config, library, playlists, backend);
        hudRenderer = new MusicHudRenderer(playback, config, artwork, bridge);
        keybinds = new KeybindManager(this, playback, config, bridge);

        logTracker = new LogCloseTracker(
            FabricLoader.getInstance().getGameDir().toFile(),
            config.getConfigDir(),
            new LogCloseTracker.Callback() {
                @Override
                public void onLogCloseDetected(String matchedLine) {
                    shutdownAllNow(null);
                }

                @Override
                public void onLogMinimizeDetected(String matchedLine) {
                    if (playback != null) playback.onLogMinimizeSignal(matchedLine);
                }

                @Override
                public void onForwardLog(String message) {
                    LOG.info("{}", message);
                }
            }
        );
        playback.attachLogTracker(logTracker);
        logTracker.start();

        HudElementRegistry.attachElementBefore(
            VanillaHudElements.CHAT,
            Identifier.fromNamespaceAndPath(MODID, "music_hud"),
            hudRenderer::extract
        );

        MusicCommand.register(this, playback, library, config, bridge);

        playback.startWatchdog(Thread.currentThread());

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            pollWindowLifecycle(mc);
            if (shutdownDone.get()) return;

            if (openGuiNextTick) {
                openGuiNextTick = false;
                openMusicGui();
            } else if (openEditorNextTick) {
                openEditorNextTick = false;
                mc.gui.setScreen(new HudEditorScreen(hudRenderer, config, null));
            }
            keybinds.pollKeys(mc);
            playback.onClientTick(mc);
        });

        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> {
            if (logTracker != null) logTracker.record("Fabric CLIENT_STOPPING event fired");
            shutdownAllNow(mc);
        });
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (logTracker != null) logTracker.record("JVM ShutdownHook fired");
            shutdownAllNow(null);
        }, "BilluMusic-Shutdown"));

        library.rescanAsync();
        LOG.info("[BilluMusic] Fabric 26.2 v{} initialized on {} (LogTracker + MinimizeStop + OpenAL).",
            VERSION, PlatformEnv.getPlatformLabel());
    }

    private void pollWindowLifecycle(Minecraft mc) {
        try {
            long win = GLFW.glfwGetCurrentContext();
            boolean hasCtx = (win != 0L);
            boolean focused = true;
            boolean iconified = false;
            boolean visible = true;

            if (hasCtx) {
                if (GLFW.glfwWindowShouldClose(win)) {
                    if (logTracker != null) logTracker.record("GLFW windowShouldClose=true");
                    shutdownAllNow(mc);
                    return;
                }
                focused = (GLFW.glfwGetWindowAttrib(win, GLFW.GLFW_FOCUSED) == GLFW.GLFW_TRUE);
                iconified = (GLFW.glfwGetWindowAttrib(win, GLFW.GLFW_ICONIFIED) == GLFW.GLFW_TRUE);
                visible = (GLFW.glfwGetWindowAttrib(win, GLFW.GLFW_VISIBLE) == GLFW.GLFW_TRUE);
            }

            boolean mcActive = queryMinecraftWindowActive(mc);
            playback.onWindowState(focused && mcActive, iconified, visible, hasCtx);
        } catch (Throwable ignored) {
        }
    }

    private boolean queryMinecraftWindowActive(Minecraft mc) {
        if (mc == null) return true;
        if (!windowActiveChecked) {
            windowActiveChecked = true;
            try {
                cachedWindowActiveMethod = mc.getClass().getMethod("isWindowActive");
            } catch (Throwable ignored) {
                cachedWindowActiveMethod = null;
            }
        }
        if (cachedWindowActiveMethod != null) {
            try {
                Object res = cachedWindowActiveMethod.invoke(mc);
                if (res instanceof Boolean b) return b;
            } catch (Throwable ignored) {
            }
        }
        return true;
    }

    private void shutdownAllNow(Minecraft mc) {
        if (!shutdownDone.compareAndSet(false, true)) return;
        if (playback != null) playback.hardShutdown();
        if (logTracker != null) logTracker.shutdown();
        if (bridge != null) bridge.shutdown();
        if (artwork != null) artwork.shutdown(mc);
    }

    public void scheduleOpenGui() { openGuiNextTick = true; }
    public void scheduleOpenHudEditor() { openEditorNextTick = true; }

    public void openMusicGui() {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.setScreen(new MusicGuiScreen(playback, library, playlists, config, artwork, hudRenderer, bridge));
    }

    public static void chat(String msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.player != null) {
            mc.execute(() -> {
                if (mc.player != null) {
                    mc.player.sendSystemMessage(
                        Component.literal("[BilluMusic] ").withStyle(ChatFormatting.DARK_PURPLE)
                            .append(Component.literal(msg).withStyle(ChatFormatting.WHITE))
                    );
                }
            });
        }
    }
}
