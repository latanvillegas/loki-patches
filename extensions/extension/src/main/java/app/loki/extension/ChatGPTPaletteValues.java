/*
 * Copyright (C) 2026 Lokesh Sparrow
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package app.loki.extension;

/** Immutable catalog. Columns are surface, menu, panel and elevated surface, in that order. */
final class ChatGPTPaletteValues {
    private ChatGPTPaletteValues() {}
    private static final String[] IDS = {"midnight-blue", "electric-multicolor", "neon-premium", "royal-multicolor", "cyber-rgb", "ocean-violet", "aurora", "sapphire-ruby", "titanium-color", "cosmic-neon", "fusion-rgb"};
    private static final String[] NAMES = {"Midnight Blue", "Electric Multicolor", "Neon Premium", "Royal Multicolor", "Cyber RGB", "Ocean & Violet", "Aurora", "Sapphire & Ruby", "Titanium Color", "Cosmic Neon", "Fusion RGB"};
    private static final int[][] COLORS = {
        {0xFF080E18, 0xFF0B1220, 0xFF111E30, 0xFF20334D},
        {0xFF142B8C, 0xFF5422A8, 0xFF006B80, 0xFF9C175C},
        {0xFF192B75, 0xFF6024C4, 0xFF087F5B, 0xFF125AC4},
        {0xFF25369C, 0xFF7027A0, 0xFF006D77, 0xFFB04412},
        {0xFF123DA6, 0xFF9D174D, 0xFF087F45, 0xFF6D28D9},
        {0xFF153B82, 0xFF006C91, 0xFF5326AD, 0xFF007D70},
        {0xFF2646A0, 0xFF007A65, 0xFF8326B3, 0xFFAD2455},
        {0xFF163EAD, 0xFF9B1947, 0xFF086F76, 0xFF6633CC},
        {0xFF284B96, 0xFF6740B5, 0xFF00817A, 0xFFAC385C},
        {0xFF302A9E, 0xFFA21CAF, 0xFF0369A1, 0xFF047857},
        {0xFF173EC9, 0xFF8129B8, 0xFF008078, 0xFFB83253},
    };

    static int count() { return IDS.length; }
    static int index(String id) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return i;
        return 0;
    }
    static int safe(int i) { return i >= 0 && i < count() ? i : 0; }
    static String id(int i) { return IDS[safe(i)]; }
    static String name(int i) { return NAMES[safe(i)]; }
    static int[] colors(int i) { return COLORS[safe(i)].clone(); }

    static int color(int palette, int original) {
        for (int i = 0; i < 4; i++) {
            if (original == COLORS[0][i]) return COLORS[safe(palette)][i];
        }
        return original;
    }

    /** The verified dark builder uses unsigned ARGB in a wide literal before Compose packing. */
    static long builderColor(int palette, long original) {
        if ((original & 0xFFFFFFFF00000000L) != 0L) return original;
        return Integer.toUnsignedLong(color(palette, (int) original));
    }

    /** Only the sidebar Surface calls this. Keep the transparent and light paths intact. */
    static long sidebarColor(int palette, long original) {
        long baseline = ((long) COLORS[0][1]) << 32;
        long active = ((long) COLORS[safe(palette)][1]) << 32;
        return original == baseline || original == active ? 0xFF00000000000000L : original;
    }
}
