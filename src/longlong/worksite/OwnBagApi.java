package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.ServerCall;
import longlong.ledger.OwnBag;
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

    static BagResult query(NumenPlayer body, String id, boolean refresh) {
        var settings = Observer.authorized(body);
        if (settings == null || !settings.bag()) return new BagResult("unavailable", -1, -1);
        if (!Policy.registryId(id)) return new BagResult("invalid_item", -1, -1);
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
