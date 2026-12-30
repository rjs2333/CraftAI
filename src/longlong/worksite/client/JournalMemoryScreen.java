package longlong.worksite.client;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BiConsumer;
import longlong.worksite.JournalMemory;
import longlong.worksite.JournalMemory.Column;
import longlong.worksite.JournalMemory.Note;
import longlong.worksite.JournalMemory.Notebook;
import longlong.worksite.JournalMemory.Rules;
import longlong.worksite.JournalMemory.Snapshot;
import longlong.worksite.JournalMemory.Status;
import longlong.worksite.JournalMemory.Topic;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import static longlong.worksite.JournalMemory.text;

/** The editor changes presentation rules. All destructive actions stay in the native album or journal review. */
public final class JournalMemoryScreen extends Screen {
    private enum Pane { RANGE, MANAGE, NOTES }
    private enum Tone { GOLD, GREEN, ON, OFF, REMOVE }

    private record Session(MinecraftServer server, UUID id, ResourceKey<Level> dimension) {
        static Session capture(Minecraft mc) {
            var server = mc.getSingleplayerServer();
            if (server == null || server.isPublished() || mc.level == null || mc.player == null
                    || !mc.player.isAlive() || mc.player.isSpectator()) return null;
            return new Session(server, mc.player.getUUID(), mc.level.dimension());
        }

        boolean current(Minecraft mc) {
            return server == mc.getSingleplayerServer() && !server.isPublished() && mc.level != null
                    && dimension.equals(mc.level.dimension()) && mc.player != null && id.equals(mc.player.getUUID())
                    && mc.player.isAlive() && !mc.player.isSpectator();
        }

        CompletableFuture<Snapshot> read() {
            return server.submit(() -> JournalMemory.read(server, id, dimension));
        }

        CompletableFuture<Snapshot> save(Rules expected, Rules draft) {
            return server.submit(() -> JournalMemory.save(server, id, dimension, expected, draft));
        }

        CompletableFuture<Notebook> notes() {
            return server.submit(() -> JournalMemory.notebook(server, id, dimension));
        }
    }

    private static final int NIGHT = 0xFF193447, GOLD = 0xFFFFDA89, PAPER = 0xFFFFF1D3, LINE = 0xFFD8B982;
    private static final int INK = 0xFF392C21, SOFT = 0xFF69533E, TEAL = 0xFF145D54, RUST = 0xFF903A2A;
    private static final List<Topic> TOPICS = List.of(Topic.values());
    private final Screen parent;
    private final BiConsumer<Screen, String> visit;
    private final Session session;
    private Pane pane = Pane.RANGE;
    private Snapshot snapshot;
    private Rules draft;
    private Notebook notebook;
    private CompletableFuture<Snapshot> settings;
    private CompletableFuture<Notebook> pages;
    private boolean fresh = true, saving;
    private String notice;
    private int first, selected;
    private int left, top, right, bottom, x, span, rows, pitch, cell, grid, foot;
    private Component hover;

    private JournalMemoryScreen(Screen parent, BiConsumer<Screen, String> visit) {
        super(text("title"));
        this.parent = parent;
        this.visit = visit;
        session = Session.capture(Minecraft.getInstance());
    }

    public static void open(Screen parent, BiConsumer<Screen, String> visit) {
        Minecraft.getInstance().setScreen(new JournalMemoryScreen(parent, visit));
    }

    private boolean dirty() { return draft != null && !draft.equals(snapshot.rules()); }
    private boolean pending() { return settings != null || pages != null; }

    private void load() {
        notice = null;
        if (pane == Pane.NOTES) {
            notebook = null;
            pages = session.notes();
        } else {
            snapshot = null;
            draft = null;
            settings = session.read();
        }
    }

    private void save() {
        if (pending() || !dirty()) return;
        saving = true;
        settings = session.save(snapshot.rules(), draft);
        rebuildWidgets();
    }

    @Override public void tick() {
        if (minecraft.screen != this || session == null) return;
        if (!session.current(minecraft)) {
            minecraft.setScreen(null);
            return;
        }
        if (!pending() || settings != null && !settings.isDone()
                || pages != null && !pages.isDone()) return;
        try {
            if (settings != null) {
                snapshot = settings.join();
                draft = snapshot.rules();
                notice = switch (snapshot.status()) {
                    case READY -> null;
                    case SAVED -> "saved";
                    case STALE -> "stale";
                    case DAMAGED -> "damaged";
                    default -> "unavailable";
                };
            } else {
                notebook = pages.join();
                selected = Math.min(selected, Math.max(0, notebook.notes().size() - 1));
                notice = switch (notebook.status()) {
                    case READY -> notebook.notes().isEmpty() ? "empty" : null;
                    case BUSY -> "busy";
                    case DISABLED -> "disabled";
                    case UNREADABLE -> "unreadable";
                    default -> "unavailable";
                };
            }
        } catch (CompletionException failed) {
            notice = saving ? "save_failed" : "read_failed";
        }
        settings = null;
        pages = null;
        saving = false;
        rebuildWidgets();
    }

