package longlong.worksite.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BiConsumer;
import longlong.worksite.JournalAccess;
import longlong.worksite.JournalAccess.Action;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import static longlong.worksite.JournalAccess.Action.*;
import static longlong.worksite.client.JournalAccessNotes.*;

/** Live local facts above a fixed set of choices. Only the host journal can perform a choice. */
public final class JournalAccessScreen extends Screen {
    enum Tab {
        PEER(2, SELECT, DISCONNECT, FOLLOW, NO_FOLLOW, DELIVERY, NO_DELIVERY),
        WORLD(1),
        CHAT(2, REMOTE, NO_REMOTE, GAME_CHAT, MEDIA),
        SHOP(2, STOP, CLOSE, BUSINESS, REVOKE),
        SITES(2, NO_ANNEX, CANCEL, BUSINESS, REVOKE),
        ADVICE(3, REMOTE, NO_REMOTE, NO_IDEAS, ONE, TWO, THREE);

        final int columns;
        final Action[] actions;

        Tab(int columns, Action... actions) {
            this.columns = columns;
            this.actions = actions;
        }
    }

    private record Session(MinecraftServer server, ClientPacketListener connection, LocalPlayer player, UUID owner,
                           ResourceKey<Level> dimension) {
        static Session capture(Minecraft mc) {
            var server = mc.getSingleplayerServer();
            if (server == null || server.isPublished() || mc.player == null || mc.level == null
                    || !mc.player.isAlive() || mc.player.isSpectator() || mc.getConnection() == null) return null;
            return new Session(server, mc.getConnection(), mc.player, mc.player.getUUID(), mc.level.dimension());
        }

        boolean matches(Minecraft mc) {
            return mc.getSingleplayerServer() == server && server.isRunning() && !server.isPublished()
                    && mc.getConnection() == connection
                    && mc.player == player && player.isAlive() && !player.isSpectator() && player.getUUID().equals(owner)
                    && mc.level != null && mc.level.dimension().equals(dimension);
        }

        CompletableFuture<JournalAccess> read() {
            return server.submit(() -> JournalAccess.read(server, owner, dimension));
        }
    }

    private record Line(FormattedCharSequence value, int color) {}
    private enum Style { TAB, CURRENT, GOLD, MAIN, STOP }

    private static final int NIGHT = 0xFF172F42, PAPER = 0xFFFFF1D3, HONEY = 0xFFFFDB8A;
    private static final long POLL_MS = 1_000L, EXPIRE_MS = 4_000L;
    private final Screen parent;
    private final BiConsumer<Screen, String> visit;
    private final Session session;
    private final boolean permissions;
    private final List<Tab> tabs;
    private final List<Line> lines = new ArrayList<>();
    private final List<Key> choices = new ArrayList<>();
    private Tab tab;
    private Key up, down;
    private int left, right, top, bottom, paper, start, end, first, capacity, lineHeight;
    private CompletableFuture<JournalAccess> pending;
    private long sentAt, nextRead, acceptedAt, nextPress;
    private JournalAccess view;
    private String notice;
    private boolean expired;

    public static void open(Screen parent, String mode, BiConsumer<Screen, String> visit) {
        Minecraft.getInstance().setScreen(new JournalAccessScreen(parent, "permissions".equals(mode), visit));
    }

    private JournalAccessScreen(Screen parent, boolean permissions, BiConsumer<Screen, String> visit) {
        super(text(permissions ? "permissions" : "connect"));
        this.parent = parent;
        this.visit = visit;
        this.permissions = permissions;
        session = Session.capture(Minecraft.getInstance());
        tabs = permissions ? List.of(Tab.SHOP, Tab.SITES, Tab.PEER, Tab.ADVICE)
                : List.of(Tab.PEER, Tab.WORLD, Tab.CHAT);
        tab = tabs.getFirst();
    }

