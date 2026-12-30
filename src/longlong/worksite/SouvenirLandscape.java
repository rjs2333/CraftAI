package longlong.worksite;

import java.util.Random;
import longlong.worksite.SouvenirDesign.Palette;

/** Two original waterfront scenes. The fixed seed is for stippling, never the world's seed. */
final class SouvenirLandscape extends SouvenirCanvas {
    private record Dyes(int sky, int middle, int horizon, int far, int ridge, int water,
                        int shade, int leaf, int tip, int roof, int ink) {}

    private static final int CREAM = 0xffedb2, GOLD = 0xffb44c, RED = 0xe95641;
    private final Dyes dye;
    private final Random random = new Random(608);
    private final int ink;
    private final boolean night;

    SouvenirLandscape(Palette palette, boolean opening) {
        super(162, 98);
        dye = switch (palette) {
            case APRICOT -> new Dyes(0x477ca1, 0xf58975, 0xffe699, 0xb27a85, 0x60647e, 0x277583,
                    0x205157, 0x458668, 0xb7bf63, 0xb84733, 0x292339);
            case MIDNIGHT -> new Dyes(0x12173d, 0x354e99, 0xf09197, 0x5e5682, 0x2a416a, 0x164b70,
                    0x162c48, 0x236074, 0x52969c, 0x394d84, 0x10152d);
            case ROSE -> new Dyes(0x44295f, 0xca608f, 0xffc18c, 0xa35786, 0x634376, 0x4d5392,
                    0x3f294f, 0xa04370, 0xff92a2, 0xa33854, 0x261939);
        };
        ink = dye.ink;
        night = palette == Palette.MIDNIGHT;
        int sun = opening ? 42 : 73;
        sky(sun);
        hills();
        bay(sun);
        if (opening) market();
        else road();
        garden(0, 23, 97);
        garden(136, 162, 97);
    }

    private void sky(int sun) {
        for (int y = 0; y <= 52; y++) {
            double t = (y / 2 * 2) / 52.;
            box(0, y, width, 1, t < .54 ? mix(dye.sky, dye.middle, t / .54)
                    : mix(dye.middle, dye.horizon, (t - .54) / .46));
        }
        for (int i = 0; i < (night ? 88 : 24); i++) {
            int x = random.nextInt(width), y = random.nextInt(30);
            if (i % 14 == 0) sparkle(x, y, 1, CREAM);
            else dot(x, y, mix(CREAM, dye.sky, random.nextDouble() * .6));
        }
        if (night) {
            for (int i = 0; i < 21; i++) dot(sun + 16 + i, 12 - i / 2, mix(CREAM, dye.sky, i / 21.));
            sparkle(sun + 16, 12, 1, CREAM);
        }
        halo(sun, 23, 26, night ? 0x86cfff : GOLD, .5);
        oval(sun, 23, 10, 10, night ? 0xceeaff : 0xffce6c);
        oval(sun, 23, 9, 9, night ? 0xfffadb : 0xfffab5);
        if (night) {
            box(sun - 6, 25, 3, 2, 0xffedbf);
            box(sun - 3, 28, 3, 1, 0xffedbf);
        }
        cloud(sun - 54, 20, 30);
        cloud(sun + 9, 14, 30);
        cloud(sun - 36, 31, 33);
        cloud(sun + 2, 32, 46);
        cloud(110, 21, 45);
        if (!night) {
            for (int i = 0; i < 3; i++) {
                int x = sun + 13 + i * 6, y = i == 1 ? 20 : 23;
                dot(x, y, ink);
                box(x - 2, y - 1, 2, 1, ink);
                box(x + 1, y - 1, 2, 1, ink);
            }
        }
    }

    private void cloud(int x, int y, int size) {
        int body = mix(dye.middle, night ? dye.sky : 0xffd0a2, .65);
        for (int i = 0; i < 6; i++) {
            int r = 1 + random.nextInt(4);
            oval(x + random.nextInt(size), y - r / 2 - 1, r + 3, r, body);
        }
        box(x - 5, y, size + 8, 1, body);
        box(x + 4, y + 1, size / 2, 1, night ? dye.middle : CREAM);
    }

