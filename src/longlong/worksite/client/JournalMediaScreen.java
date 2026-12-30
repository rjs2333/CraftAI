package longlong.worksite.client;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import javax.sound.sampled.Mixer;
import longlong.gamechat.TogetherSession.Limits;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Client-side draft. Opening settings never opens an input line or requests a World session. */
public final class JournalMediaScreen extends Screen {
    private static final int NIGHT = 0xFF1C3544, INK = 0xFF382D22, PAPER = 0xFFFFF1D3;
    private static final int GOLD = 0xFFFFD585, TEAL = 0xFF155E54, RUST = 0xFF95391F;
    private final Screen parent;
    private final Row interval = new Row("interval", "seconds", Limits.MIN_INTERVAL, Limits.MAX_INTERVAL);
    private final Row views = new Row("views", "frames", 1, Limits.MAX_VIEWS);
    private final Row minutes = new Row("minutes", "mins", 1, Limits.MAX_MINUTES);
    private final Row voices = new Row("voices", "lines", 1, Limits.MAX_VOICES);
    private final Row attempts = new Row("attempts", "tries", 1, Limits.MAX_ATTEMPTS);
    private final List<Row> rows = List.of(interval, views, minutes, voices, attempts);
    private boolean speak;
    private String microphone;
    private List<String> devices = List.of();
    private CompletableFuture<List<String>> scan;
    private Key speech, picker, clear, save;
    private int left, top, panel, bottom, step;
    private Component notice;
    private boolean failed;

    /** Called on the client thread, also from the mod list without a world. */
    public static void open(Screen parent) {
        Minecraft.getInstance().setScreen(new JournalMediaScreen(parent));
    }

    private JournalMediaScreen(Screen parent) {
        super(text("title"));
        this.parent = parent;
        load(GameChatClientConfig.preferences());
    }

    static Component text(String key, Object... args) {
        return Component.translatable("craftai.journal.media05." + key, args);
    }

    private void load(JournalMediaPreferences settings) {
        speak = settings.speakReplies();
        microphone = settings.microphone();
        var limits = settings.limits();
        interval.value = limits.intervalSeconds();
        views.value = limits.views();
        minutes.value = limits.minutes();
        voices.value = limits.voices();
        attempts.value = limits.attempts();
    }

