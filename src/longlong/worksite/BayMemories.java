package longlong.worksite;

import java.util.List;
import java.util.Set;
import longlong.worksite.ShoreArt.Canvas;
import longlong.worksite.ShoreArt.Hit;

import static java.lang.Math.*;
import static longlong.worksite.ShoreArt.mix;
import static longlong.worksite.ShoreArt.wave;

/** Keeps the cove's clickable landmarks and the things drawn on them together. */
final class BayMemories {
    private static final int INK = 0x130e24, TIMBER = 0x51252a, COPPER = 0xc05e32;
    private static final int GOLD = 0xffac43, LIGHT = 0xffefa9;
    private final Set<String> kinds;
    private final List<String> machines;
    private final String idea;
    private final double day;

    BayMemories(Set<String> kinds, List<String> machines, String idea, double day) {
        this.kinds = kinds;
        this.machines = machines;
        this.idea = idea;
        this.day = day;
    }

    static Hit landmark(String id, String kind) {
        return switch (kind) {
            case "meet" -> new Hit(id, 149, 111, 40, 40);
            case "emerald" -> new Hit(id, 211, 113, 14, 15);
            case "shop" -> new Hit(id, 293, 119, 34, 30);
            case "sale" -> new Hit(id, 327, 129, 15, 17);
            case "lights" -> new Hit(id, 225, 101, 41, 29);
            case "nether" -> new Hit(id, 97, 93, 18, 29);
            case "end" -> new Hit(id, 4, 29, 32, 25);
            case "dragon" -> new Hit(id, 101, 30, 45, 28);
            case "steel" -> new Hit(id, 1, 61, 24, 35);
            case "line" -> new Hit(id, 4, 122, 40, 13);
            case "machine" -> new Hit(id, 1, 96, 26, 26);
            case "relay" -> new Hit(id, 299, 172, 26, 30);
            case "travel" -> new Hit(id, 76, 101, 20, 25);
            case "dream" -> new Hit(id, 107, 5, 29, 18);
            case "home" -> new Hit(id, 275, 37, 92, 78);
            case "star" -> new Hit(id, 179, 7, 18, 19);
            case "perfect" -> new Hit(id, 6, 3, 40, 18);
            case "photo" -> new Hit(id, 123, 117, 16, 19);
            case "skill" -> new Hit(id, 24, 173, 24, 19);
            case "garden" -> new Hit(id, 343, 116, 38, 26);
            case "story" -> new Hit(id, 204, 177, 16, 21);
            default -> null;
        };
    }

    // No selectable facts here. These are exclusions for user illustrations;
    // their layout must not shift with weather, lunar phase or background motion.
    static void reserve(List<Hit> occupied, Set<String> kinds) {
        occupied.add(new Hit("", 174, 3, 28, 27));
        occupied.add(new Hit("", 52, 1, 43, 88));
        occupied.add(new Hit("", 153, 86, 48, 16));
        if (kinds.contains("travel")) occupied.add(new Hit("", 38, 79, 13, 25));
        if (kinds.contains("home")) occupied.add(new Hit("", 229, 66, 47, 46));
        else occupied.add(new Hit("", 291, 82, 65, 32));
    }

    static int penalty(int x, int y, int w, int h) {
        if (y < 137 && x + w > 202 && x < 363) return 10000;
        if (y + h > 119 && y < 200 && x < 96 && x + w > 56) return 8000;
        return 0;
    }

    static Hit lantern(List<Hit> occupied, String id) {
        for (int i = 0; i < 43; i++) {
            int x = 96 + (i * 73 % 175), y = 163 + (i * 41 % 34);
            if (occupied.stream().noneMatch(b -> x < b.x() + b.w() + 6 && x + 15 > b.x()
                    && y < b.y() + b.h() + 5 && y + 14 > b.y())) return new Hit(id, x, y, 9, 9);
        }
        return null;
    }

