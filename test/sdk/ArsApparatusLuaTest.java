package longlong.worksite;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.api.NumenPlugins;
import com.dwinovo.numen.sdk.ApiFunction;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public final class ArsApparatusLuaTest {
    private static final String FN = "workshop.ars.apparatus_recipe";
    private static final String ID = "kubejs:enchanting_apparatus/unobtainium_allthemodium_alloy_block";
    private static final ArsApparatusApi.ArsApparatusSelector REAGENT = new ArsApparatusApi.ArsApparatusSelector("item", "ars_nouveau:source_gem_block", 1);
    private static final ArsApparatusApi.ArsApparatusSelector HEART = new ArsApparatusApi.ArsApparatusSelector("item", "allthemodium:piglich_heart_block", 1);
    private static final ArsApparatusApi.ArsApparatusSelector METAL = new ArsApparatusApi.ArsApparatusSelector("tag", "c:storage_blocks/unobtainium", 1);
    private static final ArsApparatusApi.ArsApparatusOutput ALLOY = new ArsApparatusApi.ArsApparatusOutput("allthemodium:unobtainium_allthemodium_alloy_block", 1);

    public static void main(String[] args) {
        // Dedicated test registration; integration adds the same line to the shared Observer.
        NumenPlugins.register("workshop", n -> n.api("ars", "Read current Ars apparatus recipes.", ArsApparatusApi.class));
        var fn = ApiRegistry.function(FN);
        assert fn.positionals().size() == 1 && ApiTester.lint().isEmpty();
        reject(fn, List.of(true));
        reject(fn, List.of(ID, false));
        var recipe = ArsApparatusApi.exact(ID, REAGENT, List.of(HEART, METAL, HEART), ALLOY, 90000, 42);
        play(fn, recipe, "effective_exact", """
            assert(r.id == '%s' and r.source_cost == 90000 and r.tick == 42)
            assert(r.reagent.kind == 'item' and r.reagent.id == 'ars_nouveau:source_gem_block' and r.reagent.count == 1)
            assert(#r.pedestals == 3 and r.pedestals[2].kind == 'tag' and r.pedestals[2].id == 'c:storage_blocks/unobtainium')
            assert(r.pedestals[1].id == 'allthemodium:piglich_heart_block' and r.pedestals[3].id == r.pedestals[1].id)
            assert(r.result.item == 'allthemodium:unobtainium_allthemodium_alloy_block' and r.result.count == 1)
            """.formatted(ID));
        var changed = new ArrayList<>(List.of(METAL));
        var revised = ArsApparatusApi.exact(ID, HEART, changed, new ArsApparatusApi.ArsApparatusOutput(ALLOY.item(), 2), 0, 55);
        changed.clear();
        play(fn, revised, "effective_exact", """
            assert(r.id == '%s' and r.reagent.id == 'allthemodium:piglich_heart_block')
            assert(r.source_cost == 0 and r.result.count == 2 and #r.pedestals == 1 and r.tick == 55)
            """.formatted(ID));
        assert ArsApparatusApi.exact(ID, REAGENT, List.of(), ALLOY, 0, 0).status().equals("effective_exact");
        for (var failure : List.of(
                ArsApparatusApi.exact("opaque id", REAGENT, List.of(), ALLOY, 1, 9),
                ArsApparatusApi.exact(ID, new ArsApparatusApi.ArsApparatusSelector("alternative", "c:test", 1), List.of(), ALLOY, 1, 9),
                ArsApparatusApi.exact(ID, REAGENT, Collections.nCopies(17, HEART), ALLOY, 1, 9),
                ArsApparatusApi.exact(ID, REAGENT, List.of(new ArsApparatusApi.ArsApparatusSelector("item", "c:test", 2)), ALLOY, 1, 9),
                ArsApparatusApi.exact(ID, REAGENT, List.of(), new ArsApparatusApi.ArsApparatusOutput(ALLOY.item(), 0), 1, 9),
                ArsApparatusApi.exact(ID, REAGENT, List.of(), ALLOY, -1, 9),
                ArsApparatusApi.exact(ID, REAGENT, List.of(), ALLOY, 1, -1),
                ArsApparatusApi.exact(ID, REAGENT, List.of(), ALLOY, 1, 9_007_199_254_740_992L))) {
            empty(fn, failure, "unsupported_recipe");
        }
        for (var status : List.of("invalid_id", "missing_recipe", "wrong_recipe_type", "unavailable",
                "mod_unavailable", "version_unsupported", "adapter_unavailable")) {
            empty(fn, ArsApparatusApi.unavailable(status), status);
        }
        System.out.println("PASS actual MineAI Lua VM: Ars reagent, repeated pedestal inputs, fixed output, Source cost and withheld replies; native world replies are fixtures");
    }

    private static void reject(ApiFunction fn, List<Object> args) {
        try {
            fn.decode(fn.named(args, Map.of()));
            throw new AssertionError("invalid argument accepted");
        } catch (ApiFunction.BadArgument expected) {
            // Rejected before access to the world.
        }
    }

    private static void empty(ApiFunction fn, ArsApparatusApi.ArsApparatusRecipeObservation reply, String status) {
        play(fn, reply, status, """
            assert(r.id == '' and r.source_cost == -1 and r.tick == -1 and #r.pedestals == 0)
            assert(r.reagent.kind == '' and r.reagent.id == '' and r.reagent.count == -1)
            assert(r.result.item == '' and r.result.count == -1)
            """);
    }

    private static void play(ApiFunction fn, ArsApparatusApi.ArsApparatusRecipeObservation reply, String status, String assertions) {
        var lua = "local r = workshop.ars.apparatus_recipe('" + ID + "')\n" + assertions
                + "assert(r.status == '" + status + "' and r.available_source == nil and r.produced == nil)\nreturn r.status";
        var script = ScriptEngine.IN_USE.start("ars-apparatus-fixture", lua, ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE), line -> {});
        try {
            var start = script.start();
            assert start instanceof ScriptRun.Call : start;
            var call = (ScriptRun.Call) start;
            assert FN.equals(call.function()) && fn.decode(fn.named(call.args(), call.options())).equals(new ArsApparatusApi.ArsApparatusQuery(ID));
            var end = script.resume(ScriptRun.Result.ok(fn.returns().encode(reply)));
            assert end instanceof ScriptRun.Done d && d.ok() && status.equals(d.value()) : end;
        } finally {
            script.close();
        }
    }
}
