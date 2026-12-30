package longlong.worksite.client;

import java.util.List;
import longlong.worksite.Playbook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** Tonight's activities. The same controls are used from the desk and from this book. */
public final class PlaybookScreen extends Screen {
    private record Step(String label, String command) {}

    private enum Page {
        SHOP(Items.EMERALD, "shop open minecraft:iron_ingot 2", "shop open minecraft:stick 3", "shop hand 3",
                "shop status", "shop invite"),
        WISH(Items.PAPER, "wish offer", "wish", "wish list"),
        RELAY(Items.OAK_STAIRS, "relay start blind ", "relay start fusion", "relay start client gate", "relay record"),
        SKILL(Items.WRITABLE_BOOK, "skill teach fuel service", "skill list", "skill review 1"),
        HUNT(Items.COMPASS, "journey remember ", "journey list", "journey hunt"),
        TRIP(Items.OAK_BOAT, "journey plan high", "journey", "journey journal"),
        FACTORY(Items.FURNACE, "factory sprint", "factory stock", "factory status");

        final Item item;
        final String key;
        final List<Step> steps;
        Page(Item item, String... commands) {
            this.item = item;
            this.key = name().toLowerCase(java.util.Locale.ROOT);
            var entries = new java.util.ArrayList<Step>();
            for (String command : commands) entries.add(new Step(key + ".step" + entries.size(), command));
            this.steps = List.copyOf(entries);
        }
    }

    private final Playbook book;
    private Page page;
    private int left, top, split, right, bottom;
    private final Choice[] actions = new Choice[5];
    private List<Step> steps;

    public static void open(Playbook book) {
        Minecraft mc = Minecraft.getInstance();
        JournalController.display(mc, () -> {
            if (mc.getSingleplayerServer() == book.server() && mc.player != null
                    && mc.player.getUUID().equals(book.owner()) && !book.server().isPublished()
                    && (JournalController.presenting() || mc.screen == null || mc.screen instanceof ChatScreen))
                mc.setScreen(new PlaybookScreen(book));
        });
    }

    private PlaybookScreen(Playbook book) {
        super(text("title"));
        this.book = book;
        page = book.ongoing().isEmpty() ? (book.firstSale() ? Page.WISH : Page.SHOP)
                : Page.valueOf(book.ongoing().getFirst().toUpperCase(java.util.Locale.ROOT));
    }

    private static Component text(String name) {
        return Component.translatable("ourscraft.book." + name);
    }

    @Override protected void init() {
        int w = Math.min(430, width - 12), h = Math.min(248, height - 12);
        left = (width - w) / 2;
        top = (height - h) / 2;
        right = left + w;
        bottom = top + h;
        split = left + Math.max(101, w * 29 / 100);
        int step = (h - 35) / Page.values().length;
        for (Page tab : Page.values()) {
            addRenderableWidget(new Choice(left + 5, top + 30 + tab.ordinal() * step, split - left - 10, step - 2,
                    text(tab.key), tab, () -> select(tab)));
        }
        addRenderableWidget(new Choice(right - 21, top + 4, 17, 17, Component.literal("×"), null, this::onClose));
        addRenderableWidget(new JournalTab(split-43,top+4,true,
                () -> JournalController.visit(this,"@settings")));
        addRenderableWidget(new JournalTab(split-22,top+4,false,
                () -> JournalController.visit(this,"@help/"+JournalController.topic(page.key))));
        addRenderableWidget(new Choice(right-199, top+4, 54, 17, Component.translatable("ourscraft.star.short"), null,
                () -> JournalController.visit(this, "@stars")));
        addRenderableWidget(new Choice(right-142, top+4, 39, 17, JournalFrame.ui("more"), null,
                () -> JournalController.visit(this, "@more/"+page.key)));
        var desk = addRenderableWidget(new Choice(right - 99, top + 4, 74, 17,
                Component.translatable("ourscraft.desk.enter"), null, () -> JournalController.visit(this, "@desk")));
        desk.primary = true;
        for (int i = 0; i < actions.length; i++) {
            int index = i;
            actions[i] = addRenderableWidget(new Choice(0, 0, 1, 21, Component.empty(), null, () -> choose(index)));
        }
        select(page);
        setInitialFocus(actions[0]);
    }

