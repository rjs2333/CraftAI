package longlong.worksite.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BiConsumer;
import longlong.worksite.JournalBusiness;
import longlong.worksite.JournalBusiness.Preferences;
import longlong.worksite.JournalBusiness.Reply;
import longlong.worksite.JournalBusiness.Shop;
import longlong.worksite.JournalBusiness.Snapshot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import static longlong.worksite.JournalBusiness.text;

/** Local choices only. All grants, quantities, targets and transaction reviews belong to the journal. */
public final class JournalBusinessScreen extends Screen {
    private enum Tab {
        SHOP(Items.EMERALD), STOCK(Items.CRAFTING_TABLE), BUILD(Items.OAK_PLANKS), PLAN(Items.TORCH);

        final Item item;
        Tab(Item item) { this.item = item; }
        Component title() { return text("tab." + name().toLowerCase(Locale.ROOT)); }
    }

    private enum Tone { INK, GOLD, GREEN, STOP, SELECTED }
    private record Line(FormattedCharSequence words, int color) {}
    private record Reading(Item icon, Component caption, Component value, int color) {}
    private record Change(Item icon, Component before, Component after) {}

    private record Session(MinecraftServer server, UUID owner, ResourceKey<Level> dimension) {
        static Session capture(Minecraft mc) {
            var server = mc.getSingleplayerServer();
            return server == null || server.isPublished() || mc.player == null || mc.level == null
                    ? null : new Session(server, mc.player.getUUID(), mc.level.dimension());
        }

        boolean matches(Minecraft mc) {
            return mc.getSingleplayerServer() == server && !server.isPublished()
                    && mc.player != null && owner.equals(mc.player.getUUID())
                    && mc.level != null && dimension.equals(mc.level.dimension());
        }
    }

    private static final int NIGHT = 0xFF172F42, PAPER = 0xFFFFF1D3, INK = 0xFF382E26;
    private static final int GOLD = 0xFFFFDB8A, TEAL = 0xFF125C56, RUST = 0xFF8B3E28, MUTED = 0xFF705A45;
    private static final int STRIP_HEIGHT = 36;
    private final Screen parent;
    private final BiConsumer<Screen, String> visit;
    private final Session session;
    private final List<Line> lines = new ArrayList<>();
    private List<Reading> readings = List.of();
    private Change change;
    private Tab tab = Tab.SHOP;
    private Snapshot view;
    private CompletableFuture<Reply> pending;
    private Preferences review;
    private boolean fresh = true, saving, warning;
    private Component heading, notice;
    private int left, right, top, header, footer, actions, textY, leading, rows, page, age, noticeTicks;

    private JournalBusinessScreen(Screen parent, BiConsumer<Screen, String> visit) {
        super(text("title"));
        this.parent = parent;
        this.visit = visit;
        session = Session.capture(Minecraft.getInstance());
    }

    public static void open(Screen parent, BiConsumer<Screen, String> visit) {
        Minecraft.getInstance().setScreen(new JournalBusinessScreen(parent, visit));
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float time) {}

    @Override protected void init() {
        int w = Math.min(width - 8, 492);
        left = (width - w) / 2 + 9;
        right = left + w - 18;
        if (fresh) {
            fresh = false;
            view = null;
            notice = null;
            page = 0;
            read();
        }
        rebuild();
    }

    private void read() {
        if (session == null || !session.matches(minecraft)) return;
        pending = session.server.submit(() -> JournalBusiness.read(session.server, session.owner, session.dimension));
        age = 0;
    }

    @Override public void removed() {
        pending = null;
        review = null;
        saving = false;
        fresh = true;
    }

    @Override public void onClose() {
        if (saving) return;
        if (review == null) minecraft.setScreen(parent);
        else {
            review = null;
            page = 0;
            read();
            rebuild();
        }
    }

