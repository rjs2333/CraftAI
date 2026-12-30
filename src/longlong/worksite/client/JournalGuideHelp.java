package longlong.worksite.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** Offline help. Never opens a command, reads a world object or asks the player for a grant. */
final class JournalGuideHelp extends Screen {
    private static final int GOLD = 0xFFFFDA87, INK = 0xFF312B25, PAPER = 0xFFFFF1D3;
    private static final ResourceLocation CREST = ResourceLocation.fromNamespaceAndPath(
            "longlong_worksite_observer", "textures/guide/crest.png");
    private static final int TEAL = 0xFF155C55, RULE = 0xFFD3B884;
    private static final ResourceLocation WOOD = ResourceLocation.withDefaultNamespace("block/oak_planks");
    private static final ResourceLocation STONE = ResourceLocation.withDefaultNamespace("block/cobblestone");
    private static final ResourceLocation LIGHT = ResourceLocation.withDefaultNamespace("block/sea_lantern");
    private static final ResourceLocation WOOL = ResourceLocation.withDefaultNamespace("block/white_wool");
    private static final Component[] SALE_LABELS = {caption("stock"), caption("trade"), caption("keep"), caption("sample")};
    private static final String[] SALE_AMOUNTS = {"27", "24", "3", "1"};
    private static final Item[] HOME = {Items.RED_BED, Items.OAK_DOOR, Items.GLASS, Items.LANTERN};
    private static final Item[] KILN = {Items.COBBLESTONE, Items.FURNACE, Items.STONE};
    private static final Item[] LINE = {Items.COBBLESTONE, Items.FURNACE, Items.STONE, Items.FURNACE,
            Items.SMOOTH_STONE, Items.CHEST};
    private static final Component FRONT = caption("front"), TOP = caption("top");
    private final Screen parent;
    private final String topic;
    private record Page(String section, List<FormattedCharSequence> lines) {}
    private final List<Page> pages = new ArrayList<>();
    private int left, top, w, h, page;

    JournalGuideHelp(Screen parent, String topic) {
        super(article(topic, "title"));
        this.parent = parent;
        this.topic = topic;
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("craftai.journal.guide." + key, args);
    }

    private static Component article(String topic, String field) {
        String prefix = JournalGuide.STAR_TOPICS.contains(topic) ? "ourscraft.star.guide." : "craftai.journal.guide.";
        return Component.translatable(prefix + topic + "." + field);
    }

    // Keep each example on a fresh page. A wider font can still flow onto another page.
    private void paginate() {
        pages.clear();
        int perPage = Math.max(1, (h - 82) / 13);
        var sections = switch (topic) {
            case "stars" -> List.of("body", "dream", "trail", "ink");
            case "lab" -> List.of("body", "observe", "pair", "notes", "line");
            default -> List.of("body");
        };
        for (String section : sections) {
            var lines = font.split(article(topic, section), w - 36);
            for (int first = 0; first < lines.size(); first += perPage) {
                var chunk = lines.subList(first, Math.min(first + perPage, lines.size()));
                pages.add(new Page(section, chunk));
            }
        }
        page = Math.min(page, pages.size() - 1);
    }

    @Override protected void init() {
        w = Math.min(width - 12, 418);
        h = Math.min(height - 12, 260);
        left = (width - w) / 2;
        top = (height - h) / 2;
        int bottom = top + h - 29;
        if ("contents".equals(topic)) {
            int column = (w - 20) / 2;
            int rows = JournalGuide.SECTIONS.stream().mapToInt(group -> (group.size() + 1) / 2).sum();
            int step = (h - 69) / rows;
            int y = top + 35;
            for (var group : JournalGuide.SECTIONS) {
                for (int i = 0; i < group.size(); i++) {
                    String key = group.get(i);
                    boolean start = "start".equals(key);
                    boolean single = i % 2 == 0 && i == group.size() - 1;
                    Tab tab = addRenderableWidget(new Tab(left + 10 + (i % 2) * column, y,
                            (single ? 2 : 1) * column - 3, step - 2, article(key, "title"), start, () -> visit(key)));
                    if (start) setInitialFocus(tab);
                    if (single || i % 2 == 1) y += step;
                }
            }
        } else {
            paginate();
            if (pages.size() > 1) {
                button(left + 10, bottom, 54, 20, "prev", false, () -> turn(-1)).active = page > 0;
                button(left + 68, bottom, 54, 20, "next", false, () -> turn(1)).active = page + 1 < pages.size();
            }
            button(left + w - 166, bottom, 75, 20, "contents.title", false, () -> visit("contents"));
        }
        button(left + w - 86, bottom, 76, 20, "back", true, this::onClose);
    }

