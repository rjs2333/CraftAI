package longlong.worksite.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BiConsumer;
import longlong.worksite.JournalItems;
import longlong.worksite.JournalSettings;
import longlong.worksite.JournalSettings.Reply;
import longlong.worksite.JournalSettings.Scope;
import longlong.worksite.JournalSettings.Snapshot;
import longlong.worksite.JournalSettings.Source;
import longlong.worksite.JournalSettingsDisplay;
import longlong.worksite.JournalSettingsPreferences;
import longlong.worksite.JournalSettingsPreferences.Display;
import longlong.worksite.WorkshopFeatures.Choice;
import longlong.worksite.WorkshopFeatures.Feature;
import longlong.worksite.WorkshopFeatures.Layer;
import longlong.worksite.WorkshopFeatures.Profile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;

/** Settings from the mod list and the in-game journal share the same editor and return path. */
public final class JournalSettingsScreen extends Screen {
    private enum Transfer { DISPLAY, BASE, INPUT }

    private enum Tab {
        BASIC(Items.WRITABLE_BOOK, null),
        COMPANION(Items.POPPY, "@companion"),
        BUSINESS(Items.EMERALD, "@business"),
        WORKSHOP(Items.CRAFTING_TABLE, "@workprefs"),
        MEMORY(Items.BOOK, "@memory"),
        MEDIA(Items.NOTE_BLOCK, "@media"),
        CONNECT(Items.ENDER_PEARL, "@connect"),
        PERMISSIONS(Items.TRIPWIRE_HOOK, "@permissions"),
        COMPAT(Items.COMPARATOR, null),
        ADVANCED(Items.SPYGLASS, null);

        final Item icon;
        final String route;

        Tab(Item icon, String route) {
            this.icon = icon;
            this.route = route;
        }

        Component label() { return text("tab." + name().toLowerCase(Locale.ROOT)); }
    }

    private record Session(MinecraftServer server, UUID owner, ResourceKey<Level> dimension) {
        static Session capture(Minecraft mc) {
            var server = mc.getSingleplayerServer();
            return server == null || server.isPublished() || mc.player == null || mc.level == null
                    ? null : new Session(server, mc.player.getUUID(), mc.level.dimension());
        }

        boolean matches(Minecraft mc) {
            return server == mc.getSingleplayerServer() && !server.isPublished() && mc.player != null
                    && owner.equals(mc.player.getUUID()) && mc.level != null && dimension.equals(mc.level.dimension());
        }

        CompletableFuture<Reply> read() {
            return server.submit(() -> JournalSettings.read(server, owner, dimension));
        }

        CompletableFuture<Reply> save(Snapshot expected, Scope scope, Layer draft) {
            return server.submit(() -> JournalSettings.save(server, owner, dimension, expected, scope, draft));
        }
    }

    private static final int NIGHT = 0xFF172F42, PAPER = 0xFFFFF1D3, GOLD = 0xFFFFDB8A;
    private static final int INK = 0xFF382E26, TEAL = 0xFF125C56, RUST = 0xFF8B3E28, MUTED = 0xFF6F5844;
    private final Screen parent;
    private final BiConsumer<Screen, String> visit;
    private final Session session;
    private final List<JournalSettingsCompat.Entry> mods = JournalSettingsCompat.entries();
    private final List<Key> keys = new ArrayList<>();
    private final long installed = mods.stream().filter(JournalSettingsCompat.Entry::installed).count();

    private Tab tab = Tab.BASIC;
    private Scope scope = Scope.WORLD;
    private Snapshot snapshot;
    private Layer draft;
    private Display display, displayDraft;
    private boolean editingDisplay;
    private Transfer transfer;
    private EditBox codeInput;
    private CompletableFuture<Reply> pending;
    private boolean fresh = true, saving, error;
    private Component notice;
    private Component journalHeading;
    private int left, top, split, body, edge, bottom, row, page, pageSize;
    private boolean wide;

    private JournalSettingsScreen(Screen parent, BiConsumer<Screen, String> visit) {
        super(text("title"));
        this.parent = parent;
        this.visit = visit;
        this.session = Session.capture(Minecraft.getInstance());
    }

    /** IConfigScreenFactory needs a screen, not a side-effecting call to setScreen. */
    public static Screen create(Screen parent, BiConsumer<Screen, String> visit) {
        return new JournalSettingsScreen(parent, visit);
    }

