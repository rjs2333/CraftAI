package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.sdk.ServerCall;
import com.google.gson.JsonObject;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import longlong.learning.DeliveryHandoff.Scope;
import longlong.worksite.DeliveryOrderService.Order;
import longlong.worksite.DeliveryOrderService.Receipt;

/** Bridges the existing owner-approved worksite policy to one live native order. */
final class DeliveryOwnerBinding {
    private static final String ENRICHER = "mekanism:enrichment_chamber";
    private static final Map<MinecraftServer, Entry> LIVE = new IdentityHashMap<>();
    private DeliveryOwnerBinding() {}

    record Declaration(UUID companion, Policy.Cell chest, Policy.Cell machine, String item, String feed,
                       String orderId, int target, Policy.Cell exhibit) {
        boolean permits(UUID actor, Order order) {
            return order != null && companion.equals(actor) && chest.equals(order.box()) && item.equals(order.itemId())
                    && orderId.equals(order.id()) && target == order.target();
        }
    }

    private static final class Permit {
        final NumenPlayer body;
        final Observer.Settings approved;
        boolean active = true;
        Permit(NumenPlayer body, Observer.Settings approved) { this.body = body; this.approved = approved; }

        boolean current() {
            if (!active) return false;
            var now = Observer.authorized(body, Feature.COOPERATION);
            if (now == null || !now.owner().equals(approved.owner()) || !now.dimension().equals(approved.dimension())
                    || !now.scope().equals(approved.scope()) || !approved.delivery().equals(now.delivery()))
                active = false;
            return active;
        }
    }
    private record Entry(NumenPlayer body, Order order, Permit permit, MineAiDeliveryChestLane lane) {}

    static Declaration parse(JsonObject policy, Observer.Settings base) {
        if (!policy.has("delivery_lane")) return null;
        try {
            var lane = policy.getAsJsonObject("delivery_lane");
            var companion = UUID.fromString(text(lane, "companion"));
            var chest = cell(lane, "chest");
            var machine = cell(lane, "machine");
            var item = text(lane, "item");
            var id = text(lane, "order_id");
            var target = coord(lane.getAsJsonPrimitive("target"));
            var feed = lane.has("feed") ? text(lane, "feed") : "";
            if (chest.equals(machine) || !base.companions().contains(companion) || !Policy.registryId(item)
                    || (lane.has("feed") && !Policy.registryId(feed)) || !id.matches("[0-9a-f]{64}")
                    || target < 1 || target > 36_000_000) return null;
            boolean stockApproved = base.scope().approved().stream().anyMatch(site ->
                    site.at().equals(chest) && site.kind() == Policy.Kind.STOCK
                    && ("minecraft:chest".equals(site.expectedBlock()) || "minecraft:barrel".equals(site.expectedBlock())));
            boolean stationApproved = base.scope().approved().contains(new Policy.Site(machine, Policy.Kind.STATION, ENRICHER));
            return stockApproved && stationApproved ? new Declaration(companion, chest, machine, item, feed, id, target, exhibit(lane,base,chest,machine)) : null;
        } catch (RuntimeException invalid) {
            // A malformed optional lane does not disable the unrelated worksite read tools.
            return null;
        }
    }

    private static Policy.Cell exhibit(JsonObject lane, Observer.Settings base, Policy.Cell chest, Policy.Cell machine) {
        if (!lane.has("exhibit")) return null;
        try {
            var at=cell(lane,"exhibit");
            return !at.equals(chest) && !at.equals(machine)
                    && base.scope().approved().contains(new Policy.Site(at,Policy.Kind.STOCK,"minecraft:barrel")) ? at : null;
        } catch (RuntimeException invalid) {
            return null; // A mistaken optional shelf must not break native delivery.
        }
    }

    private static String text(JsonObject obj, String key) {
        var value = obj.getAsJsonPrimitive(key);
        if (value == null || !value.isString() || value.getAsString().length() > 128) throw new IllegalArgumentException("field");
        return value.getAsString();
    }

