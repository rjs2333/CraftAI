package longlong.worksite;

import java.util.Random;
import longlong.worksite.ShoreArt.Canvas;
import static java.lang.Math.*;
import static longlong.worksite.ShoreArt.mix;

/** Alternate backdrops share the journal's two landing points, not its coastal horizon. */
final class ShoreWorlds {
    private final String theme;
    private final double day, dusk;
    private final int seed;
    private static final int PALE = 0xffeabd, DARK = 0x191331;

    ShoreWorlds(String theme, double day, double dusk, int seed) {
        this.theme = theme;
        this.day = day;
        this.dusk = dusk;
        this.seed = seed;
    }

    private int light(int night, int noon) { return mix(night, noon, day); }

    private void sky(Canvas c, int top, int horizon, int bottom, int y) {
        for (int i = 0; i < 216; i++)
            c.box(0, i, 384, 1, i < y ? mix(top, horizon, i / (double)y)
                    : mix(horizon, bottom, (i - y) / (216. - y)));
    }

    private void stars(Canvas c, int ceiling, double strength) {
        Random r = new Random(seed);
        for (int i = 0; i < 420; i++) {
            int x = r.nextInt(384), y = r.nextInt(ceiling);
            if (i % 32 == 0 && strength > .55) c.star(x, y, 1 + r.nextInt(2), PALE);
            else c.tint(x, y, i % 2 == 0 ? PALE : 0xc1ecff, strength * r.nextDouble());
        }
    }

    void backdrop(Canvas c, Canvas land) {
        Random r = new Random(234);
        switch (theme) {
            case "nether" -> nether(c, r);
            case "end", "city" -> skylands(c, r, theme.equals("city"));
            case "reef" -> reef(c, r);
            case "village" -> village(c, r);
            case "cave" -> cave(c, r);
            case "aurora" -> snow(c, r);
        }
        // Reserve the two headlands for actual milestones. Their undersides belong
        // to the local geology: suspended rock, ice shelves, sand or basalt.
        int rock = switch (theme) {
            case "nether" -> 0x36152b;
            case "reef" -> 0x066777;
            case "village" -> 0x736137;
            case "cave" -> 0x292254;
            case "aurora" -> 0x5394bc;
            default -> 0x5b4278;
        };
        int lip = switch (theme) {
            case "nether" -> 0xd33037;
            case "reef" -> 0x6ad7aa;
            case "village" -> 0xd49d36;
            case "cave" -> 0x7b62ba;
            case "aurora" -> 0xf1ffff;
            default -> 0xe9d59b;
        };
        for (int side = 0; side < 2; side++) {
            int start = side == 0 ? 0 : 273;
            for (int i = 0; i < 120; i += 3) {
                int x = start + i, y = side == 0 ? 137 : 122 + max(0, 30 - i) / 2;
                int h = 8 + r.nextInt(9) + (int) (sin(i * PI / 120) * (clouds() ? 31 : 11));
                land.box(x, y, 3, h, mix(rock, DARK, r.nextDouble() * .4));
                land.box(x, y, 3, h / 2, mix(rock, lip, .12));
                land.box(x, y, 3, r.nextInt(3, 7), lip);
                land.box(x, y, 3, 1, mix(lip, 0xffffff, .52));
            }
        }
        if (theme.equals("village")) {
            for (int i = 0; i < 570; i++) {
                int x = r.nextInt(384);
                if (x > 111 && x < 282) continue;
                int y = (x < 112 ? 142 : 129) + r.nextInt(29);
                land.box(x, y, 1, 9, 0xe2a240);
                land.box(x - 1, y, 2, 3, 0xffcf69);
            }
        }
        if (theme.equals("reef")) {
            coral(land, 5, 138, 32, 0xff6865);
            coral(land, 370, 123, 38, 0xffab43);
        }
        if (theme.equals("nether")) {
            fungus(land, 14, 137, 39);
            fungus(land, 371, 122, 54);
        }
        if (theme.equals("aurora")) {
            fir(land, 7, 137, 75);
            fir(land, 372, 122, 70);
            fir(land, 354, 122, 47);
        }
        if (clouds()) {
            chorus(land, 10, 137, 45);
            chorus(land, 366, 122, 38);
        }
    }

    boolean clouds() { return theme.equals("city") || theme.equals("end"); }