    /** Called by the journal on the client thread. */
    public static void open(Screen parent, BiConsumer<Screen, String> visit) {
        Minecraft.getInstance().setScreen(create(parent, visit));
    }

    private static Component text(String key, Object... arguments) {
        return Component.translatable("craftai.journal.settings." + key, arguments);
    }

    private static Component config(String key) {
        return Component.translatable(JournalSettings.CONFIG_KEY + key);
    }

    private static Component profile(Profile profile) {
        return profile == null ? text("inherit") : config("profile." + profile.name());
    }

    private static Component choice(Choice choice) {
        return choice == null ? text("inherit") : config("choice." + choice.name());
    }

    private Component source() {
        return text(snapshot.source() == Source.INSTANCE ? "instance" : "world_file");
    }

    private boolean dirty() {
        if (editingDisplay) return !display.equals(displayDraft);
        return snapshot != null && !snapshot.layer(scope).equals(draft);
    }

    private void speak(String key, boolean failed) {
        notice = text(key);
        error = failed;
    }

    private void request() {
        display = displayDraft = JournalSettingsDisplay.read();
        if (display == null) editingDisplay = false;
        snapshot = null;
        draft = null;
        notice = null;
        if (session != null && session.matches(minecraft)) pending = session.read();
    }

    private void save() {
        if (!dirty() || pending != null) return;
        if (editingDisplay) {
            try {
                boolean saved = JournalSettingsDisplay.save(display, displayDraft);
                display = displayDraft = JournalSettingsDisplay.read();
                if (display == null) editingDisplay = false;
                speak(saved ? "saved.display" : "stale", !saved);
            } catch (RuntimeException failed) {
                speak("save_failed", true);
            }
            refresh();
            return;
        }
        if (!session.matches(minecraft)) return;
        saving = true;
        pending = session.save(snapshot, scope, draft);
        refresh();
    }

    @Override public void tick() {
        if (minecraft.screen != this) return;
        if (session != null && !session.matches(minecraft)) {
            minecraft.setScreen(null);
            return;
        }
        if (pending == null || !pending.isDone()) return;
        try {
            Reply reply = pending.join();
            snapshot = reply.snapshot();
            draft = snapshot == null ? null : snapshot.layer(scope);
            switch (reply.result()) {
                case READY -> notice = null;
                case SAVED -> speak(scope == Scope.WORLD ? "saved.world"
                        : snapshot.source() == Source.INSTANCE ? "saved.instance" : "saved.file", false);
                case STALE -> speak("stale", true);
                case UNAVAILABLE -> speak("unavailable", true);
            }
        } catch (CompletionException failed) {
            speak(saving ? "save_failed" : "read_failed", true);
        }
        pending = null;
        saving = false;
        refresh();
    }

