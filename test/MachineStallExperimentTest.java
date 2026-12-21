import longlong.learning.MachineStallExperiment;
import longlong.worksite.Policy.Cell;

import static longlong.learning.MachineStallExperiment.*;
import static longlong.learning.MachineTrialEvidence.*;

public final class MachineStallExperimentTest {
    private static final Definition STANDARD = new Definition("mekanism:processing/iron/dust/from_ore",
            "mekanism:enriching", "minecraft:iron_ore", 1, "mekanism:dust_iron", 2);
    private static final Definition CHANGED = new Definition(STANDARD.id(), STANDARD.operation(),
            "minecraft:iron_nugget", 1, STANDARD.output(), 3);
    private static final Scope A = scope("trial-a", 1, "native-A");
    private static final Scope B = scope("trial-b", 2, "native-B");

    private static Scope scope(String trial, int x, String instance) {
        return new Scope("launch", "world", "minecraft:overworld", trial, new Cell(x, 64, 0),
                "mekanism:enrichment_chamber", instance, "owner");
    }
    private static Stamp stamp(Scope scope, long epoch, long tick) { return new Stamp(scope, epoch, tick); }

    private static Progress start(MachineStallExperiment experiment, Scope scope, long epoch, long tick) {
        return experiment.start(stamp(scope,epoch,tick), STANDARD, Power.ON, Symptom.STALLED, tick);
    }
    private static Progress see(MachineStallExperiment experiment, Scope scope, long tick, Probe probe, Finding finding) {
        return experiment.observe(new Observation(stamp(scope,1,tick), STANDARD, Power.ON, probe, finding), tick);
    }
    private static void expect(Progress p, MachineStallExperiment.State state, Next next, int probes, boolean used) {
        assert p.equals(new Progress(state, next, probes, used)) : p;
    }

    private static Progress teachBlockedOutput(MachineStallExperiment experiment) {
        expect(start(experiment, A, 1, 1), MachineStallExperiment.State.PROBING, Next.CHECK_INPUT, 0, false);
        expect(see(experiment,A,2,Probe.INPUT_RECIPE,Finding.CLEAR),
                MachineStallExperiment.State.PROBING, Next.CHECK_OUTPUT, 1, false);
        var result = see(experiment,A,3,Probe.OUTPUT_CAPACITY,Finding.BLOCKING);
        expect(result, MachineStallExperiment.State.OUTPUT_BLOCKED, Next.REVIEW_OUTPUT, 2, false);
        return result;
    }

    private static void warmCrossInstanceRequiresProofAndSavesOne() {
        var cold = new MachineStallExperiment(100);
        var warmed = new MachineStallExperiment(100);
        teachBlockedOutput(warmed);
        expect(start(cold,B,1,4), MachineStallExperiment.State.PROBING, Next.CHECK_INPUT, 0, false);
        expect(see(cold,B,5,Probe.INPUT_RECIPE,Finding.CLEAR),
                MachineStallExperiment.State.PROBING, Next.CHECK_OUTPUT, 1, false);
        var baseline = see(cold,B,6,Probe.OUTPUT_CAPACITY,Finding.BLOCKING);
        expect(start(warmed,B,1,4), MachineStallExperiment.State.PROBING, Next.CHECK_OUTPUT, 0, true);
        // A's old result, a duplicate tick and the unrequested check are not B's result.
        for (var candidate : new Observation[]{
                new Observation(stamp(A,1,5),STANDARD,Power.ON,Probe.OUTPUT_CAPACITY,Finding.BLOCKING),
                new Observation(stamp(B,1,4),STANDARD,Power.ON,Probe.OUTPUT_CAPACITY,Finding.BLOCKING),
                new Observation(stamp(B,1,5),STANDARD,Power.ON,Probe.INPUT_RECIPE,Finding.BLOCKING)}) {
            expect(warmed.observe(candidate,candidate.stamp().tick()),
                    MachineStallExperiment.State.REJECTED, Next.RECHECK_SITE, 0, false);
        }
        var warm = see(warmed,B,5,Probe.OUTPUT_CAPACITY,Finding.BLOCKING);
        expect(warm, MachineStallExperiment.State.OUTPUT_BLOCKED, Next.REVIEW_OUTPUT, 1, true);
        assert baseline.probes() - warm.probes() == 1;
        expect(see(warmed,B,6,Probe.OUTPUT_CAPACITY,Finding.BLOCKING),
                MachineStallExperiment.State.REJECTED, Next.RECHECK_SITE, 0, false);
    }

    private static void contradictTheHintAndFollowTheOtherHypothesis() {
        var exp = new MachineStallExperiment(100);
        teachBlockedOutput(exp);
        expect(start(exp,B,1,4), MachineStallExperiment.State.PROBING, Next.CHECK_OUTPUT, 0, true);
        expect(see(exp,B,5,Probe.OUTPUT_CAPACITY,Finding.CLEAR),
                MachineStallExperiment.State.PROBING, Next.CHECK_INPUT, 1, true);
        expect(see(exp,B,6,Probe.INPUT_RECIPE,Finding.BLOCKING),
                MachineStallExperiment.State.INPUT_MISMATCH, Next.REVIEW_FEED, 2, true);
        var c = scope("third", 3, "C");
        expect(start(exp,c,1,7), MachineStallExperiment.State.PROBING, Next.CHECK_INPUT, 0, false);
        expect(see(exp,c,8,Probe.INPUT_RECIPE,Finding.BLOCKING),
                MachineStallExperiment.State.INPUT_MISMATCH, Next.REVIEW_FEED, 1, false);
    }

