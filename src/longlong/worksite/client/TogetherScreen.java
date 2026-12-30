package longlong.worksite.client;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import javax.sound.sampled.Mixer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import static longlong.worksite.client.TogetherClient.label;

/** Local preview only. Neither activity is armed by visiting this page,
 * choosing an area or enumerating input devices. */
final class TogetherScreen extends Screen {
    private enum Mode { OFF, ONCE, CONTINUOUS }
    private static final int HEIGHT = 229;
    private final GameChatScreen parent;
    private final GameChatRuntime runtime;
    private final ClientLevel level;
    private final LocalPlayer player;
    private final JournalMediaPreferences preferences = GameChatClientConfig.preferences();
    private int left, top, panel, revision, previewWidth;
    private int device = -1;
    private final Button[] areas = new Button[3];
    private Button blocks, picture, once, continuous, microphone, selectInput, start;
    private TogetherView preview;
    private TogetherView.Region requested;
    private ResourceLocation texture;
    private String previewScope;
    private long previewUntil;
    private Mode mode = Mode.OFF;
    private boolean voice, pixels, shown;
    private CompletableFuture<List<Mixer.Info>> scan;
    private List<Mixer.Info> inputs = List.of();
    private Component note;

    TogetherScreen(GameChatScreen parent, GameChatRuntime runtime) {
        super(label("title"));
        this.parent = parent;
        this.runtime = runtime;
        var mc = net.minecraft.client.Minecraft.getInstance();
        level = mc.level;
        player = mc.player;
        note = runtime.together().notice();
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(parent); }