    /** Returning from NeoForge or another section always re-reads the currently loaded file. */
    @Override public void removed() {
        pending = null;
        saving = false;
        transfer = null;
        codeInput = null;
        fresh = true;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void onClose() {
        if (saving) return;
        if (transfer != null) select(Tab.ADVANCED);
        else if (dirty()) cancel();
        else minecraft.setScreen(parent);
    }

    private boolean canLeave() {
        if (saving) return false;
        if (dirty()) {
            speak("unsaved", true);
            return false;
        }
        return session == null || session.matches(minecraft);
    }

    private void select(Tab next) {
        if (!canLeave()) return;
        if (next.route != null) {
            visit.accept(this, next.route);
            return;
        }
        tab = next;
        transfer = null;
        editingDisplay = false;
        notice = null;
        refresh();
    }

    private void nativeScreen() {
        if (!canLeave()) return;
        var container = ModList.get().getModContainerById(JournalSettings.MOD_ID).orElseThrow();
        minecraft.setScreen(new ConfigurationScreen(container, this));
    }

    private void changeScope(Scope next) {
        if ((!editingDisplay && scope == next) || !canLeave()) return;
        editingDisplay = false;
        scope = next;
        draft = snapshot.layer(scope);
        notice = null;
        refresh();
    }

    private void cancel() {
        if (editingDisplay) displayDraft = display;
        else draft = snapshot.layer(scope);
        speak("cancelled", false);
        refresh();
    }

    private void reset() {
        if (editingDisplay) displayDraft = Display.DEFAULTS;
        else draft = scope == Scope.WORLD ? Layer.INHERIT : Layer.defaults();
        speak(dirty() ? resetMessage() : "unchanged", false);
        refresh();
    }

    private String resetMessage() {
        return editingDisplay ? "reset.display" : scope == Scope.WORLD ? "reset.world" : "reset.config";
    }

    private void showDisplay(Display next) {
        if (!canLeave()) return;
        tab = Tab.BASIC;
        editingDisplay = true;
        displayDraft = next;
        notice = null;
        refresh();
    }

    private void toggleDisplay(boolean layout) {
        displayDraft = layout ? new Display(!displayDraft.compact(), displayDraft.tips())
                : new Display(displayDraft.compact(), !displayDraft.tips());
        notice = null;
        refresh();
    }

    private void cycle(Feature feature) {
        if (feature == null) {
            Profile current = draft.profile();
            draft = draft.withProfile(current == Profile.BASIC ? Profile.COMPANION
                    : current == Profile.COMPANION && scope == Scope.WORLD ? null : Profile.BASIC);
        } else {
            Choice current = draft.choices().get(feature);
            Choice next = current == null ? Choice.PRESET : switch (current) {
                case PRESET -> Choice.ON;
                case ON -> Choice.OFF;
                case OFF -> scope == Scope.WORLD ? null : Choice.PRESET;
            };
            draft = draft.withChoice(feature, next);
        }
        notice = null;
        refresh();
    }

    private void openTransfer(Transfer next) {
        transfer = next;
        notice = null;
        rebuildWidgets();
    }

    private void copy(String code) {
        minecraft.keyboardHandler.setClipboard(code);
        speak("copied", false);
    }

    private void paste() {
        String code = minecraft.keyboardHandler.getClipboard();
        if (codeInput == null) {
            preview(code);
        } else if (Display.decode(code).isPresent() || JournalSettingsPreferences.decode(code).isPresent()) {
            // Do not echo unrelated clipboard text or truncate it into a different code.
            codeInput.setValue(code);
            setFocused(codeInput);
        } else {
            speak("invalid_code", true);
        }
    }

    private void preview(String code) {
        var ui = Display.decode(code);
        if (ui.isPresent()) {
            if (display == null) {
                speak("read_failed", true);
                return;
            }
            transfer = null;
            showDisplay(ui.get());
            speak(dirty() ? "pasted.display" : "unchanged", false);
            return;
        }
        var decoded = JournalSettingsPreferences.decode(code);
        if (decoded.isEmpty()) {
            speak("invalid_code", true);
            return;
        }
        if (snapshot == null || snapshot.source() != Source.INSTANCE) {
            speak("transfer.legacy", true);
            return;
        }
        transfer = null;
        tab = Tab.BASIC;
        editingDisplay = false;
        scope = Scope.CONFIG;
        draft = decoded.get();
        speak(dirty() ? "pasted" : "same", false);
        refresh();
    }

    /** Keep keyboard focus on a setting when its value changes. */
    private void refresh() {
        int focused = keys.indexOf(getFocused());
        rebuildWidgets();
        if (focused >= 0 && focused < keys.size() && keys.get(focused).active) setFocused(keys.get(focused));
    }

    @Override protected void init() {
        if (fresh) {
            fresh = false;
            request();
        }
        keys.clear();
        if (transfer != Transfer.INPUT) codeInput = null;
        int w = Math.min(displayDraft != null && displayDraft.compact() ? 362 : 488, width - 12);
        int h = Math.min(292, height - 12);
        left = (width - w) / 2;
        top = (height - h) / 2;
        wide = w >= 414;
        split = left + (wide ? 111 : 82);
        body = split + 7;
        edge = left + w - 7;
        bottom = top + h;
        row = (h - 112) / 6;
        int line = (h - 26) / Tab.values().length;
        for (Tab item : Tab.values()) {
            boolean available = item.route == null || item == Tab.MEDIA || snapshot != null;
            var button = new Key(left + 4, top + 24 + line * item.ordinal(), split - left - 8, line - 1,
                    item.label(), item == tab ? Tone.SELECTED : Tone.TAB, () -> select(item));
            button.icon = wide ? item.icon : null;
            add(button, available, available ? null : text("need_world"));
        }
        key(edge - 122, top + 4, 60, text("native"), Tone.GOLD, true, text("native.tip"), this::nativeScreen);
        key(edge - 59, top + 4, 18, text("help"), Tone.GOLD, true, text("help.tip"), () -> {
            if (canLeave()) visit.accept(this, "@help/settings");
        });
        key(edge - 38, top + 4, 38, text("back"), Tone.GOLD, true, null, this::onClose);
        switch (tab) {
            case BASIC -> basicControls();
            case COMPAT -> compatControls();
            case ADVANCED -> advancedControls();
            default -> throw new IllegalStateException("External page");
        }
    }

    private void basicControls() {
        int w = edge - body;
        int a = (w - 6) * 32 / 100, b = (w - 6) * 36 / 100;
        boolean local = snapshot != null;
        boolean shared = local && snapshot.source() == Source.INSTANCE;
        Component baseLabel = !local ? text("base") : shared && !wide ? text("shared") : source();
        key(body, top + 26, a, text("world"), !editingDisplay && scope == Scope.WORLD ? Tone.GREEN : Tone.GOLD,
                local, text("world.tip"), () -> changeScope(Scope.WORLD));
        key(body + a + 3, top + 26, b, baseLabel,
                !editingDisplay && scope == Scope.CONFIG ? Tone.GREEN : Tone.GOLD, local,
                text(!local ? "need_world" : shared ? "instance.tip" : "world_file.tip"),
                () -> changeScope(Scope.CONFIG));
        key(body + a + b + 6, top + 26, w - a - b - 6, text("display"), editingDisplay ? Tone.GREEN : Tone.GOLD,
                display != null && pending == null, text("hint.display"), () -> showDisplay(display));
        if (editingDisplay) {
            displayKey(true, displayDraft.compact());
            displayKey(false, displayDraft.tips());
            editControls();
            return;
        }
        if (snapshot == null) {
            if (minecraft.level == null) journalHeading = journalHeading();
            int size = Math.min(w, 184), x = body + (w - size) / 2;
            key(x, bottom - 65, size, text("native.full"), Tone.GREEN, true, text("native.tip"), this::nativeScreen);
            if (session != null) {
                key(x, bottom - 41, size, text("refresh"), Tone.GOLD, pending == null, null, this::reload);
            }
            return;
        }

        Layer base = scope == Scope.CONFIG ? draft : snapshot.config();
        Layer world = scope == Scope.WORLD ? draft : snapshot.world();
        var preset = profile(world.profileOr(base.profile()));
        addRow(null, config("profile"), profile(draft.profile()), preset, profile(base.profile()),
                world.profile() != null, INK);
        for (Feature feature : Feature.values()) {
            boolean on = world.enabled(feature, base);
            addRow(feature, text("feature." + feature.name().toLowerCase(Locale.ROOT)),
                    choice(draft.choices().get(feature)), choice(on ? Choice.ON : Choice.OFF),
                    choice(base.choices().get(feature)), world.choices().containsKey(feature), on ? TEAL : RUST);
        }
        editControls();
    }

    private int displayY(boolean layout) {
        return top + 58 + (layout ? 0 : (bottom - top - 120) / 2);
    }

    private void displayKey(boolean layout, boolean enabled) {
        String name = layout ? "compact" : "tips";
        var title = text("toggle", text(name), choice(enabled ? Choice.ON : Choice.OFF));
        key(body, displayY(layout), edge - body, title, enabled ? Tone.GREEN : Tone.GOLD,
                true, null, () -> toggleDisplay(layout));
    }

    private void editControls() {
        int w = edge - body;
        int third = (w - 6) / 3;
        key(body, bottom - 24, third, text(!editingDisplay && scope == Scope.WORLD ? "clear" : "restore"),
                Tone.GOLD, true, text(resetMessage()), this::reset);
        key(body + third + 3, bottom - 24, third, text("cancel"), Tone.GOLD, dirty(), null, this::cancel);
        key(body + 2 * third + 6, bottom - 24, w - 2 * third - 6, text("save"), Tone.GREEN, dirty(),
                text(editingDisplay ? "hint.display" : "save.tip"), this::save);
    }

    private void addRow(Feature feature, Component name, Component value, Component result, Component baseValue,
                        boolean overridden, int color) {
        int index = feature == null ? 0 : feature.ordinal() + 1;
        int y = top + 60 + index * row;
        var note = config((feature == null ? "profile" : feature.name().toLowerCase(Locale.ROOT)) + ".tooltip");
        var details = text("row.tip", note, source(), baseValue, text(overridden ? "explicit" : "inherited"));
        add(new ValueKey(y, name, value, result, color, overridden && scope == Scope.CONFIG,
                () -> cycle(feature)), true, details);
    }

    private void reload() {
        request();
        refresh();
    }

    private void advancedControls() {
        if (transfer != null) {
            transferControls();
            return;
        }
        if (session != null) {
            key(edge - 61, top + 27, 61, text("refresh"), Tone.GOLD, pending == null, null, this::reload);
        }
        boolean shared = snapshot != null && snapshot.source() == Source.INSTANCE;
        int half = (edge - body - 4) / 2;
        key(body, bottom - 46, half, text("export.display"), Tone.GOLD, pending == null && display != null,
                text("export.display.tip"), () -> openTransfer(Transfer.DISPLAY));
        key(edge - half, bottom - 46, half, text("export.base"), Tone.GOLD, shared,
                text(shared ? "export.base.tip" : "transfer.legacy"), () -> openTransfer(Transfer.BASE));
        key(body, bottom - 24, half, text("enter"), Tone.GREEN, pending == null,
                text("enter.tip"), () -> openTransfer(Transfer.INPUT));
        key(edge - half, bottom - 24, half, text("paste"), Tone.GREEN,
                pending == null, text("paste.tip"), this::paste);
    }

    private void transferControls() {
        int half = (edge - body - 4) / 2;
        if (transfer == Transfer.INPUT) {
            String previous = codeInput == null ? "" : codeInput.getValue();
            codeInput = new EditBox(font, body + 3, top + 86, edge - body - 6, 20, text("enter")) {
                @Override public boolean keyPressed(int key, int scan, int modifiers) {
                    // Vanilla EditBox would access the clipboard before our explicit buttons.
                    if (Screen.isPaste(key) || Screen.isCopy(key) || Screen.isCut(key)) {
                        speak("buttons_only", false);
                        return true;
                    }
                    return super.keyPressed(key, scan, modifiers);
                }
            };
            codeInput.setMaxLength(96);
            codeInput.setHint(text("enter.hint"));
            codeInput.setValue(previous);
            codeInput.setResponder(value -> notice = null);
            addRenderableWidget(codeInput);
            setInitialFocus(codeInput);
            key(body, top + 114, half, text("fill"), Tone.GOLD, true, text("fill.tip"), this::paste);
            key(edge - half, top + 114, half, text("erase"), Tone.GOLD, true, null, () -> {
                codeInput.setValue("");
                setFocused(codeInput);
            });
            key(edge - half, bottom - 24, half, text("review"), Tone.GREEN, true, null,
                    () -> preview(codeInput.getValue()));
        } else {
            String code = transfer == Transfer.DISPLAY ? display.code() : JournalSettingsPreferences.encode(snapshot);
            int lineWidth = edge - body - 16;
            // Keep separators and case exactly as encoded, even when the narrow page needs multiple lines.
            int y = top + 89;
            for (int first = 0; first < code.length(); y += font.lineHeight + 3) {
                int end = first + font.plainSubstrByWidth(code.substring(first), lineWidth).length();
                if (end < code.length()) {
                    int separator = code.lastIndexOf(':', end - 1);
                    if (separator >= first) end = separator + 1;
                }
                end = Math.max(first + 1, end);
                var line = new StringWidget(body + 8, y, lineWidth, font.lineHeight,
                        Component.literal(code.substring(first, end)), font).alignLeft().setColor(NIGHT);
                line.active = false;
                addRenderableWidget(line);
                first = end;
            }
            key(edge - half, bottom - 24, half, text("copy"), Tone.GREEN, true, text("copy.tip"), () -> copy(code));
        }
        key(body, bottom - 24, half, text("return"), Tone.GOLD, true, null, this::onClose);
    }

    private void compatControls() {
        pageSize = Math.max(1, (bottom - top - 100) / 31);
        page = Math.min(page, pages() - 1);
        key(body, bottom - 24, 61, text("prev"), Tone.GOLD, page > 0, null, () -> { page--; refresh(); });
        key(edge - 61, bottom - 24, 61, text("next"), Tone.GOLD, page + 1 < pages(), null, () -> { page++; refresh(); });
    }

    private int pages() {
        return (mods.size() + pageSize - 1) / pageSize;
    }

    private void key(int x, int y, int w, Component label, Tone tone, boolean enabled, Component tip, Runnable run) {
        add(new Key(x, y, w, 18, label, tone, run), enabled, tip);
    }

    private void add(Key key, boolean enabled, Component tip) {
        key.active = enabled && !saving;
        if (tip != null && (displayDraft == null || displayDraft.tips())) key.setTooltip(Tooltip.create(tip));
        keys.add(key);
        addRenderableWidget(key);
    }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float time) {}