    @Override public void tick() {
        if (minecraft.screen != this || session == null) return;
        if (!session.matches(minecraft)) {
            minecraft.setScreen(null);
            return;
        }
        if (review != null) return;
        if (noticeTicks > 0 && --noticeTicks == 0) {
            notice = null;
            rebuild();
        }
        if (pending == null && view != null && ++age >= 20) read();
        if (pending == null || !pending.isDone()) return;
        boolean changed = saving;
        try {
            Reply reply = pending.join();
            changed |= reply.view() == null || !reply.view().equals(view);
            view = reply.view();
            switch (reply.result()) {
                case READY -> { }
                case SAVED -> feedback("saved", false);
                case PAUSED -> feedback("saved.paused", false);
                case STALE -> feedback("stale", true);
                case UNAVAILABLE -> feedback("private", true);
            }
        } catch (CompletionException failed) {
            view = null;
            feedback(saving ? "write_error" : "read_error", true);
            changed = true;
        }
        saving = false;
        pending = null;
        if (changed) rebuild();
    }

    private void feedback(String key, boolean error) {
        notice = text(key);
        warning = error;
        noticeTicks = view == null ? 0 : 100;
    }

    private void choose(Preferences next) {
        if (view.preferences().equals(next)) return;
        if (!next.relaxes(view.preferences())) {
            save(next);
            return;
        }
        // Freeze the terms and revision together. A later grant, sale or stop invalidates this review.
        review = next;
        notice = null;
        page = 0;
        rebuild();
    }

    private void save(Preferences next) {
        UUID expected = view.revision();
        saving = true;
        review = null;
        page = 0;
        notice = null;
        pending = session.server.submit(() -> JournalBusiness.save(
                session.server, session.owner, session.dimension, expected, next));
        rebuild();
    }

    private void select(Tab target) {
        tab = target;
        page = 0;
        rebuild();
    }

    private void rebuild() {
        Component focus = getFocused() instanceof Key key ? key.getMessage() : null;
        clearWidgets();
        lines.clear();
        change = null;
        if (view == null) {
            heading = text("world");
            line(pending != null ? text("loading") : notice != null ? notice : text("private"), INK);
        } else if (review != null) {
            preview();
        } else {
            if (saving) line(text("saving"), TEAL);
            else if (notice != null) line(notice, warning ? RUST : TEAL);
            if (!view.enabled()) line(text("disabled"), RUST);
            Shop shop = view.shop();
            switch (tab) {
                case SHOP -> overview(shop);
                case STOCK -> stock(shop, view.preferences());
                case BUILD -> build(shop, view.preferences());
                case PLAN -> plan(shop);
            }
        }
        layoutPage();
        if (view == null) {
            button(footer, 0, 2, text("back"), Tone.GOLD, true, this::onClose);
            button(footer, 1, 2, text("reload"), Tone.GREEN, session != null && pending == null,
                    () -> { read(); rebuild(); });
        } else if (review == null) {
            for (Tab target : Tab.values()) {
                button(top + 24, target.ordinal(), Tab.values().length, target.title(),
                        tab == target ? Tone.SELECTED : Tone.INK, tab != target, () -> select(target));
            }
            Shop shop = view.shop();
            switch (tab) {
                case SHOP -> shopActions(shop);
                case STOCK -> stockActions(shop, view.preferences());
                case BUILD -> buildActions(shop, view.preferences());
                case PLAN -> planActions(shop);
            }
            button(footer, 0, 3, text("back"), Tone.GOLD, true, this::onClose);
            route(footer, 1, 3, "stop", Tone.STOP, shop != null && shop.open(), "base stop");
            route(footer, 2, 3, "revoke", Tone.GOLD, shop != null, "base revoke");
        }
        page = Math.min(page, pages() - 1);
        if (pages() > 1) {
            key(right - 76, header, 19, text("prev"), Tone.GOLD, page > 0, () -> turn(-1));
            key(right - 19, header, 19, text("next"), Tone.GOLD, page + 1 < pages(), () -> turn(1));
        }
        if (review != null) {
            button(footer, 0, 2, text("cancel"), Tone.GOLD, true, this::onClose);
            boolean stop = view.shop() != null && view.shop().open();
            button(footer, 1, 2, text(stop ? "confirm.pause" : "confirm"), Tone.GREEN,
                    page == pages() - 1, () -> save(review));
        }
        for (var widget : children()) {
            if (widget instanceof Key k && k.active && k.getMessage().equals(focus)) {
                setFocused(k);
                break;
            }
        }
    }

