package longlong.worksite.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import longlong.worksite.JournalCare;
import longlong.worksite.StarJournal;
import longlong.worksite.StarJournal.Option;
import longlong.worksite.StarJournal.Request;
import longlong.worksite.StarJournal.Row;
import longlong.worksite.StarJournal.Tab;
import longlong.worksite.StarJournal.View;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Items;
import static longlong.worksite.StarJournal.text;

/** A live spread. Selection, text scroll and unfinished input stay in place when another page is revised. */
final class StarScreen extends JournalFrame {
    private static final List<String> THEMES = List.of("shop", "wish", "relay", "skill", "hunt", "trip", "factory", "cross", "ink");
    private Tab tab = Tab.TONIGHT;
    private int theme;
    private View view;
    private CompletableFuture<View> update;
    private Option confirm;
    private boolean choosing, passive, method;
    private String selected = "";
    private int offset, scroll, tick, until, split, content, floor, perPage;
    private int body, lineLimit;
    private Component notice = Component.empty();
    private List<FormattedCharSequence> lines = List.of();
    private EditBox name;

    StarScreen(Screen parent) { super(parent, text("title"), Items.LANTERN); }

    @Override protected void init() {
        layout(498, 302);
        split = x + Math.max(101, panel / 3);
        content = y + 79;
        floor = bottom - 18;
        perPage = Math.max(3, (floor - content - 23) / 20);
        if (view == null && update == null) request("", false);
        build();
    }

    private Row selected() {
        if (view == null) return null;
        for (var row : view.rows()) if (row.id().equals(selected)) return row;
        return null;
    }

    private void request(String action, boolean quiet) {
        if (session == null || !session.current(minecraft)) return;
        if (update != null && (quiet || !passive)) return;
        String input = name == null ? "" : name.getValue();
        var q = new Request(tab, THEMES.get(theme), selected, action, view == null ? 0 : view.revision(), input);
        update = session.server().submit(() -> StarJournal.request(session.server(), session.owner(), session.dimension(), q));
        passive = quiet;
        if (!action.isEmpty()) {
            if (action.equals("draw") || action.equals("mood")) { selected = ""; scroll = offset = 0; }
            choosing = false;
            confirm = null;
            name = null;
            build();
        }
    }

    @Override public void tick() {
        super.tick();
        if (minecraft.screen != this) return;
        tick++;
        if (update != null && update.isDone()) {
            try {
                var next = update.join();
                if (!passive || !next.equals(view) && confirm == null && !choosing) {
                    boolean initial = view == null;
                    var previous = selected();
                    view = next;
                    if (!passive && !next.notice().getString().isBlank()) {
                        notice = next.notice();
                        until = tick + 92;
                    }
                    if (selected() == null || initial && selected.isBlank()) {
                        method = false;
                        selected = next.rows().isEmpty() ? "" : next.rows().getFirst().id();
                        scroll = offset = 0;
                    } else if (previous != null && !previous.title().equals(selected().title())) scroll = 0;
                    reveal();
                    build();
                }
            } catch (CompletionException error) {
                notice = text("notice.stale");
                until = tick + 90;
            }
            update = null;
        }
        // One fresh logical-server read; never refresh through confirmation or an edit.
        if (update == null && tick % (tab == Tab.WORK ? 10 : 30) == 0 && confirm == null && !choosing)
            request("", true);
    }

    private void reveal() {
        var row = selected();
        if (row == null) return;
        int index = view.rows().indexOf(row);
        if (index < offset || index >= offset + perPage) offset = index / perPage * perPage;
    }

    @Override public void removed() {
        update = null;
        view = null;
        name = null;
        confirm = null;
        choosing = false;
    }

    private void change(Tab panel) {
        if (update != null && !passive) return;
        tab = panel;
        method = false;
        update = null;
        view = null;
        selected = "";
        offset = scroll = until = 0;
        confirm = null;
        name = null;
        choosing = false;
        request("", false);
        build();
    }

    private Key chip(int l, int t, int w, int h, Component text, boolean primary, Runnable run) {
        var k = key(l, t, w, h, text, primary, run);
        if (font.width(text) > w - 7) k.setTooltip(Tooltip.create(text));
        return k;
    }

