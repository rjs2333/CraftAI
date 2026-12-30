package longlong.worksite.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import longlong.gamechat.Conversation;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import static longlong.worksite.client.GameChatRuntime.t;

/** A non-pausing private panel. No message is put into Minecraft's public/server chat. */
final class GameChatScreen extends Screen {
    private record Line(FormattedCharSequence text, int color) {}
    private static final int MUTED = 0xB7C5D0, TEXT = 0xF0F4F8, USER = 0x85C7FF,
            ASSISTANT = 0xB8ECD4, PROGRESS = 0xF2CC88, ERROR = 0xFF9C9C;

    private final GameChatRuntime runtime;
    private final Conversation.Context context;
    private EditBox input;
    private Button voiceButton, sendButton, speechButton;
    private int left, top, panelWidth, panelHeight, transcriptTop, transcriptBottom;
    private int scrollFromBottom;
    private int maximumScroll;
    private int mouseVoiceButton = -1, activationKey = -1;
    private boolean voiceKeyHeld;
    private long renderedDraftVersion = -1;

    GameChatScreen(GameChatRuntime runtime, Conversation.Context context) {
        super(t("title"));
        this.runtime = runtime;
        this.context = context;
    }

    @Override public boolean isPauseScreen() { return false; }

    void adoptVoiceHold() { voiceKeyHeld = true; }
    void releaseBoundHold() { voiceKeyHeld = false; }

    @Override protected void init() {
        panelWidth = Math.min(532, width - 16);
        panelHeight = Math.min(304, height - 16);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        transcriptTop = top + 58;
        transcriptBottom = top + panelHeight - 90;
        int x = left + 9;
        int usable = panelWidth - 18;
        int voiceRow = top + panelHeight - 54;
        int draftRow = top + panelHeight - 30;
        int third = (usable - 8) / 3;
        voiceButton = addRenderableWidget(Button.builder(t("voice.hold", GameChatClient.voiceKeyLabel()), ignored -> {})
                .bounds(x, voiceRow, third, 20).build());
        addRenderableWidget(Button.builder(t("voice.import"), ignored -> minecraft.setScreen(new WavImportScreen(this, runtime)))
                .bounds(x + third + 4, voiceRow, third, 20).build());
        speechButton = addRenderableWidget(Button.builder(speechLabel(), ignored -> {
            runtime.setSpeaking(!GameChatClientConfig.enabled());
            speechButton.setMessage(speechLabel());
        }).bounds(x + 2 * (third + 4), voiceRow, usable - 2 * (third + 4), 20).build());
        int buttonWidth = Math.min(62, (usable - 16) / 4);
        int textWidth = usable - 2 * buttonWidth - 8;
        input = new EditBox(font, x, draftRow, textWidth, 20, t("input"));
        // Do not truncate recognition or a draft; the formal host reports its actual message limit.
        input.setMaxLength(Integer.MAX_VALUE);
        input.setHint(t("input_hint"));
        input.setValue(runtime.draft());
        input.setResponder(runtime::setDraft);
        addRenderableWidget(input);
        sendButton = addRenderableWidget(Button.builder(t("send"), ignored -> send())
                .bounds(x + textWidth + 4, draftRow, buttonWidth, 20).build());
        addRenderableWidget(Button.builder(t("stop"), ignored -> { runtime.stop(minecraft); scrollFromBottom = 0; })
                .bounds(x + textWidth + buttonWidth + 8, draftRow, buttonWidth, 20).build());
        addRenderableWidget(Button.builder(JournalMediaScreen.text("open"), ignored -> JournalMediaScreen.open(this))
                .bounds(left + panelWidth - 184, top + 4, 54, 18).build());
        addRenderableWidget(Button.builder(TogetherClient.label("open"),
                ignored -> minecraft.setScreen(new TogetherScreen(this, runtime)))
                .bounds(left + panelWidth - 126, top + 4, 98, 18).build());
        addRenderableWidget(Button.builder(Component.literal("×"), ignored -> onClose())
                .bounds(left + panelWidth - 24, top + 5, 18, 18).build());
        setInitialFocus(input);
        renderedDraftVersion = runtime.draftVersion();
        runtime.opened(minecraft);
        refreshControls();
    }

