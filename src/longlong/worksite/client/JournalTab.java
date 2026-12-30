package longlong.worksite.client;

import longlong.worksite.JournalLabels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/** A small drawn cog, independent of installed Unicode fonts. */
final class JournalTab extends JournalFrame.Key {
    private final boolean settings;

    JournalTab(int x, int y, boolean settings, Runnable run) {
        super(x, y, 18, 18, JournalLabels.name(settings ? "@settings" : "@help"), false, run);
        this.settings = settings;
        setTooltip(Tooltip.create(getMessage()));
    }

    @Override protected void renderWidget(GuiGraphics g, int mx, int my, float time) {
        int x = getX(), y = getY();
        int bg = isHoveredOrFocused() ? 0xFF437080 : 0xFF254858;
        int fg = isHoveredOrFocused() ? JournalFrame.GOLD : 0xFFE6F2EC;
        g.fill(x,y,x+18,y+18,bg);
        if (!settings) {
            JournalFrame.center(g, Minecraft.getInstance().font, Component.literal("?"), x,y,18,18,fg);
            return;
        }
        g.fill(x+4,y+5,x+14,y+13,fg);
        g.fill(x+5,y+4,x+13,y+14,fg);
        g.fill(x+7,y+2,x+11,y+16,fg);
        g.fill(x+2,y+7,x+16,y+11,fg);
        for (int i=4; i<=12; i+=8) for (int j=4; j<=12; j+=8) g.fill(x+i,y+j,x+i+2,y+j+2,fg);
        g.fill(x+7,y+7,x+11,y+11,bg);
    }
}