    @Override public void render(GuiGraphics g, int mx, int my, float time) {
        if (minecraft.level == null) g.fillGradient(0, 0, width, height, 0xFF142537, 0xFF294D56);
        else g.fill(0, 0, width, height, 0x99091523);
        g.fill(left - 2, top - 2, edge + 9, bottom + 3, 0xFF0E202E);
        g.fill(left, top, edge + 7, bottom, NIGHT);
        g.fill(split, top, edge + 7, bottom, PAPER);
        g.fill(split, top, split + 2, bottom, 0xFFE0B778);
        g.fill(split + 2, top + 23, edge + 7, top + 24, 0xFFDBBF91);
        g.fill(left + 6, top + 20, split - 6, top + 21, 0xFF4E6F7A);
        label(g, getTitle(), left + 9, top + 7, split - left - 14, GOLD);
        label(g, tab.label(), body, top + 8, edge - body - 125, INK);
        switch (tab) {
            case BASIC -> drawBasic(g);
            case ADVANCED -> drawAdvanced(g);
            case COMPAT -> drawCompat(g);
            default -> throw new IllegalStateException("External page");
        }
        super.render(g, mx, my, time);
    }

    private void drawBasic(GuiGraphics g) {
        if (editingDisplay) {
            paragraph(g, text("compact.tooltip"), displayY(true) + 23, 2, MUTED);
            paragraph(g, text("tips.tooltip"), displayY(false) + 23, 2, MUTED);
            feedback(g, text("hint.display"));
            return;
        }
        if (snapshot == null) {
            if (minecraft.level == null && pending == null && notice == null) {
                titleTip(g, 0, JournalItems.JOURNAL.get(), journalHeading, text("intro.inventory"));
                titleTip(g, 1, Items.LEVER, text("intro.private"), text("intro.preset"));
                titleTip(g, 2, Items.LANTERN, Component.translatable("craftai.journal.guide.settings.title"),
                        text("intro.help"));
                centered(g, text("intro.local"), body, edge, bottom - 29, MUTED);
                return;
            }
            g.renderItem(Items.WRITABLE_BOOK.getDefaultInstance(), (body + edge) / 2 - 8, top + 54);
            var info = pending != null ? text("loading") : notice != null ? notice
                    : text("need_world");
            paragraph(g, info, top + 78, 6, notice != null && error ? RUST : INK);
            return;
        }

        label(g, text("function"), body + 4, top + 48, valueStart() - body - 5, MUTED);
        centered(g, text(dirty() ? "draft" : "choice"), valueStart(), resultStart(), top + 48, MUTED);
        centered(g, text(dirty() ? "preview" : "effective"), resultStart(), edge, top + 48, MUTED);
        String hint = scope == Scope.WORLD ? "hint.world"
                : snapshot.source() == Source.INSTANCE ? "hint.instance" : "hint.file";
        feedback(g, text(hint));
    }