    void draw(Canvas c, int f) {
        if (kinds.contains("steel") || kinds.contains("line") || kinds.contains("machine")) mill(c, f);
        if (kinds.contains("nether")) portal(c, f);
        if (kinds.contains("shop")) stall(c);
        if (kinds.contains("sale")) parcel(c);
        if (kinds.contains("garden")) garden(c, f);
        if (kinds.contains("skill")) journal(c);
        if (kinds.contains("photo")) photograph(c);
        if (kinds.contains("story")) message(c, f);
        if (kinds.contains("relay")) miniature(c, f);
        if (kinds.contains("end")) island(c, f);
        if (kinds.contains("dragon")) dragon(c, f);
        if (kinds.contains("dream")) plane(c, f);
        if (kinds.contains("perfect")) constellation(c, f);
        if (kinds.contains("lights")) {
            lantern(c, 230, 125, f);
            lantern(c, 245, 118, f + 6);
            lantern(c, 260, 105, f + 12);
            BayScene.shimmer(c, 231, 158, 26, GOLD, f, .55);
        }
        if (kinds.contains("emerald")) {
            c.oval(218, 127, 6, 1, INK);
            c.glow(218, 122, 13, 10, 0x0fff95, .43);
            for (int i = -5; i <= 5; i++) {
                int w = min(5, 8 - abs(i));
                c.box(218 - w, 121 + i, w * 2 + 1, 1, 0x09282e);
                c.box(219 - w, 121 + i, w * 2 - 1, 1, i < -2 ? 0xadffbb : 0x029665);
                c.box(219 - w, 121 + i, w, 1, i < 3 ? 0x61ff9e : 0x2ccf72);
            }
            c.box(216, 119, 5, 4, 0x13e974);
            c.star(216, 118, 1 + wave(f, 1), 0xe0ffe9);
        }
    }

    private static void lantern(Canvas c, int x, int y, int f) {
        c.box(x - 3, y - 3, 7, 8, INK);
        c.box(x - 4, y - 4, 9, 2, TIMBER);
        c.box(x - 2, y - 5, 5, 1, COPPER);
        c.glow(x, y, 13, 13, 0xff9614, .47 + wave(f, 7) * .01);
        c.box(x - 2, y - 2, 5, 6, 0xff8925);
        c.box(x - 1, y - 2, 3, 5, LIGHT);
        c.box(x, y - 1, 1, 3, 0xffffff);
        c.box(x - 3, y + 4, 6, 1, TIMBER);
    }

    private int light(int night, int noon) {
        return mix(night, noon, day);
    }

    private static void beam(Canvas c, int x, int y, int w) {
        c.box(x, y, w, 4, INK);
        c.box(x, y, w - 1, 3, TIMBER);
        c.box(x, y, w - 1, 1, COPPER);
        c.box(x + 1, y, w / 3, 1, GOLD);
        c.dot(x + 2, y + 2, INK);
        c.dot(x + w - 3, y + 2, INK);
    }

    private static void stall(Canvas c) {
        // A little timber counter on the grass ledge below the rose boxes.
        c.oval(310, 147, 18, 2, 0x1c1728);
        c.box(296, 126, 28, 20, INK);
        for (int x = 297; x < 324; x += 6) {
            c.box(x, 140, 5, 6, TIMBER);
            c.box(x, 141, 1, 4, COPPER);
        }
        for (int x = 297; x <= 321; x += 24) {
            c.box(x, 128, 2, 12, TIMBER);
            c.box(x, 128, 1, 12, COPPER);
        }
        c.glow(310, 135, 15, 10, 0xff8c1a, .34);
        for (int i = 0; i < 6; i++) {
            int x = 300 + i * 3, y = 135 - i % 3;
            c.box(x, y, 3, 138 - y, i % 3 == 0 ? 0xf44d37 : i % 3 == 1 ? 0x8cc565 : GOLD);
            c.dot(x + 1, y, LIGHT);
        }
        for (int j = 0; j < 11; j++) {
            int w = 12 + min(5, j / 2);
            c.box(309 - w, 119 + j, 2 * w + 2, 2, INK);
            for (int i = -w; i <= w; i++) {
                int stripe = (i + w) * 7 / (2 * w + 1);
                int color = stripe % 2 == 0 ? 0xc2372b : 0xffd689;
                if (j < 2) color = stripe % 2 == 0 ? 0xff8353 : LIGHT;
                if (j >= 8) color = stripe % 2 == 0 ? 0x87202a : 0xba7043;
                c.dot(309 + i, 119 + j, color);
            }
        }
        beam(c, 294, 138, 32);
        c.box(306, 142, 8, 3, COPPER);
        c.box(307, 142, 6, 1, GOLD);
    }

