package com.billu.music.audio;

import com.jcraft.jogg.Packet;
import com.jcraft.jogg.Page;
import com.jcraft.jogg.StreamState;
import com.jcraft.jogg.SyncState;
import com.jcraft.jorbis.Block;
import com.jcraft.jorbis.Comment;
import com.jcraft.jorbis.DspState;
import com.jcraft.jorbis.Info;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Streaming OGG Vorbis decoder powered by pure-Java JOrbis.
 * Uses relocated com.billu.music.deps.jcraft to avoid any clash with Minecraft's Paulscode JOrbis.
 */
public class OggVorbisStreamDecoder implements AudioDecoder {
    private static final int READ_BUF = 4096;
    private static final int CHUNK_BYTES = 16384;

    @Override
    public void decode(File file, long startPositionMs, PcmSink sink, AtomicBoolean stopFlag) throws IOException {
        BufferedInputStream in = new BufferedInputStream(new FileInputStream(file), 65536);
        SyncState oy = new SyncState();
        StreamState os = new StreamState();
        Page og = new Page();
        Packet op = new Packet();
        Info vi = new Info();
        Comment vc = new Comment();
        DspState vd = new DspState();
        Block vb = new Block(vd);

        byte[] accum = new byte[CHUNK_BYTES];
        int accumLen = 0;

        try {
            oy.init();
            int index = oy.buffer(READ_BUF);
            byte[] buffer = oy.data;
            int bytes = in.read(buffer, index, READ_BUF);
            if (bytes <= 0) return;
            oy.wrote(bytes);

            if (oy.pageout(og) != 1) {
                throw new IOException("Not a valid Ogg Vorbis stream");
            }

            os.init(og.serialno());
            vi.init();
            vc.init();

            if (os.pagein(og) < 0 || os.packetout(op) != 1 || vi.synthesis_headerin(vc, op) < 0) {
                throw new IOException("Corrupt Ogg Vorbis initial header");
            }

            // Read remaining 2 Vorbis headers (comment + codebook)
            int hdrCount = 0;
            while (hdrCount < 2 && !stopFlag.get()) {
                while (hdrCount < 2) {
                    int res = oy.pageout(og);
                    if (res == 0) break;
                    if (res == 1) {
                        os.pagein(og);
                        while (hdrCount < 2) {
                            int pres = os.packetout(op);
                            if (pres == 0) break;
                            if (pres == -1) throw new IOException("Corrupt Vorbis secondary header");
                            vi.synthesis_headerin(vc, op);
                            hdrCount++;
                        }
                    }
                }
                if (hdrCount < 2) {
                    index = oy.buffer(READ_BUF);
                    buffer = oy.data;
                    bytes = in.read(buffer, index, READ_BUF);
                    if (bytes <= 0) throw new IOException("Unexpected EOF in Ogg header");
                    oy.wrote(bytes);
                }
            }

            int channels = Math.min(2, Math.max(1, vi.channels));
            int sampleRate = vi.rate;
            long skipSamplesTarget = (startPositionMs > 0) ? ((startPositionMs * sampleRate) / 1000L) : 0L;
            long skippedSamples = 0L;

            vd.synthesis_init(vi);
            vb.init(vd);

            float[][][] pcmHolder = new float[1][][];
            int[] pcmIndex = new int[vi.channels];
            boolean eos = false;

            while (!eos && !stopFlag.get()) {
                while (!eos && !stopFlag.get()) {
                    int res = oy.pageout(og);
                    if (res == 0) break;
                    if (res < 0) continue;
                    os.pagein(og);
                    while (!stopFlag.get()) {
                        int pres = os.packetout(op);
                        if (pres == 0) break;
                        if (pres < 0) continue;
                        if (vb.synthesis(op) == 0) {
                            vd.synthesis_blockin(vb);
                        }
                        int samples;
                        while ((samples = vd.synthesis_pcmout(pcmHolder, pcmIndex)) > 0 && !stopFlag.get()) {
                            float[][] pcm = pcmHolder[0];
                            if (skipSamplesTarget > 0 && skippedSamples + samples <= skipSamplesTarget) {
                                skippedSamples += samples;
                                vd.synthesis_read(samples);
                                continue;
                            }
                            for (int i = 0; i < samples; i++) {
                                for (int c = 0; c < channels; c++) {
                                    float f = pcm[c][pcmIndex[c] + i];
                                    int val = (int) (f * 32767.0f);
                                    if (val > 32767) val = 32767;
                                    else if (val < -32768) val = -32768;
                                    accum[accumLen++] = (byte) (val & 0xFF);
                                    accum[accumLen++] = (byte) ((val >>> 8) & 0xFF);
                                    if (accumLen >= accum.length) {
                                        sink.onPcm16(accum, accumLen, channels, sampleRate);
                                        accumLen = 0;
                                        if (stopFlag.get()) break;
                                    }
                                }
                                if (stopFlag.get()) break;
                            }
                            vd.synthesis_read(samples);
                        }
                    }
                    if (og.eos() != 0) eos = true;
                }
                if (!eos && !stopFlag.get()) {
                    index = oy.buffer(READ_BUF);
                    buffer = oy.data;
                    bytes = in.read(buffer, index, READ_BUF);
                    if (bytes <= 0) {
                        eos = true;
                    } else {
                        oy.wrote(bytes);
                    }
                }
            }

            if (accumLen > 0 && !stopFlag.get()) {
                sink.onPcm16(accum, accumLen, channels, sampleRate);
            }
        } finally {
            os.clear();
            vb.clear();
            vd.clear();
            vi.clear();
            oy.clear();
            try { in.close(); } catch (Exception ignored) {}
        }
    }
}