    private void hills() {
        int[] peaks = {34, 38, 33, 40, 45, 39, 43, 37, 34, 39, 33, 25, 38, 27, 35, 24, 26, 34};
        for (int x = 0; x < width; x++) {
            int i = x / 10;
            int y = peaks[i] + (peaks[i + 1] - peaks[i]) * (x % 10) / 10 + random.nextInt(2);
            box(x, y, 1, 54 - y, dye.far);
            if (peaks[i] < peaks[i + 1]) {
                box(x, y, 1, 1 + random.nextInt(4), mix(dye.far, dye.horizon, .42));
            }
            int front = 52 - (int) (5 * Math.cos(x / 18.)) - random.nextInt(4);
            if (x > 90) front -= 7;
            box(x, front, 1, 55 - front, dye.ridge);
        }
        for (int i = 0; i < 13; i++) {
            int x = i * 7 - 2;
            if (x > 28 && x < 60) continue;
            cottage(x, 54, 3 + random.nextInt(3));
        }
    }

    private void bay(int sun) {
        for (int y = 55; y < height; y++) {
            box(0, y, width, 1, mix(dye.water, dye.horizon, .5 * Math.max(0, 70 - y) / 15.));
            for (int i = 0; i < 11; i++) {
                box(random.nextInt(width), y, 1 + random.nextInt(8), 1,
                        mix(dye.water, i % 2 == 0 ? dye.horizon : ink, random.nextDouble() * .52));
            }
            int w = 3 + (y - 53) / 4;
            box(sun + random.nextInt(w * 2) - w, y, random.nextInt(9) + 1, 1,
                    mix(CREAM, dye.water, random.nextDouble() * .78));
        }
        for (int i = 0; i < 4; i++) sparkle(sun + random.nextInt(14) - 6, 57 + random.nextInt(15), 1, CREAM);
    }

    private void market() {
        // A sail beyond the jetty.
        box(58, 45, 1, 17, ink);
        for (int i = 0; i < 12; i++) box(57 - i / 2, 47 + i, 1 + i / 2, 1, CREAM);
        box(59, 46, 4, 2, RED);
        box(49, 60, 18, 1, ink);
        box(51, 61, 14, 2, ink);
        box(52, 63, 12, 1, GOLD);
        for (int x = 69; x < 168; x += 6) pine(x, 70, 20 + random.nextInt(19), dye.shade);
        for (int i = 0; i < 4; i++) {
            int x = 5 + i * 19;
            box(x, 70, 3, 13, ink);
            box(x - 1, 69, 5, 2, 0xac6444);
            box(x - 1, 69, 5, 1, GOLD);
            if (i < 3) {
                line(x + 2, 72, x + 10, 75, ink);
                line(x + 10, 75, x + 19, 72, ink);
            }
        }
        for (int y = 75; y < height; y++) {
            int start = Math.max(0, 95 - 12 * (y - 75));
            box(start, y, width, 1, mix(0xb86442, ink, (y - 75) / 31.));
            if (y % 4 == 0) box(start, y, width, 1, ink);
            else for (int x = start; x < width; x += 12) {
                box(x, y, random.nextInt(10), 1, mix(GOLD, ink, .35 + random.nextDouble() * .62));
            }
        }
        storefront();
        pine(159, 80, 57, dye.shade);
        canopy();
        cats(34, 88);
        garden(58, 71, 96);
    }

