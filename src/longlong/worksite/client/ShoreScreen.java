package longlong.worksite.client;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javax.imageio.ImageIO;
import longlong.worksite.Shore;
import longlong.worksite.ShoreArt;
import longlong.worksite.ShoreData;
import longlong.worksite.ShoreData.Memory;
import longlong.worksite.ShoreData.Scene;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;
import com.mojang.blaze3d.platform.InputConstants;

/** A live, read-only view of the coast. Scrubbing changes neither world time nor the journal. */
final class ShoreScreen extends JournalFrame {
    private static final int W = 384, H = 216, NIGHT = 0xFF0D2032, MINT = 0xFF9BDECA;
    private Scene scene;
    private CompletableFuture<Scene> refresh;
    private CompletableFuture<String> writing;
    private DynamicTexture pixels;
    private ResourceLocation canvas;
    private BufferedImage image;
    private List<ShoreArt.Hit> hits = List.of();
    private record Icon(ItemStack item, ShoreArt.Hit hit) {}
    private List<Icon> icons = List.of();
    private List<FormattedCharSequence> lines = List.of();
    private Memory selected;
    private final AlbumArt photograph = new AlbumArt();
    private CompletableFuture<longlong.worksite.Album.Photo> photo;
    private long day, frame = -1;
    private int ticks, next, scroll, until;
    private boolean dragging, playing, clean, live = true;
    private String message = "";

    ShoreScreen(Screen parent) {
        super(parent, Component.literal("我们的时光画卷"), Items.PAINTING);
    }

    @Override protected void init() {
        layoutArt();
        if (scene == null) request("");
        else select(selected);
    }

    private void layoutArt() {
        int space = height - (clean ? 0 : 63);
        panel = Math.min(width, space * W / H);
        x = (width - panel) / 2;
        right = x + panel;
        y = (clean ? 0 : 23) + (space - panel * H / W) / 2;
        bottom = y + panel * H / W;
    }

    private void controls() {
        clearWidgets();
        if (clean || scene == null) return;
        if (selected != null) key(width - 232, 3, 42, 17, Component.literal("配画"), true,
                () -> minecraft.setScreen(new ShoreWorkshop(this, selected, scene.identity())));
        key(width - 25, 3, 20, 17, Component.literal("×"), false, this::onClose);
        key(width - 66, 3, 38, 17, Component.literal("纯画"), true, this::toggle);
        key(width - 107, 3, 38, 17, Component.literal("壁纸"), false, this::export);
        int theme = ShoreData.THEMES.indexOf(scene.theme());
        key(width - 187, 3, 77, 17, Component.literal("换景 · " + ShoreGallery.NAMES.get(theme)), true,
                () -> minecraft.setScreen(new ShoreGallery(this, scene)));
        int step = Math.min(62, (width - 10) / 6);
        int left = (width - 6 * step) / 2;
        String[] labels = {playing ? "暂停" : "回放", "现在", scene.favorites().contains(day) ? "取消收藏" : "收藏",
                "看收藏", selected == null ? "读手记" : "下一篇", selected == null ? "恢复隐藏" : "隐藏"};
        Runnable[] actions = {this::play, () -> seek(scene.day()), () -> request("favorite"),
                this::favorite, this::cycle, () -> request(selected == null ? "restore" : "hide")};
        for (int i = 0; i < labels.length; i++)
            key(left + step * i, height - 21, step - 3, 17, Component.literal(labels[i]), i == 0, actions[i]);
    }

    private void request(String action) {
        request(action, selected == null ? "" : selected.id());
    }

    void choose(String theme) {
        request("theme", theme);
    }

    void refreshArt() {
        select(null);
        refresh = null;
        request("");
    }

    private void request(String action, String id) {
        if (session == null || !session.current(minecraft)) return;
        if (scene == null && !action.isEmpty()) return;
        if (refresh != null && action.isEmpty()) return;
        String identity = scene == null ? "" : scene.identity();
        long date = day;
        refresh = session.server().submit(() -> Shore.request(session.server(), session.owner(),
                session.dimension(), identity, action, date, id));
        if (action.equals("restore")) say("已恢复画卷中手动隐藏的回忆");
    }