    private void visit(String key) {
        minecraft.setScreen(new JournalGuideHelp(parent, key));
    }

    private void turn(int delta) {
        page += delta;
        rebuildWidgets();
    }

    private Tab button(int x, int y, int width, int height, String label, boolean primary, Runnable click) {
        return addRenderableWidget(new Tab(x, y, width, height, text(label), primary, click));
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float partialTick) {}

    @Override public void render(GuiGraphics g, int mx, int my, float partialTick) {
        int right = left + w, bottom = top + h;
        g.fill(0, 0, width, height, 0x99061122);
        g.fill(left, top, right, bottom, 0xFF122C46);
        g.fill(left + 4, top + 30, right - 4, bottom - 34, PAPER);
        g.fill(left, top, left + 16, top + 2, GOLD);
        g.fill(left, top, left + 2, top + 16, GOLD);
        g.fill(right - 16, bottom - 2, right, bottom, GOLD);
        g.fill(right - 2, bottom - 16, right, bottom, GOLD);
        g.fill(right - 23, top, right - 12, top + 33, 0xFFB8373E);
        g.fill(right - 21, top, right - 20, top + 32, 0xFFEF7066);
        g.blit(CREST, left + 7, top + 3, 0, 0, 24, 24, 24, 24);
        g.drawString(font, title, left + 36, top + 11, GOLD, false);
        Component note = pages.size() > 1 ? text("counter", page + 1, pages.size()) : text("quick");
        g.drawString(font, note, right - 32 - font.width(note), top + 11, 0xFFBEE2DC, false);
        if (!pages.isEmpty()) {
            var current = pages.get(page);
            var lines = current.lines();
            for (int i = 0; i < lines.size(); i++)
                g.drawString(font, lines.get(i), left + 18, top + 42 + i * 13, INK, false);
            if (pages.size() == 1 || JournalGuide.STAR_TOPICS.contains(topic))
                illustrate(g, current.section(), top + 42 + lines.size() * 13 + 4, bottom - 43);
        }
        super.render(g, mx, my, partialTick);
    }

    // Diagrams use only the strip of paper left after the text.
    private void illustrate(GuiGraphics g, String section, int y, int end) {
        int room = end - y, cx = left + w / 2;
        if (w < 276) return;
        int mid = y + room / 2;
        switch (topic) {
            case "stars" -> {
                if (section.equals("body") && room >= 46) batch(g, cx, mid, false);
                if (section.equals("dream") && room >= 22) strip(g, cx, mid, HOME, false);
            }
            case "lab" -> {
                if (section.equals("body") && room >= 22) strip(g, cx, mid, KILN, true);
                if (section.equals("line") && room >= 22) strip(g, cx, mid, LINE, true);
            }
            case "start", "village", "story" -> {
                if (room >= 28) path(g, cx, mid, room);
            }
            case "shop" -> {
                if (room >= 46) sale(g, cx, mid);
            }
            case "build" -> porch(g, cx, mid, room);
            case "orders", "pantry" -> {
                if (room >= 46) batch(g, cx, mid, topic.equals("orders"));
            }
        }
    }

    private static void strip(GuiGraphics g, int cx, int mid, Item[] items, boolean arrows) {
        int x = cx - (items.length - 1) * 21;
        for (int i = 0; i < items.length; i++, x += 42) {
            g.fill(x - 10, mid - 10, x + 10, mid + 10, RULE);
            g.fill(x - 9, mid - 9, x + 9, mid + 9, 0xFFFFF8E9);
            g.renderItem(items[i].getDefaultInstance(), x - 8, mid - 8);
            if (arrows && i + 1 < items.length) {
                g.fill(x + 14, mid - 1, x + 27, mid + 1, TEAL);
                for (int j = 0; j < 4; j++)
                    g.fill(x + 24 + j, mid - 4 + j, x + 25 + j, mid + 4 - j, TEAL);
            }
        }
    }