    private Component speechLabel() { return t(GameChatClientConfig.enabled() ? "speech.on" : "speech.off"); }

    @Override public void tick() {
        if (!minecraft.isWindowActive()) {
            releaseBoundHold();
            mouseVoiceButton = activationKey = -1;
        }
        syncDraft();
        refreshControls();
    }

    private void syncDraft() {
        if (input == null || renderedDraftVersion == runtime.draftVersion()) return;
        String value = runtime.draft();
        if (!input.getValue().equals(value)) {
            input.setValue(value);
            input.moveCursorToEnd(false);
        }
        renderedDraftVersion = runtime.draftVersion();
    }

    private void refreshControls() {
        sendButton.active = !runtime.draft().isBlank();
        voiceButton.setMessage(runtime.nativeAvailableRoute() ? t("voice.native") :
                runtime.recording() ? t("voice.release") : t("voice.hold", GameChatClient.voiceKeyLabel()));
        speechButton.setMessage(speechLabel());
    }

    private void send() {
        if (runtime.send(minecraft, context)) {
            syncDraft();
            refreshControls();
            scrollFromBottom = 0;
            setFocused(input);
        }
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (GameChatClient.openKey(key, scan)) {
            onClose();
            return true;
        }
        if (GameChatClient.voiceKey(key, scan)) {
            if (!voiceKeyHeld) {
                voiceKeyHeld = true;
                runtime.beginVoice(minecraft, GameChatRuntime.VoiceSource.KEY);
            }
            return true;
        }
        if (getFocused() == voiceButton && (key == InputConstants.KEY_SPACE || key == InputConstants.KEY_RETURN
                || key == InputConstants.KEY_NUMPADENTER)) {
            if (activationKey < 0) activationKey = key;
            runtime.beginVoice(minecraft, GameChatRuntime.VoiceSource.BUTTON);
            return true;
        }
        if (input.isFocused() && (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER)) {
            send();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public boolean keyReleased(int key, int scan, int modifiers) {
        if (GameChatClient.voiceKey(key, scan)) {
            voiceKeyHeld = false;
            runtime.releaseVoice(minecraft, GameChatRuntime.VoiceSource.KEY);
            return true;
        }
        if (activationKey == key) {
            activationKey = -1;
            runtime.releaseVoice(minecraft, GameChatRuntime.VoiceSource.BUTTON);
            return true;
        }
        return super.keyReleased(key, scan, modifiers);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 0 && voiceButton.isMouseOver(x, y)) {
            mouseVoiceButton = button;
            setFocused(voiceButton);
            runtime.beginVoice(minecraft, GameChatRuntime.VoiceSource.BUTTON);
            return true;
        }
        // Mouse buttons can be rebound in Controls just like keys; retain normal left-click
        // control interaction, so the dedicated hold button remains usable with that binding.
        if (button != 0 && GameChatClient.voiceMouse(button)) {
            runtime.beginVoice(minecraft, GameChatRuntime.VoiceSource.KEY);
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (mouseVoiceButton == button) {
            mouseVoiceButton = -1;
            runtime.releaseVoice(minecraft, GameChatRuntime.VoiceSource.BUTTON);
            return true;
        }
        if (GameChatClient.voiceMouse(button)) {
            runtime.releaseVoice(minecraft, GameChatRuntime.VoiceSource.KEY);
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    @Override public void removed() {
        runtime.cancelVoice(true);
        mouseVoiceButton = activationKey = -1;
        voiceKeyHeld = false;
    }

    @Override public void onFilesDrop(List<Path> paths) {
        if (paths.size() == 1) runtime.importWave(minecraft, paths.getFirst());
        else runtime.selectSingleWave();
    }

    @Override public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (x >= left && x < left + panelWidth && y >= transcriptTop && y <= transcriptBottom) {
            scrollFromBottom = Math.max(0, Math.min(maximumScroll, scrollFromBottom + (int) Math.signum(scrollY) * 3));
            return true;
        }
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Drawn in render(): the world remains visible and the single-player server keeps ticking.
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int right = left + panelWidth, bottom = top + panelHeight;
        graphics.fill(left - 1, top - 1, right + 1, bottom + 1, 0xDD596673);
        graphics.fill(left, top, right, bottom, 0xEF16212B);
        graphics.fill(left, top, right, top + 24, 0xFF223747);
        int titleWidth = panelWidth - 197;
        drawOneLine(graphics, font.width(title) <= titleWidth ? title : JournalMediaScreen.text("short_chat"),
                left + 9, top + 9, titleWidth, TEXT);
        Component connection = runtime.connectionLine();
        drawOneLine(graphics, connection, left + 9, top + 27, panelWidth - 18, runtime.connected() ? ASSISTANT : PROGRESS);
        drawOneLine(graphics, runtime.gameConnectionLine(), left + 9, top + 37, panelWidth - 18,
                runtime.gameConnected() ? ASSISTANT : PROGRESS);
        Component target = context == null ? t("target.none") : t("target", context.block(), context.dimension(), context.x(), context.y(), context.z());
        drawOneLine(graphics, target, left + 9, top + 47, panelWidth - 18, MUTED);
        graphics.fill(left + 7, transcriptTop, right - 7, transcriptBottom, 0xD00B151D);
        drawTranscript(graphics);
        drawOneLine(graphics, runtime.voiceMessage(), left + 9, bottom - 82, panelWidth - 18, MUTED);
        drawOneLine(graphics, runtime.speechMessage(), left + 9, bottom - 70, panelWidth - 18, MUTED);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void drawTranscript(GuiGraphics graphics) {
        List<Line> lines = new ArrayList<>();
        if (runtime.history().isEmpty()) addLines(lines, t("empty"), MUTED);
        for (Conversation.View turn : runtime.history()) {
            addLines(lines, t("you", turn.text()), USER);
            // The World panel retains formal cursors and tool progress; in-game chat shows only conversation.
            if (!turn.state().terminal() && turn.reply().isBlank()) addLines(lines, t("waiting_reply"), MUTED);
            else if (turn.state() == Conversation.State.STOPPED) addLines(lines, t("state.stopped"), MUTED);
            else if (turn.state() == Conversation.State.HANDED_OFF) addLines(lines, t("state.handed_off"), MUTED);
            if (!turn.reply().isBlank()) addLines(lines, t("assistant", turn.reply()), ASSISTANT);
            if (turn.error() != null && !turn.error().isBlank()) addLines(lines, t("request_error", turn.error()), ERROR);
            if (turn.transportNote() != null && !turn.transportNote().isBlank())
                addLines(lines, t("network_note", turn.transportNote()), ERROR);
            lines.add(new Line(Component.empty().getVisualOrderText(), MUTED));
        }
        int step = font.lineHeight + 2;
        int visible = Math.max(1, (transcriptBottom - transcriptTop - 8) / step);
        maximumScroll = Math.max(0, lines.size() - visible);
        scrollFromBottom = Math.min(scrollFromBottom, maximumScroll);
        int first = Math.max(0, lines.size() - visible - scrollFromBottom);
        graphics.enableScissor(left + 8, transcriptTop + 2, left + panelWidth - 8, transcriptBottom - 2);
        int y = transcriptTop + 4;
        for (int i = first; i < lines.size() && i < first + visible; ++i) {
            graphics.drawString(font, lines.get(i).text(), left + 11, y, lines.get(i).color());
            y += step;
        }
        graphics.disableScissor();
    }

    private void addLines(List<Line> into, Component text, int color) {
        for (FormattedCharSequence line : font.split(text, panelWidth - 24)) into.add(new Line(line, color));
    }

    private void drawOneLine(GuiGraphics graphics, Component component, int x, int y, int maxWidth, int color) {
        String full = component.getString();
        String fitted = font.width(full) <= maxWidth ? full : font.plainSubstrByWidth(full, maxWidth - font.width("…")) + "…";
        graphics.drawString(font, fitted, x, y, color);
    }
}
