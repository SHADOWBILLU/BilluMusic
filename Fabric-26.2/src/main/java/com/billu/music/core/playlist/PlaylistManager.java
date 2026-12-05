package com.billu.music.core.playlist;

import com.billu.music.core.config.BilluMusicConfig;
import com.billu.music.core.library.LibraryManager;
import com.billu.music.core.model.Playlist;
import com.billu.music.core.model.Track;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;

/**
 * Manages user playlists, favorites, recently played history, and the live Up-Next queue.
 */
public class PlaylistManager {
    private static final int MAX_RECENT = 50;
    private final File storageFile;
    private PlaylistStore store;
    private final LinkedList<Track> queue = new LinkedList<Track>();

    private static class PlaylistStore {
        int version = 1;
        List<String> favorites = new ArrayList<String>();
        List<String> recentlyPlayed = new ArrayList<String>();
        List<Playlist> playlists = new ArrayList<Playlist>();
    }

    public PlaylistManager(BilluMusicConfig config) {
        this.storageFile = new File(config.getConfigDir(), "billumusic-playlists.json");
        PlaylistStore loaded = BilluMusicConfig.readJson(storageFile, PlaylistStore.class);
        this.store = (loaded != null) ? loaded : new PlaylistStore();
        if (store.favorites == null) store.favorites = new ArrayList<String>();
        if (store.recentlyPlayed == null) store.recentlyPlayed = new ArrayList<String>();
        if (store.playlists == null) store.playlists = new ArrayList<Playlist>();
    }

    private synchronized void save() {
        BilluMusicConfig.writeJson(storageFile, store);
    }

    // --- Favorites ---
    public synchronized boolean isFavorite(String path) {
        return path != null && store.favorites.contains(path);
    }

    public synchronized boolean toggleFavorite(String path) {
        if (path == null) return false;
        boolean added;
        if (store.favorites.contains(path)) {
            store.favorites.remove(path);
            added = false;
        } else {
            store.favorites.add(0, path);
            added = true;
        }
        save();
        return added;
    }

    public synchronized List<Track> getFavoriteTracks(LibraryManager lib) {
        return resolveList(store.favorites, lib);
    }

    // --- Recently Played ---
    public synchronized void recordPlayed(String path) {
        if (path == null || path.isEmpty()) return;
        store.recentlyPlayed.remove(path);
        store.recentlyPlayed.add(0, path);
        while (store.recentlyPlayed.size() > MAX_RECENT) {
            store.recentlyPlayed.remove(store.recentlyPlayed.size() - 1);
        }
        save();
    }

    public synchronized List<Track> getRecentlyPlayedTracks(LibraryManager lib) {
        return resolveList(store.recentlyPlayed, lib);
    }

    // --- Custom Playlists ---
    public synchronized List<Playlist> getPlaylists() {
        return Collections.unmodifiableList(new ArrayList<Playlist>(store.playlists));
    }

    public synchronized Playlist createPlaylist(String name) {
        String clean = (name == null || name.trim().isEmpty()) ? ("Playlist " + (store.playlists.size() + 1)) : name.trim();
        Playlist pl = new Playlist(clean);
        store.playlists.add(pl);
        save();
        return pl;
    }

    public synchronized void renamePlaylist(int index, String newName) {
        if (index < 0 || index >= store.playlists.size()) return;
        if (newName == null || newName.trim().isEmpty()) return;
        store.playlists.get(index).name = newName.trim();
        save();
    }

    public synchronized void deletePlaylist(int index) {
        if (index < 0 || index >= store.playlists.size()) return;
        store.playlists.remove(index);
        save();
    }

    public synchronized void addTrackToPlaylist(int plIndex, String trackPath) {
        if (plIndex < 0 || plIndex >= store.playlists.size() || trackPath == null) return;
        Playlist pl = store.playlists.get(plIndex);
        if (!pl.trackPaths.contains(trackPath)) {
            pl.trackPaths.add(trackPath);
            save();
        }
    }

    public synchronized void removeTrackFromPlaylist(int plIndex, int trackIndex) {
        if (plIndex < 0 || plIndex >= store.playlists.size()) return;
        Playlist pl = store.playlists.get(plIndex);
        if (trackIndex >= 0 && trackIndex < pl.trackPaths.size()) {
            pl.trackPaths.remove(trackIndex);
            save();
        }
    }

    public synchronized void moveTrack(int plIndex, int fromIndex, int toIndex) {
        if (plIndex < 0 || plIndex >= store.playlists.size()) return;
        Playlist pl = store.playlists.get(plIndex);
        int n = pl.trackPaths.size();
        if (fromIndex < 0 || fromIndex >= n || toIndex < 0 || toIndex >= n || fromIndex == toIndex) return;
        String moved = pl.trackPaths.remove(fromIndex);
        pl.trackPaths.add(toIndex, moved);
        save();
    }

    public synchronized List<Track> getPlaylistTracks(int plIndex, LibraryManager lib) {
        if (plIndex < 0 || plIndex >= store.playlists.size()) return Collections.emptyList();
        return resolveList(store.playlists.get(plIndex).trackPaths, lib);
    }

    private List<Track> resolveList(List<String> paths, LibraryManager lib) {
        List<Track> out = new ArrayList<Track>();
        for (String p : paths) {
            Track t = lib.getByPath(p);
            if (t != null) out.add(t);
        }
        return out;
    }

    // --- Up-Next Queue ---
    public synchronized void addToQueue(Track track) {
        if (track != null) queue.addLast(track);
    }

    public synchronized void playNext(Track track) {
        if (track != null) queue.addFirst(track);
    }

    public synchronized Track popQueue() {
        return queue.isEmpty() ? null : queue.removeFirst();
    }

    public synchronized void removeFromQueue(int index) {
        if (index >= 0 && index < queue.size()) queue.remove(index);
    }

    public synchronized void clearQueue() {
        queue.clear();
    }

    public synchronized List<Track> getQueueSnapshot() {
        return new ArrayList<Track>(queue);
    }
}
