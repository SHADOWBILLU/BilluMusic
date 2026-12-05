package com.billu.music.audio;

import org.jflac.FLACDecoder;
import org.jflac.PCMProcessor;
import org.jflac.metadata.StreamInfo;
import org.jflac.util.ByteData;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Streaming lossless FLAC decoder powered by pure-Java jFLAC.
 */
public class FlacStreamDecoder implements AudioDecoder {
    private static final int CHUNK_BYTES = 16384;

    @Override
    public void decode(File file, final long startPositionMs, final PcmSink sink, final AtomicBoolean stopFlag) throws IOException {
        BufferedInputStream in = new BufferedInputStream(new FileInputStream(file), 65536);
        try {
            final FLACDecoder decoder = new FLACDecoder(in);
            final int[] fmt = new int[]{44100, 2, 16}; // rate, channels, bits
            final byte[] accum = new byte[CHUNK_BYTES];
            final int[] accumLen = new int[]{0};
            final long[] skippedSamples = new long[]{0L};

            decoder.addPCMProcessor(new PCMProcessor() {
                @Override
                public void processStreamInfo(StreamInfo info) {
                    fmt[0] = info.getSampleRate();
                    fmt[1] = Math.min(2, Math.max(1, info.getChannels()));
                    fmt[2] = info.getBitsPerSample();
                }

                @Override
                public void processPCM(ByteData pcm) {
                    if (stopFlag.get()) {
                        throw new RuntimeException("BILLU_STOP");
                    }
                    byte[] raw = pcm.getData();
                    int rawLen = pcm.getLen();
                    int bytesPerSample = Math.max(1, fmt[2] / 8);
                    int frameBytes = fmt[1] * bytesPerSample;
                    long targetSkipSamples = (startPositionMs > 0) ? ((startPositionMs * fmt[0]) / 1000L) : 0L;

                    int framesInBlock = rawLen / Math.max(1, frameBytes);
                    if (targetSkipSamples > 0 && skippedSamples[0] + framesInBlock <= targetSkipSamples) {
                        skippedSamples[0] += framesInBlock;
                        return;
                    }

                    byte[] pcm16 = normalizePcm16(raw, rawLen, fmt[2]);
                    int offset = 0;
                    while (offset < pcm16.length && !stopFlag.get()) {
                        int copy = Math.min(pcm16.length - offset, accum.length - accumLen[0]);
                        System.arraycopy(pcm16, offset, accum, accumLen[0], copy);
                        accumLen[0] += copy;
                        offset += copy;
                        if (accumLen[0] >= accum.length) {
                            sink.onPcm16(accum, accumLen[0], fmt[1], fmt[0]);
                            accumLen[0] = 0;
                        }
                    }
                }
            });

            try {
                decoder.decode();
            } catch (RuntimeException re) {
                if (!"BILLU_STOP".equals(re.getMessage())) {
                    throw re;
                }
            }
            if (accumLen[0] > 0 && !stopFlag.get()) {
                sink.onPcm16(accum, accumLen[0], fmt[1], fmt[0]);
            }
        } finally {
            try { in.close(); } catch (Exception ignored) {}
        }
    }

    private static byte[] normalizePcm16(byte[] raw, int len, int bits) {
        if (bits == 16) {
            byte[] copy = new byte[len];
            System.arraycopy(raw, 0, copy, 0, len);
            return copy;
        } else if (bits == 24) {
            int samples = len / 3;
            byte[] out = new byte[samples * 2];
            for (int i = 0; i < samples; i++) {
                out[i * 2] = raw[i * 3 + 1];
                out[i * 2 + 1] = raw[i * 3 + 2];
            }
            return out;
        } else if (bits == 8) {
            byte[] out = new byte[len * 2];
            for (int i = 0; i < len; i++) {
                int s = raw[i] << 8;
                out[i * 2] = (byte) (s & 0xFF);
                out[i * 2 + 1] = (byte) ((s >>> 8) & 0xFF);
            }
            return out;
        }
        byte[] copy = new byte[len];
        System.arraycopy(raw, 0, copy, 0, len);
        return copy;
    }
}
