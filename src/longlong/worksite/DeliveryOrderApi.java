package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.Pending;
import com.dwinovo.numen.sdk.ServerCall;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;
import static longlong.worksite.DeliveryOrderService.*;

/** Narrow native command surface; unbound by default, with no ability to grant itself a lane. */
public final class DeliveryOrderApi {
    private static final Map<NumenPlayer, WeakReference<MineAiDeliveryChestLane>> LANES = new WeakHashMap<>();
    private DeliveryOrderApi() {}

    /** A trusted client/server owner host must maintain the live lane and its revocable permit. */
    static synchronized boolean bind(NumenPlayer body, MineAiDeliveryChestLane lane) {
        if (body == null || lane == null || !lane.boundTo(body) || !lane.current()) return false;
        var previous = LANES.get(body);
        var active = previous == null ? null : previous.get();
        if (active != null && active != lane && active.current()) return false;
        LANES.put(body, new WeakReference<>(lane));
        return true;
    }

    static synchronized void unbind(NumenPlayer body, MineAiDeliveryChestLane lane) {
        var current = LANES.get(body);
        if (current != null && current.get() == lane) {
            lane.retire();
            LANES.remove(body);
        }
    }

    public record DeliveryRequest(@Doc("Current desktop order ID, 64 lowercase hexadecimal characters.") String id,
                          @Doc("Previously approved chest X.") int x,
                          @Doc("Previously approved chest Y.") int y,
                          @Doc("Previously approved chest Z.") int z,
                          @Doc("Exact already approved item ID, never a display label.") String item,
                          @Doc("Target total in the chest, not an additional deposit.") int target) {}

    public record PutRequest(@Doc("Current desktop order ID, 64 lowercase hexadecimal characters.") String id,
                             @Doc("Previously approved chest X.") int x,
                             @Doc("Previously approved chest Y.") int y,
                             @Doc("Previously approved chest Z.") int z,
                             @Doc("Exact already approved item ID.") String item,
                             @Doc("Target total in the chest.") int target,
                             @Doc("Stable actual move ID, 64 lowercase hexadecimal characters.") String action_id) {
        DeliveryRequest targetOrder() { return new DeliveryRequest(id, x, y, z, item, target); }
    }

    public record DeliveryResult(@Doc("Original order ID, empty if invalid.") String id,
                         @Doc("working, waiting_in_flight, blocked, completed, not_found or unavailable.") String state,
                         @Doc("Bound item ID or empty when unverified.") String item_id,
                         @Doc("Actual current stock or completed readback; -1 when withheld.") int quantity,
                         @Doc("Shortage on that same readback; -1 when withheld.") int remaining,
                         @Doc("Independently proven companion deposits; -1 if unverified.") long companion_deposited,
                         @Doc("Whether the signed unattributed order delta is known.") boolean unattributed_known,
                         @Doc("Signed unidentified change only when unattributed_known is true.") long unattributed_delta,
                         @Doc("Fixed reason; completion_readback is a past verified completion, not live monitoring.") String reason) {}

    public record MachineDeliveryStep(@Doc("Fixed native machine action outcome.") String status,
                                      @Doc("Whether the original native menu operation was invoked.") boolean issued,
                                      @Doc("Same logical tick of positively read back native movement; -1 unknown.") long tick,
                                      @Doc("Count transferred into or out of the machine; -1 unknown.") int quantity,
                                      @Doc("Licensed machine slot count immediately before; -1 unknown.") int slot_before,
                                      @Doc("Licensed machine slot count immediately after; -1 unknown.") int slot_after,
                                      @Doc("Relevant companion inventory count before; -1 unknown.") int bag_before,
                                      @Doc("Relevant companion inventory count after; -1 unknown.") int bag_after) {}

    @Fn("Feed one native verified iron-dust batch from the companion bag into the already open approved enrichment chamber.")
    @Example("return workshop.delivery.feed('aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',5,64,2,'mekanism:dust_iron',8)")
    @Note("Only an owner-bound and configured live order may act. Reads the current recipe; no repeat or claim of production.")
    public static Pending<MachineDeliveryStep> feed(ServerCall call, DeliveryRequest request) {
        var lane = lane(call);
        return lane == null || !valid(request) ? Pending.of(machineUnavailable())
                : lane.feedFromCurrentMenu(call, order(request)).then(r -> new MachineDeliveryStep(
                        r.status(), r.issued(), r.tick(), r.quantity(), r.inputBefore(), r.inputAfter(), r.bagBefore(), r.bagAfter()));
    }

