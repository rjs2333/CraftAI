package longlong.worksite.client;

import java.util.ArrayList;
import java.util.List;
import longlong.worksite.PantryView;
import longlong.worksite.PantryView.Card;
import longlong.worksite.PantryView.Cell;
import longlong.worksite.PantryView.Row;
import longlong.worksite.PantryView.Step;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import static longlong.worksite.PantryView.text;

/** Native, read-only worksheet. Only presentation data crosses the integrated-server/client boundary. */
public final class PantryScreen extends Screen {
    private static final int INK = 0xFF392D20, TEAL = 0xFF1D6258, RUST = 0xFF983D24;
    private static final int PAPER = 0xFFFFF1CF, NIGHT = 0xFF1C3342, GOLD = 0xFFFFD584;
    private final PantryView book;
    private final Screen parent;
    private final List<Row> rows = new ArrayList<>();
    private int card, step, firstRow, optionPage;
    private int left, top, right, bottom, split, body, rowCount;
    private int mx, my;
    private Cell hovered;
    private int hoverX, hoverY, earlier = -1;
    private List<Component> tip;

    public static void open(PantryView book) {
        var mc = Minecraft.getInstance();
        JournalController.display(mc, () -> {
            if (valid(mc, book) && (mc.screen == null || JournalController.presenting()
                    || mc.screen instanceof ChatScreen || mc.screen instanceof PantryScreen)) {
                Screen parent = mc.screen instanceof JournalExchange answer ? answer.origin() : null;
                if (parent instanceof PantryScreen desk) parent = desk.parent;
                mc.setScreen(new PantryScreen(book, parent));
            }
        });
    }

    private static boolean valid(Minecraft mc, PantryView view) {
        return mc.getSingleplayerServer() == view.server() && !view.server().isPublished()
                && mc.player != null && mc.player.getUUID().equals(view.owner()) && mc.player.isAlive()
                && !mc.player.isSpectator() && mc.level != null && mc.level.dimension().equals(view.dimension());
    }

    private PantryScreen(PantryView book, Screen parent) {
        super(text(book.ideas() ? "desk" : book.source().equals("recipe") ? "diagram" : "worksheet"));
        this.book = book;
        this.parent = parent;
        card = book.ideas() ? -1 : 0;
    }

    @Override public void onClose() { minecraft.setScreen(valid(minecraft, book) ? parent : null); }
    @Override public void tick() { if (!valid(minecraft, book)) onClose(); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int x, int y, float time) {}

    @Override protected void init() {
        int w = Math.min(440, width - 12), h = Math.min(252, height - 12);
        left = (width - w) / 2;
        top = (height - h) / 2;
        right = left + w;
        bottom = top + h;
        split = left + w / 2;
        body = top + 49;
        rowCount = Math.max(1, (bottom - body - 47) / 20);
        add(right - 23, top + 4, 18, 17, Component.literal("×"), null, this::onClose);
        if (card < 0) {
            int height = Math.min(42, (bottom - body - 46) / 3);
            for (int i = 0; i < book.cards().size(); i++) {
                int index = i;
                var choice = book.cards().get(i);
                add(left + 11, body + i * (height + 3), w - 22, height, text("theme." + choice.theme()),
                        choice, () -> select(index));
            }
            if (!JournalPickerScreen.connected()) return;
            int buttonWidth = (w - 26) / 3;
            boolean chest = book.source().equals("chest");
            add(left + 10, bottom - 25, buttonWidth, 18, text("plan_button"), null,
                    () -> navigate(chest ? "chest" : "plan"));
            add(left + 13 + buttonWidth, bottom - 25, buttonWidth, 18,
                    text("recipe_button"), null, () -> navigate("recipe"));
            add(left + 16 + 2 * buttonWidth, bottom - 25, buttonWidth, 18,
                    text(chest ? "bag_button" : "chest_button"), null, () -> navigate("ideas"));
            return;
        }
        var page = book.cards().get(card);
        rows.clear();
        rows.addAll(page.rows());
        rows.addAll(book.reserved());
        if (!page.steps().isEmpty()) rows.addAll(page.steps().get(step).returns());
        firstRow = Math.min(firstRow, Math.max(0, rows.size() - rowCount));
        if (rows.size() > rowCount) {
            add(split - 42, body + 1, 16, 15, Component.literal("▲"), null, () -> scroll(-rowCount));
            add(split - 23, body + 1, 16, 15, Component.literal("▼"), null, () -> scroll(rowCount));
        }
        if (page.steps().size() > 1) {
            add(right - 66, body + 1, 15, 15, Component.literal("<"), null, () -> turn(-1));
            add(right - 22, body + 1, 15, 15, Component.literal(">"), null, () -> turn(1));
        }
        if (book.ideas()) add(right - 72, bottom - 24, 63, 17, text("back"), null, () -> select(-1));
    }

