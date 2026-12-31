package longlong.worksite;

import java.util.List;
import java.util.Random;
import java.util.Set;
import longlong.worksite.ShoreArt.Canvas;
import longlong.worksite.ShoreData.Scene;

import static java.lang.Math.*;
import static longlong.worksite.ShoreArt.mix;
import static longlong.worksite.ShoreArt.wave;

/** The cove in native pixels. Develop one exposure per time/weather change; for
 * each moving frame sample from it, never from a previously published frame. */
final class BayScene {
    private static final int W = 384, H = 216, LAKE = 121;
    private static final int GOLD = 0xffb64e, LIGHT = 0xfff6c4;
    private static final int[] BULBS = {157,93, 168,96, 180,95, 189,93, 196,90, 205,85, 213,79, 220,73};
    private static final int[] BOOTS = {159,165,175,181};
    private final boolean home, meet, travel, logs, winter, spring, autumn, snow, rain, thunder;
    private final double day, twilight, cloud, moonlight;
    private final int seed;
    private final Canvas still;
    private final BayMemories memories;
    private final int[] boat = new int[17 * 22];

    BayScene(Canvas still, Scene s, Set<String> kinds, List<String> machines, String idea, int time) {
        this.still = still;
        seed = s.identity().hashCode();
        home = kinds.contains("home");
        logs = kinds.contains("log");
        meet = kinds.contains("meet");
        travel = kinds.contains("travel");
        spring = s.season().equals("spring");
        autumn = s.season().equals("autumn");
        winter = s.season().equals("winter");
        snow = s.weather().equals("snow");
        thunder = s.weather().equals("thunder");
        rain = thunder || s.weather().equals("rain");
        cloud = thunder ? .82 : rain ? .59 : snow ? .43 : 0;
        double elevation = sin(time * PI / 12000);
        day = smooth(-.31, .49, elevation);
        twilight = 1 - smooth(0, .44, abs(elevation));
        moonlight = (1 + cos(s.moon() * PI / 4)) / 2;
        memories = new BayMemories(kinds, machines, idea, day * (1 - cloud * .54));
        develop();
        luminary(elevation, s.moon());
        if (winter || snow) frost();
    }

    private static double smooth(double a, double b, double x) {
        double t = clamp((x - a) / (b - a), 0, 1);
        return t * t * (3 - 2 * t);
    }

    private int light(int night, int noon) {
        return mix(night, noon, day);
    }

    // All the plates are registered to the same pine, steps and pier. Use the
    // empty shore everywhere except at a witnessed change. Keep the smoke,
    // boat and boots out of this exposure: their silhouettes move independently.
    private double reveal(int x, int y) {
        if (home && x >= 218) {
            if (x > 338 && y < 20) return 1 - smooth(339, 346, x);
            return smooth(218, 225, x);
        }
        if (meet && x >= 148 && x <= 190 && y >= 108 && y <= 142)
            return smooth(148, 151, x) * smooth(190, 187, x) * smooth(108, 112, y);
        if (travel && x >= 32 && x < 57 && y >= 76 && y < 109)
            return smooth(32, 40, x) * smooth(57, 48, x) * smooth(76, 80, y) * smooth(109, 102, y);
        return 0;
    }

