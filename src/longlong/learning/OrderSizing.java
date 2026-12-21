package longlong.learning;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import static longlong.learning.DeliveryHandoff.*;
import static longlong.learning.MachineTrialEvidence.*;

/** Compare one existing machine, one measured correction, and one additional machine.
 *  This is deterministic advice in game ticks, never a reservation, game write, or delivery receipt.
 *  Measurements and capacity bounds must come from the trusted host, not the model.
 */
public final class OrderSizing {
    private OrderSizing() {}
    private static final long MAX_AGE = 12_000;
    private static final int MAX_SAMPLES = 6;

    public enum Choice { RECHECK, GOAL_MET, DELIVER_READY, FINISH_IN_FLIGHT, MEASURE_SMALL_BATCH,
                         DIAGNOSE_STALL, KEEP_EXISTING, REPAIR_BOTTLENECK, ADD_MACHINE }
    public enum Bottleneck { POWER, INPUT_FEED, OUTPUT_PATH }

    /** Current effective recipe is reread by the host; a cached recipe ID alone is insufficient. */
    public record Current(DeliveryHandoff.Scope scope, int target, long tick, long recipeEpoch,
                          Definition recipe, Observation boxAndMachine) {}

    /** One complete, reconciled batch plus the exclusive transfer into the order's actual box. */
    public record Batch(Trial trial, Observation beforeDeposit, Observation afterDeposit, Transfer deposit) {}
    public record Repair(Bottleneck identifiedCause, long setupTicks, List<Batch> measuredAfter) {}

    /** Sustained line limits, expressed in finished-output-equivalent pieces per elapsed game ticks. */
    public record Rate(int pieces, long ticks) {}
    public record SharedLimits(Rate power, Rate feed, Rate output) {}
    public record Expansion(long setupTicks, boolean verifiedLayoutAndRoute, List<Batch> addedLane, SharedLimits shared) {}

    public record Estimate(Choice choice, long ticks, long setupTicks, int batches, int measuredSamples) {}
    public record Decision(Choice choice, int remaining, int collectAtMost, List<Estimate> estimates) {}
    private record Lane(String machine, long batchTicks, long firstTick, long lastTick, int samples) {}

    public static Decision decide(Current current, List<Batch> existing, Repair repair, Expansion expansion) {
        if (current == null || current.scope == null || current.target <= 0 || current.tick < 0
                || !validScope(current.scope) || !live(current)) return out(Choice.RECHECK,-1,0);
        var snapshot = current.boxAndMachine;
        int remaining = Math.max(0,current.target-snapshot.chestStock());
        if (remaining == 0) return out(Choice.GOAL_MET,0,0);
        if (snapshot.readyOutput() > 0) return out(Choice.DELIVER_READY,remaining,Math.min(remaining,snapshot.readyOutput()));
        if (snapshot.phase() == Phase.IN_FLIGHT) return out(Choice.FINISH_IN_FLIGHT,remaining,0);
        if (snapshot.phase() == Phase.UNKNOWN) return out(Choice.RECHECK,remaining,0);
        if (current.recipe == null || !current.recipe.valid() || current.recipeEpoch < 0
                || !current.scope.item().equals(current.recipe.output())) return out(Choice.RECHECK,remaining,0);

        var normal = lane(current, existing, current.scope.machine());
        int batches = (int)ceil(remaining,current.recipe.produce());
        var options = new ArrayList<Estimate>();
        if (snapshot.phase() == Phase.IDLE && normal.isPresent()) {
            var n = normal.get();
            options.add(new Estimate(Choice.KEEP_EXISTING,n.batchTicks*batches,0,batches,n.samples));
        }
        if (repair != null && repair.identifiedCause != null && setupOk(repair.setupTicks)) {
            lane(current,repair.measuredAfter,current.scope.machine()).ifPresent(after -> {
                // A treatment claim is prospective; demand an actual after-run distinct from the baseline.
                boolean improved = normal.map(n -> after.firstTick>n.lastTick && after.batchTicks<n.batchTicks)
                                         .orElse(snapshot.phase()==Phase.BLOCKED);
                if (improved) options.add(new Estimate(Choice.REPAIR_BOTTLENECK,
                        repair.setupTicks+after.batchTicks*batches,repair.setupTicks,batches,after.samples));
            });
        }
        if (snapshot.phase() == Phase.IDLE && normal.isPresent() && expansion != null
                && setupOk(expansion.setupTicks) && expansion.verifiedLayoutAndRoute
                && limitsOk(expansion.shared)) {
            var n = normal.get();
            lane(current,expansion.addedLane,null).filter(add -> !n.machine.equals(add.machine)).ifPresent(add -> {
                long machineTicks = parallel(n.batchTicks,add.batchTicks,batches);
                long plannedOutput = (long)batches*current.recipe.produce();
                var s=expansion.shared;
                long sharedTicks = Math.max(rateTicks(plannedOutput,s.power),Math.max(rateTicks(plannedOutput,s.feed),
                                                                                     rateTicks(plannedOutput,s.output)));
                options.add(new Estimate(Choice.ADD_MACHINE,expansion.setupTicks+Math.max(machineTicks,sharedTicks),
                                         expansion.setupTicks,batches,n.samples+add.samples));
            });
        }
        if (options.isEmpty()) return out(snapshot.phase() == Phase.BLOCKED
                ? Choice.DIAGNOSE_STALL : Choice.MEASURE_SMALL_BATCH,remaining,0);
        // Exact ties favor fewer changes: existing, then repairing familiar equipment, then adding a new machine.
        var best = options.stream().min(java.util.Comparator.comparingLong(Estimate::ticks)
                .thenComparingInt(e -> e.choice().ordinal())).orElseThrow();
        return new Decision(best.choice,remaining,0,List.copyOf(options));
    }

