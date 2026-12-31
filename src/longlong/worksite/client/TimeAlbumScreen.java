package longlong.worksite.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import longlong.worksite.Album;
import longlong.worksite.Shore;
import longlong.worksite.ShoreArt;
import longlong.worksite.ShoreData;
import longlong.worksite.ShoreData.Memory;
import longlong.worksite.ShoreData.Scene;
import longlong.worksite.TimeAlbum;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.world.item.Items;

/** The cover is still. Only the owner's actual memories can turn into pages. */
final class TimeAlbumScreen extends JournalFrame {
    private static final int COVER = -2, TITLE = -1, CLOTH = 0xff163e42, BRASS = 0xffd7b579;
    private TimeAlbum.Book book;
    private Scene scene;
    private CompletableFuture<TimeAlbum.Book> reading;
    private CompletableFuture<Album.Photo> original;
    private final AlbumArt snapshot = new AlbumArt();
    private ResourceLocation picture;
    private int page = COVER, ticks, split, scroll, lines;
    private boolean enlarged, confirming;
    private String notice = "";
    private int noticeUntil;

    TimeAlbumScreen(Screen parent) {
        super(parent, Component.literal("我们的时光画卷"), Items.WRITABLE_BOOK);
    }

    @Override protected void init() {
        layout(610, 344);
        split = x + panel * 59 / 100;
        if (scene != null) turn(page);
        request("", "");
    }

    private Memory current() { return page < 0 ? null : scene.memories().get(page); }

    private void request(String action, String value) {
        if (session == null || !session.current(minecraft)) return;
        String identity = scene == null ? "" : scene.identity();
        long day = current() == null ? 0 : current().day();
        reading = session.server().submit(() -> TimeAlbum.open(session.server(), session.owner(),
                session.dimension(), identity, action, day, value));
    }

    @Override public void tick() {
        super.tick();
        if (minecraft.screen != this) return;
        if (reading != null && reading.isDone()) {
            var fresh = reading.join();
            reading = null;
            if (fresh == null) { onClose(); return; }
            if (!fresh.notice().isEmpty()) {
                notice = fresh.notice();
                noticeUntil = ticks + 65;
            }
            if (fresh.pose() != null && fresh.notice().isEmpty()) {
                minecraft.setScreen(new PortraitPreview(fresh.pose()));
                return;
            }
            var next = fresh.scene();
            boolean reset = scene == null || !scene.identity().equals(next.identity());
            var previous = current();
            boolean changed = reset || !scene.theme().equals(next.theme()) || !scene.memories().equals(next.memories())
                    || !scene.favorites().equals(next.favorites()) || book.automatic() != fresh.automatic()
                    || !book.prints().equals(fresh.prints()) || !book.invitation().equals(fresh.invitation());
            scene = next;
            book = fresh;
            if (changed) {
                int target = reset ? COVER : page;
                if (!reset && previous != null) {
                    target = TITLE;
                    for (int i = 0; i < scene.memories().size(); i++)
                        if (scene.memories().get(i).id().equals(previous.id())) target = i;
                }
                turn(target);
            }
        }
        if (reading == null && ++ticks % 20 == 0) request("", "");
    }

    private void turn(int index) {
        release();
        confirming = false;
        page = Math.clamp(index, COVER, scene.memories().size() - 1);
        enlarged = false;
        scroll = 0;
        if (page == COVER) {
            var art = ShoreArt.render(ShoreData.cover(scene.theme()), 1, 0);
            var image = new NativeImage(384, 216, false);
            for (int v = 0; v < 216; v++)
                for (int u = 0; u < 384; u++)
                    image.setPixelRGBA(u, v, FastColor.ABGR32.fromArgb32(art.getRGB(u, v)));
            picture = minecraft.getTextureManager().register("ourscraft_cover", new DynamicTexture(image));
        } else if (page >= 0) {
            var m = current();
            var print = book.prints().get(m.id());
            if (print != null && print.png().length > 0) {
                try {
                    // The byte[] overload copies the entire PNG onto LWJGL's small thread stack.
                    var image = NativeImage.read(new java.io.ByteArrayInputStream(print.png()));
                    picture = minecraft.getTextureManager().register("ourscraft_print", new DynamicTexture(image));
                } catch (IOException unreadable) {
                    com.mojang.logging.LogUtils.getLogger().warn("Unreadable journal photograph", unreadable);
                }
            } else if (m.kind().equals("photo")) {
                String identity = scene.identity();
                original = session.server().submit(() -> Shore.photo(session.server(), session.owner(),
                        session.dimension(), identity, m.id()));
            }
        }
        controls();
    }