    private void nether(Canvas c, Random r) {
        sky(c, light(0x220d26, 0x5d1026), light(0xe53a26, 0xff8542), 0x6c1023, 121);
        c.glow(183, 103, 100, 77, 0xffbf48, .5);
        for (int x = 0; x < 384; x += 4) {
            int h = (int) (19 + 13 * sin(x * .035) + 12 * cos(x * .08)) + r.nextInt(15);
            c.box(x, 121 - h, 4, h, 0x852233);
            int depth = (int) (7 + 38 * pow(abs(x - 192) / 192., 2) + r.nextInt(12));
            c.box(x, 0, 4, depth + r.nextInt(10), 0x6b1b31);
            c.box(x, 0, 4, depth, 0x33132a);
            if (r.nextInt(4) == 0) c.box(x, depth, 1, r.nextInt(24), 0x832135);
        }
        for (int x = 0; x < 384; x += 28) {
            int y = 66 + x / 16;
            c.box(x, y, 28, 7, 0x49172a);
            c.box(x, y - 2, 28, 2, 0xb14032);
            c.box(x, y, 6, 121 - y, 0x49172a);
            for (int j = 0; j < 6; j++) c.box(x + j, y - 4, 2, 4, 0x49172a);
            for (int j = 0; j < 5; j++) c.box(x + 6 + j * 4, y + 7, 4, abs(2 - j) * 3, 0x49172a);
        }
        for (int x : new int[]{46, 158, 298}) {
            int y = 28 + x / 7;
            c.box(x, y, 25, 121 - y, 0x42182b);
            c.box(x - 3, y, 31, 6, 0x29142a);
            for (int i = 0; i < 4; i++) c.box(x + 2 + i * 6, y + 9, 3, 9, 0xff7829);
        }
        for (int y = 121; y < 216; y++) {
            int bank = (int) (110 + sin(y * .091) * 49 + cos(y * .19) * 9);
            c.box(0, y, bank, 1, 0x4b182c);
            c.box(bank, y, 5, 1, 0xff9f2e);
            int right = (int) (301 + sin(y * .13) * 60);
            c.box(right, y, 384 - right, 1, 0x36152b);
            c.box(right, y, 6, 1, 0xd3391e);
            c.stripe(bank + 7, y, right - bank - 9, 0xff5b10, .6);
        }
        for (int x : new int[]{98, 216, 331}) {
            c.box(x, 0, 11, 123, 0xf64518);
            c.box(x + 2, 0, 5, 123, 0xff9326);
            c.glow(x, 118, 38, 26, 0xff9e14, .7);
        }
        for (int i = 0; i < 220; i++) {
            int x = r.nextInt(384), y = r.nextInt(125, 216);
            c.stripe(x, y, r.nextInt(2, 18), x > 140 && x < 250 ? 0xffc13c : 0xbb3232, .41);
        }
        fungus(c, 45, 205, 35);
        fungus(c, 356, 207, 48);
        fungus(c, 332, 208, 26);
    }

    private void fungus(Canvas c, int x, int base, int h) {
        c.box(x - 4, base - h, 8, h, 0x571732);
        c.box(x - 3, base - h, 2, h, 0xa63845);
        for (int i = 0; i < 4; i++) {
            int w = h / 2 - 4 * i;
            c.box(x - w, base - h - 4 * i, w * 2, 5, i == 0 ? 0x941333 : 0xce1d39);
            if (w > 4) c.box(x + w - 6, base - h - 4 * i, 3, 3, 0xff9944);
        }
        c.glow(x, base - h + 5, 15, 9, 0xff702e, .65);
    }

