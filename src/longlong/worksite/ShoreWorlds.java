package longlong.worksite;

import java.util.Random;
import longlong.worksite.ShoreArt.Canvas;
import static java.lang.Math.*;
import static longlong.worksite.ShoreArt.mix;

/** Develop the selected plate once, then animate light in its own terrain. No journal entries here. */
final class ShoreWorlds {
    private static final int[][] PLATES = BayLayers.read("worlds", ShoreData.THEMES.size() - 1);
    private final String theme;
    private final double day, dusk;
    private final int seed;

    ShoreWorlds(String theme, double day, double dusk, int seed) {
        this.theme = theme;
        this.day = day;
        this.dusk = dusk;
        this.seed = seed;
    }

    boolean clouds() { return theme.equals("city") || theme.equals("end"); }

    void backdrop(Canvas c) {
        int[] plate = PLATES[ShoreData.THEMES.indexOf(theme) - 1];
        double shade = (1 - day) * switch (theme) {
            case "village" -> .83;
            case "reef", "city" -> .59;
            case "aurora" -> .36;
            default -> .22;
        };
        for (int i = 0; i < plate.length; i++) {
            int rgb = plate[i], r = rgb >> 16, g = rgb >> 8 & 255, b = rgb & 255;
            int luma = (r + 2 * g + b) / 4;
            int moon = (luma * 3 / 16 << 16) | (luma / 3 << 8) | (27 + luma * 3 / 4);
            // Let window light, bioluminescence and molten rock burn through the blue hour.
            double emission = r > 230 && g > 110 && b < 145 && i / 384 > 85 ? .84 : 0;
            int color = mix(rgb, moon, shade * (1 - emission));
            if (theme.equals("village") || clouds())
                color = mix(color, 0xff9469, dusk * .18 * luma / 255);
            c.pixels[i] = 0xff000000 | color;
        }
    }

    void animate(Canvas c, int f) {
        var random = new Random(seed);
        switch (theme) {
            case "village" -> {
                c.glow(249, 78, 57, 32, 0xffbe54, .12 + .22 * dusk);
                for (int i = 0; i < 38; i++) {
                    int x = floorMod(random.nextInt(384) + f / 2, 384);
                    int y = random.nextInt(120, 195) + (int)(4 * sin(.13 * f + i));
                    double light = .5 + .45 * sin(.17 * f + i * 7);
                    c.glow(x, y, 4, 4, 0xffba45, light * .52);
                    c.stripe(x, y, 2, 0xfff6a3, light);
                }
            }
            case "nether" -> {
                c.glow(194, 146, 66, 51, 0xff7626, .12 + .08 * sin(.23 * f));
                for (int i = 0; i < 73; i++) {
                    int y = floorMod(random.nextInt(216) - f * (1 + i % 3), 216);
                    int x = random.nextInt(384) + (int)(5 * sin(y * .08 + i));
                    c.tint(x, y + 1, 0xff5421, .69);
                    c.tint(x, y, 0xffde76, .75);
                }
            }
            case "end", "city" -> {
                for (int i = 0; i < 55; i++) {
                    int x = random.nextInt(384), y = random.nextInt(100);
                    double pulse = sin(f * .17 + i);
                    if (i % 6 == 0 && pulse > .9) c.star(x, y, 1, 0xffdfc1);
                    else c.tint(x, y, 0xffccff, .53 + .44 * pulse);
                }
                for (int i = 0; i < 28; i++) {
                    int x = floorMod(random.nextInt(440) + f / 2, 440) - 56;
                    int y = random.nextInt(132, 184);
                    c.stripe(x, y, 48, 0xffc5ff, .09);
                }
            }
            case "reef" -> {
                for (int i = 0; i < 6; i++) {
                    int x = 60 + i * 48 + (int)(9 * sin(f * .06 + i));
                    for (int y = 1; y < 132; y++)
                        c.stripe(x + y * (i - 3) / 6, y, 6 + y / 10, 0xdffffa, .14 - y * .001);
                }
                for (int i = 0; i < 45; i++) {
                    int y = floorMod(random.nextInt(216) - f, 216);
                    int x = random.nextInt(384) + (int)(3 * sin(y * .1));
                    c.tint(x, y, 0xdfffff, .82);
                    c.tint(x - 1, y + 1, 0x99ffff, .53);
                    c.tint(x + 1, y + 1, 0xffffff, .32);
                }
            }
            case "aurora", "cave" -> {
                boolean ice = theme.equals("aurora");
                if (ice) {
                    for (int x = 65; x < 330; x++) {
                        double phase = sin(x * .059 + f * .079);
                        for (int y = 0; y < 50; y++) {
                            int rgb = c.pixels[y * 384 + x];
                            if ((rgb >> 8 & 255) > (rgb >> 16 & 255) + 45)
                                c.tint(x, y, 0x71ffcd, (.14 + phase * .12) * (1 - y / 50.));
                        }
                    }
                } else {
                    c.glow(323, 69, 41, 45, 0xe772ff, .11 + .09 * sin(.12 * f));
                    for (int i = 0; i < 19; i++)
                        c.stripe(160 + i % 6 * 4, 106 + floorMod(f * 3 + i * 13, 42), 2, 0xffffff, .58);
                }
                for (int i = 0; i < 90; i++) {
                    int x = random.nextInt(384), y = floorMod(random.nextInt(216) + (ice ? f : -f), 216);
                    c.tint(x, y, ice ? 0xffffff : 0xbbfaff, .54 + .33 * sin(f * .11 + i));
                    if (i % 19 == 0) c.glow(x, y, 4, 4, 0xa9eaff, .4);
                    c.stripe(random.nextInt(143, 227), random.nextInt(154, 178),
                            3 + i % 9, 0xbdeaff, .11 + .1 * sin(i + .26 * f));
                }
            }
        }
    }
}
