import longlong.learning.TrialMemory;
import longlong.ledger.StockEvidence;
import java.util.Map;
import java.util.Optional;
import static longlong.learning.TrialMemory.*;

public final class LearningTest {
    private static final Goal GOAL = new Goal("demo:a", 2, "demo:b", 3, Focus.ACCESS);
    private static final Optional<StockEvidence> BEFORE = stock(Map.of("demo:a", 2L, "demo:b", 1L));
    private static final Optional<StockEvidence> AFTER = stock(Map.of("demo:b", 4L));

    static Optional<StockEvidence> stock(Map<String, Long> counts) {
        return Optional.of(new StockEvidence(counts));
    }

    static String trial(TrialMemory memory, Optional<StockEvidence> after) {
        String ticket = memory.begin(10, GOAL, BEFORE).ticket();
        return memory.check(11, ticket, after);
    }

    static void pair(TrialMemory memory, Focus focus, int series, boolean changed) {
        String input = "unknown_" + series + ":source";
        String output = "other_" + series + ":result";
        int needed = series + 1;
        var goal = new Goal(input, 1, output, needed, focus);
        var before = stock(Map.of(input, 1L));
        var after = stock(Map.of(output, (long) needed));
        long tick = 100L * series;
        String key = memory.begin(tick, goal, before).ticket();
        String result = memory.check(tick + 1, key, changed ? after : before);
        assert result.equals(changed ? "paired_change_only" : "unchanged_recheck") : result;
    }

    public static void main(String[] args) {
        var m = new TrialMemory();
        assert m.advice().focus().equals("undetermined");
        assert m.begin(1, GOAL, Optional.empty()).state().equals("observe_again");
        assert m.begin(1, GOAL, AFTER).state().equals("check_input");
        for (var bad : java.util.List.of(new Goal("x:a", 1, "x:a", 2, Focus.STOCK),
                new Goal("x:a", 0, "x:b", 2, Focus.STOCK), new Goal("bad", 1, "x:b", 2, Focus.ACCESS))) {
            assert m.begin(1, bad, BEFORE).state().equals("invalid_goal");
        }
        String key = m.begin(2, GOAL, BEFORE).ticket();
        assert !key.isBlank() && m.begin(3, GOAL, BEFORE).state().equals("pending");
        assert m.check(2, key, AFTER).equals("wait_for_new_reading");
        assert m.check(3, "fiction", AFTER).equals("no_matching_trial");
        assert m.check(3, key, AFTER).equals("paired_change_only");
        assert m.check(4, key, AFTER).equals("no_matching_trial");
        assert m.advice().samples() == 1 && m.advice().focus().equals("undetermined");
        System.out.println("PASS invalid predictions, insufficient stock, same-tick, forged and replayed tickets");

        var unknown = new TrialMemory();
        assert trial(unknown, Optional.empty()).equals("observe_again");
        assert trial(unknown, stock(Map.of("demo:a", 2L, "demo:b", 4L))).equals("unresolved_change");
        assert trial(unknown, stock(Map.of("demo:b", 1L))).equals("unresolved_change");
        assert trial(unknown, stock(Map.of("demo:b", 5L))).equals("unresolved_change");
        assert trial(unknown, stock(Map.of("demo:b", 4L, "demo:c", 1L))).equals("unresolved_change");
        String stale = unknown.begin(20, GOAL, BEFORE).ticket();
        assert unknown.check(2421, stale, AFTER).equals("expired");
        String rewind = unknown.begin(50, GOAL, BEFORE).ticket();
        assert unknown.check(49, rewind, AFTER).equals("expired");
        assert unknown.advice().samples() == 0;
        System.out.println("PASS missing read, one-sided change, wrong amount, interference and stale time get no credit");

        var warm = new TrialMemory();
        pair(warm, Focus.ACCESS, 1, true);
        pair(warm, Focus.ACCESS, 2, true);
        assert warm.advice().equals(new Advice("access", 2, 2, 2));
        assert new TrialMemory().advice().focus().equals("undetermined");
        pair(warm, Focus.MACHINE, 3, true);
        pair(warm, Focus.MACHINE, 4, true);
        assert warm.advice().focus().equals("undetermined");
        pair(warm, Focus.ACCESS, 5, false);
        assert warm.advice().focus().equals("machine");
        pair(warm, Focus.MACHINE, 6, false);
        pair(warm, Focus.MACHINE, 7, false);
        pair(warm, Focus.ACCESS, 8, false);
        assert warm.advice().focus().equals("undetermined");
        System.out.println("PASS different synthetic goals, cold vs retained memory, tie, correction and abstention");

        for (int i = 9; i < 25; i++) pair(warm, Focus.RECIPE, i, true);
        assert warm.advice().equals(new Advice("recipe", 16, 16, 16));
        for (int i = 25; i < 41; i++) pair(warm, Focus.STOCK, i, false);
        assert warm.advice().equals(new Advice("undetermined", 0, 0, 16));
        System.out.println("PASS bounded 16-trial window forgets superseded signals without retaining recipes");
    }
}