    private void navigate(String mode) {
        if (!valid(minecraft, book)) {
            onClose();
            return;
        }
        if (mode.equals("ideas")) JournalPickerScreen.ideas(this, !book.source().equals("chest"));
        else JournalPickerScreen.fromPantry(this, mode);
    }

    private void select(int index) {
        card = index;
        firstRow = step = optionPage = 0;
        rebuildWidgets();
    }

    private void turn(int delta) {
        step = Math.floorMod(step + delta, book.cards().get(card).steps().size());
        hovered = null;
        optionPage = 0;
        rebuildWidgets();
    }

    private void scroll(int delta) {
        firstRow = Math.clamp(firstRow + delta, 0, Math.max(0, rows.size() - rowCount));
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 0 && card >= 0 && hovered != null && earlier >= 0
                && x >= hoverX && x < hoverX + 19 && y >= hoverY && y < hoverY + 19) {
            turn(earlier - step);
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (card < 0 || vertical == 0) return super.mouseScrolled(x, y, horizontal, vertical);
        int delta = vertical > 0 ? -1 : 1;
        if (hovered != null && hovered.options().size() > 4)
            optionPage = Math.floorMod(optionPage + delta, (hovered.options().size() + 3) / 4);
        else if (x < split) scroll(delta);
        else if (book.cards().get(card).steps().size() > 1) turn(delta);
        return true;
    }

    @Override public void render(GuiGraphics g, int x, int y, float time) {
        mx = x;
        my = y;
        tip = null;
        hovered = null;
        g.fill(0, 0, width, height, 0x72080F1F);
        g.fill(left - 2, top - 2, right + 2, bottom + 2, 0xFF101D29);
        g.fill(left, top, right, bottom, PAPER);
        g.fill(left, top, right, top + 25, NIGHT);
        g.renderItem(Items.CRAFTING_TABLE.getDefaultInstance(), left + 7, top + 4);
        line(g, title, left + 28, top + 9, split - left - 29, GOLD);
        line(g, text("stamp", text("source." + book.source()), book.tick()),
                split + 2, top + 9, right - split - 29, 0xFFCEF0E0);
        if (card < 0) overview(g);
        else detail(g, book.cards().get(card));
        super.render(g, x, y, time);
        if (tip != null) g.renderComponentTooltip(font, tip, x, y);
    }

    private void overview(GuiGraphics g) {
        line(g, text(book.cards().isEmpty() ? "none" : "independent"), left + 12, top + 33, right - left - 24, INK);
        if (book.cards().isEmpty()) {
            var lines = font.split(text("empty_help"), right - left - 60);
            int y = body + 24;
            for (var line : lines) {
                g.drawString(font, line, left + 30, y, TEAL, false);
                y += 13;
            }
        }
        var footer = Component.empty();
        for (var row : book.reserved()) footer.append(row.text()).append("  ");
        footer.append(book.limited() ? text("partial")
                : JournalPickerScreen.text(JournalPickerScreen.connected() ? "desk" : "disconnected"));
        line(g, footer, left + 11, bottom - 39, right - left - 22, book.limited() ? RUST : TEAL);
    }

