package com.billu.music.core.model;

import java.util.ArrayList;
import java.util.List;

public class Playlist {
    public String name;
    public List<String> trackPaths = new ArrayList<String>();

    public Playlist() {}

    public Playlist(String name) {
        this.name = name;
    }
}
