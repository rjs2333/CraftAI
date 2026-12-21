package longlong.learning;

import java.util.Optional;
import static longlong.learning.MachineTrialEvidence.*;

/** Read-only per-batch evidence. None of these results starts, advances or reserves a machine. */
public final class ProductionBatchTiming {
    private ProductionBatchTiming() {}

    /**
     * Three host-confirmed action times. TAKE confirms the product was already ready, but not
     * the first moment it was ready. Box delta is the exclusive deposit, not the final total.
     */
    public record ConfirmedActions(long feedTick, long takeTick, long depositTick,
                                   int feedQuantity, int takeQuantity, int boxDelta) {}

    /** Exact native processing start and completion edges, with uninterrupted operating tick evidence. */
    public record NativeCycle(Scope scope, long recipeEpoch, Definition definition, long processingStartTick,
                              long processingEndTick, int operatingTicks, int produced) {}

    /** Rate always preserves units and denominator; never convert game ticks to wall seconds here. */
    public record Rate(int pieces, long ticks) {}
    public record Timing(int producedAndDeposited, long feedToConfirmedTakeTicks, long feedToDepositTicks,
                         Rate observedTakeRate, Rate observedDeliveryRate, Optional<Rate> nativeMachineRate) {}

    /**
     * Replay an already graded action sequence (e.g. an independent QA artifact).
     * This cannot prove a native cycle, or be used as a live order planner's input.
     */
    public static Optional<Timing> fromConfirmedActions(ConfirmedActions actions) {
        return project(actions,Optional.empty());
    }

    /**
     * Live planner entry. The caller has an independently attributed deposit of this same stack;
     * the trial itself must still pass the P0 evidence contract. Optional native-only rate cannot
     * be obtained from the observed feed/take/deposit stamps alone.
     */
    public static Optional<Timing> fromTrial(Trial trial, long confirmedDepositTick, NativeCycle cycle) {
        if (verify(trial,null).state()!=State.RECONCILED) return Optional.empty();
        var recipe=trial.recipe().definition();
        long feed=trial.insert().stamp().tick(), taken=trial.delivery().stamp().tick();
        var actions=new ConfirmedActions(feed,taken,confirmedDepositTick,
                recipe.consume(),recipe.produce(),recipe.produce());
        var identity=trial.recipe().stamp();
        Optional<Rate> nativeRate=Optional.empty();
        if (cycle!=null && identity.scope().equals(cycle.scope()) && identity.recipeEpoch()==cycle.recipeEpoch()
                && recipe.equals(cycle.definition()) && cycle.processingStartTick()>=feed
                && cycle.processingEndTick()<=trial.after().stamp().tick()
                && cycle.processingEndTick()>cycle.processingStartTick() && cycle.produced()==recipe.produce()) {
            var elapsed=cycle.processingEndTick()-cycle.processingStartTick();
            if (elapsed==cycle.operatingTicks()) nativeRate=Optional.of(new Rate(cycle.produced(),elapsed));
        }
        return project(actions,nativeRate);
    }

    private static Optional<Timing> project(ConfirmedActions a,Optional<Rate> nativeRate) {
        if (a==null || a.feedTick()<0 || a.takeTick()<=a.feedTick() || a.depositTick()<a.takeTick()
                || a.feedQuantity()<=0 || a.takeQuantity()<=0 || a.boxDelta()!=a.takeQuantity()) return Optional.empty();
        long take=a.takeTick()-a.feedTick(), deposit=a.depositTick()-a.feedTick();
        return Optional.of(new Timing(a.boxDelta(),take,deposit,
                new Rate(a.takeQuantity(),take),new Rate(a.boxDelta(),deposit),nativeRate));
    }
}