    private static Policy.Cell cell(JsonObject obj, String key) {
        var row = obj.getAsJsonArray(key);
        if (row == null || row.size() != 3) throw new IllegalArgumentException("cell");
        return new Policy.Cell(coord(row.get(0).getAsJsonPrimitive()), coord(row.get(1).getAsJsonPrimitive()),
                coord(row.get(2).getAsJsonPrimitive()));
    }

    private static int coord(com.google.gson.JsonPrimitive p) {
        if (!p.isNumber()) throw new IllegalArgumentException("coordinate");
        return p.getAsBigDecimal().intValueExact();
    }

    /** Only submit calls this. Status and player-approved mutations cannot create a lane. */
    static synchronized Receipt submit(ServerCall call, Order order, MineAiDeliveryChestLane bound) {
        if (call == null || call.isReplay() || call.her() == null) return null;
        var body = call.her();
        var level = body.serverLevel();
        var server = level.getServer();
        if (!server.isSameThread() || server.isDedicatedServer() || server.isPublished()) return null;
        var old = LIVE.get(server);
        if (bound != null && (old == null || bound != old.lane() || order.equals(old.order()))) return bound.submit(order);
        var settings = Observer.authorized(body, Feature.COOPERATION);
        var declared = settings == null ? null : settings.delivery();
        var owner = body.resolveOwnerPlayer();
        if (declared == null || !declared.permits(body.getUUID(), order) || owner == null
                || !server.isSingleplayerOwner(owner.getGameProfile())
                || server.getPlayerList().getPlayer(owner.getUUID()) != owner) return null;
        if (old != null && old.lane().current() && !"completed".equals(old.lane().status(old.order()).state()))
            return null;

        var chestAt = new BlockPos(declared.chest().x(), declared.chest().y(), declared.chest().z());
        if (Observer.exactStock(body, settings, declared.chest()) == null) return null;
        var chunk = level.getChunkSource().getChunkNow(chestAt.getX() >> 4, chestAt.getZ() >> 4);
        var chest = chunk == null ? null : chunk.getBlockEntities().get(chestAt);
        var activeMachine = ProductionEvidenceApi.approvedNative(body, settings, declared.machine());
        if (chest == null || activeMachine.tile() == null || !"observed".equals(activeMachine.status())) return null;

        var target = new ProductionEvidenceApi.ProductionTarget(
                declared.machine().x(), declared.machine().y(), declared.machine().z(),
                declared.chest().x(), declared.chest().y(), declared.chest().z(), declared.item());
        var scope = new Scope(UUID.randomUUID().toString(), UUID.randomUUID().toString(), settings.dimension(),
                UUID.randomUUID().toString(), order.id(), body.getUUID().toString(),
                UUID.randomUUID().toString(), UUID.randomUUID().toString(), declared.item());
        var permit = new Permit(body,settings);
        try {
            var next = new MineAiDeliveryChestLane(body,owner,chest,activeMachine.tile(),order,scope,target,permit::current,declared.exhibit());
            if (!next.current() || (!declared.feed().isEmpty() && !next.configureFeed(declared.feed()))) return null;
            var accepted = next.submit(order);
            // Do not reserve the lane on a refusal or a missing actual count.
            if (accepted.quantity() == null) return accepted;
            Lifecycle.ensureListener();
            if (old != null) release(server);
            if (!DeliveryOrderApi.bind(body,next)) return null;
            LIVE.put(server,new Entry(body,order,permit,next));
            return accepted;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static synchronized void release(MinecraftServer server) {
        var entry = LIVE.remove(server);
        if (entry == null) return;
        entry.permit().active = false;
        DeliveryOrderApi.unbind(entry.body(),entry.lane());
    }

    private static final class Lifecycle {
        static { NeoForge.EVENT_BUS.addListener(Lifecycle::stopped); }
        static void ensureListener() {}
        private static void stopped(ServerStoppedEvent event) { release(event.getServer()); }
    }
}
