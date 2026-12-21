package longlong.learning;

import longlong.worksite.Policy;

/**
 * Read-only reconciliation of independently trusted single-cycle observations.
 * This never accesses the game, trusts model-supplied measurements, or credits
 * TrialMemory's stock deltas with proving a process. Only a game/test observer
 * should construct receipts; successful reconciliation does not authenticate them.
 */
public final class MachineTrialEvidence {
    private MachineTrialEvidence() {}

    private static final long MAX_TRIAL_TICKS = 2_400;
    public enum RecipeSource { EFFECTIVE_EXACT, UNRESOLVED }
    public enum Power { ON, OFF, UNKNOWN }
    public enum Access { EXCLUSIVE, EXTERNAL_TRANSFER, UNKNOWN }
    public enum Cycle { NATIVE_COMPLETION, NOT_OBSERVED }
    public enum RecipeComparison { NOT_CHECKED, NO_PRIOR, SAME, CHANGED }
    public enum State {
        INCOMPLETE, INVALID_IDENTITY, DIFFERENT_TRIAL, RECIPE_RELOADED, NOT_FRESH,
        RECIPE_UNKNOWN, NOT_CLEAN_BASELINE, UNPOWERED, POWER_UNKNOWN,
        EXTERNAL_TRANSFER, ACCESS_UNKNOWN, INSERT_UNCONFIRMED, CYCLE_UNOBSERVED,
        RESULT_MISMATCH, DELIVERY_UNCONFIRMED, RECONCILED
    }

    /** Observer-issued opaque IDs. Instance changes when the block entity is replaced. */
    public record Scope(String launch, String world, String dimension, String trial,
                        Policy.Cell at, String block, String instance, String recipient) {
        boolean valid() {
            return present(launch) && present(world) && Policy.registryId(dimension) && present(trial)
                    && at != null && Policy.registryId(block) && present(instance) && present(recipient);
        }
    }

    /** Epoch must change on reload, even if the old recipe ID still resolves. */
    public record Stamp(Scope scope, long recipeEpoch, long tick) {}

    /** An exact deterministic recipe for the specified operation and input, not a name/tag guess. */
    public record Definition(String id, String operation, String input, int consume,
                             String output, int produce) {
        boolean valid() {
            return Policy.registryId(id) && Policy.registryId(operation) && Policy.registryId(input)
                    && Policy.registryId(output) && !input.equals(output) && consume > 0 && produce > 0;
        }
    }

    public record Recipe(Stamp stamp, RecipeSource source, Definition definition) {}

    /** Null means unavailable; a verified empty slot is (null, 0). */
    public record Slot(String item, int count) {
        boolean empty() { return item == null && count == 0; }
        boolean has(String id, int quantity) { return id.equals(item) && quantity == count; }
    }

    public record Before(Stamp stamp, Slot input, Slot output, Power power, Access access) {}
    public record Insert(Stamp stamp, Slot observedInput, Access access, boolean accepted) {}
    public record After(Stamp stamp, Slot input, Slot output, Power power, Access access,
                        Cycle cycle, String completedRecipeId, long recipientProductBeforeTake) {}
    public record Delivery(Stamp stamp, Slot outputLeft, Slot taken, Access access,
                           boolean accepted, long recipientProductAfterTake) {}
    public record Trial(Recipe recipe, Before before, Insert insert, After after, Delivery delivery) {}
    public record Result(State state, RecipeComparison recipe) {}

    private static boolean present(String id) {
        return id != null && !id.isBlank() && id.length() <= 128;
    }

    private static Result unverified(State state) {
        return new Result(state, RecipeComparison.NOT_CHECKED);
    }

    /**
     * A recipe comparison and a process decision are orthogonal. A changed recipe can
     * produce a fully reconciled trial, but it is not a confirmation of the old recipe.
     */
    public static Result verify(Trial trial, Definition prior) {
        if (trial == null || trial.recipe == null || trial.before == null || trial.insert == null
                || trial.after == null || trial.delivery == null) return unverified(State.INCOMPLETE);
        var recipe = trial.recipe;
        var before = trial.before;
        var insert = trial.insert;
        var after = trial.after;
        var delivery = trial.delivery;
        Stamp first = recipe.stamp;
        if (first == null || first.scope == null || !first.scope.valid()) {
            return unverified(State.INVALID_IDENTITY);
        }
        long previousTick = -1;
        for (Stamp stamp : new Stamp[]{first, before.stamp, insert.stamp, after.stamp, delivery.stamp}) {
            if (stamp == null || stamp.scope == null || !stamp.scope.valid()) {
                return unverified(State.INVALID_IDENTITY);
            }
            if (!first.scope.equals(stamp.scope)) return unverified(State.DIFFERENT_TRIAL);
            if (stamp.recipeEpoch < 0 || stamp.recipeEpoch != first.recipeEpoch) {
                return unverified(State.RECIPE_RELOADED);
            }
            if (stamp.tick <= previousTick || stamp.tick - first.tick > MAX_TRIAL_TICKS) {
                return unverified(State.NOT_FRESH);
            }
            previousTick = stamp.tick;
        }

        var current = recipe.definition;
        if (recipe.source != RecipeSource.EFFECTIVE_EXACT || current == null || !current.valid()
                || (prior != null && !prior.valid())) {
            return unverified(State.RECIPE_UNKNOWN);
        }
        var comparison = prior == null ? RecipeComparison.NO_PRIOR
                : current.equals(prior) ? RecipeComparison.SAME : RecipeComparison.CHANGED;

        var state = physical(current, before, insert, after, delivery);
        return new Result(state, comparison);
    }

    private static State physical(Definition recipe, Before before, Insert insert, After after,
                                  Delivery delivery) {
        var access = new Access[]{before.access, insert.access, after.access, delivery.access};
        for (Access step : access) if (step == Access.EXTERNAL_TRANSFER) return State.EXTERNAL_TRANSFER;
        // Positive exclusivity covers BOTH slots and the recipient movements for the whole interval.
        for (Access step : access) if (step != Access.EXCLUSIVE) return State.ACCESS_UNKNOWN;
        if (before.input == null || before.output == null || !before.input.empty() || !before.output.empty()) {
            return State.NOT_CLEAN_BASELINE;
        }
        if (before.power == Power.OFF || after.power == Power.OFF) return State.UNPOWERED;
        if (before.power != Power.ON || after.power != Power.ON) return State.POWER_UNKNOWN;
        if (!insert.accepted || insert.observedInput == null
                || !insert.observedInput.has(recipe.input, recipe.consume)) {
            return State.INSERT_UNCONFIRMED;
        }
        // A positive cycle means a native completion for this exact observed machine and interval,
        // not merely a powered machine, a progress sample, an empty input, or a matching stock delta.
        if (after.cycle != Cycle.NATIVE_COMPLETION || !recipe.id.equals(after.completedRecipeId)) {
            return State.CYCLE_UNOBSERVED;
        }
        if (after.input == null || !after.input.empty() || after.output == null
                || !after.output.has(recipe.output, recipe.produce)) {
            return State.RESULT_MISMATCH;
        }
        if (!delivery.accepted || delivery.outputLeft == null || !delivery.outputLeft.empty()
                || delivery.taken == null || !delivery.taken.has(recipe.output, recipe.produce)
                || after.recipientProductBeforeTake < 0
                || delivery.recipientProductAfterTake < after.recipientProductBeforeTake
                || delivery.recipientProductAfterTake - after.recipientProductBeforeTake != recipe.produce) {
            return State.DELIVERY_UNCONFIRMED;
        }
        return State.RECONCILED;
    }
}
