package com.billu.music.audio;

import org.lwjgl.BufferUtils;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Context-safe LWJGL 3 OpenAL streaming backend for Minecraft 26.2 (Zalith Launcher 2 & Desktop).
 * Checks ALC10.alcGetCurrentContext() != 0L and transparently rebuilds handles after sound reloads.
 */
public class Lwjgl3OpenAlBackend implements AudioBackend {
    private static final Logger LOG = LoggerFactory.getLogger("BilluMusic");

    private final int numBuffers;
    private final Object alLock = new Object();
    private final ByteBuffer uploadBuf = BufferUtils.createByteBuffer(131072);

    private int sourceId = 0;
    private final int[] bufferIds;
    private int filledCount = 0;
    private boolean loggedFirstChunk = false;
    private volatile float volume = 0.75f;
    private volatile float currentLevel = 0.0f;

    public Lwjgl3OpenAlBackend(int numBuffers) {
        this.numBuffers = Math.max(4, Math.min(8, numBuffers));
        this.bufferIds = new int[this.numBuffers];
    }

    private static boolean isAlReady() {
        try {
            return ALC10.alcGetCurrentContext() != 0L;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public void invalidateOnSoundReload() {
        synchronized (alLock) {
            sourceId = 0;
            filledCount = 0;
            for (int i = 0; i < bufferIds.length; i++) bufferIds[i] = 0;
        }
        LOG.info("[BilluMusic] OpenAL handles invalidated.");
    }

    private boolean areHandlesValidLocked() {
        if (!isAlReady() || sourceId == 0 || !AL10.alIsSource(sourceId)) return false;
        for (int i = 0; i < numBuffers; i++) {
            if (bufferIds[i] == 0 || !AL10.alIsBuffer(bufferIds[i])) return false;
        }
        return true;
    }

    @Override
    public boolean prepareForTrack() {
        filledCount = 0;
        loggedFirstChunk = false;
        currentLevel = 0.0f;
        synchronized (alLock) {
            if (!isAlReady()) {
                sourceId = 0;
                LOG.warn("[BilluMusic] OpenAL context not active yet.");
                return false;
            }
            AL10.alGetError();
            if (!areHandlesValidLocked()) {
                sourceId = AL10.alGenSources();
                int errS = AL10.alGetError();
                if (sourceId == 0 || errS != AL10.AL_NO_ERROR) {
                    LOG.warn("[BilluMusic] alGenSources failed: id={} err=0x{}", sourceId, Integer.toHexString(errS));
                    sourceId = 0;
                    return false;
                }
                AL10.alSourcei(sourceId, AL10.AL_SOURCE_RELATIVE, AL10.AL_TRUE);
                AL10.alSource3f(sourceId, AL10.AL_POSITION, 0.0f, 0.0f, 0.0f);
                AL10.alSourcef(sourceId, AL10.AL_ROLLOFF_FACTOR, 0.0f);
                AL10.alSourcef(sourceId, AL10.AL_PITCH, 1.0f);
                for (int i = 0; i < numBuffers; i++) {
                    bufferIds[i] = AL10.alGenBuffers();
                }
                LOG.info("[BilluMusic] Created LWJGL3 OpenAL source={} buffers={}", sourceId, numBuffers);
            } else {
                AL10.alSourceStop(sourceId);
                unqueueAllLocked();
            }
            AL10.alSourcef(sourceId, AL10.AL_GAIN, volume);
            return sourceId != 0;
        }
    }

    @Override
    public void queuePcm16(byte[] pcm16LE, int len, int channels, int sampleRate,
                           AtomicBoolean stopFlag, PauseProbe pauseProbe) {
        if (len <= 0 || stopFlag.get()) return;

        while (pauseProbe.isPaused() && !stopFlag.get()) {
            currentLevel = 0.0f;
            sleepQuietly(35L);
        }
        if (stopFlag.get()) return;

        computeRmsLevel(pcm16LE, len);
        int alFormat = (channels == 1) ? AL10.AL_FORMAT_MONO16 : AL10.AL_FORMAT_STEREO16;
        int bufId = 0;

        while (!stopFlag.get()) {
            synchronized (alLock) {
                if (!areHandlesValidLocked()) {
                    if (!prepareForTrack()) return;
                }
                if (filledCount < numBuffers) {
                    bufId = bufferIds[filledCount++];
                    break;
                }
                int processed = AL10.alGetSourcei(sourceId, AL10.AL_BUFFERS_PROCESSED);
                if (processed > 0) {
                    bufId = AL10.alSourceUnqueueBuffers(sourceId);
                    break;
                }
                int state = AL10.alGetSourcei(sourceId, AL10.AL_SOURCE_STATE);
                if (state != AL10.AL_PLAYING && !pauseProbe.isPaused()) {
                    AL10.alSourcePlay(sourceId);
                }
            }
            sleepQuietly(12L);
        }

        if (stopFlag.get() || bufId == 0) return;

        synchronized (alLock) {
            if (!areHandlesValidLocked()) return;
            AL10.alGetError();
            uploadBuf.clear();
            int align = (channels == 1) ? 2 : 4;
            int writeLen = Math.min(len, uploadBuf.capacity());
            writeLen -= (writeLen % align);
            if (writeLen <= 0) return;

            uploadBuf.put(pcm16LE, 0, writeLen);
            uploadBuf.flip();

            AL10.alBufferData(bufId, alFormat, uploadBuf, sampleRate);
            int err1 = AL10.alGetError();
            AL10.alSourceQueueBuffers(sourceId, bufId);
            int err2 = AL10.alGetError();

            int state = AL10.alGetSourcei(sourceId, AL10.AL_SOURCE_STATE);
            if (state != AL10.AL_PLAYING && !pauseProbe.isPaused()) {
                AL10.alSourcePlay(sourceId);
                state = AL10.alGetSourcei(sourceId, AL10.AL_SOURCE_STATE);
            }

            if (!loggedFirstChunk) {
                loggedFirstChunk = true;
                LOG.info("[BilluMusic] First LWJGL3 OpenAL chunk queued: bytes={} ch={} rate={} gain={} state=0x{} err1=0x{} err2=0x{}",
                    writeLen, channels, sampleRate, volume,
                    Integer.toHexString(state), Integer.toHexString(err1), Integer.toHexString(err2));
            }
        }
    }

    @Override
    public String playTestBeep() {
        synchronized (alLock) {
            if (!isAlReady()) return "OpenAL context not ready";
            if (!prepareForTrack()) return "Failed to allocate OpenAL source";
            int sampleRate = 44100;
            int samples = sampleRate / 3;
            byte[] pcm = new byte[samples * 2];
            for (int i = 0; i < samples; i++) {
                double env = Math.min(1.0, Math.min(i / 400.0, (samples - i) / 800.0));
                short val = (short) (Math.sin(2.0 * Math.PI * 523.25 * i / sampleRate) * 14000.0 * env);
                pcm[i * 2] = (byte) (val & 0xFF);
                pcm[i * 2 + 1] = (byte) ((val >>> 8) & 0xFF);
            }
            AL10.alGetError();
            uploadBuf.clear();
            uploadBuf.put(pcm);
            uploadBuf.flip();
            int bufId = bufferIds[0];
            AL10.alBufferData(bufId, AL10.AL_FORMAT_MONO16, uploadBuf, sampleRate);
            AL10.alSourceQueueBuffers(sourceId, bufId);
            AL10.alSourcef(sourceId, AL10.AL_GAIN, Math.max(0.5f, volume));
            AL10.alSourcePlay(sourceId);
            int err = AL10.alGetError();
            int state = AL10.alGetSourcei(sourceId, AL10.AL_SOURCE_STATE);
            float masterGain = AL10.alGetListenerf(AL10.AL_GAIN);
            String msg = String.format("OpenAL Beep OK (src=%d state=0x%X err=0x%X masterVol=%.0f%%)",
                sourceId, state, err, masterGain * 100.0f);
            LOG.info("[BilluMusic] {}", msg);
            return msg;
        }
    }

    @Override
    public void drain(AtomicBoolean stopFlag) {
        while (!stopFlag.get()) {
            synchronized (alLock) {
                if (!isAlReady() || sourceId == 0 || !AL10.alIsSource(sourceId)) return;
                int state = AL10.alGetSourcei(sourceId, AL10.AL_SOURCE_STATE);
                int processed = AL10.alGetSourcei(sourceId, AL10.AL_BUFFERS_PROCESSED);
                int queued = AL10.alGetSourcei(sourceId, AL10.AL_BUFFERS_QUEUED);
                if (state == AL10.AL_STOPPED || (queued > 0 && processed >= queued)) return;
            }
            sleepQuietly(25L);
        }
    }

    @Override
    public void setVolume(float vol) {
        this.volume = Math.max(0.0f, Math.min(1.0f, vol));
        synchronized (alLock) {
            if (sourceId != 0 && isAlReady() && AL10.alIsSource(sourceId)) {
                AL10.alSourcef(sourceId, AL10.AL_GAIN, this.volume);
            }
        }
    }

    @Override
    public void setPaused(boolean paused) {
        synchronized (alLock) {
            if (sourceId != 0 && isAlReady() && AL10.alIsSource(sourceId)) {
                if (paused) {
                    AL10.alSourcef(sourceId, AL10.AL_GAIN, 0.0f);
                    AL10.alSourcePause(sourceId);
                    currentLevel = 0.0f;
                } else {
                    AL10.alSourcef(sourceId, AL10.AL_GAIN, volume);
                    AL10.alSourcePlay(sourceId);
                }
            }
        }
    }

    @Override
    public void fadeOutAndStop() {
        currentLevel = 0.0f;
        synchronized (alLock) {
            if (sourceId != 0 && isAlReady() && AL10.alIsSource(sourceId)) {
                for (int step = 3; step >= 0; step--) {
                    AL10.alSourcef(sourceId, AL10.AL_GAIN, volume * (step / 4.0f));
                    sleepQuietly(7L);
                }
                AL10.alSourceStop(sourceId);
                unqueueAllLocked();
                AL10.alSourcef(sourceId, AL10.AL_GAIN, volume);
            }
        }
    }

    @Override
    public void stopImmediately() {
        currentLevel = 0.0f;
        synchronized (alLock) {
            if (sourceId != 0 && isAlReady() && AL10.alIsSource(sourceId)) {
                AL10.alSourcef(sourceId, AL10.AL_GAIN, 0.0f);
                AL10.alSourceStop(sourceId);
                unqueueAllLocked();
                AL10.alSourcef(sourceId, AL10.AL_GAIN, volume);
            }
        }
    }

    @Override
    public boolean isContextAlive() {
        return isAlReady();
    }

    @Override
    public void shutdown() {
        stopImmediately();
        synchronized (alLock) {
            if (isAlReady()) {
                if (sourceId != 0 && AL10.alIsSource(sourceId)) {
                    AL10.alDeleteSources(sourceId);
                }
                for (int i = 0; i < bufferIds.length; i++) {
                    if (bufferIds[i] != 0 && AL10.alIsBuffer(bufferIds[i])) {
                        AL10.alDeleteBuffers(bufferIds[i]);
                    }
                    bufferIds[i] = 0;
                }
            }
            sourceId = 0;
        }
    }

    @Override
    public float getAudioLevel() {
        return currentLevel;
    }

    private void unqueueAllLocked() {
        int queued = AL10.alGetSourcei(sourceId, AL10.AL_BUFFERS_QUEUED);
        while (queued > 0) {
            AL10.alSourceUnqueueBuffers(sourceId);
            queued--;
        }
    }

    private void computeRmsLevel(byte[] pcm, int len) {
        long sumSq = 0L;
        int count = 0;
        for (int i = 0; i + 1 < len; i += 24) {
            short s = (short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8));
            sumSq += (long) s * s;
            count++;
        }
        if (count > 0) {
            float rms = (float) Math.sqrt(sumSq / (double) count) / 32768.0f;
            currentLevel = Math.min(1.0f, rms * 2.8f);
        }
    }

    private static void sleepQuietly(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
