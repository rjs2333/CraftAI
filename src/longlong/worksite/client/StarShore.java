package longlong.worksite.client;

import longlong.worksite.StarJournal.Tab;
import net.minecraft.client.gui.GuiGraphics;

/** A little coast along the edge of the paper. It yields the whole margin to a long list. */
final class StarShore {
    private static final int INK = 0xFF162C40, DEEP = 0xFF204457,
            SEA = 0xFF428C91, GOLD = 0xFFFFBF63, LIGHT = 0xFFFFE9A5, SKY = 0xFF45788C;
    private StarShore() {}

    static void draw(GuiGraphics g, int left, int top, int right, int bottom, Tab tab, int tick) {
        int w = right - left;
        if (bottom - top < 44 || w < 82) return;
        int h = Math.min(Math.min(bottom - top, 82), w * 2 / 3);
        int y = bottom - h;
        int tide = y + h * 2 / 3;
        int moon = left + w * 3 / 4;
        int hut = left + w / 4;
        g.fill(left, y, right, bottom, INK);
        g.fillGradient(left + 1, y + 1, right - 1, tide, 0xFF172D4E, SKY);
        g.fillGradient(left + 1, tide, right - 1, bottom - 1, SEA, DEEP);
        for (int k = 0; k < w / 7; k++) {
            int x = left + 4 + (k * 53 + 7) % (w - 8);
            int t = y + 4 + (k * 13 + k * k) % (h / 3);
            if (Math.abs(x - moon) < 11) continue;
            int phase = (tick / 12 + k * 5) % 11;
            g.fill(x, t, x+1, t+1, phase < 7 ? 0xFFA7D6CD : LIGHT);
            if (phase == 9) {
                g.fill(x-1, t, x+2, t+1, LIGHT);
                g.fill(x, t-1, x+1, t+2, GOLD);
            }
        }
        int m = y + Math.max(6, h / 6);
        g.fill(moon-6, m-1, moon+6, m+9, 0x3344ACBF);
        g.fill(moon-4, m, moon+4, m+8, LIGHT);
        g.fill(moon-5, m+2, moon+5, m+6, LIGHT);
        g.fill(moon-2, m-1, moon+2, m+9, LIGHT);
        g.fill(moon+1, m+4, moon+3, m+6, GOLD);
        for (int i = 1; i < w-1; i++) {
            int high = Math.max(0, 14 - Math.abs(i - w / 7) / 2);
            high = Math.max(high, Math.max(0, 11 - Math.abs(i - w * 13 / 14) / 2));
            high = Math.min(high, h / 5);
            if (high > 0) g.fill(left+i, tide-high, left+i+1, tide, DEEP);
        }
        for (int i = 0; i < (bottom-tide-1) / 3; i++) {
            int x = moon + (tick / 9 + i * 7) % 5 - 2;
            int a = 2 + (9-i) % 5;
            int z = tide + 1 + i*3;
            g.fill(x-a, z, x+a, z+1, i % 2 == 0 ? 0xFFEDD190 : 0xFF95C4BE);
            int p = left + 4 + (i * 37 + tick / 12) % (w-14);
            if (Math.abs(p-x) > 11) g.fill(p, z, p+6, z+1, 0xFF78B7AF);
        }
        // The workshop keeps its chimney; the other pages look back at the cottage.
        boolean workshop = tab == Tab.WORK || tab == Tab.NOTES;
        int b = tide + 1;
        g.fill(left+1, b, hut+17, b+4, INK);
        g.fill(left+1, b+3, hut+10, b+6, DEEP);
        g.fill(hut-9, b-11, hut+9, b, INK);
        g.fill(hut-7, b-9, hut+7, b, 0xFF955343);
        g.fill(hut-4, b-9, hut+8, b, 0xFF643E42);
        g.fill(hut+4, b-17, hut+7, b-7, INK);
        if (workshop) {
            g.fill(hut-12, b-17, hut-8, b, INK);
            g.fill(hut-13, b-17, hut-7, b-15, 0xFFC2694D);
            g.fill(hut-8, b-12, hut+11, b-9, INK);
            for (int i = 0; i < 3; i++) {
                int s = (tick / 6 + i * 3) % 9;
                g.fill(hut-11-s/2, b-18-s, hut-9-s/2, b-16-s, 0x8898B4BC);
            }
        } else {
            for (int i = 0; i < 6; i++) {
                g.fill(hut-12+i*2, b-11-i, hut+12-i*2, b-9-i, INK);
                g.fill(hut-11+i*2, b-12-i, hut+11-i*2, b-11-i, 0xFFC16A4D);
            }
        }
        g.fill(hut-2, b-6, hut+1, b, INK);
        for (int i = -6; i <= 3; i += 9) {
            g.fill(hut+i, b-7, hut+i+3, b-3, GOLD);
            g.fill(hut+i, b-7, hut+i+3, b-5, LIGHT);
        }
        g.fill(hut+13, b-9, hut+14, b, INK);
        g.fill(hut+12, b-8, hut+15, b-4, GOLD);
        g.fill(hut+13, b-7, hut+14, b-5, LIGHT);
        int boat = left + w / 2 + 4;
        int wave = b+4 + (tick / 19 % 2);
        g.fill(boat-6, wave, boat+6, wave+1, GOLD);
        g.fill(boat-4, wave+1, boat+4, wave+3, INK);
        g.fill(boat, wave-7, boat+1, wave, INK);
        g.fill(boat+1, wave-6, boat+4, wave-4, LIGHT);
    }
}
