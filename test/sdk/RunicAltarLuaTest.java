package longlong.worksite;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import java.util.Collections;
import java.util.List;

public final class RunicAltarLuaTest {
    private static final String FN = "workshop.runic.altar";

    public static void main(String[] args) {
        new Observer();
        assert ApiTester.lint().isEmpty();
        var ports = List.of(List.of("energy_input", "item_input", "item_output"), List.of("item_output"), List.<String>of());
        var formed = RunicAltarApi.observed(true, ports, 80);
        assert formed.eligibleCells() == 2 && formed.allowed().equals(List.of(new RunicAltarApi.Role("energy_input", 1),
                new RunicAltarApi.Role("item_input", 1), new RunicAltarApi.Role("item_output", 2)));
        round(formed, "assert(r.shape == 'formed_reported' and r.ports == 'template_only' and #r.allowed == 3)");
        round(RunicAltarApi.observed(false, ports, 81),
                "assert(r.shape == 'unformed_reported' and r.ports == 'template_only' and #r.allowed == 3)");
        round(RunicAltarApi.observed(true, List.of(List.of("item_output", "item_output")), 83),
                "assert(r.shape == 'formed_reported' and r.ports == 'unavailable' and #r.allowed == 0)");
        round(RunicAltarApi.observed(false, List.of(List.of("fluid_input")), 84),
                "assert(r.shape == 'unformed_reported' and r.ports == 'unavailable')");
        round(RunicAltarApi.observed(true, Collections.nCopies(257, List.of("energy_input")), 85),
                "assert(r.shape == 'formed_reported' and r.ports == 'unavailable')");
        var stock = new java.util.ArrayList<List<String>>();
        stock.addAll(Collections.nCopies(557, List.of()));
        stock.addAll(Collections.nCopies(11, List.of("energy_input", "item_input", "item_output")));
        round(RunicAltarApi.observed(true, stock, 86),
                "assert(r.ports == 'template_only' and r.eligible_cells == 11 and #r.allowed == 3 and r.allowed[1].cells == 11)");
        round(RunicAltarApi.unavailable("mod_unavailable"),
                "assert(r.status == 'mod_unavailable' and r.shape == 'unknown' and r.ports == 'unavailable')");
        System.out.println("PASS MineAI Lua VM altar API: formation and allowed template roles remain distinct; no world started");
    }

    private static void round(RunicAltarApi.Altar reply, String expectation) {
        var fn = ApiRegistry.function(FN);
        String lua = "local r = workshop.runic.altar(4, 64, -9)\n" + expectation + "\nreturn r.status";
        ScriptRun script = ScriptEngine.IN_USE.start("altar-fixture", lua,
                ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE), line -> {});
        try {
            var step = script.start();
            assert step instanceof ScriptRun.Call : step;
            var call = (ScriptRun.Call) step;
            assert call.function().equals(FN) : call;
            assert fn.decode(fn.named(call.args(), call.options())).equals(new RunicAltarApi.At(4, 64, -9));
            var end = script.resume(ScriptRun.Result.ok(fn.returns().encode(reply)));
            assert end instanceof ScriptRun.Done d && d.ok() && reply.status().equals(d.value()) : end;
        } finally {
            script.close();
        }
    }
}