    private Limits limits() {
        return new Limits(interval.value, views.value, minutes.value, voices.value, attempts.value);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public void removed() { discardScan(); }
    @Override public void renderBackground(GuiGraphics g, int x, int y, float time) {}

    @Override protected void init() {
        int extra = Math.clamp((height - 240) / 8, 0, 4);
        step = 20 + extra;
        panel = Math.min(416, width - 12);
        left = (width - panel) / 2;
        top = (height - 228 - 8 * extra) / 2;
        bottom = top + 228 + 8 * extra;
        int x = left + 10, y = top + 28;
        speech = key(x, y, 110, Component.empty(), () -> {
            speak = !speak;
            changed();
        });
        picker = key(x, y + step, panel - 84, Component.empty(), this::pick);
        clear = key(left + panel - 70, y + step, 60, text("clear"), () -> {
            microphone = "";
            devices = List.of();
            changed();
        });
        for (int i = 0; i < rows.size(); i++) rows.get(i).init(y + (2 + i) * step + 6);
        int third = (panel - 28) / 3;
        key(x, bottom - 27, third, text("defaults"), () -> {
            discardScan();
            devices = List.of();
            load(JournalMediaPreferences.DEFAULT);
            changed();
            notice = text("restored");
        });
        key(x + third + 4, bottom - 27, third, text("cancel"), this::onClose);
        save = key(x + 2 * (third + 4), bottom - 27, panel - 28 - 2 * third, text("save"), this::save);
        save.primary = true;
        refresh();
    }

    private void save() {
        try {
            GameChatClientConfig.save(new JournalMediaPreferences(speak, microphone, limits()));
        } catch (RuntimeException failure) {
            failed = true;
            notice = text("save_error");
            return;
        }
        onClose();
    }

    private void discardScan() {
        var pending = scan;
        scan = null;
        if (pending != null) pending.cancel(false);
    }

    private void pick() {
        if (!devices.isEmpty()) {
            nextDevice();
            return;
        }
        // Reuse the recorder's input filters, but only ask for names on explicit request.
        var request = CompletableFuture.supplyAsync(() -> MicrophoneRecorder.inputs().stream()
                .map(Mixer.Info::getName).distinct().toList());
        scan = request;
        changed();
        request.whenComplete((found, error) -> minecraft.execute(() -> {
            if (minecraft.screen != this || scan != request) return;
            scan = null;
            if (error != null || found.isEmpty()) {
                failed = true;
                notice = TogetherClient.label("device_error");
                refresh();
                return;
            }
            devices = found;
            nextDevice();
        }));
    }

    private void nextDevice() {
        microphone = devices.get((devices.indexOf(microphone) + 1) % devices.size());
        changed();
    }

    private void changed() {
        notice = null;
        failed = false;
        refresh();
    }

    private void refresh() {
        speech.setMessage(GameChatRuntime.t(speak ? "speech.on" : "speech.off"));
        Component name = microphone.isEmpty() ? text("each_time") : Component.literal(microphone);
        picker.setMessage(scan != null ? TogetherClient.label("scanning") : text("preferred", name));
        picker.setTooltip(Tooltip.create(microphone.isEmpty() ? text("scan_tip")
                : Component.empty().append(name).append("\n").append(text("scan_tip"))));
        save.active = picker.active = scan == null;
        clear.active = scan == null && !microphone.isEmpty();
        for (Row row : rows) row.refresh();
    }

    private final class Row {
        final String name, unit;
        final int min, max;
        int value, y;
        Key less, more;

        Row(String name, String unit, int min, int max) {
            this.name = name;
            this.unit = unit;
            this.min = min;
            this.max = max;
        }

        void init(int y) {
            this.y = y;
            less = key(left + panel - 130, y, 22, Component.empty(), () -> adjust(-1));
            more = key(left + panel - 32, y, 22, Component.empty(), () -> adjust(1));
            less.symbol = "−";
            more.symbol = "+";
            Component tip = text("step", text(name), min, max, jump());
            less.setTooltip(Tooltip.create(tip));
            more.setTooltip(Tooltip.create(tip));
        }

        private int jump() { return this == interval ? 30 : 5; }

        private void adjust(int sign) {
            value = Math.clamp(value + sign * (hasShiftDown() ? jump() : 1), min, max);
            changed();
        }

        void refresh() {
            less.active = value > min;
            more.active = value < max;
            less.setMessage(text("decrease", text(name), text(unit, value)));
            more.setMessage(text("increase", text(name), text(unit, value)));
        }

        void draw(GuiGraphics g) {
            int center = left + panel - 70;
            int baseline = y + (step - 11) / 2;
            g.drawString(font, text(name), left + 13, baseline, INK, false);
            g.fill(center - 36, y, center + 36, y + step - 2, 0xFFF2E1BC);
            Component amount = text(unit, value);
            g.drawString(font, amount, center - font.width(amount) / 2, baseline, TEAL, false);
        }
    }

    private Key key(int x, int y, int w, Component label, Runnable action) {
        return addRenderableWidget(new Key(x, y, w, step - 2, label, action));
    }

    private final class Key extends AbstractButton {
        private final Runnable action;
        private boolean primary;
        private String symbol;

        Key(int x, int y, int w, int h, Component label, Runnable action) {
            super(x, y, w, h, label);
            this.action = action;
        }

        @Override public void onPress() { if (active) action.run(); }
        @Override protected void updateWidgetNarration(NarrationElementOutput out) { defaultButtonNarrationText(out); }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float time) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean hot = active && isHoveredOrFocused();
            int face = !active ? 0xFFE2D8C2 : primary ? (hot ? 0xFF287961 : TEAL) : (hot ? GOLD : 0xFFF1C886);
            g.fill(x, y, x + w, y + h, primary ? 0xFF103C39 : 0xFFA77B45);
            g.fill(x, y, x + w, y + h - 2, face);
            if (hot) g.renderOutline(x, y, w, h, NIGHT);
            String label = symbol == null ? getMessage().getString() : symbol;
            if (font.width(label) > w - 8) label = font.plainSubstrByWidth(label, w - 8 - font.width("…")) + "…";
            g.drawString(font, label, x + (w - font.width(label)) / 2, y + (h - 10) / 2,
                    !active ? 0xFF786C59 : primary ? 0xFFFFFFFF : INK, false);
        }
    }

    @Override public void render(GuiGraphics g, int mx, int my, float time) {
        int right = left + panel;
        g.fill(0, 0, width, height, minecraft.level == null ? 0xFF132531 : 0x800B1922);
        g.fill(left, top, right, bottom, NIGHT);
        g.fill(left + 2, top + 24, right - 2, bottom - 2, PAPER);
        g.drawString(font, title, left + 11, top + 8, GOLD, false);
        Component scope = text("scope");
        g.drawString(font, scope, right - 11 - font.width(scope), top + 8, PAPER, false);
        String manual = text("manual", GameChatClient.voiceKeyLabel()).getString();
        g.drawString(font, font.plainSubstrByWidth(manual, panel - 138), left + 128, top + 28 + (step - 11) / 2, INK, false);
        int rule = top + 29 + 2 * step;
        g.fill(left + 10, rule, right - 10, rule + 1, 0xFFC7AB78);
        for (Row row : rows) row.draw(g);
        Component hint = notice != null ? notice : text(limits().canRepeat() ? "quota" : "single_only");
        g.drawString(font, hint, left + 11, bottom - 52, failed ? RUST : INK, false);
        g.drawString(font, text("consent", Component.keybind("key.craftai.open_chat")), left + 11, bottom - 40, TEAL, false);
        super.render(g, mx, my, time);
    }
}