    private void develop() {
        int[] night = BayLayers.pixels(BayLayers.CAMP_NIGHT), noon = BayLayers.pixels(BayLayers.CAMP_DAY);
        int[] lit = BayLayers.pixels(BayLayers.HOME_NIGHT), sun = BayLayers.pixels(BayLayers.HOME_DAY);
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int i = y * W + x;
                double a = reveal(x, y);
                int dark = a == 0 ? night[i] : mix(night[i], lit[i], a);
                int bright = a == 0 ? noon[i] : mix(noon[i], sun[i], a);
                // The axe and woodpile belong to the first log, not to every new camp.
                if (!home && !logs && x >= 257 && x <= 292 && y >= 80 && y <= 102) {
                    int grass = y * W + 292 + floorMod(292 - x, 16);
                    double mask = smooth(257, 260, x) * smooth(292, 289, x) * smooth(80, 82, y) * smooth(102, 100, y);
                    dark = mix(dark, night[grass], mask);
                    bright = mix(bright, noon[grass], mask);
                }
                if (y < 63 && x > 35 && x < 120) {
                    dark = sky(dark, x, y, false);
                    bright = sky(bright, x, y, true);
                }
                int c = light(dark, bright);
                if (spring || autumn || winter || snow) c = foliage(c, x, y, bright);
                if (y >= LAKE && lake(x, y)) {
                    // Even the empty plate has tiny dark foot reflections. Restore
                    // the moving water here and cast the actual boots below.
                    if (x >= 157 && x <= 184 && y >= 155 && y <= 161) {
                        int sample = y * W + 151 + (x % 6);
                        c = mix(c, light(night[sample], noon[sample]), smooth(134, 45, bright >> 8 & 255));
                    }
                    c = reflection(c, x, y);
                }
                still.pixels[i] = 0xff000000 | grade(c, x, y);
            }
        }
        if (travel) {
            for (int y = 102; y <= 123; y++) for (int x = 77; x <= 93; x++) {
                int i = y * W + x;
                boat[(y - 102) * 17 + x - 77] = grade(light(lit[i], sun[i]), x, y);
            }
        }
    }

    // Remove the two baked discs before crossfading. Preserve the small banks
    // of clouds underneath; the real sun and textured moon follow the clock.
    private static int sky(int c, int x, int y, boolean noon) {
        int dx = x - (noon ? 72 : 76), dy = y - (noon ? 19 : 30);
        double r = sqrt(dx * dx + dy * dy);
        if (r > 39 || (noon ? r > 13 && (c & 255) > 230 && c >> 16 > 110
                : r > 18 && c >> 16 > 111)) return c;
        int clean = noon ? mix(0x0c99db, 0x42c7f0, y / 63.)
                : mix(0x061953, 0x1a3888, pow(y / 63., 1.65));
        return mix(c, clean, smooth(39, 20, r));
    }

    // The daylight plate acts as a material mask even at midnight: green
    // needles, grass and deciduous crowns are not the blue shadows between them.
    private int foliage(int c, int x, int y, int noon) {
        int r = noon >> 16, g = noon >> 8 & 255, b = noon & 255;
        if (g < 35 || g - b < 16 || g < r - 10) return c;
        boolean crown = x >= 152 && y < 66 && (x < 247 || !home || x > 366);
        boolean grass = y > 97 && x >= 190 && y < 159 || y >= 144 && !lake(x, y);
        if (!crown && !grass && !winter && !snow && !autumn) return c;
        double value = clamp((g - 42) / 205., 0, 1);
        double amount = smooth(16, 47, g - b) * smooth(-10, 9, g - r);
        int target;
        if (winter || snow) {
            target = mix(light(0x20315a, 0x48749c), light(0xccdaff, 0xfffcf2), value);
            amount *= smooth(.04, .55, value) * (winter ? 1 : .76);
        } else if (spring) {
            if (!crown) return c;
            target = mix(light(0x451f51, 0x842c56), light(0xff9aaf, 0xffdad2), value);
        } else {
            target = mix(light(0x421f36, 0x88303b), light(0xffac41, 0xffd154), value * value);
            if (!crown && !grass) amount *= .48;
            if (grass) amount *= .75;
        }
        return mix(c, target, amount);
    }

    private int reflection(int c, int x, int y) {
        int red = c >> 16, green = c >> 8 & 255, blue = c & 255;
        if (x < 119) {
            double veil = max(cloud, (1 - moonlight) * .91 * (1 - day) * (1 - twilight));
            double sun = smooth(92, 14, abs(x - 76)) * smooth(90, 220, red);
            c = mix(c, light(0x224e84, 0x388a9f), sun * veil);
            if (twilight > 0) c = mix(c, 0xff935a, sun * twilight * .52);
        } else if (y > 157 && red > blue + 25 && green > 56) {
            double strength = home || x < 212 ? .18 : .63;
            if (!home && abs(x - 323) < 19) strength = .15;
            c = mix(c, light(0x17406b, 0x117789), strength * smooth(25, 118, red - blue));
        }
        return c;
    }

    private static int ridge(int x) {
        if (x < 21) return 77 - x / 4;
        if (x < 64) return 71 + (x - 21) * 20 / 43;
        if (x < 92) return 91 - (x - 64) * 11 / 28;
        if (x < 116) return 82 - (x - 92) / 2;
        return 70 + (x - 116) / 2;
    }

    private int grade(int c, int x, int y) {
        double sky = smooth(228, 110, x) * smooth(ridge(x) + 3, ridge(x) - 1, y);
        if (sky > 0 && x > 128) {
            int pigment = BayLayers.pixels(BayLayers.CAMP_DAY)[y * W + x];
            sky *= smooth(118, 201, pigment & 255);
        }
        int red = c >> 16, green = c >> 8 & 255, blue = c & 255;
        boolean warm = red > 200 && green > 98 && red > blue + 66;
        if (twilight > 0) {
            if (sky > 0) {
                double h = clamp(y / 89., 0, 1);
                int glow = h < .59 ? mix(0x312c69, 0xbc608c, h / .59)
                        : mix(0xbc608c, 0xffb860, (h - .59) / .41);
                if (red > 105) glow = mix(glow, 0xffdda0, smooth(105, 226, red));
                c = mix(c, glow, twilight * .79 * sky);
            } else if (x < 154 && y < LAKE) {
                c = mix(c, 0x922e68, twilight * .22 * smooth(154, 116, x));
            } else if (!warm) {
                c = mix(c, green > 122 ? 0xff9558 : 0x611e53, twilight * .15);
            }
        }
        if (cloud != 0) {
            int luma = (red * 3 + green * 6 + blue) / 10;
            int fog = mix(0x101931, thunder ? 0x697c9b : 0xbacee0, luma / 255.);
            if (sky > 0) fog = mix(fog, light(0x253355, 0x899db0), .52 * sky);
            c = mix(c, fog, cloud * (warm && sky == 0 ? .27 : 1));
        }
        return c;
    }

    private void luminary(double elevation, int phase) {
        boolean sun = elevation >= -.14;
        int radius = sun ? 9 : 16;
        int cx = (int) round(65 + abs(elevation) * (sun ? 7 : 11));
        int cy = (int) round(sun ? 86 - 67 * elevation : 106 + 76 * elevation);
        if (cy - radius > 90) return;
        int[] texture = BayLayers.pixels(BayLayers.CAMP_NIGHT);
        int halo = sun && twilight > .1 ? 0xff7938 : 0xffbd67;
        double visibility = 1 - cloud;
        double edge = cos(phase * PI / 4);
        for (int y = max(0, cy - 42); y <= min(cy + 42, 91); y++) {
            for (int x = cx - 42; x <= cx + 42; x++) {
                int dx = x - cx, dy = y - cy;
                double r = sqrt(dx * dx + dy * dy);
                double glow = smooth(41, 3, r);
                if (y >= ridge(x)) glow *= .22;
                still.tint(x, y, halo, visibility * glow * (sun ? .69 : moonlight * .43));
                if (r > radius || y >= ridge(x)) continue;
                double chord = sqrt(radius * radius - dy * dy);
                boolean lit = sun || phase == 0 || phase != 4 && (phase < 4 ? dx <= chord * edge : dx >= -chord * edge);
                int c = sun ? mix(0xffffdd, 0xffda89, (dy + radius) / 19. * twilight) :
                        texture[(30 + dy) * W + 76 + dx];
                if (lit && !sun && r > 14.9) c = mix(c, 0xffed9a, .66);
                if (!lit) c = mix(0x152750, 0x41507b, (double)(dy + 16) / 48.);
                still.tint(x, y, c, visibility * (lit ? 1 : .55 + moonlight * .34));
            }
        }
        still.glow(68, 86, 85, 26, 0xff9965, twilight * .28 * visibility);
    }

    private void frost() {
        Random r = new Random(45);
        int ice = light(0x93b3e3, 0xf1fcff);
        if (home) {
            drift(297, 8, 273, 60, ice);
            drift(299, 8, 336, 20, ice);
            drift(261, 28, 277, 33, ice);
            drift(261, 28, 252, 46, ice);
            drift(266, 57, 227, 76, ice);
            drift(327, 47, 286, 75, ice);
            drift(328, 46, 380, 75, ice);
            drift(342, 24, 360, 24, ice);
        }
        for (int x = 112; x < 266; x++) {
            if (x > 140 && x < 240 || r.nextInt(4) == 0) continue;
            still.stripe(x, 136, 2, ice, .63);
        }
        for (int i = 0; i < 220; i++) {
            int x = 224 + r.nextInt(160), y = 116 + r.nextInt(38);
            int c = still.pixels[y * W + x];
            if ((c & 255) > 140 && (c >> 8 & 255) > 124) still.stripe(x, y, 3, ice, .74);
        }
    }

    private void drift(int x, int y, int tx, int ty, int ice) {
        int n = max(abs(tx - x), abs(ty - y));
        for (int i = 0; i <= n; i++) {
            int u = x + (tx - x) * i / n, v = y + (ty - y) * i / n;
            still.box(u - 1, v, 3, 2, ice);
            still.box(u, v - 1, 2, 1, light(0xd9e5ff, 0xffffff));
            if (i % 7 == 2) still.stripe(u, v + 2, 2, ice, .82);
        }
    }

    void animate(Canvas c, int f) {
        ripple(c, f);
        wind(c, f);
        skyMotion(c, f);
        falls(c, f);
        if (travel) voyage(c, f);
        if (meet) companions(c, f);
        warmth(c, f);
        memories.draw(c, f);
        atmosphere(c, f);
    }

    private void skyMotion(Canvas c, int f) {
        if (cloud == 0) {
            Random r = new Random(192 ^ seed);
            if (day < .7) {
                for (int i = 0; i < 35; i++) {
                    int x = 2 + r.nextInt(142), y = r.nextInt(65);
                    if (abs(x - 74) < 21 || x > 134 && y > 49) continue;
                    double a = .5 + .5 * sin(f * .27 + i * 7);
                    c.tint(x, y, LIGHT, (1 - day) * a);
                    if (a > .95) {
                        c.glow(x, y, 5, 5, 0x74aaff, .42);
                        c.star(x, y, 1, 0xbadfff);
                    }
                }
                int t = floorMod(f, 127);
                if (t < 15) {
                    int x = 138 - t * 3, y = 6 + t * 2;
                    for (int j = 1; j < 33; j++) c.tint(x + j, y - j * 2 / 3, 0xd1eeff, (33 - j) / 42.);
                    c.glow(x, y, 7, 7, 0x81c3ff, .56);
                    c.star(x, y, 1, LIGHT);
                }
            } else {
                for (int i = 0; i < 4; i++) {
                    int x = floorMod(f + 12 * i, 259) - 36;
                    if (x > 128) continue;
                    int y = 53 + (i * 5) % 9 + wave(f / 3 + i, 2);
                    int tip = wave(2 * f + i, 2);
                    c.line(x - 3, y - tip, x, y, 0x244777);
                    c.line(x, y, x + 3, y - tip, 0x244777);
                }
            }
        } else {
            for (int i = 0; i < 11; i++) {
                int x = floorMod(i * 149 + f / (2 + i % 2), 273) - 58;
                int y = 3 + i * 37 % 55;
                for (int j = 0; j < 19; j++) {
                    int u = x + 3 * j, h = (11 + i * j % 5) * (11 - abs(9 - j)) / 10;
                    if (u >= 138) continue;
                    for (int k = 0; k < h; k++) c.stripe(u, y - k, 5, light(0x222542, 0x596783), cloud * .43);
                    c.stripe(u, y, 7, 0xd7e2fa, cloud * .12);
                }
            }
        }
        if (thunder && floorMod(f, 57) < 2) {
            int x = 94;
            Random r = new Random(seed + f / 57);
            for (int y = 0; y < 78; y++) {
                int nx = x - r.nextInt(4) + 1 + (y % 15 == 0 ? 7 : 0);
                c.line(x, y, nx, y + 1, 0xecf6ff);
                if (y % 17 == 8) c.line(x, y, x + 8, y + 12, 0xb3d2ff);
                c.glow(x, y, 8, 4, 0xafc8ff, .16);
                x = nx;
            }
            c.glow(89, 46, 136, 98, 0xcee3ff, f % 57 == 0 ? .52 : .23);
            c.glow(87, 137, 67, 37, 0xbdeaff, .36);
        }
    }

    // The water has one horizon. Test both endpoints of a displacement so
    // that pilings, banks, and the daisies in front cannot bleed into it.
    private static boolean lake(int x, int y) {
        if (x < 0 || x >= W || y < LAKE || y >= H) return false;
        if (x < 142 && y > 143 + x * .57 || x >= 207 && y > 215 - (x - 207) * .28) return false;
        if (y >= 160 || x < 111) return true;
        if (y < 135) return x < 114 || x < 134 && y < 129 || x > 151 && x < 190;
        if (y < 144) return false;
        return x > 122 && x < 134 || x > 150 && x < 189;
    }

    private void ripple(Canvas c, int f) {
        int[] source = still.pixels;
        for (int y = LAKE + 1; y < H; y++) {
            double depth = (y - LAKE) / 95.;
            double swell = sin(f * .32 + y * .57) * (1 + depth * 2);
            for (int start = 0; start < W; start += 16) {
                int drift = (int) round(swell + sin(f * .52 + start * .034 + y * 2.4) * (rain ? 2 : 1));
                if (drift == 0) continue;
                for (int x = start; x < start + 16; x++) {
                    if (!lake(x, y) || !lake(x + drift, y)) continue;
                    if (meet && y < 135 && x >= 148) continue;
                    int i = y * W + x;
                    c.pixels[i] = source[i + drift];
                }
            }
        }
        Random r = new Random(427);
        int glint = light(0x65b5fa, 0xa6fbff);
        double shine = max(moonlight, max(day, twilight)) * (1 - cloud);
        for (int i = 0; i < 262; i++) {
            int x = r.nextInt(W) + wave(f + i, 4), y = LAKE + r.nextInt(94);
            int w = r.nextInt(2, 14);
            if (!lake(x, y) || !lake(x + w, y) || meet && x > 139 && y < 135) continue;
            c.stripe(x, y, w, i % 3 == 0 ? 0x06132f : glint, .15 + .12 * sin(.35 * f + i));
        }
        for (int i = 0; i < 55; i++) {
            int y = 123 + i * 19 % 71;
            int x = 76 + wave(f + i * 13, 5 + (y - 119) / 5);
            double a = .5 + .5 * sin(i * 11 + f * .54);
            if (a > .97 && shine > .63) {
                c.star(x, y, 1, LIGHT);
                c.glow(x, y, 6, 4, LIGHT, .31);
            }
            c.stripe(x - 3, y, 3 + i % 6, twilight > .5 ? 0xffd38a : LIGHT, a * shine * .71);
        }
        shimmer(c, home ? 334 : 321, 160, 19, GOLD, f, .61 - .34 * day);
        if (home) {
            shimmer(c, 301, 161, 27, GOLD, f, .57 - .48 * day);
            shimmer(c, 256, 160, 36, 0xffeb8c, f, .62 - .36 * day);
        }
    }

    static void shimmer(Canvas c, int x, int y, int length, int color, int f, double strength) {
        for (int j = 0; j < length; j += 2) {
            int dx = wave(f + j * 2 + x, 2 + j / 5);
            double a = (.78 + .22 * sin(f * .49 + j)) * strength * (1. - (double) j / length);
            c.stripe(x + dx - 2, y + j, 3 + j % 6, color, a);
        }
    }

    private void wind(Canvas c, int f) {
        // Curl the tips, not the trunks. Each tuft bends progressively from
        // its anchor, including the flowers at the very front of the frame.
        bend(c, 155, 23, 190, 44, f, false);
        bend(c, 163, 51, 206, 65, f + 9, false);
        bend(c, 178, 4, 222, 21, f + 3, false);
        bend(c, 124, 78, 143, 94, f + 6, false);
        bend(c, 3, 147, 38, 174, f, true);
        bend(c, 44, 168, 60, 186, f + 2, true);
        bend(c, 346, 171, 381, 198, f + 8, true);
    }

    private void bend(Canvas c, int left, int top, int right, int bottom, int f, boolean up) {
        double gust = (rain ? 2.4 : 1.3) * sin(.27 * f) + .61 * sin(.49 * f);
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                double strength = up ? (double)(bottom - y) / (bottom - top) : (double)(right - x) / (right - left);
                int offset = (int) round(strength * gust);
                if (offset != 0) c.pixels[y * W + x] = still.pixels[y * W + x + offset];
            }
        }
    }

    private void falls(Canvas c, int f) {
        int pale = light(0x99e5ff, 0xf4ffff);
        c.glow(31, 114, 10, 13, 0x59dfff, .24);
        c.stripe(26, 106, 9, pale, .64);
        for (int x = 28; x < 34; x++) {
            for (int y = 107; y <= 120; y++) {
                int drop = floorMod(f * 2 + x * 7 - y, 12);
                c.tint(x, y, drop < 4 ? pale : 0x55b9ed, x == 33 ? .41 : .78);
            }
            c.stripe(x + wave(f + x, 2) - 1, 120 + wave(f + x, 1), 4, pale, .8);
        }
        c.stripe(23, 121, 16, pale, .69);
        shimmer(c, 31, 122, 19, pale, f, .55);
    }

    private void voyage(Canvas c, int f) {
        int sweep = (int) (42 * sin(f * .13));
        for (int i = 1; i < 43; i++) {
            int x = 44 + i * sweep / 42;
            for (int j = -i / 11; j <= i / 11; j++) c.tint(x, 85 + j, LIGHT, (44 - i) * .006);
        }
        c.glow(44, 85, 10, 10, GOLD, .37 + .19 * cos(f * .26));
        c.stripe(42, 85, 4, LIGHT, .84);
        int dx = (int) round(1.85 * sin(f * .09)), dy = wave(f, 1);
        for (int y = 102; y <= 123; y++) {
            int left = y < 118 ? 82 - (y - 103) / 6 : 78 + max(0, y - 120);
            int right = y < 118 ? 83 + (y - 102) * 2 / 3 : 93 - max(0, y - 120);
            for (int x = left; x <= right; x++) {
                int color = boat[(y - 102) * 17 + x - 77];
                c.tint(x + dx, y + dy, color, x == left || x == right ? .74 : 1);
            }
        }
        int x = 86 + dx, y = 124 + dy;
        c.stripe(x - 11, y, 18, LIGHT, .64);
        c.stripe(x - 18 + wave(f, 2), y + 1, 9, LIGHT, .52);
        shimmer(c, x, y + 1, 15, 0xff742f, f, .65);
    }

    private void companions(Canvas c, int f) {
        // Lift each boot from the same leg on the home plate. A fractional
        // delay between the two sitters keeps the motion out of lockstep.
        int[] night = BayLayers.pixels(BayLayers.HOME_NIGHT), noon = BayLayers.pixels(BayLayers.HOME_DAY);
        for (int leg = 0; leg < BOOTS.length; leg++) {
            int cx = BOOTS[leg];
            double swing = sin(f * (leg < 2 ? .39 : .31) + leg * 1.43);
            for (int y = 143; y < 150; y++) {
                int dx = (int) round(swing * (y - 142) * .39);
                for (int x = cx - 2; x < cx + 2; x++) {
                    int i = y * W + x;
                    int color = light(night[i], noon[i]);
                    c.tint(x + dx, y, color, y == 149 ? .86 : 1);
                }
            }
            shimmer(c, cx + (int)(swing * 2), 155, 14, 0x070c25, f, .89);
        }
        // Parallel tracks, toes towards the dock. Each print sits on a tread.
        for (int i = 0; i < 6; i++) {
            int x = 271 - i * 4 + (i % 2) * 2, y = 116 + i * 4;
            for (int row = 0; row < 2; row++) {
                int u = x + row * 9;
                c.stripe(u - 1, y, 4, 0x3c1a26, .78);
                c.stripe(u, y - 1, 2, row == 0 ? 0xffe6a6 : 0x98ffe9, .97);
                c.dot(u - 1, y, row == 0 ? 0xffbf76 : 0x51becc);
            }
        }
    }

    private void warmth(Canvas c, int f) {
        for (int i = 0; i < BULBS.length; i += 2) {
            int x = BULBS[i], y = BULBS[i + 1];
            double flare = .5 + .5 * sin(.38 * f - i);
            c.glow(x, y, 9, 9, 0xff8f1b, .07 + .24 * flare);
            c.tint(x, y, 0xffffe1, .3 + .7 * flare);
            if (flare > .99) c.star(x, y, 1, LIGHT);
        }
        if (home) {
            plume(c, 351, 19, f, light(0xceb2d5, 0xfffaf1), rain);
            c.glow(304, 47, 18, 18, GOLD, (.14 + .04 * sin(.34 * f)) * (1 - day));
            c.glow(255, 89, 14, 14, GOLD, .12 + .08 * sin(.4 * f));
            c.glow(332, 94, 27, 19, GOLD, .09 + .06 * sin(.47 * f));
            flame(c, 335, 100, 3, f);
        } else {
            c.glow(321, 105, 27, 20, 0xff8122, .15 + .1 * sin(.56 * f));
            c.glow(358, 79, 14, 13, GOLD, .18 + .1 * sin(.45 * f));
            flame(c, 321, 105, 6, f);
            for (int i = 0; i < 11; i++) {
                int age = floorMod(f + i * 7, 22);
                int x = 315 + i * 13 % 12 + age / 4 + wave(f + i, 2);
                c.tint(x, 95 - age, i % 2 == 0 ? GOLD : 0xff5538, 1 - age / 22.);
            }
        }
    }

    private static void flame(Canvas c, int x, int y, int size, int f) {
        for (int i = -size; i <= size; i++) {
            int h = 2 * size - abs(i) + wave(f * 3 + i, size / 2);
            for (int j = 0; j < h; j++) {
                int dx = i + (int) round(j * .15 * sin(f * .93 + j * .4));
                int color = 3 * j < h ? 0xffffcd : 3 * j < 2 * h ? 0xffd336 : 0xff631b;
                c.tint(x + dx, y - j, color, .91 - .56 * j / h);
            }
        }
    }

    static void plume(Canvas c, int x, int y, int f, int steam, boolean storm) {
        for (int i = 0; i < 9; i++) {
            int age = floorMod(f + i * 3, 27);
            int dx = (int) (age * (.21 + age * .034) + sin(.35 * f - age * .37) * (1 + age * .13));
            if (storm) dx += age / 2;
            int w = 2 + age / 3;
            double a = .62 - age * .018;
            for (int j = -w; j <= w; j++) {
                int r = w - j * j / w;
                c.stripe(x + dx - r, y - age + j / 2, r + 1, steam, j > 0 ? a * .53 : a);
            }
        }
    }

    private void atmosphere(Canvas c, int f) {
        Random r = new Random(487 ^ seed);
        if (spring || autumn) {
            for (int i = 0; i < (rain ? 12 : 22); i++) {
                int start = r.nextInt(90), age = floorMod(f + r.nextInt(170), 170);
                int x = 157 + start - age / (rain ? 2 : 4) + wave(f + i * 3, 6);
                int y = 16 + age + wave(f / 2 + i, 3);
                if (meet && x > 150 && x < 189 && y > 110 && y < 139) continue;
                int tone = spring ? light(0xff93ba, 0xffc0cd) : GOLD;
                c.stripe(x, y, 2, tone, .82);
                c.tint(x + 1, y + wave(f + i, 1), tone, .68);
            }
        }
        if (!snow && !rain) {
            if (day < .7 && !winter) {
                for (int i = 0; i < 21; i++) {
                    int x = r.nextInt(W) + wave(f / 2 + i, 4), y = r.nextInt(87, 148) + wave(f + i, 3);
                    if (x > 55 && x < 114 || x > 148 && x < 190 && meet || home && x > 250 && y < 117) continue;
                    double glow = .51 + .46 * sin(f * .3 + i);
                    c.glow(x, y, 5, 5, 0xffc832, .51 * glow);
                    c.tint(x, y, LIGHT, glow);
                }
            }
            return;
        }
        for (int i = 0; i < (snow ? 244 : 320); i++) {
            int speed = snow ? 1 + i % 2 : 5 + i % 5;
            int y = floorMod(r.nextInt(H) + speed * f, H);
            int x = floorMod(r.nextInt(W) - f * (thunder ? 3 : 1) + (snow ? wave(f + i, 5) : 0), W);
            if (meet && x > 151 && x < 188 && y > 104 && y < 127) continue;
            if (snow) {
                c.tint(x, y, 0xffffff, .81);
                if (i % 5 == 0) c.stripe(x, y + 1, 2, 0xe3f5ff, .7);
            } else {
                for (int j = 0; j < speed; j++) c.tint(x - j / (thunder ? 2 : 4), y + j, 0xcdf2ff, .11 + .03 * j);
                if (lake(x, y) && y > 145 && i % 3 == 0) {
                    c.stripe(x - 2, y, 5, 0xe3faff, .52);
                    c.stripe(x - 1, y + 1, 2, 0x94d5ed, .64);
                }
            }
        }
    }
}