    private void skylands(Canvas c, Random r, boolean city) {
        sky(c, light(0x100d2c, 0x452a71), city ? light(0x915ba7, 0xfdb7bf)
                : light(0x613c86, 0xc287c5), 0x100e2b, 126);
        stars(c, 216, .92);
        int moon = city ? 90 : 210;
        c.glow(moon, 51, 86, 77, 0xf4aaff, .47);
        c.oval(moon, 51, 29, 29, 0xffebbe);
        c.oval(moon - 5, 48, 27, 27, light(0x372052, 0xa869ad));
        for (int i = 0; i < 23; i++) {
            int x = r.nextInt(384), y = r.nextInt(61, 215), w = r.nextInt(6, 23);
            for (int j = 0; j < w / 2; j++) c.box(x - w + j, y + j, 2 * (w - j), 1, 0x69457e);
            c.box(x - w, y, w * 2, 1, 0xc27abb);
        }
        if (city) {
            for (int i = 0; i < 4; i++) {
                int x = 114 + i * 47, y = 107 - (i % 3) * 16;
                c.box(x, y, 49, 5, 0x543162);
                c.box(x, y, 49, 1, 0xffc690);
                tower(c, x, 131, i == 2 ? 5 : 2 + i % 2);
            }
            floating(c, 191, 129, 80, r);
            tower(c, 326, 100, 3);
            floating(c, 326, 99, 32, r);
        } else {
            floating(c, 118, 91, 51, r);
            floating(c, 290, 91, 46, r);
            floating(c, 213, 128, 36, r);
            for (int i = 0; i < 5; i++) {
                int x = 86 + i * 16, y = 36 + i * 8;
                c.box(x, y, 9, 91 - y, DARK);
                c.box(x, y, 2, 91 - y, 0x53316b);
                c.glow(x + 4, y - 5, 12, 12, 0xf376ff, .6);
                c.star(x + 4, y - 5, 3, 0xf1a2ff);
            }
            chorus(c, 291, 91, 51);
            chorus(c, 316, 91, 28);
            chorus(c, 216, 128, 22);
        }
    }

    private void floating(Canvas c, int x, int y, int w, Random r) {
        for (int i = -w; i < w; i += 3) {
            int h = 3 + (w - abs(i)) / 2 + r.nextInt(7);
            c.box(x + i, y, 3, h, mix(0x332047, 0xaa6396, r.nextDouble() * .5));
            c.box(x + i, y, 3, h / 3, 0xb58985);
            c.box(x + i, y, 3, 3, 0xffdf9e);
        }
    }

    private void chorus(Canvas c, int x, int y, int h) {
        c.box(x - 2, y - h, 5, h, 0x3f2054);
        for (int i = 0; i < 3; i++) {
            int dx = x + (i - 1) * 10, top = y - h + (i == 1 ? 0 : 8 + i * 3);
            c.box(min(x, dx), top + 7, 12, 4, 0x4d245c);
            c.box(dx, top, 4, 11, 0x6b346c);
            c.box(dx - 2, top - 5, 8, 7, 0xd574cc);
            c.box(dx - 1, top - 5, 5, 2, PALE);
        }
    }

    private void tower(Canvas c, int x, int base, int floors) {
        c.box(x - 7, base - 21 * floors, 14, 21 * floors, 0x492b66);
        for (int i = 1; i <= floors; i++) {
            int y = base - 21 * i;
            c.box(x - 12, y, 24, 15, 0x834982);
            c.box(x - 10, y, 11, 14, 0xcd82ab);
            for (int j = -8; j <= 8; j += 5) c.box(x + j, y + 6, 3, 5, 0xffe4a3);
            for (int j = 0; j < 5; j++) {
                int w = 16 - j * 3;
                c.box(x - w, y - 2 * j, w * 2, 2, j == 0 ? 0xffc0a9 : 0x34204d);
            }
            c.box(x, y - 13, 1, 6, PALE);
            c.glow(x, y + 8, 15, 9, 0xff863e, .39);
        }
    }

    private void reef(Canvas c, Random r) {
        sky(c, light(0x237fa3, 0xbfffe2), light(0x11416c, 0x0a9db6), 0x041935, 82);
        c.glow(146, 0, 132, 93, 0xf5ffbc, .41);
        for (int i = 0; i < 90; i++) {
            int x = r.nextInt(384), y = r.nextInt(185, 228) - (int) (pow(abs(x - 192) / 190., 2) * 85);
            c.oval(x, y, 30, 15, 0x0a5268);
            c.box(x - 25, y, 51, 81, 0x093553);
        }
        for (int i = 0; i < 59; i++) {
            int x = r.nextInt(384), y = r.nextInt(181, 225);
            coral(c, x, y, r.nextInt(12, 39), switch (i % 4) {
                case 0 -> 0xfa6763;
                case 1 -> 0xecaa43;
                case 2 -> 0x905bbb;
                default -> 0x129b88;
            });
        }
        for (int i = 0; i < 70; i++) c.oval(r.nextInt(384), r.nextInt(211, 226), 14, 10, 0x052038);
    }