    private void path(GuiGraphics g, int cx, int mid, int room) {
        int pitch = Math.min(46, (w - 44) / 7);
        // In the short strip under a longer translation, number the tiles themselves.
        boolean compact = room < 46;
        int surface = mid + (compact ? 1 : 0);
        for (int i = 0; i < 7; i++) {
            int center = cx + (i - 3) * pitch;
            int x = center - pitch / 2, right = x + pitch - 1;
            boolean lit = i % 3 == 0;
            g.fill(x, surface, right, surface + (compact ? 13 : 10), lit ? 0xFFA37135 : 0xFF786754);
            g.fill(x, surface + 1, right, surface + (compact ? 11 : 7), lit ? 0xFFE6AF4F : 0xFFBAA382);
            g.fill(x + 2, surface + 2, right - 2, surface + (compact ? 11 : 4), lit ? GOLD : 0xFFDCC9A6);
            if (lit) {
                int flame = surface - (compact ? 12 : 19);
                g.fill(center - 8, flame - 3, center + 8, flame + 8, 0x55FFCE60);
                g.fill(center - 2, flame + 5, center + 2, surface + 1, 0xFF784022);
                g.fill(center, flame + 5, center + 1, surface, 0xFFBD7633);
                g.fill(center - 4, flame, center + 4, flame + 6, 0xFFCE5B20);
                g.fill(center - 2, flame - 2, center + 2, flame + 5, 0xFFFFA323);
                g.fill(center - 1, flame + 1, center + 2, flame + 4, 0xFFFFFFDE);
            }
            String number = Integer.toString(i + 1);
            g.drawString(font, number, center - font.width(number) / 2, surface + (compact ? 3 : 13),
                    lit ? TEAL : INK, false);
        }
    }

    private static Component caption(String key) {
        return Component.translatable("craftai.journal.pocket05." + key);
    }

    private void sale(GuiGraphics g, int cx, int mid) {
        int step = Math.min(90, (w - 36) / 4);
        for (int i = 0; i < SALE_LABELS.length; i++)
            if (font.width(SALE_LABELS[i]) + (i == 1 ? 18 : 0) > step - 6) return;
        // Only the three chest quantities enter the equation. The sample stays in the bag.
        int start = cx - 2 * step;
        for (int i = 0; i < SALE_LABELS.length; i++) {
            int x = start + i * step, center = x + step / 2;
            if (i == 3) g.fill(x, mid - 20, x + 1, mid + 21, RULE);
            if (i == 1) g.fill(x - 5, mid - 10, x + 5, mid - 8, INK);
            if (i == 2) {
                g.fill(x - 5, mid - 12, x + 5, mid - 10, INK);
                g.fill(x - 5, mid - 8, x + 5, mid - 6, INK);
            }
            int number = center - (font.width(SALE_AMOUNTS[i]) + 19) / 2;
            g.renderItem(Items.PAPER.getDefaultInstance(), number, mid - 17);
            g.drawString(font, SALE_AMOUNTS[i], number + 19, mid - 13, INK, false);
            int width = font.width(SALE_LABELS[i]);
            int label = center - (width + (i == 1 ? 18 : 0)) / 2;
            g.drawString(font, SALE_LABELS[i], label, mid + 6, i == 3 ? 0xFF90373A : TEAL, false);
            if (i == 1) g.renderItem(Items.EMERALD.getDefaultInstance(), label + width + 2, mid + 2);
        }
    }