    private void overview(Shop shop) {
        heading = text("limit", view.trades(), view.limit());
        if (shop == null) {
            line(text("setup"), INK);
            line(text("start"), TEAL);
            line(text("shift"), MUTED);
        } else {
            var p = shop.product();
            line(text("sale", p.name(), p.price(), p.reserve(), p.keep()), TEAL);
            if (p.shared() != null) line(text("shared", p.shared(), p.sharedReserve()), MUTED);
            line(p.observedStock() < 0 ? text("unknown") : text("stock.last", p.observedStock()), INK);
            line(text("totals", shop.sold(), shop.earnings()), INK);
            line(shop.activity(), RUST);
            line(text("shift"), MUTED);
        }
    }

    private void shopActions(Shop shop) {
        if (shop == null) {
            route(actions, 0, 1, "goods", Tone.GREEN, view.enabled(), "base goods 24 3");
        } else if (shop.till() == null) {
            route(actions, 0, 1, "till", Tone.GREEN, view.enabled(), "base till");
        } else {
            route(actions, 0, 2, shop.open() ? "adjust" : "open", Tone.GREEN,
                    view.enabled() && !shop.departing(), "base open " + view.limit());
            route(actions, 1, 2, "move_till", Tone.GOLD, view.enabled(), "base till");
        }
        route(actions + 23, 0, 2, "ledger", Tone.GOLD, true, "base ledger");
        route(actions + 23, 1, 2, "guide", Tone.GOLD, true, "@help/shop");
    }

    private void stock(Shop shop, Preferences prefs) {
        var order = shop == null ? null : shop.order();
        boolean pendingOrder = order != null && order.pending();
        heading = shop == null ? text("world") : text("stock.title", shop.product().name());
        if (order != null && order.requested() > 0) {
            String phase = order.cancelled() ? "cancelled" : pendingOrder ? "pending" : "complete";
            line(text("order." + phase, order.number(), order.delivered(), order.requested()), TEAL);
        }
        line(JournalBusiness.stockTerms(shop, prefs, view.limit()), INK);
        line(JournalBusiness.torchTerms(shop, prefs), INK);
        line(text("stock.rule"), MUTED);
    }

    private void stockActions(Shop shop, Preferences prefs) {
        boolean pendingOrder = shop != null && shop.order().pending();
        toggle(0, "stock.auto", prefs.autoStock(),
                new Preferences(!prefs.autoStock(), prefs.autoTorches(), prefs.annex()));
        toggle(1, "road.auto", prefs.autoTorches(),
                new Preferences(prefs.autoStock(), !prefs.autoTorches(), prefs.annex()));
        boolean bench = shop != null && shop.bench() != null;
        route(actions + 23, 0, 2, bench ? "move_bench" : "bench", Tone.GOLD,
                view.enabled() && shop != null, "base bench");
        if (pendingOrder) route(actions + 23, 1, 2, "order.cancel", Tone.STOP, true, "base cancel");
        else route(actions + 23, 1, 2, "order", Tone.GREEN,
                view.enabled() && bench && shop.open() && !shop.departing() && shop.product().ingredients() != null,
                "base order 8");
    }

    private void build(Shop shop, Preferences prefs) {
        var plot = shop == null ? null : shop.plot();
        heading = text("build.title", text("design." + prefs.annex()));
        if (plot != null && plot.built() != 0)
            line(text("build.progress", text("design." + plot.design()), plot.built(), plot.count()), TEAL);
        line(JournalBusiness.annexTerms(plot, prefs), INK);
        line(text("build.cost"), INK);
        line(text("build.rule"), MUTED);
    }

    private void buildActions(Shop shop, Preferences prefs) {
        var plot = shop == null ? null : shop.plot();
        var designs = List.of("auto", "counter", "arch", "off");
        for (int i = 0; i < designs.size(); i++) {
            String choice = designs.get(i);
            boolean selected = choice.equals(prefs.annex());
            button(actions, i, designs.size(), text("design." + choice), selected ? Tone.SELECTED : Tone.GOLD,
                    !selected, () -> choose(new Preferences(prefs.autoStock(), prefs.autoTorches(), choice)));
        }
        route(actions + 23, 0, 2, "mark", Tone.GREEN, view.enabled() && shop != null && plot == null, "base annex");
        route(actions + 23, 1, 2, "unmark", Tone.STOP, plot != null, "base noannex");
    }