    @Override public void tick() {
        super.tick();
        if (minecraft.screen != this) return;
        ticks++;
        if (refresh != null && refresh.isDone()) {
            var fresh = refresh.getNow(null);
            refresh = null;
            if (fresh == null) { onClose(); return; }
            boolean reset = scene == null || !scene.identity().equals(fresh.identity());
            boolean changed = reset || !fresh.theme().equals(scene.theme()) || !fresh.memories().equals(scene.memories())
                    || !fresh.favorites().equals(scene.favorites()) || scene.day() != fresh.day();
            scene = fresh;
            if (changed) {
                if (reset) {
                    live = true;
                    playing = false;
                    selected = null;
                    photo = null;
                    photograph.release();
                }
                day = live ? scene.day() : Math.min(day, scene.day());
                rebuild();
            }
        }
        if (ticks % 20 == 0) request("");
        if (writing != null && writing.isDone()) {
            say(writing.join());
            writing = null;
        }
        if (playing && ticks >= next) {
            next = ticks + 32;
            long date = scene.memories().stream().mapToLong(Memory::day).filter(d -> d > day).min().orElse(scene.day());
            move(Math.min(scene.day(), date));
            if (live) { playing = false; controls(); }
        }
    }

    private void play() {
        playing = !playing;
        if (playing && live) move(0);
        next = ticks + 24;
        controls();
    }

    private void seek(long date) {
        playing = false;
        move(Math.clamp(date, 0L, scene.day()));
    }

    private void move(long date) {
        day = date;
        live = day == scene.day();
        selected = null;
        rebuild();
    }

    private void rebuild() {
        Memory match = selected == null ? null : find(selected.id());
        if (!java.util.Objects.equals(match, selected)) select(match);
        else {
            layoutMemories();
            controls();
        }
    }

    private String focus() { return selected == null ? "" : selected.id(); }