    private Component journalHeading() {
        String action = "key.craftai.journal";
        for (var binding : minecraft.options.keyMappings) {
            if (!action.equals(binding.getName()) || binding.isUnbound()) continue;
            var key = binding.getTranslatedKeyMessage();
            var heading = JournalFrame.ui("shortcut", key);
            return font.width(heading) <= Math.min(224, edge - body) - 24 ? heading : text("intro.key", key);
        }
        return Component.translatable(action);
    }

    private void titleTip(GuiGraphics g, int index, Item icon, Component heading, Component detail) {
        int span = Math.min(224, edge - body), x = (body + edge - span) / 2;
        // Divide only the space between the existing scope tabs and the native config button.
        int stride = (bottom - 65 - (top + 44)) / 3;
        int y = top + 44 + index * stride;
        if (index > 0) g.fill(x + 24, y, x + span, y + 1, 0xFFE7D1AD);
        int middle = y + stride / 2;
        g.renderItem(icon.getDefaultInstance(), x, middle - 8);
        label(g, heading, x + 24, middle - 11, span - 24, TEAL);
        label(g, detail, x + 24, middle + 2, span - 24, INK);
    }

    private void drawAdvanced(GuiGraphics g) {
        if (transfer != null) {
            boolean input = transfer == Transfer.INPUT;
            String title = input ? "enter" : transfer == Transfer.DISPLAY ? "export.display" : "export.base";
            label(g, text(title), body, top + 35, edge - body, TEAL);
            paragraph(g, text(title + ".tip"), top + 54, 3, INK);
            if (!input) {
                g.fill(body, top + 82, edge, top + 143, 0xFFF2DDB3);
                g.fill(body, top + 82, body + 2, top + 143, TEAL);
            }
            feedback(g, text(input ? "review.tip" : "copy.tip"));
            return;
        }
        label(g, text("diagnostics"), body, top + 32, edge - body - 65, TEAL);
        Component none = text("none");
        int overrides = 0, enabled = 0;
        if (snapshot != null) {
            var world = snapshot.world();
            overrides = world.choices().size() + (world.profile() != null ? 1 : 0);
            for (Feature feature : Feature.values()) {
                if (world.enabled(feature, snapshot.config())) enabled++;
            }
        }
        diagnostic(g, 0, "access", text(snapshot != null ? "owner" : session == null ? "offline" : "waiting"));
        diagnostic(g, 1, "source", snapshot == null ? none : source());
        diagnostic(g, 2, "overrides", snapshot == null ? none : text("count", overrides, 6));
        diagnostic(g, 3, "enabled", snapshot == null ? none : text("count", enabled, Feature.values().length));
        diagnostic(g, 4, "mods", text("count", installed, mods.size()));
        paragraph(g, text("transfer"), bottom - 103, 3, INK);
        feedback(g, text(snapshot == null || snapshot.source() == Source.WORLD_FILE
                ? "transfer.legacy" : "transfer.preview"), bottom - 71);
    }

