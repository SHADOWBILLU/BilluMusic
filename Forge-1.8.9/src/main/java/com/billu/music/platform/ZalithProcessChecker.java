package com.billu.music.platform;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

/**
 * Fast, zero-dependency Linux/Android process-lifecycle checker.
 * Detects when Zalith Launcher 2 (or its parent launcher process) is closed or swiped away
 * from Android background recents by watching /proc/self/status PPid changes and /proc/<ppid>.
 */
public class ZalithProcessChecker {
    private final int initialPpid;
    private final boolean linuxProcAvailable;

    public ZalithProcessChecker() {
        File procSelf = new File("/proc/self/status");
        this.linuxProcAvailable = procSelf.isFile();
        this.initialPpid = linuxProcAvailable ? readCurrentPpid() : -1;
    }

    public int getInitialPpid() {
        return initialPpid;
    }

    /**
     * Returns true if the parent launcher process disappeared or reparented to init (PPid == 1).
     */
    public boolean isParentGone() {
        if (!linuxProcAvailable || initialPpid <= 1) return false;
        File parentDir = new File("/proc/" + initialPpid);
        if (!parentDir.exists()) return true;
        int nowPpid = readCurrentPpid();
        return (nowPpid > 0 && nowPpid != initialPpid);
    }

    private static int readCurrentPpid() {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader("/proc/self/status"));
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("PPid:")) {
                    String val = line.substring(5).trim();
                    return Integer.parseInt(val);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (br != null) {
                try { br.close(); } catch (Exception ignored) {}
            }
        }
        return -1;
    }
}
