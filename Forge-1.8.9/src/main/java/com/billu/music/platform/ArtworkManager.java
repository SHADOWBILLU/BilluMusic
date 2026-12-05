package com.billu.music.platform;

import com.billu.music.core.library.AudioTagParser;
import com.billu.music.core.model.Track;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import javax.imageio.ImageIO;

/**
 * Bounded 16-entry LRU GPU texture cache for embedded/folder album artwork.
 * Decodes & scales images strictly off-thread and uploads DynamicTexture on the render thread.
 * Safely guards against terminated executors so rendering never throws RejectedExecutionException.
 */
public class ArtworkManager {
    private static final int MAX_CACHED_TEXTURES = 16;
    private static final int ART_SIZE = 128;

    private final Map<String, ResourceLocation> gpuCache = new LinkedHashMap<String, ResourceLocation>(24, 0.75f, true);
    private final Set<String> inFlight = new HashSet<String>();
    private final Set<String> failedHashes = new HashSet<String>();
    private final ConcurrentLinkedQueue<PendingUpload> pendingUploads = new ConcurrentLinkedQueue<PendingUpload>();

    private final Object poolLock = new Object();
    private volatile boolean shuttingDown = false;
    private volatile ExecutorService decoderPool = newDecoderPool();

    private static ExecutorService newDecoderPool() {
        return Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "BilluMusic-Artwork");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY + 1);
                return t;
            }
        });
    }

    private ExecutorService getOrRecreatePool() {
        if (shuttingDown) return null;
        ExecutorService pool = decoderPool;
        if (pool == null || pool.isShutdown() || pool.isTerminated()) {
            synchronized (poolLock) {
                if (shuttingDown) return null;
                pool = decoderPool;
                if (pool == null || pool.isShutdown() || pool.isTerminated()) {
                    pool = newDecoderPool();
                    decoderPool = pool;
                }
            }
        }
        return pool;
    }

    public boolean isShuttingDown() {
        return shuttingDown;
    }

    private static class PendingUpload {
        final String hash;
        final BufferedImage image;

        PendingUpload(String hash, BufferedImage image) {
            this.hash = hash;
            this.image = image;
        }
    }

    public ResourceLocation getArtwork(final Track track) {
        if (shuttingDown || track == null || track.artworkHash == null) return null;
        final String hash = track.artworkHash;

        synchronized (gpuCache) {
            ResourceLocation existing = gpuCache.get(hash);
            if (existing != null) return existing;
            if (failedHashes.contains(hash) || inFlight.contains(hash)) return null;
            inFlight.add(hash);
        }

        ExecutorService pool = getOrRecreatePool();
        if (pool == null) {
            clearInFlight(hash);
            return null;
        }

        final File audioFile = track.toFile();
        try {
            pool.submit(new Runnable() {
                @Override
                public void run() {
                    if (shuttingDown) {
                        clearInFlight(hash);
                        return;
                    }
                    try {
                        byte[] raw = AudioTagParser.extractArtworkBytes(audioFile);
                        if (raw == null || raw.length < 64) {
                            markFailed(hash);
                            return;
                        }
                        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(raw));
                        if (decoded == null) {
                            markFailed(hash);
                            return;
                        }
                        BufferedImage scaled = scaleSquare(decoded, ART_SIZE);
                        if (shuttingDown) {
                            clearInFlight(hash);
                            return;
                        }
                        pendingUploads.offer(new PendingUpload(hash, scaled));
                    } catch (Throwable ignored) {
                        markFailed(hash);
                    }
                }
            });
        } catch (RejectedExecutionException ignored) {
            clearInFlight(hash);
        } catch (Throwable ignored) {
            clearInFlight(hash);
        }
        return null;
    }

    /**
     * Must be called on the Minecraft render thread to upload decoded album art to GPU.
     */
    public void processPendingUploads(Minecraft mc) {
        if (shuttingDown || mc == null || mc.getTextureManager() == null) return;
        PendingUpload item;
        int uploadedThisFrame = 0;
        while (!shuttingDown && uploadedThisFrame < 2 && (item = pendingUploads.poll()) != null) {
            uploadedThisFrame++;
            try {
                DynamicTexture dyn = new DynamicTexture(item.image);
                ResourceLocation loc = mc.getTextureManager().getDynamicTextureLocation(
                    "billumusic_art_" + Math.abs(item.hash.hashCode()), dyn);
                synchronized (gpuCache) {
                    gpuCache.put(item.hash, loc);
                    inFlight.remove(item.hash);
                    while (gpuCache.size() > MAX_CACHED_TEXTURES) {
                        Iterator<Map.Entry<String, ResourceLocation>> it = gpuCache.entrySet().iterator();
                        if (it.hasNext()) {
                            Map.Entry<String, ResourceLocation> oldest = it.next();
                            mc.getTextureManager().deleteTexture(oldest.getValue());
                            it.remove();
                        }
                    }
                }
            } catch (Throwable ignored) {
                markFailed(item.hash);
            }
        }
    }

    private void clearInFlight(String hash) {
        synchronized (gpuCache) {
            inFlight.remove(hash);
        }
    }

    private void markFailed(String hash) {
        synchronized (gpuCache) {
            inFlight.remove(hash);
            failedHashes.add(hash);
        }
    }

    private static BufferedImage scaleSquare(BufferedImage src, int size) {
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(src, 0, 0, size, size, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    public void shutdown(Minecraft mc) {
        shuttingDown = true;
        synchronized (poolLock) {
            if (decoderPool != null) {
                decoderPool.shutdownNow();
            }
        }
        pendingUploads.clear();
        synchronized (gpuCache) {
            if (mc != null && mc.getTextureManager() != null) {
                for (ResourceLocation loc : gpuCache.values()) {
                    try { mc.getTextureManager().deleteTexture(loc); } catch (Throwable ignored) {}
                }
            }
            gpuCache.clear();
            inFlight.clear();
        }
    }
}
