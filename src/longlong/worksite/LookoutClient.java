package longlong.worksite;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientChatEvent;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** Publish readiness and the mute key only. Never inspect what the player typed or received. */
@EventBusSubscriber(modid = WorkshopConfig.MOD_ID, value = Dist.CLIENT)
public final class LookoutClient {
    private static final KeyMapping QUIET = new KeyMapping(Lookout.KEY, InputConstants.Type.KEYSYM,
            InputConstants.KEY_HOME, "key.categories.craftai");
    private static int grace;

    private LookoutClient() {}

    @EventBusSubscriber(modid = WorkshopConfig.MOD_ID, value = Dist.CLIENT)
    public static final class Keys {
        @SubscribeEvent public static void register(RegisterKeyMappingsEvent event) { event.register(QUIET); }
    }

    private static void yieldToPlayer() {
        Lookout.readyServer = null;
        grace = 60;
    }

    @SubscribeEvent public static void chat(ClientChatEvent event) { yieldToPlayer(); }

    @SubscribeEvent public static void received(ClientChatReceivedEvent event) {
        if (!(event instanceof ClientChatReceivedEvent.System system && system.isOverlay())) yieldToPlayer();
    }

    @SubscribeEvent public static void screen(ScreenEvent.Opening event) {
        if (event.getNewScreen() != null) yieldToPlayer();
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { yieldToPlayer(); }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        boolean quiet = false;
        while (QUIET.consumeClick()) quiet = true;
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (server == null || server.isPublished() || mc.player == null || mc.level == null
                || mc.screen != null || mc.getOverlay() != null || mc.isPaused()) {
            yieldToPlayer();
            return;
        }
        if (quiet) {
            yieldToPlayer();
            var id = mc.player.getUUID();
            var dimension = mc.level.dimension();
            server.submit(() -> Lookout.quiet(server, id, dimension));
            return;
        }
        if (!mc.isWindowActive() || mc.options.hideGui || mc.options.keyAttack.isDown() || mc.options.keyUse.isDown()) {
            yieldToPlayer();
            return;
        }
        if (grace > 0) grace--;
        else Lookout.readyServer = server;
    }
}
