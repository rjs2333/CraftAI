package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.ServerCall;
import longlong.ledger.OwnBag;
import longlong.ledger.BagTarget;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.storage.LevelResource;
import java.io.IOException;
import java.util.ArrayList;

public final class OwnBagApi {
    private OwnBagApi() {}

    public record Item(@Doc("Exact registry id. The source is always your own main inventory.") String id) {}
    public record BagResult(@Doc("observed, historical, unknown, invalid_item or unavailable.") String status,
                            @Doc("Quantity. A negative value means no authorized measurement.") long quantity,
                            @Doc("Time of this observation in ticks. Negative if unavailable.") long observedTick) {}

    public record GapRequest(@Doc("Exact registry id, e.g. minecraft:iron_ingot.") String id,
                             @Doc("Desired number in your own main inventory and hotbar, from 1 to 36000000.") int target) {}
    public record GapResult(@Doc("observed, invalid_target, invalid_item, unknown or unavailable.") String status,
                            @Doc("Fresh quantity; -1 if not measured.") long quantity,
                            @Doc("Requested target quantity.") int target,
                            @Doc("Additional items needed, zero if enough; -1 if not known.") long shortfall,
                            @Doc("Fresh observation tick; -1 if unavailable.") long observedTick) {}

    static GapResult gapFrom(BagResult bag, int target) {
        if (!BagTarget.valid(target)) return new GapResult("invalid_target", -1, target, -1, -1);
        if (!bag.status().equals("observed")) {
            String status = bag.status().equals("historical") ? "unknown" : bag.status();
            return new GapResult(status, -1, target, -1, -1);
        }
        long gap = BagTarget.shortfall(bag.quantity(), target);
        if (gap < 0 || bag.observedTick() < 0) return new GapResult("unknown", -1, target, -1, -1);
        return new GapResult("observed", bag.quantity(), target, gap, bag.observedTick());
    }

    @Fn("Check your own current main inventory and hotbar against a target count. Does not collect or move items; never estimates from history.")
    @Example("return workshop.bag.gap(\"minecraft:iron_ingot\", 32)")
    public static GapResult gap(ServerCall call, GapRequest request) {
        if (call.isReplay()) return new GapResult("unavailable", -1, request.target(), -1, -1);
        if (!BagTarget.valid(request.target())) return new GapResult("invalid_target", -1, request.target(), -1, -1);
        var id = request.id();
        if (!Policy.registryId(id) || !BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(id)))
            return new GapResult("invalid_item", -1, request.target(), -1, -1);
        return gapFrom(query(call.her(), id, true), request.target());
    }

    static BagResult query(NumenPlayer body, String id, boolean refresh) {
        var settings = Observer.authorized(body, Feature.INVENTORY);
        if (settings == null || !settings.bag()) return new BagResult("unavailable", -1, -1);
        if (!Policy.registryId(id)) return new BagResult("invalid_item", -1, -1);
        boolean keepHistory = WorkshopConfig.enabled(Feature.LEARNING);
        if (!keepHistory) {
            if (!refresh) return new BagResult("unavailable", -1, -1);
            var location = ResourceLocation.parse(id);
            long quantity = body.getInventory().items.stream().filter(stack -> !stack.isEmpty()
                    && location.equals(BuiltInRegistries.ITEM.getKey(stack.getItem())))
                    .mapToLong(stack -> stack.getCount()).sum();
            return new BagResult("observed", quantity, body.serverLevel().getGameTime());
        }
        try {
            var level = body.serverLevel();
            var bag = new OwnBag(level.getServer().getWorldPath(LevelResource.ROOT), settings.owner(), body.getUUID());
            OwnBag.Snapshot snapshot;
            if (refresh) {
                var stacks = new ArrayList<Policy.Stack>();
                for (var stack : body.getInventory().items) {
                    if (!stack.isEmpty()) stacks.add(new Policy.Stack(
                            BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount()));
                }
                snapshot = bag.record(level.getGameTime(), stacks);
            } else {
                snapshot = bag.history().orElse(null);
            }
            if (snapshot == null || snapshot.tick() > level.getGameTime()) return new BagResult("unknown", -1, -1);
            return new BagResult(refresh ? "observed" : "historical", snapshot.items().getOrDefault(id, 0L),
                    snapshot.tick());
        } catch (IOException | IllegalArgumentException failure) {
            return new BagResult("unavailable", -1, -1);
        }
    }

    @Fn("Observe your own main inventory and hotbar, save a snapshot, and return this item's current count.")
    @Example("return workshop.bag.verify(\"example:item\")")
    public static BagResult verify(ServerCall call, Item item) {
        return call.isReplay() ? new BagResult("unavailable", -1, -1) : query(call.her(), item.id(), true);
    }

    @Fn("Search your last approved bag observation. Check it again before relying on it.")
    @Example("return workshop.bag.lookup(\"example:item\")")
    public static BagResult lookup(ServerCall call, Item item) {
        return call.isReplay() ? new BagResult("unavailable", -1, -1) : query(call.her(), item.id(), false);
    }
}
