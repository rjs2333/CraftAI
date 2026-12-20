import longlong.learning.MachineTrialEvidence;
import longlong.learning.SameMachineRecall;
import static longlong.learning.SameMachineRecall.Next.*;
import longlong.worksite.Policy;
import static longlong.learning.MachineTrialEvidence.*;
import static longlong.learning.MachineTrialEvidence.State.*;
import static longlong.learning.MachineTrialEvidence.RecipeComparison.*;

public final class MachineTrialEvidenceTest {
    private static final Scope SCOPE = new Scope("run", "world", "minecraft:overworld", "trial",
            new Policy.Cell(1, 65, 3), "test:machine", "instance-a", "companion-a");
    private static final Definition OLD = new Definition("test:refining", "test:refine", "test:ore",
            1, "test:dust", 2);
    private static final Definition NEW_YIELD = new Definition(OLD.id(), OLD.operation(), OLD.input(),
            OLD.consume(), OLD.output(), 3);
    private static final Slot EMPTY = new Slot(null, 0);

    private static Stamp stamp(long tick) { return new Stamp(SCOPE, 4, tick); }

    private static Trial fixture(Definition current) {
        return fixture(current, SCOPE, 4, 10);
    }

    private static Trial fixture(Definition current, Scope scope, long epoch, long tick) {
        var output = new Slot(current.output(), current.produce());
        return new Trial(new Recipe(new Stamp(scope, epoch, tick), RecipeSource.EFFECTIVE_EXACT, current),
                new Before(new Stamp(scope, epoch, tick + 1), EMPTY, EMPTY, Power.ON, Access.EXCLUSIVE),
                new Insert(new Stamp(scope, epoch, tick + 2), new Slot(current.input(), current.consume()),
                           Access.EXCLUSIVE, true),
                new After(new Stamp(scope, epoch, tick + 19), EMPTY, output, Power.ON, Access.EXCLUSIVE,
                          Cycle.NATIVE_COMPLETION, current.id(), 7),
                new Delivery(new Stamp(scope, epoch, tick + 20), EMPTY, output, Access.EXCLUSIVE,
                             true, 7L + current.produce()));
    }

    private static void result(Trial record, State state, RecipeComparison comparison) {
        var actual = MachineTrialEvidence.verify(record, OLD);
        assert actual.equals(new Result(state, comparison)) : actual + " != " + state + "/" + comparison;
    }

    private static Trial withAfter(Trial t, After after) {
        return new Trial(t.recipe(), t.before(), t.insert(), after, t.delivery());
    }

    private static Trial withDelivery(Trial t, Delivery delivery) {
        return new Trial(t.recipe(), t.before(), t.insert(), t.after(), delivery);
    }