    private void coral(Canvas c, int x, int y, int h, int color) {
        c.box(x, y - h, 3, h, color);
        for (int i : new int[]{-2, -1, 1, 2}) {
            int dx = x + i * 5, top = y - h + floorMod(x + i * 7, 12);
            int fork = top + max(3, (y - top) / 2);
            c.box(dx, top, 3, fork - top, color);
            c.box(min(x, dx), fork, abs(x - dx) + 3, 3, color);
            c.box(dx, top, 2, 3, mix(PALE, color, .3));
            c.dot(dx + 2, top + 1, PALE);
        }
    }

    private void village(Canvas c, Random r) {
        sky(c, light(0x211e47, 0x459ec3), mix(light(0xd48b69, 0xffefb4), 0xff8044, dusk), 0x412342, 102);
        stars(c, 96, 1 - day);
        c.glow(111, 57, 69, 63, 0xffca70, .49);
        c.oval(111, 57, 18, 18, PALE);
        for (int x = 0; x < 384; x++) {
            int y = 84 + (int)(13 * sin(x * .032));
            c.box(x, y, 1, 100, light(0x373851, 0x528473));
            c.box(x, y + 13, 1, 106, light(0x5a533d, 0xa3ad43));
        }
        for (int x : new int[]{63, 95, 130, 236, 266, 294, 326}) {
            int y = 99 + x % 9;
            c.oval(x, y + 3, 20, 5, 0x536435);
            c.box(x - 12, y - 14, 25, 16, 0xe3b376);
            c.box(x - 8, y - 11, 6, 7, 0x8a4530);
            c.box(x - 7, y - 10, 4, 5, 0xffec81);
            c.box(x + 3, y - 10, 6, 12, 0x533341);
            for (int j = 0; j < 12; j++) c.box(x - 16 + j, y - 14 - j, 32 - j * 2, 1, j % 3 == 0 ? 0xb54c2b : 0x733036);
            c.glow(x - 6, y - 8, 12, 11, 0xffba37, .3);
        }
        for (int i = 0; i < 54; i++) {
            int w = 9 + i / 8;
            c.box(184 - w, 54 + i, w * 2, 1, 0xc99461);
            c.box(184 - w, 54 + i, w, 1, 0xf1dba2);
            if (i < 14) c.box(184 - i, 40 + i, 2 * i, 1, 0x943832);
        }
        c.box(180, 94, 8, 14, 0x512639);
        for (int y = 108; y < 216; y++) {
            int x = 184 + (int) (sin(y * .06) * 37), w = (y - 97) / 2;
            c.box(0, y, 384, 1, light(0x704131, 0xd88d31));
            c.box(x - w, y, w * 2, 1, light(0x376077, 0x4aadb2));
            c.stripe(x + r.nextInt(-w, w), y, 6, PALE, .52);
            for (int i = 0; i < 19; i++) {
                int u = r.nextInt(384);
                if (abs(u - x) < w) continue;
                int h = (y - 80) / 10;
                if ((int)((u - 184) * 40. / (y - 62)) % 9 == 0) continue;
                c.box(u, y - h, 1, h, light(0xb8783c, 0xf1ad34));
                c.box(u - 1, y - h, 2, h / 3, light(0xefad49, 0xffda6e));
            }
        }
    }