    @Override protected void init() {
        int w = Math.min(480, width - 12), h = Math.min(292, height - 12);
        left = (width - w) / 2;
        top = (height - h) / 2;
        right = left + w;
        bottom = top + h;
        paper = top + 47;
        start = paper + 7;
        lineHeight = Math.max(font.lineHeight + 2, h >= 270 ? 13 : 11);
        notice = expired ? "expired" : session == null ? "private" : "loading";
        view = null;
        pending = null;
        nextRead = 0;
        layout();
        refresh();
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void removed() {
        pending = null;
        view = null;
        lines.clear();
    }

    @Override public void onClose() {
        minecraft.setScreen(session == null || !expired && session.matches(minecraft) ? parent : null);
    }

    @Override public void tick() { refresh(); }

    private void refresh() {
        if (session == null || expired || minecraft.screen != this) return;
        if (!session.matches(minecraft)) {
            expire();
            return;
        }
        long now = Util.getMillis();
        if (view != null && now - acceptedAt >= EXPIRE_MS) show(null, "stale");
        if (pending != null) {
            if (now - sentAt >= EXPIRE_MS) {
                // Never present a delayed sample as a new link. Keep at most one read in flight.
                show(null, "stale");
                if (!pending.isDone()) return;
                pending = null;
            } else if (pending.isDone()) {
                var result = pending;
                pending = null;
                try {
                    var current = result.join();
                    if (current == null) {
                        expire();
                        return;
                    }
                    acceptedAt = sentAt;
                    show(current, "");
                } catch (CompletionException | CancellationException failed) {
                    show(null, "retry");
                }
            }
        }
        if (pending == null && now >= nextRead) {
            sentAt = now;
            nextRead = now + POLL_MS;
            pending = session.read();
        }
    }

    private void expire() {
        pending = null;
        expired = true;
        show(null, "expired");
    }

    private void show(JournalAccess current, String message) {
        if (java.util.Objects.equals(view, current) && message.equals(notice)) return;
        if (current == null) first = 0;
        view = current;
        notice = message;
        populate();
    }

    private void route(Action action) {
        if (minecraft.screen != this || expired) return;
        if (session != null && !session.matches(minecraft)) {
            expire();
            return;
        }
        long now = Util.getMillis();
        if (view != null && now - acceptedAt >= EXPIRE_MS) show(null, "stale");
        if (now < nextPress || !action.available(view)) return;
        nextPress = now + 450;
        visit.accept(this, action.route);
    }

    private void choose(Tab next) {
        if (tab == next) return;
        tab = next;
        first = 0;
        layout();
    }

    private void layout() {
        clearWidgets();
        choices.clear();
        choice(right - 155, top + 4, 80, 18, permissions ? CONNECT : PERMISSIONS, Style.TAB);
        choice(right - 72, top + 4, 18, 18, HELP, Style.TAB).setTooltip(Tooltip.create(text("help")));
        key(right - 51, top + 4, 45, 18, text("back"), Style.GOLD, this::onClose);
        int usable = right - left - 10;
        for (int i = 0; i < tabs.size(); i++) {
            Tab item = tabs.get(i);
            int x = left + 5 + i * usable / tabs.size();
            int next = left + 5 + (i + 1) * usable / tabs.size();
            var button = key(x, top + 26, next - x - 1, 21, text("tab." + id(item)),
                    tab == item ? Style.CURRENT : Style.TAB, () -> choose(item));
            if (tab == item) setInitialFocus(button);
        }

        int stride = bottom - top >= 270 ? 24 : 21;
        int rows = (tab.actions.length + tab.columns - 1) / tab.columns;
        int actionsTop = bottom - 5 - rows * stride;
        end = actionsTop - 5;
        capacity = Math.max(1, (end - start) / lineHeight);
        usable = right - left - 13;
        for (int i = 0; i < tab.actions.length; i++) {
            int col = i % tab.columns;
            int x = left + 8 + col * usable / tab.columns;
            int next = i == tab.actions.length - 1 ? right - 5 : left + 8 + (col + 1) * usable / tab.columns;
            var action = tab.actions[i];
            var style = switch (action) {
                case SELECT, BUSINESS, GAME_CHAT, MEDIA -> Style.MAIN;
                case STOP, CLOSE, REVOKE, DISCONNECT, NO_FOLLOW, NO_DELIVERY, NO_ANNEX, NO_REMOTE,
                        NO_IDEAS, CANCEL -> Style.STOP;
                default -> Style.GOLD;
            };
            choice(x, actionsTop + i / tab.columns * stride, next - x - 3, stride - 3, action, style);
        }
        up = key(right - 23, start, 17, 17, Component.literal("▲"), Style.GOLD, () -> scroll(-capacity));
        down = key(right - 23, end - 17, 17, 17, Component.literal("▼"), Style.GOLD, () -> scroll(capacity));
        up.setTooltip(Tooltip.create(text("up")));
        down.setTooltip(Tooltip.create(text("down")));
        populate();
    }

    private Key key(int x, int y, int w, int h, Component label, Style style, Runnable execute) {
        var key = addRenderableWidget(new Key(x, y, w, h, label, style, execute));
        if (font.width(label) > w - 6) key.setTooltip(Tooltip.create(label));
        return key;
    }

    private Key choice(int x, int y, int w, int h, Action action, Style style) {
        var key = key(x, y, w, h, text("action." + id(action)), style, () -> route(action));
        key.action = action;
        // Keep consequences next to the choice even when a narrow page needs scrolling.
        String hint = switch (action) {
            case SELECT -> "peer.reselect";
            case DISCONNECT -> "peer.forget";
            case DELIVERY -> "peer.delivery";
            case STOP, CLOSE -> "base.stop";
            case REVOKE -> "base.revoke";
            case NO_ANNEX -> "sites.release";
            case REMOTE -> "chat.limit";
            case ONE, TWO, THREE -> "ideas.cost";
            default -> null;
        };
        if (hint != null) key.setTooltip(Tooltip.create(key.getMessage().copy().append("\n").append(text(hint))));
        choices.add(key);
        return key;
    }

    private void populate() {
        for (var key : choices) key.active = !expired && key.action.available(view);
        var notes = JournalAccessNotes.page(tab, view, notice);
        int width = right - left - 22;
        wrap(notes, width);
        if (lines.size() > capacity) wrap(notes, width - 19);
        up.visible = down.visible = lines.size() > capacity;
        scroll(0);
    }

    private void wrap(List<Note> notes, int width) {
        lines.clear();
        for (var note : notes)
            for (var part : font.split(note.text(), width)) lines.add(new Line(part, note.color()));
    }

    private void scroll(int distance) {
        first = Math.max(0, Math.min(first + distance, lines.size() - capacity));
        up.active = first > 0;
        down.active = first + capacity < lines.size();
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (up.visible && x >= left && x < right && y >= paper && y < end && vertical != 0) {
            scroll(vertical > 0 ? -2 : 2);
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (up.visible && (key == InputConstants.KEY_PAGEUP || key == InputConstants.KEY_PAGEDOWN)) {
            scroll(key == InputConstants.KEY_PAGEUP ? -capacity : capacity);
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float time) {}

    @Override public void render(GuiGraphics g, int mx, int my, float time) {
        g.fill(0, 0, width, height, 0xAE07141F);
        g.fill(left - 1, top - 1, right + 1, bottom + 1, 0xFFAE814B);
        g.fill(left, top, right, paper, NIGHT);
        g.fill(left, paper, right, bottom, PAPER);
        g.renderItem((permissions ? Items.TRIPWIRE_HOOK : Items.ENDER_PEARL).getDefaultInstance(), left + 6, top + 5);
        g.drawString(font, getTitle(), left + 26, top + 9, HONEY, false);
        if (tab.actions.length > 0) g.fill(left + 8, end, right - 8, end + 1, 0xFFD2B486);
        for (int i = 0; i < capacity && first + i < lines.size(); i++) {
            var line = lines.get(first + i);
            g.drawString(font, line.value(), left + 10, start + i * lineHeight, line.color(), false);
        }
        if (up.visible) {
            int track = end - start - 40;
            int x = right - 16, y = start + 20;
            g.fill(x, y, x + 3, y + track, 0xFFDCC69F);
            int lo = track * first / lines.size(), hi = track * (first + capacity) / lines.size();
            g.fill(x, y + lo, x + 3, y + hi, GREEN);
        }
        super.render(g, mx, my, time);
    }

    private final class Key extends AbstractButton {
        private final Style style;
        private final Runnable execute;
        private Action action;

        Key(int x, int y, int w, int h, Component label, Style style, Runnable execute) {
            super(x, y, w, h, label);
            this.style = style;
            this.execute = execute;
        }

        @Override public void onPress() { if (active && visible) execute.run(); }

        @Override protected void updateWidgetNarration(NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float time) {
            boolean hot = active && isHoveredOrFocused();
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            int bg = !active ? 0xFFE1D6BF : switch (style) {
                case TAB -> hot ? 0xFF3A6173 : 0xFF254657;
                case CURRENT -> PAPER;
                case MAIN -> hot ? 0xFF22786B : GREEN;
                case STOP -> hot ? 0xFFFFC79D : 0xFFF4D5AF;
                case GOLD -> hot ? HONEY : 0xFFF1CB8B;
            };
            int fg = !active ? 0xFF786F60 : switch (style) {
                case TAB, MAIN -> 0xFFFFF7E2;
                case CURRENT -> GREEN;
                case STOP -> RUST;
                case GOLD -> INK;
            };
            g.fill(x, y, x + w, y + h, bg);
            if (style == Style.CURRENT || hot)
                g.fill(x, y, x + w, y + 2, style == Style.MAIN || style == Style.TAB ? HONEY : GREEN);
            var label = getMessage();
            if (font.width(label) > w - 6)
                label = Component.literal(font.plainSubstrByWidth(label.getString(), w - 6 - font.width("…")) + "…");
            g.drawString(font, label, x + (w - font.width(label)) / 2, y + (h - 9) / 2, fg, false);
        }
    }
}
