package longlong.worksite;

import java.util.HashSet;
import java.util.Set;
import longlong.learning.DeliveryHandoff;
import static longlong.learning.DeliveryHandoff.*;

/**
 * A single trusted, process-local delivery lane. All entry points belong to one server thread.
 * An authenticated native host owns this object; raw Lua/model/HTTP arguments never create one.
 */
final class DeliveryOrderService {
    private static final int CAP = 36_000_000;
    private static final int MAX_ACTIONS = 16;
    private final Order approved;
    private final Scope scope;
    private final Lane nativeLane;
    private final DeliveryHandoff handoff;
    private long sequence;
    private boolean submitted;
    private final Set<String> dispatched = new HashSet<>();
    private boolean uncertain;
    private Integer completedStock;
    private String stopReason = "";
    private Long credited;
    private Long unattributed;

    record Order(String id, Policy.Cell box, String itemId, int target) {}
    record Receipt(String id, String state, String itemId, Integer quantity, Integer remaining,
                   Long companionDeposited, Long unattributedDelta, String reason) {}
    record Frame(long tick, int stock, int ready, Phase phase) {}

    /**
     * Native adapter must reaffirm actor/world/chest/lease identity on each invocation.
     * Before and after must bracket that one actual move on the current logical-server turn.
     * attribution is positive only if the adapter witnessed the exact exclusive movement.
     */
    interface Lane {
        boolean current();
        Frame read();
        Move depositAtMost(int limit);
        /** Optional native observer for a new verified crossing, never a historical status read. */
        default void completed(Completion evidence) {}
    }
    record Completion(Order order, Frame before, Frame after, Receipt receipt) {}
    record Move(Frame before, Frame after, int attribution) {}

    DeliveryOrderService(Order approved, Scope scope, Lane nativeLane) {
        if (!valid(approved) || scope == null || !approved.id.equals(scope.task())
                || !approved.itemId.equals(scope.item()) || nativeLane == null)
            throw new IllegalArgumentException("invalid delivery lane");
        this.approved = approved;
        this.scope = scope;
        this.nativeLane = nativeLane;
        this.handoff = new DeliveryHandoff(scope, approved.target);
    }

    Receipt submit(Order requested) {
        if (!approved.equals(requested) || !nativeLane.current()) return unknown(requested, "unavailable");
        submitted = true;
        return status(requested);
    }

    Receipt status(Order requested) {
        if (!approved.equals(requested) || !nativeLane.current()) return unknown(requested, "unavailable");
        if (!submitted) return unknown(requested, "not_found");
        if (completedStock != null) return receipt("completed", completedStock, "completion_readback");
        return observe(nativeLane.read(), null, stopReason);
    }

    boolean canContinue(Order requested) {
        return submitted && approved.equals(requested) && completedStock == null && !uncertain;
    }

    boolean canAdvance(Order requested, String action) {
        return canContinue(requested) && validId(action)
                && dispatched.size() < MAX_ACTIONS && !dispatched.contains(action);
    }

    /** One native action ID may dispatch once; a verified partial does not close the order. */
    Receipt advance(Order requested, String action) {
        if (!submitted || !approved.equals(requested) || !nativeLane.current())
            return unknown(requested, "unavailable");
        if (completedStock != null) return receipt("completed", completedStock, "completion_readback");
        if (!canAdvance(requested, action)) return status(requested);
        var now = nativeLane.read();
        var current = observe(now, null, "");
        if (current.quantity == null || completedStock != null) return current;
        // Mark ownership before invoking the native step. A lost call cannot auto-repeat.
        dispatched.add(action);
        uncertain = true;
        var result = nativeLane.depositAtMost(approved.target - now.stock);
        if (result == null || !nativeLane.current()) {
            stopReason = "deposit_unconfirmed";
            return unknown(requested, "unavailable");
        }
        var before = result.before;
        var after = result.after;
        if (!valid(before) || !valid(after) || before.tick != now.tick || after.tick != before.tick) {
            stopReason = "deposit_unconfirmed";
            return unknown(requested, "unavailable");
        }
        uncertain = false;
        var beforeDecision = observe(before, null, "");
        if (beforeDecision.quantity == null) return unknown(requested, "unavailable");
        if (completedStock != null) return beforeDecision;
        int n = result.attribution;
        Transfer transfer = n > 0 && n <= approved.target - before.stock && after.stock - before.stock == n
                ? new Transfer(scope, sequence, sequence + 1, n, true, null) : null;
        stopReason = after.stock > before.stock ? "single_deposit_done" : "no_confirmed_deposit";
        var finalized=observe(after, transfer, stopReason);
        if ("completed".equals(finalized.state()) && before.stock() < approved.target()
                && after.stock() >= approved.target()) {
            // A display reward must not affect the already settled native order.
            try { nativeLane.completed(new Completion(approved,before,after,finalized)); }
            catch (RuntimeException unavailable) {}
        }
        return finalized;
    }

    private Receipt observe(Frame frame, Transfer transfer, String reason) {
        if (!valid(frame)) return unknown(approved, "unavailable");
        var d = handoff.observe(new Observation(scope, ++sequence, frame.tick, true, frame.stock, frame.ready, frame.phase),
                transfer, frame.tick);
        if (d.stock().isEmpty()) return unknown(approved, "unavailable");
        if (d.change().companionDeposited() > 0) credited = d.companionDepositedTotal();
        if (d.change().unattributedDelta() != 0) {
            long next = (unattributed == null ? 0 : unattributed) + d.change().unattributedDelta();
            unattributed = Math.abs(next) <= CAP ? next : null;
        }
        if (d.next() == Next.GOAL_MET) {
            completedStock = frame.stock;
            return receipt("completed", frame.stock, "completion_readback");
        }
        String state = !reason.isEmpty() ? "blocked" : switch (d.next()) {
            case WAIT_IN_FLIGHT -> "waiting_in_flight";
            case WAIT_BLOCKED, RECHECK -> "blocked";
            default -> "working";
        };
        return receipt(state, frame.stock, reason.isEmpty() && d.next() == Next.RECHECK ? "machine_unknown" : reason);
    }

    private Receipt receipt(String state, int stock, String reason) {
        return new Receipt(approved.id, state, approved.itemId, stock, Math.max(0, approved.target - stock),
                credited, unattributed, reason);
    }

    private static Receipt unknown(Order request, String state) {
        return new Receipt(request != null && validId(request.id) ? request.id : "", state,
                null, null, null, null, null, "");
    }

    private static boolean valid(Frame f) {
        return f != null && f.tick >= 0 && f.stock >= 0 && f.stock <= CAP && f.ready >= 0
                && f.phase != null && (f.phase != Phase.UNKNOWN || f.ready == 0);
    }

    private static boolean valid(Order r) {
        return r != null && validId(r.id) && r.box != null && Policy.registryId(r.itemId)
                && r.target > 0 && r.target <= CAP;
    }

    private static boolean validId(String s) { return s != null && s.matches("[a-f0-9]{64}"); }
}