    private void cave(Canvas c, Random r) {
        sky(c, light(0x100d32, 0x163b6b), 0x4376aa, 0x10102e, 131);
        c.glow(189, 79, 89, 87, 0x93fff6, .31);
        stars(c, 126, 1);
        for (int i = 0; i < 920; i++) {
            int x = r.nextInt(384), y = (int) (180 - .61 * x + r.nextGaussian() * 12);
            c.tint(x, y, 0xf5bfef, r.nextDouble());
        }
        for (int layer = 0; layer < 3; layer++) {
            for (int x = 0; x < 384; x += 4) {
                int dist = abs(x - 180);
                int depth = (int)(pow(dist / 135., 3) * 115 + 10 * sin(x * .12)) + r.nextInt(12) + 10 - layer * 21;
                int color = switch (layer) { case 0 -> 0x403679; case 1 -> 0x28204d; default -> 0x120e30; };
                c.box(x, 0, 4, min(134, depth), color);
                if (depth > 0 && r.nextInt(4) == 1) c.box(x + 1, depth, 2, r.nextInt(23), color);
            }
        }
        for (int i = 0; i < 165; i++) {
            int y = r.nextInt(134, 216);
            c.stripe(r.nextInt(384), y, r.nextInt(3, 15), 0x7ddcf8, .23);
            c.stripe(192 + (int)(r.nextGaussian() * 17) + r.nextInt(18), y, r.nextInt(3, 14), 0x93efff, .29);
        }
        for (int x : new int[]{15, 49, 87, 282, 313, 356, 375, 61, 316}) {
            int y = x == 61 || x == 316 ? 223 : 138;
            for (int i = 0; i < 5; i++) {
                int h = r.nextInt(15, 66), base = x + i * 7 - 14, color = i % 2 == 0 ? 0x9264ff : 0x38ceed;
                for (int j = 0; j < h; j++) {
                    int w = min(6, 1 + (h - j) / 2), u = base + j * (i - 2) / 7;
                    c.box(u - w, y - j, 2 * w, 1, mix(color, DARK, .52));
                    c.box(u - w, y - j, w, 1, color);
                    c.dot(u - w, y - j, 0xe6f7ff);
                }
                c.glow(base + h * (i - 2) / 7, y - h, 18, 24, color, .54);
            }
        }
    }

    private void snow(Canvas c, Random r) {
        sky(c, light(0x071637, 0x3279ac), light(0x4690a5, 0xb7eaff), 0x19294a, 122);
        stars(c, 113, 1 - day);
        c.glow(262, 34, 37, 37, 0xdfeeff, .6);
        c.oval(262, 34, 10, 10, 0xf2ffff);
        for (int x = 0; x < 384; x++) {
            int height = 19 + r.nextInt(4);
            for (int peak = 14; peak < 419; peak += 57)
                height = max(height, 66 + (int)(15 * cos(peak * .046)) - abs(x - peak) + r.nextInt(4));
            c.box(x, 125 - height, 1, height, light(0x283d65, 0x537eaa));
            c.box(x, 125 - height, 1, max(0, height - 39 + r.nextInt(6)), light(0x9ab5cc, 0xffffff));
        }
        for (int i = 0; i < 92; i++) fir(c, r.nextInt(384), 128, r.nextInt(8, 35));
        for (int x = 0; x < 384; x++) {
            int y = 199 + (int)(12 * sin(x * .033) + 7 * cos(x * .023));
            c.box(x, y, 1, 40, light(0x8397bc, 0xd7ecfc));
            c.box(x, y, 1, 3, 0xd7f7ff);
        }
        fir(c, 26, 212, 48);
        fir(c, 351, 212, 58);
    }

    private void fir(Canvas c, int x, int y, int h) {
        for (int i = 0; i < h; i++) {
            int w = max(1, i / 4 - i % 8 / 2);
            c.box(x - w, y - h + i, 2 * w, 1, i % 8 < 2 ? 0xb6d8ec : 0x132744);
        }
    }