    private static void parcel(Canvas c) {
        c.oval(334, 145, 8, 1, INK);
        c.box(328, 134, 13, 11, INK);
        c.box(329, 135, 11, 8, COPPER);
        c.box(329, 137, 11, 2, TIMBER);
        c.box(329, 135, 11, 1, GOLD);
        c.box(333, 135, 2, 8, LIGHT);
        c.line(334, 134, 331, 131, GOLD);
        c.line(334, 134, 337, 131, GOLD);
        c.box(337, 141, 4, 3, GOLD);
        c.box(337, 141, 4, 1, LIGHT);
    }

    private static void garden(Canvas c, int f) {
        for (int x = 344; x < 380; x += 5) {
            c.box(x, 126, 3, 14, TIMBER);
            c.box(x, 126, 2, 12, 0xefaf6e);
            c.dot(x, 125, LIGHT);
        }
        beam(c, 343, 130, 38);
        c.oval(362, 139, 19, 3, 0x152c30);
        for (int i = 0; i < 15; i++) {
            int x = 345 + i * 13 % 34, y = 119 + i * 11 % 17;
            int u = x + wave(i + f, 1);
            c.line(x, 139, u, y, 0x38752d);
            c.box(u - 2, y + 3, 3, 2, 0x94b934);
            c.oval(u, y, 2, 2, i % 3 == 0 ? GOLD : i % 3 == 1 ? 0xec4563 : 0xffc3ac);
            c.dot(u, y, LIGHT);
        }
    }

    private static void journal(Canvas c) {
        c.oval(36, 190, 13, 2, INK);
        for (int i = -11; i <= 11; i++) {
            int y = 178 + (abs(i) <= 2 ? 2 : abs(i) >= 9 ? 1 : 0);
            c.box(36 + i, y, 1, 11, TIMBER);
            c.box(36 + i, y, 1, 9, i > 0 ? 0xf1b46d : LIGHT);
            if (abs(i) > 1 && abs(i) < 9) {
                c.dot(36 + i, y + 2, 0xba6c49);
                c.dot(36 + i, y + 4, 0xba6c49);
                if (abs(i) < 6) c.dot(36 + i, y + 6, 0xba6c49);
            }
        }
        c.box(36, 180, 1, 12, 0xc82b27);
        c.line(43, 181, 49, 170, TIMBER);
        c.line(44, 178, 48, 171, 0x98dde0);
        c.line(46, 178, 49, 171, LIGHT);
    }

    private static void photograph(Canvas c) {
        c.line(124, 135, 131, 117, TIMBER);
        c.line(136, 135, 131, 117, TIMBER);
        c.box(123, 119, 16, 13, INK);
        c.box(124, 120, 14, 11, LIGHT);
        c.box(125, 121, 12, 8, 0x5192c4);
        c.box(125, 126, 12, 3, 0x1e4b78);
        c.oval(134, 123, 1, 1, GOLD);
        c.line(125, 126, 128, 123, 0x263858);
        c.line(128, 123, 132, 126, 0x263858);
        c.box(133, 127, 2, 1, LIGHT);
    }