    @Override public void removed() {
        // Re-open from a receipt with a fresh server read, never a deleted or re-used notebook slot.
        fresh = true;
        notebook = null;
        pages = null;
        settings = null;
        saving = false;
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float time) {}

    @Override public void onClose() {
        if (saving) return;
        if (dirty()) {
            draft = snapshot.rules();
            notice = "cancelled";
            rebuildWidgets();
        } else if (pane == Pane.NOTES) {
            pages = null;
            notebook = null;
            switchTo(Pane.MANAGE);
        } else if (pane == Pane.MANAGE) switchTo(Pane.RANGE);
        else minecraft.setScreen(parent);
    }

    private void switchTo(Pane next) {
        pane = next;
        notice = snapshot != null && snapshot.status() == Status.DAMAGED ? "damaged" : null;
        if (next == Pane.NOTES) {
            selected = 0;
            load();
        }
        rebuildWidgets();
    }

    private void route(String path) {
        if (!pending() && !dirty()) visit.accept(this, path);
    }

    private void toggle(Topic topic, Column column) {
        draft = draft.toggle(topic, column);
        notice = "hint." + key(column);
        // Keep the same cell in the keyboard traversal as its label and eligibility change.
        int focused = children().indexOf(getFocused());
        rebuildWidgets();
        if (focused >= 0 && focused < children().size() && children().get(focused) instanceof AbstractButton b
                && b.active) setFocused(b);
    }

    private static String key(Enum<?> value) { return value.name().toLowerCase(Locale.ROOT); }

    private void turn(int direction) {
        if (pane == Pane.RANGE) first = Math.floorMod(first + direction * rows, TOPICS.size());
        else selected = Math.floorMod(selected + direction, notebook.notes().size());
        rebuildWidgets();
    }

    private boolean hasNote() { return notebook != null && !notebook.notes().isEmpty(); }
    private Note note() { return notebook.notes().get(selected); }