    private void detail(GuiGraphics g, Card page) {
        boolean reference = book.source().equals("recipe");
        boolean verified = reference && !page.steps().isEmpty() || page.ready();
        var state = text(page.issues().contains("heat") ? "cooking"
                : page.issues().contains("conflict") ? "conflict"
                : page.issues().contains("gap") ? "shopping" : !verified ? "unmet"
                : reference ? "sample" : "enough");
        int stateWidth = Math.min(font.width(state) + 12, (right - left) / 3);
        line(g, page.title(), left + 10, top + 33, right - left - stateWidth - 20, INK);
        line(g, state, right - stateWidth - 3, top + 33, stateWidth, verified ? TEAL : RUST);
        g.fill(left, body, split, bottom - 29, 0xFFF5DFB1);
        int padding = rows.size() > rowCount ? 47 : 9;
        boolean unknown = page.rows().isEmpty() || page.rows().getFirst().label().equals("target");
        line(g, text(unknown ? "unpriced" : reference ? "samples" : "materials"), left + 9, body + 5,
                split - left - padding - 9, TEAL);
        int y = body + 19;
        for (int i = firstRow; i < Math.min(rows.size(), firstRow + rowCount); i++) {
            var row = rows.get(i);
            if ((i & 1) == 0) g.fill(left + 5, y, split - 5, y + 20, 0xFFFFEAC1);
            int color = switch (row.label()) {
                case "gap" -> row.amount() == 0 ? TEAL : RUST;
                case "unknown" -> RUST;
                case "available" -> TEAL;
                case "extra", "returned", "tool" -> TEAL;
                case "held" -> 0xFF755421;
                default -> INK;
            };
            g.renderItem(row.item(), left + 8, y + 2);
            int span = split - left - 36;
            var label = row.text();
            if (font.width(label) > span) {
                // Elide long modded names, never the amount or number available.
                var pattern = "row." + row.label();
                int fixed = font.width(text(pattern, "…", row.amount(), row.available()));
                var name = font.plainSubstrByWidth(PantryView.name(row.item()).getString(), Math.max(0, span - fixed));
                label = text(pattern, name + "…", row.amount(), row.available());
            }
            line(g, label, left + 28, y + 6, span, color);
            if (inside(left + 5, y, split - left - 10, 20)) tip = tooltip(row.item(), row.text());
            y += 20;
        }
        if (rows.size() > rowCount) {
            int bar = rowCount * 20;
            int scroll = bar * firstRow / rows.size();
            g.fill(split - 3, body + 19 + scroll, split - 1, body + 19 + scroll + bar * rowCount / rows.size(), TEAL);
        }
        if (page.steps().isEmpty()) {
            int ty = body + 22;
            var reason = page.issues().contains("conflict") ? "conflict_grid" : "no_grid";
            for (var line : font.split(text(reason), right - split - 25)) {
                g.drawString(font, line, split + 12, ty, RUST, false);
                ty += 13;
            }
        } else diagram(g, page.steps().get(step), page.steps().size());
        var notes = new ArrayList<Component>();
        for (var issue : page.issues()) notes.add(text("issue." + issue));
        if (book.limited() && !page.issues().contains("limit")) notes.add(text("partial"));
        if (!page.steps().isEmpty() && page.steps().get(step).limited()) notes.add(text("reference_partial"));
        if (notes.isEmpty()) notes.add(text(reference ? "hover" : "read_only"));
        int span = right - left - (book.ideas() ? 92 : 20);
        line(g, notes.getFirst(), left + 10, bottom - 18, span, verified ? TEAL : RUST);
        if (inside(left + 8, bottom - 24, span, 19)) tip = notes;
    }

    private void diagram(GuiGraphics g, Step data, int total) {
        int w = right - split;
        line(g, text("kind." + data.kind()), split + 8, body + 5, w - (total > 1 ? 77 : 16), TEAL);
        if (total > 1) {
            String count = total >= 100 ? Integer.toString(step + 1) : (step + 1) + "/" + total;
            g.drawString(font, count, right - 37 - font.width(count) / 2, body + 5, INK, false);
        }
        int x0 = split + (w - 114) / 2, y0 = body + 22;
        int cols = Math.max(1, Math.min(3, data.width()));
        int rows = Math.max(1, Math.min(3, data.height()));
        int offsetX = (3 - cols) * 10, offsetY = (3 - rows) * 10;
        if (data.cells().isEmpty()) line(g, text("unknown_slot"), x0, y0 + 25, 64, RUST);
        for (int i = 0; i < data.cells().size(); i++) {
            var cell = data.cells().get(i);
            int x = x0 + offsetX + (i % cols) * 20;
            int y = y0 + offsetY + (i / cols) * 20;
            slot(g, x, y, cell.selected(), false);
            if (cell.blank()) continue;
            if (cell.selected().isEmpty()) g.drawString(font, "?", x + 7, y + 5, RUST, false);
            if (cell.options().size() > 1) g.fill(x + 15, y + 1, x + 18, y + 4, TEAL);
            if (inside(x, y, 19, 19)) {
                hovered = cell;
                hoverX = x;
                hoverY = y;
                earlier = book.cards().get(card).earlierOutput(step, cell.selected());
                tip = options(cell);
            }
        }
        g.fill(x0 + 67, y0 + 28, x0 + 83, y0 + 31, TEAL);
        for (int i = 0; i < 6; i++)
            g.fill(x0 + 78 + i, y0 + 24 + i, x0 + 80 + i, y0 + 35 - i, TEAL);
        slot(g, x0 + 93, y0 + 20, data.output(), true);
        if (inside(x0 + 93, y0 + 20, 19, 19))
            tip = tooltip(data.output(), text("product", PantryView.name(data.output()), data.output().getCount()));
        int y = y0 + 66;
        line(g, text("runs", data.batches(), data.output().getCount(),
                (long)data.batches() * data.output().getCount()), split + 8, y, w - 16, INK);
        line(g, Component.literal(data.id()), split + 8, y + 13, w - 16, TEAL);
        line(g, Component.literal(data.type()), split + 8, y + 25, w - 16, 0xFF785832);
        var note = data.cookTicks() > 0 ? data.heatNote()
                : data.limited() ? text("reference_partial") : text("hover");
        line(g, note, split + 8, y + 38, w - 16, data.limited() || data.cookTicks() > 0 ? RUST : 0xFF785832);
    }

