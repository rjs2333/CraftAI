package longlong.worksite;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import longlong.worksite.client.JournalController;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import static longlong.worksite.Blueprint.*;
import static longlong.worksite.BlueprintReview.*;
import static longlong.worksite.BuildRelayPlan.*;

/** Local projections of the same server survey. Approvals carry its one-use ticket. */
@EventBusSubscriber(modid = WorkshopConfig.MOD_ID, value = Dist.CLIENT)
public final class BlueprintScreen extends Screen {
    enum View { FRONT, SIDE, TOP, LAYER }

    private final Page page;
    private int left, right, split, top, bottom, layer, first, rows;
    private final Button[] views = new Button[View.values().length];
    private View view = View.FRONT;
    private Cell[][] grid;

    @SubscribeEvent
    public static void open(ClientTickEvent.Post event) {
        var request = OPEN.getAndSet(null);
        if (request == null) return;
        show(request);
    }

    static void show(Page request) {
        var mc = Minecraft.getInstance();
        if (current(mc, request) && (JournalController.presenting() || mc.screen == null || mc.screen instanceof ChatScreen))
            mc.setScreen(new BlueprintScreen(request));
    }

    private static boolean current(Minecraft mc, Page page) {
        return mc.getSingleplayerServer() == page.server() && !page.server().isPublished()
                && mc.level != null && mc.level.dimension().equals(page.dimension())
                && mc.player != null && mc.player.getUUID().equals(page.owner());
    }

    private BlueprintScreen(Page page) {
        super(page.title());
        this.page = page;
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() { if (!current(minecraft, page)) onClose(); }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float time) {}

    private Button control(int x, int y, int w, Component label, Runnable action) {
        return addRenderableWidget(Button.builder(label, b -> action.run()).bounds(x, y, w, 18).build());
    }

    @Override protected void init() {
        int w = Math.min(450, width - 12), h = Math.min(264, height - 12);
        left = (width - w) / 2;
        top = (height - h) / 2;
        right = left + w;
        bottom = top + h;
        split = left + w / 2;
        int slot = (split - left - 10) / 4;
        for (var tab : View.values()) {
            views[tab.ordinal()] = control(left + 6 + tab.ordinal() * slot, top + 25, slot - 2,
                    text("view." + tab.name().toLowerCase(java.util.Locale.ROOT)), () -> {
                        if (tab == View.LAYER && view == tab) layer = (layer + 1) % page.frame().plan().height();
                        choose(tab);
                    });
        }
        choose(view);
        rows = Math.max(1, (bottom - top - 95) / 23);
        first = 0;
        if (page.supplies().size() > rows)
            control(right - 28, top + 24, 22, Component.literal("›"), () -> {
                first += rows;
                if (first >= page.supplies().size()) first = 0;
            });
        var report = page.frame().report();
        int y = bottom - 24;
        String action = report.stale() || !report.locked() && !report.clear() ? "refresh"
                : report.locked() ? "check" : "approve";
        if (page.creative()) action = "refresh";
        if (report.prebuilt() || report.locked() && report.stale()) action = "cancel";
        if (page.relayDraft()) action = "relay";
        String verb = action;
        boolean numbered = verb.equals("approve") || verb.equals("check");
        String command = numbered ? verb + " " + page.ticket() : verb;
        var label = numbered ? text("button." + verb, page.ticket()) : text("button." + verb);
        control(left + 6, y, split - left - 12, label, () -> select(command));
        control(split + 6, y, right - split - 67, text("button.export"), () -> select("export"));
        control(right - 56, y, 50, text("close"), this::onClose);
    }

    private void select(String sub) {
        if (current(minecraft, page))
            JournalController.visit(this, sub.equals("relay") ? "relay status" : "relay blueprint " + sub);
        else onClose();
    }

    private void choose(View tab) {
        view = tab;
        grid = project(page.frame(), tab, layer);
        for (var t : View.values()) views[t.ordinal()].active = t != tab || t == View.LAYER;
        views[View.LAYER.ordinal()].setMessage(tab == View.LAYER ? text("layer", layer + 1) : text("view.layer"));
    }

