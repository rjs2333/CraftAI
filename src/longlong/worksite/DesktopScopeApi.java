package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.ServerCall;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import longlong.ledger.BagTarget;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** Ephemeral, read-only bridge enrollment for a single local owner and their selected MineAI companion. */
@EventBusSubscriber(modid = WorkshopConfig.MOD_ID)
public final class DesktopScopeApi {
    // All access goes through the matching logical server thread.
    private static final Map<MinecraftServer, Scope> ACTIVE = new IdentityHashMap<>();
    private DesktopScopeApi() {}

    private record Scope(UUID generation, UUID owner, UUID companion, String dimension) {
        String tuple() { return generation + "|" + owner + "|" + companion + "|" + dimension; }
    }

    static boolean bind(ServerPlayer owner, NumenPlayer companion) {
        if (!WorkshopConfig.enabled(Feature.COOPERATION) || !matches(owner, companion)) return false;
        var scope = new Scope(UUID.randomUUID(), owner.getUUID(), companion.getUUID(),
                owner.serverLevel().dimension().location().toString());
        ACTIVE.put(owner.serverLevel().getServer(), scope);
        return true;
    }

    private static boolean matches(ServerPlayer owner, NumenPlayer companion) {
        if (owner == null || companion == null || !owner.isAlive() || !companion.isAlive()
                || companion.serverLevel() != owner.serverLevel() || companion.resolveOwnerPlayer() != owner
                || !owner.getUUID().equals(companion.getOwnerUuid())) return false;
        var server = owner.serverLevel().getServer();
        return server.isSameThread() && !server.isDedicatedServer() && !server.isPublished()
                && server.isSingleplayerOwner(owner.getGameProfile())
                && server.getPlayerList().getPlayer(owner.getUUID()) == owner;
    }

    static void unbind(ServerPlayer owner) {
        var server = owner.serverLevel().getServer();
        if (!server.isSameThread()) return;
        var scope = ACTIVE.get(server);
        if (scope != null && scope.owner().equals(owner.getUUID())) ACTIVE.remove(server);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) unbind(owner);
    }

    @SubscribeEvent
    public static void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) unbind(owner);
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) { ACTIVE.remove(event.getServer()); }

    private static Scope scopeFor(ServerCall call) {
        if (call == null || call.isReplay() || call.her() == null || !WorkshopConfig.enabled(Feature.COOPERATION))
            return null;
        var companion = call.her();
        var server = companion.serverLevel().getServer();
        if (!server.isSameThread()) return null;
        var active = ACTIVE.get(server);
        if (active == null || !active.companion().equals(companion.getUUID())) return null;
        var owner = server.getPlayerList().getPlayer(active.owner());
        return matches(owner, companion) && active.dimension().equals(companion.serverLevel().dimension().location().toString())
                ? active : null;
    }

    @Fn("Read the current self-selected local desktop connection scope. Does not grant actions.")
    @Example("return workshop.desktop.scope()")
    public static String scope(ServerCall call) {
        var active = scopeFor(call);
        return active == null ? "" : "CWDS1|" + active.tuple();
    }

    public record Gap(@Doc("Current world generation returned by scope()") String world,
                      @Doc("Current owner UUID returned by scope()") String owner,
                      @Doc("Current dimension ID returned by scope()") String dimension,
                      @Doc("Exact registry ID") String item,
                      @Doc("Target quantity, 1 to 36000000") int target) {}

    @Fn("Read the enrolled companion's own current main inventory and hotbar; no history or writes.")
    @Example("return workshop.desktop.bag_gap('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002','minecraft:overworld','minecraft:iron_ingot',32)")
    public static String bag_gap(ServerCall call, Gap query) {
        var active = scopeFor(call);
        if (active == null || !WorkshopConfig.enabled(Feature.INVENTORY)
                || query == null || !active.generation().toString().equals(query.world())
                || !active.owner().toString().equals(query.owner()) || !active.dimension().equals(query.dimension())
                || !BagTarget.valid(query.target()) || !Policy.registryId(query.item())) return "";
        var item = ResourceLocation.parse(query.item());
        if (!BuiltInRegistries.ITEM.containsKey(item)) return "";
        var companion = call.her();
        long quantity = WorkshopCommands.count(companion, item);
        return "CWDSB1|" + active.tuple() + "|" + quantity + "|" + query.target() + "|"
                + BagTarget.shortfall(quantity, query.target()) + "|" + companion.serverLevel().getGameTime();
    }
}
