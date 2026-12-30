package longlong.worksite.client;

import java.util.List;
import longlong.worksite.JournalAction;
import longlong.worksite.JournalItems;
import longlong.worksite.JournalLabels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.EntityHitResult;

/** The same action can be reached from its chapter or the object it applies to. */
final class JournalMenu extends JournalFrame {
    private final String group;
    final JournalAction.Target target;
    private final List<String> routes;
    private int page, capacity;
    private Component footer;

    static void atCursor(Screen parent, boolean marker) {
        var mc = Minecraft.getInstance();
        var hit = JournalMarker.cursor(mc);
        String group = "marker";
        if (hit != null && hit.block() != null) {
            var state = mc.level.getBlockState(hit.block());
            if (state.is(Blocks.CHEST) || state.is(Blocks.BARREL)) group = "container";
            else if (state.is(Blocks.CRAFTING_TABLE)) group = "bench";
            else if (state.hasBlockEntity()) group = "machine";
            else group = "ground";
        } else if (mc.hitResult instanceof EntityHitResult entity) {
            group = entity.getEntity() instanceof Villager ? "resident" : "partner";
        }
        if (!marker && hit == null) JournalController.visit(parent, "@desk");
        else mc.setScreen(new JournalMenu(parent, group, hit));
    }

    JournalMenu(Screen parent, String group, JournalAction.Target target) {
        super(parent, JournalLabels.name("@more/" + group),
                target == null ? JournalItems.JOURNAL.get() : JournalItems.FISH_MARKER.get());
        this.group = group;
        this.target = target;
        this.routes = actions(group);
    }

    private static List<String> actions(String group) {
        return switch (group) {
            case "night" -> List.of("@help/start", "@chat", "@more/marker", "@companion",
                    "@more/story", "@more/commission", "@more/shop", "@more/orders",
                    "@permissions", "@stop", "@play", "@settings");
            case "shop" -> List.of("base status", "base goods 24 3", "base till", "base open", "base stop",
                    "@business", "shop hand 3", "@pick/stall", "shop status", "shop first", "shop invite",
                    "shop visit", "shop cancel", "shop close", "base revoke", "@more/orders", "@permissions");
            case "orders" -> List.of("base order 8", "paper order", "base status", "base cancel", "base focus balance",
                    "base focus sales", "base focus road", "base bench", "base ideas", "base ideas allow 1",
                    "base ideas off", "@business", "base stop", "base ledger");
            case "receipts" -> List.of("base ledger", "shop first", "paper order", "paper story",
                    "commission notes", "paper commission", "souvenir opening", "souvenir lamps", "album", "@memory");
            case "village" -> List.of("base road", "base inspect", "base annex", "base noannex", "@more/commission",
                    "@more/story", "paper story", "paper commission", "base ideas", "@business");
            case "commission" -> List.of("commission status", "commission offer", "commission notes", "paper commission",
                    "commission cancel", "base road", "base inspect", "base ledger", "story");
            case "story" -> List.of("story", "story start", "base depart 1", "base depart 1 trade",
                    "story check", "paper story", "story trade", "story lights", "story stock", "story kiln",
                    "story crew", "story pause", "story resume", "story retry", "story decline", "base inspect",
                    "souvenir lamps", "album");
            case "pantry" -> List.of("@pick/recipe", "@pick/bag", "@pick/plan", "@pick/chest", "pantry",
                    "pantry hand", "pantry chest", "pantry chest hand", "@pick/quote", "coach");
            case "workshop" -> List.of("checkup", "checkup detail", "@pick/quote", "checkup cancel", "@more/skill",
                    "@more/factory", "coach", "@more/pantry", "@workprefs", "@more/orders");
            case "build", "relay" -> List.of("relay status", "relay start fusion", "relay start blind", "@more/brief",
                    "relay preview", "relay preview simple", "relay again", "relay pass", "relay undo",
                    "relay finish", "relay record", "relay cancel", "@more/blueprint", "@more/skill");
            case "brief" -> List.of("relay start client fish", "relay start client gate", "relay start client bloom",
                    "relay start client beacon");
            case "blueprint" -> List.of("relay blueprint", "relay blueprint porch", "relay blueprint view",
                    "relay blueprint refresh", "relay blueprint import", "relay blueprint export",
                    "relay blueprint cancel", "relay status");
            case "friends" -> List.of("@chat", "@connect", "@permissions", "@companion", "@more/crew",
                    "lookout status", "lookout on", "lookout quiet", "lookout resume", "lookout off",
                    "base remote on", "base remote off", "@media", "@stop");
            case "crew" -> List.of("crew status", "crew invite", "crew chest", "crew maid", "crew check",
                    "crew cancel", "crew tales", "@permissions");
            case "album" -> List.of("album", "@memory", "souvenir", "@more/wish", "@more/hunt", "@more/trip",
                    "@more/story", "@more/receipts", "paper story", "paper commission");
            case "wish" -> List.of("wish status", "wish list", "wish offer", "wish choose frame",
                    "wish choose cottage", "wish choose wool", "wish choose bee", "wish choose rail",
                    "wish accept", "wish check", "wish later", "wish move", "wish pass");
            case "skill" -> List.of("skill list", "skill show", "@more/teach", "skill review", "skill counter",
                    "skill revise", "skill restore", "skill forget", "skill demo 1 coal", "skill exam 1 coal",
                    "skill finish", "skill cancel", "skill export", "skill import");
            case "teach" -> List.of("skill teach fuel", "skill teach input", "skill teach output",
                    "skill teach label", "skill teach trim", "skill list");
            case "hunt" -> List.of("journey remember", "journey list", "journey hunt", "journey hint",
                    "journey coords", "journey arrive", "journey skip", "journey quiz", "journey seal",
                    "journey open", "journey move", "journey forget", "journey cancel", "@more/trip");
            case "trip" -> List.of("journey", "journey plan high", "journey plan water", "journey plan edge",
                    "journey change", "journey prepare", "journey go", "journey mark", "journey back", "journey home",
                    "journey journal", "journey keep", "journey cancel", "@more/hunt");
            case "factory" -> List.of("factory status", "factory stock", "factory sprint", "factory jam",
                    "factory power here", "factory energy here", "factory power", "factory energy",
                    "factory next", "factory cancel");
            case "stop" -> List.of("base stop", "base noannex", "base ideas off", "base remote off",
                    "shop cancel", "shop close", "checkup cancel", "factory cancel", "lookout quiet",
                    "disallow-follow", "disallow-delivery", "@permissions");
            case "container" -> List.of("base goods 24 3", "base till", "shop hand 3", "pantry chest",
                    "@pick/chest", "crew chest", "crew check", "factory stock", "skill teach label", "@desk");
            case "bench" -> List.of("base bench", "@pick/recipe", "@pick/plan", "@more/orders", "@desk", "@help/workshop");
            case "ground" -> List.of("base road", "base annex", "shop invite", "relay start fusion",
                    "relay blueprint porch", "journey remember", "commission status", "@desk");
            case "machine" -> List.of("checkup", "checkup detail", "@pick/quote", "@more/skill", "factory sprint",
                    "factory jam", "factory power here", "factory energy here", "commission status", "@desk");
            case "resident" -> List.of("commission offer", "commission status", "crew invite", "crew status",
                    "shop status", "@desk");
            case "partner" -> List.of("connect", "crew maid", "@connect", "@permissions", "@chat", "@desk");
            case "marker" -> List.of("base goods 24 3", "base till", "base bench", "base road", "base annex",
                    "shop invite", "checkup", "commission offer", "connect", "journey remember", "crew invite", "@desk");
            default -> List.of("@desk", "@play", "@help/start", "@settings");
        };
    }