    /** South and east elevations, north-up roof and slices. In y,z,x order the nearest face wins. */
    static Cell[][] project(Frame frame, View view, int layer) {
        var plan = frame.plan();
        boolean overhead = view == View.TOP || view == View.LAYER;
        var grid = new Cell[overhead ? plan.depth() : plan.height()][view == View.SIDE ? plan.depth() : plan.width()];
        for (var cell : plan.volume()) {
            if (view == View.LAYER && cell.y() != layer || frame.report().marks().get(cell) == Mark.CLEAR) continue;
            int x = cell.x() + plan.width() / 2, z = cell.z() + plan.depth() / 2;
            grid[overhead ? z : plan.height() - 1 - cell.y()][view == View.SIDE ? plan.depth() - 1 - z : x] = cell;
        }
        return grid;
    }

    @Override public void render(GuiGraphics g, int mx, int my, float time) {
        g.fill(0, 0, width, height, 0x7207101A);
        g.fill(left - 2, top - 2, right + 2, bottom + 2, 0xFF0D1823);
        g.fill(left, top, split, bottom, 0xFF18374A);
        g.fill(split, top, right, bottom, 0xFFFFF0CC);
        var r = page.frame().report();
        var plan = page.frame().plan();
        g.drawString(font, font.plainSubstrByWidth(title.getString(), split - left - 13), left + 7, top + 9, 0xFFFFDE94, false);
        int built = r.count(Mark.PRESENT, Mark.MINE, Mark.OTHER);
        var tally = page.relayDraft() ? text("onsite", built, plan.blocks().size())
                : text("tally", built, plan.blocks().size(), r.count(Mark.MINE));
        g.drawString(font, tally, split + 7, top + 9, 0xFF245748, false);
        g.drawString(font, text("bill"), split + 7, top + 29, 0xFF695235, false);
        Component hover = diagram(g, mx, my);
        for (int i = 0; i < rows && first + i < page.supplies().size(); i++) {
            var s = page.supplies().get(first + i);
            int y = top + 46 + i * 23;
            var name = material(s.paint());
            g.renderFakeItem(new ItemStack(BuildRelaySite.block(s.paint())), split + 6, y + 2);
            g.drawString(font, font.plainSubstrByWidth(name.getString(), right - split - 34), split + 28, y, 0xFF432F21, false);
            String line = s.total() + " / " + amount(s.need()) + " / " + s.stock() + " / " + amount(s.shortage());
            g.drawString(font, line, split + 28, y + 10, s.shortage() != 0 ? 0xFFA73C1D : 0xFF246250, false);
            if (mx >= split && mx < right && my >= y && my < y + 22)
                hover = page.relayDraft() ? text("onsite", s.built(), s.total())
                        : text("receipts", s.built(), s.total(), s.mine());
        }
        var caption = view == View.LAYER ? text("slice", layer + 1, plan.height())
                : text("size", plan.width(), plan.height(), plan.depth());
        g.drawString(font, caption, left + 7, bottom - 39, 0xFFB8EBED, false);
        String state = page.relayDraft() ? "relay" : state(r, page.creative());
        g.drawString(font, text("state." + state), split + 7, bottom - 39, 0xFF81451E, false);
        super.render(g, mx, my, time);
        if (hover != null) g.renderTooltip(font, font.split(hover, Math.min(218, width - 24)), mx, my);
    }

    static String state(Report r, boolean creative) {
        if (r.stale()) return "old";
        if (r.prebuilt()) return "prebuilt";
        if (r.built()) return r.handBuilt() ? "ready" : "structure";
        if (r.marks().containsValue(Mark.TEMPORARY)) return "temporary";
        if (r.count(Mark.WRONG, Mark.BLOCKED, Mark.OTHER, Mark.UNKNOWN, Mark.RESTRICTED) > 0) return "issue";
        return creative ? "review" : r.locked() ? "following" : "proposal";
    }