    private void plan(Shop shop) {
        var road = shop == null ? null : shop.road();
        heading = shop == null ? text("setup.title") : text("terms.focus", JournalBusiness.focus(shop.focus()));
        if (road != null) line(text(road.inspected() ? "road.checked" : "road.progress",
                road.start().toShortString(), road.end().toShortString(), road.lamps()), TEAL);
        line(text("priority.rule"), INK);
        line(text("priority.balance"), INK);
        line(text("priority.road"), INK);
        line(text("priority.sales"), INK);
        line(text("priority.build"), MUTED);
    }

    private void planActions(Shop shop) {
        var road = shop == null ? null : shop.road();
        var choices = List.of("balance", "road", "sales");
        for (int i = 0; i < choices.size(); i++) {
            String choice = choices.get(i);
            boolean selected = shop != null && choice.equals(shop.focus());
            route(actions, i, choices.size(), "focus." + choice, selected ? Tone.SELECTED : Tone.GOLD,
                    view.enabled() && shop != null && !selected, "base focus " + choice);
        }
        route(actions + 23, 0, 2, road == null ? "road" : "move_road", Tone.GREEN,
                view.enabled() && shop != null, "base road");
        route(actions + 23, 1, 2, "inspect", Tone.GOLD,
                view.enabled() && road != null && road.lamps() == 3 && !road.inspected(), "base inspect");
    }

    private void preview() {
        heading = text("review");
        var shop = view.shop();
        var before = view.preferences();
        if (shop == null) line(text("review.empty"), TEAL);
        else {
            line(text("review.goods", shop.dimension(), shop.goods().toShortString()), INK);
            if (shop.bench() != null) line(text("review.bench", shop.bench().toShortString()), INK);
        }
        if (before.autoStock() != review.autoStock()) {
            change = new Change(Items.CRAFTING_TABLE, text("stock.auto", toggleLabel(before.autoStock())),
                    toggleLabel(review.autoStock()));
            if (shop != null) line(text("review.product", shop.product().name(), shop.product().keep()), TEAL);
            line(JournalBusiness.stockTerms(shop, review, view.limit()), INK);
        } else if (before.autoTorches() != review.autoTorches()) {
            change = new Change(Items.TORCH, text("road.auto", toggleLabel(before.autoTorches())),
                    toggleLabel(review.autoTorches()));
            if (shop != null && shop.road() != null)
                line(text("bounds", shop.road().start().toShortString(), shop.road().end().toShortString()), TEAL);
            line(text("review.fuel", text("cost.fuel")), INK);
            line(JournalBusiness.torchTerms(shop, review), INK);
        } else {
            change = new Change(Items.OAK_PLANKS, text("build.title", text("design." + before.annex())),
                    text("design." + review.annex()));
            line(text("build.title", text("design." + review.annex())), TEAL);
            line(JournalBusiness.annexTerms(shop == null ? null : shop.plot(), review), INK);
            line(text("build.cost"), INK);
        }
        if (shop != null && shop.open()) line(text("review.pause"), RUST);
        line(text("review.rule"), MUTED);
    }

    private void line(Component value, int color) {
        for (var words : font.split(value, right - left - 6)) lines.add(new Line(words, color));
    }

    /** Wrap the actual copy first. Pictures never displace a line onto another page. */
    private void layoutPage() {
        boolean browsing = view != null && review == null;
        int head = browsing ? 74 : 51;
        int foot = browsing ? 74 : 26;
        int room = Math.min(height - 8, 296) - head - foot;
        int body = room, inset = 0;
        leading = 11;
        readings = List.of();
        if (right - left >= 390 && height >= 264 && lines.size() * leading + 12 <= room) {
            if (view != null && view.shop() != null && lines.size() * leading + 12 + STRIP_HEIGHT <= room)
                readings = stationReadings(view.shop());
            int extra = 12 + (readings.isEmpty() ? 0 : STRIP_HEIGHT);
            leading = Math.min(14, (room - extra) / Math.max(1, lines.size()));
            // Leave space for a one-line save notice without moving the most-used switches.
            int wanted = Math.max(lines.size(), browsing ? 4 : 2);
            body = Math.min(room, extra + wanted * leading);
            inset = 4;
        }
        top = (height - head - body - foot) / 2;
        header = top + head - 24;
        textY = top + head + inset + (readings.isEmpty() ? 0 : STRIP_HEIGHT);
        footer = top + head + body + foot - 26;
        actions = footer - 48;
        rows = Math.max(1, ((browsing ? actions : footer) - textY - 4) / leading);
    }