    private void diagnostic(GuiGraphics g, int index, String key, Component value) {
        int line = (bottom - top - 156) / 5;
        int y = top + 50 + index * line;
        int middle = (body + edge) / 2;
        label(g, text("diag." + key), body, y, middle - body, INK);
        label(g, value, edge - Math.min(edge - middle, font.width(value)), y, edge - middle, TEAL);
        g.fill(body, y + 11, edge, y + 12, 0xFFE7D1AD);
    }

    private void drawCompat(GuiGraphics g) {
        label(g, text("installed", installed, mods.size()), body, top + 31, edge - body, TEAL);
        int first = page * pageSize;
        int spacing = (bottom - top - 100) / pageSize;
        for (int i = first; i < Math.min(mods.size(), first + pageSize); i++) {
            var mod = mods.get(i);
            int y = top + 46 + (i - first) * spacing;
            int color = mod.installed() ? TEAL : MUTED;
            g.fill(body, y, body + 2, y + 23, mod.installed() ? TEAL : 0xFFC9AA80);
            label(g, Component.literal(mod.name()), body + 6, y + 1, edge - body - 69, INK);
            var state = text(mod.installed() ? "present" : "missing");
            label(g, state, edge - font.width(state), y + 1, 62, color);
            var use = mod.missingDependency() == null ? text("mod." + mod.id())
                    : text("needs", mod.missingDependency());
            label(g, use, body + 6, y + 13, edge - body - 6, mod.missingDependency() == null ? MUTED : RUST);
        }
        centered(g, text("count", page + 1, pages()), body + 62, edge - 62, bottom - 19, INK);
        paragraph(g, text("compat.tip"), bottom - 49, 2, MUTED);
    }

