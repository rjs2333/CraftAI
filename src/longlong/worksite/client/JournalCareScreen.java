package longlong.worksite.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BiConsumer;
import longlong.learning.LookoutRhythm.Pace;
import longlong.worksite.JournalCare;
import longlong.worksite.JournalCare.Preferences;
import longlong.worksite.JournalCare.Reply;
import longlong.worksite.JournalCare.Snapshot;
import longlong.worksite.JournalCare.Topic;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import static longlong.worksite.JournalCare.text;

/** One draft for both pages. Consent actions leave the editor only after the draft is settled. */
public final class JournalCareScreen extends Screen {
    private record Session(MinecraftServer server, LocalPlayer player, UUID owner, ResourceKey<Level> dimension) {
        static Session capture(Minecraft mc) {
            var server = mc.getSingleplayerServer();
            return server == null || server.isPublished() || mc.level == null || mc.player == null ? null
                    : new Session(server, mc.player, mc.player.getUUID(), mc.level.dimension());
        }

        boolean matches(Minecraft mc) {
            return mc.getSingleplayerServer() == server && !server.isPublished() && player == mc.player
                    && mc.level != null && dimension.equals(mc.level.dimension());
        }

        CompletableFuture<Reply> read() {
            return server.submit(() -> JournalCare.read(server, owner, dimension));
        }

        CompletableFuture<Reply> save(Snapshot before, Preferences next) {
            return server.submit(() -> JournalCare.save(server, owner, dimension, before, next));
        }
    }

    private static final int NIGHT = 0xFF172F42, PAPER = 0xFFFFF1D3, GOLD = 0xFFFFDB8A;
    private static final int INK = 0xFF382E26, TEAL = 0xFF125C56, RUST = 0xFF8B3E28, MUTED = 0xFF6F5844;
    private static final int WHITE = 0xFFFFFAF0;
    private final Screen parent;
    private final BiConsumer<Screen, String> visit;
    private final Session session;
    private final List<Key> keys = new ArrayList<>();
    private boolean workshop, fresh = true;
    private CompletableFuture<Reply> pending;
    private Snapshot snapshot;
    private Preferences draft;
    private String notice;
    private int left, right, top, bottom, row, third;
    private EditBox name;
    private Key main, off, save, back, reset;

    private JournalCareScreen(Screen parent, String mode, BiConsumer<Screen, String> visit) {
        super(text("title"));
        this.parent = parent;
        this.visit = visit;
        workshop = "workprefs".equals(mode);
        session = Session.capture(Minecraft.getInstance());
    }

    public static void open(Screen parent, String mode, BiConsumer<Screen, String> visit) {
        Minecraft.getInstance().setScreen(new JournalCareScreen(parent, mode, visit));
    }

    @Override public boolean isPauseScreen() { return false; }

    private boolean dirty() { return snapshot != null && !snapshot.preferences().equals(draft); }

    private void read() {
        fresh = false;
        snapshot = null;
        draft = null;
        notice = "unavailable";
        if (session != null && session.matches(minecraft)) pending = session.read();
    }

    private void save() {
        if (!dirty() || pending != null || !session.matches(minecraft)) return;
        pending = session.save(snapshot, draft);
        rebuildWidgets();
    }

    @Override public void tick() {
        if (minecraft.screen != this) return;
        if (session != null && !session.matches(minecraft)) {
            minecraft.setScreen(null);
            return;
        }
        if (pending == null || !pending.isDone()) return;
        try {
            var reply = pending.join();
            snapshot = reply.snapshot();
            draft = snapshot == null ? null : snapshot.preferences();
            notice = switch (reply.result()) {
                case READY -> null;
                case SAVED -> "saved";
                case STALE -> "stale";
                case UNAVAILABLE -> "unavailable";
            };
        } catch (CompletionException | CancellationException failed) {
            notice = snapshot == null ? "read_failed" : "save_failed";
            snapshot = null;
            draft = null;
        }
        pending = null;
        rebuildWidgets();
    }

    /** A consent review may have changed both the grant and this visit's quiet state. */
    @Override public void removed() {
        pending = null;
        fresh = true;
    }

