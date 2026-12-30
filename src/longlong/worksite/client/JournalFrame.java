package longlong.worksite.client;

import longlong.worksite.JournalAction;
import longlong.worksite.JournalLabels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Shared paper, controls and keyboard focus for the action pages. */
abstract class JournalFrame extends Screen {
    static final int PAPER = 0xFFFFF1D3, INK = 0xFF372C21, GREEN = 0xFF125C56, MUTED = 0xFF6B533B;
    static final int NAVY = 0xFF172F42, GOLD = 0xFFFFDB8A, RED = 0xFF963E26;
    final Screen parent;
    final JournalController.Session session;
    int x, y, right, bottom, panel;
    private final Item symbol;

    JournalFrame(Screen parent, Component name, Item symbol) {
        super(name);
        this.parent = parent;
        this.symbol = symbol;
        this.session = JournalController.Session.capture(Minecraft.getInstance());
    }

    static Component ui(String key, Object... args) {
        return Component.translatableEscape("craftai.journal.ui." + key, args);
    }

    static Component hint(String route) {
        if (route.startsWith("@")) return JournalLabels.name(route);
        return switch (JournalAction.aim(route)) {
            case ENTITY -> ui("point_person");
            case BLOCK -> ui("point_block");
            case NONE -> ui(JournalAction.immediate(route) ? "direct" : "review");
        };
    }

    void layout(int desiredWidth, int desiredHeight) {
        panel = Math.min(desiredWidth, width - 12);
        int h = Math.min(desiredHeight, height - 12);
        x = (width - panel) / 2;
        y = (height - h) / 2;
        right = x + panel;
        bottom = y + h;
    }

    Key key(int left, int top, int width, int height, Component name, boolean primary, Runnable run) {
        return addRenderableWidget(new Key(left, top, width, height, name, primary, run));
    }

    void closeKey() {
        var close = key(right - 27, y + 5, 21, 18, Component.literal("×"), false, this::onClose);
        close.setTooltip(Tooltip.create(ui("back")));
    }

    void help(String topic) {
        addRenderableWidget(new JournalTab(right - 50, y + 5, false, () -> JournalGuide.open(this, topic)));
    }

    @Override public void tick() {
        if (session == null || !session.current(minecraft)) minecraft.setScreen(null);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float time) {}
    @Override public void onClose() {
        minecraft.setScreen(session != null && session.current(minecraft) ? parent : null);
    }

    void paper(GuiGraphics g) {
        g.fill(0, 0, width, height, 0x75081120);
        g.fill(x - 2, y - 2, right + 2, bottom + 2, 0xFF091725);
        g.fill(x, y, right, bottom, PAPER);
        g.fill(x, y, right, y + 28, NAVY);
        g.fill(x, y + 27, right, y + 28, 0xFFB9894E);
        g.renderItem(symbol.getDefaultInstance(), x + 8, y + 6);
        fit(g, getTitle(), x + 31, y + 10, panel - 88, GOLD);
    }

    void fit(GuiGraphics g, Component label, int l, int t, int w, int color) {
        g.drawString(font, fitted(font, label, w), l, t, color, false);
    }

    static String fitted(Font font, Component text, int width) {
        var label = text.getString();
        return font.width(label) <= width ? label : font.plainSubstrByWidth(label, Math.max(0, width - font.width("…"))) + "…";
    }

    static void center(GuiGraphics g, Font font, Component text, int left, int top, int width, int height, int color) {
        var label = fitted(font, text, width - 6);
        g.drawString(font, label, left + (width - font.width(label)) / 2, top + (height - font.lineHeight) / 2, color, false);
    }

    static class Key extends AbstractButton {
        final Runnable run;
        boolean primary, warn;
        ItemStack icon = ItemStack.EMPTY;

        Key(int left, int top, int w, int h, Component label, boolean primary, Runnable run) {
            super(left, top, w, h, label);
            this.primary = primary;
            this.run = run;
        }

        @Override public void onPress() { if (active && visible) run.run(); }
        @Override protected void updateWidgetNarration(NarrationElementOutput out) { defaultButtonNarrationText(out); }
        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float time) {
            var font = Minecraft.getInstance().font;
            int l = getX(), t = getY(), w = getWidth(), h = getHeight();
            boolean hot = active && isHoveredOrFocused();
            int fill = !active ? 0xFFE2D6BF : warn ? (hot ? 0xFFB14C36 : RED)
                    : primary ? (hot ? 0xFF247B68 : GREEN) : (hot ? 0xFFFFDA92 : 0xFFF2CF92);
            g.fill(l, t, l+w, t+h, !active ? 0xFFD0C1A6 : warn ? 0xFF673420 : primary ? 0xFF0F423E : 0xFFB6874B);
            g.fill(l, t, l+w, t+h-2, fill);
            if (isFocused()) g.renderOutline(l-1,t-1,w+2,h+2,0xFF3C8B8A);
            if (!icon.isEmpty()) {
                g.renderItem(icon, l+4, t+(h-16)/2);
                l += 20;
                w -= 20;
            }
            int fg = !active ? 0xFF7A6B54 : primary || warn ? 0xFFFFFFFF : INK;
            center(g, font, getMessage(), l, t, w, h-1, fg);
        }
    }
}
