package com.billu.music.core.library;

import com.billu.music.core.config.BilluMusicConfig;
import com.billu.music.core.model.AudioFormat;
import com.billu.music.core.model.Track;
import com.billu.music.platform.PlatformEnv;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Indexed local music library with persistent disk cache (billumusic-index.json),
 * Android 16 storage permission diagnostics, and full latest.log reporting.
 */
public class LibraryManager {
    private static final Logger LOG = LoggerFactory.getLogger("BilluMusic");
    

    private final BilluMusicConfig config;
    private final File mcDataDir;
    private final File indexFile;

    private volatile List<Track> allTracks = new ArrayList<Track>();
    private volatile Map<String, Track> byPath = new HashMap<String, Track>();
    private volatile Map<String, List<Track>> albums = new TreeMap<String, List<Track>>(String.CASE_INSENSITIVE_ORDER);
    private volatile Map<String, List<Track>> artists = new TreeMap<String, List<Track>>(String.CASE_INSENSITIVE_ORDER);
    private volatile boolean scanning = false;
    private volatile String scanStatus = "Ready";
    private volatile boolean storagePermissionBlocked = false;
    private volatile int unsupportedFilesSeen = 0;

    private static class IndexDiskCache {
        int version = 1;
        List<Track> tracks = new ArrayList<Track>();
    }

    public LibraryManager(BilluMusicConfig config, File mcDataDir) {
        this.config = config;
        this.mcDataDir = mcDataDir;
        this.indexFile = new File(config.getConfigDir(), "billumusic-index.json");
        // Ensure instance-local music folder always exists (guaranteed readable on Android 16)
        File localMusic = new File(mcDataDir, "music");
        if (!localMusic.exists()) {
            localMusic.mkdirs();
        }
        loadCachedIndex();
    }

    public File getInstanceMusicDir() {
        return new File(mcDataDir, "music");
    }

    public File getMcDataDir() {
        return mcDataDir;
    }

    public boolean isStoragePermissionBlocked() {
        return storagePermissionBlocked;
    }

    public int getUnsupportedFilesSeen() {
        return unsupportedFilesSeen;
    }

    private void loadCachedIndex() {
        IndexDiskCache cached = BilluMusicConfig.readJson(indexFile, IndexDiskCache.class);
        if (cached != null && cached.tracks != null && !cached.tracks.isEmpty()) {
            List<Track> valid = new ArrayList<Track>();
            for (Track t : cached.tracks) {
                if (t != null && t.path != null && t.format != null && t.exists()) {
                    valid.add(t);
                }
            }
            rebuildViews(valid);
            scanStatus = "Cached " + valid.size() + " songs";
            LOG.info("[BilluMusic] Loaded {} cached track(s) from index.", valid.size());
        }
    }

