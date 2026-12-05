package com.billu.music.platform;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JFileChooser;

/**
 * Detects Android (Zalith Launcher 2 / PojavLauncher, including Android 16) vs Desktop OS
 * and supplies guaranteed-readable instance paths plus shared storage paths.
 */
public class PlatformEnv {
    private static final boolean ANDROID = detectAndroid();

    private static boolean detectAndroid() {
        String osVer = System.getProperty("os.version", "").toLowerCase();
        if (osVer.contains("android")) return true;
        String javaHome = System.getProperty("java.home", "").toLowerCase();
        if (javaHome.contains("zalith") || javaHome.contains("pojav") || javaHome.contains("/data/user/")) return true;
        String androidRoot = System.getenv("ANDROID_ROOT");
        if (androidRoot != null && androidRoot.length() > 0) return true;
        String javaVendor = System.getProperty("java.vendor", "").toLowerCase();
        if (javaVendor.contains("android") || javaVendor.contains("termux")) return true;
        return new File("/storage/emulated/0").exists();
    }

    public static boolean isAndroid() {
        return ANDROID;
    }

    public static String getPlatformLabel() {
        if (ANDROID) {
            return "Android (" + System.getProperty("os.version", "Zalith") + ")";
        }
        return System.getProperty("os.name", "Desktop");
    }

    public static List<String> getDefaultMusicFolders() {
        List<String> dirs = new ArrayList<String>();
        // Relative folder inside Minecraft instance dir (ALWAYS readable on Android 16 even without All Files Access)
        dirs.add("music");
        if (ANDROID) {
            dirs.add("/storage/emulated/0/Music");
            dirs.add("/storage/emulated/0/Download");
            dirs.add("/storage/emulated/0/games/music");
        } else {
            String home = System.getProperty("user.home", ".");
            dirs.add(new File(home, "Music").getAbsolutePath());
            dirs.add(new File(home, "Downloads").getAbsolutePath());
        }
        return dirs;
    }

    public static File getBrowserStartDirectory(File mcDataDir) {
        if (ANDROID) {
            File m = new File("/storage/emulated/0/Music");
            if (m.isDirectory() && m.listFiles() != null) return m;
            File dl = new File("/storage/emulated/0/Download");
            if (dl.isDirectory() && dl.listFiles() != null) return dl;
            File root = new File("/storage/emulated/0");
            if (root.isDirectory() && root.listFiles() != null) return root;
            if (mcDataDir != null && mcDataDir.isDirectory()) {
                File localMusic = new File(mcDataDir, "music");
                if (!localMusic.exists()) localMusic.mkdirs();
                return localMusic;
            }
        }
        File homeMusic = new File(System.getProperty("user.home", "."), "Music");
        if (homeMusic.isDirectory()) return homeMusic;
        return new File(System.getProperty("user.home", "."));
    }

    public interface PathCallback {
        void onSelected(File selected);
    }

    public static boolean openDesktopPicker(final File mcDataDir, final boolean directoriesOnly, final PathCallback callback) {
        if (ANDROID) return false;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JFileChooser chooser = new JFileChooser(getBrowserStartDirectory(mcDataDir));
                    chooser.setFileSelectionMode(directoriesOnly
                        ? JFileChooser.DIRECTORIES_ONLY : JFileChooser.FILES_ONLY);
                    chooser.setDialogTitle(directoriesOnly ? "Select Music Folder" : "Select Song File");
                    int result = chooser.showOpenDialog(null);
                    if (result == JFileChooser.APPROVE_OPTION && chooser.getSelectedFile() != null) {
                        callback.onSelected(chooser.getSelectedFile());
                    }
                } catch (Throwable ignored) {
                }
            }
        }, "BilluMusic-FilePicker");
        t.setDaemon(true);
        t.start();
        return true;
    }
}