    private void build() {
        clearWidgets();
        closeKey();
        help(tab == Tab.WORK || tab == Tab.NOTES ? "lab" : "stars");
        chip(right - 101, y + 5, 48, 18, text("shore"), true,
                () -> minecraft.setScreen(new TimeAlbumScreen(this)));
        var tabs = Tab.values();
        var titles = new ArrayList<Component>();
        for (Tab t : tabs) titles.add(text("tab." + t.name().toLowerCase(Locale.ROOT)));
        int space = panel - 10, total = titles.stream().mapToInt(font::width).sum();
        int padding = (space - total) / tabs.length;
        int left = x + 6;
        for (Tab t : tabs) {
            var title = titles.get(t.ordinal());
            int nav = t.ordinal() == tabs.length - 1 ? right - left - 4 : panel >= 380
                    ? space / tabs.length : font.width(title) + padding;
            chip(left, y + 32, nav - 2, 19, title, tab == t, () -> change(t));
            left += nav;
        }
        if (view == null) return;
        int toolX = right - 6;
        for (var tool : view.tools().reversed()) {
            int max = Math.min(81, (panel - 84) / view.tools().size() - 3);
            int w = Math.min(max, Math.max(24, font.width(tool.label()) + 12));
            toolX -= w;
            chip(toolX, y + 55, w, 18, tool.label(), false, () -> press(tool));
            toolX -= 3;
        }
        headingWidth = toolX - x - 12;
        Row row = selected();
        if (row == null && view.rows().isEmpty()) return;
        for (int i = 0; i < perPage && i + offset < view.rows().size(); i++) {
            Row r = view.rows().get(i + offset);
            chip(x + 6, content + 20*i, split - x - 12, 18, r.title(), r.id().equals(selected), () -> pick(r));
        }
        if (view.rows().size() > perPage) {
            chip(x + 6, floor - 19, 22, 17, Component.literal("‹"), false, () -> turn(-1));
            chip(split - 28, floor - 19, 22, 17, Component.literal("›"), false, () -> turn(1));
        }
        if (row == null) return;
        if (choosing) {
            int column = (right - split - 14) / 2;
            for (int i = 0; i < row.endings().size(); i++) {
                var opt = row.endings().get(i);
                chip(split + 8 + i % 2 * column, content + 18 + (i / 2)*19,
                        column - 3, 17, opt.label(), false, () -> press(opt));
            }
            chip(right - column - 7, content + 18 + 4*19, column - 3, 17, text("back"), true, this::cancel);
            return;
        }
        int l = split + 8, w = right - l - 7;
        if (method && !row.method().isEmpty()) {
            chip(l, floor - 22, w, 19, text("do.to_note"), true, this::cancel);
            wrap(row.method(), w, 27);
            return;
        }
        method = false;
        if (confirm != null) {
            var chosen = confirm;
            boolean address = chosen.code().equals("address");
            if (chosen.code().equals("name") || address) {
                var old = name != null ? name.getValue() : address ? view.callMe() : "";
                name = addRenderableWidget(new EditBox(font, l + 2, floor - 47, w - 4, 18, chosen.label()));
                name.setMaxLength(24);
                if (address) {
                    name.setFilter(JournalCare::validName);
                    name.setHint(text("address_hint"));
                }
                name.setValue(old);
                setInitialFocus(name);
            }
            var ok = address ? text("do.save_address") : chosen.label();
            chip(l, floor - 22, w / 2 - 3, 19, ok, true, () -> request(chosen.code(), false)).warn =
                    List.of("forget", "delete", "decline", "leave").contains(chosen.code());
            chip(l + w/2, floor - 22, w - w/2, 19, text("back"), false, this::cancel);
            var prompt = text("confirm." + chosen.code());
            var confirmation = chosen.code().equals("run") && !row.lines().isEmpty()
                    ? List.of(row.lines().getFirst(), prompt) : List.of(prompt);
            wrap(confirmation, w, name == null ? 27 : 52);
            return;
        }
        var actions = row.actions();
        int columns = Math.min(actions.size(), w < 255 ? 2 : 4);
        int rows = columns == 0 ? 0 : (actions.size() + columns - 1) / columns;
        for (int i = 0; i < actions.size(); i++) {
            var opt = actions.get(i);
            int n = w / columns;
            chip(l + i % columns * n, floor - 3 - 21 * (rows - i/columns), n - 3, 19,
                    opt.label(), i == 0, () -> press(opt));
        }
        wrap(row.lines(), w, rows * 21 + 6);
    }

    private int headingWidth;

    private void wrap(List<Component> values, int width, int reserved) {
        body = content + 19;
        lineLimit = Math.max(1, (floor - reserved - body) / 11);
        var wrapped = new ArrayList<FormattedCharSequence>();
        // A translated item can set its own tooltip colour, even with a legacy code.
        // Keep its font and glyphs, but use the journal's dark ink on light paper.
        for (var value : values) {
            for (var line : font.split(value, width - 4)) {
                wrapped.add(sink -> line.accept((index, style, codePoint) -> sink.accept(index,
                        style.getColor() == null ? style : style.withColor((TextColor) null), codePoint)));
            }
        }
        lines = List.copyOf(wrapped);
        scroll = Math.max(0, Math.min(scroll, lines.size() - lineLimit));
    }