    public void rescanAsync() {
        if (scanning) return;
        scanning = true;
        scanStatus = "Scanning music library...";
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                boolean blocked = false;
                int unsupported = 0;
                try {
                    LOG.info("[BilluMusic] Starting library scan on {} (mcDataDir={})",
                        PlatformEnv.getPlatformLabel(), mcDataDir.getAbsolutePath());

                    Map<String, Track> previous = byPath;
                    Map<String, Track> foundMap = new LinkedHashMap<String, Track>();
                    int[] counters = new int[]{0, 0}; // [0]=blockedDirs, [1]=unsupportedAudioFiles

                    for (String rawDir : new ArrayList<String>(config.library.musicFolders)) {
                        if (rawDir == null || rawDir.trim().isEmpty()) continue;
                        File dir = resolvePath(rawDir.trim());
                        if (!dir.exists()) {
                            LOG.info("[BilluMusic] Folder does not exist: {}", dir.getAbsolutePath());
                            continue;
                        }
                        if (!dir.isDirectory()) continue;
                        File[] probe = dir.listFiles();
                        if (probe == null) {
                            counters[0]++;
                            LOG.warn("[BilluMusic] PERMISSION DENIED reading folder: {} (grant All Files Access to Zalith Launcher 2, or put songs in {})",
                                dir.getAbsolutePath(), getInstanceMusicDir().getAbsolutePath());
                            continue;
                        }
                        int before = foundMap.size();
                        scanDirectory(dir, previous, foundMap, counters, 0);
                        LOG.info("[BilluMusic] Scanned {} -> {} new track(s)", dir.getAbsolutePath(), foundMap.size() - before);
                    }

                    for (String rawFile : new ArrayList<String>(config.library.individualFiles)) {
                        if (rawFile == null || rawFile.trim().isEmpty()) continue;
                        File f = resolvePath(rawFile.trim());
                        if (f.isFile() && AudioFormat.isSupported(f.getName())) {
                            indexSingleFile(f, previous, foundMap);
                        }
                    }

                    blocked = (counters[0] > 0);
                    unsupported = counters[1];
                    storagePermissionBlocked = blocked;
                    unsupportedFilesSeen = unsupported;

                    List<Track> list = new ArrayList<Track>(foundMap.values());
                    Collections.sort(list, new Comparator<Track>() {
                        @Override
                        public int compare(Track a, Track b) {
                            return a.getDisplayTitle().compareToIgnoreCase(b.getDisplayTitle());
                        }
                    });

                    rebuildViews(list);

                    IndexDiskCache out = new IndexDiskCache();
                    out.tracks = list;
                    BilluMusicConfig.writeJson(indexFile, out);

                    if (list.isEmpty() && blocked) {
                        scanStatus = "Android blocked /storage/emulated/0 (see Settings)";
                    } else if (list.isEmpty() && unsupported > 0) {
                        scanStatus = "Found " + unsupported + " unsupported (.m4a/.aac) files";
                    } else if (list.isEmpty()) {
                        scanStatus = "No .mp3/.flac/.wav/.ogg found";
                    } else {
                        scanStatus = "Indexed " + list.size() + " songs";
                    }
                    LOG.info("[BilluMusic] Scan complete: {} tracks, {} blocked folders, {} unsupported audio files.",
                        list.size(), counters[0], unsupported);
                } catch (Throwable err) {
                    scanStatus = "Scan error: " + err.getClass().getSimpleName();
                    LOG.warn("[BilluMusic] Library scan failed: {}", err.toString());
                } finally {
                    scanning = false;
                }
            }
        }, "BilluMusic-LibraryScanner");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY + 1);
        t.start();
    }

    private File resolvePath(String raw) {
        File f = new File(raw);
        return f.isAbsolute() ? f : new File(mcDataDir, raw);
    }

    private void scanDirectory(File dir, Map<String, Track> prev, Map<String, Track> out, int[] counters, int depth) {
        if (depth > 6) return;
        File[] children = dir.listFiles();
        if (children == null) {
            counters[0]++;
            return;
        }
        for (File f : children) {
            String name = f.getName();
            if (name.startsWith(".")) continue;
            if (f.isDirectory()) {
                scanDirectory(f, prev, out, counters, depth + 1);
            } else if (f.isFile() && f.length() > 512) {
                if (AudioFormat.isSupported(name)) {
                    indexSingleFile(f, prev, out);
                } else {
                    String low = name.toLowerCase();
                    if (low.endsWith(".m4a") || low.endsWith(".aac") || low.endsWith(".opus") || low.endsWith(".webm")) {
                        counters[1]++;
                    }
                }
            }
        }
    }

    private void indexSingleFile(File f, Map<String, Track> prev, Map<String, Track> out) {
        String abs = f.getAbsolutePath();
        if (out.containsKey(abs)) return;
        Track old = prev.get(abs);
        if (old != null && old.fileSize == f.length() && old.lastModified == f.lastModified()) {
            out.put(abs, old);
        } else {
            out.put(abs, AudioTagParser.parseTrack(f));
        }
    }

    private void rebuildViews(List<Track> list) {
        Map<String, Track> pathMap = new HashMap<String, Track>(list.size() * 2);
        Map<String, List<Track>> albumMap = new TreeMap<String, List<Track>>(String.CASE_INSENSITIVE_ORDER);
        Map<String, List<Track>> artistMap = new TreeMap<String, List<Track>>(String.CASE_INSENSITIVE_ORDER);

        for (Track t : list) {
            pathMap.put(t.path, t);
            String alb = t.getDisplayAlbum();
            List<Track> aList = albumMap.get(alb);
            if (aList == null) {
                aList = new ArrayList<Track>();
                albumMap.put(alb, aList);
            }
            aList.add(t);

            String art = t.getDisplayArtist();
            List<Track> rList = artistMap.get(art);
            if (rList == null) {
                rList = new ArrayList<Track>();
                artistMap.put(art, rList);
            }
            rList.add(t);
        }

        this.allTracks = Collections.unmodifiableList(list);
        this.byPath = pathMap;
        this.albums = albumMap;
        this.artists = artistMap;
    }

    public List<Track> getAllTracks() { return allTracks; }
    public Track getByPath(String path) { return path != null ? byPath.get(path) : null; }
    public Map<String, List<Track>> getAlbums() { return albums; }
    public Map<String, List<Track>> getArtists() { return artists; }

    public List<Track> search(String query) {
        if (query == null || query.trim().isEmpty()) return allTracks;
        String q = query.trim().toLowerCase();
        List<Track> res = new ArrayList<Track>();
        for (Track t : allTracks) {
            if (t.getDisplayTitle().toLowerCase().contains(q)
                || t.getDisplayArtist().toLowerCase().contains(q)
                || t.getDisplayAlbum().toLowerCase().contains(q)) {
                res.add(t);
            }
        }
        return res;
    }

    public boolean addFolder(String path) {
        if (path == null || path.trim().isEmpty()) return false;
        String clean = path.trim();
        if (!config.library.musicFolders.contains(clean)) {
            config.library.musicFolders.add(0, clean);
            config.save();
            rescanAsync();
            return true;
        }
        return false;
    }

    public boolean removeFolder(String path) {
        if (config.library.musicFolders.remove(path)) {
            config.save();
            rescanAsync();
            return true;
        }
        return false;
    }

    public boolean addIndividualFile(String path) {
        if (path == null || path.trim().isEmpty()) return false;
        File f = new File(path.trim());
        if (!f.isFile() || !AudioFormat.isSupported(f.getName())) return false;
        String abs = f.getAbsolutePath();
        if (!config.library.individualFiles.contains(abs)) {
            config.library.individualFiles.add(abs);
            config.save();
        }
        rescanAsync();
        return true;
    }

    public boolean isScanning() { return scanning; }
    public String getScanStatus() { return scanStatus; }
}