    private static void message(Canvas c, int f) {
        int y = 180 + wave(f, 1);
        c.glow(212, y + 10, 13, 9, 0x2ee0d5, .26);
        c.oval(212, y + 14, 7, 1, 0x0f2646);
        c.box(210, y, 5, 5, TIMBER);
        c.box(210, y, 5, 2, GOLD);
        c.box(207, y + 4, 10, 10, 0x09475e);
        c.box(208, y + 4, 8, 9, 0x25aba5);
        c.box(210, y + 6, 5, 6, 0xf6c27b);
        c.box(211, y + 6, 3, 4, LIGHT);
        c.box(209, y + 5, 1, 4, 0x94ffcb);
        c.stripe(205, y + 14, 9, 0x99ffe4, .78);
        c.stripe(209 + wave(f, 2), y + 16, 8, 0x51edee, .62);
    }

    private void mill(Canvas c, int f) {
        boolean steel = kinds.contains("steel");
        if (steel) {
            BayScene.plume(c, 9, 60, f, light(0x99869a, 0xc4b8ba), false);
            c.box(5, 62, 8, 27, INK);
            c.box(6, 62, 5, 24, TIMBER);
            for (int y = 63; y < 82; y += 4) {
                c.box(6, y, 6, 1, 0x883832);
                c.box(6, y, 2, 2, COPPER);
            }
            beam(c, 4, 60, 11);
            c.box(0, 85, 23, 35, INK);
            for (int x = 0; x < 25; x++) {
                int y = 76 + abs(x - 12) * 2 / 3;
                c.box(x, y, 1, 90 - y, TIMBER);
                c.box(x, y - 2, 1, 3, INK);
                c.dot(x, y - 2, x < 12 ? GOLD : COPPER);
                if (x % 4 == 1) c.box(x, 86, 1, 27, 0x743733);
            }
            c.oval(12, 89, 7, 6, INK);
            c.oval(12, 90, 5, 5, 0xfc5f21);
            c.oval(12, 92, 4, 3, GOLD);
            c.oval(12, 93, 3, 2, LIGHT);
            for (int x = 9; x < 17; x += 3) c.box(x, 86, 1, 9, TIMBER);
            c.glow(12, 91, 13, 12, 0xff8921, .28 + .09 * sin(.72 * f));
            BayScene.shimmer(c, 12, 121, 23, 0xff9e38, f, .57);
        }
        if (kinds.contains("machine")) {
            beam(c, 0, 95, 26);
            c.box(0, 98, 26, 23, INK);
            // A brass waterwheel and the actual learned stations share one mill.
            int count = min(4, machines.size());
            if (count < 4) {
                int r = count < 2 ? 9 : 5;
                int x = count == 0 ? 13 : 7, y = count < 2 ? 109 : 103;
                c.oval(x, y, r, r, COPPER);
                c.oval(x, y, r - 2, r - 2, 0x263145);
                for (int j = 0; j < 8; j++) {
                    double a = f * .087 + j * PI / 4;
                    int u = x + (int) round(cos(a) * r), v = y + (int) round(sin(a) * r);
                    c.line(x, y, u, v, 0xe0833f);
                    c.box(u - 1, v - 1, 3, 2, 0xffba60);
                }
                c.oval(x, y, 3, 3, TIMBER);
                c.oval(x, y, 1, 1, LIGHT);
            }
            for (int i = 0; i < count; i++)
                station(c, 14 - i % 2 * 12, 109 - i / 2 * 11, f, machines.get(i));
            beam(c, 0, 119, 28);
        }
        if (kinds.contains("line")) {
            for (int x = 6; x <= 40; x += 17) {
                c.box(x, 126, 4, 10, INK);
                c.box(x, 129, 1, 6, COPPER);
                BayScene.shimmer(c, x, 136, 10, COPPER, f, .47);
            }
            c.box(0, 126, 46, 6, INK);
            c.box(0, 126, 46, 1, GOLD);
            for (int x = 2; x < 46; x += 6) {
                c.oval(x, 129, 2, 2, 0x516079);
                c.dot(x + wave(f * 3, 1), 129, 0xb9d3d2);
            }
            for (int i = 0; i < 3; i++) {
                int x = 2 + floorMod(f + i * 13, 39);
                c.box(x, 122, 7, 4, INK);
                c.box(x + 1, 122, 5, 3, 0x8a9ab2);
                c.box(x + 1, 122, 4, 1, 0xe6ffff);
            }
        }
    }