    private void turn(int delta) {
        if (view == null || view.rows().isEmpty()) return;
        int pages = (view.rows().size() + perPage - 1) / perPage;
        offset = Math.floorMod(offset / perPage + delta, pages) * perPage;
        pick(view.rows().get(offset));
    }

    private void pick(Row row) {
        selected = row.id();
        scroll = 0;
        cancel();
    }

    private void cancel() {
        method = false;
        confirm = null;
        choosing = false;
        name = null;
        scroll = 0;
        build();
    }

    private void press(Option opt) {
        if (update != null && !passive) return;
        String code = opt.code();
        if (opt.confirm() || code.equals("name")) {
            update = null;
            confirm = opt;
            scroll = 0;
            build();
            return;
        }
        switch (code) {
            case "#prev", "#next" -> {
                theme = Math.floorMod(theme + (code.equals("#next") ? 1 : -1), THEMES.size());
                change(Tab.THEMES);
            }
            case "#work" -> change(Tab.WORK);
            case "#today" -> change(Tab.TONIGHT);
            case "#notes" -> change(Tab.NOTES);
            case "#method" -> { method = true; scroll = 0; build(); }
            case "#ending" -> { choosing = true; update = null; build(); }
            default -> {
                if (code.startsWith("@") || code.equals("coach") || code.equals("checkup") || code.equals("album"))
                    JournalController.visit(this, code);
                else request(code, false);
            }
        }
    }

    @Override public void onClose() {
        if (confirm != null || choosing || method) cancel();
        else super.onClose();
    }

    @Override public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (view == null || dy == 0 || choosing) return false;
        if (mx < split && view.rows().size() > perPage) turn(dy > 0 ? -1 : 1);
        else scroll = Math.max(0, Math.min(Math.max(0, lines.size() - lineLimit), scroll + (dy > 0 ? -2 : 2)));
        return true;
    }

    @Override public void render(GuiGraphics g, int mx, int my, float delta) {
        paper(g);
        g.fill(x + 1, y + 52, right - 1, content - 3, 0xFFF0DCB0);
        g.fill(x + 1, bottom - 17, right - 1, bottom - 1, NAVY);
        if (view != null) {
            fit(g, view.heading(), x + 9, y + 60, headingWidth, GREEN);
            Row row = selected();
            if (row != null) {
                g.fill(split, content, split + 1, floor - 3, 0xFFD5B078);
                int shown = Math.min(perPage, view.rows().size() - offset);
                StarShore.draw(g, x + 6, content + shown*20 + 4, split - 6,
                        floor - (view.rows().size() > perPage ? 23 : 6), tab, tick);
                fit(g, choosing ? text("choose_ending") : row.title(), split + 8, content + 3, right - split - 15, GREEN);
                if (!choosing) drawText(g);
            } else {
                int t = content + 17;
                for (var line : font.split(text("empty." + tab.name().toLowerCase(Locale.ROOT)), panel - 38)) {
                    g.drawString(font, line, x + 17, t, MUTED, false);
                    t += 12;
                }
                StarShore.draw(g, x + 17, t + 9, right - 17, floor - 7, tab, tick);
            }
            if (view.rows().size() > perPage)
                center(g, font, Component.literal((offset / perPage + 1) + " / "
                        + ((view.rows().size() + perPage - 1) / perPage)), x + 25, floor - 20, split-x-50, 17, MUTED);
        }
        Component footer = tick < until ? notice : text(view == null ? "loading"
                : view.busy() && tab != Tab.WORK ? "busy" : "foot");
        fit(g, footer, x + 8, bottom - 13, panel - 16, GOLD);
        super.render(g, mx, my, delta);
        if (my >= bottom - 17 && font.width(footer) > panel - 16) g.renderTooltip(font, footer, mx, my);
    }

    private void drawText(GuiGraphics g) {
        int count = Math.min(lines.size() - scroll, lineLimit);
        for (int i = 0; i < count; i++)
            g.drawString(font, lines.get(scroll + i), split + 8, body + i*11, INK, false);
        if (lines.size() > lineLimit) {
            int h = lineLimit * 11;
            g.fill(right - 6, body, right - 4, body + h, 0xFFE0C18E);
            int t = body + h * scroll / lines.size();
            g.fill(right - 6, t, right - 4, t + Math.max(3, h * lineLimit / lines.size()), GREEN);
        }
    }
}
