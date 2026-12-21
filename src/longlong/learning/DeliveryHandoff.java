package longlong.learning;

import java.util.Optional;
import longlong.worksite.Policy;

/**
 * Reconcile a single delivery task on the logical server thread. This consumes only
 * trusted, current native observations; it has no game access or authority to move items.
 * Do not construct observations or transfer receipts from model arguments.
 */
public final class DeliveryHandoff {
    public enum Phase { IDLE, IN_FLIGHT, BLOCKED, UNKNOWN }
    public enum Next { RECHECK, GOAL_MET, FINISHED, TAKE_READY, WAIT_IN_FLIGHT, WAIT_BLOCKED, PLAN_FRESH_BATCH }

    /** Session-unique IDs from the host; binds a specific chest, machine, companion and permission. */
    public record Scope(String launch, String world, String dimension, String lease, String task,
                        String companion, String chest, String machine, String item) {
        private boolean valid() {
            return present(launch) && present(world) && Policy.registryId(dimension) && present(lease)
                    && present(task) && present(companion) && present(chest) && present(machine)
                    && Policy.registryId(item);
        }
    }

    /** A host snapshot in one server tick. Counts cover only the task's exact item variant. */
    public record Observation(Scope scope, long sequence, long tick, boolean permitted,
                              int chestStock, int readyOutput, Phase phase) {}

    /**
     * Receipt for one actual companion-to-chest move spanning two consecutive accepted samples.
     * The host must witness the exclusive mutation and bind the exact stacks being moved.
     * A production trial is optional and only follows the same items through that exclusive path.
     */
    public record Transfer(Scope scope, long beforeSequence, long afterSequence, int quantity,
                           boolean exclusive, MachineTrialEvidence.Trial sameStackTrial) {}

    public record Stock(int present, int remaining, int readyOutput, int collectAtMost) {}
    public record Change(int companionDeposited, int companionProducedAndDeposited, int unattributedDelta) {}
    public record Decision(Next next, Optional<Stock> stock, Change change,
                           long companionDepositedTotal, long companionProducedAndDepositedTotal) {}

    private static final Change NO_CHANGE = new Change(0, 0, 0);
    private static final Decision RECHECK = new Decision(Next.RECHECK, Optional.empty(), NO_CHANGE, 0, 0);
    private static final Decision FINISHED = new Decision(Next.FINISHED, Optional.empty(), NO_CHANGE, 0, 0);
    private final Scope scope;
    private final int target;
    private Observation previous;
    private long highSequence = -1;
    private long highTick = -1;
    private long baselineTick = -1;
    private long lastCreditedProductionTick = -1;
    private long deposits;
    private long produced;
    private boolean finished;

    public DeliveryHandoff(Scope scope, int target) {
        if (scope == null || !scope.valid() || target <= 0) {
            throw new IllegalArgumentException("invalid delivery target");
        }
        this.scope = scope;
        this.target = target;
    }

    /** Read back the box each time; reservations, queued inputs and forecasts are never delivery. */
    public Decision observe(Observation now, Transfer receipt, long serverTick) {
        if (finished) return FINISHED;
        if (now == null || !scope.equals(now.scope) || serverTick < 0 || now.tick != serverTick
                || now.tick < highTick || now.sequence <= highSequence) return recheck();
        highSequence = now.sequence;
        highTick = now.tick;
        if (!now.permitted || now.chestStock < 0 || now.readyOutput < 0 || now.phase == null
                || (now.phase == Phase.UNKNOWN && now.readyOutput != 0)) return recheck();

        if (baselineTick < 0) baselineTick = now.tick;
        Change change = reconcile(now, receipt);
        previous = now;
        int remaining = Math.max(0, target - now.chestStock);
        Next next;
        int collect = 0;
        if (remaining == 0) {
            next = Next.GOAL_MET;
            finished = true;
            previous = null;
        } else if (now.readyOutput > 0) {
            next = Next.TAKE_READY;
            collect = Math.min(remaining, now.readyOutput);
        } else next = switch (now.phase) {
            case IN_FLIGHT -> Next.WAIT_IN_FLIGHT;
            case BLOCKED -> Next.WAIT_BLOCKED;
            case IDLE -> Next.PLAN_FRESH_BATCH;
            case UNKNOWN -> Next.RECHECK;
        };
        return new Decision(next,
                Optional.of(new Stock(now.chestStock, remaining, now.readyOutput, collect)),
                change, deposits, produced);
    }

    private Decision recheck() {
        // No attribution across a gap in authorised observations; re-read for a new baseline.
        previous = null;
        baselineTick = -1;
        return RECHECK;
    }

    private Change reconcile(Observation now, Transfer receipt) {
        if (previous == null) return NO_CHANGE;
        int delta = now.chestStock - previous.chestStock;
        if (receipt == null || !scope.equals(receipt.scope) || !receipt.exclusive
                || receipt.beforeSequence != previous.sequence || receipt.afterSequence != now.sequence
                || receipt.quantity <= 0 || receipt.quantity != delta) {
            return new Change(0, 0, delta);
        }
        int made = verifiedOutput(receipt, now.tick);
        deposits += receipt.quantity;
        produced += made;
        return new Change(receipt.quantity, made, 0);
    }

    private int verifiedOutput(Transfer receipt, long tick) {
        var trial = receipt.sameStackTrial;
        if (MachineTrialEvidence.verify(trial, null).state() != MachineTrialEvidence.State.RECONCILED) return 0;
        var cycle = trial.recipe().stamp();
        var recipient = trial.delivery().stamp();
        var identity = cycle.scope();
        if (!scope.launch.equals(identity.launch()) || !scope.world.equals(identity.world())
                || !scope.dimension.equals(identity.dimension()) || !scope.machine.equals(identity.instance())
                || !scope.companion.equals(identity.recipient()) || !scope.item.equals(trial.recipe().definition().output())
                || trial.recipe().definition().produce() != receipt.quantity || cycle.tick() < baselineTick
                || recipient.tick() > tick || recipient.tick() <= lastCreditedProductionTick) return 0;
        lastCreditedProductionTick = recipient.tick();
        return receipt.quantity;
    }

    private static boolean present(String id) {
        return id != null && !id.isBlank() && id.length() <= 128;
    }
}
