package com.billu.music.core.library;

import com.billu.music.core.model.AudioFormat;
import com.billu.music.core.model.Track;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Header-only metadata & embedded artwork parser for MP3, FLAC, WAV, and OGG Vorbis.
 * Avoids loading entire audio files into RAM.
 */
public class AudioTagParser {
    private static final int MAX_ART_BYTES = 2 * 1024 * 1024; // 2 MB cap per cover
    private static final String[] FOLDER_ART_NAMES = new String[]{
        "cover.jpg", "cover.png", "folder.jpg", "folder.png", "album.jpg", "album.png"
    };

    public static Track parseTrack(File file) {
        AudioFormat fmt = AudioFormat.fromFileName(file.getName());
        String baseName = stripExtension(file.getName());
        String title = baseName;
        String artist = "Unknown Artist";
        String album = file.getParentFile() != null ? file.getParentFile().getName() : "Single";
        long durationMs = -1L;

        int sep = baseName.indexOf(" - ");
        if (sep > 0 && sep + 3 < baseName.length()) {
            artist = baseName.substring(0, sep).trim();
            title = baseName.substring(sep + 3).trim();
        }

        MetaResult res = new MetaResult();
        if (fmt == AudioFormat.MP3) {
            parseMp3(file, res, false);
        } else if (fmt == AudioFormat.FLAC) {
            parseFlac(file, res, false);
        } else if (fmt == AudioFormat.WAV) {
            parseWav(file, res);
        } else if (fmt == AudioFormat.OGG) {
            parseOgg(file, res);
        }

        if (notEmpty(res.title)) title = res.title;
        if (notEmpty(res.artist)) artist = res.artist;
        if (notEmpty(res.album)) album = res.album;
        if (res.durationMs > 0) durationMs = res.durationMs;

        String artHash = res.artworkHash;
        if (artHash == null) {
            File folderArt = findFolderArtwork(file);
            if (folderArt != null) {
                artHash = "folder:" + folderArt.getAbsolutePath().hashCode();
            }
        }

        String id = Integer.toHexString(file.getAbsolutePath().hashCode());
        return new Track(id, file.getAbsolutePath(), title, artist, album,
            durationMs, fmt, artHash, file.length(), file.lastModified());
    }

    public static byte[] extractArtworkBytes(File file) {
        if (file == null || !file.isFile()) return null;
        AudioFormat fmt = AudioFormat.fromFileName(file.getName());
        MetaResult res = new MetaResult();
        if (fmt == AudioFormat.MP3) {
            parseMp3(file, res, true);
        } else if (fmt == AudioFormat.FLAC) {
            parseFlac(file, res, true);
        }
        if (res.artworkBytes != null && res.artworkBytes.length > 64) {
            return res.artworkBytes;
        }
        File folderArt = findFolderArtwork(file);
        if (folderArt != null && folderArt.length() > 64 && folderArt.length() <= MAX_ART_BYTES) {
            return readFileBytes(folderArt);
        }
        return null;
    }

    private static File findFolderArtwork(File audioFile) {
        File dir = audioFile.getParentFile();
        if (dir == null || !dir.isDirectory()) return null;
        for (String candidate : FOLDER_ART_NAMES) {
            File f = new File(dir, candidate);
            if (f.isFile() && f.length() > 64 && f.length() <= MAX_ART_BYTES) {
                return f;
            }
        }
        return null;
    }

    private static class MetaResult {
        String title;
        String artist;
        String album;
        long durationMs = -1L;
        byte[] artworkBytes;
        String artworkHash;
    }

