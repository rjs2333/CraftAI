import longlong.learning.DeliveryHandoff;
import longlong.learning.MachineTrialEvidence;
import longlong.worksite.Policy;
import static longlong.learning.DeliveryHandoff.*;
import static longlong.learning.DeliveryHandoff.Next.*;
import static longlong.learning.DeliveryHandoff.Phase.*;

public final class DeliveryHandoffTest {
    private static final String DUST = "mekanism:dust_iron";
    private static final Scope SITE = new Scope("run", "world", "minecraft:overworld", "lease",
            "target-8", "companion", "delivery-chest", "enricher", DUST);

    private static Observation at(long sequence, long tick, int stock, int ready, Phase phase) {
        return new Observation(SITE, sequence, tick, true, stock, ready, phase);
    }

    private static Decision observe(DeliveryHandoff task, Observation next, Transfer transfer) {
        return task.observe(next, transfer, next.tick());
    }

    private static void result(Decision decision, Next next, int stock, int remaining, int ready, int collect,
                               int moved, int made, int unattributed) {
        assert decision.next() == next : decision;
        assert decision.stock().orElseThrow().equals(new Stock(stock, remaining, ready, collect)) : decision;
        assert decision.change().equals(new Change(moved, made, unattributed)) : decision;
    }

    private static MachineTrialEvidence.Trial trial(long tick, String machine, String recipient,
                                                    String output, MachineTrialEvidence.Access access, int produce) {
        var m = new MachineTrialEvidence.Scope("run", "world", "minecraft:overworld", "qualified-cycle",
                new Policy.Cell(5, 64, 2), "mekanism:enrichment_chamber", machine, recipient);
        var r = new MachineTrialEvidence.Definition("mekanism:iron_dust", "test:enrich", "minecraft:raw_iron",
                1, output, produce);
        var zero = new MachineTrialEvidence.Slot(null, 0);
        var in = new MachineTrialEvidence.Slot(r.input(), 1);
        var out = new MachineTrialEvidence.Slot(output, produce);
        var on = MachineTrialEvidence.Power.ON;
        return new MachineTrialEvidence.Trial(
                new MachineTrialEvidence.Recipe(new MachineTrialEvidence.Stamp(m, 7, tick),
                        MachineTrialEvidence.RecipeSource.EFFECTIVE_EXACT, r),
                new MachineTrialEvidence.Before(new MachineTrialEvidence.Stamp(m, 7, tick + 1), zero, zero, on, access),
                new MachineTrialEvidence.Insert(new MachineTrialEvidence.Stamp(m, 7, tick + 2), in, access, true),
                new MachineTrialEvidence.After(new MachineTrialEvidence.Stamp(m, 7, tick + 3), zero, out, on, access,
                        MachineTrialEvidence.Cycle.NATIVE_COMPLETION, r.id(), 0),
                new MachineTrialEvidence.Delivery(new MachineTrialEvidence.Stamp(m, 7, tick + 4), zero, out, access, true,
                        produce));
    }

    private static MachineTrialEvidence.Trial own(long tick) {
        return trial(tick, "enricher", "companion", DUST, MachineTrialEvidence.Access.EXCLUSIVE, 2);
    }

    private static void takeoverAndTopUp() {
        var task = new DeliveryHandoff(SITE, 8);
        var opened = observe(task, at(1, 100, 2, 0, IN_FLIGHT), null);
        result(opened, WAIT_IN_FLIGHT, 2, 6, 0, 0, 0, 0, 0);
        var playerAdded = observe(task, at(2, 101, 4, 0, IN_FLIGHT), null);
        result(playerAdded, WAIT_IN_FLIGHT, 4, 4, 0, 0, 0, 0, 2);
        assert playerAdded.companionDepositedTotal() == 0 && playerAdded.companionProducedAndDepositedTotal() == 0;
        var ready = observe(task, at(3, 102, 4, 2, IDLE), null);
        result(ready, TAKE_READY, 4, 4, 2, 2, 0, 0, 0);
        var existing = observe(task, at(4, 103, 6, 0, IDLE), new Transfer(SITE, 3, 4, 2, true, null));
        result(existing, PLAN_FRESH_BATCH, 6, 2, 0, 0, 2, 0, 0);
        var finalMove = observe(task, at(5, 112, 8, 0, IDLE), new Transfer(SITE, 4, 5, 2, true, own(104)));
        result(finalMove, GOAL_MET, 8, 0, 0, 0, 2, 2, 0);
        assert finalMove.companionDepositedTotal() == 4 && finalMove.companionProducedAndDepositedTotal() == 2;
        var removedAfterFinish = observe(task, at(6, 113, 6, 0, IDLE), null);
        assert removedAfterFinish.next() == FINISHED && removedAfterFinish.stock().isEmpty();
        System.out.println("PASS synthetic: baseline 2, human +2, adopted +2, own +2, final 8; only documented transfers credited");
    }