    @Override public void removed() { release(); }

    private void release() {
        if (picture != null) minecraft.getTextureManager().release(picture);
        picture = null;
        original = null;
        snapshot.release();
    }

    private boolean marked() { return current() != null && scene.favorites().contains(current().day()); }

    private void bookmark() {
        var memories = scene.memories();
        for (int i = 1; i <= memories.size(); i++) {
            int next = (Math.max(-1, page) + i) % memories.size();
            long day = memories.get(next).day();
            if (scene.favorites().contains(day) && (next == 0 || memories.get(next - 1).day() != day)) {
                turn(next);
                return;
            }
        }
    }

    private void controls() {
        clearWidgets();
        if (enlarged) return;
        closeKey();
        if (page == COVER) {
            int w = Math.min(78, (panel - 88) / 4);
            int left = x + (panel - w * 4 - 72) / 2;
            key(left+4*w, bottom-30, 72, 18, Component.literal("一起拍张照"), true,
                    () -> request("pose", book.invitation()));
            if (!book.invitation().isEmpty())
                key(right-92, y+6, 58, 16, Component.literal("这次不了"), false,
                        () -> request("decline", book.invitation()));
            key(left, bottom-30, w-3, 18, Component.literal("换封面"), false,
                    () -> minecraft.setScreen(new ShoreGallery(this, scene, theme -> request("theme", theme))));
            key(left+w, bottom-30, w-3, 18, Component.literal("看画境"), false,
                    () -> minecraft.setScreen(new ShoreScreen(parent)));
            key(left+2*w, bottom-30, w-3, 18, Component.literal("翻开相册"), true, () -> turn(TITLE));
            key(left+3*w, bottom-30, w-3, 18, Component.literal("最新一页"), false,
                    () -> turn(scene.memories().size()-1)).active = !scene.memories().isEmpty();
            return;
        }
        if (current() != null && (current().id().startsWith("snap:") || current().id().startsWith("duo:"))) {
            var remove = key(x+9,y+7,confirming ? 108 : 48,16,
                    Component.literal(confirming ? "确认删除照片和手记" : "删除照片"), false, () -> {
                        if (confirming) request("remove-print",current().id());
                        else { confirming = true; controls(); }
                    });
            remove.warn = confirming;
        }
        if (page == TITLE) {
            key((x+split)/2-44, bottom-56, 88, 17, Component.literal(book.automatic() ? "关闭自动摄影" : "开启自动摄影"),
                    book.automatic(), () -> request("camera", ""));
        }
        int w = Math.min(74, (panel - 16) / 5);
        int l = x + (panel - w*5) / 2;
        key(l, bottom-28, w-3, 17, Component.literal("封面"), false, () -> turn(COVER));
        key(l+w, bottom-28, w-3, 17, Component.literal("上一页"), false, () -> turn(page-1)).active = page >= 0;
        key(l+w*2, bottom-28, w-3, 17, Component.literal(marked() ? "取下书签" : "夹书签"), false,
                () -> request("favorite", "")).active = page >= 0 && current().day() > 0;
        key(l+w*3, bottom-28, w-3, 17, Component.literal("找书签"), false, this::bookmark).active =
                scene.memories().stream().anyMatch(m -> scene.favorites().contains(m.day()));
        key(l+w*4, bottom-28, w-3, 17, Component.literal("下一页"), true,
                () -> turn(page+1)).active = page + 1 < scene.memories().size();
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (scene == null) return super.keyPressed(key, scan, mods);
        switch (key) {
            case InputConstants.KEY_ESCAPE -> { if (enlarged) zoom(); else onClose(); }
            case InputConstants.KEY_LEFT -> turn(page-1);
            case InputConstants.KEY_RIGHT -> turn(page+1);
            case InputConstants.KEY_HOME -> turn(COVER);
            case InputConstants.KEY_END -> turn(scene.memories().size()-1);
            default -> { return super.keyPressed(key, scan, mods); }
        }
        return true;
    }

