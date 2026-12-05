package com.billu.music.platform;

import com.billu.music.core.library.AudioTagParser;
import com.billu.music.core.model.Track;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Bounded 16-entry LRU GPU album artwork cache for Minecraft 26.2.
 * Decodes PNG and JPEG covers off-thread via LWJGL 3 STBImage (zero AWT, 100% Android safe)
 * and uploads into Blaze3D DynamicTexture on the render thread.
 */
public class ArtworkManager {
    private static final int MAX_CACHED_TEXTURES = 16;
    private static final int ART_SIZE = 128;

    private final Map<String, Identifier> gpuCache = new LinkedHashMap<>(24, 0.75f, true);
    private final Set<String> inFlight = new HashSet<>();
    private final Set<String> failedHashes = new HashSet<>();
    private final ConcurrentLinkedQueue<PendingUpload> pendingUploads = new ConcurrentLinkedQueue<>();

    private final ExecutorService decoderPool = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "BilluMusic-Artwork");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });

    private record PendingUpload(String hash, NativeImage image) {}

    public Identifier getArtwork(final Track track) {
        if (track == null || track.artworkHash == null) return null;
        final String hash = track.artworkHash;

        synchronized (gpuCache) {
            Identifier existing = gpuCache.get(hash);
            if (existing != null) return existing;
            if (failedHashes.contains(hash) || inFlight.contains(hash)) return null;
            inFlight.add(hash);
        }

        final File audioFile = track.toFile();
        decoderPool.submit(() -> {
            try {
                byte[] raw = AudioTagParser.extractArtworkBytes(audioFile);
                if (raw == null || raw.length < 64) {
                    markFailed(hash);
                    return;
                }
                NativeImage scaled = decodeAndScaleStb(raw, ART_SIZE);
                if (scaled == null) {
                    markFailed(hash);
                    return;
                }
                pendingUploads.offer(new PendingUpload(hash, scaled));
            } catch (Throwable ignored) {
                markFailed(hash);
            }
        });
        return null;
    }

    private static NativeImage decodeAndScaleStb(byte[] rawBytes, int targetSize) {
        ByteBuffer encoded = MemoryUtil.memAlloc(rawBytes.length);
        ByteBuffer pixels = null;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            encoded.put(rawBytes).flip();
            IntBuffer wBuf = stack.mallocInt(1);
            IntBuffer hBuf = stack.mallocInt(1);
            IntBuffer compBuf = stack.mallocInt(1);
            pixels = STBImage.stbi_load_from_memory(encoded, wBuf, hBuf, compBuf, 4);
            if (pixels == null) return null;

            int srcW = wBuf.get(0);
            int srcH = hBuf.get(0);
            if (srcW <= 0 || srcH <= 0) return null;

            NativeImage out = new NativeImage(targetSize, targetSize, false);
            for (int y = 0; y < targetSize; y++) {
                int sy = (y * srcH) / targetSize;
                for (int x = 0; x < targetSize; x++) {
                    int sx = (x * srcW) / targetSize;
                    int idx = (sy * srcW + sx) * 4;
                    int r = pixels.get(idx) & 0xFF;
                    int g = pixels.get(idx + 1) & 0xFF;
                    int b = pixels.get(idx + 2) & 0xFF;
                    int a = pixels.get(idx + 3) & 0xFF;
                    int argb = (a << 24) | (r << 16) | (g << 8) | b;
                    out.setPixel(x, y, argb);
                }
            }
            return out;
        } finally {
            if (pixels != null) STBImage.stbi_image_free(pixels);
            MemoryUtil.memFree(encoded);
        }
    }

    public void processPendingUploads(Minecraft mc) {
        if (mc == null || mc.getTextureManager() == null) return;
        PendingUpload item;
        int uploaded = 0;
        while (uploaded < 2 && (item = pendingUploads.poll()) != null) {
            uploaded++;
            try {
                Identifier id = Identifier.fromNamespaceAndPath("billumusic", "art_" + Math.abs(item.hash().hashCode()));
                DynamicTexture tex = new DynamicTexture(id::toString, item.image());
                mc.getTextureManager().register(id, tex);
                synchronized (gpuCache) {
                    gpuCache.put(item.hash(), id);
                    inFlight.remove(item.hash());
                    while (gpuCache.size() > MAX_CACHED_TEXTURES) {
                        Iterator<Map.Entry<String, Identifier>> it = gpuCache.entrySet().iterator();
                        if (it.hasNext()) {
                            Map.Entry<String, Identifier> oldest = it.next();
                            mc.getTextureManager().release(oldest.getValue());
                            it.remove();
                        }
                    }
                }
            } catch (Throwable ignored) {
                try { item.image().close(); } catch (Throwable ignored2) {}
                markFailed(item.hash());
            }
        }
    }

    private void markFailed(String hash) {
        synchronized (gpuCache) {
            inFlight.remove(hash);
            failedHashes.add(hash);
        }
    }

    public void shutdown(Minecraft mc) {
        decoderPool.shutdownNow();
        PendingUpload item;
        while ((item = pendingUploads.poll()) != null) {
            try { item.image().close(); } catch (Throwable ignored) {}
        }
        synchronized (gpuCache) {
            if (mc != null && mc.getTextureManager() != null) {
                for (Identifier id : gpuCache.values()) {
                    try { mc.getTextureManager().release(id); } catch (Throwable ignored) {}
                }
            }
            gpuCache.clear();
            inFlight.clear();
        }
    }
}