    void animate(Canvas c, int f) {
        Random r = new Random(seed);
        switch (theme) {
            case "nether" -> {
                for (int x : new int[]{98, 216, 331})
                    for (int j = 0; j < 12; j++)
                        c.box(x + r.nextInt(9), floorMod(j * 11 + f * 4, 121), 2, 9, 0xffc442);
                for (int i = 0; i < 168; i++) {
                    int x = r.nextInt(384), y = floorMod(r.nextInt(216) - f * (1 + i % 3), 216);
                    c.box(x + (int)(sin(y * .1) * 3), y, 1, 2, i % 2 == 0 ? 0xff7c32 : PALE);
                    if (y > 125 && x > 143 && x < 241) c.stripe(x, y, 10, 0xffd54a, .6);
                }
            }
            case "city", "end" -> {
                for (int i = 0; i < 30; i++) {
                    int x = floorMod(r.nextInt(464) + f / 2, 464) - 80, y = r.nextInt(135, 215);
                    for (int j = 0; j < 4; j++) c.stripe(x + j * 7, y - j, 70 - 12 * j, 0xffc5ff, .18);
                }
                for (int i = 0; i < 45; i++) {
                    int x = r.nextInt(384), y = floorMod(r.nextInt(216) - f, 216);
                    c.star(x, y, i % 7 == 0 ? 2 : 0, 0xff9afa);
                }
                if (theme.equals("city")) {
                    int x = 266 + (int)(sin(f * .03) * 65), y = 40 + (int)(cos(f * .12) * 4);
                    c.oval(x, y, 20, 7, 0xba538d);
                    c.box(x - 18, y - 3, 36, 3, 0xffbe7b);
                    c.line(x - 13, y + 4, x - 5, y + 14, DARK);
                    c.line(x + 13, y + 4, x + 5, y + 14, DARK);
                    c.box(x - 7, y + 12, 14, 5, DARK);
                    c.box(x - 4, y + 13, 8, 2, PALE);
                }
            }
            case "reef" -> {
                for (int i = 0; i < 9; i++) {
                    int x = i * 53 + (int)(8 * sin(f * .06 + i));
                    for (int y = 0; y < 155; y++) c.stripe(x - y / 2, y, 5 + y / 9, 0xefffc4, .17 - y * .001);
                }
                for (int i = 0; i < 21; i++) {
                    int x = floorMod(f * (1 + i % 2) + i * 49, 420) - 18;
                    int y = 26 + i * 31 % 115 + (int)(sin(f * .24 + i) * 4);
                    int color = i % 3 == 0 ? 0xffac37 : i % 2 == 0 ? 0x73fff4 : 0xfe6972;
                    c.oval(x, y, 6, 3, color);
                    c.box(x - 8, y - 2, 3, 5, color);
                    c.box(x, y - 3, 2, 6, PALE);
                    c.dot(x + 3, y - 1, DARK);
                }
                for (int i = 0; i < 68; i++) {
                    int x = r.nextInt(384), y = floorMod(r.nextInt(216) - f, 216);
                    c.stripe(x, y, 2, 0xbeffff, .8);
                    c.tint(x - 1, y + 1, 0xbeffff, .63);
                    c.tint(x + 2, y + 2, 0xbeffff, .43);
                }
            }
            case "village" -> {
                for (int i = 0; i < 4; i++) {
                    double a = f * .047 + i * PI / 2;
                    double dx = cos(a), dy = sin(a);
                    for (int j = 1; j < 44; j++) {
                        int x = 184 + (int)(dx * j), y = 56 + (int)(dy * j);
                        if (j > 12) c.line(x, y, x - (int)(7 * dy), y + (int)(7 * dx), j % 6 == 0 ? 0xb88255 : PALE);
                        c.box(x, y, 2, 2, 0x693941);
                    }
                }
                c.oval(184, 56, 4, 4, 0x653434);
                for (int i = 0; i < 84; i++) c.box(floorMod(r.nextInt(384) + f * 2, 384),
                        r.nextInt(104, 216) + (int)(sin(f * .23 + i) * 2), 2, 1, PALE);
            }
            case "aurora", "cave" -> {
                boolean ice = theme.equals("aurora");
                if (ice) for (int x = 0; x < 384; x++) {
                    int y = 42 + (int)(18 * sin(.026 * x + f * .05) + 8 * cos(x * .045));
                    int color = mix(0x39ffc2, 0xd274ff, .46 + .45 * sin(.035 * x + f * .05));
                    for (int j = 0; j < 48; j++) {
                        double intensity = (1 - j / 48.) * (.64 + .14 * sin(x * .7)) * (1 - day * .51);
                        c.tint(x, y - j, color, intensity);
                        if (j < 16) c.tint(x, 159 + y / 4 - j + r.nextInt(7), color, intensity * .21);
                    }
                }
                for (int i = 0; i < 137; i++) {
                    int x = r.nextInt(384), y = floorMod(r.nextInt(216) + f * (ice ? 1 : -1), 216);
                    if (ice) c.stripe(x, y, 1 + i % 2, 0xedffff, .72);
                    else if (i % 13 == 0) {
                        c.glow(x, y, 9, 9, 0x42cdff, .55);
                        c.star(x, y, 2, PALE);
                    } else c.dot(x, y, 0x97dfff);
                    if (y > 135 && y < 184) c.stripe(x, y, 3 + i % 14, 0x89deff, .25);
                }
            }
        }
    }
}