    private static void uncertaintyIsNotBlockingAndClearedPreferenceDoesNotLoop() {
        var exp = new MachineStallExperiment(100);
        teachBlockedOutput(exp);
        expect(start(exp,B,1,4), MachineStallExperiment.State.PROBING, Next.CHECK_OUTPUT, 0, true);
        expect(see(exp,B,5,Probe.OUTPUT_CAPACITY,Finding.CLEAR),
                MachineStallExperiment.State.PROBING, Next.CHECK_INPUT, 1, true);
        expect(see(exp,B,6,Probe.INPUT_RECIPE,Finding.UNKNOWN),
                MachineStallExperiment.State.UNRESOLVED, Next.CHECK_OTHER_CAUSES, 2, true);
        expect(start(exp,scope("third",3,"C"),1,7),
                MachineStallExperiment.State.PROBING, Next.CHECK_INPUT, 0, false);
    }

    private static void expiresOnContextReloadReplacementAndAge() {
        var cases = new Scope[]{B,
                new Scope("new-launch","world","minecraft:overworld","new-trial",B.at(),B.block(),B.instance(),"owner"),
                new Scope("launch","other-world","minecraft:overworld","new-trial",B.at(),B.block(),B.instance(),"owner"),
                new Scope("launch","world","minecraft:the_nether","new-trial",B.at(),B.block(),B.instance(),"owner"),
                new Scope("launch","world","minecraft:overworld","new-trial",B.at(),B.block(),B.instance(),"other-owner"),
                new Scope("launch","world","minecraft:overworld","new-trial",B.at(),"example:other",B.instance(),"owner"),
                scope("rebuilt",1,"native-A-replaced"), B, B};
        for (int i = 0; i < cases.length; i++) {
            var exp = new MachineStallExperiment(10);
            teachBlockedOutput(exp);
            long tick = i == 7 ? 14 : 4;
            long epoch = i == 0 ? 2 : 1;
            Definition target = i == 8 ? CHANGED : STANDARD;
            expect(exp.start(stamp(cases[i],epoch,tick),target,Power.ON,Symptom.STALLED,tick),
                    MachineStallExperiment.State.PROBING, Next.CHECK_INPUT, 0, false);
        }
    }

    private static void blocksStalePowerAndParallelEpisodes() {
        var exp = new MachineStallExperiment(100);
        expect(exp.start(stamp(A,1,0),STANDARD,Power.ON,Symptom.STALLED,1),
                MachineStallExperiment.State.NEEDS_FRESH_SITE, Next.RECHECK_SITE, 0, false);
        expect(exp.start(stamp(A,1,1),STANDARD,Power.OFF,Symptom.STALLED,1),
                MachineStallExperiment.State.WAITING_FOR_POWER, Next.WAIT_FOR_POWER, 0, false);
        expect(exp.start(stamp(A,1,2),STANDARD,Power.ON,Symptom.RUNNING,2),
                MachineStallExperiment.State.NOT_STALLED, Next.OBSERVE_RUNNING, 0, false);
        expect(exp.start(stamp(A,1,2),STANDARD,Power.ON,Symptom.UNKNOWN,2),
                MachineStallExperiment.State.NEEDS_FRESH_SITE, Next.RECHECK_SITE, 0, false);
        expect(start(exp,A,1,2), MachineStallExperiment.State.PROBING, Next.CHECK_INPUT, 0, false);
        expect(start(exp,B,1,3), MachineStallExperiment.State.BUSY, Next.RECHECK_SITE, 0, false);
        expect(exp.observe(new Observation(stamp(A,1,3),STANDARD,Power.OFF,Probe.INPUT_RECIPE,Finding.BLOCKING),3),
                MachineStallExperiment.State.WAITING_FOR_POWER, Next.WAIT_FOR_POWER, 0, false);
        expect(start(exp,A,1,4), MachineStallExperiment.State.PROBING, Next.CHECK_INPUT, 0, false);
        expect(exp.observe(new Observation(stamp(A,2,5),STANDARD,Power.ON,Probe.INPUT_RECIPE,Finding.BLOCKING),5),
                MachineStallExperiment.State.REJECTED, Next.RECHECK_SITE, 0, false);
        expect(start(exp,B,2,6), MachineStallExperiment.State.PROBING, Next.CHECK_INPUT, 0, false);
        expect(exp.observe(new Observation(stamp(B,2,207),STANDARD,Power.ON,Probe.INPUT_RECIPE,Finding.BLOCKING),207),
                MachineStallExperiment.State.NEEDS_FRESH_SITE, Next.RECHECK_SITE, 0, false);
    }

    public static void main(String[] args) {
        warmCrossInstanceRequiresProofAndSavesOne();
        contradictTheHintAndFollowTheOtherHypothesis();
        uncertaintyIsNotBlockingAndClearedPreferenceDoesNotLoop();
        expiresOnContextReloadReplacementAndAge();
        blocksStalePowerAndParallelEpisodes();
        System.out.println("PASS bounded powered-machine diagnostic, fresh evidence and measured 2-to-1 probe reuse");
    }
}