    private void storefront() {
        // Warm timber, tiled roof, weather vane and a striped awning.
        box(85, 30, 69, 51, ink);
        box(87, 31, 65, 45, 0x84452e);
        for (int x = 89; x < 152; x += 4) box(x, 32, 1, 44, 0xad6440);
        box(136, 9, 8, 17, ink);
        box(137, 10, 4, 16, 0xbb654a);
        box(135, 8, 10, 3, ink);
        for (int i = 0; i < 4; i++) oval(139 + i * 4, 5 - i * 2, 2 + i, 1 + i / 2, 0xffdab3);
        for (int i = 0; i < 17; i++) {
            int x = 92 - i;
            box(x, 15 + i, 55 + i * 2, 1, ink);
            if (i > 0 && i < 15) {
                box(x + 2, 15 + i, 51 + i * 2, 1, i % 4 == 0 ? mix(ink, dye.roof, .42) : dye.roof);
                for (int j = x + (i % 4) + 3; j < 145 + i; j += 8) {
                    box(j, 15 + i, 1 + random.nextInt(3), 1, mix(dye.roof, GOLD, .38));
                }
            }
        }
        box(77, 30, 85, 1, GOLD);
        box(118, 5, 2, 11, ink);
        oval(118, 9, 8, 5, ink);
        oval(118, 9, 7, 4, GOLD);
        for (int i = 0; i < 5; i++) box(125 + i, 9 - i, 1, i * 2 + 1, GOLD);
        box(118, 4, 3, 2, GOLD);
        box(117, 11, 4, 1, CREAM);
        box(120, 9, 2, 1, RED);
        dot(121, 10, RED);
        dot(114, 8, ink);
        box(90, 33, 59, 10, ink);
        for (int x = 92; x < 148; x += 6) box(x, 34, 4, 6, x % 12 == 2 ? GOLD : CREAM);
        box(90, 49, 40, 25, ink);
        box(92, 51, 36, 16, 0xe58a3d);
        for (int x = 93; x < 128; x += 6) box(x, 55, 5, 10, CREAM);
        box(92, 61, 36, 1, 0x84452e);
        box(133, 51, 16, 29, ink);
        box(135, 51, 12, 27, 0x32515b);
        box(136, 54, 10, 14, GOLD);
        box(140, 54, 2, 14, 0x804134);
        box(136, 60, 10, 1, 0x804134);
        box(144, 69, 2, 2, CREAM);
        box(131, 78, 20, 2, 0xbd8266);
        box(130, 80, 22, 2, 0x73464b);
        for (int j = 0; j < 10; j++) {
            int x = 80 + j * 8;
            int color = j % 2 == 0 ? RED : CREAM;
            box(x - 1, 42, 10, 11, ink);
            box(x, 43, 8, 8, color);
            box(x, 49, 8, 3, mix(color, 0x9b3d31, .3));
            box(x + 1, 52, 6, 1, color);
            box(x + 2, 53, 4, 1, ink);
        }
        box(86, 68, 47, 13, ink);
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 8; j++) {
                int x = 90 + i * 15 + (j % 4) * 3, y = 67 - j / 4 * 3;
                oval(x, y, 2, 2, i == 0 ? RED : i == 1 ? GOLD : 0x8eaa4b);
                dot(x - 1, y - 1, CREAM);
            }
            box(88 + i * 15, 69, 13, 10, 0xbf6c39);
            for (int y = 70; y < 79; y += 3) box(89 + i * 15, y, 11, 1, 0x713b2d);
        }
        box(81, 52, 1, 8, ink);
        lantern(81, 60, 3);
        garden(148, 162, 84);
        garden(74, 88, 83);
    }

    private void road() {
        // A winding track runs from the water to the village. Each pool of light sits on that track.
        for (int x = 90; x < width; x += 4) pine(x, 61, 16 + random.nextInt(24), dye.shade);
        for (int y = 52; y < 98; y++) {
            double t = (y - 52) / 46.;
            int edge = (int) (98 - t * 99 + 4 * Math.sin(t * 11));
            int bend = (int) (99 + 10 * Math.cos(t * 11) - t * 24);
            int span = 2 + (int) (36 * t * t);
            box(edge, y, width, 1, dye.shade);
            box(edge, y, 4, 1, ink);
            box(bend - span, y, span * 2, 1, mix(dye.ridge, 0xa97b6e, t * .8));
            for (int i = 0; i < 8; i++) {
                box(bend + random.nextInt(2 * span) - span, y, 1 + random.nextInt(3), 1,
                        mix(ink, dye.horizon, .13 + random.nextDouble() * .4));
            }
        }
        cottage(96, 54, 9);
        cottage(112, 56, 15);
        cottage(135, 62, 23);
        for (int x = 141; x < 170; x += 5) pine(x, 74, 26 + random.nextInt(36), dye.shade);
        pine(155, 86, 79, ink);
        for (int i = 0; i < 3; i++) {
            int x = 83 - i * 18, y = 62 + i * 10;
            garden(x - 6, x + 4, y);
        }
        garden(111, 144, 87);
        post(84, 62, 14, 2);
        post(117, 77, 27, 3);
        post(40, 89, 52, 5);
        canopy();
        cats(77, 94);
        for (int i = 0; i < 45; i++) {
            dot(random.nextInt(width), random.nextInt(54, 97), i % 3 == 0 ? GOLD : dye.tip);
        }
    }

    private void post(int x, int y, int h, int size) {
        halo(x, y, 4 * size, GOLD, .54);
        oval(x, y, size + 3, 1, ink);
        box(x - size / 2, y - h, size, h, ink);
        box(x, y - h, 1, h - 2, 0x934a35);
        box(x - size, y - 4, 2 * size + 1, 4, ink);
        box(x - size, y - 4, 2 * size + 1, 1, 0x986349);
        lantern(x, y - h + size, size);
    }

    private void lantern(int x, int y, int r) {
        halo(x, y, r * 4, 0xff823b, .72);
        box(x - r, y - r, r * 2 + 1, r * 2 + 3, ink);
        box(x - r + 1, y - r, r * 2 - 1, r * 2 + 1, GOLD);
        box(x - r + 2, y - r + 1, r * 2 - 3, r * 2 - 1, 0xfff7b7);
        box(x, y - r, 1, 2 * r + 1, 0xffffff);
        for (int i = 0; i <= r + 1; i++) box(x - i, y - 2 * r - 2 + i, 2 * i + 1, 1, ink);
        box(x - r - 1, y - r - 1, r * 2 + 3, 1, 0x8c472f);
        dot(x, y - 2 * r - 2, GOLD);
        halo(x, y, r + 3, CREAM, .33);
    }

    private void halo(int cx, int cy, int radius, int color, double amount) {
        for (int y = Math.max(0, cy - radius); y <= Math.min(height - 1, cy + radius); y++) {
            for (int x = Math.max(0, cx - radius); x <= Math.min(width - 1, cx + radius); x++) {
                double f = 1 - Math.hypot(x - cx, y - cy) / radius;
                if (f > 0) dot(x, y, mix(pixels[y * width + x], color, Math.round(f * 9) / 9. * amount));
            }
        }
    }

    private void cottage(int x, int y, int size) {
        int w = Math.max(2, size * 2 / 3);
        if (size >= 14) {
            box(x + w / 2, y - size - w + 1, 3, w, ink);
            box(x + w / 2 - 1, y - size - w + 1, 5, 2, ink);
            for (int i = 0; i < 5; i++) {
                box(x + w / 2 + i + 1, y - size - w - i * 2 - 1, i + 2, 1, mix(dye.middle, dye.horizon, .42));
            }
        }
        box(x - w, y - size, w * 2 + 1, size, ink);
        box(x - w + 1, y - size, w * 2 - 1, size - 1, mix(dye.roof, dye.ridge, .6));
        for (int i = 0; i <= w + 2; i++) {
            box(x - i, y - size - w + i, i * 2 + 1, 1, ink);
            if (i >= 2) box(x - i + 2, y - size - w + i, i * 2 - 3, 1, dye.roof);
        }
        if (size >= 14) {
            int attic = y - size - w + 1;
            line(x - w - 1, y - size + 2, x, attic, dye.tip);
            box(x - w, y - size + 3, 2 * w, 1, ink);
            box(x - 2, y - size - 4, 5, 6, ink);
            box(x - 1, y - size - 3, 3, 4, GOLD);
            box(x, y - size - 3, 1, 4, CREAM);
            halo(x, y - size - 2, 6, GOLD, .46);
            int timber = mix(ink, dye.ridge, .37);
            for (int i = 1; i < 4; i++) {
                box(x - w + i * w / 2, y - size + 4, 1, size - 5, timber);
            }
            box(x - w - 1, y - 1, 2 * w + 3, 2, ink);
        }
        int pane = Math.max(1, size / 5);
        for (int j = 0; j < 2; j++) {
            int wx = x - w / 2 + j * w - pane / 2;
            int wy = y - size / 2 - pane / 2;
            box(wx, wy, pane, pane + 1, GOLD);
            if (pane > 1) {
                box(wx, wy + 1, pane, 1, CREAM);
                halo(wx, wy, 2 * pane, GOLD, .4);
                box(wx - 1, wy + pane + 1, pane + 2, 1, ink);
                if (pane >= 4) {
                    box(wx + 2, wy, 1, pane + 1, 0x924431);
                    box(wx, wy + 2, pane, 1, 0x924431);
                }
            }
        }
        if (size > 9) box(x - 1, y - size / 3, 3, size / 3, ink);
    }

    private void pine(int x, int y, int h, int color) {
        box(x - 1, y - h, 2, h, ink);
        for (int i = 1; i < h * .9; i++) {
            int r = (int) (i * .18 + (i % (h / 5)) * .45);
            box(x - r, y - h + i, r * 2 + 1, 1, color);
            if (i % 3 == 0) box(x - r, y - h + i, 2, 1, dye.leaf);
        }
    }

    private void canopy() {
        box(0, 9, 6, 80, ink);
        for (int i = 0; i < 7; i++) {
            line(0, 38 + i, 18, 12, ink);
            line(15, 14 + i / 2, 32, 6, ink);
            box(6, 39 + i * 6, 1, 4, dye.shade);
        }
        for (int i = 0; i < 46; i++) {
            int x = random.nextInt(40), y = random.nextInt(26) - x / 2;
            int color = i < 20 ? dye.leaf : dye.shade;
            oval(x, y, 4 + random.nextInt(6), 2 + random.nextInt(5), color);
            if (i % 2 == 0) box(x + 4, y + 3, 3, 1, dye.tip);
        }
    }

    private void garden(int start, int end, int y) {
        for (int x = start; x < end; x++) {
            int h = 2 + random.nextInt(8);
            box(x, y - h, 1, h + 1, ink);
            if (x % 3 == 0) line(x, y - 1, x - 4, y - h - 2, dye.leaf);
            if (x % 5 == 0) sparkle(x, y - h - 1, 1, x % 2 == 0 ? GOLD : RED);
            dot(x, y - h, dye.tip);
        }
    }

    private void cats(int x, int y) {
        oval(x, y + 1, 21, 2, mix(ink, dye.shade, .4));
        cat(x + 6, y, 5, ink, 1);
        cat(x - 6, y, 6, 0xffd792, -1);
    }

    private void cat(int x, int y, int r, int fur, int direction) {
        int head = y - r * 2 - 1;
        oval(x, y - r + 1, r, r, fur);
        oval(x, head, r, r - 1, fur);
        for (int s : new int[]{-1, 1}) {
            for (int i = 0; i < 4; i++) {
                box(x + s * (r - 2) - i / 2, head - r - 1 + i, 1 + i, 1, fur);
            }
        }
        box(x - r + 1, head + r - 2, r * 2 - 1, 2, RED);
        box(x + 1, head + r, 2, 4, RED);
        box(x + 1, head + r + 3, 2, 1, GOLD);
        for (int i = 0; i < 10; i++) {
            int bend = (int) Math.round(2 * Math.sin(i * .5));
            box(x + direction * (r - 1 + i), y - 1 + bend, 2, 2, fur);
        }
        if (r == 6) {
            for (int j = -1; j <= 1; j++) box(x + 2 * j, head - 4, 1, 2, 0xd57f45);
            box(x - 5, y - 3, 3, 1, 0xd57f45);
        } else {
            box(x - 4, head - 5, 1, 3, 0xb56f59);
            box(x + 3, head - 5, 1, 3, 0xb56f59);
            box(x - 2, head - 4, 5, 1, 0x835259);
            box(x - 4, y - 5, 1, 4, 0x59415b);
        }
    }
}
