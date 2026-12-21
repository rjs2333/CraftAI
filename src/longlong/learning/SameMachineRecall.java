package longlong.learning;

import java.util.Optional;
import static longlong.learning.MachineTrialEvidence.*;

/**
 * One bounded, process-local clue earned from a reconciled trial. A trusted adapter must
 * supply current machine identity, reload epoch and power together, never values supplied
 * by the model. A clue only skips a recipe search; it is never authority to take an action.
 */
public final class SameMachineRecall {
    private final long maxAgeTicks;
    private Hint hint;

    private record Hint(Stamp observed, Definition definition) {}

    public enum Next { CHECK_RECIPE, CHECK_DEVICE, WAIT_FOR_POWER, REUSE_RECIPE }

    public record Query(String recipeId, String operation, String input) {}

    /** Identity, epoch, tick and power are one read from the same qualified device. */
    public record CurrentDevice(Stamp stamp, Power power) {}

    public record Decision(Next next, Optional<Definition> definition) {
        private static Decision require(Next next) { return new Decision(next, Optional.empty()); }
    }

    /** A zero or negative age would reduce this path to a misleading replay of a receipt. */
    public SameMachineRecall(long maxAgeTicks) {
        if (maxAgeTicks <= 0) throw new IllegalArgumentException("positive recall window required");
        this.maxAgeTicks = maxAgeTicks;
    }

    /**
     * Accept only a reconciled trial under the actual current loading context. The caller
     * passes a fresh observation not derived from the trial's stored receipts.
     */
    public boolean learn(Trial trial, Stamp current, long nowTick) {
        if (!currentStamp(current, nowTick) || verify(trial, null).state() != State.RECONCILED) {
            return false;
        }
        var observed = trial.delivery().stamp();
        if (!sameMachineContext(observed, current) || observed.tick() > nowTick
                || nowTick - observed.tick() > maxAgeTicks
                || (hint != null && sameMachineContext(hint.observed, observed)
                    && hint.observed.tick() >= observed.tick())) {
            return false;
        }
        hint = new Hint(observed, trial.recipe().definition());
        return true;
    }

    /** Check once against a current same-device observation before reusing an exact recipe. */
    public Decision check(Query query, CurrentDevice observed, long nowTick) {
        if (observed == null || !currentStamp(observed.stamp, nowTick)) {
            return Decision.require(Next.CHECK_DEVICE);
        }
        Stamp current = observed.stamp;
        if (hint == null || !sameMachineContext(hint.observed, current)
                || nowTick <= hint.observed.tick() || nowTick - hint.observed.tick() > maxAgeTicks
                || !matches(hint.definition, query)) {
            return Decision.require(Next.CHECK_RECIPE);
        }
        if (observed.power == Power.OFF) return Decision.require(Next.WAIT_FOR_POWER);
        if (observed.power != Power.ON) return Decision.require(Next.CHECK_DEVICE);
        return new Decision(Next.REUSE_RECIPE, Optional.of(hint.definition));
    }

    private static boolean currentStamp(Stamp observed, long nowTick) {
        return nowTick >= 0 && observed != null && observed.tick() == nowTick
                && observed.scope() != null && observed.scope().valid() && observed.recipeEpoch() >= 0;
    }

    private static boolean matches(Definition d, Query q) {
        return q != null && d.id().equals(q.recipeId) && d.operation().equals(q.operation)
                && d.input().equals(q.input);
    }

    private static boolean sameMachineContext(Stamp a, Stamp b) {
        var x = a.scope();
        var y = b.scope();
        // A subsequent attempt gets a new trial ID; all actual environment identities must remain.
        return a.recipeEpoch() == b.recipeEpoch() && x.launch().equals(y.launch())
                && x.world().equals(y.world()) && x.dimension().equals(y.dimension())
                && x.at().equals(y.at()) && x.block().equals(y.block())
                && x.instance().equals(y.instance()) && x.recipient().equals(y.recipient());
    }
}