    @Fn("Take one whole native enrichment output stack into the companion bag on an already bound delivery order.")
    @Example("return workshop.delivery.take('aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',5,64,2,'mekanism:dust_iron',8)")
    @Note("Requires the real current enrichment menu, native TAKE consent and a whole-stack fit. Not production or delivery evidence.")
    public static Pending<MachineDeliveryStep> take(ServerCall call, DeliveryRequest request) {
        var lane = lane(call);
        return lane == null || !valid(request) ? Pending.of(machineUnavailable())
                : lane.takeFromCurrentMenu(call, order(request)).then(r -> new MachineDeliveryStep(
                        r.status(), r.issued(), r.tick(), r.quantity(), r.outputBefore(), r.outputAfter(), r.bagBefore(), r.bagAfter()));
    }

    private static MachineDeliveryStep machineUnavailable() {
        return new MachineDeliveryStep("unavailable", false, -1, 0, -1, -1, -1, -1);
    }

    @Fn("Accept a delivery order at the game owner’s approved station and chest, without moving or crafting.")
    @Note("Unavailable by default. An owner-configured local delivery lane may bind the first matching submit.")
    @Example("return workshop.delivery.submit('aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',5,64,2,'mekanism:dust_iron',8)")
    public static DeliveryResult submit(ServerCall call, DeliveryRequest request) {
        if (call == null || call.isReplay() || call.her() == null || !valid(request)
                || !WorkshopConfig.enabled(WorkshopFeatures.Feature.COOPERATION)) return unavailable(request);
        var receipt = DeliveryOwnerBinding.submit(call,order(request),lane(call));
        return receipt == null ? unavailable(request) : project(receipt);
    }

    @Fn("Read an already bound order's progress. Does not schedule a transfer.")
    @Note("Unidentified changes cannot be attributed to the player or the companion.")
    @Example("return workshop.delivery.status('aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',5,64,2,'mekanism:dust_iron',8)")
    public static DeliveryResult status(ServerCall call, DeliveryRequest request) {
        var lane = lane(call);
        return lane == null || !valid(request) ? unavailable(request) : project(lane.status(order(request)));
    }

    @Fn("DeliveryRequest one native consented deposit from the companion's bag into the already open approved chest.")
    @Note("Only a currently owner-bound order can run. Does not open menus, move the companion, remove from a machine, or craft.")
    @Example("return workshop.delivery.advance('aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',5,64,2,'mekanism:dust_iron',8,'bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb')")
    public static Pending<DeliveryResult> advance(ServerCall call, PutRequest move) {
        var lane = lane(call);
        var request = move == null ? null : move.targetOrder();
        return lane == null || !valid(request) || move.action_id() == null
                || !move.action_id().matches("[a-f0-9]{64}") ? Pending.of(unavailable(request))
                : lane.deliverFromCurrentMenu(call, order(request), move.action_id()).then(DeliveryOrderApi::project);
    }

    private static synchronized MineAiDeliveryChestLane lane(ServerCall call) {
        if (call == null || call.isReplay() || call.her() == null
                || !call.her().serverLevel().getServer().isSameThread()
                || !WorkshopConfig.enabled(WorkshopFeatures.Feature.COOPERATION)) return null;
        var ref = LANES.get(call.her());
        var current = ref == null ? null : ref.get();
        return current != null && current.boundTo(call.her()) && current.current() ? current : null;
    }

    static boolean valid(DeliveryRequest r) {
        return r != null && r.id != null && r.id.matches("[a-f0-9]{64}") && Policy.registryId(r.item)
                && r.target > 0 && r.target <= 36_000_000
                && r.x >= -29_999_984 && r.x <= 29_999_984 && r.z >= -29_999_984 && r.z <= 29_999_984
                && r.y >= -2048 && r.y <= 2047;
    }

    private static Order order(DeliveryRequest r) { return new Order(r.id, new Policy.Cell(r.x, r.y, r.z), r.item, r.target); }

    private static DeliveryResult unavailable(DeliveryRequest r) {
        return new DeliveryResult(r != null && r.id != null && r.id.matches("[a-f0-9]{64}") ? r.id : "",
                "unavailable", "", -1, -1, -1, false, 0, "");
    }

    static DeliveryResult project(Receipt r) {
        return new DeliveryResult(r.id(), r.state(), r.itemId() == null ? "" : r.itemId(),
                r.quantity() == null ? -1 : r.quantity(), r.remaining() == null ? -1 : r.remaining(),
                r.companionDeposited() == null ? -1 : r.companionDeposited(),
                r.unattributedDelta() != null, r.unattributedDelta() == null ? 0 : r.unattributedDelta(), r.reason());
    }
}
