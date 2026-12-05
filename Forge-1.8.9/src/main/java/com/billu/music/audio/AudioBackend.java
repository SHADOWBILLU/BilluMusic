package com.billu.music.audio;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Platform-abstracted audio output backend.
 * Forge 1.8.9 implements this with LWJGL2/LWJGLX OpenAL; Fabric 26.2 uses LWJGL3 OpenAL.
 */
public interface AudioBackend {
    boolean prepareForTrack();
    void queuePcm16(byte[] pcm16LE, int len, int channels, int sampleRate, AtomicBoolean stopFlag, PauseProbe pauseProbe);
    void drain(AtomicBoolean stopFlag);
    void setVolume(float volume);
    void setPaused(boolean paused);
    void fadeOutAndStop();
    void stopImmediately();
    void invalidateOnSoundReload();
    String playTestBeep();
    boolean isContextAlive();
    void shutdown();
    float getAudioLevel();

    interface PauseProbe {
        boolean isPaused();
    }
}