    private void select(Page tab) {
        page = tab;
        steps = availableSteps();
        int body = right - split - 22;
        int primary = primaryCount();
        for (int i = 0; i < actions.length; i++) {
            var button = actions[i];
            button.visible = i < steps.size();
            if (!button.visible) continue;
            boolean firstRow = i < primary;
            button.primary = firstRow;
            int count = firstRow ? primary : steps.size() - primary;
            int column = firstRow ? i : i - primary;
            int start = column * (body + 4) / count;
            int end = (column + 1) * (body + 4) / count;
            button.setX(split + 11 + start);
            button.setY(bottom - (firstRow ? 69 : 44));
            button.setWidth(end - start - 4);
            button.setMessage(text(steps.get(i).label()));
            button.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                    longlong.worksite.JournalLabels.name(steps.get(i).command().strip())));
        }
    }

    private int primaryCount() { return Math.max(1, steps.size() - 2); }

    private List<Step> availableSteps() {
        var normal = page.steps;
        if (page == Page.WISH) {
            if (book.ongoing().contains("wish")) {
                var resume = new Step("wish.step1", book.wishCommand());
                return book.newWish() ? List.of(resume, normal.get(0), normal.get(2)) : List.of(resume, normal.get(2));
            }
            if (!book.newWish()) return List.of(normal.get(2), normal.get(1));
        }
        if (!book.ongoing().contains(page.key)) return normal;
        return switch (page) {
            case SHOP -> List.of(new Step("visit", "shop visit"), normal.get(3), new Step("cancel", "shop cancel"));
            case RELAY -> List.of(new Step("relay.turn", "relay status"), new Step("relay.preview", "relay preview"),
                    new Step("cancel", "relay cancel"));
            case FACTORY -> List.of(normal.get(2), new Step("cancel", "factory cancel"));
            case TRIP, HUNT -> List.of(new Step("trip.step1", "journey"), new Step("cancel", "journey cancel"));
            default -> normal;
        };
    }

    private void choose(int step) {
        if (minecraft.getSingleplayerServer() != book.server() || book.server().isPublished()
                || minecraft.player == null || !minecraft.player.getUUID().equals(book.owner())) {
            onClose();
            return;
        }
        JournalController.visit(this, steps.get(step).command().strip());
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float time) {}

    @Override public void render(GuiGraphics g, int mx, int my, float time) {
        g.fill(0, 0, width, height, 0x65080F1F);
        g.fill(left - 2, top - 2, right + 2, bottom + 2, 0xFF101D29);
        g.fill(left, top, split, bottom, 0xFF1C3342);
        g.fill(split, top, right, bottom, 0xFFFFF1CF);
        g.drawString(font, "ourscraft", left + 7, top + 9, 0xFFFFD584, false);
        landscape(g);
        int x = split + 11, available = right - x - 9;
        if (font.width(title) <= right-x-202) g.drawString(font, title, x, top + 9, 0xFFFFE8B4, false);
        else if (font.width(text(page.key)) <= right-x-202) g.drawString(font, text(page.key), x, top + 9, 0xFFFFE8B4, false);
        boolean active = book.ongoing().contains(page.key);
        boolean archived = page == Page.WISH && !book.newWish() && !active;
        boolean timber = page == Page.RELAY && !active && minecraft.player != null && !minecraft.player.isCreative();
        String story = active ? page.key + ".resume" : archived ? "archive"
                : timber ? "timber.story"
                : page == Page.WISH && book.firstSale() ? "frame"
                : page == Page.HUNT && book.memory() ? "return" : page.key + ".story";
        var storyLines = font.split(text(story), available);
        String tip = archived ? "archive.tip" : timber ? "timber.tip"
                : active && page != Page.WISH ? "resume.tip" : page.key + ".tip";
        var tipLines = font.split(text(tip), available);
        int lines = storyLines.size() + tipLines.size();
        int offset = bottom - top - 174 < lines * 10 ? 6 : 0;
        g.drawString(font, text(timber ? "timber.name" : page.key + ".name"), x, top + 63 - offset / 2, 0xFF246250, false);
        int leading = Math.max(font.lineHeight, Math.min(13, (bottom - top - 174 + offset) / lines));
        int y = top + 78 - offset;
        for (var line : storyLines) {
            g.drawString(font, line, x, y, 0xFF342819, false);
            y += leading;
        }
        y += 3;
        for (var line : tipLines) {
            g.drawString(font, line, x, y, 0xFF65533B, false);
            y += leading;
        }
        var kit = text(timber ? "timber.kit" : page.key + ".kit");
        Component note = book.notes().getOrDefault("all", book.notes().getOrDefault(page.key, kit));
        g.fill(x, bottom - 91, right - 11, bottom - 74, 0xFFF6E0AE);
        g.fill(x, bottom - 91, x + 2, bottom - 74, 0xFFC07A3A);
        boolean clipped = font.width(note) > available - 12;
        String summary = clipped ? font.plainSubstrByWidth(note.getString(), available - 12 - font.width("…")) + "…"
                : note.getString();
        g.drawString(font, summary, x + 6, bottom - 87, 0xFF6B4226, false);
        g.drawString(font, text("enter"), x, bottom - 15, 0xFF6C5539, false);
        super.render(g, mx, my, time);
        if (clipped && mx >= x && mx < right - 11 && my >= bottom - 91 && my < bottom - 74)
            g.renderTooltip(font, note, mx, my);
    }

    // A small sunset over the workshop. Integer coordinates keep the ridges crisp at every GUI scale.
    private void landscape(GuiGraphics g) {
        g.fillGradient(split, top, right, top + 53, 0xFF29435A, 0xFFED996C);
        int sun = right - 62;
        g.fill(sun, top + 18, sun + 16, top + 34, 0xFFFFDB86);
        for (int x = split; x < right; x += 4) {
            int d = (x - split) / 4;
            int high = 29 + Math.abs(d % 21 - 10);
            g.fill(x, top + high, Math.min(x + 4, right), top + 53, 0xFF546078);
            int low = Math.min(49, 37 + Math.abs((d + 3) % 29 - 14));
            g.fill(x, top + low, Math.min(x + 4, right), top + 54, 0xFF254254);
        }
        for (int pine : new int[]{split + 13, split + 24, right - 13, right - 27}) {
            for (int j = 0; j < 4; j++)
                g.fill(pine-2*j-1, top+29+4*j, pine+2*j+1, top+34+4*j, 0xFF192F39);
            g.fill(pine-1, top+43, pine+1, top+53, 0xFF192F39);
        }
        int home = (split + right) / 2;
        g.fill(home - 12, top + 36, home + 12, top + 52, 0xFF754538);
        g.fill(home + 5, top + 23, home + 9, top + 37, 0xFF442E31);
        for (int j = 0; j < 6; j++)
            g.fill(home - 2 - 3*j, top + 26 + 2*j, home + 2 + 3*j, top + 28 + 2*j, 0xFF432F36);
        for (int dx : new int[]{-8, 4}) g.fill(home+dx, top+40, home+dx+4, top+45, 0xFFFFDC79);
        g.fill(home - 2, top + 41, home + 2, top + 51, 0xFF412D31);
        g.fill(split, top + 50, right, top + 54, 0xFF192F39);
    }

    private final class Choice extends AbstractButton {
        private final Page tab;
        private final Runnable action;
        private boolean primary;
        Choice(int x, int y, int w, int h, Component label, Page tab, Runnable action) {
            super(x, y, w, h, label);
            this.tab = tab;
            this.action = action;
        }
        @Override public void onPress() { action.run(); }
        @Override protected void updateWidgetNarration(NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }
        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float time) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean lit = isHoveredOrFocused();
            if (tab != null) {
                if (tab == page || lit) {
                    g.fill(x, y, x+w, y+h, tab == page ? 0xFF365864 : 0xFF294654);
                    g.fill(x, y, x+2, y+h, tab == page ? 0xFFFFD584 : 0xFF82BCB4);
                }
                g.renderItem(tab.item.getDefaultInstance(), x + 6, y + (h - 16) / 2);
                g.drawString(font, getMessage(), x + 26, y + (h - 8) / 2,
                        tab == page ? 0xFFFFDE96 : 0xFFE3F0EF, false);
            } else {
                int fill = primary ? (lit ? 0xFF277B69 : 0xFF1E6458) : (lit ? 0xFFFFCE80 : 0xFFE8C88F);
                g.fill(x, y, x + w, y + h, primary ? 0xFF11423E : 0xFFAB8554);
                g.fill(x, y, x + w, y + h - 2, fill);
                JournalFrame.center(g,font,getMessage(),x,y,w,h,primary?0xFFFFFFFF:0xFF362719);
            }
        }
    }
}
