package longlong.worksite.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import static longlong.worksite.client.GameChatRuntime.t;

/** The existing voice prototype also accepts a WAV. This path uses the same recognition,
 * the same editable draft and the same explicit Send button as live microphone input. */
final class WavImportScreen extends Screen {
    private final GameChatScreen parent;
    private final GameChatRuntime runtime;
    private EditBox path;
    private int left, top, panelWidth;
    private Component note = t("import.hint");

    WavImportScreen(GameChatScreen parent, GameChatRuntime runtime) {
        super(t("import.title"));
        this.parent = parent;
        this.runtime = runtime;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        panelWidth = Math.min(width - 16, 494);
        left = (width - panelWidth) / 2;
        top = (height - 110) / 2;
        path = addRenderableWidget(new EditBox(font, left + 10, top + 44, panelWidth - 20, 20, t("import.path")));
        path.setMaxLength(32767);
        path.setHint(t("import.path"));
        addRenderableWidget(Button.builder(t("import.recognize"), ignored -> submit())
                .bounds(left + 10, top + 78, (panelWidth - 24) / 2, 20).build());
        addRenderableWidget(Button.builder(t("import.cancel"), ignored -> onClose())
                .bounds(left + 14 + (panelWidth - 24) / 2, top + 78, (panelWidth - 24) / 2, 20).build());
        setInitialFocus(path);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }

    private void submit() {
        String text = path.getValue().trim();
        if (text.length() >= 2 && text.startsWith("\"") && text.endsWith("\""))
            text = text.substring(1, text.length() - 1);
        if (text.isBlank()) {
            note = t("import.empty");
            return;
        }
        try { recognize(Path.of(text)); }
        catch (InvalidPathException failure) { note = t("voice.error", GameChatRuntime.describe(failure)); }
    }

    private void recognize(Path file) {
        minecraft.setScreen(parent);
        runtime.importWave(minecraft, file);
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            submit();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public void onFilesDrop(List<Path> paths) {
        if (paths.size() == 1) recognize(paths.getFirst());
        else note = t("voice.single_file");
    }

    @Override public void renderBackground(GuiGraphics graphics, int x, int y, float tick) {}

    @Override public void render(GuiGraphics graphics, int x, int y, float tick) {
        graphics.fill(left - 1, top - 1, left + panelWidth + 1, top + 111, 0xDD596673);
        graphics.fill(left, top, left + panelWidth, top + 110, 0xEF16212B);
        graphics.drawString(font, title, left + 10, top + 9, 0xFFF4F8);
        int noteY = top + 22;
        for (var line : font.split(note, panelWidth - 20)) {
            if (noteY > top + 34) break;
            graphics.drawString(font, line, left + 10, noteY, 0xB7C5D0);
            noteY += font.lineHeight;
        }
        super.render(graphics, x, y, tick);
    }
}
