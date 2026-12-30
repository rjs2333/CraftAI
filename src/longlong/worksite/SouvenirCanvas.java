package longlong.worksite;

import java.util.Arrays;

/** Integer pixels throughout. All colours passed to the drawing tools are RGB. */
class SouvenirCanvas {
    final int width, height;
    final int[] pixels;

    SouvenirCanvas(int width, int height) {
        this.width = width;
        this.height = height;
        pixels = new int[width * height];
    }

    void dot(int x, int y, int color) {
        if (x >= 0 && x < width && y >= 0 && y < height) pixels[y * width + x] = color | 0xff000000;
    }

    void box(int x, int y, int w, int h, int color) {
        int left = Math.max(x, 0), right = Math.min(x + w, width);
        if (right <= left) return;
        for (int j = Math.max(y, 0); j < Math.min(y + h, height); j++) {
            Arrays.fill(pixels, j * width + left, j * width + right, color | 0xff000000);
        }
    }

    void oval(int x, int y, int rx, int ry, int color) {
        for (int j = -ry; j <= ry; j++) {
            int r = (int) Math.round(rx * Math.sqrt(1 - (double) (j * j) / (ry * ry)));
            box(x - r, y + j, r * 2 + 1, 1, color);
        }
    }

    void line(int x, int y, int endX, int endY, int color) {
        int n = Math.max(1, Math.max(Math.abs(endX - x), Math.abs(endY - y)));
        for (int i = 0; i <= n; i++) {
            dot(x + Math.round((endX - x) * i / (float) n), y + Math.round((endY - y) * i / (float) n), color);
        }
    }

    void sparkle(int x, int y, int r, int color) {
        box(x - r, y, 2 * r + 1, 1, color);
        box(x, y - r, 1, 2 * r + 1, color);
    }

    static int mix(int a, int b, double t) {
        int r = (int) ((a >> 16 & 255) * (1 - t) + (b >> 16 & 255) * t);
        int g = (int) ((a >> 8 & 255) * (1 - t) + (b >> 8 & 255) * t);
        int blue = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return r << 16 | g << 8 | blue;
    }
}
