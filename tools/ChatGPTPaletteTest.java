/*
 * Copyright (C) 2026 Lokesh Sparrow
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package app.loki.extension;

import java.util.HashSet;
import java.util.Set;

/** No Android or network dependency: verifies the exact production mapping catalog. */
public final class ChatGPTPaletteTest {
    private static void require(boolean ok) {
        if (!ok) throw new AssertionError("Palette invariant failed");
    }
    public static void main(String[] args) {
        require(ChatGPTPaletteValues.count() == 11);
        int[] baseline = ChatGPTPaletteValues.colors(0);
        Set<String> ids = new HashSet<>();
        int cases = 0;
        for (int p = 0; p < ChatGPTPaletteValues.count(); p++) {
            require(ids.add(ChatGPTPaletteValues.id(p)));
            require(ChatGPTPaletteValues.index(ChatGPTPaletteValues.id(p)) == p);
            int[] palette = ChatGPTPaletteValues.colors(p);
            Set<Integer> distinct = new HashSet<>();
            for (int role = 0; role < 4; role++) {
                int color = palette[role];
                require(distinct.add(color));
                require((color >>> 24) == 255 && color != 0xFF000000);
                require(ChatGPTPaletteValues.color(p, baseline[role]) == color);
                require(ChatGPTPaletteValues.builderColor(p, Integer.toUnsignedLong(baseline[role]))
                        == Integer.toUnsignedLong(color));
                cases += 4;
            }
            for (int unchanged : new int[] {0xFF000000, 0xFFFA70AB, 0xFF1ABC9C, 0xFF38BDF8, 0xFFFFFFFF, 0xFFB91C1C, 0x00000000}) {
                require(ChatGPTPaletteValues.color(p, unchanged) == unchanged);
                require(ChatGPTPaletteValues.builderColor(p, Integer.toUnsignedLong(unchanged))
                        == Integer.toUnsignedLong(unchanged));
                cases += 2;
            }
            require(ChatGPTPaletteValues.sidebarColor(p, ((long) palette[1]) << 32) == 0xFF00000000000000L);
            require(ChatGPTPaletteValues.sidebarColor(p, 0xFFFFFFFF00000000L) == 0xFFFFFFFF00000000L);
            require(ChatGPTPaletteValues.sidebarColor(p, 0L) == 0L);
            require(ChatGPTPaletteValues.sidebarColor(p, 0xFFFA70AB00000000L) == 0xFFFA70AB00000000L);
            require(ChatGPTPaletteValues.sidebarColor(p, 0xFF1ABC9C00000000L) == 0xFF1ABC9C00000000L);
            cases += 5;
        }
        require(ChatGPTPaletteValues.index("invalid") == 0);
        require(ChatGPTPaletteValues.index(null) == 0);
        require(ChatGPTPaletteValues.color(999, baseline[0]) == baseline[0]);
        System.out.println("ChatGPT palette checks passed: " + (cases + 3));
    }
}
