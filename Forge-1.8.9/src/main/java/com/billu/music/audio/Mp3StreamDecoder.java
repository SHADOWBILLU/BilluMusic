package com.billu.music.audio;

import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.SampleBuffer;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Streaming MP3 decoder powered by pure-Java JLayer.
 * Verifies actual decoded frames and reports renamed M4A/AAC/WebM containers clearly.
 */
public class Mp3StreamDecoder implements AudioDecoder {
    private static final int CHUNK_BYTES = 16384;

    @Override
    public void decode(File file, long startPositionMs, PcmSink sink, AtomicBoolean stopFlag) throws IOException {
        // Inspect magic bytes to catch M4A/MP4/WebM files misnamed as .mp3 on Android
        String containerHint = detectWrongContainer(file);
        if (containerHint != null) {
            throw new IOException("File is " + containerHint + " (renamed to .mp3) — convert to real MP3/FLAC/WAV/OGG");
        }

        BufferedInputStream in = new BufferedInputStream(new FileInputStream(file), 65536);
        Bitstream bitstream = new Bitstream(in);
        Decoder decoder = new Decoder();
        byte[] accum = new byte[CHUNK_BYTES];
        int accumLen = 0;
        int sampleRate = 44100;
        int channels = 2;
        float elapsedMs = 0.0f;
        int framesDecoded = 0;

        try {
            while (!stopFlag.get()) {
                Header header;
                try {
                    header = bitstream.readFrame();
                } catch (Exception e) {
                    break;
                }
                if (header == null) break;

                float frameMs = header.ms_per_frame();
                if (startPositionMs > 0 && (elapsedMs + frameMs) < startPositionMs) {
                    elapsedMs += frameMs;
                    bitstream.closeFrame();
                    continue;
                }

                try {
                    SampleBuffer output = (SampleBuffer) decoder.decodeFrame(header, bitstream);
                    if (output != null && output.getBufferLength() > 0) {
                        framesDecoded++;
                        sampleRate = output.getSampleFrequency();
                        channels = Math.min(2, Math.max(1, output.getChannelCount()));
                        short[] samples = output.getBuffer();
                        int len = output.getBufferLength();

                        for (int i = 0; i < len; i++) {
                            short s = samples[i];
                            accum[accumLen++] = (byte) (s & 0xFF);
                            accum[accumLen++] = (byte) ((s >>> 8) & 0xFF);
                            if (accumLen >= accum.length) {
                                sink.onPcm16(accum, accumLen, channels, sampleRate);
                                accumLen = 0;
                                if (stopFlag.get()) break;
                            }
                        }
                    }
                } catch (ArrayIndexOutOfBoundsException ignored) {
                } catch (Exception ignored) {
                } finally {
                    bitstream.closeFrame();
                }
            }
            if (accumLen > 0 && !stopFlag.get()) {
                sink.onPcm16(accum, accumLen, channels, sampleRate);
            }
            if (framesDecoded == 0 && !stopFlag.get()) {
                throw new IOException("No valid MP3 audio frames found");
            }
        } finally {
            try { bitstream.close(); } catch (Exception ignored) {}
            try { in.close(); } catch (Exception ignored) {}
        }
    }

    private static String detectWrongContainer(File file) {
        FileInputStream fis = null;
        try {
            fis = new FileInputStream(file);
            byte[] h = new byte[16];
            int n = fis.read(h);
            if (n >= 12) {
                // ISO BMFF (MP4 / M4A / AAC): bytes 4..7 == "ftyp"
                if (h[4] == 'f' && h[5] == 't' && h[6] == 'y' && h[7] == 'p') {
                    return "M4A/MP4";
                }
                // WebM / Matroska (EBML header 0x1A 0x45 0xDF 0xA3)
                if ((h[0] & 0xFF) == 0x1A && (h[1] & 0xFF) == 0x45
                    && (h[2] & 0xFF) == 0xDF && (h[3] & 0xFF) == 0xA3) {
                    return "WebM/Opus";
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (fis != null) try { fis.close(); } catch (Exception ignored) {}
        }
        return null;
    }
}
