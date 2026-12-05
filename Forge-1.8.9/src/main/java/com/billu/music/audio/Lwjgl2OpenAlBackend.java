package com.billu.music.audio;

import net.minecraftforge.fml.common.FMLLog;
import org.lwjgl.BufferUtils;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Mobile-safe OpenAL (LWJGL 2 & LWJGLX 3.3.3) ring-buffer streaming backend for Forge 1.8.9.
 * Runs cleanly on Zalith Launcher 2 (OpenAL-Soft -> Oboe/AAudio) and Desktop.
 */
public class Lwjgl2OpenAlBackend implements AudioBackend {
    private final int numBuffers;
    private final Object alLock = new Object();
    private final ByteBuffer uploadBuf = BufferUtils.createByteBuffer(131072);
    private final IntBuffer singleInt = BufferUtils.createIntBuffer(1);

    private int sourceId = 0;
    private int[] bufferIds;
    private int filledCount = 0;
    private boolean loggedFirstChunk = false;
    private volatile float volume = 0.75f;
    private volatile float currentLevel = 0.0f;

    public Lwjgl2OpenAlBackend(int numBuffers) {
        this.numBuffers = Math.max(4, Math.min(8, numBuffers));
        this.bufferIds = new int[this.numBuffers];
    }

    @Override
    public void invalidateOnSoundReload() {
        synchronized (alLock) {
            sourceId = 0;
            filledCount = 0;
            for (int i = 0; i < bufferIds.length; i++) {
                bufferIds[i] = 0;
            }
        }
        FMLLog.info("[BilluMusic] OpenAL handles invalidated after SoundSystem reload.");
    }