    private Component diagram(GuiGraphics g, int mx, int my) {
        int h = grid.length, w = grid[0].length;
        int room = bottom - top - 95;
        int step = Math.min(30, Math.min((split - left - 16) / w, room / h));
        int startX = (left + split - step * w) / 2;
        int startY = top + 48 + (room - step * h) / 2;
        Component hover = null;
        for (int row = 0; row < h; row++) for (int col = 0; col < w; col++) {
            int x = startX + col * step, y = startY + row * step, size = step - 1;
            var cell = grid[row][col];
            if (cell == null) {
                g.fill(x, y, x + size, y + size, 0xFF24495B);
                continue;
            }
            var mark = page.frame().report().marks().get(cell);
            var paint = page.frame().plan().blocks().get(cell);
            g.fill(x, y, x + size, y + size, 0xFF000000 | tint(paint));
            g.fill(x, y, x + size, y + 1, 0x70FFFFFF);
            g.fill(x, y + size - 2, x + size, y + size, 0x510A1720);
            if (mark != Mark.OPEN) {
                int dot = Math.max(3, size / 3);
                g.fill(x, y, x + dot + 1, y + dot + 1, 0xFF0C2633);
                g.fill(x, y, x + dot, y + dot, 0xFF000000 | edge(mark));
            }
            if (mx >= x && mx < x + step && my >= y && my < y + step) {
                g.renderOutline(x, y, size, size, 0xFFFFD580);
                hover = text("cell", paint == null ? text("air") : material(paint), label(mark));
                var reason = detail(page.frame().report(), cell);
                if (reason != null) hover = hover.copy().append("\n").append(reason);
            }
        }
        return hover;
    }

    private static int tint(Paint paint) {
        if (paint == null) return 0x42576A;
        return switch (paint) {
            case STONE -> 0x979794;
            case COBBLESTONE -> 0x7E878A;
            case STONE_BRICKS -> 0xADB4B7;
            case BRICKS -> 0xAB5E4D;
            case QUARTZ_BLOCK -> 0xE8D7C6;
            case GLASS -> 0x9BBAD9;
            case SEA_LANTERN -> 0x83F3D6;
            case OAK_PLANKS -> 0xD39A56;
            case BIRCH_PLANKS -> 0xF0D497;
            case SPRUCE_PLANKS -> 0x945C37;
            case WHITE_WOOL -> 0xFFF5DD;
            case WHITE_CONCRETE -> 0xD7DCEA;
            case CYAN_CONCRETE -> 0x1B8593;
            case LIGHT_BLUE_CONCRETE -> 0x47B8E8;
            case ORANGE_CONCRETE -> 0xF28D2B;
            case LIME_CONCRETE -> 0x90CE3F;
            case PINK_CONCRETE -> 0xF597B6;
        };
    }

    private static int edge(Mark mark) {
        return switch (mark) {
            case WRONG, BLOCKED, TEMPORARY -> 0xFF4B47;
            case OTHER -> 0xFFAF24;
            case PRESENT -> 0x53D3CF;
            case MINE -> 0x73F570;
            case RESTRICTED, UNKNOWN -> 0xC1A1FF;
            case OPEN, CLEAR -> 0x42C3FF;
        };
    }

    static void draw(Frame frame, PoseStack pose, VertexConsumer out, boolean fill) {
        var plan = frame.plan();
        boolean stale = frame.report().stale();
        if (!fill) {
            int x = -plan.width() / 2, z = -plan.depth() / 2;
            LevelRenderer.renderLineBox(pose, out, x, .015, z, x + plan.width(), .025,
                    z + plan.depth(), stale ? 1 : .2f, stale ? .48f : 1, .48f, .92f);
        }
        frame.report().marks().forEach((cell, mark) -> {
            if (mark == Mark.CLEAR || mark == Mark.MINE || fill && mark != Mark.OPEN) return;
            if (stale && mark == Mark.OPEN) return; // No build cues for an invalidated selection.
            int rgb = fill ? tint(plan.blocks().get(cell)) : edge(mark);
            float red = (rgb >> 16) / 255f, green = (rgb >> 8 & 255) / 255f, blue = (rgb & 255) / 255f;
            double a = fill ? .045 : mark == Mark.OPEN ? .035 : -.006, b = 1 - a;
            int x = cell.x(), y = cell.y(), z = cell.z();
            if (fill) LevelRenderer.addChainedFilledBoxVertices(pose, out, x + a, y + a, z + a, x + b, y + b, z + b,
                    red, green, blue, .32f);
            else LevelRenderer.renderLineBox(pose, out, x + a, y + a, z + a, x + b, y + b, z + b,
                    red, green, blue, .96f);
        });
    }
}