    private static void nativeReadAlwaysWins() {
        var task = new DeliveryHandoff(SITE, 8);
        result(observe(task, at(1, 100, 0, 0, UNKNOWN), null), RECHECK, 0, 8, 0, 0, 0, 0, 0);
        result(observe(task, at(2, 101, 5, 0, BLOCKED), null), WAIT_BLOCKED, 5, 3, 0, 0, 0, 0, 5);
        result(observe(task, at(3, 102, 3, 4, IDLE), null), TAKE_READY, 3, 5, 4, 4, 0, 0, -2);
        result(observe(task, at(4, 103, 7, 4, IN_FLIGHT), null), TAKE_READY, 7, 1, 4, 1, 0, 0, 4);
        result(observe(task, at(5, 104, 11, 4, IN_FLIGHT), null), GOAL_MET, 11, 0, 4, 0, 0, 0, 4);
        result(observe(new DeliveryHandoff(SITE, 8), at(1, 100, 8, 0, UNKNOWN), null),
                GOAL_MET, 8, 0, 0, 0, 0, 0, 0);
        System.out.println("PASS synthetic: withdraw/top-up, partial transfer cap, initially full, unknown and blocked machine");
    }

    private static void unboundAndAmbiguousHaveNoCredit() {
        var other = new Scope("run", "world", "minecraft:overworld", "lease", "target-8",
                "companion", "other-delivery-chest", "enricher", DUST);
        for (var r : new Transfer[]{null, new Transfer(SITE, 1, 2, 2, false, own(100)),
                new Transfer(other, 1, 2, 2, true, own(100)), new Transfer(SITE, 0, 2, 2, true, own(100)),
                new Transfer(SITE, 1, 3, 2, true, own(100)), new Transfer(SITE, 1, 2, 1, true, own(100)),
                new Transfer(SITE, 1, 2, -2, true, own(100))}) {
            var task = new DeliveryHandoff(SITE, 8);
            observe(task, at(1, 100, 2, 0, IN_FLIGHT), null);
            var d = observe(task, at(2, 110, 4, 0, IDLE), r);
            result(d, PLAN_FRESH_BATCH, 4, 4, 0, 0, 0, 0, 2);
            assert d.companionDepositedTotal() == 0 && d.companionProducedAndDepositedTotal() == 0;
        }
        System.out.println("PASS synthetic: simultaneous foreign delta, wrong scope, correlation IDs and quantities cannot be credited");
    }

    private static void productionProvenanceIsSeparate() {
        for (var proof : new MachineTrialEvidence.Trial[]{
                null, own(99), own(115),
                trial(100, "rebuilt-enricher", "companion", DUST, MachineTrialEvidence.Access.EXCLUSIVE, 2),
                trial(100, "enricher", "other-companion", DUST, MachineTrialEvidence.Access.EXCLUSIVE, 2),
                trial(100, "enricher", "companion", "test:other_dust", MachineTrialEvidence.Access.EXCLUSIVE, 2),
                trial(100, "enricher", "companion", DUST, MachineTrialEvidence.Access.EXTERNAL_TRANSFER, 2),
                trial(100, "enricher", "companion", DUST, MachineTrialEvidence.Access.EXCLUSIVE, 3)}) {
            var task = new DeliveryHandoff(SITE, 8);
            observe(task, at(1, 100, 2, 0, IN_FLIGHT), null);
            result(observe(task, at(2, 110, 4, 0, IDLE), new Transfer(SITE, 1, 2, 2, true, proof)),
                    PLAN_FRESH_BATCH, 4, 4, 0, 0, 2, 0, 0);
        }
        var task = new DeliveryHandoff(SITE, 8);
        var proof = own(100);
        observe(task, at(1, 100, 2, 0, IN_FLIGHT), null);
        var first = observe(task, at(2, 110, 4, 0, IDLE), new Transfer(SITE, 1, 2, 2, true, proof));
        assert first.companionProducedAndDepositedTotal() == 2;
        var replay = observe(task, at(3, 111, 6, 0, IDLE), new Transfer(SITE, 2, 3, 2, true, proof));
        assert replay.companionDepositedTotal() == 4 && replay.companionProducedAndDepositedTotal() == 2;
        System.out.println("PASS synthetic: transport is not manufacture, pre-task/foreign/stale cycles and repeated proof get no production credit");
    }

    private static void hiddenWhenAuthOrFreshnessFails() {
        var task = new DeliveryHandoff(SITE, 8);
        observe(task, at(1, 100, 2, 0, IDLE), null);
        var denied = observe(task, new Observation(SITE, 2, 101, false, 8, 8, IDLE), null);
        assert denied.next() == RECHECK && denied.stock().isEmpty();
        assert observe(task, at(2, 101, 8, 0, IDLE), null).stock().isEmpty();
        var afterGap = observe(task, at(3, 102, 4, 0, IDLE), new Transfer(SITE, 1, 3, 2, true, own(100)));
        result(afterGap, PLAN_FRESH_BATCH, 4, 4, 0, 0, 0, 0, 0);
        assert observe(task, at(4, 99, 8, 0, IDLE), null).stock().isEmpty();
        assert task.observe(at(5, 102, 8, 0, IDLE), null, 103).stock().isEmpty();
        var changed = new Scope("run", "copy", "minecraft:overworld", "new-lease",
                "target-8", "companion", "delivery-chest", "enricher", DUST);
        assert observe(task, new Observation(changed, 6, 103, true, 8, 0, IDLE), null).stock().isEmpty();
        assert observe(task, at(7, 104, -1, 0, IDLE), null).stock().isEmpty();
        System.out.println("PASS synthetic: access denied/stale/copied world hides counts and cannot keep attribution continuity");
    }

    public static void main(String[] args) {
        takeoverAndTopUp();
        nativeReadAlwaysWins();
        unboundAndAmbiguousHaveNoCredit();
        productionProvenanceIsSeparate();
        hiddenWhenAuthOrFreshnessFails();
    }
}