    private boolean areHandlesValidLocked() {
        if (!AL.isCreated() || sourceId == 0 || !AL10.alIsSource(sourceId)) return false;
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
            if (!AL.isCreated()) {
                sourceId = 0;
                FMLLog.warning("[BilluMusic] AL.isCreated() is false!");
                return false;
            }
            // Clear stale OpenAL error flag
            AL10.alGetError();

            if (!areHandlesValidLocked()) {
                sourceId = AL10.alGenSources();
                int errS = AL10.alGetError();
                if (sourceId == 0 || errS != AL10.AL_NO_ERROR) {
                    FMLLog.warning("[BilluMusic] alGenSources failed: id=%d err=0x%X", sourceId, errS);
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
                int errB = AL10.alGetError();
                FMLLog.info("[BilluMusic] Created OpenAL source=%d buffers=%d err=0x%X", sourceId, numBuffers, errB);
            } else {
                AL10.alSourceStop(sourceId);
                unqueueAllLocked();
            }

            // Make sure listener gain is audible (Minecraft sets it to Master Volume)
            float listenerGain = AL10.alGetListenerf(AL10.AL_GAIN);
            if (listenerGain <= 0.01f) {
                FMLLog.warning("[BilluMusic] OpenAL Listener Gain is %.2f (check Minecraft Master Volume!)", listenerGain);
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
                    ((Buffer) singleInt).clear();
                    AL10.alSourceUnqueueBuffers(sourceId, singleInt);
                    bufId = singleInt.get(0);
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
            ((Buffer) uploadBuf).clear();
            int writeLen = Math.min(len, uploadBuf.capacity());
            // Ensure sample alignment (2 bytes mono, 4 bytes stereo)
            int align = (channels == 1) ? 2 : 4;
            writeLen -= (writeLen % align);
            if (writeLen <= 0) return;

            uploadBuf.put(pcm16LE, 0, writeLen);
            ((Buffer) uploadBuf).flip();

            AL10.alBufferData(bufId, alFormat, uploadBuf, sampleRate);
            int err1 = AL10.alGetError();

            ((Buffer) singleInt).clear();
            singleInt.put(bufId);
            ((Buffer) singleInt).flip();
            AL10.alSourceQueueBuffers(sourceId, singleInt);
            int err2 = AL10.alGetError();

            int state = AL10.alGetSourcei(sourceId, AL10.AL_SOURCE_STATE);
            if (state != AL10.AL_PLAYING && !pauseProbe.isPaused()) {
                AL10.alSourcePlay(sourceId);
                state = AL10.alGetSourcei(sourceId, AL10.AL_SOURCE_STATE);
            }

            if (!loggedFirstChunk) {
                loggedFirstChunk = true;
                FMLLog.info("[BilluMusic] First OpenAL chunk queued: bytes=%d ch=%d rate=%d gain=%.2f state=0x%X errBuf=0x%X errQ=0x%X",
                    writeLen, channels, sampleRate, volume, state, err1, err2);
            }
        }
    }

    @Override
    public String playTestBeep() {
        synchronized (alLock) {
            if (!AL.isCreated()) {
                return "OpenAL not created (sound engine off)";
            }
            if (!prepareForTrack()) {
                return "Failed to allocate OpenAL source";
            }
            int sampleRate = 44100;
            int samples = sampleRate / 3; // 0.33s chime
            byte[] pcm = new byte[samples * 2];
            for (int i = 0; i < samples; i++) {
                double env = Math.min(1.0, Math.min(i / 400.0, (samples - i) / 800.0));
                short val = (short) (Math.sin(2.0 * Math.PI * 523.25 * i / sampleRate) * 14000.0 * env);
                pcm[i * 2] = (byte) (val & 0xFF);
                pcm[i * 2 + 1] = (byte) ((val >>> 8) & 0xFF);
            }
            AL10.alGetError();
            ((Buffer) uploadBuf).clear();
            uploadBuf.put(pcm);
            ((Buffer) uploadBuf).flip();
            int bufId = bufferIds[0];
            AL10.alBufferData(bufId, AL10.AL_FORMAT_MONO16, uploadBuf, sampleRate);
            ((Buffer) singleInt).clear();
            singleInt.put(bufId);
            ((Buffer) singleInt).flip();
            AL10.alSourceQueueBuffers(sourceId, singleInt);
            AL10.alSourcef(sourceId, AL10.AL_GAIN, Math.max(0.5f, volume));
            AL10.alSourcePlay(sourceId);
            int err = AL10.alGetError();
            int state = AL10.alGetSourcei(sourceId, AL10.AL_SOURCE_STATE);
            float masterGain = AL10.alGetListenerf(AL10.AL_GAIN);
            String msg = String.format("OpenAL Beep OK (src=%d state=0x%X err=0x%X masterVol=%.0f%%)",
                sourceId, state, err, masterGain * 100.0f);
            FMLLog.info("[BilluMusic] %s", msg);
            return msg;
        }
    }

    @Override
    public void drain(AtomicBoolean stopFlag) {
        while (!stopFlag.get()) {
            synchronized (alLock) {
                if (!AL.isCreated() || sourceId == 0 || !AL10.alIsSource(sourceId)) return;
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
            if (sourceId != 0 && AL.isCreated() && AL10.alIsSource(sourceId)) {
                AL10.alSourcef(sourceId, AL10.AL_GAIN, this.volume);
            }
        }
    }

    @Override
    public void setPaused(boolean paused) {
        synchronized (alLock) {
            if (sourceId != 0 && AL.isCreated() && AL10.alIsSource(sourceId)) {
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
            if (sourceId != 0 && AL.isCreated() && AL10.alIsSource(sourceId)) {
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
            if (sourceId != 0 && AL.isCreated() && AL10.alIsSource(sourceId)) {
                AL10.alSourcef(sourceId, AL10.AL_GAIN, 0.0f);
                AL10.alSourceStop(sourceId);
                unqueueAllLocked();
                AL10.alSourcef(sourceId, AL10.AL_GAIN, volume);
            }
        }
    }

    @Override
    public boolean isContextAlive() {
        try { return AL.isCreated(); } catch (Throwable t) { return false; }
    }

    @Override
    public void shutdown() {
        stopImmediately();
        synchronized (alLock) {
            if (AL.isCreated()) {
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
            ((Buffer) singleInt).clear();
            AL10.alSourceUnqueueBuffers(sourceId, singleInt);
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
