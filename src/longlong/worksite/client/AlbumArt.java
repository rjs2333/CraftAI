package longlong.worksite.client;

import com.mojang.blaze3d.platform.NativeImage;
import longlong.worksite.Album.Photo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import static longlong.worksite.Album.Photo.*;

/** One thumbnail texture per open album. Photographs are never written to the screenshot directory. */
final class AlbumArt {
    private Photo loaded;
    private ResourceLocation texture;

    // Called once, between the world pass and HUD, in response to an explicit preview request.
    static Photo capture(Minecraft client) {
        try (var frame = Screenshot.takeScreenshot(client.getMainRenderTarget());
                var thumb = new NativeImage(WIDTH, HEIGHT, false)) {
            int w = frame.getWidth(), h = frame.getHeight();
            double scale = Math.min(w / (double) WIDTH, h / (double) HEIGHT);
            int cw = Math.max(1, (int) (WIDTH * scale)), ch = Math.max(1, (int) (HEIGHT * scale));
            frame.resizeSubRectTo((w - cw) / 2, (h - ch) / 2, cw, ch, thumb);
            byte[] rgb = new byte[BYTES];
            int i = 0;
            for (int y = 0; y < HEIGHT; y++) {
                for (int x = 0; x < WIDTH; x++) {
                    int pixel = thumb.getPixelRGBA(x, y);
                    rgb[i++] = (byte) pixel;
                    rgb[i++] = (byte) (pixel >> 8);
                    rgb[i++] = (byte) (pixel >> 16);
                }
            }
            return new Photo(rgb);
        }
    }

    void release() {
        if (texture != null) Minecraft.getInstance().getTextureManager().release(texture);
        texture = null;
        loaded = null;
    }

    private void upload(Photo photo) {
        var image = new NativeImage(WIDTH, HEIGHT, false);
        byte[] rgb = photo.rgb();
        int i = 0;
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                int r = rgb[i++] & 255, g = rgb[i++] & 255, b = rgb[i++] & 255;
                image.setPixelRGBA(x, y, 0xFF000000 | b << 16 | g << 8 | r);
            }
        }
        texture = Minecraft.getInstance().getTextureManager().register("ourscraft_album", new DynamicTexture(image));
        loaded = photo;
    }

    void draw(GuiGraphics g, int x, int y, int width, String scene, Photo photo) {
        if (loaded != photo) release();
        if (photo == null) {
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            float scale = width / (float) WIDTH;
            g.pose().scale(scale, scale, 1);
            sketch(g, scene);
            g.pose().popPose();
        } else {
            if (texture == null) upload(photo);
            g.blit(texture, x, y, width, width * HEIGHT / WIDTH, 0f, 0f, WIDTH, HEIGHT, WIDTH, HEIGHT);
        }
    }

    private static Item icon(String scene) {
        return switch (scene) {
            case "trade", "opening" -> Items.EMERALD;
            case "made", "buffer" -> Items.CRAFTING_TABLE;
            case "arch", "counter" -> Items.OAK_PLANKS;
            case "torches", "lamp" -> Items.TORCH;
            case "inspect" -> Items.LANTERN;
            case "sprint", "energy" -> Items.FURNACE;
            case "trip" -> Items.COMPASS;
            case "report" -> Items.WRITABLE_BOOK;
            case "wish" -> Items.POPPY;
            case "place" -> Items.OAK_SIGN;
            default -> Items.BOOK;
        };
    }

    // A postcard drawn on the page, never a reconstruction of what happened.
    private static void sketch(GuiGraphics g, String scene) {
        boolean night = switch (scene) {
            case "lamp", "inspect", "torches", "wish" -> true;
            default -> false;
        };
        boolean shop = switch (scene) {
            case "trade", "opening", "made", "buffer", "arch", "counter" -> true;
            default -> false;
        };
        g.fill(0, 0, WIDTH, 44, night ? 0xFF253956 : 0xFF79BECD);
        g.fill(0, 25, WIDTH, 47, night ? 0xFF535077 : 0xFFFFC982);
        g.fill(0, 36, WIDTH, 48, night ? 0xFF986779 : 0xFFF2A06E);
        int sun = night ? 0xFFFFEBC2 : 0xFFFFF4B8;
        g.fill(79, 8, 91, 26, sun);
        g.fill(76, 11, 94, 23, sun);
        if (night) {
            g.fill(83, 6, 96, 18, 0xFF253956);
            for (int i = 0; i < 7; i++) {
                int px = 9 + i * 10, py = 4 + i * 17 % 15;
                g.fill(px, py, px + 2, py + 2, 0xFFFFE6AF);
            }
        } else {
            g.fill(9, 13, 34, 17, 0xFFFFF0C8);
            g.fill(16, 9, 27, 15, 0xFFFFF0C8);
            g.fill(54, 20, 69, 23, 0xFFFFF0C8);
        }
        for (int i = 0; i < 28; i++) {
            int crest = 40 - Math.max(0, 15 - Math.abs(i - 7) * 3) - Math.max(0, 12 - Math.abs(i - 23) * 3);
            g.fill(i * 4, crest, i * 4 + 4, 50, night ? 0xFF2C405C : 0xFF548789);
        }
        g.fill(0, 46, WIDTH, HEIGHT, night ? 0xFF173643 : 0xFF396B5F);
        for (int i = 0; i < 7; i++) {
            int mid = 83 - i * 5;
            g.fill(mid - 3 - i, 46 + i * 4, mid + 3 + i, 50 + i * 4,
                    night ? 0xFF776360 : 0xFFD5AF75);
        }
        if (shop) {
            g.fill(8, 34, 43, 52, 0xFF835335);
            g.fill(11, 35, 40, 46, 0xFF392F32);
            for (int i = 0; i < 7; i++)
                g.fill(5 + i * 6, 26, 11 + i * 6, 36, i % 2 == 0 ? 0xFFFDF3C3 : 0xFFC35245);
            g.fill(6, 45, 45, 49, 0xFFDEA453);
        } else {
            for (int tx : new int[] { 12, 28, 101 }) {
                int ty = tx == 28 ? 48 : 55;
                g.fill(tx - 2, ty - 15, tx + 2, ty, 0xFF573F33);
                for (int j = 0; j < 3; j++)
                    g.fill(tx - 4 - j * 3, ty - 34 + j * 8, tx + 4 + j * 3, ty - 25 + j * 8,
                            night ? 0xFF173447 : 0xFF245957);
            }
        }
        if (night) {
            for (int i = 0; i < 3; i++) {
                int lx = 68 + i * 12, ly = 62 - i * 6;
                g.fill(lx, ly - 9, lx + 2, ly, 0xFFB17643);
                g.fill(lx - 1, ly - 12, lx + 3, ly - 7, 0xFFFFB833);
                g.fill(lx, ly - 13, lx + 2, ly - 9, 0xFFFFF8BA);
            }
        }
        g.pose().pushPose();
        g.pose().translate(36, 29, 0);
        g.pose().scale(2, 2, 1);
        g.renderItem(icon(scene).getDefaultInstance(), 0, 0);
        g.pose().popPose();
    }
}
