package longlong.learning;

import longlong.ledger.StockEvidence;
import longlong.worksite.Policy;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Optional;
import java.util.UUID;

/**
 * Per-session feedback from paired physical observations. Focus labels are
 * hypotheses from MineAI. No claimed outcome, route, action or recipe is accepted.
 */
public final class TrialMemory {
    public enum Focus { STOCK, RECIPE, ACCESS, MACHINE }

    public record Goal(String input, int consume, String output, int gain, Focus focus) {
        boolean valid() {
            return Policy.registryId(input) && Policy.registryId(output) && !input.equals(output)
                    && consume > 0 && gain > 0 && focus != null;
        }
    }

    public record Receipt(String state, String ticket) {}
    public record Advice(String focus, int pairedChanges, int evaluated, int samples) {}
    private record Trial(String ticket, long tick, Goal goal, StockEvidence before) {}
    private record Sample(Focus focus, boolean matched) {}

    private static final int WINDOW = 16;
    private static final long MAX_TICKS = 20 * 120;
    private final ArrayDeque<Sample> history = new ArrayDeque<>();
    private Trial active;

    public Receipt begin(long tick, Goal goal, Optional<StockEvidence> stock) {
        if (active != null && !expired(tick)) return new Receipt("pending", "");
        active = null;
        if (!goal.valid()) return new Receipt("invalid_goal", "");
        if (stock.isEmpty()) return new Receipt("observe_again", "");
        if (stock.get().count(goal.input()) < goal.consume()) return new Receipt("check_input", "");
        active = new Trial(UUID.randomUUID().toString(), tick, goal, stock.get());
        return new Receipt("observed_before", active.ticket());
    }

    private boolean expired(long tick) {
        return tick < active.tick() || tick - active.tick() > MAX_TICKS;
    }

    public String check(long tick, String ticket, Optional<StockEvidence> stock) {
        if (active == null || !active.ticket().equals(ticket)) return "no_matching_trial";
        if (expired(tick)) {
            active = null;
            return "expired";
        }
        if (active.tick() == tick) return "wait_for_new_reading";
        var trial = active;
        active = null; // Each ticket closes once, including on loss of visibility.
        if (stock.isEmpty()) return "observe_again";
        var goal = trial.goal();
        var before = trial.before();
        var after = stock.get();
        var expected = new HashMap<>(before.totals());
        long remaining = before.count(goal.input()) - goal.consume();
        if (remaining == 0) expected.remove(goal.input());
        else expected.put(goal.input(), remaining);
        expected.merge(goal.output(), (long) goal.gain(), Math::addExact);
        boolean matched = expected.equals(after.totals());
        if (!matched && !before.equals(after)) {
            // A partial transfer, unrelated change or intervention is ambiguous.
            return "unresolved_change";
        }
        if (history.size() == WINDOW) history.removeFirst();
        history.addLast(new Sample(goal.focus(), matched));
        return matched ? "paired_change_only" : "unchanged_recheck";
    }

    /** Strict leader by smoothed relative frequency. Ties and weak evidence abstain. */
    public Advice advice() {
        int bestWins = 0, bestTotal = 0;
        Focus best = null;
        boolean tied = false;
        for (Focus focus : Focus.values()) {
            int wins = 0, total = 0;
            for (var sample : history) {
                if (sample.focus() != focus) continue;
                total++;
                if (sample.matched()) wins++;
            }
            if (wins < 2 || 2 * wins <= total) continue;
            int comparison = (wins + 1) * (bestTotal + 2) - (bestWins + 1) * (total + 2);
            if (comparison > 0) {
                best = focus;
                bestWins = wins;
                bestTotal = total;
                tied = false;
            } else if (comparison == 0) {
                tied = true;
            }
        }
        if (best == null || tied) return new Advice("undetermined", 0, 0, history.size());
        return new Advice(best.name().toLowerCase(java.util.Locale.ROOT), bestWins, bestTotal, history.size());
    }
}