    public static void main(String[] args) {
        var t = fixture(OLD);
        var a = t.after();
        var d = t.delivery();
        result(t, RECONCILED, SAME);
        assert MachineTrialEvidence.verify(t, null).equals(new Result(RECONCILED, NO_PRIOR));
        result(fixture(NEW_YIELD), RECONCILED, CHANGED);
        var newProduct = new Definition(OLD.id(), OLD.operation(), OLD.input(), OLD.consume(), "test:new_dust", 2);
        result(fixture(newProduct), RECONCILED, CHANGED);
        // ID is unchanged. Labeling new runtime yield as a mismatch with the old recipe is incorrect.
        assert NEW_YIELD.id().equals(OLD.id());
        result(withAfter(t, new After(a.stamp(), a.input(), new Slot(OLD.output(), 3), a.power(),
                a.access(), a.cycle(), a.completedRecipeId(), a.recipientProductBeforeTake())), RESULT_MISMATCH, SAME);
        System.out.println("PASS synthetic: normal cycle and same recipe ID with changed effective yield stay separate");

        result(withAfter(t, new After(a.stamp(), a.input(), a.output(), Power.OFF, a.access(),
                Cycle.NOT_OBSERVED, null, a.recipientProductBeforeTake())), UNPOWERED, SAME);
        result(withAfter(t, new After(a.stamp(), a.input(), a.output(), Power.UNKNOWN, a.access(),
                a.cycle(), a.completedRecipeId(), a.recipientProductBeforeTake())), POWER_UNKNOWN, SAME);
        // Deliberately identical post-cycle slot and recipient counts to the positive case.
        result(withAfter(t, new After(a.stamp(), a.input(), a.output(), a.power(), Access.EXTERNAL_TRANSFER,
                a.cycle(), a.completedRecipeId(), a.recipientProductBeforeTake())), EXTERNAL_TRANSFER, SAME);
        result(withDelivery(t, new Delivery(d.stamp(), d.outputLeft(), d.taken(), Access.UNKNOWN,
                d.accepted(), d.recipientProductAfterTake())), ACCESS_UNKNOWN, SAME);
        result(withAfter(t, new After(a.stamp(), a.input(), a.output(), a.power(), a.access(),
                Cycle.NOT_OBSERVED, null, a.recipientProductBeforeTake())), CYCLE_UNOBSERVED, SAME);
        result(withAfter(t, new After(a.stamp(), a.input(), a.output(), a.power(), a.access(),
                a.cycle(), "test:other", a.recipientProductBeforeTake())), CYCLE_UNOBSERVED, SAME);
        System.out.println("PASS synthetic: unpowered, foreign transfer with identical counts, and missing cycle get no credit");

        result(withDelivery(t, null), INCOMPLETE, NOT_CHECKED);
        for (Scope wrong : new Scope[]{
                new Scope("other-launch", SCOPE.world(), SCOPE.dimension(), SCOPE.trial(), SCOPE.at(), SCOPE.block(), SCOPE.instance(), SCOPE.recipient()),
                new Scope(SCOPE.launch(), "other-world", SCOPE.dimension(), SCOPE.trial(), SCOPE.at(), SCOPE.block(), SCOPE.instance(), SCOPE.recipient()),
                new Scope(SCOPE.launch(), SCOPE.world(), "minecraft:the_nether", SCOPE.trial(), SCOPE.at(), SCOPE.block(), SCOPE.instance(), SCOPE.recipient()),
                new Scope(SCOPE.launch(), SCOPE.world(), SCOPE.dimension(), "other-trial", SCOPE.at(), SCOPE.block(), SCOPE.instance(), SCOPE.recipient()),
                new Scope(SCOPE.launch(), SCOPE.world(), SCOPE.dimension(), SCOPE.trial(), new Policy.Cell(1, 65, 4), SCOPE.block(), SCOPE.instance(), SCOPE.recipient()),
                new Scope(SCOPE.launch(), SCOPE.world(), SCOPE.dimension(), SCOPE.trial(), SCOPE.at(), SCOPE.block(), "replacement", SCOPE.recipient()),
                new Scope(SCOPE.launch(), SCOPE.world(), SCOPE.dimension(), SCOPE.trial(), SCOPE.at(), SCOPE.block(), SCOPE.instance(), "other-companion")}) {
            result(withDelivery(t, new Delivery(new Stamp(wrong, 4, 30), d.outputLeft(), d.taken(),
                    d.access(), d.accepted(), d.recipientProductAfterTake())), DIFFERENT_TRIAL, NOT_CHECKED);
        }
        result(withDelivery(t, new Delivery(new Stamp(SCOPE, 5, 30), d.outputLeft(), d.taken(),
                d.access(), d.accepted(), d.recipientProductAfterTake())), RECIPE_RELOADED, NOT_CHECKED);
        for (long tick : new long[] {-1, 28, 29, 2_411}) {
            result(withDelivery(t, new Delivery(stamp(tick), d.outputLeft(), d.taken(), d.access(),
                    d.accepted(), d.recipientProductAfterTake())), NOT_FRESH, NOT_CHECKED);
        }
        System.out.println("PASS synthetic: mismatched launch/world/dimension/trial/machine/recipient, recipe reload, stale or unordered reads reject");

        result(new Trial(new Recipe(stamp(10), RecipeSource.UNRESOLVED, OLD), t.before(), t.insert(), a, d),
                RECIPE_UNKNOWN, NOT_CHECKED);
        result(new Trial(t.recipe(), new Before(stamp(11), EMPTY, null, Power.ON, Access.EXCLUSIVE),
                t.insert(), a, d), NOT_CLEAN_BASELINE, SAME);
        result(new Trial(t.recipe(), t.before(), new Insert(stamp(12), t.insert().observedInput(),
                Access.EXCLUSIVE, false), a, d), INSERT_UNCONFIRMED, SAME);
        result(withDelivery(t, new Delivery(d.stamp(), d.outputLeft(), d.taken(), d.access(), false,
                d.recipientProductAfterTake())), DELIVERY_UNCONFIRMED, SAME);
        for (long count : new long[]{-1, 7, 8, 10, Long.MAX_VALUE}) {
            result(withDelivery(t, new Delivery(d.stamp(), d.outputLeft(), d.taken(), d.access(),
                    true, count)), DELIVERY_UNCONFIRMED, SAME);
        }
        System.out.println("PASS synthetic: unresolved recipe, unavailable baseline, unaccepted insertion or delivery, and wrong recipient deltas reject");
        checkRecall(t);
    }