    @Override public void onClose() {
        if (snapshot == null || pending == null) {
            minecraft.setScreen(parent);
        }
    }

    private void action(String route) {
        if (!dirty() && pending == null && session.matches(minecraft)) visit.accept(this, route);
    }

    @Override protected void init() {
        if (fresh) read();
        keys.clear();
        name = null;
        int w = Math.min(454, width - 12), h = Math.min(284, height - 12);
        left = (width - w) / 2 + 8;
        right = left + w - 16;
        top = (height - h) / 2;
        bottom = top + h;
        row = (h - 110) / 5;
        third = (right - left - 8) / 3;
        if (snapshot == null || pending != null) {
            if (snapshot == null) {
                key(left, bottom - 24, third, "back", Tone.GOLD, this::onClose);
                if (session != null && pending == null)
                    key(right - third, bottom - 24, third, "retry", Tone.GREEN, () -> {
                        read();
                        rebuildWidgets();
                    });
            }
            return;
        }
        var control = !snapshot.enabled() ? "enable" : snapshot.quiet() ? "resume" : "focus";
        main = key(left, top + 27, third, control, Tone.GREEN, () -> action(switch (control) {
            case "enable" -> "lookout on";
            case "resume" -> "lookout resume";
            default -> "lookout quiet";
        }));
        off = key(left + third + 4, top + 27, third, "disable", Tone.GOLD, () -> action("lookout off"));
        key(right - third, top + 27, third, workshop ? "to_companion" : "to_work", Tone.GOLD, () -> {
            workshop = !workshop;
            rebuildWidgets();
        });

        if (workshop) {
            option(0, Topic.MATERIAL, Items.DIAMOND);
            option(1, Topic.RECIPE, Items.BOOK);
            option(2, Topic.WORK, Items.CRAFTING_TABLE);
            option(3, Topic.SHORTAGE, Items.OAK_PLANKS);
            option(4, Topic.TROUBLE, Items.BELL);
        } else {
            nameField();
            option(1, null, Items.CLOCK);
            option(2, Topic.DANGER, Items.SHIELD);
            option(3, Topic.MATERIAL, Items.DIAMOND);
            option(4, Topic.WORK, Items.CRAFTING_TABLE);
        }
        reset = key(left, bottom - 24, third, "reset", Tone.GOLD, () -> {
            draft = Preferences.DEFAULTS;
            notice = null;
            rebuildWidgets();
        });
        back = key(left + third + 4, bottom - 24, third, "back", Tone.GOLD, this::onClose);
        save = key(right - third, bottom - 24, third, "save", Tone.GREEN, this::save);
        updateControls();
    }

    private int rowTop(int index) { return top + 49 + index * row; }

    private void nameField() {
        int y = rowTop(0) + (row - 21) / 2;
        name = addRenderableWidget(new EditBox(font, left + 94, y, right - left - 146, 19, text("name")));
        name.setMaxLength(JournalCare.NAME_LIMIT * 2);
        name.setFilter(JournalCare::validName);
        name.setHint(text("name.empty"));
        name.setValue(draft.name());
        name.setResponder(value -> {
            draft = draft.named(value);
            notice = null;
            updateControls();
        });
        key(right - 48, y, 48, "clear", Tone.GOLD, () -> {
            name.setValue("");
            setFocused(name);
        });
    }

    private void change(Topic topic) {
        if (topic == null) {
            draft = draft.paced(switch (draft.pace()) {
                case NORMAL -> Pace.LESS;
                case LESS -> Pace.RARE;
                case RARE -> Pace.NORMAL;
            });
        } else draft = draft.toggle(topic);
        notice = null;
        updateControls();
    }

    private void updateControls() {
        boolean edited = dirty();
        main.active = !edited && (snapshot.cooperation() || snapshot.enabled() && !snapshot.quiet());
        off.active = !edited && snapshot.enabled();
        reset.active = !draft.equals(Preferences.DEFAULTS);
        save.active = edited;
        back.setMessage(text(edited ? "cancel" : "back"));
        for (var button : keys) if (button instanceof Option item) item.update();
    }