    private void layoutMemories() {
        frame = -1;
        hits = ShoreArt.hits(scene, day, focus());
        icons = hits.stream().filter(h -> !h.illustration()).map(h -> {
            String key = switch (h.id()) {
                case "first:star" -> "allthetweaks:atm_star";
                case "first:emerald" -> "minecraft:emerald";
                default -> null;
            };
            if (key == null) return null;
            var item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(key));
            return item == Items.AIR ? null : new Icon(item.getDefaultInstance(), h);
        }).filter(java.util.Objects::nonNull).toList();
    }

    private Memory find(String id) {
        for (var m : scene.memories()) if (m.visible(day, scene.day()) && m.id().equals(id)) return m;
        return null;
    }

    private void favorite() {
        if (scene.favorites().isEmpty()) { say("先选一天，点「收藏」"); return; }
        seek(scene.favorites().stream().filter(d -> d > day).findFirst().orElse(scene.favorites().getFirst()));
    }

    private void cycle() {
        var list = scene.memories().reversed().stream().filter(m -> m.visible(day, scene.day())).toList();
        if (list.isEmpty()) { say("潮水刚退，沙滩还很安静。"); return; }
        select(list.get(selected == null ? 0 : (list.indexOf(selected) + 1) % list.size()));
    }

    private int cardWidth() { return Math.clamp(panel * 43 / 100, 132, 232); }

    // Keep the chosen painting (or the original if unpainted) in view while reading.
    private boolean cardOnRight() {
        if (photo != null) return false;
        ShoreArt.Hit subject = null;
        for (var hit : hits) {
            if (hit.id().equals(selected.id())) {
                subject = hit;
                if (hit.illustration()) break;
            }
        }
        return subject != null && subject.x() + subject.w() / 2 < W / 2;
    }
    private int rows() { return Math.min(10, (bottom - y - 43) / 11); }

    private void select(Memory m) {
        selected = m;
        layoutMemories();
        scroll = 0;
        photograph.release();
        photo = null;
        if (m != null) {
            playing = false;
            if (m.kind().equals("photo")) {
                String identity = scene.identity();
                photo = session.server().submit(() -> Shore.photo(session.server(), session.owner(),
                        session.dimension(), identity, m.id()));
            }
            String story = m.story();
            if (m.note() != null) story += "\n\n同伴手记\n" + m.note();
            if (m.art() != null) story += "\n\n艺术配画 · " + m.art().title() + "\n" + m.art().story();
            lines = font.split(Component.literal(story), cardWidth() - 18);
        }
        controls();
    }

    private void toggle() {
        clean = !clean;
        layoutArt();
        controls();
        if (clean) say("轻点画面或按 F1 返回");
    }

    private void say(String s) { message = s; until = ticks + 65; }

    private void export() {
        if (writing != null || scene == null) return;
        updateImage();
        var snapshot = image;
        var folder = minecraft.gameDirectory.toPath().resolve("screenshots").resolve("ourscraft");
        String prefix = "shore-day-" + day + "-";
        writing = CompletableFuture.supplyAsync(() -> {
            try {
                Files.createDirectories(folder);
                var file = Files.createTempFile(folder, prefix, ".png");
                var large = new BufferedImage(W * 10, H * 10, BufferedImage.TYPE_INT_RGB);
                var g = large.createGraphics();
                try {
                    g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                            java.awt.RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                    g.drawImage(snapshot, 0, 0, W * 10, H * 10, null);
                } finally { g.dispose(); }
                ImageIO.write(large, "PNG", file.toFile());
                return "已保存到 screenshots/ourscraft · 3840 × 2160";
            } catch (IOException failed) {
                return "保存失败，请检查截图目录权限和剩余空间";
            }
        });
    }

    private void updateImage() {
        if (frame == ticks) return;
        frame = ticks;
        var nextImage = ShoreArt.render(scene, day, ticks, focus());
        if (image == nextImage) return;
        image = nextImage;
        if (pixels == null) {
            pixels = new DynamicTexture(W, H, false);
            canvas = minecraft.getTextureManager().register("ourscraft_shore", pixels);
        }
        var data = pixels.getPixels();
        for (int j = 0; j < H; j++)
            for (int i = 0; i < W; i++)
                data.setPixelRGBA(i, j, FastColor.ABGR32.fromArgb32(image.getRGB(i, j)));
        pixels.upload();
    }

    @Override public void removed() {
        photograph.release();
        if (canvas != null) minecraft.getTextureManager().release(canvas);
        canvas = null;
        pixels = null;
        image = null;
        frame = -1;
    }

    private int marker(long d) { return 12 + (int)Math.round((width - 24) * (double)d / scene.day()); }
    private long dateAt(double mx) {
        return Math.clamp(Math.round((mx - 12) / (width - 24) * scene.day()), 0L, scene.day());
    }

    private void drag(double mx) { seek(dateAt(mx)); }

    private Memory hit(double mx, double my) {
        int i = (int)((mx - x) * W / panel), j = (int)((my - y) * H / (bottom - y));
        for (var h : hits.reversed())
            if (i >= h.x() && i < h.x() + h.w() && j >= h.y() && j < h.y() + h.h()) return find(h.id());
        return null;
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (scene == null) return false;
        if (clean) { toggle(); return true; }
        if (super.mouseClicked(mx, my, button)) return true;
        if (my >= height - 40 && my < height - 22) {
            dragging = true;
            drag(mx);
        } else if (my >= y && my < bottom) {
            select(selected == null ? hit(mx, my) : null);
        }
        return true;
    }

    @Override public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (!dragging) return super.mouseDragged(mx, my, button, dx, dy);
        drag(mx);
        return true;
    }

    @Override public boolean mouseReleased(double mx, double my, int button) {
        dragging = false;
        return super.mouseReleased(mx, my, button);
    }

    @Override public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (selected == null) return false;
        scroll = Math.clamp(scroll + (dy > 0 ? -2 : 2), 0, Math.max(0, lines.size() - rows()));
        return true;
    }

    @Override public boolean keyPressed(int k, int scan, int mods) {
        if (scene == null) return super.keyPressed(k, scan, mods);
        switch (k) {
            case InputConstants.KEY_ESCAPE -> {
                if (clean) toggle(); else if (selected != null) select(null); else onClose();
            }
            case InputConstants.KEY_F1 -> toggle();
            case InputConstants.KEY_HOME -> seek(0);
            case InputConstants.KEY_END -> seek(scene.day());
            case InputConstants.KEY_LEFT -> seek(day - 1);
            case InputConstants.KEY_RIGHT -> seek(day + 1);
            case InputConstants.KEY_TAB -> { if (!clean) cycle(); }
            case InputConstants.KEY_F -> request("favorite");
            case InputConstants.KEY_E -> export();
            case InputConstants.KEY_H -> { if (!clean && selected != null) request("hide"); }
            case InputConstants.KEY_U -> request("restore");
            case InputConstants.KEY_SPACE -> play();
            default -> { return super.keyPressed(k, scan, mods); }
        }
        return true;
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        g.fill(0, 0, width, height, NIGHT);
        if (scene == null) return;
        updateImage();
        g.blit(canvas, x, y, panel, bottom - y, 0f, 0f, W, H, W, H);
        // Use the installed model, including the player's current resource pack.
        for (var icon : icons) {
            var h = icon.hit;
            float side = Math.min(h.w(), h.h()) * panel / (float)W;
            g.pose().pushPose();
            g.pose().translate(x + (h.x() + h.w() / 2f) * panel / W - side / 2,
                    y + (h.y() + h.h() / 2f) * (bottom - y) / H - side / 2, 0);
            g.pose().scale(side / 16, side / 16, 1);
            g.renderItem(icon.item, 0, 0);
            g.pose().popPose();
        }
        if (ticks < until) {
            int half = font.width(message) / 2 + 6;
            g.fill(width/2-half, y+4, width/2+half, y+21, NIGHT);
            g.drawCenteredString(font, message, width/2, y+8, GOLD);
        }
        if (clean) return;
        int header = selected == null ? 192 : 237;
        if (width >= header + 193) g.drawString(font, title, 10, 7, GOLD, false);
        String stamp = day == 0 ? "相遇之前" : "第 " + day + " 天" + (live ? " · 现在" : "");
        int dateLeft = width >= header + 193 ? 94 : 9;
        fit(g, Component.literal(stamp), dateLeft, 7, width - dateLeft - header, MINT);
        int t = height - 31;
        g.fill(12, t, width-11, t+2, 0xFF385368);
        g.fill(12, t, marker(day), t+2, MINT);
        for (var m : scene.memories()) {
            if (m.day() == 0) continue;
            int u = marker(m.day());
            g.fill(u, t-2, u+1, t+3, PAPER);
        }
        for (long d : scene.favorites()) {
            int u = marker(d);
            g.fill(u-1, t-4, u+2, t-1, GOLD);
        }
        int cursor = marker(day);
        g.fill(cursor-2, t-4, cursor+3, t+6, GOLD);
        if (selected != null) {
            int w = cardWidth(), l = cardOnRight() ? right - w - 7 : x + 7;
            int count = Math.min(rows(), lines.size() - scroll);
            g.fill(l, y+6, l+w, y+39+count*11, 0xF30E2939);
            g.fill(l, y+6, l+2, y+39+count*11, GOLD);
            String date = selected.day() == 0 ? "原档无日期" : "第 " + selected.day() + " 天";
            fit(g, Component.literal(date + " · " + selected.title()), l+8, y+13, w-14, GOLD);
            if (photo != null && photo.getNow(null) != null) {
                int pw = Math.min(144, width - l - w - 15);
                int px = l + w + 5;
                g.fill(px-2, y+6, px+pw+2, y+10+pw*72/112, PAPER);
                photograph.draw(g, px, y+8, pw, "", photo.join());
            }
            for (int i = 0; i < count; i++)
                g.drawString(font, lines.get(scroll+i), l+8, y+26+i*11, PAPER, false);
            g.drawString(font, lines.size() > rows() ? "滚轮翻阅 · 点击收起" : "点击收起", l+8, y+27+count*11, MINT, false);
        } else if (my >= y && my < bottom) {
            var hover = hit(mx, my);
            if (hover != null) g.renderTooltip(font, Component.literal(hover.title()), mx, my);
        }
        super.render(g, mx, my, partial);
        if (my >= height - 40 && my < height - 22) {
            long date = dateAt(mx);
            var label = date == 0 ? "相遇之前" : "第 " + date + " 天" + (scene.favorites().contains(date) ? " · 已收藏" : "");
            g.renderTooltip(font, Component.literal(label), mx, my);
        }
    }
}
