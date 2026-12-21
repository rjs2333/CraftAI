package longlong.learning;

import longlong.worksite.Policy.Cell;

import static longlong.learning.MachineTrialEvidence.*;

/**
 * One bounded, read-only diagnostic episode for an observer-qualified powered machine.
 * A trusted, server-thread adapter must supply each live observation; Lua/model input
 * may choose an authorized task but may not supply identity, power, or findings.
 * This class never touches a machine, verifies authorization, or changes inventory.
 */
public final class MachineStallExperiment {
    private static final long PROBE_WINDOW_TICKS = 200;
    private final long recallTicks;
    private Hint hint;
    private Episode active;

    public enum Probe { INPUT_RECIPE, OUTPUT_CAPACITY }
    public enum Finding { CLEAR, BLOCKING, UNKNOWN }
    /** STALLED requires an actual observer window, not a single zero-progress sample. */
    public enum Symptom { STALLED, RUNNING, UNKNOWN }
    public enum State {
        PROBING, INPUT_MISMATCH, OUTPUT_BLOCKED, UNRESOLVED,
        WAITING_FOR_POWER, NOT_STALLED, NEEDS_FRESH_SITE, REJECTED, BUSY
    }
    public enum Next { CHECK_INPUT, CHECK_OUTPUT, REVIEW_FEED, REVIEW_OUTPUT, WAIT_FOR_POWER, RECHECK_SITE, CHECK_OTHER_CAUSES, OBSERVE_RUNNING }

    /**
     * A blocking input finding means a native recipe check rejected an observed nonempty feed,
     * not that no input or recipe was visible. A blocking output finding means the live
     * destination cannot accept this exact recipe output (capacity/components), not that a
     * configured face, a cable, or an inventory transfer was observed.
     */
    public record Observation(Stamp stamp, Definition target, Power power, Probe probe, Finding finding) {}

    /** Probes counts only accepted native attempts (including UNKNOWN), not calls or site qualification. */
    public record Progress(State state, Next next, int probes, boolean usedHint) {}

    private record Family(String launch, String world, String dimension, String block, String recipient,
                          long epoch, Definition target) {
        static Family of(Stamp stamp, Definition target) {
            var s = stamp.scope();
            return new Family(s.launch(), s.world(), s.dimension(), s.block(), s.recipient(), stamp.recipeEpoch(), target);
        }
    }

    private record Hint(Family family, Device device, long observedTick, Probe first) {}

    private record Device(Cell at, String instance) {
        static Device of(Stamp stamp) {
            return new Device(stamp.scope().at(), stamp.scope().instance());
        }

        boolean replacedAtSameCell(Stamp current) {
            return at.equals(current.scope().at()) && !instance.equals(current.scope().instance());
        }
    }
    private record Episode(Stamp first, Definition target, Family family, long lastTick,
                           Probe probe, int probes, boolean usedHint) {}

    public MachineStallExperiment(long recallTicks) {
        if (recallTicks <= 0) throw new IllegalArgumentException("positive recall window required");
        this.recallTicks = recallTicks;
    }

    /**
     * The zero-history baseline is input-first. A proven blocker can reorder probes for
     * the same recipe/machine family, even on another machine. Every episode still needs
     * fresh native evidence at its exact site; a hint is not a finding or authority.
     */
    public Progress start(Stamp site, Definition target, Power power, Symptom symptom, long nowTick) {
        if (!fresh(site, nowTick) || target == null || !target.valid()) return unavailable(State.NEEDS_FRESH_SITE);
        if (active != null) {
            var first = active.first();
            if (sameSession(first, site) && first.recipeEpoch() == site.recipeEpoch()
                    && !Device.of(first).replacedAtSameCell(site)
                    && !pastWindow(first, nowTick)) return unavailable(State.BUSY);
            active = null;
        }
        var family = Family.of(site, target);
        if (hint != null && (!hint.family().equals(family) || hint.device().replacedAtSameCell(site)
                || nowTick <= hint.observedTick()
                || nowTick - hint.observedTick() > recallTicks)) hint = null;
        if (power == Power.OFF) return new Progress(State.WAITING_FOR_POWER, Next.WAIT_FOR_POWER, 0, false);
        if (power != Power.ON) return unavailable(State.NEEDS_FRESH_SITE);
        if (symptom == Symptom.RUNNING) return new Progress(State.NOT_STALLED, Next.OBSERVE_RUNNING, 0, false);
        if (symptom != Symptom.STALLED) return unavailable(State.NEEDS_FRESH_SITE);
        // An input-first hint does not change the baseline, so never credit it as reuse.
        var firstProbe = hint == null ? Probe.INPUT_RECIPE : hint.first();
        active = new Episode(site, target, family, nowTick, firstProbe, 0, firstProbe != Probe.INPUT_RECIPE);
        return probing(active);
    }

