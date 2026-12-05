package com.billu.music.audio;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Streaming decoder contract: decodes local audio incrementally into a reusable
 * 16-bit signed little-endian PCM buffer without loading entire files into RAM.
 */
public interface AudioDecoder {
    interface PcmSink {
        void onPcm16(byte[] pcm16LE, int len, int channels, int sampleRate);
    }

    void decode(File file, long startPositionMs, PcmSink sink, AtomicBoolean stopFlag) throws IOException;
}
