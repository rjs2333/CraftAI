package longlong.worksite.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.UUID;
import longlong.worksite.JournalAction;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Client entry points. Only fixed destinations and values picked by the local owner arrive here. */
public final class JournalController {
    private static final KeyMapping JOURNAL = new KeyMapping("key.craftai.journal",
            InputConstants.Type.KEYSYM, InputConstants.KEY_J, "key.categories.craftai");
    private static boolean presenting;
    private JournalController() {}

    record Session(MinecraftServer server, ClientPacketListener connection, LocalPlayer player,
                   UUID owner, ResourceKey<Level> dimension) {
        static Session capture(Minecraft mc) {
            var server = mc.getSingleplayerServer();
            if (server == null || server.isPublished() || mc.level == null || mc.player == null
                    || !mc.player.isAlive() || mc.player.isSpectator() || mc.getConnection() == null) return null;
            return new Session(server, mc.getConnection(), mc.player, mc.player.getUUID(), mc.level.dimension());
        }

        boolean current(Minecraft mc) {
            return mc.getSingleplayerServer() == server && !server.isPublished() && mc.getConnection() == connection
                    && mc.player == player && player.isAlive() && !player.isSpectator()
                    && mc.level != null && dimension.equals(mc.level.dimension());
        }
    }

    public static void register(IEventBus bus) {
        bus.addListener(RegisterKeyMappingsEvent.class, event -> event.register(JOURNAL));
        NeoForge.EVENT_BUS.addListener(JournalController::tick);
        NeoForge.EVENT_BUS.addListener(JournalController::inventory);
        JournalMarker.register();
        MemoryCamera.register();
    }

    private static void tick(ClientTickEvent.Post event) {
        boolean requested = false;
        while (JOURNAL.consumeClick()) requested = true;
        var mc = Minecraft.getInstance();
        if (requested && mc.screen == null && mc.getOverlay() == null && mc.isWindowActive() && mc.player != null) {
            if (JournalMarker.active()) JournalMarker.cancel();
            else visit(null, "@desk");
        }
    }

    private static void inventory(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof InventoryScreen inventory)
                || Session.capture(Minecraft.getInstance()) == null) return;
        // Free strip beside the vanilla recipe-book button, below the 2x2 crafting grid.
        var button = new JournalFrame.Key(0, 0, 43, 18, JournalFrame.ui("tab"), true, () -> visit(inventory, "@desk")) {
            @Override protected void renderWidget(GuiGraphics g, int mx, int my, float time) {
                var recipes = inventory.getRecipeBookComponent();
                active = inventory.width >= 379 || !recipes.isVisible();
                // Match the vanilla 176 × 166 survival panel as the recipe book slides in.
                setX(active ? recipes.updateScreenPosition(inventory.width, 176) + 128 : -100);
                setY((inventory.height - 166) / 2 + 61);
                if (active) super.renderWidget(g, mx, my, time);
            }
        };
        button.setTooltip(Tooltip.create(JournalFrame.ui("shortcut", JOURNAL.getTranslatedKeyMessage())));
        event.addListener(button);
    }

    /** True only inside delivery of the current request, not while a request is in flight. */
    public static boolean presenting() { return presenting; }

    /** A command comes from the server, but a journal reply is already inside a client task.
     * Queuing that reply again would lose the scope that permits replacing its own receipt. */
    static void display(Minecraft mc, Runnable view) {
        if (mc.isSameThread()) view.run();
        else mc.execute(view);
    }

    static void present(Runnable display) {
        presenting = true;
        try { display.run(); }
        finally { presenting = false; }
    }

    static String topic(String page) {
        return switch (page) {
            case "night", "target", "marker" -> "start";
            case "relay", "blueprint" -> "build";
            case "skill", "factory" -> "workshop";
            case "wish", "hunt", "trip", "journey", "souvenir" -> "album";
            case "crew", "lookout" -> "friends";
            case "commission" -> "village";
            case "base" -> "shop";
            case "checkup", "coach" -> "workshop";
            case "stop", "permissions", "business", "connect" -> "settings";
            default -> page;
        };
    }

    public static void visit(Screen from, String destination) {
        var mc = Minecraft.getInstance();
        if (mc.screen != from || destination == null || destination.isBlank()) return;
        String route = destination.strip();
        if (route.startsWith("@help/")) {
            JournalGuide.open(from, route.substring(6));
            return;
        }
        if (route.equals("@settings")) {
            JournalSettingsScreen.open(from, JournalController::visit);
            return;
        }
        if (route.equals("@media")) {
            JournalMediaScreen.open(from);
            return;
        }
        var session = Session.capture(mc);
        if (session == null || !mc.player.containerMenu.getCarried().isEmpty()) {
            if (mc.player != null) mc.player.displayClientMessage(JournalAction.text(session == null ? "owner" : "cursor"), true);
            return;
        }
        Screen parent = from instanceof JournalExchange answer ? answer.origin() : from;
        switch (route) {
            case "@stars" -> mc.setScreen(new StarScreen(parent));
            case "@companion", "@workprefs" -> JournalCareScreen.open(parent, route.substring(1), JournalController::visit);
            case "@business" -> JournalBusinessScreen.open(parent, JournalController::visit);
            case "@memory" -> JournalMemoryScreen.open(parent, JournalController::visit);
            case "@connect", "@permissions" -> JournalAccessScreen.open(parent, route.substring(1), JournalController::visit);
            case "@chat" -> GameChatClient.openFromJournal(mc);
            case "@desk", "desk" -> JournalExchange.send(null, "desk", null, -1, null);
            case "@play", "play" -> JournalExchange.send(null, "play", null, -1, null);
            case "@paper" -> JournalExchange.readPaper(mc.player.getMainHandItem().copy());
            case "@target", "@marker" -> JournalMenu.atCursor(parent, route.equals("@marker"));
            case "@stop" -> mc.setScreen(new JournalMenu(parent, "stop", null));
            default -> {
                if (route.startsWith("@pick/")) {
                    JournalPickerScreen.open(parent, route.substring(6), JournalController::visit);
                } else if (route.startsWith("@more/")) {
                    mc.setScreen(new JournalMenu(parent, route.substring(6), null));
                } else if (!route.startsWith("@")) {
                    if (route.equals("commission")) route = "commission status";
                    if (JournalAction.unavailableReason(route) != null) {
                        JournalExchange.send(parent, route, null, -1, null);
                        return;
                    }
                    var aim = JournalAction.aim(route);
                    var hit = from instanceof JournalMenu menu && menu.target != null
                            ? menu.target : JournalMarker.cursor(mc);
                    boolean newStation = from instanceof JournalExchange && switch (route) {
                        case "base till", "base bench", "base road", "base annex", "crew chest", "crew maid" -> true;
                        default -> false;
                    };
                    if (newStation || aim != JournalAction.Aim.NONE && !JournalMarker.matches(aim, hit)) {
                        JournalMarker.begin(parent, route);
                    } else {
                        choose(parent, route, aim == JournalAction.Aim.NONE ? null : hit);
                    }
                }
            }
        }
    }

    static void choose(Screen parent, String route, JournalAction.Target target) {
        if (!JournalForm.offer(parent, route, target))
            JournalExchange.send(parent, route, target, -1, null);
    }
}
