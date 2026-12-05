package com.billu.music.core.model;

import java.io.File;

public class Track {
    public String id;
    public String path;      // Local file path OR http(s) stream URL
    public String title;
    public String artist;
    public String album;
    public long durationMs;
    public AudioFormat format;
    public boolean lossless;
    public String artworkHash;
    public long fileSize;
    public long lastModified;

    public Track() {}

    public Track(String id, String path, String title, String artist, String album,
                 long durationMs, AudioFormat format, String artworkHash, long fileSize, long lastModified) {
        this.id = id;
        this.path = path;
        this.title = title;
        this.artist = artist;
        this.album = album;
        this.durationMs = durationMs;
        this.format = format != null ? format : AudioFormat.UNKNOWN;
        this.lossless = this.format.lossless;
        this.artworkHash = artworkHash;
        this.fileSize = fileSize;
        this.lastModified = lastModified;
    }

    public static Track createStream(String name, String genre, String url) {
        String id = "stream:" + Integer.toHexString(url.hashCode());
        return new Track(id, url, name, genre, "Online Stream", -1L, AudioFormat.STREAM, null, 0L, 0L);
    }

    public boolean isStream() {
        return format == AudioFormat.STREAM || (path != null && (path.startsWith("http://") || path.startsWith("https://")));
    }

    public File toFile() {
        return (!isStream() && path != null) ? new File(path) : null;
    }

    public boolean exists() {
        if (isStream()) return path != null && path.length() > 10;
        File f = toFile();
        return f != null && f.isFile();
    }

    public String getDisplayTitle() {
        return (title != null && title.length() > 0) ? title : "Unknown Track";
    }

    public String getDisplayArtist() {
        return (artist != null && artist.length() > 0) ? artist : "Unknown Artist";
    }

    public String getDisplayAlbum() {
        return (album != null && album.length() > 0) ? album : "Unknown Album";
    }
}
