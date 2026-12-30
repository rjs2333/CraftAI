package longlong.worksite.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import longlong.worksite.Souvenir.Session;
import longlong.worksite.Souvenir.Source;
import longlong.worksite.SouvenirDesign;
import longlong.worksite.SouvenirDesign.Motif;
import longlong.worksite.SouvenirFiles;
import longlong.worksite.SouvenirPrint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import static longlong.worksite.Souvenir.text;
import static longlong.worksite.SouvenirPrint.*;

/** The draft, editable stamp and native texture live only while this screen is open. */
public final class SouvenirScreen extends Screen {
    private enum Page { DESIGN, NAME, CARVE, REVIEW, CHECKING, SAVED, ERROR, STALE }
    private static final int INK = 0xff142532, NIGHT = 0xff1c3544, GOLD = 0xffffd48a, PAPER = 0xffffefce;
    private final Session session;
    private final List<SouvenirDesign> drafts;
    private final List<Component> captions;
    private int choice;
    private Page page = Page.DESIGN;
    private SouvenirPrint print;
    private ResourceLocation texture;
    private DynamicTexture image;
    private Key consent;
    private String filename;
    private int left, top, w, pictureW, pictureH, row, cell;

    public static void open(Session session) {
        var mc = Minecraft.getInstance();
        JournalController.display(mc, () -> {
            if (!valid(mc, session)) return;
            if (JournalController.presenting() || mc.screen == null
                    || mc.screen instanceof ChatScreen || mc.screen instanceof SouvenirScreen) {
                mc.setScreen(new SouvenirScreen(session));
            } else mc.player.displayClientMessage(text("busy"), true);
        });
    }

    private static boolean valid(Minecraft mc, Session session) {
        return mc.getSingleplayerServer() == session.server() && !session.server().isPublished()
                && mc.level != null && mc.level.dimension().equals(session.dimension()) && mc.player != null
                && mc.player.getUUID().equals(session.owner()) && mc.player.isAlive() && !mc.player.isSpectator();
    }

    private SouvenirScreen(Session session) {
        super(text("title"));
        this.session = session;
        choice = session.initial();
        drafts = session.choices().stream().map(s -> new SouvenirDesign(s.ticket().opening())).toList();
        captions = session.choices().stream().map(Source::caption).toList();
    }

    private Source source() { return session.choices().get(choice); }
    private SouvenirDesign draft() { return drafts.get(choice); }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() { if (!valid(minecraft, session)) onClose(); }

    @Override public void removed() {
        if (texture != null) minecraft.getTextureManager().release(texture);
        super.removed();
    }