    /** Accept only the requested probe on the same machine instance, same trial and epoch, at a newer tick. */
    public Progress observe(Observation observation, long nowTick) {
        var prior = active;
        if (prior == null || observation == null || !fresh(observation.stamp(), nowTick)) {
            return unavailable(State.REJECTED);
        }
        if (pastWindow(prior.first(), nowTick)) {
            active = null;
            return unavailable(State.NEEDS_FRESH_SITE);
        }
        var stamp = observation.stamp();
        if (!prior.first().scope().equals(stamp.scope()) || prior.first().recipeEpoch() != stamp.recipeEpoch()
                || !prior.target().equals(observation.target()) || nowTick <= prior.lastTick()
                || prior.probe() != observation.probe() || observation.finding() == null) {
            return unavailable(State.REJECTED);
        }
        if (observation.power() != Power.ON) {
            active = null;
            return observation.power() == Power.OFF
                    ? new Progress(State.WAITING_FOR_POWER, Next.WAIT_FOR_POWER, prior.probes(), prior.usedHint())
                    : new Progress(State.NEEDS_FRESH_SITE, Next.RECHECK_SITE, prior.probes(), prior.usedHint());
        }
        int attempts = prior.probes() + 1;
        if (observation.finding() == Finding.BLOCKING) {
            active = null;
            hint = new Hint(prior.family(), Device.of(stamp), nowTick, prior.probe());
            return prior.probe() == Probe.INPUT_RECIPE
                    ? new Progress(State.INPUT_MISMATCH, Next.REVIEW_FEED, attempts, prior.usedHint())
                    : new Progress(State.OUTPUT_BLOCKED, Next.REVIEW_OUTPUT, attempts, prior.usedHint());
        }
        if (prior.usedHint() && prior.probes() == 0 && observation.finding() == Finding.CLEAR) hint = null;
        if (attempts == 2) {
            active = null;
            return new Progress(State.UNRESOLVED, Next.CHECK_OTHER_CAUSES, attempts, prior.usedHint());
        }
        var other = prior.probe() == Probe.INPUT_RECIPE ? Probe.OUTPUT_CAPACITY : Probe.INPUT_RECIPE;
        active = new Episode(prior.first(), prior.target(), prior.family(), nowTick, other, attempts, prior.usedHint());
        return probing(active);
    }

    private static boolean fresh(Stamp stamp, long tick) {
        return stamp != null && stamp.scope() != null && stamp.scope().valid()
                && stamp.recipeEpoch() >= 0 && tick >= 0 && stamp.tick() == tick;
    }

    private static boolean sameSession(Stamp a, Stamp b) {
        var x = a.scope();
        var y = b.scope();
        return x.launch().equals(y.launch()) && x.world().equals(y.world()) && x.dimension().equals(y.dimension())
                && x.recipient().equals(y.recipient());
    }

    private static boolean pastWindow(Stamp first, long nowTick) {
        return nowTick >= first.tick() && nowTick - first.tick() > PROBE_WINDOW_TICKS;
    }

    private static Progress unavailable(State state) {
        return new Progress(state, Next.RECHECK_SITE, 0, false);
    }

    private static Progress probing(Episode episode) {
        var next = episode.probe() == Probe.INPUT_RECIPE ? Next.CHECK_INPUT : Next.CHECK_OUTPUT;
        return new Progress(State.PROBING, next, episode.probes(), episode.usedHint());
    }
}
