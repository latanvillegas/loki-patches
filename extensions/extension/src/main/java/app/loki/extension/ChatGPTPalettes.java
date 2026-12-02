/*
 * Copyright (C) 2026 Lokesh Sparrow
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package app.loki.extension;

import android.content.Context;

/** Process-stable palette, shared by the native Compose, Valdi and bulk-chat surfaces. */
public final class ChatGPTPalettes {
    private static final String KEY = "chatgpt_color_palette";
    private static volatile int active = -1;
    private ChatGPTPalettes() {}

    public static int count() { return ChatGPTPaletteValues.count(); }
    public static String name(int i) { return ChatGPTPaletteValues.name(i); }
    public static int[] colors(int i) { return ChatGPTPaletteValues.colors(i); }

    public static int selected(Context context) {
        if (context == null) return 0;
        try {
            return ChatGPTPaletteValues.index(LokiPrefs.store(context).getString(KEY, "midnight-blue"));
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    public static boolean select(Context context, int i) {
        if (context == null || i < 0 || i >= count()) return false;
        // Freeze the old process palette before persisting the next launch's choice.
        active(context);
        try {
            return LokiPrefs.store(context).edit().putString(KEY, ChatGPTPaletteValues.id(i)).commit();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static int active(Context context) {
        int cached = active;
        if (cached >= 0) return cached;
        if (context == null) return 0;
        synchronized (ChatGPTPalettes.class) {
            if (active < 0) active = selected(context);
            return active;
        }
    }

    private static int active() {
        int cached = active;
        return cached >= 0 ? cached : active(LokiLog.application());
    }

    public static int color(int original) {
        return ChatGPTPaletteValues.color(active(), original);
    }
    public static long builderColor(long original) {
        return ChatGPTPaletteValues.builderColor(active(), original);
    }
    public static long sidebarColor(long original) {
        return ChatGPTPaletteValues.sidebarColor(active(), original);
    }
}