    // --- MP3 (ID3v2.3/2.4 + ID3v1 + CBR/VBR duration) ---
    private static void parseMp3(File file, MetaResult out, boolean wantArt) {
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(file, "r");
            long fileLen = raf.length();
            long audioStart = 0L;

            if (fileLen >= 10) {
                byte[] hdr = new byte[10];
                raf.readFully(hdr);
                if (hdr[0] == 'I' && hdr[1] == 'D' && hdr[2] == '3') {
                    int ver = hdr[3] & 0xFF;
                    int tagSize = syncSafeInt(hdr, 6);
                    audioStart = 10L + tagSize;
                    int readCap = wantArt ? Math.min(tagSize, MAX_ART_BYTES + 131072) : Math.min(tagSize, 262144);
                    if (readCap > 0) {
                        byte[] buf = new byte[readCap];
                        raf.readFully(buf);
                        int pos = 0;
                        while (pos + 10 <= buf.length) {
                            if (buf[pos] == 0) break;
                            String fid = new String(buf, pos, 4, StandardCharsets.US_ASCII);
                            int fsize = (ver == 4) ? syncSafeInt(buf, pos + 4) : readIntBE(buf, pos + 4);
                            pos += 10;
                            if (fsize <= 0 || pos + fsize > buf.length) break;

                            if ("TIT2".equals(fid)) {
                                out.title = decodeId3String(buf, pos, fsize);
                            } else if ("TPE1".equals(fid)) {
                                out.artist = decodeId3String(buf, pos, fsize);
                            } else if ("TALB".equals(fid)) {
                                out.album = decodeId3String(buf, pos, fsize);
                            } else if ("APIC".equals(fid) && fsize > 16 && fsize <= MAX_ART_BYTES) {
                                out.artworkHash = "mp3:" + file.getAbsolutePath().hashCode() + ":" + fsize;
                                if (wantArt) {
                                    out.artworkBytes = extractApicPayload(buf, pos, fsize);
                                }
                            }
                            pos += fsize;
                        }
                    }
                }
            }

            // ID3v1 fallback
            if ((out.title == null || out.artist == null || out.album == null) && fileLen >= 128) {
                raf.seek(fileLen - 128);
                byte[] tail = new byte[128];
                raf.readFully(tail);
                if (tail[0] == 'T' && tail[1] == 'A' && tail[2] == 'G') {
                    if (out.title == null) out.title = trimNull(new String(tail, 3, 30, StandardCharsets.ISO_8859_1));
                    if (out.artist == null) out.artist = trimNull(new String(tail, 33, 30, StandardCharsets.ISO_8859_1));
                    if (out.album == null) out.album = trimNull(new String(tail, 63, 30, StandardCharsets.ISO_8859_1));
                }
            }

            // Estimate duration from first valid MPEG frame header
            if (!wantArt && audioStart < fileLen - 4) {
                out.durationMs = estimateMp3DurationMs(raf, audioStart, fileLen);
            }
        } catch (Exception ignored) {
        } finally {
            closeQuietly(raf);
        }
    }

    private static byte[] extractApicPayload(byte[] buf, int off, int len) {
        int p = off;
        int end = off + len;
        int enc = buf[p++] & 0xFF;
        // Skip MIME string (null terminated)
        while (p < end && buf[p] != 0) p++;
        p++; // skip null
        if (p >= end) return null;
        p++; // skip picture type byte
        // Skip description (null terminated, 2 bytes for UTF-16)
        if (enc == 1 || enc == 2) {
            while (p + 1 < end && !(buf[p] == 0 && buf[p + 1] == 0)) p += 2;
            p += 2;
        } else {
            while (p < end && buf[p] != 0) p++;
            p++;
        }
        if (p >= end) return null;
        int imgLen = end - p;
        byte[] img = new byte[imgLen];
        System.arraycopy(buf, p, img, 0, imgLen);
        return img;
    }

    private static long estimateMp3DurationMs(RandomAccessFile raf, long startPos, long fileLen) {
        final int[] BITRATES_V1_L3 = {0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0};
        final int[] SAMPLE_RATES_V1 = {44100, 48000, 32000, 0};
        try {
            raf.seek(startPos);
            int scanLen = (int) Math.min(16384L, fileLen - startPos);
            if (scanLen < 4) return -1L;
            byte[] scan = new byte[scanLen];
            raf.readFully(scan);
            for (int i = 0; i + 4 < scanLen; i++) {
                if ((scan[i] & 0xFF) == 0xFF && (scan[i + 1] & 0xE0) == 0xE0) {
                    int verBits = (scan[i + 1] >> 3) & 0x03;
                    int layerBits = (scan[i + 1] >> 1) & 0x03;
                    int brIdx = (scan[i + 2] >> 4) & 0x0F;
                    int srIdx = (scan[i + 2] >> 2) & 0x03;
                    int chMode = (scan[i + 3] >> 6) & 0x03;
                    if (verBits == 3 && layerBits == 1 && brIdx > 0 && brIdx < 15 && srIdx < 3) {
                        int sr = SAMPLE_RATES_V1[srIdx];
                        int brKbps = BITRATES_V1_L3[brIdx];
                        // Check Xing / Info VBR header
                        int xingOff = i + 4 + (chMode == 3 ? 17 : 32);
                        if (xingOff + 12 < scanLen) {
                            String tag = new String(scan, xingOff, 4, StandardCharsets.US_ASCII);
                            if ("Xing".equals(tag) || "Info".equals(tag)) {
                                int flags = readIntBE(scan, xingOff + 4);
                                if ((flags & 1) != 0) {
                                    long frames = readIntBE(scan, xingOff + 8) & 0xFFFFFFFFL;
                                    if (frames > 0 && sr > 0) {
                                        return (frames * 1152L * 1000L) / sr;
                                    }
                                }
                            }
                        }
                        long audioBytes = Math.max(0L, fileLen - (startPos + i));
                        if (brKbps > 0) {
                            return (audioBytes * 8L) / brKbps;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return -1L;
    }

    // --- FLAC (STREAMINFO + VORBIS_COMMENT + PICTURE) ---
    private static void parseFlac(File file, MetaResult out, boolean wantArt) {
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(file, "r");
            byte[] magic = new byte[4];
            if (raf.read(magic) != 4 || magic[0] != 'f' || magic[1] != 'L' || magic[2] != 'a' || magic[3] != 'C') {
                return;
            }
            boolean last = false;
            while (!last && raf.getFilePointer() + 4 <= raf.length()) {
                int hdr = raf.readUnsignedByte();
                last = (hdr & 0x80) != 0;
                int type = hdr & 0x7F;
                int len = (raf.readUnsignedByte() << 16) | (raf.readUnsignedByte() << 8) | raf.readUnsignedByte();
                long nextPos = raf.getFilePointer() + len;

                if (type == 0 && len >= 18) { // STREAMINFO
                    raf.skipBytes(10);
                    byte[] b = new byte[8];
                    raf.readFully(b);
                    int sr = ((b[0] & 0xFF) << 12) | ((b[1] & 0xFF) << 4) | ((b[2] & 0xF0) >>> 4);
                    long totalSamples = (((long) (b[3] & 0x0F)) << 32)
                        | (((long) (b[4] & 0xFF)) << 24)
                        | (((long) (b[5] & 0xFF)) << 16)
                        | (((long) (b[6] & 0xFF)) << 8)
                        | ((long) (b[7] & 0xFF));
                    if (sr > 0 && totalSamples > 0) {
                        out.durationMs = (totalSamples * 1000L) / sr;
                    }
                } else if (type == 4 && len > 8 && len < 262144) { // VORBIS_COMMENT
                    byte[] data = new byte[len];
                    raf.readFully(data);
                    parseVorbisComments(data, 0, len, out);
                } else if (type == 6 && len > 32 && len <= MAX_ART_BYTES) { // PICTURE
                    out.artworkHash = "flac:" + file.getAbsolutePath().hashCode() + ":" + len;
                    if (wantArt) {
                        byte[] data = new byte[len];
                        raf.readFully(data);
                        int off = 4; // picture type
                        int mimeLen = readIntBE(data, off);
                        off += 4 + Math.max(0, mimeLen);
                        int descLen = (off + 4 <= len) ? readIntBE(data, off) : 0;
                        off += 4 + Math.max(0, descLen);
                        off += 16; // width, height, depth, colors
                        if (off + 4 <= len) {
                            int imgLen = readIntBE(data, off);
                            off += 4;
                            if (imgLen > 0 && off + imgLen <= len) {
                                byte[] img = new byte[imgLen];
                                System.arraycopy(data, off, img, 0, imgLen);
                                out.artworkBytes = img;
                            }
                        }
                    }
                }
                if (nextPos > raf.length()) break;
                raf.seek(nextPos);
            }
        } catch (Exception ignored) {
        } finally {
            closeQuietly(raf);
        }
    }

    // --- WAV (RIFF fmt + data + optional LIST/INFO) ---
    private static void parseWav(File file, MetaResult out) {
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(file, "r");
            if (raf.length() < 44) return;
            byte[] riff = new byte[12];
            raf.readFully(riff);
            if (riff[0] != 'R' || riff[1] != 'I' || riff[2] != 'F' || riff[3] != 'F') return;

            int byteRate = 0;
            long dataSize = 0;
            byte[] ch = new byte[8];
            while (raf.getFilePointer() + 8 <= raf.length()) {
                raf.readFully(ch);
                String id = new String(ch, 0, 4, StandardCharsets.US_ASCII);
                long size = readIntLE(ch, 4) & 0xFFFFFFFFL;
                long next = raf.getFilePointer() + size + (size & 1L);
                if ("fmt ".equals(id) && size >= 16) {
                    byte[] fmt = new byte[16];
                    raf.readFully(fmt);
                    byteRate = readIntLE(fmt, 8);
                } else if ("data".equals(id)) {
                    dataSize = size;
                } else if ("LIST".equals(id) && size > 12 && size < 65536) {
                    byte[] list = new byte[(int) size];
                    raf.readFully(list);
                    if (list[0] == 'I' && list[1] == 'N' && list[2] == 'F' && list[3] == 'O') {
                        int p = 4;
                        while (p + 8 <= list.length) {
                            String subId = new String(list, p, 4, StandardCharsets.US_ASCII);
                            int subLen = readIntLE(list, p + 4);
                            p += 8;
                            if (subLen < 0 || p + subLen > list.length) break;
                            String val = trimNull(new String(list, p, subLen, StandardCharsets.UTF_8));
                            if ("INAM".equals(subId)) out.title = val;
                            else if ("IART".equals(subId)) out.artist = val;
                            else if ("IPRD".equals(subId)) out.album = val;
                            p += subLen + (subLen & 1);
                        }
                    }
                }
                if (next <= raf.getFilePointer() || next > raf.length()) break;
                raf.seek(next);
            }
            if (byteRate > 0 && dataSize > 0) {
                out.durationMs = (dataSize * 1000L) / byteRate;
            }
        } catch (Exception ignored) {
        } finally {
            closeQuietly(raf);
        }
    }

    // --- OGG Vorbis (Identification + Comment header + tail granule duration) ---
    private static void parseOgg(File file, MetaResult out) {
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(file, "r");
            long fileLen = raf.length();
            int headLen = (int) Math.min(65536L, fileLen);
            byte[] head = new byte[headLen];
            raf.readFully(head);

            int sampleRate = 0;
            // Find vorbis identification header
            for (int i = 0; i + 28 < headLen; i++) {
                if (head[i] == 1 && head[i + 1] == 'v' && head[i + 2] == 'o' && head[i + 3] == 'r'
                    && head[i + 4] == 'b' && head[i + 5] == 'i' && head[i + 6] == 's') {
                    sampleRate = readIntLE(head, i + 12);
                    break;
                }
            }
            // Find vorbis comment header
            for (int i = 0; i + 16 < headLen; i++) {
                if (head[i] == 3 && head[i + 1] == 'v' && head[i + 2] == 'o' && head[i + 3] == 'r'
                    && head[i + 4] == 'b' && head[i + 5] == 'i' && head[i + 6] == 's') {
                    parseVorbisComments(head, i + 7, headLen - (i + 7), out);
                    break;
                }
            }
            // Find last OggS page granule position in last 64KB
            if (sampleRate > 0) {
                int tailLen = (int) Math.min(65536L, fileLen);
                raf.seek(fileLen - tailLen);
                byte[] tail = new byte[tailLen];
                raf.readFully(tail);
                for (int i = tailLen - 14; i >= 0; i--) {
                    if (tail[i] == 'O' && tail[i + 1] == 'g' && tail[i + 2] == 'g' && tail[i + 3] == 'S') {
                        long granule = readLongLE(tail, i + 6);
                        if (granule > 0) {
                            out.durationMs = (granule * 1000L) / sampleRate;
                            break;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            closeQuietly(raf);
        }
    }

    private static void parseVorbisComments(byte[] data, int start, int avail, MetaResult out) {
        int off = start;
        int end = start + avail;
        if (off + 4 > end) return;
        int vendorLen = readIntLE(data, off);
        off += 4 + Math.max(0, vendorLen);
        if (off + 4 > end) return;
        int count = readIntLE(data, off);
        off += 4;
        for (int i = 0; i < count && off + 4 <= end; i++) {
            int clen = readIntLE(data, off);
            off += 4;
            if (clen < 0 || off + clen > end) break;
            String entry = new String(data, off, clen, StandardCharsets.UTF_8);
            off += clen;
            int eq = entry.indexOf('=');
            if (eq > 0) {
                String k = entry.substring(0, eq).toUpperCase();
                String v = entry.substring(eq + 1).trim();
                if ("TITLE".equals(k)) out.title = v;
                else if ("ARTIST".equals(k)) out.artist = v;
                else if ("ALBUM".equals(k)) out.album = v;
            }
        }
    }

    private static String decodeId3String(byte[] buf, int off, int len) {
        if (len <= 1) return null;
        int enc = buf[off] & 0xFF;
        int s = off + 1;
        int l = len - 1;
        String raw;
        if (enc == 0) raw = new String(buf, s, l, StandardCharsets.ISO_8859_1);
        else if (enc == 1) raw = new String(buf, s, l, StandardCharsets.UTF_16);
        else if (enc == 2) raw = new String(buf, s, l, StandardCharsets.UTF_16BE);
        else raw = new String(buf, s, l, StandardCharsets.UTF_8);
        return trimNull(raw);
    }

    private static byte[] readFileBytes(File f) {
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) f.length());
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) {}
        }
    }

    private static String stripExtension(String n) {
        int d = n.lastIndexOf('.');
        return d > 0 ? n.substring(0, d) : n;
    }

    private static boolean notEmpty(String s) {
        return s != null && s.trim().length() > 0;
    }

    private static String trimNull(String s) {
        String t = s.replace(" ", "").trim();
        return t.length() > 0 ? t : null;
    }

    private static int syncSafeInt(byte[] b, int o) {
        return ((b[o] & 0x7F) << 21) | ((b[o + 1] & 0x7F) << 14) | ((b[o + 2] & 0x7F) << 7) | (b[o + 3] & 0x7F);
    }

    private static int readIntBE(byte[] b, int o) {
        return ((b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16) | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF);
    }

    private static int readIntLE(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24);
    }

    private static long readLongLE(byte[] b, int o) {
        return (readIntLE(b, o) & 0xFFFFFFFFL) | ((long) readIntLE(b, o + 4) << 32);
    }

    private static void closeQuietly(RandomAccessFile raf) {
        if (raf != null) try { raf.close(); } catch (Exception ignored) {}
    }
}