    private void porch(GuiGraphics g, int cx, int mid, int room) {
        int cell = Math.min(19, (room - 19) / 4);
        int offset = Math.min(84, (w - 36) / 4);
        if (cell < 12 || Math.max(font.width(FRONT), font.width(TOP)) > 2 * offset - 8) return;
        int y = mid - 2 * cell - 8, span = cell * 5;
        int face = cx - offset - span / 2, roof = cx + offset - span / 2;
        // BlueprintPlan.porch: two stone feet, eight planks, one light and a north row of wool.
        var atlas = minecraft.getTextureAtlas(InventoryMenu.BLOCK_ATLAS);
        for (int column = 0; column < 5; column++) {
            int dx = column * cell;
            var beam = atlas.apply(column == 2 ? LIGHT : WOOD);
            block(g, face + dx, y, cell, beam);
            block(g, roof + dx, y + cell, cell, atlas.apply(WOOL));
            block(g, roof + dx, y + 2 * cell, cell, beam);
            if (column == 0 || column == 4) {
                for (int row = 1; row <= 3; row++)
                    block(g, face + dx, y + row * cell, cell, atlas.apply(row == 3 ? STONE : WOOD));
            }
        }
        int floor = y + 4 * cell;
        g.fill(face - 6, floor, face + span + 6, floor + 2, RULE);
        g.drawString(font, FRONT, cx - offset - font.width(FRONT) / 2, floor + 6, TEAL, false);
        g.drawString(font, TOP, cx + offset - font.width(TOP) / 2, floor + 6, TEAL, false);
    }

    private static void block(GuiGraphics g, int x, int y, int cell, TextureAtlasSprite sprite) {
        // The one-pixel grid keeps adjacent blocks countable even on white wool.
        g.fill(x - 1, y - 1, x + cell, y + cell, 0xFF80654A);
        g.blit(x, y, 0, cell - 1, cell - 1, sprite);
    }

    private void batch(GuiGraphics g, int cx, int mid, boolean sticks) {
        Item upper = sticks ? Items.OAK_PLANKS : Items.COAL;
        Item lower = sticks ? Items.OAK_PLANKS : Items.STICK;
        Item product = sticks ? Items.STICK : Items.TORCH;
        int x = cx - (sticks ? 97 : 62);
        for (int i = 0; i < 4; i++) {
            int l = x + i % 2 * 21, t = mid - 20 + i / 2 * 21;
            g.fill(l, t, l + 20, t + 20, 0xFFE6D1A9);
            if (i % 2 == 0) g.renderItem((i == 0 ? upper : lower).getDefaultInstance(), l + 2, t + 2);
        }
        g.fill(x + 52, mid - 1, x + 74, mid + 2, TEAL);
        for (int i = 0; i < 6; i++) g.fill(x + 69 + i, mid - 5 + i, x + 71 + i, mid + 6 - i, TEAL);
        g.renderItem(product.getDefaultInstance(), x + 86, mid - 8);
        g.drawString(font, "×4", x + 105, mid - 4, INK, false);
        if (sticks) {
            for (int i = 0; i < 8; i++) {
                int l = x + 134 + i * 8;
                g.fill(l, mid - 6, l + 6, mid + 7, i < 4 ? TEAL : RULE);
            }
        }
    }

    private final class Tab extends AbstractButton {
        private final boolean primary;
        private final Runnable click;

        Tab(int x, int y, int width, int height, Component label, boolean primary, Runnable click) {
            super(x, y, width, height, label);
            this.primary = primary;
            this.click = click;
        }

        @Override public void onPress() { click.run(); }
        @Override protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float partialTick) {
            int x = getX(), y = getY(), r = x + getWidth(), b = y + getHeight();
            boolean hot = isHoveredOrFocused();
            g.fill(x, y, r, b, primary ? 0xFF103D42 : 0xFFB28149);
            g.fill(x, y, r, b - 2, !active ? 0xFFB8B2A7 : primary ? (hot ? 0xFF23796C : 0xFF125750)
                    : (hot ? GOLD : 0xFFF2D49E));
            if (hot && active) g.fill(x, y, x + 3, b - 2, primary ? GOLD : 0xFFAE3C40);
            g.drawString(font, getMessage(), x + (getWidth() - font.width(getMessage())) / 2,
                    y + (getHeight() - 10) / 2, primary ? 0xFFFFFFFF : INK, false);
        }
    }
}
