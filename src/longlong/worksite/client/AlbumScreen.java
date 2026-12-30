package longlong.worksite.client;

import java.util.List;
import java.util.Locale;
import longlong.worksite.Album;
import longlong.worksite.JournalMemory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import static longlong.worksite.Album.*;

/** The left leaf is a print; the right leaf holds a caption and a live citation back to the original book. */
@EventBusSubscriber(modid = "longlong_worksite_observer", value = Dist.CLIENT)
public final class AlbumScreen extends Screen {
    private enum Mode { BROWSE, SOURCE, EDIT, DELETE }
    private static final int INK = 0xFF362719, SOFT = 0xFF695539, TEAL = 0xFF185E54;
    private final Album session;
    private final AlbumArt art = new AlbumArt();
    private View view;
    private Page page;
    private boolean choosing;
    private Mode mode = Mode.BROWSE;
    private String notice, draft = "";
    private boolean temporary, busy, refreshing;
    private Photo preview;
    private EditBox input;
    private int captureTicks, poll;
    private int left, top, split, right, bottom, x, available;
    private Component tooltip;

    public static void open(Album session, View view) {
        var mc = Minecraft.getInstance();
        JournalController.display(mc, () -> {
            if (valid(mc, session) && (JournalController.presenting() || mc.screen == null
                    || mc.screen instanceof ChatScreen || mc.screen instanceof AlbumScreen))
                mc.setScreen(new AlbumScreen(session, view));
        });
    }

    private static boolean valid(Minecraft mc, Album session) {
        return mc.level != null && mc.player != null && mc.player.isAlive() && !mc.player.isSpectator()
                && session.matches(mc.getSingleplayerServer(), mc.player.getUUID(), mc.level.dimension().location().toString());
    }

    private AlbumScreen(Album session, View view) {
        super(text("title"));
        this.session = session;
        this.view = view;
        notice = view.notice();
        page = view.pages().isEmpty() ? null : view.pages().getFirst();
        if (view.focus() > 0) {
            page = saved(view.focus());
            mode = Mode.SOURCE;
            notice = "checked";
        }
    }

    private Page saved(int id) {
        return view.pages().stream().filter(p -> p.id() == id).findFirst().orElse(null);
    }

    private List<Page> shelf() { return choosing ? view.choices() : view.pages(); }

    private void browse(boolean choices, int index) {
        mode = Mode.BROWSE;
        choosing = choices;
        page = shelf().isEmpty() ? null : shelf().get(Math.floorMod(index, shelf().size()));
        notice = view.notice();
        discard();
        rebuildWidgets();
    }