    private void slot(GuiGraphics g, int x, int y, ItemStack item, boolean output) {
        g.fill(x, y, x + 19, y + 19, output ? TEAL : 0xFF977853);
        g.fill(x + 1, y + 1, x + 18, y + 18, output ? 0xFFC6E9CB : 0xFFF4D79E);
        if (item.isEmpty()) return;
        g.renderItem(item, x + 1, y + 1);
        g.renderItemDecorations(font, item, x + 1, y + 1);
    }

    private List<Component> options(Cell cell) {
        if (cell.selected().isEmpty()) return List.of(text("unknown_slot"));
        var result = tooltip(cell.selected(), PantryView.name(cell.selected()));
        if (earlier >= 0) result.add(text("earlier", earlier + 1));
        int count = cell.options().size();
        if (count > 1) {
            int pages = (count + 3) / 4;
            int page = optionPage % pages;
            result.add(text("alternatives", count, page + 1, pages));
            for (int i = page * 4; i < Math.min(count, page * 4 + 4); i++) {
                var item = cell.options().get(i);
                result.add(text("option", PantryView.name(item), PantryView.id(item)));
            }
        }
        if (cell.limited()) result.add(text("partial"));
        return result;
    }

    private ArrayList<Component> tooltip(ItemStack stack, Component label) {
        var lines = new ArrayList<Component>();
        lines.add(label);
        lines.add(Component.literal(PantryView.id(stack)));
        if (!stack.getComponentsPatch().isEmpty()) lines.addAll(getTooltipFromItem(minecraft, stack));
        return lines;
    }

    private boolean inside(int x, int y, int w, int h) { return mx >= x && mx < x + w && my >= y && my < y + h; }

    private void line(GuiGraphics g, Component label, int x, int y, int w, int color) {
        String value = label.getString();
        if (font.width(value) > w) {
            value = font.plainSubstrByWidth(value, Math.max(1, w - font.width("…"))) + "…";
            if (inside(x, y - 2, w, 13)) tip = List.of(label);
        }
        g.drawString(font, value, x, y, color, false);
    }

    private void add(int x, int y, int w, int h, Component label, Card choice, Runnable action) {
        addRenderableWidget(new Action(x, y, w, h, label, choice, action));
    }

    private final class Action extends AbstractButton {
        private final Card choice;
        private final Runnable action;

        Action(int x, int y, int w, int h, Component label, Card choice, Runnable action) {
            super(x, y, w, h, label);
            this.choice = choice;
            this.action = action;
        }
        @Override public void onPress() { action.run(); }
        @Override protected void updateWidgetNarration(NarrationElementOutput out) { defaultButtonNarrationText(out); }

        @Override protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float time) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean active = isHoveredOrFocused();
            if (choice == null) {
                g.fill(x, y, x + w, y + h, active ? TEAL : 0xFFE5C58C);
                int start = x + Math.max(2, (w - font.width(getMessage())) / 2);
                line(g, getMessage(), start, y + (h - 8) / 2, w - 3, active ? 0xFFFFFFFF : INK);
            } else {
                g.fill(x, y, x + w, y + h, active ? TEAL : NIGHT);
                g.fill(x, y, x + 3, y + h, active ? GOLD : 0xFF77B7A1);
                g.renderItem(choice.icon(), x + 10, y + (h - 16) / 2);
                int mid = y + h / 2;
                line(g, getMessage(), x + 34, mid - 10, w - 114, GOLD);
                line(g, choice.title(), x + 34, mid + 2, w - 114, 0xFFF8F5E7);
                line(g, text("inspect"), x + w - 75, mid - 4, 69, 0xFFBEEDD8);
            }
        }
    }
}