    private Reading station(Item icon, Component caption, BlockPos pos) {
        return pos == null ? new Reading(icon, caption, text("status.unset"), RUST)
                : new Reading(icon, caption, Component.literal(pos.toShortString()), TEAL);
    }

    private List<Reading> stationReadings(Shop shop) {
        List<Reading> strip;
        var table = Items.CRAFTING_TABLE.getDescription();
        if (tab == Tab.SHOP) {
            strip = List.of(station(Items.CHEST, text("status.goods"), shop.goods()),
                    station(Items.EMERALD, text("status.cash"), shop.till()),
                    station(Items.CRAFTING_TABLE, table, shop.bench()));
        } else if (tab == Tab.STOCK) {
            int last = shop.product().observedStock();
            var road = shop.road();
            strip = List.of(
                    new Reading(Items.CHEST, text("status.goods"),
                            last < 0 ? text("status.unknown") : text("status.count", last), last < 0 ? MUTED : TEAL),
                    new Reading(Items.CRAFTING_TABLE, table, text(shop.bench() == null ? "status.unset" : "status.set"),
                            shop.bench() == null ? RUST : TEAL),
                    new Reading(Items.TORCH, text("status.road"),
                            road == null ? text("status.unmarked") : text("status.lamps", road.lamps()),
                            road == null ? MUTED : TEAL));
        } else return List.of();
        int labelSpace = (right - left) / strip.size() - 36;
        for (var entry : strip)
            if (font.width(entry.caption()) > labelSpace || font.width(entry.value()) > labelSpace) return List.of();
        return strip;
    }

    private int pages() { return Math.max(1, (lines.size() + rows - 1) / rows); }