    private Key key(int x, int y, int w, String id, Tone tone, Runnable action) {
        var key = addRenderableWidget(new Key(x, y, w, 18, id, tone, action));
        keys.add(key);
        return key;
    }

    private void option(int index, Topic topic, Item icon) {
        keys.add(addRenderableWidget(new Option(rowTop(index), topic, icon)));
    }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float time) {}

    @Override public void render(GuiGraphics g, int mx, int my, float time) {
        g.fill(0, 0, width, height, 0x99091523);
        g.fill(left - 10, top - 2, right + 10, bottom + 2, 0xFF0E202E);
        g.fill(left - 8, top, right + 8, bottom, NIGHT);
        g.fill(left - 8, top + 22, right + 8, bottom, GOLD);
        g.fill(left - 8, top + 24, right + 8, bottom, PAPER);
        g.renderItem((workshop ? Items.CRAFTING_TABLE : Items.POPPY).getDefaultInstance(), left, top + 3);
        label(g, text(workshop ? "workshop" : "companion"), left + 21, top + 7, right - left - 142, GOLD);
        if (snapshot != null) {
            var state = text(!snapshot.enabled() ? "state.off" : snapshot.quiet() ? "state.quiet"
                    : !snapshot.cooperation() ? "state.disabled" : "state.on");
            label(g, state, right - Math.min(116, font.width(state)), top + 7, 116, WHITE);
        }
        if (snapshot == null || pending != null) {
            var line = text(pending == null ? notice : snapshot == null ? "loading" : "saving");
            paragraph(g, line, top + 64, 5, pending == null ? RUST : TEAL);
        } else {
            if (name != null) {
                int y = rowTop(0) + (row - 2) / 2;
                g.renderItem(Items.NAME_TAG.getDefaultInstance(), left + 3, y - 8);
                label(g, text("name"), left + 24, y - 4, 68, INK);
            }
            g.fill(left, bottom - 61, right, bottom - 60, 0xFFDFBF89);
            var status = notice != null ? notice : dirty() ? "draft" : !snapshot.cooperation() ? "disabled"
                    : !snapshot.enabled() ? "opt_in" : snapshot.quiet() ? "muted"
                    : !draft.anyTips(snapshot.materials(), snapshot.machines()) ? "none" : "scope";
            label(g, text(status), left, bottom - 57, right - left,
                    "stale".equals(notice) || dirty() ? RUST : TEAL);
        }
        super.render(g, mx, my, time);
        if (snapshot != null && pending == null)
            paragraph(g, guidance(), bottom - 45, 2, MUTED);
    }

    private Component guidance() {
        if (name != null && name.isHovered()) return text("tip.name", JournalCare.NAME_LIMIT);
        for (var key : keys) if (key.isHovered()) return key.hint();
        if (name != null && name.isFocused()) return text("tip.name", JournalCare.NAME_LIMIT);
        for (var key : keys) if (key.isFocused()) return key.hint();
        return text(workshop ? "tip.workshop" : "tip.companion");
    }

    private void paragraph(GuiGraphics g, Component message, int y, int lines, int color) {
        for (var line : font.split(message, right - left)) {
            if (lines-- == 0) break;
            g.drawString(font, line, left, y, color, false);
            y += 10;
        }
    }

    private void label(GuiGraphics g, Component message, int x, int y, int space, int color) {
        if (font.width(message) <= space) g.drawString(font, message, x, y, color, false);
        else g.drawString(font, font.plainSubstrByWidth(message.getString(), space - font.width("…")) + "…",
                x, y, color, false);
    }

    private void centered(GuiGraphics g, Component message, int x, int y, int w, int color) {
        label(g, message, x + Math.max(2, (w - font.width(message)) / 2), y, w - 4, color);
    }

    private enum Tone { GOLD, GREEN, RED }

    private class Key extends AbstractButton {
        final String id;
        private final Tone tone;
        private final Runnable action;

        Key(int x, int y, int w, int h, String id, Tone tone, Runnable action) {
            super(x, y, w, h, text(id));
            this.id = id;
            this.tone = tone;
            this.action = action;
        }

        Component hint() {
            if ((this == main || this == off) && dirty()) return text("tip.settle");
            if (this == main && !active) return text("tip.disabled");
            if (this == back && dirty()) return text("tip.cancel");
            return text("tip." + id);
        }

        @Override public void onPress() {
            if (active && minecraft.screen == JournalCareScreen.this && (session == null || session.matches(minecraft)))
                action.run();
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float time) {
            int x = getX(), y = getY(), end = x + getWidth(), base = y + getHeight();
            boolean hot = isHoveredOrFocused();
            int fill = !active ? 0xFFE5D6B9 : switch (tone) {
                case GREEN -> hot ? 0xFF287665 : TEAL;
                case GOLD -> hot ? GOLD : 0xFFF3CB8B;
                case RED -> hot ? 0xFFAE5231 : RUST;
            };
            g.fill(x, y, end, base, !active ? 0xFFC1AE8A : tone == Tone.GOLD ? 0xFFB98343 : NIGHT);
            g.fill(x, y, end, base - 2, fill);
            if (hot && active) g.fill(x, y, x + 2, base - 2, tone == Tone.GOLD ? TEAL : GOLD);
            centered(g, getMessage(), x, y + (getHeight() - 10) / 2, getWidth(),
                    !active ? MUTED : tone == Tone.GOLD ? INK : WHITE);
        }
    }

    private final class Option extends Key {
        private final Topic topic;
        private final Item icon;
        private final Component label;
        private Component detail, value;
        private boolean selected, limited;

        Option(int y, Topic topic, Item icon) {
            super(left, y, right - left, row - 2, topic == null ? "pace" : topic.name().toLowerCase(Locale.ROOT),
                    Tone.GOLD, () -> change(topic));
            this.topic = topic;
            this.icon = icon;
            label = getMessage();
        }

        private String restriction() {
            if (topic == Topic.DANGER) return null;
            if (topic == Topic.RECIPE && !draft.on(Topic.MATERIAL)) return "need_material";
            if ((topic == Topic.SHORTAGE || topic == Topic.TROUBLE) && !draft.on(Topic.WORK)) return "need_work";
            if (!snapshot.materials()) return "need_bag";
            if (topic == Topic.RECIPE) return snapshot.recipes() ? null : "need_recipe";
            if (topic == Topic.MATERIAL) return null;
            if (topic == Topic.WORK && !draft.on(Topic.SHORTAGE) && !draft.on(Topic.TROUBLE)) return "need_kind";
            if (!snapshot.machines()) return "need_machine";
            return snapshot.shopOpen() ? null : "need_shop";
        }

        void update() {
            if (topic == null) {
                var pace = draft.pace();
                value = text("pace." + pace.name().toLowerCase(Locale.ROOT));
                detail = text("budget", pace.limit, pace.minutes);
                selected = true;
            } else {
                selected = draft.on(topic);
                var gate = selected ? restriction() : null;
                limited = gate != null;
                value = text(selected ? "yes" : "no");
                detail = text(limited ? gate : "brief." + id);
            }
            setMessage(text("row", label, value, detail));
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float time) {
            int x = getX(), y = getY(), end = x + getWidth(), base = y + getHeight();
            int mid = y + getHeight() / 2, valueX = end - 57;
            boolean hot = isHoveredOrFocused();
            g.fill(x, y, end, base, hot ? 0xFFFFE2A4 : 0xFFF6E5C1);
            if (hot) g.fill(x, y, x + 2, base, TEAL);
            g.renderItem(icon.getDefaultInstance(), x + 4, mid - 8);
            label(g, label, x + 24, mid - 4, 76, INK);
            label(g, detail, x + 104, mid - 4, valueX - x - 108, limited ? RUST : MUTED);
            boolean green = selected && !limited && snapshot.enabled() && !snapshot.quiet() && snapshot.cooperation();
            g.fill(valueX, y, end, base, green ? TEAL : selected ? 0xFFF3CB8B : 0xFFE8D8BC);
            centered(g, value, valueX, mid - 4, end - valueX, green ? WHITE : INK);
        }
    }
}