    private void feedback(GuiGraphics g, Component hint) {
        feedback(g, hint, bottom - 49);
    }

    private void feedback(GuiGraphics g, Component hint, int y) {
        Component line = pending != null ? text(saving ? "saving" : "loading") : notice != null ? notice : hint;
        paragraph(g, line, y, 2, notice != null && error ? RUST : TEAL);
    }

    private void paragraph(GuiGraphics g, Component message, int y, int rows, int color) {
        int i = 0;
        for (var line : font.split(message, edge - body)) {
            if (i == rows) break;
            g.drawString(font, line, body, y + 10 * i++, color, false);
        }
    }

    private void label(GuiGraphics g, Component message, int x, int y, int limit, int color) {
        if (font.width(message) <= limit) g.drawString(font, message, x, y, color, false);
        else g.drawString(font, font.plainSubstrByWidth(message.getString(), limit - font.width("…")) + "…",
                x, y, color, false);
    }

    private void centered(GuiGraphics g, Component message, int x, int end, int y, int color) {
        int room = end - x - 4;
        label(g, message, x + 2 + Math.max(0, (room - font.width(message)) / 2), y, room, color);
    }

    private int valueStart() { return body + (edge - body) * 34 / 100; }
    private int resultStart() { return body + (edge - body) * 68 / 100; }

