package longlong.gamechat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/** The only input is a selected GL rectangle, never the full screen.
 * The preview and the attachment are made from the same bounded RGB array. */
public final class TogetherFrame {
    public static final int MAX_W = 320, MAX_H = 180, MAX_BYTES = 192 * 1024;
    public record Crop(int x, int y, int width, int height) {
        public float xAt(int column, int viewWidth) {
            return 2 * (x + (column + 1.5f) * width / 3) / viewWidth - 1;
        }
        public float yAt(int row, int viewHeight) {
            return 2 * (y + (row + 1.5f) * height / 3) / viewHeight - 1;
        }
    }

    private final int width, height;
    private final int[] rgb;

    private TogetherFrame(int width, int height) {
        this.width = width;
        this.height = height;
        rgb = new int[width * height];
    }

    public static Crop crop(int width, int height, float offset) {
        if (width < 64 || height < 64 || width > 8192 || height > 8192 || !(Math.abs(offset) <= .5f))
            throw new IllegalArgumentException("Unsupported view size or region");
        int w = Math.round(width * .30f), h = Math.round(height * .32f);
        if (w * h > 2_000_000) throw new IllegalArgumentException("View readback too large");
        return new Crop(Math.round(width * (1 + offset) / 2) - w / 2, (height - h) / 2, w, h);
    }

    public static TogetherFrame sample(Crop crop, ByteBuffer rgba) {
        int w = crop.width, h = crop.height;
        if (w < 1 || h < 1 || (long)w * h * 4 != rgba.remaining())
            throw new IllegalArgumentException("Invalid region buffer");
        double scale = Math.min(1, Math.min((double)MAX_W / w, (double)MAX_H / h));
        var frame = new TogetherFrame(Math.max(1, (int)(w * scale)), Math.max(1, (int)(h * scale)));
        // GL supplies rows from the bottom. Average each output pixel's
        // footprint so a distant fence or line is not lost to nearest-neighbour.
        for (int y = 0; y < frame.height; y++) {
            int y0 = y * h / frame.height, y1 = (y + 1) * h / frame.height;
            for (int x = 0; x < frame.width; x++) {
                int x0 = x * w / frame.width, x1 = (x + 1) * w / frame.width;
                int r = 0, g = 0, b = 0;
                for (int row = y0; row < y1; row++) {
                    int i = rgba.position() + ((h - 1 - row) * w + x0) * 4;
                    for (int col = x0; col < x1; col++, i += 4) {
                        r += rgba.get(i) & 255;
                        g += rgba.get(i + 1) & 255;
                        b += rgba.get(i + 2) & 255;
                    }
                }
                int n = (x1 - x0) * (y1 - y0);
                frame.rgb[y * frame.width + x] = (r / n << 16) | (g / n << 8) | b / n;
            }
        }
        return frame;
    }

    public int width() { return width; }
    public int height() { return height; }
    public int rgb(int x, int y) { return rgb[y * width + x]; }

    /** Ignore minor shimmer when the same block states remain in view. */
    public boolean changedFrom(TogetherFrame previous) {
        if (previous == null || previous.width != width || previous.height != height) return true;
        int changed = 0;
        for (int i = 0; i < rgb.length; i += 4) {
            int a = rgb[i], b = previous.rgb[i];
            int distance = Math.abs((a >> 16) - (b >> 16)) +
                    Math.abs((a >> 8 & 255) - (b >> 8 & 255)) + Math.abs((a & 255) - (b & 255));
            if (distance > 64 && ++changed * 4 >= rgb.length / 12) return true;
        }
        return false;
    }

    /** Explicit in-memory stream: no ImageIO disk cache or screenshot file. */
    public byte[] png() throws IOException {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, width, height, rgb, 0, width);
        var bytes = new ByteArrayOutputStream();
        try (var output = new MemoryCacheImageOutputStream(bytes)) {
            if (!ImageIO.write(image, "png", output)) throw new IOException("PNG writer unavailable");
        }
        if (bytes.size() > MAX_BYTES) throw new IOException("PNG exceeds view limit");
        return bytes.toByteArray();
    }
}