    private void turn(int delta) {
        int next = Math.clamp(page + delta, 0, pages() - 1);
        if (next != page) {
            page = next;
            rebuild();
        }
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (pages() > 1 && vertical != 0) {
            turn(vertical < 0 ? 1 : -1);
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override public boolean keyPressed(int code, int scan, int mods) {
        if (code == 266 || code == 267) {
            turn(code == 266 ? -1 : 1);
            return true;
        }
        return super.keyPressed(code, scan, mods);
    }

    private static Component toggleLabel(boolean on) { return text(on ? "on" : "off"); }

    private void toggle(int slot, String label, boolean on, Preferences next) {
        button(actions, slot, 2, text(label, toggleLabel(on)),
                on ? Tone.GREEN : Tone.GOLD, true, () -> choose(next));
    }

    private void route(int y, int slot, int count, String label, Tone tone, boolean enabled, String path) {
        button(y, slot, count, text(label), tone, enabled, () -> visit.accept(this, path));
    }

    private void button(int y, int slot, int count, Component label, Tone tone, boolean enabled, Runnable action) {
        int span = right - left + 4;
        int start = left + span * slot / count;
        int end = left + span * (slot + 1) / count - 4;
        key(start, y, end - start, label, tone, enabled, action);
    }

    private void key(int x, int y, int width, Component label, Tone tone, boolean enabled, Runnable action) {
        var key = new Key(x, y, width, label, tone, action);
        key.active = enabled && !saving;
        if (font.width(label) > width - 6) key.setTooltip(Tooltip.create(label));
        addRenderableWidget(key);
    }

    private Component phase() {
        if (view == null) return text("world");
        if (review != null) return text("review.state");
        if (view.shop() == null) return text("unregistered");
        if (!view.shop().open()) return text("paused");
        return text(view.shop().departing() ? "departing" : "open_now");
    }

    private void label(GuiGraphics g, Component value, int x, int y, int limit, int color) {
        if (font.width(value) <= limit) g.drawString(font, value, x, y, color, false);
        else g.drawString(font, font.plainSubstrByWidth(value.getString(), Math.max(0, limit - font.width("…")))
                + "…", x, y, color, false);
    }

    private void drawReadings(GuiGraphics g) {
        int y = header + 24;
        g.fill(left, y, right, y + 30, 0xFFF6E4BE);
        for (int i = 0; i < readings.size(); i++) {
            var r = readings.get(i);
            int x = left + i * (right - left) / readings.size();
            if (i > 0) g.fill(x, y + 4, x + 1, y + 26, 0xFFD4AF78);
            g.renderItem(r.icon().getDefaultInstance(), x + 7, y + 7);
            g.drawString(font, r.caption(), x + 29, y + 4, MUTED, false);
            g.drawString(font, r.value(), x + 29, y + 17, r.color(), false);
        }
    }

    private void drawChange(GuiGraphics g, int edge) {
        int after = edge - font.width(change.after());
        int before = after - 22 - font.width(change.before());
        if (before < left + 32 + font.width(heading)) return;
        g.drawString(font, change.before(), before, header + 5, MUTED, false);
        int x = after - 16, y = header + 9;
        g.fill(x, y, x + 10, y + 1, TEAL);
        for (int i = 1; i <= 3; i++) {
            g.fill(x + 9 - i, y - i, x + 10 - i, y - i + 1, TEAL);
            g.fill(x + 9 - i, y + i, x + 10 - i, y + i + 1, TEAL);
        }
        g.drawString(font, change.after(), after, header + 5, TEAL, false);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float time) {
        g.fill(0, 0, width, height, 0x88091621);
        g.fill(left - 9, top, right + 9, footer + 26, NIGHT);
        g.fill(left - 6, top + 22, right + 6, footer + 23, PAPER);
        g.fill(left - 7, top + 2, left - 5, top + 20, GOLD);
        var phase = phase();
        int start = right - font.width(phase);
        label(g, title, left + 3, top + 7, start - left - 9, GOLD);
        g.drawString(font, phase, start, top + 7, 0xFFCCEEE1, false);

        Item icon = !readings.isEmpty() ? Items.WRITABLE_BOOK : change != null ? change.icon() : tab.item;
        g.renderItem(icon.getDefaultInstance(), left + 1, header + 1);
        label(g, heading, left + 22, header + 5, right - left - (pages() > 1 ? 103 : 22), TEAL);
        if (change != null) drawChange(g, right - (pages() > 1 ? 83 : 3));
        if (pages() > 1) {
            String count = (page + 1) + "/" + pages();
            g.drawString(font, count, right - 38 - font.width(count) / 2, header + 5, MUTED, false);
        }
        g.fill(left, header + 20, right, header + 21, 0xFFD4AF78);
        if (!readings.isEmpty()) drawReadings(g);
        for (int i = 0, row = page * rows; i < rows && row + i < lines.size(); i++) {
            Line line = lines.get(row + i);
            g.drawString(font, line.words, left + 3, textY + i * leading, line.color, false);
        }
        g.fill(left, footer - 3, right, footer - 2, 0xFFD4AF78);
        super.render(g, mx, my, time);
    }

    private final class Key extends AbstractButton {
        private final Tone tone;
        private final Runnable action;

        Key(int x, int y, int width, Component title, Tone tone, Runnable action) {
            super(x, y, width, 19, title);
            this.tone = tone;
            this.action = action;
        }

        @Override public void onPress() {
            if (active && !saving && minecraft.screen == JournalBusinessScreen.this
                    && (session == null || session.matches(minecraft))) action.run();
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float time) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean hot = active && isHoveredOrFocused();
            boolean selected = tone == Tone.SELECTED;
            int base = switch (tone) {
                case INK -> hot ? 0xFF34566A : NIGHT;
                case GOLD -> hot ? GOLD : 0xFFF3CB8B;
                case GREEN, SELECTED -> hot ? 0xFF28786A : TEAL;
                case STOP -> hot ? 0xFFAC5239 : RUST;
            };
            int color = tone == Tone.GOLD ? INK : 0xFFFFFFFF;
            if (!active && !selected) {
                base = 0xFFE6D6B8;
                color = MUTED;
            }
            g.fill(x, y, x + w, y + h, hot || selected ? 0xFFC9923D : 0xFFC8AF86);
            g.fill(x, y, x + w, y + h - 2, base);
            if (hot) g.fill(x, y, x + 2, y + h - 2, GOLD);
            label(g, getMessage(), x + Math.max(3, (w - font.width(getMessage())) / 2),
                    y + 5, w - 6, color);
        }
    }
}