    private enum Tone { TAB, SELECTED, GOLD, GREEN }

    private class Key extends AbstractButton {
        private final Tone tone;
        private final Runnable action;
        private Item icon;

        Key(int x, int y, int w, int h, Component title, Tone tone, Runnable action) {
            super(x, y, w, h, title);
            this.tone = tone;
            this.action = action;
        }

        @Override public void onPress() {
            if (active && !saving && minecraft.screen == JournalSettingsScreen.this
                    && (session == null || session.matches(minecraft))) action.run();
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float time) {
            int x = getX(), y = getY(), r = x + getWidth(), b = y + getHeight();
            boolean hot = active && isHoveredOrFocused();
            if (tone == Tone.TAB || tone == Tone.SELECTED) {
                boolean selected = tone == Tone.SELECTED;
                if (hot || selected) {
                    g.fill(x, y, r, b, selected ? 0xFF345869 : 0xFF284756);
                    g.fill(x, y, x + 2, b, selected ? GOLD : 0xFF86C7BE);
                }
                if (icon != null) g.renderItem(icon.getDefaultInstance(), x + 5, y + (getHeight() - 16) / 2);
                int start = x + (icon == null ? 5 : 25);
                label(g, getMessage(), start, y + (getHeight() - 9) / 2, r - start - 1,
                        !active ? 0xFF92A5A9 : selected ? GOLD : 0xFFF0F7F5);
                return;
            }
            boolean green = tone == Tone.GREEN;
            g.fill(x, y, r, b, !active ? 0xFFC1AE8A : green ? 0xFF0C3C3C : 0xFFB98343);
            g.fill(x, y, r, b - 2, !active ? 0xFFE5D6B9 : green ? (hot ? 0xFF277966 : TEAL)
                    : (hot ? GOLD : 0xFFF3CB8B));
            centered(g, getMessage(), x, r, y + (getHeight() - 10) / 2,
                    !active ? MUTED : green ? 0xFFFFFFFF : INK);
        }
    }

    private final class ValueKey extends Key {
        private final Component name, value, result;
        private final int color;
        private final boolean marked;

        ValueKey(int y, Component name, Component value, Component result, int color, boolean marked, Runnable action) {
            super(body, y, edge - body, row - 2, text("row", name, value, result), Tone.GOLD, action);
            this.name = name;
            this.value = value;
            this.result = result;
            this.color = color;
            this.marked = marked;
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float time) {
            int y = getY(), end = y + getHeight(), baseline = y + (getHeight() - 9) / 2;
            boolean hot = active && isHoveredOrFocused();
            g.fill(body, y, edge, end, hot ? 0xFFFFE2A4 : 0xFFF6E5C1);
            g.fill(valueStart(), y, resultStart(), end, hot ? GOLD : 0xFFF3CB8B);
            if (hot) g.fill(body, y, body + 2, end, TEAL);
            label(g, name, body + 4, baseline, valueStart() - body - 6, INK);
            centered(g, value, valueStart(), resultStart(), baseline, INK);
            centered(g, result, resultStart(), edge - (marked ? 6 : 0), baseline, color);
            if (marked) g.drawString(font, "*", edge - 6, baseline, RUST, false);
        }
    }
}