    private static SameMachineRecall.Decision check(SameMachineRecall recall, SameMachineRecall.Query query,
                                                   Stamp stamp, long nowTick, Power power) {
        return recall.check(query, new SameMachineRecall.CurrentDevice(stamp, power), nowTick);
    }

    private static void checkRecall(Trial original) {
        var recall = new SameMachineRecall(100);
        var expected = new SameMachineRecall.Query(OLD.id(), OLD.operation(), OLD.input());
        var newTrial = new Scope(SCOPE.launch(), SCOPE.world(), SCOPE.dimension(), "trial-2", SCOPE.at(),
                SCOPE.block(), SCOPE.instance(), SCOPE.recipient());
        var freshCheck = new Stamp(newTrial, 4, 31);
        var delivery = original.delivery();
        assert check(recall, expected, freshCheck, 31, Power.ON).next() == CHECK_RECIPE;
        assert !recall.learn(withDelivery(original, new Delivery(delivery.stamp(), delivery.outputLeft(),
                delivery.taken(), Access.EXTERNAL_TRANSFER, true, delivery.recipientProductAfterTake())),
                freshCheck, 31);
        assert !recall.learn(original, new Stamp(newTrial, 5, 31), 31);
        assert !recall.learn(original, stamp(131), 131);

        assert recall.learn(original, freshCheck, 31);
        assert !recall.learn(original, freshCheck, 31); // Same receipt cannot refresh the training age.
        var cached = check(recall, expected, freshCheck, 31, Power.ON);
        assert cached.next() == REUSE_RECIPE && cached.definition().orElseThrow().produce() == 2;
        assert check(recall, expected, stamp(30), 30, Power.ON).next() == CHECK_RECIPE; // must be later
        assert check(recall, expected, stamp(130), 130, Power.ON).next() == REUSE_RECIPE;
        assert check(recall, expected, stamp(131), 131, Power.ON).next() == CHECK_RECIPE;
        var off = check(recall, expected, freshCheck, 31, Power.OFF);
        assert off.next() == WAIT_FOR_POWER && off.definition().isEmpty();
        assert check(recall, expected, freshCheck, 31, Power.UNKNOWN).next() == CHECK_DEVICE;
        assert check(recall, expected, freshCheck, 32, Power.ON).next() == CHECK_DEVICE;
        var changedSelection = new SameMachineRecall.Query(OLD.id(), OLD.operation(), "test:other_ore");
        assert check(recall, changedSelection, freshCheck, 31, Power.ON).next() == CHECK_RECIPE;
        var swapped = new Scope(SCOPE.launch(), SCOPE.world(), SCOPE.dimension(), SCOPE.trial(), SCOPE.at(),
                SCOPE.block(), "replacement", SCOPE.recipient());
        assert check(recall, expected, new Stamp(swapped, 4, 31), 31, Power.ON).next() == CHECK_RECIPE;

        var reloaded = new Stamp(newTrial, 5, 32);
        assert check(recall, expected, reloaded, 32, Power.ON).next() == CHECK_RECIPE;
        assert check(recall, expected, reloaded, 32, Power.ON).definition().isEmpty();
        var newEvidence = fixture(NEW_YIELD, newTrial, 5, 32);
        var newCheck = new Stamp(newTrial, 5, 53);
        assert recall.learn(newEvidence, newCheck, 53);
        var repaired = check(recall, expected, newCheck, 53, Power.ON);
        assert repaired.next() == REUSE_RECIPE && repaired.definition().orElseThrow().produce() == 3;
        assert !recall.learn(original, newCheck, 53); // Late pre-reload receipt.
        assert check(recall, expected, newCheck, 53, Power.ON).definition().orElseThrow().produce() == 3;
        System.out.println("PASS synthetic: one current check safely reuses a clue; power wait, expiry, replacement and reload force fresh evidence");
    }
}
