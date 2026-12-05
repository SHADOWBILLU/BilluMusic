package com.billu.music.forge;

import com.billu.music.audio.Lwjgl2OpenAlBackend;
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
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.client.event.sound.SoundLoadEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.FMLLog;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.opengl.Display;

import java.util.concurrent.atomic.AtomicBoolean;

@Mod(
    modid = BilluMusicMod.MODID,
    name = BilluMusicMod.NAME,
    version = BilluMusicMod.VERSION,
    clientSideOnly = true
)
public class BilluMusicMod {
    public static final String MODID = "billumusic";
    public static final String NAME = "BilluMusic";
    public static final String VERSION = "1.2.6";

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

    @Mod.EventHandler
    public void onPreInit(FMLPreInitializationEvent event) {
        config = BilluMusicConfig.load(event.getSuggestedConfigurationFile().getParentFile());
        library = new LibraryManager(config, Minecraft.getMinecraft().mcDataDir);
        playlists = new PlaylistManager(config);
        artwork = new ArtworkManager();
        bridge = new MediaBridgeClient(config);
        Lwjgl2OpenAlBackend backend = new Lwjgl2OpenAlBackend(config.audio.openAlBuffers);
        playback = new PlaybackController(config, library, playlists, backend);
        hudRenderer = new MusicHudRenderer(playback, config, artwork, bridge);
        keybinds = new KeybindManager(this, playback, config, bridge);
        FMLLog.info("[BilluMusic] Pre-initialized v%s on %s (instance music dir: %s)",
            VERSION, PlatformEnv.getPlatformLabel(), library.getInstanceMusicDir().getAbsolutePath());
    }

    @Mod.EventHandler
    public void onInit(FMLInitializationEvent event) {
        keybinds.registerAll();
        MinecraftForge.EVENT_BUS.register(this);
        MinecraftForge.EVENT_BUS.register(keybinds);
        MinecraftForge.EVENT_BUS.register(hudRenderer);
        ClientCommandHandler.instance.registerCommand(new MusicCommand(this, playback, library, config, bridge));

        logTracker = new LogCloseTracker(
            Minecraft.getMinecraft().mcDataDir,
            config.getConfigDir(),
            new LogCloseTracker.Callback() {
                @Override
                public void onLogCloseDetected(String matchedLine) {
                    shutdownAllNow();
                }

                @Override
                public void onLogMinimizeDetected(String matchedLine) {
                    if (playback != null) playback.onLogMinimizeSignal(matchedLine);
                }

                @Override
                public void onForwardLog(String message) {
                    FMLLog.info("%s", message);
                }
            }
        );
        playback.attachLogTracker(logTracker);
        logTracker.start();
        playback.startWatchdog(Thread.currentThread());
        library.rescanAsync();
        FMLLog.info("[BilluMusic] v%s initialized successfully (instant-stop OpenAL + Watchdog + /bmusic).", VERSION);

        Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
            @Override
            public void run() {
                shutdownAllNow();
            }
        }, "BilluMusic-Shutdown"));
    }

    public void shutdownAllNow() {
        if (!shutdownDone.compareAndSet(false, true)) return;
        if (playback != null) playback.hardShutdown();
        if (logTracker != null) logTracker.shutdown();
        if (bridge != null) bridge.shutdown();
        if (artwork != null) artwork.shutdown(Minecraft.getMinecraft());
    }

    public void scheduleOpenGui() { openGuiNextTick = true; }
    public void scheduleOpenHudEditor() { openEditorNextTick = true; }

    public void openMusicGui() {
        Minecraft.getMinecraft().displayGuiScreen(
            new MusicGuiScreen(playback, library, playlists, config, artwork, hudRenderer, bridge));
    }

    @SubscribeEvent
    public void onSoundLoad(SoundLoadEvent event) {
        if (playback != null) {
            playback.onSoundSystemReloaded();
        }
    }

    /**
     * Stops music in 0ms the instant the player clicks Quit Game on the title screen
     * instead of waiting seconds for Forge/mods to finish shutting down.
     */
    @SubscribeEvent
    public void onGuiButton(GuiScreenEvent.ActionPerformedEvent.Pre event) {
        if (event.gui instanceof GuiMainMenu && event.button != null && event.button.id == 4) {
            shutdownAllNow();
        }
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.END && playback != null) {
            playback.onRenderHeartbeat();
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        try {
            if (Display.isCreated()) {
                if (Display.isCloseRequested()) {
                    if (logTracker != null) logTracker.record("Display.isCloseRequested()=true");
                    shutdownAllNow();
                    return;
                }
                playback.onWindowState(Display.isActive(), Display.isVisible());
            }
        } catch (Throwable ignored) {}

        Minecraft mc = Minecraft.getMinecraft();
        if (openGuiNextTick) {
            openGuiNextTick = false;
            openMusicGui();
        } else if (openEditorNextTick) {
            openEditorNextTick = false;
            mc.displayGuiScreen(new HudEditorScreen(hudRenderer, config, null));
        }
        playback.onClientTick(mc);
    }

    public static void chat(String msg) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.thePlayer != null) {
            mc.thePlayer.addChatMessage(new ChatComponentText(
                EnumChatFormatting.DARK_PURPLE + "[BilluMusic] " + EnumChatFormatting.WHITE + msg
            ));
        }
    }
}