    @Override protected void init() {
        // Keep the controls the same size. Share rows between pages instead of
        // leaving the last pair of actions alone on a mostly empty screen.
        int rows = Math.ceilDiv(routes.size(), 2);
        int available = Math.max(1, (height - 12 - 86) / 25);
        int pages = Math.ceilDiv(rows, available);
        int visibleRows = Math.ceilDiv(rows, pages);
        capacity = visibleRows * 2;
        layout(386, 86 + visibleRows * 25);
        closeKey();
        help(JournalController.topic(group));
        int first = page * capacity;
        if (first >= routes.size()) { page = 0; first = 0; }
        int column = (panel-20)/2;
        int count = Math.min(capacity, routes.size()-first);
        footer = ui("menu_hint");
        for (int i=0; i<count; i++) {
            String route = routes.get(first+i);
            var label = route.startsWith("@help/") ? JournalLabels.name("@help") : JournalLabels.name(route);
            var button = key(x+9+(i%2)*(column+2), y+36+(i/2)*25, column-2, 22,
                    label, i==0, () -> JournalController.visit(this,route));
            if (route.startsWith("@more/")) button.icon = Items.BOOK.getDefaultInstance();
            if (route.equals("@desk")) button.icon = JournalItems.JOURNAL.get().getDefaultInstance();
            if (route.equals("paper order")) button.icon = JournalItems.WORKSHOP_ORDER.get().getDefaultInstance();
            if (route.equals("paper story") || route.equals("paper commission"))
                button.icon = JournalItems.PROMISE_LETTER.get().getDefaultInstance();
            var hint = route.startsWith("@") ? label : hint(route);
            button.setTooltip(Tooltip.create(route.startsWith("@") ? label : label.copy().append(" · ").append(hint)));
        }
        int row = bottom-27;
        key(x+9,row,72,19,ui("back"),false,this::onClose);
        if (routes.size() > capacity) {
            key(right-76,row,29,19,Component.literal("‹"),false,() -> change(-1)).active = page>0;
            key(right-42,row,32,19,Component.literal("›"),false,() -> change(1)).active = first+count<routes.size();
        }
    }

    private void change(int by) {
        page += by;
        rebuildWidgets();
    }

    @Override public void render(GuiGraphics g, int mx, int my, float time) {
        paper(g);
        Component note = target == null ? footer : ui("pinned");
        fit(g,note,x+10,bottom-43,panel-20,MUTED);
        if (routes.size()>capacity) {
            int pages = (routes.size()+capacity-1)/capacity;
            center(g,font,Component.literal((page+1)+" / "+pages),x+83,bottom-27,panel-164,19,GREEN);
        }
        super.render(g,mx,my,time);
    }
}