    private static Decision out(Choice choice,int remaining,int collect) {
        return new Decision(choice,remaining,collect,List.of());
    }

    private static boolean live(Current c) {
        var s=c.boxAndMachine;
        return s != null && c.scope.equals(s.scope()) && s.permitted() && s.sequence()>=0 && s.tick()==c.tick
                && s.chestStock()>=0 && s.readyOutput()>=0 && s.phase()!=null
                && (s.phase()!=Phase.UNKNOWN || s.readyOutput()==0);
    }

    private static Optional<Lane> lane(Current c,List<Batch> batches,String exactMachine) {
        if (batches == null || batches.isEmpty() || batches.size()>MAX_SAMPLES) return Optional.empty();
        String machine=exactMachine;
        long slowest=0, first=-1, last=-1;
        var cycleIds=new java.util.HashSet<String>();
        // Samples are supplied in tick order; a repeated or overlapping batch must not count twice.
        for (var b:batches) {
            if (b==null || b.beforeDeposit==null || b.afterDeposit==null || b.deposit==null) return Optional.empty();
            var timing=ProductionBatchTiming.fromTrial(b.trial,b.afterDeposit.tick(),null);
            if (timing.isEmpty() || !c.recipe.equals(b.trial.recipe().definition())) return Optional.empty();
            var spec=b.trial.recipe().stamp();
            var t=spec.scope();
            var from=b.beforeDeposit;
            var to=b.afterDeposit;
            var sent=b.deposit;
            var s=from.scope();
            if (!validScope(s)||!s.equals(to.scope())||!s.equals(sent.scope())||!sameDelivery(c.scope,s)
                    || !s.machine().equals(t.instance()) || !s.launch().equals(t.launch()) || !s.world().equals(t.world())
                    || !s.dimension().equals(t.dimension()) || !s.companion().equals(t.recipient())
                    || spec.recipeEpoch()!=c.recipeEpoch || !cycleIds.add(t.trial())) return Optional.empty();
            if (machine==null) machine=s.machine();
            long opened=spec.tick();
            long credited=to.tick();
            if (!machine.equals(s.machine()) || opened<=last || credited>c.tick || c.tick-opened>MAX_AGE
                    || from.tick()<b.trial.delivery().stamp().tick() || from.tick()>credited
                    || !from.permitted()||!to.permitted()||from.sequence()<0||from.sequence()==Long.MAX_VALUE
                    || from.sequence()+1!=to.sequence() || !sent.exclusive() || sent.beforeSequence()!=from.sequence()
                    || sent.afterSequence()!=to.sequence() || !b.trial.equals(sent.sameStackTrial())
                    || from.chestStock()<0 || (long)to.chestStock()-from.chestStock()!=c.recipe.produce()
                    || sent.quantity()!=c.recipe.produce()) return Optional.empty();
            if (first<0) first=opened;
            last=credited;
            // A customer ETA uses credited delivery latency, not a native-only operating rate.
            slowest=Math.max(slowest,timing.orElseThrow().feedToDepositTicks());
        }
        return Optional.of(new Lane(machine,slowest,first,last,batches.size()));
    }

    private static boolean validScope(DeliveryHandoff.Scope s) {
        return s!=null && present(s.launch()) && present(s.world()) && present(s.lease()) && present(s.task())
                && present(s.companion()) && present(s.chest()) && present(s.machine())
                && longlong.worksite.Policy.registryId(s.dimension()) && longlong.worksite.Policy.registryId(s.item());
    }
    private static boolean sameDelivery(DeliveryHandoff.Scope a,DeliveryHandoff.Scope b) {
        return a.launch().equals(b.launch()) && a.world().equals(b.world()) && a.dimension().equals(b.dimension())
                && a.lease().equals(b.lease()) && a.companion().equals(b.companion())
                && a.chest().equals(b.chest()) && a.item().equals(b.item());
    }
    private static boolean present(String s){return s!=null&&!s.isBlank()&&s.length()<=128;}
    private static boolean setupOk(long ticks){return ticks>0&&ticks<=MAX_AGE;}
    private static boolean good(Rate r){return r!=null&&r.pieces>0&&r.ticks>0&&r.ticks<=MAX_AGE;}
    private static boolean limitsOk(SharedLimits l){return l!=null&&good(l.power)&&good(l.feed)&&good(l.output);}

    // All products come from int quantities and bounded windows: below 2^31 * 12,000.
    private static long rateTicks(long n,Rate r){return ceil(n*r.ticks,r.pieces);}
    private static long ceil(long n,long d){return n/d+(n%d==0?0:1);}

    /** Earliest tick with enough complete batches; no fractional pieces or blended-speed rounding. */
    private static long parallel(long a,long b,int batches) {
        long lo=0,hi=Math.min(a,b)*batches;
        while(lo<hi){
            long mid=lo+(hi-lo)/2;
            if(mid/a+mid/b>=batches) hi=mid;
            else lo=mid+1;
        }
        return lo;
    }
}