    private void flip(int delta) { browse(choosing, shelf().indexOf(page) + delta); }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        var before = input;
        boolean handled = super.mouseClicked(mx, my, button);
        // A click focuses the old button after it runs. Hand typing to the newly opened caption instead.
        if (input != null && input != before) setFocused(input);
        return handled;
    }

    @Override public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (mode != Mode.BROWSE || busy || vertical == 0 || shelf().size() < 2) return false;
        flip(vertical > 0 ? -1 : 1);
        return true;
    }

    private void discard() {
        preview = null;
        captureTicks = 0;
        draft = "";
        temporary = false;
    }

    private void back() {
        if (busy) return;
        if (page != null && page.place() && !page.saved()) {
            browse(choosing, 0);
            return;
        }
        mode = Mode.BROWSE;
        notice = view.notice();
        discard();
        rebuildWidgets();
    }

    @Override public void onClose() {
        if (mode != Mode.BROWSE && !busy) back();
        else super.onClose();
    }

    @Override public void removed() {
        discard();
        art.release();
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float time) {}

    @Override public void tick() {
        if (!valid(minecraft, session)) {
            super.onClose();
            return;
        }
        if (captureTicks > 0 && --captureTicks == 0) {
            notice = "capture_failed";
            rebuildWidgets();
        }
        if (++poll >= 20 && !busy && !refreshing) request(Action.REFRESH);
    }

    private void request(Action action) {
        if (busy || action == Action.ADD && captureTicks > 0) return;
        poll = 0;
        if (action == Action.REFRESH) refreshing = true;
        else busy = true;
        var mc = minecraft;
        session.request(action, page, draft.strip(), temporary, action == Action.ADD ? preview : null)
                .whenComplete((state, error) -> mc.execute(() -> {
                    if (mc.screen != this) return;
                    if (action == Action.REFRESH) {
                        refreshing = false;
                        if (busy) return;
                    } else busy = false;
                    if (error != null || state == null || !valid(mc, session)) {
                        if (mc.player != null) mc.player.displayClientMessage(text("unavailable"), true);
                        super.onClose();
                        return;
                    }
                    accept(action, state);
                }));
    }

    private void accept(Action action, View state) {
        int index = page == null ? 0 : shelf().indexOf(page);
        var previous = view;
        boolean hadHere = view.here() != null && view.here().saved();
        boolean changedShelves = !state.shelves().equals(view.shelves());
        int count = shelf().size();
        view = state;
        if (action == Action.MANUAL || action == Action.SUGGESTED) {
            browse(true, 0);
            return;
        }
        if (action == Action.REVISIT) {
            if (state.here() != null && state.here().saved()) browse(false, state.pages().indexOf(state.here()));
            else notice = "not_here";
            return;
        }
        if (action == Action.REVEAL || action == Action.CONCEAL) {
            int first = 0;
            if (action == Action.REVEAL) {
                for (var candidate : state.pages()) {
                    if (Album.find(previous, candidate) == null) break;
                    first++;
                }
            }
            browse(false, first);
            return;
        }
        var updated = Album.find(state, page);
        if (action == Action.REFRESH) {
            if (updated != null || page == null && shelf().isEmpty()) {
                page = updated;
                if (!state.notice().isEmpty()) notice = state.notice();
                if (mode == Mode.BROWSE && (changedShelves || count != shelf().size()
                        || hadHere != (state.here() != null && state.here().saved()))) rebuildWidgets();
                return;
            }
            boolean vanished = page != null;
            browse(choosing, Math.max(index, 0));
            if (vanished) notice = "missing";
            return;
        }
        notice = state.notice();
        if (notice.equals("bad_title") || notice.equals("full")) return;
        discard();
        if (action == Action.CHECK && updated != null) {
            page = updated;
            mode = Mode.SOURCE;
        } else {
            mode = Mode.BROWSE;
            choosing = false;
            page = state.focus() > 0 ? saved(state.focus()) : state.pages().isEmpty() ? null
                    : state.pages().get(Math.clamp(index, 0, state.pages().size() - 1));
        }
        rebuildWidgets();
    }

    private void edit(Page target) {
        if (target == null) {
            notice = "not_here";
            return;
        }
        discard();
        page = target;
        draft = target.title();
        notice = "";
        mode = Mode.EDIT;
        rebuildWidgets();
    }

    private void here() {
        if (view.shelves().privatePlaces() && view.here() == null) request(Action.REVISIT);
        else if (view.here() != null && view.here().saved()) browse(false, view.pages().indexOf(view.here()));
        else edit(view.here());
    }

    @SubscribeEvent public static void worldFrame(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        var mc = Minecraft.getInstance();
        if (!(mc.screen instanceof AlbumScreen screen) || screen.captureTicks == 0) return;
        screen.captureTicks = 0;
        if (!valid(mc, screen.session) || mc.getCameraEntity() != mc.player) {
            screen.notice = "capture_failed";
        } else {
            try {
                screen.preview = AlbumArt.capture(mc);
                screen.notice = "preview";
            } catch (RuntimeException failed) {
                screen.notice = "capture_failed";
            }
        }
        screen.rebuildWidgets();
    }

    @Override protected void init() {
        input = null;
        int w = Math.min(width - 12, 430), h = Math.min(height - 12, 254);
        left = (width - w) / 2;
        top = (height - h) / 2;
        right = left + w;
        bottom = top + h;
        split = left + Math.min(144, w * 36 / 100);
        x = split + 10;
        available = right - x - 10;
        if (mode == Mode.BROWSE) {
            var shelves = view.shelves();
            int tab = (available - 28) / 2;
            button(x, top + 8, tab, text("shelf"), !choosing, () -> browse(false, 0));
            button(x + tab + 4, top + 8, tab, shelves.manual() ? JournalMemory.text("album.manual") : text("pick"),
                    choosing, () -> browse(true, 0));
            button(right - 28, top + 8, 18, Component.literal("×"), false, this::onClose);
            if (choosing && (shelves.canPickManually() || shelves.manual())) {
                button(left + 9, bottom - 53, split - left - 18,
                        JournalMemory.text(shelves.manual() ? "album.auto" : "album.manual"), false,
                        () -> request(shelves.manual() ? Action.SUGGESTED : Action.MANUAL));
            } else if (!choosing && (shelves.hasHidden() || shelves.reveal())) {
                button(left + 9, bottom - 53, split - left - 18,
                        JournalMemory.text(shelves.reveal() ? "album.conceal" : "album.reveal"), false,
                        () -> request(shelves.reveal() ? Action.CONCEAL : Action.REVEAL));
            }
            if (shelf().size() > 1) {
                button(left + 9, bottom - 28, 20, Component.literal("<"), false, () -> flip(-1));
                button(split - 29, bottom - 28, 20, Component.literal(">"), false, () -> flip(1));
            }
            if (page != null) {
                row(bottom - 105, text("cite", page.code(), date()), false, () -> request(Action.CHECK));
                if (page.saved()) {
                    pair(bottom - 52, "rename", () -> edit(page), "delete", () -> {
                        mode = Mode.DELETE;
                        notice = "";
                        rebuildWidgets();
                    });
                } else row(bottom - 52, text("collect"), true, () -> edit(page));
            } else if (!choosing) row(bottom - 52, text("select"), true, () -> browse(true, 0));
            var hereLabel = shelves.privatePlaces() ? JournalMemory.text("album.revisit")
                    : text(view.here() != null && view.here().saved() ? "here_saved" : "here");
            row(bottom - 28, hereLabel, page == null && choosing, this::here);
        } else if (mode == Mode.EDIT) {
            input = addRenderableWidget(new EditBox(font, x + 1, top + 42, available - 2, 19, text("name")));
            input.setMaxLength(48);
            input.setHint(text("name"));
            input.setValue(draft);
            input.setResponder(value -> draft = value);
            setInitialFocus(input);
            if (!page.saved()) {
                row(top + 68, text(temporary ? "week" : "keep"), false, () -> {
                    temporary = !temporary;
                    rebuildWidgets();
                });
                if (page.place()) row(top + 91, text(preview == null ? "take" : "remove_photo"), false, () -> {
                    notice = "";
                    if (preview == null) captureTicks = 40;
                    else preview = null;
                    rebuildWidgets();
                });
            }
            pair(bottom - 28, "save", () -> request(page.saved() ? Action.RENAME : Action.ADD), "cancel", this::back);
        } else if (mode == Mode.SOURCE) {
            row(bottom - 52, text("check"), true, () -> request(Action.CHECK));
            row(bottom - 28, text("back"), false, this::back);
        } else pair(bottom - 28, "erase", () -> request(Action.DELETE), "cancel", this::back);
    }

    private Component date() {
        return page.source().day() == 0 ? text("undated") : text("day", page.source().day());
    }

    private void pair(int y, String primary, Runnable submit, String secondary, Runnable cancel) {
        int w = (available - 5) / 2;
        button(x, y, w, text(primary), true, submit);
        button(x + w + 5, y, available - w - 5, text(secondary), false, cancel);
    }

    private void row(int y, Component label, boolean primary, Runnable action) {
        button(x, y, available, label, primary, action);
    }

    private void button(int bx, int by, int w, Component label, boolean primary, Runnable action) {
        addRenderableWidget(new AbstractButton(bx, by, w, 19, label) {
            @Override public void onPress() { if (!busy) action.run(); }
            @Override protected void updateWidgetNarration(NarrationElementOutput out) { defaultButtonNarrationText(out); }

            @Override protected void renderWidget(GuiGraphics g, int mx, int my, float time) {
                int px = getX(), py = getY(), width = getWidth();
                boolean hover = isHoveredOrFocused();
                boolean destructive = primary && mode == Mode.DELETE;
                int fill = primary ? hover ? 0xFF277B69 : 0xFF1E6458 : hover ? 0xFFFFCE80 : 0xFFE8C88F;
                if (destructive) fill = hover ? 0xFFB34D3A : 0xFF943C2F;
                g.fill(px, py, px + width, py + 19, destructive ? 0xFF64241D : primary ? 0xFF11423E : 0xFFAB8554);
                g.fill(px, py, px + width, py + 17, fill);
                String content = fit(label, width - 5);
                if (hover && !content.equals(label.getString())) tooltip = label;
                g.drawString(font, content, px + (width - font.width(content)) / 2, py + 4,
                        primary ? 0xFFFFFFFF : INK, false);
            }
        });
    }

    private String fit(Component label, int width) {
        String value = label.getString();
        return font.width(value) <= width ? value : font.plainSubstrByWidth(value, width - font.width("…")) + "…";
    }

    private void line(GuiGraphics g, Component label, int y, int color) {
        g.drawString(font, fit(label, available), x, y, color, false);
    }

    private void block(GuiGraphics g, Component label, int y, int lines, int color, int mx, int my) {
        var parts = font.split(label, available);
        for (int i = 0; i < Math.min(parts.size(), lines); i++)
            g.drawString(font, parts.get(i), x, y + i * 11, color, false);
        if (parts.size() > lines) {
            g.drawString(font, "…", right - 9, y + (lines - 1) * 11, color, false);
            if (mx >= x && mx < right && my >= y && my < y + lines * 11) tooltip = label;
        }
    }

    private void print(GuiGraphics g) {
        int w = split - left, imageWidth = Math.min(Photo.WIDTH, w - 22);
        int px = left + (w - imageWidth) / 2, py = top + 34;
        int h = imageWidth * Photo.HEIGHT / Photo.WIDTH;
        var image = preview == null && page != null ? page.photo() : preview;
        g.drawString(font, "ourscraft", left + 11, top + 11, 0xFFFFD584, false);
        g.fill(px - 4, py - 3, px + imageWidth + 5, py + h + 20, 0xFF0C202D);
        g.fill(px - 5, py - 5, px + imageWidth + 5, py + h + 18, 0xFFFFF6DD);
        art.draw(g, px, py, imageWidth, page == null ? "empty" : page.source().scene(), image);
        g.drawString(font, fit(text(image == null ? "drawing" : "photo"), imageWidth), px, py + h + 5, SOFT, false);
        g.fill(left + w / 2 - 11, py - 9, left + w / 2 + 11, py, 0xDDDEB373);
        var label = page == null ? title : page.source().label();
        var lines = font.split(label, w - 18);
        for (int i = 0; i < Math.min(2, lines.size()); i++)
            g.drawString(font, lines.get(i), left + 9, py + h + 31 + 11 * i, 0xFFFFE6AC, false);
        if (page != null && page.saved())
            g.drawString(font, "A" + page.id(), left + 9, py + h + 59, 0xFFA1C9C2, false);
        if (mode == Mode.BROWSE && page != null) {
            String count = (shelf().indexOf(page) + 1) + " / " + shelf().size();
            g.drawString(font, count, left + (w - font.width(count)) / 2, bottom - 23, 0xFFF5EBD0, false);
        }
    }

    @Override public void render(GuiGraphics g, int mx, int my, float time) {
        tooltip = null;
        g.fill(0, 0, width, height, 0x65080F1F);
        g.fill(left - 2, top - 2, right + 2, bottom + 2, 0xFF101D29);
        g.fill(left, top, split, bottom, 0xFF1C3342);
        g.fill(split, top, right, bottom, 0xFFFFF1CF);
        g.fill(split, top, split + 2, bottom, 0xFFE0BB82);
        g.fill(x, top + 32, right - 10, top + 33, 0xFFD9BD8E);
        print(g);
        if (page == null) {
            var shelves = view.shelves();
            boolean hidden = !choosing && shelves.hasHidden();
            line(g, hidden ? JournalMemory.text("album.hidden") : text(choosing ? "no_choices" : "empty"),
                    top + 48, TEAL);
            var hint = hidden ? JournalMemory.text("album.hidden_hint")
                    : choosing && shelves.manual() ? JournalMemory.text("album.manual_empty")
                    : choosing && shelves.canPickManually() ? JournalMemory.text("album.pick_hint")
                    : text(choosing ? "how" : "welcome");
            block(g, hint, top + 72, 6, SOFT, mx, my);
        } else {
            var kind = text("kind." + page.source().kind().name().toLowerCase(Locale.ROOT));
            var name = page.saved() ? Component.literal(page.title()) : page.source().label();
            switch (mode) {
                case BROWSE -> {
                    line(g, kind, top + 41, TEAL);
                    block(g, name, top + 58, 2, INK, mx, my);
                    var detail = page.source().kind() == Kind.PLAYER_REPORT ? text("reported") : page.source().detail();
                    block(g, detail, top + 85, (bottom - top - 193) / 11, SOFT, mx, my);
                    if (notice.isEmpty() && page.saved())
                        line(g, text(page.until() == 0 ? "stored" : "limited", page.day()), bottom - 75, SOFT);
                }
                case SOURCE -> {
                    line(g, text("source", page.code(), kind), top + 13, TEAL);
                    line(g, date(), top + 43, INK);
                    if (page.saved()) line(g, text("clock", page.day(), page.tick()), top + 59, SOFT);
                    block(g, page.source().detail(), top + 81, (bottom - top - 164) / 11, INK, mx, my);
                }
                case EDIT -> {
                    line(g, text(page.saved() ? "rename" : page.place() ? "here" : "collect"), top + 13, TEAL);
                    block(g, text(page.saved() ? "rename_hint" : page.place() ? "privacy" : "scope"),
                            page.place() && !page.saved() ? top + 117 : top + 99, 5, SOFT, mx, my);
                }
                case DELETE -> {
                    line(g, text("question"), top + 13, 0xFF9E4637);
                    block(g, name, top + 48, 2, INK, mx, my);
                    block(g, text("consequence"), top + 90, 6, SOFT, mx, my);
                }
            }
        }
        if (!notice.isEmpty())
            block(g, text(notice), bottom - (mode == Mode.EDIT || mode == Mode.DELETE ? 54 : 79), 2, TEAL, mx, my);
        super.render(g, mx, my, time);
        if (tooltip != null) g.renderTooltip(font, font.split(tooltip, Math.min(width - 36, 235)), mx, my);
    }
}
