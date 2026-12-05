package com.billu.music.ui;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;

/**
 * Dark Obsidian/Charcoal + Purple & Dark Crimson design tokens for BilluMusic.
 * Lightweight quad-only rendering (zero heavy shader passes -> high mobile FPS).
 */
public class Theme {
    public static final int BG_DEEP     = 0xF00A0B10;
    public static final int BG_PANEL    = 0xE613141D;
    public static final int BG_ELEVATED = 0xFF1B1D2A;
    public static final int BG_HOVER    = 0xFF262238;
    public static final int BORDER_SUB  = 0x664C1D95;
    public static final int TEXT_MAIN   = 0xFFF3F4F6;
    public static final int TEXT_MUTED  = 0xFF9CA3AF;
    public static final int TEXT_DIM    = 0xFF6B7280;

    public static final int LOSSLESS_GREEN = 0xFF10B981;
    public static final int CRIMSON_FAV    = 0xFFBE123C;

    public static final String[] THEME_NAMES = new String[]{
        "Purple / Crimson", "Neon Violet", "Dark Crimson", "Obsidian Cyan"
    };

    private static final int[] PRIMARY_ACCENTS = new int[]{
        0xFF9333EA, 0xFFA855F7, 0xFFBE123C, 0xFF38BDF8
    };

    private static final int[] SECONDARY_ACCENTS = new int[]{
        0xFFBE123C, 0xFF7E22CE, 0xFF9F1239, 0xFF9333EA
    };

    public static int primary(int themeIdx) {
        return PRIMARY_ACCENTS[Math.abs(themeIdx) % PRIMARY_ACCENTS.length];
    }

    public static int secondary(int themeIdx) {
        return SECONDARY_ACCENTS[Math.abs(themeIdx) % SECONDARY_ACCENTS.length];
    }

    public static int withAlpha(int rgbColor, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255.0f)));
        return (a << 24) | (rgbColor & 0x00FFFFFF);
    }

    public static void drawBorderedRect(int x, int y, int w, int h, int fill, int border) {
        Gui.drawRect(x, y, x + w, y + h, fill);
        Gui.drawRect(x, y, x + w, y + 1, border);
        Gui.drawRect(x, y + h - 1, x + w, y + h, border);
        Gui.drawRect(x, y, x + 1, y + h, border);
        Gui.drawRect(x + w - 1, y, x + w, y + h, border);
    }

    public static void drawPill(FontRenderer fr, String text, int x, int y, int bgColor, int textColor) {
        int w = fr.getStringWidth(text) + 6;
        Gui.drawRect(x, y, x + w, y + 11, bgColor);
        fr.drawString(text, x + 3, y + 2, textColor);
    }

    public static String trim(FontRenderer fr, String s, int maxW) {
        if (s == null || maxW <= 8) return "";
        if (fr.getStringWidth(s) <= maxW) return s;
        return fr.trimStringToWidth(s, Math.max(4, maxW - 7)) + "..";
    }

    public static String marquee(FontRenderer fr, String text, int maxW) {
        if (text == null || maxW <= 10) return "";
        if (fr.getStringWidth(text) <= maxW) return text;
        String padded = text + "   •   " + text;
        int step = (int) ((System.currentTimeMillis() / 220L) % (text.length() + 7));
        return trim(fr, padded.substring(step), maxW);
    }

    public static String formatTime(long ms) {
        if (ms < 0) return "--:--";
        long secs = ms / 1000L;
        long mins = secs / 60L;
        long rem = secs % 60L;
        return mins + ":" + (rem < 10 ? "0" : "") + rem;
    }
}