    private void refresh() {
        print = new SouvenirPrint(source().ticket(), draft());
        if (image == null) {
            image = new DynamicTexture(WIDTH, HEIGHT, false);
            texture = minecraft.getTextureManager().register("ourscraft_souvenir", image);
        }
        var pixels = image.getPixels();
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                pixels.setPixelRGBA(x, y, FastColor.ABGR32.fromArgb32(print.argb(x, y)));
            }
        }
        image.upload();
    }

    private void change(Runnable edit) {
        edit.run();
        refresh();
        rebuildWidgets();
    }

    private void show(Page next) {
        page = next;
        rebuildWidgets();
    }

    @Override protected void init() {
        if (print == null) refresh();
        double scale = minecraft.getWindow().getGuiScale();
        double fit = Math.min(3, Math.min((width - 30.) / WIDTH, (height - 104.) / HEIGHT));
        double zoom = Math.max(1, Math.floor(scale * fit)) / scale;
        pictureW = (int) Math.round(WIDTH * zoom);
        pictureH = (int) Math.round(HEIGHT * zoom);
        w = Math.max(Math.min(364, width - 10), pictureW + 20);
        left = (width - w) / 2;
        top = (height - pictureH - 94) / 2;
        row = top + pictureH + 46;
        consent = null;

        if (page == Page.DESIGN && session.choices().size() > 1) {
            addRenderableWidget(new Key(left + w - 128, top + 3, 98, 17,
                    text(source().ticket().opening() ? "to_lamps" : "to_opening"), false,
                    () -> change(() -> choice = (choice + 1) % drafts.size())));
        }
        addRenderableWidget(new Key(left + w - 24, top + 3, 18, 17, Component.literal("×"), false, this::onClose));
        var d = draft();
        switch (page) {
            case DESIGN -> {
                button(0, 4, 0, text("color", text("ink." + d.palette().name().toLowerCase(Locale.ROOT))), false,
                        () -> change(d::nextPalette));
                button(1, 4, 0, text("carve"), false, () -> show(Page.CARVE));
                button(2, 4, 0, text("name", word(d.name())), false, () -> show(Page.NAME));
                button(3, 4, 0, text("note", word(d.note())), false, () -> change(d::nextNote));
                button(0, 3, 1, text("discard"), false, this::onClose);
                button(1, 3, 1, text("album"), false, this::album);
                button(2, 3, 1, text("review"), true, () -> show(Page.REVIEW));
            }
            case NAME -> {
                button(0, 3, 0, text("first", d.prefix()), false, () -> change(d::nextFirst));
                button(1, 3, 0, text("second", d.middle()), false, () -> change(d::nextSecond));
                button(2, 3, 0, text("suffix", word(d.suffix())), false, () -> change(d::nextShop));
                button(0, 1, 1, text("finish_name"), true, () -> show(Page.DESIGN));
            }
            case CARVE -> {
                cell = Math.min(21, Math.min(pictureH / 11, (w / 2 - 22) / 11));
                addRenderableWidget(new Grid(left + w / 4 - 11 * cell / 2, top + 25 + (pictureH - 11 * cell) / 2));
                for (var motif : Motif.values()) {
                    button(motif.ordinal(), 4, 0, text("motif." + motif.name().toLowerCase(Locale.ROOT)), false,
                            () -> { draft().carve(motif); refresh(); });
                }
                button(0, 1, 1, text("finish_carve"), true, () -> show(Page.DESIGN));
            }
            case REVIEW -> {
                // Not under the first click, and disabled until this exact proof has been drawn.
                consent = button(0, 2, 1, text("consent"), true, this::confirm);
                consent.active = false;
                button(1, 2, 1, text("edit"), false, () -> show(Page.DESIGN));
            }
            case ERROR, SAVED -> {
                button(0, 2, 1, text("edit"), false, () -> show(Page.DESIGN));
                button(1, 2, 1, text("close"), true, this::onClose);
            }
            case STALE -> button(0, 1, 1, text("close"), true, this::onClose);
            case CHECKING -> {}
        }
    }

    private Component word(String value) {
        return value.isEmpty() ? text("none") : Component.literal(value);
    }

    private Key button(int column, int count, int line, Component label, boolean primary, Runnable action) {
        int gap = 4;
        int x = column * (w - 16) / count;
        int end = (column + 1) * (w - 16) / count;
        return addRenderableWidget(new Key(left + 10 + x, row + line * 22, end - x - gap, 19, label, primary, action));
    }

    private void album() {
        if (!valid(minecraft, session)) return;
        JournalController.visit(this, "album");
    }

    private void confirm() {
        if (page != Page.REVIEW || consent == null || !consent.active || !valid(minecraft, session)) return;
        var reviewed = print;
        show(Page.CHECKING);
        session.recheck(source()).whenComplete((ok, error) -> minecraft.execute(() -> {
            if (minecraft.screen != this || page != Page.CHECKING || !valid(minecraft, session)) return;
            if (error != null || !Boolean.TRUE.equals(ok) || print != reviewed) {
                show(Page.STALE);
                return;
            }
            try {
                filename = SouvenirFiles.save(minecraft.gameDirectory.toPath(), reviewed);
                show(Page.SAVED);
            } catch (IOException | SecurityException failed) {
                show(Page.ERROR);
            }
        }));
    }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float partial) {}

    @Override public void render(GuiGraphics g, int mx, int my, float time) {
        g.fill(0, 0, width, height, 0x90081521);
        g.fill(left - 2, top - 2, left + w + 2, row + 50, INK);
        g.fill(left, top, left + w, row + 48, NIGHT);
        g.fill(left, top + 22, left + w, row - 2, INK);
        Component heading = switch (page) {
            case NAME -> text("title.name");
            case CARVE -> text("title.carve");
            case REVIEW, CHECKING, STALE, ERROR, SAVED -> text("title.proof");
            default -> title;
        };
        g.drawString(font, heading, left + 10, top + 8, GOLD, false);
        int cx = left + w / 2;
        if (page == Page.CARVE) {
            int side = Math.min(pictureH, w / 2 - 20);
            g.blit(texture, left + w * 3 / 4 - side / 2, top + 25 + (pictureH - side) / 2,
                    side, side, 184f, 32f, 54, 54, WIDTH, HEIGHT);
        } else {
            g.blit(texture, cx - pictureW / 2, top + 25, pictureW, pictureH, 0f, 0f, WIDTH, HEIGHT, WIDTH, HEIGHT);
        }
        var caption = page == Page.CARVE ? text("grid") : captions.get(choice);
        label(g, caption, cx, row - 15, w - 20, PAPER);
        var notice = switch (page) {
            case REVIEW -> text("path", WIDTH * SCALE, HEIGHT * SCALE, SouvenirFiles.DIRECTORY);
            case CHECKING -> text("checking");
            case SAVED -> text("saved", SouvenirFiles.DIRECTORY, filename);
            case ERROR -> text("error", SouvenirFiles.DIRECTORY);
            case STALE -> text("stale");
            default -> null;
        };
        if (notice != null) label(g, notice, cx, row + 6, w - 14, GOLD);
        super.render(g, mx, my, time);
        if (page == Page.REVIEW) consent.active = true;
        if (my >= row - 19 && my < row - 3 && font.width(caption) > w - 20) {
            g.renderTooltip(font, font.split(caption, w - 36), mx, my);
        }
        if (notice != null && my >= row && my < row + 20 && font.width(notice) > w - 14) {
            g.renderTooltip(font, font.split(notice, w - 36), mx, my);
        }
    }

    private void label(GuiGraphics g, Component value, int cx, int y, int max, int color) {
        String s = value.getString();
        if (font.width(s) > max) s = font.plainSubstrByWidth(s, max - font.width("…")) + "…";
        g.drawString(font, s, cx - font.width(s) / 2, y, color, false);
    }

    private final class Key extends AbstractButton {
        private final boolean primary;
        private final Runnable action;

        Key(int x, int y, int w, int h, Component label, boolean primary, Runnable action) {
            super(x, y, w, h, label);
            this.primary = primary;
            this.action = action;
        }

        @Override public void onPress() {
            if (active && children().contains(this)) action.run();
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float time) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean lit = isHoveredOrFocused();
            int color = primary ? (lit ? 0xffffe5a9 : GOLD) : (lit ? 0xff3a6e78 : 0xff2c515f);
            g.fill(x, y, x + w, y + h, primary ? 0xffbb7744 : INK);
            g.fill(x, y, x + w, y + h - 2, color);
            if (lit) g.fill(x, y, x + 2, y + h - 2, primary ? 0xffbc693a : GOLD);
            label(g, getMessage(), x + w / 2, y + (h - 10) / 2, w - 6, primary ? INK : PAPER);
        }
    }

    private final class Grid extends AbstractButton {
        private int col = 5, rowIndex = 5;

        Grid(int x, int y) { super(x, y, cell * 11, cell * 11, text("grid")); }

        @Override public void onClick(double x, double y) {
            col = (int) (x - getX()) / cell;
            rowIndex = (int) (y - getY()) / cell;
            onPress();
        }

        @Override public void onPress() {
            draft().toggle(col, rowIndex);
            refresh();
        }

        @Override public boolean keyPressed(int key, int scan, int mods) {
            switch (key) {
                case InputConstants.KEY_LEFT -> col = Math.max(0, col - 1);
                case InputConstants.KEY_RIGHT -> col = Math.min(10, col + 1);
                case InputConstants.KEY_UP -> rowIndex = Math.max(0, rowIndex - 1);
                case InputConstants.KEY_DOWN -> rowIndex = Math.min(10, rowIndex + 1);
                default -> { return super.keyPressed(key, scan, mods); }
            }
            return true;
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float time) {
            for (int j = 0; j < 11; j++) {
                for (int i = 0; i < 11; i++) {
                    int x = getX() + i * cell, y = getY() + j * cell;
                    boolean lit = isHovered() ? mx >= x && mx < x + cell && my >= y && my < y + cell
                            : isFocused() && i == col && j == rowIndex;
                    if (lit) g.fill(x, y, x + cell, y + cell, 0xffff7156);
                    int inset = lit ? 2 : 1;
                    g.fill(x + inset, y + inset, x + cell - inset, y + cell - inset,
                            draft().ink(i, j) ? GOLD : 0xff345765);
                }
            }
        }
    }
}
