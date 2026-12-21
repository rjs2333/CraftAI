package longlong.worksite;

import com.dwinovo.numen.agent.script.ApiReply;
import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.Dispatcher;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import longlong.learning.MachineStallExperiment.Finding;
import longlong.learning.MachineTrialEvidence.Power;
import longlong.worksite.ProductionDiagnosisApi.ProductionDiagnosisReading;
import longlong.worksite.ProductionDiagnosisApi.Pulse;

public final class ProductionDiagnosisLuaTest {
    static final String FN = "workshop.production.diagnose";
    static final String ID = "mekanism:processing/iron/dust/from_ore";

    public static void main(String[] args) throws Exception {
        new Observer();
        assert ApiRegistry.function(FN).positionals().size() == 6;
        assert ApiRegistry.function("workshop.production.observe").positionals().size() == 7;
        assert ProductionDiagnosisApi.canFit(62,2,64) == Finding.CLEAR;
        assert ProductionDiagnosisApi.canFit(63,2,64) == Finding.BLOCKING;
        assert ProductionDiagnosisApi.canFit(0,2,0) == Finding.UNKNOWN;
        assert ProductionDiagnosisApi.canFit(-1,2,64) == Finding.UNKNOWN;
        assert ProductionDiagnosisApi.canFit(Integer.MAX_VALUE,2,Integer.MAX_VALUE) == Finding.BLOCKING;
        var sample = new Pulse(10,0,100,Power.ON);
        assert sample.readable() && !new Pulse(15,0,100,Power.OFF).readable();
        assert !ProductionDiagnosisApi.tooFar(sample,new Pulse(14,0,100,Power.ON));
        assert ProductionDiagnosisApi.tooFar(sample,new Pulse(10,0,100,Power.ON));
        assert ProductionDiagnosisApi.tooFar(sample,new Pulse(110,0,100,Power.ON));
        assert ProductionDiagnosisApi.tooFar(sample,new Pulse(14,0,7,Power.ON));

        lua(null, "assert(r.state=='NEEDS_FRESH_SITE' and r.evidence=='withheld' and r.tick==-1 and r.probes==0)");
        lua(new ProductionDiagnosisReading("PROBING","CHECK_OUTPUT",0,true,"probe_requested",31,3,"","",""),
                "assert(r.state=='PROBING' and r.next=='CHECK_OUTPUT' and r.used_hint and r.qualification_samples==3 and r.probe=='')");
        lua(new ProductionDiagnosisReading("INPUT_MISMATCH","REVIEW_FEED",2,true,"probe_observed",32,3,
                        "INPUT_RECIPE","COMPANION_HAND","BLOCKING"),
                "assert(r.state=='INPUT_MISMATCH' and r.next=='REVIEW_FEED' and r.probes==2 and r.feed_origin=='COMPANION_HAND' and r.finding=='BLOCKING')");
        lua(new ProductionDiagnosisReading("NOT_STALLED","OBSERVE_RUNNING",2,true,"recovery_progress_observed",37,3,
                        "INPUT_RECIPE","MACHINE_INPUT","CLEAR"),
                "assert(r.state=='NOT_STALLED' and r.evidence=='recovery_progress_observed' and r.finding=='CLEAR' and r.delivered==nil)");
        lua(null, "puzzle_recovery", "assert(r.evidence=='withheld' and r.tick==-1)");
        lua(null, "puzzle_result", "assert(r.evidence=='withheld' and r.tick==-1)");
        lua(new ProductionDiagnosisReading("NOT_STALLED","OBSERVE_RUNNING",1,false,"puzzle_native_output_observed",
                        102,3,"OUTPUT_CAPACITY","","CLEAR"), "puzzle_result",
                "assert(r.state=='NOT_STALLED' and r.evidence=='puzzle_native_output_observed' and r.probe=='OUTPUT_CAPACITY')");
        var running = new Pulse(102,20,200,Power.ON);
        assert ProductionDiagnosisApi.puzzleBaseline(running,1,1,0);
        assert !ProductionDiagnosisApi.puzzleBaseline(running,1,1,64);
        assert !ProductionDiagnosisApi.puzzleBaseline(running,2,1,0);
        assert !ProductionDiagnosisApi.puzzleBaseline(new Pulse(102,0,200,Power.ON),1,1,0);
        assert !ProductionDiagnosisApi.puzzleBaseline(new Pulse(102,20,200,Power.OFF),1,1,0);
        var finished = new Pulse(282,0,200,Power.ON);
        assert ProductionDiagnosisApi.puzzleOutput(running,finished,0,2,2,true);
        assert !ProductionDiagnosisApi.puzzleOutput(running,finished,1,2,2,true);
        assert !ProductionDiagnosisApi.puzzleOutput(running,finished,0,64,2,true);
        assert !ProductionDiagnosisApi.puzzleOutput(running,finished,0,2,2,false);
        assert !ProductionDiagnosisApi.puzzleOutput(running,new Pulse(281,0,200,Power.ON),0,2,2,true);
        assert !ProductionDiagnosisApi.puzzleOutput(running,new Pulse(283,0,201,Power.ON),0,2,2,true);
        assert !ProductionDiagnosisApi.puzzleOutput(running,new Pulse(703,0,200,Power.ON),0,2,2,true);
        System.out.println("PASS diagnosis: actual native Lua schema/no-body denial, fixed evidence DTO, bounded output-space and observation windows; positive live receipts pending");
    }

    private static void lua(ProductionDiagnosisReading fixture, String assertion) {
        lua(fixture, "diagnose", assertion);
    }

    private static void lua(ProductionDiagnosisReading fixture, String phase, String assertion) {
        var function = ApiRegistry.function(FN);
        String source = "local r=workshop.production.diagnose(1,64,2,'" + ID
                + "','held_if_empty','" + phase + "')\n" + assertion + "\nreturn r.state";
        var run = ScriptEngine.IN_USE.start("diagnosis_fixture", source, ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE), ignored -> {});
        try {
            var started = (ScriptRun.Call) run.start();
            assert FN.equals(started.function());
            assert function.decode(function.named(started.args(), started.options())).equals(
                    function.decode(function.named(List.of(1,64,2,ID,"held_if_empty",phase), Map.of())));
            var invocation = Dispatcher.invocation(started);
            assert Dispatcher.runsOnServer(invocation);
            Object reply;
            if (fixture != null) reply = function.returns().encode(fixture);
            else {
                var frames = new ArrayList<String>();
                Dispatcher.serve(invocation.function(),invocation.args(),null,"diagnosis-no-body",frames::add);
                assert frames.size() == 1;
                var decoded = ApiReply.parse(frames.getFirst());
                assert decoded.ok();
                reply = decoded.value();
            }
            var done = run.resume(ScriptRun.Result.ok(reply));
            assert done instanceof ScriptRun.Done d && d.ok()
                    && (fixture == null ? "NEEDS_FRESH_SITE" : fixture.state()).equals(d.value()) : done;
        } finally { run.close(); }
    }
}