    @Override public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (pending() || vertical == 0) return false;
        if (pane == Pane.RANGE && draft != null && rows < TOPICS.size()
                || pane == Pane.NOTES && hasNote() && notebook.notes().size() > 1) {
            turn(vertical > 0 ? -1 : 1);
            return true;
        }
        return false;
    }

    @Override protected void init() {
        int w = Math.min(width - 12, 466), h = Math.min(height - 12, 306);
        left = (width - w) / 2;
        top = (height - h) / 2;
        right = left + w;
        bottom = top + h;
        x = left + 10;
        span = w - 20;
        rows = h >= 278 ? TOPICS.size() : 4;
        pitch = rows == TOPICS.size() ? (h - 108) / rows : Math.min(26, (h - 129) / rows);
        cell = span * 65 / 300;
        grid = x + span - cell * 3;
        foot = bottom - 26;
        first = first / rows * rows;
        if (fresh) {
            fresh = false;
            if (session != null && session.current(minecraft)) load();
            else notice = "unavailable";
        }

        boolean ready = !pending() && snapshot != null && snapshot.status() != Status.UNAVAILABLE;
        if (ready && pane != Pane.NOTES) {
            boolean range = pane == Pane.RANGE;
            button(right - 122, top + 4, 86, text(range ? "manage" : "range"), Tone.GOLD, !dirty(),
                    () -> switchTo(range ? Pane.MANAGE : Pane.RANGE));
        }
        button(right - 31, top + 4, 22, text("help"), Tone.GOLD, !pending() && !dirty(),
                () -> route("@help/album")).setTooltip(Tooltip.create(text("help.tip")));

        if (ready && pane == Pane.RANGE && draft != null) {
            rangeButtons();
        } else if (ready && pane == Pane.MANAGE) {
            button(x, top + 55, span, text("open_album"), Tone.GREEN, snapshot.learning(), () -> route("album"));
            int y = top + 55 + (h - 94) / 2, half = (span - 5) / 2;
            button(x, y, half, text("list"), Tone.GREEN, snapshot.learning(), () -> route("journey list"));
            button(x + half + 5, y, span - half - 5, text("choose"), Tone.GOLD, snapshot.learning(),
                    () -> switchTo(Pane.NOTES));
            backButton();
        } else if (pane == Pane.NOTES && hasNote()) {
            pager(top + 104, notebook.notes().size());
            int id = note().id();
            button(x, foot, span - 94, text("forget.button", id), Tone.REMOVE, true,
                    () -> route("journey forget " + id + " confirm"));
            backButton();
        } else {
            if (!pending() && session != null)
                button(x, foot, 95, text("reload"), Tone.GOLD, true, () -> {
                    load();
                    rebuildWidgets();
                });
            backButton();
        }
    }

    private void backButton() {
        button(x + span - 88, foot, 88, text("back"), Tone.GOLD, !saving, this::onClose);
    }

    private void pager(int y, int count) {
        button(x, y, 58, text("previous"), Tone.GOLD, count > 1, () -> turn(-1));
        button(x + span - 58, y, 58, text("next"), Tone.GOLD, count > 1, () -> turn(1));
    }

    private void rangeButtons() {
        for (int i = 0; i < rows; i++) {
            var topic = TOPICS.get(first + i);
            for (var column : Column.values()) {
                boolean on = draft.enabled(topic, column);
                var label = text(key(column) + (on ? ".on" : ".off"));
                var button = button(grid + column.ordinal() * cell, top + 45 + i * pitch, cell - 3, label,
                        on ? Tone.ON : Tone.OFF, draft.editable(topic, column), () -> toggle(topic, column));
                String hint = button.active ? "hint." + key(column)
                        : column == Column.PICK ? "about.here" : "hint.hidden";
                button.setTooltip(Tooltip.create(text("cell", text("topic." + key(topic)),
                        text("column." + key(column)), label, text(hint))));
            }
        }
        if (rows < TOPICS.size()) pager(top + 45 + rows * pitch, TOPICS.size() / rows);
        int part = (span - 10) / 3;
        button(x, foot, part, text("save"), Tone.GREEN, dirty(), this::save);
        button(x + part + 5, foot, part, text("defaults"), Tone.GOLD, !draft.equals(Rules.DEFAULT), () -> {
            draft = Rules.DEFAULT;
            notice = "reset";
            rebuildWidgets();
        });
        button(x + 2 * part + 10, foot, span - 2 * part - 10, text(dirty() ? "cancel" : "back"),
                Tone.GOLD, true, this::onClose);
    }

    private AbstractButton button(int bx, int by, int w, Component label, Tone tone, boolean enabled, Runnable press) {
        var button = new AbstractButton(bx, by, w, 19, label) {
            @Override public void onPress() {
                if (active && !saving && minecraft.screen == JournalMemoryScreen.this
                        && (session == null || session.current(minecraft))) press.run();
            }

            @Override protected void updateWidgetNarration(NarrationElementOutput out) {
                defaultButtonNarrationText(out);
            }

            @Override protected void renderWidget(GuiGraphics g, int mx, int my, float time) {
                boolean hot = active && isHoveredOrFocused();
                int fill = !active ? 0xFFE5D8BF : switch (tone) {
                    case GREEN -> hot ? 0xFF267967 : TEAL;
                    case GOLD -> hot ? GOLD : 0xFFECC685;
                    case ON -> hot ? 0xFFA3D3BA : 0xFFC5E4CC;
                    case OFF -> hot ? 0xFFFFDE9F : 0xFFF3DDB6;
                    case REMOVE -> hot ? 0xFFAC4834 : RUST;
                };
                int color = !active ? SOFT : tone == Tone.GREEN || tone == Tone.REMOVE ? 0xFFFFFFFF
                        : tone == Tone.ON ? 0xFF104C43 : INK;
                int px = getX(), py = getY(), width = getWidth();
                g.fill(px, py, px + width, py + 19, hot ? NIGHT : tone == Tone.ON ? 0xFF649480 : 0xFFB48E57);
                g.fill(px, py, px + width, py + 17, fill);
                centered(g, label, px, py + 4, width, color);
            }
        };
        button.active = enabled;
        return addRenderableWidget(button);
    }

    private static Item icon(Topic topic) {
        return switch (topic) {
            case FIRST -> Items.EMERALD;
            case STOCK -> Items.CHEST;
            case BUILD -> Items.TORCH;
            case FACTORY -> Items.REDSTONE;
            case TRIP -> Items.COMPASS;
            case NOTE -> Items.WRITABLE_BOOK;
            case WISH -> Items.POPPY;
            case HERE -> Items.OAK_SIGN;
        };
    }

    private void centered(GuiGraphics g, Component label, int start, int y, int width, int color) {
        String value = label.getString();
        if (font.width(value) > width - 4)
            value = font.plainSubstrByWidth(value, width - 4 - font.width("…")) + "…";
        g.drawString(font, value, start + (width - font.width(value)) / 2, y, color, false);
    }

    private void paragraph(GuiGraphics g, Component label, int y, int end, int color, int mx, int my) {
        var lines = font.split(label, span);
        int count = Math.min(lines.size(), (end - y) / 11);
        for (int i = 0; i < count; i++) g.drawString(font, lines.get(i), x, y + 11 * i, color, false);
        if (count > 0 && count < lines.size()) {
            g.fill(x + span - 11, y + 11 * (count - 1), x + span, y + 11 * count, PAPER);
            g.drawString(font, "…", x + span - 10, y + 11 * (count - 1), color, false);
            if (mx >= x && mx < x + span && my >= y && my < end) hover = label;
        }
    }

    private void range(GuiGraphics g, int mx, int my) {
        g.drawString(font, text("source"), x, top + 31, SOFT, false);
        for (var column : Column.values())
            centered(g, text("column." + key(column)), grid + column.ordinal() * cell, top + 31, cell - 3, SOFT);
        for (int i = 0; i < rows; i++) {
            int y = top + 45 + i * pitch;
            var topic = TOPICS.get(first + i);
            g.renderItem(icon(topic).getDefaultInstance(), x, y + 1);
            var label = text("topic." + key(topic));
            centered(g, label, x + 17, y + 5, grid - x - 18, INK);
            if (mx >= x && mx < grid && my >= y && my < y + 19) hover = text("about." + key(topic));
        }
        int y = top + 45 + rows * pitch;
        if (rows < TOPICS.size()) {
            centered(g, text("page", first / rows + 1, TOPICS.size() / rows), x + 58, y + 4, span - 116, INK);
            y += 22;
        }
        g.fill(x, y, x + span, y + 1, LINE);
        String message = notice == null ? (snapshot.learning() ? "hint" : "disabled") : notice;
        int color = message.equals("stale") || message.equals("save_failed") ? RUST : TEAL;
        paragraph(g, text(message), y + 3, foot - 1, color, mx, my);
    }

    private void manage(GuiGraphics g, int mx, int my) {
        var dimension = session.dimension().location();
        var name = switch (dimension.toString()) {
            case "minecraft:overworld" -> text("overworld");
            case "minecraft:the_nether" -> text("nether");
            case "minecraft:the_end" -> text("end");
            default -> Component.literal(dimension.toString());
        };
        centered(g, text("local", name), x, top + 34, span, TEAL);
        int y = top + 55 + (bottom - top - 94) / 2;
        paragraph(g, text(snapshot.learning() ? "album_info" : "disabled"), top + 79, y - 3,
                snapshot.learning() ? SOFT : RUST, mx, my);
        paragraph(g, text("note_info"), y + 24, foot - 2, SOFT, mx, my);
    }

    private void notes(GuiGraphics g, int mx, int my) {
        var page = note();
        g.drawString(font, text(page.letter() ? "note.letter" : "note.alone", page.id()), x, top + 34, TEAL, false);
        g.fill(x, top + 47, x + span, top + 48, LINE);
        paragraph(g, Component.literal(page.story()), top + 53, top + 101, INK, mx, my);
        centered(g, text("page", selected + 1, notebook.notes().size()), x + 58, top + 108, span - 116, INK);
        paragraph(g, text(page.letter() ? "forget.letter" : "forget.alone"), top + 132, top + 165, RUST, mx, my);
        paragraph(g, text("forget.source"), top + 166, foot - 1, SOFT, mx, my);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float time) {
        hover = null;
        g.fill(0, 0, width, height, 0x8107121D);
        g.fill(left - 2, top - 2, right + 2, bottom + 2, 0xFF101D29);
        g.fill(left, top, right, bottom, PAPER);
        g.fill(left, top, right, top + 26, NIGHT);
        g.fill(left, top + 26, right, top + 27, LINE);
        var heading = switch (pane) {
            case RANGE -> title;
            case MANAGE -> text("manage_title");
            case NOTES -> text("notes_title");
        };
        g.drawString(font, heading, x, top + 9, GOLD, false);
        if (pending()) {
            paragraph(g, text(saving ? "saving" : "loading"), top + 54, foot, TEAL, mx, my);
        } else if (pane == Pane.NOTES && hasNote()) notes(g, mx, my);
        else if (pane == Pane.RANGE && draft != null) range(g, mx, my);
        else if (pane == Pane.MANAGE && snapshot != null && snapshot.status() != Status.UNAVAILABLE) manage(g, mx, my);
        else paragraph(g, text(notice == null ? "unavailable" : notice), top + 54, foot, SOFT, mx, my);
        super.render(g, mx, my, time);
        if (hover != null) g.renderTooltip(font, font.split(hover, Math.min(width - 36, 240)), mx, my);
    }
}
