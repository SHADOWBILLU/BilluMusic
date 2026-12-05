package com.billu.music.audio;

import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.SampleBuffer;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Streams permitted direct HTTP/HTTPS MP3 audio URLs and Icecast/Shoutcast online radio stations
 * directly into OpenAL with zero background apps. Supports instant abort() on stop/close.
 */
public class HttpMp3StreamDecoder {
    private static final int CHUNK_BYTES = 16384;

    private volatile HttpURLConnection activeConn = null;
    private volatile InputStream activeStream = null;

    public interface MetadataCallback {
        void onStationName(String icyName);
    }

    /**
     * Immediately disconnects any blocking HTTP read so stopping/closing never waits for read timeout.
     */
    public void abort() {
        InputStream s = activeStream;
        activeStream = null;
        if (s != null) {
            try { s.close(); } catch (Exception ignored) {}
        }
        HttpURLConnection c = activeConn;
        activeConn = null;
        if (c != null) {
            try { c.disconnect(); } catch (Exception ignored) {}
        }
    }

    public void decodeUrl(String urlStr, AudioDecoder.PcmSink sink,
                          AtomicBoolean stopFlag, MetadataCallback metaCb) throws IOException {
        String currentUrl = urlStr;
        HttpURLConnection conn = null;
        for (int redirects = 0; redirects < 5 && !stopFlag.get(); redirects++) {
            URL url = new URL(currentUrl);
            conn = (HttpURLConnection) url.openConnection();
            activeConn = conn;
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "BilluMusic/1.2 (Minecraft)");
            conn.setRequestProperty("Icy-MetaData", "0");
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null) throw new IOException("Empty redirect");
                currentUrl = loc;
                continue;
            }
            if (code >= 400) {
                conn.disconnect();
                throw new IOException("HTTP " + code);
            }
            break;
        }
        if (conn == null || stopFlag.get()) {
            if (conn != null) conn.disconnect();
            return;
        }

        String icyName = conn.getHeaderField("icy-name");
        if (metaCb != null && icyName != null && icyName.trim().length() > 0) {
            metaCb.onStationName(icyName.trim());
        }

        InputStream in = new BufferedInputStream(conn.getInputStream(), 32768);
        activeStream = in;
        Bitstream bitstream = new Bitstream(in);
        Decoder decoder = new Decoder();
        byte[] accum = new byte[CHUNK_BYTES];
        int accumLen = 0;
        int sampleRate = 44100;
        int channels = 2;

        try {
            while (!stopFlag.get()) {
                Header header;
                try {
                    header = bitstream.readFrame();
                } catch (Exception e) {
                    if (stopFlag.get()) break;
                    continue;
                }
                if (header == null) break;
                try {
                    SampleBuffer output = (SampleBuffer) decoder.decodeFrame(header, bitstream);
                    if (output != null) {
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
        } finally {
            activeStream = null;
            activeConn = null;
            try { bitstream.close(); } catch (Exception ignored) {}
            try { in.close(); } catch (Exception ignored) {}
            try { conn.disconnect(); } catch (Exception ignored) {}
        }
    }
}