    private static void station(Canvas c, int x, int y, int f, String key) {
        String name = key.toLowerCase(java.util.Locale.ROOT);
        c.box(x, y, 11, 11, INK);
        c.box(x, y, 10, 2, 0x6b8192);
        c.box(x + 1, y, 6, 1, 0xc0ceca);
        if (name.contains("infus") || name.contains("灌注")) {
            c.box(x + 3, y + 3, 5, 6, 0x067b72);
            c.box(x + 4, y + 4, 2, 4, 0x36ffd1);
        } else if (name.contains("furnace") || name.contains("炉")) {
            c.oval(x + 5, y + 6, 3, 2, 0xff6f1c);
            c.dot(x + 5, y + 6, LIGHT);
        } else if (name.contains("crush") || name.contains("粉碎")) {
            for (int i = 0; i < 3; i++) c.box(x + 1 + i * 3, y + 3, 2, 4 + wave(f + 3 * i, 1), 0x8db8c5);
        } else {
            c.box(x + 2, y + 3, 7, 4, 0x557dec);
        }
        c.dot(x + 2 + floorMod(f, 7), y + 8, LIGHT);
    }

    private static void portal(Canvas c, int f) {
        c.oval(106, 120, 12, 2, 0x252448);
        c.oval(106, 119, 10, 2, 0x595976);
        c.box(98, 95, 16, 24, 0x100e23);
        for (int y = 95; y < 119; y += 4) {
            c.box(99, y, 2, 3, 0x392452);
            c.box(111, y + 1, 2, 2, 0x291d38);
        }
        c.box(101, 98, 10, 18, 0xd564fa);
        c.box(102, 99, 8, 16, 0x6930ae);
        c.glow(105, 107, 15, 19, 0xc355ff, .38 + wave(f, 1) * .08);
        for (int i = 0; i < 16; i++)
            c.tint(100 + i * 5 % 12, 115 - floorMod(f + i * 7, 19), 0xffa9fe, .81);
        BayScene.shimmer(c, 106, 123, 25, 0xcb50ff, f, .77);
    }

    private void miniature(Canvas c, int f) {
        // A souvenir on the rock in the foreground, not a second building.
        c.oval(312, 199, 14, 2, INK);
        beam(c, 300, 195, 24);
        c.box(309, 187, 6, 8, TIMBER);
        c.box(310, 188, 2, 7, COPPER);
        switch (idea) {
            case "FISH" -> {
                for (int i = -5; i <= 5; i++) {
                    c.box(300, 186 + i, 8 - abs(i), 1, 0x138fa6);
                    c.dot(300, 186 + i, 0xa4eccc);
                }
                c.oval(314, 186, 9, 6, 0x136889);
                c.oval(314, 185, 8, 5, 0x41badd);
                c.box(311, 189, 9, 2, 0xbffaf5);
                c.box(318, 184, 2, 2, INK);
                c.line(312, 186, 310, 188, GOLD);
                c.dot(314, 182, 0xe2ffee);
            }
            case "GATE" -> {
                for (int x = 303; x <= 317; x += 14) {
                    c.box(x, 180, 5, 15, 0x148f94);
                    c.box(x, 180, 3, 13, LIGHT);
                    c.box(x, 188, 5, 3, 0x2bc6c5);
                }
                beam(c, 300, 177, 24);
                c.box(310, 178, 4, 4, 0x80fbec);
            }
            case "BLOOM" -> {
                c.box(311, 175, 3, 18, 0x9cce42);
                c.oval(312, 182, 9, 3, 0x95d259);
                c.oval(312, 182, 3, 7, 0xbaef75);
                c.oval(312, 182, 4, 3, 0xff6b82);
                c.oval(312, 182, 2, 2, LIGHT);
            }
            case "BEACON" -> {
                c.box(308, 181, 8, 14, 0x128890);
                c.box(309, 180, 4, 14, 0x61dfce);
                c.box(304, 179, 16, 4, 0x27b9b5);
                c.box(309, 174, 6, 6, LIGHT);
                c.glow(312, 177, 14, 13, 0x97ffed, .51);
                c.star(312, 176, 3 + wave(f, 1), 0xdaffdb);
            }
            default -> {
                c.line(302, 188, 312, 178, GOLD);
                c.line(312, 178, 322, 188, GOLD);
                c.box(305, 187, 14, 8, COPPER);
                c.box(310, 188, 4, 5, LIGHT);
            }
        }
    }

