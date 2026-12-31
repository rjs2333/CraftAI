package longlong.worksite.client;

import java.util.List;
import longlong.worksite.ShoreArt;
import longlong.worksite.ShoreData;
import longlong.worksite.ShoreData.Scene;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.world.item.Items;

/** One atlas per visit. The samples show scenery only, without borrowing anyone's history. */
final class ShoreGallery extends JournalFrame {
    static final List<String> NAMES = List.of("海边留灯", "绯红熔河", "静紫浮岛", "末地云城",
            "珊瑚浅海", "麦田村庄", "晶洞星河", "极光雪原");
    private static final int W = 384, H = 216;
    private final java.util.function.Consumer<String> choose;
    private final Scene scene;
    private ResourceLocation atlas;
    private int tile, rise, left, top;

    ShoreGallery(ShoreScreen shore, Scene scene) {
        this(shore, scene, shore::choose);
    }

    ShoreGallery(JournalFrame shore, Scene scene, java.util.function.Consumer<String> choose) {
        super(shore, Component.literal("为时光画卷选一幅封面"), Items.PAINTING);
        this.choose = choose;
        this.scene = scene;
    }

    @Override protected void init() {
        tile = Math.min(190, Math.min((width - 12) / 4, (height - 110) * 8 / 9));
        rise = tile * H / W + 25;
        left = (width - tile * 4) / 2;
        top = (height - rise * 2) / 2 + 3;
        for (int i = 0; i < NAMES.size(); i++) {
            String theme = ShoreData.THEMES.get(i);
            key(left + tile * (i % 4) + 2, top + i / 4 * rise + rise - 23, tile - 4, 17,
                    Component.literal(NAMES.get(i)), theme.equals(scene.theme()), () -> choose(theme));
        }
        key(width - 28, 5, 22, 18, Component.literal("×"), false, this::onClose);
        if (atlas == null) {
            var texture = new DynamicTexture(W * 4, H * 2, false);
            var pixels = texture.getPixels();
            var empty = new Scene(1, scene.identity(), 1, 12000, 0, "spring",
                    "clear", List.of(), List.of());
            for (int i = 0; i < NAMES.size(); i++) {
                var art = ShoreArt.render(empty.withTheme(ShoreData.THEMES.get(i)), 1, 0);
                for (int v = 0; v < H; v++)
                    for (int u = 0; u < W; u++)
                        pixels.setPixelRGBA(i % 4 * W + u, i / 4 * H + v, FastColor.ABGR32.fromArgb32(art.getRGB(u, v)));
            }
            texture.upload();
            atlas = minecraft.getTextureManager().register("ourscraft_landscapes", texture);
        }
    }

    private void choose(String theme) {
        onClose();
        if (minecraft.screen == parent) choose.accept(theme);
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        if (button != 0 || mx < left || mx >= left + 4 * tile || my < top || my >= top + rise * 2) return false;
        choose(ShoreData.THEMES.get(((int)my - top) / rise * 4 + ((int)mx - left) / tile));
        return true;
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        g.fill(0, 0, width, height, 0xff0d2032);
        g.drawCenteredString(font, title, width / 2, top - 23, GOLD);
        for (int i = 0; i < NAMES.size(); i++) {
            int l = left + tile * (i % 4) + 2, t = top + i / 4 * rise;
            g.blit(atlas, l, t, tile - 4, rise - 25, (float)(i % 4 * W), (float)(i / 4 * H), W, H, W * 4, H * 2);
            if (mx >= l && mx < l + tile - 4 && my >= t && my < t + rise - 4)
                g.renderOutline(l-1, t-1, tile-2, rise-4, GOLD);
        }
        g.drawCenteredString(font, "换景不改变经历、日期和收藏", width / 2, top + rise * 2 + 6, 0xff9bdeca);
        super.render(g, mx, my, partial);
    }

    @Override public void removed() {
        if (atlas != null) minecraft.getTextureManager().release(atlas);
        atlas = null;
    }
}
