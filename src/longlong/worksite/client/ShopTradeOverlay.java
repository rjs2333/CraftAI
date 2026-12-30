package longlong.worksite.client;

import longlong.worksite.ShopTradeWindow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** A non-interactive two-line receipt outside the vanilla 1.21.1 merchant panel. */
@EventBusSubscriber(modid = "longlong_worksite_observer", value = Dist.CLIENT)
public final class ShopTradeOverlay {
    private static final int MERCHANT_WIDTH = 276, MERCHANT_HEIGHT = 166;

    private ShopTradeOverlay() {}

    @SubscribeEvent
    public static void render(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof MerchantScreen screen)) return;
        var mc = Minecraft.getInstance();
        if (mc.screen != screen || mc.player == null || !mc.hasSingleplayerServer()) return;
        var lines = ShopTradeWindow.read(mc.getSingleplayerServer(), mc.player, screen.getMenu());
        if (lines == null) return;

        var font = mc.font;
        int top = (screen.height - MERCHANT_HEIGHT) / 2;
        int height = 2 * font.lineHeight + 12;
        if (top < height + 4) return;
        // Prefer the bottom gap, away from recipe/advancement toasts. At high GUI scales
        // leave the hotbar clear by switching to the top gap instead.
        int y = top >= height + 30 ? top + MERCHANT_HEIGHT + 5 : top - height - 4;
        int content = Math.max(font.width(lines.price()) + font.width(lines.action()),
                font.width(lines.goods()) + font.width(lines.remaining()));
        int width = Math.min(screen.width - 10, Math.max(MERCHANT_WIDTH, content + 32));
        int x = (screen.width - width) / 2;
        int accent = lines.enough() ? 0xFF83F3B5 : 0xFFFFD38A;
        var g = event.getGuiGraphics();
        g.fill(x, y, x + width, y + height, 0xFA13232D);
        g.renderOutline(x, y, width, height, 0xFF4C6471);
        g.fill(x, y, x + 2, y + height, accent);
        row(g, font, x + 9, x + width - 8, y + 5, lines.price(), 0xFFFFFFFF, lines.action(), accent);
        row(g, font, x + 9, x + width - 8, y + font.lineHeight + 8, lines.goods(), 0xFFD3E4EB,
                lines.remaining(), 0xFFB4CBD5);
    }

    private static void row(GuiGraphics g, Font font, int left, int right, int y,
                            Component text, int color, Component note, int noteColor) {
        int noteX = right - font.width(note);
        int space = noteX - left - 8;
        if (space < 12) return;
        if (font.width(text) <= space) g.drawString(font, text, left, y, color, false);
        else g.drawString(font, font.plainSubstrByWidth(text.getString(), space - font.width("…")) + "…",
                left, y, color, false);
        g.drawString(font, note, noteX, y, noteColor, false);
    }
}
