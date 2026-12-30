package longlong.worksite.client;

import java.util.function.BiConsumer;
import longlong.worksite.JournalItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Take one normal use before vanilla opens the target. Marker confirmation gets first refusal. */
public final class JournalItemsClient {
    private final BiConsumer<Screen, String> visit;
    private boolean held;

    private JournalItemsClient(BiConsumer<Screen, String> visit) {
        this.visit = visit;
    }

    public static void register(IEventBus bus, BiConsumer<Screen, String> visit) {
        var client = new JournalItemsClient(visit);
        bus.addListener(FMLClientSetupEvent.class, event -> event.enqueueWork(() -> {
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false,
                    InputEvent.InteractionKeyMappingTriggered.class, client::use);
            NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, client::release);
        }));
    }

    private void use(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem()) return;
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.screen != null || !mc.isWindowActive() || !player.isAlive()
                || player.isSpectator() || player.isShiftKeyDown() || player.isSecondaryUseActive()) return;
        var hand = event.getHand();
        var stack = player.getItemInHand(hand);
        String route;
        if (stack.is(JournalItems.JOURNAL.get())) {
            route = mc.hitResult == null || mc.hitResult.getType() == HitResult.Type.MISS ? "@desk" : "@target";
        } else if (stack.is(JournalItems.FISH_MARKER.get())) {
            route = "@marker";
        } else if (hand == InteractionHand.MAIN_HAND
                && (stack.is(JournalItems.WORKSHOP_ORDER.get()) || stack.is(JournalItems.PROMISE_LETTER.get()))) {
            route = "@paper";
        } else {
            return;
        }
        var server = mc.getSingleplayerServer();
        if (server == null || server.isPublished() || player.getCooldowns().isOnCooldown(stack.getItem())) return;
        event.setSwingHand(false);
        event.setCanceled(true);
        if (held) return;
        held = true;
        visit.accept(null, route);
    }

    private void release(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (held && (mc.player == null || !mc.options.keyUse.isDown() || !mc.isWindowActive())) held = false;
    }
}