    private static void island(Canvas c, int f) {
        int y = 44 + wave(f / 2, 1);
        for (int j = 0; j < 10; j++) {
            int w = 15 - (j * 3) / 2;
            c.box(20 - w, y + j, w * 2, 1, j < 2 ? 0xffdc91 : j < 4 ? 0xb08476 : 0x49325c);
            c.box(20, y + j, w, 1, j < 2 ? 0xd6a26e : 0x291942);
        }
        for (int i = -1; i <= 1; i++) {
            int x = 19 + i * 9, h = i == 0 ? 11 : 5;
            c.box(x, y - h, 4, h + 1, INK);
            c.box(x, y - h, 1, h, 0x69417b);
            c.glow(x + 1, y - h, 7, 7, 0xe358ff, .47);
            c.star(x + 1, y - h - 2, 1, 0xff9dff);
        }
    }

    private static void dragon(Canvas c, int f) {
        int y = 47 + wave(f, 2);
        c.line(103, y - 5, 121, y, INK);
        c.line(110, y - 3, 123, y + 2, INK);
        c.box(119, y - 2, 16, 5, INK);
        c.box(134, y - 6, 8, 7, INK);
        c.box(140, y - 3, 5, 3, INK);
        c.line(136, y - 4, 132, y - 9, INK);
        c.box(139, y - 5, 2, 1, 0xff8ff1);
        int lift = 10 + wave(f * 2, 5);
        for (int i = 0; i < 18; i++) {
            int top = y - lift + abs(i - 10) / 2 + i % 5 / 2;
            c.line(125 + i / 4, y, 109 + i, top, i % 5 == 0 ? 0x795393 : INK);
            c.dot(109 + i, top, 0xa66cbe);
        }
        c.line(126, y, 121, y + 5, INK);
        c.line(132, y, 130, y + 6, INK);
    }

    private static void plane(Canvas c, int f) {
        int y = 15 + wave(f, 2);
        for (int i = 0; i < 25; i++) {
            c.box(109 + i, y - i / 3, 1, 1 + (24 - i) / 5, LIGHT);
            c.box(117 + i * 2 / 3, y + 1 - i / 3, 1, 1 + (24 - i) / 4, 0xe5985a);
        }
        c.line(116, y + 4, 132, y - 7, 0xae6752);
        c.star(108, y + 5, 1, LIGHT);
    }

    private static void constellation(Canvas c, int f) {
        int last = 15;
        for (int i = 0; i < 6; i++) {
            int x = 8 + i * 7, y = switch (i) {
                case 1, 3 -> 8;
                case 2, 4 -> 12;
                default -> 16;
            };
            if (i > 0) c.line(x - 7, last, x, y, 0xad92dc);
            c.glow(x, y, 7, 7, 0xad67f9, .49);
            c.star(x, y, 1 + wave(f + i, 1), 0xffd7ff);
            last = y;
        }
    }
}