    // A focused screen can consume the binding before gameplay receives a click.
    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (!GameChatClient.stopKey(key, scanCode)) return super.keyPressed(key, scanCode, modifiers);
        clearSelection();
        return true;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 0 || !GameChatClient.stopMouse(button)) return super.mouseClicked(x, y, button);
        clearSelection();
        return true;
    }

    @Override protected void init() {
        panel = Math.min(440, width - 12);
        left = (width - panel) / 2;
        top = (height - HEIGHT) / 2;
        previewWidth = Math.min(139, panel / 3);
        int x = left + previewWidth + 16, w = panel - previewWidth - 26;
        int third = (w - 8) / 3, half = (w - 4) / 2;
        blocks = addRenderableWidget(Button.builder(label("blocks"), b -> format(false))
                .bounds(x, top + 26, half, 20).build());
        picture = addRenderableWidget(Button.builder(label("picture"), b -> format(true))
                .bounds(x + half + 4, top + 26, w - half - 4, 20).build());
        for (var region : TogetherView.Region.values()) {
            int i = region.ordinal();
            areas[i] = addRenderableWidget(Button.builder(label("region." + region.key()), b -> select(region))
                    .bounds(x + i * (third + 4), top + 49, third, 20).build());
        }
        once = addRenderableWidget(Button.builder(label("once"), b -> choose(Mode.ONCE))
                .bounds(x, top + 72, half, 20).build());
        continuous = addRenderableWidget(Button.builder(label("continuous"), b -> choose(Mode.CONTINUOUS))
                .bounds(x + half + 4, top + 72, w - half - 4, 20).build());
        if (!preferences.limits().canRepeat())
            continuous.setTooltip(Tooltip.create(JournalMediaScreen.text("single_only")));
        selectInput = addRenderableWidget(Button.builder(label("select_input"), b -> changeDevice())
                .bounds(left + 10, top + 123, panel - 145, 20).build());
        microphone = addRenderableWidget(Button.builder(label("voice_off"), b -> {
            voice = !voice;
            note = Component.empty();
            refresh();
        }).bounds(left + panel - 131, top + 123, 121, 20).build());
        addRenderableWidget(Button.builder(label("back"), b -> onClose())
                .bounds(left + 10, top + 201, 86, 20).build());
        start = addRenderableWidget(Button.builder(label("start"), b -> start())
                .bounds(left + 100, top + 201, panel - 110, 20).build());
        updateDevice();
        refresh();
    }

    private void format(boolean image) {
        clearView();
        pixels = image;
        note = image ? label("pixel_tip") : Component.empty();
        refresh();
    }

    private void select(TogetherView.Region region) {
        clearView();
        refresh();
        if (!TogetherView.firstPerson(minecraft)) { note = label("first_person"); return; }
        int ticket = revision;
        note = label("checking");
        TogetherClient.scope(minecraft).whenComplete((scope, error) -> minecraft.execute(() -> {
            if (ticket != revision || minecraft.screen != this || !available()) return;
            if (error != null || scope == null) { note = label("unpaired"); return; }
            if (!TogetherView.firstPerson(minecraft)) { note = label("first_person"); return; }
            previewScope = scope;
            requested = region;
            previewUntil = TogetherClient.now() + 3000;
        }));
    }

    /** The picker is drawn later, in the GUI pass; no other menu can request pixels. */
    void previewFrame() {
        if (requested == null || !available() || !TogetherView.firstPerson(minecraft)
                || minecraft.options.hideGui || minecraft.getDebugOverlay().showDebugScreen()) return;
        var region = requested;
        requested = null;
        try {
            preview = TogetherView.sample(minecraft, region, pixels);
            previewUntil = TogetherClient.now() + 30_000;
            note = label(!preview.visible() ? "no_hit" : pixels ? "pixel_preview" : "preview");
        } catch (RuntimeException error) {
            clearView();
            note = label("render_error");
        }
    }

    private void choose(Mode next) {
        mode = mode == next ? Mode.OFF : next;
        note = Component.empty();
        refresh();
    }

    private void clearView() {
        revision++;
        mode = Mode.OFF;
        requested = null;
        shown = false;
        if (texture != null) minecraft.getTextureManager().release(texture);
        texture = null;
        preview = null;
        previewScope = null;
        previewUntil = 0;
    }

    private void resetChoices() {
        clearView();
        pixels = voice = false;
        var pending = scan;
        scan = null;
        if (pending != null) pending.cancel(false);
        inputs = List.of();
        device = -1;
    }

    void clearSelection() {
        resetChoices();
        updateDevice();
        note = label("cleared");
        refresh();
    }

    private void changeDevice() {
        voice = false;
        note = Component.empty();
        if (!inputs.isEmpty()) {
            device = (device + 1) % inputs.size();
            updateDevice();
            refresh();
            return;
        }
        var pending = runtime.together().inputs();
        scan = pending;
        refresh();
        pending.whenComplete((found, failure) -> minecraft.execute(() -> {
            if (minecraft.screen != this || scan != pending) return;
            scan = null;
            if (!available() || !runtime.localAsrAvailable()) return;
            if (failure == null && !found.isEmpty()) {
                inputs = found;
                device = preferences.preferredIndex(inputs.stream().map(Mixer.Info::getName).toList());
                if (device < 0) note = JournalMediaScreen.text("pick_again");
            } else note = label("device_error");
            updateDevice();
            refresh();
        }));
    }

    private void updateDevice() {
        if (device < 0) {
            selectInput.setMessage(inputs.isEmpty() ? label("select_input") : JournalMediaScreen.text("pick_manual"));
            selectInput.setTooltip(null);
            return;
        }
        String name = inputs.get(device).getName();
        String prefix = (device + 1) + "/" + inputs.size() + "  ";
        selectInput.setMessage(Component.literal(font.plainSubstrByWidth(prefix + name, selectInput.getWidth() - 13) + " ›"));
        selectInput.setTooltip(Tooltip.create(Component.literal(name)));
    }

    private boolean available() {
        return TogetherClient.local(minecraft) && minecraft.level == level && minecraft.player == player && runtime.gameConnected();
    }

    private Component choice(boolean selected, String key) {
        return selected ? label("selected", label(key)) : label(key);
    }

    private void refresh() {
        boolean allowed = available();
        boolean visible = shown && preview != null && preview.visible();
        blocks.active = allowed;
        blocks.setMessage(choice(!pixels, "blocks"));
        picture.active = allowed && runtime.imageAvailable();
        picture.setMessage(picture.active ? choice(pixels, "picture") : label("picture_off"));
        for (var region : TogetherView.Region.values()) {
            Button b = areas[region.ordinal()];
            b.active = allowed && !minecraft.options.hideGui && !minecraft.getDebugOverlay().showDebugScreen()
                    && (!pixels || picture.active);
            b.setMessage(choice(preview != null && preview.region() == region, "region." + region.key()));
        }
        once.active = allowed && visible;
        continuous.active = once.active && preferences.limits().canRepeat();
        once.setMessage(choice(mode == Mode.ONCE, "once"));
        continuous.setMessage(choice(mode == Mode.CONTINUOUS, "continuous"));
        selectInput.active = allowed && scan == null && runtime.localAsrAvailable();
        microphone.active = selectInput.active && device >= 0;
        microphone.setMessage(label(voice ? "voice_on" : "voice_off"));
        start.active = allowed && !minecraft.options.hideGui && !minecraft.getDebugOverlay().showDebugScreen()
                && !runtime.mediaBusy() && (mode != Mode.OFF && visible || voice)
                && (!voice || microphone.active);
    }

    @Override public void tick() {
        if (!minecraft.isWindowActive() || minecraft.level != level || minecraft.player != player) {
            minecraft.setScreen(null);
            return;
        }
        if (!available()) { resetChoices(); updateDevice(); }
        else if (pixels && !runtime.imageAvailable()) {
            clearView();
            pixels = false;
            note = label("image_unavailable");
        } else if ((preview != null || requested != null) && (TogetherClient.now() >= previewUntil
                || !TogetherView.firstPerson(minecraft) || minecraft.options.hideGui || minecraft.getDebugOverlay().showDebugScreen())) {
            boolean failed = requested != null;
            clearView();
            note = label(failed ? "render_error" : "refresh");
        }
        if (!runtime.localAsrAvailable()) voice = false;
        refresh();
    }

    private void start() {
        tick();
        if (minecraft.screen != this || !start.active) return;
        var view = mode == Mode.OFF ? null : preview;
        String scope = previewScope;
        boolean repeat = mode == Mode.CONTINUOUS;
        var mic = voice ? inputs.get(device) : null;
        minecraft.setScreen(null);
        runtime.together().start(minecraft, view, scope, repeat, mic, preferences.limits());
    }

    @Override public void removed() {
        resetChoices();
    }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {}

    private Component status() {
        if (!available()) return label("unpaired");
        if (minecraft.options.hideGui || minecraft.getDebugOverlay().showDebugScreen()) return label("hud");
        if (runtime.mediaBusy()) return label("busy");
        if (scan != null) return label("scanning");
        if (!note.getString().isBlank()) return note;
        if (start.active) return label("manual_voice_hint", GameChatClient.voiceKeyLabel());
        if (!runtime.localAsrAvailable()) return label("view_only");
        return label("private");
    }

    private void line(GuiGraphics g, Component text, int dx, int dy, int color) {
        int width = panel - dx - 8;
        String words = text.getString();
        if (font.width(words) > width) words = font.plainSubstrByWidth(words, width - font.width("…")) + "…";
        g.drawString(font, words, left + dx, top + dy, color);
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int right = left + panel;
        g.fill(left, top, right, top + HEIGHT, 0xF516212B);
        g.renderOutline(left, top, panel, HEIGHT, 0xFF586E7A);
        g.fill(left + 1, top + 1, right - 1, top + 22, 0xFF233848);
        line(g, title, 10, 8, 0xF1F7FA);
        var stop = label("stop_key", GameChatClient.stopKeyLabel());
        g.drawString(font, stop, right - 10 - font.width(stop), top + 8, 0xFFE09A);
        g.fill(left + 10, top + 119, right - 10, top + 120, 0xFF3A4B55);
        g.fill(left + 10, top + 171, right - 10, top + 172, 0xFF3A4B55);
        line(g, label(pixels ? "pixel_warning" : "view_hint"), 10, 97, pixels ? 0xFFCE93 : 0xC7E1EC);
        var limits = preferences.limits();
        Component budget;
        if (mode == Mode.OFF && voice) budget = JournalMediaScreen.text("view_off");
        else if (mode == Mode.ONCE) budget = JournalMediaScreen.text("single");
        else if (!limits.canRepeat()) budget = JournalMediaScreen.text("single_only");
        else budget = JournalMediaScreen.text("budget", limits.intervalSeconds(), limits.views());
        line(g, budget, 10, 108, 0xB2C3CC);
        line(g, JournalMediaScreen.text(voice ? "voice_budget" : "voice_limits", limits.attempts(), limits.voices()),
                10, 147, voice ? 0xFFCE93 : 0xC7E1EC);
        line(g, label("bystanders"), 10, 159, 0xFFCE93);
        line(g, status(), 10, 176, start.active ? 0xB8ECD4 : 0xFFDBA3);
        line(g, JournalMediaScreen.text("session_budget", limits.minutes()), 10, 188, 0xB2C3CC);
        Component hover = null;
        int middle = left + 10 + previewWidth / 2;
        g.fill(left + 10, top + 26, left + 10 + previewWidth, top + 93, 0xFF0D1820);
        for (int i = 0; !pixels && i < 9; ++i) {
            int x = middle - 34 + i % 3 * 23, y = top + 25 + i / 3 * 23;
            g.fill(x, y, x + 22, y + 22, 0xFF0D1820);
            if (preview == null) continue;
            var cell = preview.cells().get(i);
            if (cell.icon().isEmpty())
                g.drawCenteredString(font, cell.state().equals("?") ? "?" : "•", x + 11, y + 7, 0xB1CCE0);
            else g.renderItem(cell.icon(), x + 3, y + 3);
            if (mouseX >= x && mouseX < x + 22 && mouseY >= y && mouseY < y + 22) {
                hover = cell.state().equals("?") ? label("unknown") : Component.literal(cell.state());
                g.renderOutline(x, y, 22, 22, 0xFFA4E8C4);
            }
        }
        if (preview == null) g.drawCenteredString(font, label("choose"), middle, top + 56, 0xB2D5E9);
        if (preview != null && pixels) {
            if (texture == null) texture = TogetherPixels.preview(minecraft, preview.frame());
            drawImage(g, middle, top + 59, previewWidth, 67);
        }
        if (preview != null) shown = true;
        super.render(g, mouseX, mouseY, partialTick);
        if (texture != null && Math.abs(mouseX - middle) <= previewWidth / 2 && Math.abs(mouseY - top - 59) < 34)
            drawImage(g, width / 2, height / 2, width - 20, height - 40);
        if (hover != null) g.renderTooltip(font, font.split(hover, Math.min(260, width / 2)), mouseX, mouseY);
    }

    private void drawImage(GuiGraphics g, int cx, int cy, int maxWidth, int maxHeight) {
        var image = preview.frame();
        double scale = Math.min(1, Math.min((double)maxWidth / image.width(), (double)maxHeight / image.height()));
        int w = (int)(image.width() * scale), h = (int)(image.height() * scale);
        int x = cx - w / 2, y = cy - h / 2;
        g.fill(x - 2, y - 2, x + w + 2, y + h + 2, 0xFF597987);
        g.blit(texture, x, y, w, h, 0, 0, image.width(), image.height(), image.width(), image.height());
    }
}