    private void zoom() {
        enlarged = !enlarged;
        controls();
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (enlarged) { zoom(); return true; }
        if (super.mouseClicked(mx, my, button)) return true;
        if (scene == null || button != 0 || mx < x || mx >= right || my < y+22 || my >= bottom-34) return false;
        if (page == COVER) turn(TITLE);
        else if (page >= 0 && picture != null && mx < split) zoom();
        else return false;
        return true;
    }

    @Override public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (page < 0 || enlarged) return false;
        scroll = Math.clamp(scroll - (int)Math.signum(dy), 0, Math.max(0, lines - capacity()));
        return true;
    }

    private int capacity() { return (bottom - y - 110) / 13; }

    private void label(GuiGraphics g, String text, int l, int t, int w, int color) {
        center(g, font, Component.literal(text), l, t, w, 12, color);
    }

    private void photo(GuiGraphics g, int l, int t, int w) {
        int h = w * 9 / 16;
        g.fill(l-4,t-4,l+w+6,t+h+7,0x40482416);
        g.fill(l-5,t-5,l+w+5,t+h+5,0xfffffcf1);
        g.blit(picture,l,t,w,h,0f,0f,1,1,1,1);
    }

    private void cover(GuiGraphics g) {
        g.renderOutline(x+6,y+6,panel-12,bottom-y-12,BRASS);
        g.fill(x+12,y+7,x+15,bottom-7,0xff0e3033);
        int w = Math.min(panel-52, (bottom-y-104)*16/9);
        int mid = x+panel/2;
        int top = y+42;
        photo(g, mid-w/2, top, w);
        g.pose().pushPose();
        g.pose().translate(mid, y+16, 0);
        g.pose().scale(1.5f,1.5f,1);
        g.drawCenteredString(font, title, 0, 0, GOLD);
        g.pose().popPose();
        label(g, book.invitation().isEmpty() ? book.world() + "   /   " + ShoreGallery.NAMES.get(ShoreData.THEMES.indexOf(scene.theme()))
                : "同伴想和你合影 · 点「一起拍张照」同意，倒计时可取消",
                x+16, bottom-51, panel-32, PAPER);
    }

    private void flyleaf(GuiGraphics g) {
        int w = split-x-26;
        var meeting = scene.memories().stream().filter(m -> m.kind().equals("meet")).findFirst().orElse(null);
        label(g, "我 们 的 时 光 画 卷", x+13, y+30, w, GREEN);
        g.fill(x+24,y+50,split-24,y+51,BRASS);
        label(g, book.world(), x+13, y+63, w, INK);
        boolean known = meeting != null && meeting.day() > 0;
        label(g, known ? "相遇于第 " + meeting.day() + " 天" : meeting == null ? "等一位同行的伙伴" : "相遇的日子没有记下",
                x+13, y+86, w, MUTED);
        label(g, known && scene.day() >= meeting.day() ? "一起走过了 " + (scene.day()-meeting.day()+1) + " 天"
                : "世界的第 " + scene.day() + " 天", x+13, y+103, w, MUTED);
        label(g, book.automatic() ? "新脚印可在本档保存照片和坐标" : "开启后，照片和坐标仅存本档",
                x+8, bottom-73, split-x-16, MUTED);
        int left = split+13;
        fit(g, Component.literal("写在扉页上"), left, y+32, right-left-10, GREEN);
        String message = scene.memories().isEmpty()
                ? "第一页先空着吧。等走进第一个村庄，或是捡起第一根原木，我们就有故事可以写了。"
                : "有一天，再翻到这里，你还会记得回家的路吗？\n\n这一页，留给沿途的小事。";
        g.drawWordWrap(font, Component.literal(message), left, y+55, right-left-15, INK);
        label(g, "—— 我们的时光画卷", left, bottom-61, right-left-10, MUTED);
    }

    private void doodle(GuiGraphics g, ShoreData.Art art, int left, int top, int w, int h) {
        var rows = art.at(ticks * 50L);
        int width = rows.getFirst().length(), height = rows.size();
        int size = Math.min(5, Math.min(w / width, h / height));
        if (size < 1) return;
        int x0 = left + (w - size*width)/2;
        int y0 = top + (h - size*height)/2;
        var colors = art.palette().stream().mapToInt(Integer::decode).toArray();
        for (int j = 0; j < height; j++) {
            for (int i = 0; i < width; i++) {
                int color = ShoreData.DIGITS.indexOf(rows.get(j).charAt(i));
                if (color < 0) continue;
                int u = x0+i*size, v = y0+j*size;
                g.fill(u, v, u+size, v+size, 0xff000000 | colors[color]);
            }
        }
    }

    private void page(GuiGraphics g) {
        var m = current();
        var print = book.prints().get(m.id());
        int w = Math.min(split-x-34, (bottom-y-105)*16/9);
        int l = (x+split-w)/2;
        int top = (y+bottom-58-w*9/16)/2;
        if (picture != null) {
            photo(g,l,top,w);
            if (bottom-y > 270 && panel > 430) label(g,"点照片放大", x+7, bottom-49, split-x-14, MUTED);
        } else if (original != null && original.getNow(null) != null) {
            int width = Math.min(w,(bottom-y-72)*112/72);
            snapshot.draw(g,(x+split-width)/2,(y+bottom-36-width*72/112)/2,width,"",original.join());
        } else if (m.art() != null) {
            doodle(g, m.art(), x+15, y+15, split-x-30, bottom-y-60);
        } else {
            int mid = (x+split)/2;
            int t = (y+bottom)/2-40;
            g.pose().pushPose();
            g.pose().translate(mid-16,t-16,0);
            g.pose().scale(2,2,1);
            g.renderItem(Items.WRITABLE_BOOK.getDefaultInstance(),0,0);
            g.pose().popPose();
            label(g,"这一页，留给文字", x+8, t+30, split-x-16, MUTED);
        }
        int left = split+13, room = right-left-14;
        if (marked()) {
            g.fill(right-48,y+3,right-35,y+29,RED);
            for (int j=0;j<6;j++) g.fill(right-48+j,y+29+j,right-35-j,y+30+j,RED);
        }
        fit(g,Component.literal(m.day() > 0 ? "第 " + m.day() + " 天" : "旧日手记"),left,y+20,room-32,GREEN);
        fit(g,Component.literal(m.title()),left,y+40,room,INK);
        g.fill(left,y+55,right-14,y+56,BRASS);
        String text = m.story();
        if (m.note() != null) text += "\n\n同伴手记\n" + m.note();
        if (m.art() != null) text += "\n\n" + m.art().title() + "\n" + m.art().story();
        var body = font.split(Component.literal(text),room);
        lines = body.size();
        int n = Math.min(capacity(), lines-scroll);
        for (int i=0;i<capacity();i++) {
            int t = y+65+13*i;
            g.fill(left,t+10,right-14,t+11,0x26a8814f);
            if (i<n) g.drawString(font,body.get(scroll+i),left,t,INK,false);
        }
        if (picture != null && m.art() != null && n < capacity())
            doodle(g, m.art(), left, y+65+n*13, room, (capacity()-n)*13);
        if (lines > capacity()) label(g,"滚轮阅读",left,bottom-45,room,MUTED);
        if (print != null) label(g,print.place(),x+7,picture == null ? bottom-52 : top+w*9/16+10,split-x-14,MUTED);
        label(g,(page+1) + " / " + scene.memories().size(),left,y+6,room-23,MUTED);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        g.fill(0,0,width,height,0xb009151f);
        if (scene == null) return;
        if (enlarged) {
            int w = Math.min(width-20,(height-22)*16/9);
            photo(g,(width-w)/2,(height-w*9/16)/2,w);
            return;
        }
        g.fill(x-2,y-2,right+2,bottom+2,0xff0c2429);
        g.fill(x,y,right,bottom,CLOTH);
        if (page == COVER) cover(g);
        else {
            g.fill(x+5,y+7,right-5,bottom-4,0xffbc986b);
            g.fill(x+5,y+4,right-5,bottom-7,PAPER);
            for (int k=0;k<9;k++) g.fill(split-k,y+4,split+k+1,bottom-7,0x0e59391b);
            if (page == TITLE) flyleaf(g);
            else page(g);
        }
        if (ticks < noticeUntil) {
            g.fill(x+8,bottom-56,right-8,bottom-34,CLOTH);
            label(g,notice,x+9,bottom-51,panel-18,GOLD);
        }
        super.render(g,mx,my,partial);
    }
}
