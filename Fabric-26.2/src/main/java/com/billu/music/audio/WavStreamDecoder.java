package com.billu.music.audio;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Streaming lossless WAV decoder supporting 8/16/24-bit integer PCM and 32-bit IEEE float PCM
 * with exact byte-offset seeking.
 */
public class WavStreamDecoder implements AudioDecoder {
    private static final int CHUNK_BYTES = 16384;

    @Override
    public void decode(File file, long startPositionMs, PcmSink sink, AtomicBoolean stopFlag) throws IOException {
        RandomAccessFile raf = new RandomAccessFile(file, "r");
        try {
            if (raf.length() < 44) throw new IOException("WAV file too small");
            byte[] riff = new byte[12];
            raf.readFully(riff);
            if (riff[0] != 'R' || riff[1] != 'I' || riff[2] != 'F' || riff[3] != 'F') {
                throw new IOException("Invalid RIFF header");
            }

            int audioFormat = 1; // 1 = PCM, 3 = IEEE float
            int channels = 2;
            int sampleRate = 44100;
            int bitsPerSample = 16;
            long dataOffset = -1L;
            long dataSize = 0L;

            byte[] hdr = new byte[8];
            while (raf.getFilePointer() + 8 <= raf.length()) {
                raf.readFully(hdr);
                String id = new String(hdr, 0, 4, StandardCharsets.US_ASCII);
                long size = readUIntLE(hdr, 4);
                long next = raf.getFilePointer() + size + (size & 1L);
                if ("fmt ".equals(id) && size >= 16) {
                    byte[] fmt = new byte[16];
                    raf.readFully(fmt);
                    audioFormat = readUShortLE(fmt, 0);
                    channels = readUShortLE(fmt, 2);
                    sampleRate = readIntLE(fmt, 4);
                    bitsPerSample = readUShortLE(fmt, 14);
                } else if ("data".equals(id)) {
                    dataOffset = raf.getFilePointer();
                    dataSize = Math.min(size, raf.length() - dataOffset);
                    break;
                }
                if (next <= raf.getFilePointer() || next > raf.length()) break;
                raf.seek(next);
            }

            if (dataOffset < 0 || dataSize <= 0) throw new IOException("WAV missing data chunk");
            if (audioFormat != 1 && audioFormat != 3) throw new IOException("Unsupported WAV encoding: " + audioFormat);

            int bytesPerSample = Math.max(1, bitsPerSample / 8);
            int frameBytes = Math.max(2, channels * bytesPerSample);
            long byteRate = (long) sampleRate * frameBytes;
            long skipBytes = 0L;
            if (startPositionMs > 0 && byteRate > 0) {
                skipBytes = ((startPositionMs * byteRate) / 1000L);
                skipBytes -= (skipBytes % frameBytes);
                skipBytes = Math.min(skipBytes, dataSize);
            }
            raf.seek(dataOffset + skipBytes);
            long remaining = dataSize - skipBytes;

            int rawChunk = (CHUNK_BYTES / frameBytes) * frameBytes;
            byte[] raw = new byte[Math.max(frameBytes, rawChunk)];
            byte[] out = new byte[CHUNK_BYTES * 2];

            int outChannels = Math.min(2, Math.max(1, channels));
            while (remaining > 0 && !stopFlag.get()) {
                int want = (int) Math.min(raw.length, remaining);
                int got = raf.read(raw, 0, want);
                if (got <= 0) break;
                remaining -= got;
                int outLen = convertToPcm16(raw, got, audioFormat, bitsPerSample, channels, out);
                if (outLen > 0) {
                    sink.onPcm16(out, outLen, outChannels, sampleRate);
                }
            }
        } finally {
            try { raf.close(); } catch (Exception ignored) {}
        }
    }

    private static int convertToPcm16(byte[] raw, int len, int fmt, int bits, int srcCh, byte[] out) {
        int outPos = 0;
        int outCh = Math.min(2, Math.max(1, srcCh));
        int bytesPerSample = Math.max(1, bits / 8);
        int frameBytes = srcCh * bytesPerSample;
        int frames = len / frameBytes;

        for (int f = 0; f < frames; f++) {
            int base = f * frameBytes;
            for (int c = 0; c < outCh; c++) {
                int off = base + c * bytesPerSample;
                short s;
                if (fmt == 3 && bits == 32) {
                    float fv = Float.intBitsToFloat(readIntLE(raw, off));
                    if (fv > 1.0f) fv = 1.0f;
                    if (fv < -1.0f) fv = -1.0f;
                    s = (short) (fv * 32767.0f);
                } else if (bits == 16) {
                    s = (short) ((raw[off] & 0xFF) | (raw[off + 1] << 8));
                } else if (bits == 24) {
                    s = (short) ((raw[off + 1] & 0xFF) | (raw[off + 2] << 8));
                } else if (bits == 32) {
                    s = (short) ((raw[off + 2] & 0xFF) | (raw[off + 3] << 8));
                } else { // 8-bit unsigned
                    s = (short) (((raw[off] & 0xFF) - 128) << 8);
                }
                if (outPos + 2 <= out.length) {
                    out[outPos++] = (byte) (s & 0xFF);
                    out[outPos++] = (byte) ((s >>> 8) & 0xFF);
                }
            }
        }
        return outPos;
    }

    private static int readUShortLE(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8);
    }

    private static int readIntLE(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24);
    }

    private static long readUIntLE(byte[] b, int o) {
        return readIntLE(b, o) & 0xFFFFFFFFL;
    }
}
