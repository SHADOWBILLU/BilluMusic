package com.billu.music.core.model;

public enum AudioFormat {
    MP3("MP3", false),
    WAV("WAV", true),
    FLAC("FLAC", true),
    OGG("OGG", false),
    STREAM("LIVE", false),
    UNKNOWN("???", false);

    public final String badge;
    public final boolean lossless;

    AudioFormat(String badge, boolean lossless) {
        this.badge = badge;
        this.lossless = lossless;
    }

    public static AudioFormat fromFileName(String name) {
        if (name == null) return UNKNOWN;
        String lower = name.toLowerCase();
        if (lower.endsWith(".mp3")) return MP3;
        if (lower.endsWith(".wav")) return WAV;
        if (lower.endsWith(".flac")) return FLAC;
        if (lower.endsWith(".ogg")) return OGG;
        return UNKNOWN;
    }

    public static boolean isSupported(String name) {
        AudioFormat f = fromFileName(name);
        return f == MP3 || f == WAV || f == FLAC || f == OGG;
    }
}
