package longlong.worksite;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import com.google.gson.JsonParser;

public final class MekanismLuaTest {
    private static final String RECIPE = "mekanism:processing/lategame/antimatter_pellet/from_gas";
    private static final String FN = "workshop.mekanism.crystallizing";
    private static final String EXACT = """
            {"type":"mekanism:crystallizing","input":{"chemical":"mekanism:antimatter","amount":1000},
              "output":{"id":"mekanism:pellet_antimatter"}}
            """;

    public static void main(String[] args) {
        new Observer();
        var fn = ApiRegistry.function(FN);
        assert fn.positionals().size() == 1 : fn;
        assert ApiTester.lint().isEmpty();
        run(EXACT, 1000, 1, "effective_exact");
        // Same recipe ID, but the supplied effective encoding changes; no stale cached counts.
        run(EXACT.replace("1000", "1750").replace("\"id\":", "\"count\":2,\"id\":"),
                1750, 2, "effective_exact");
        run(EXACT.replace("\"chemical\"", "\"tag\""), -1, -1, "unsupported_recipe");
        run(EXACT.replace("1000", "9007199254740993"), -1, -1, "unsupported_recipe");
        run(EXACT.replace("1000", "1.2"), -1, -1, "unsupported_recipe");
        run(EXACT.replace("1000", "0"), -1, -1, "unsupported_recipe");
        run(EXACT.replace("\"id\":", "\"components\":{},\"id\":"), -1, -1, "unsupported_recipe");
        run(EXACT.replace("crystallizing", "reaction"), -1, -1, "unsupported_recipe");
        run(null, -1, -1, "missing_recipe");
        System.out.println("PASS actual MineAI 0.1.4 Lua VM, API catalog, arguments and return fields; fixture world responses only");
    }

    private static void run(String encoding, long amount, int count, String status) {
        String lua = """
                local r = workshop.mekanism.crystallizing('%s')
                assert(r.status == '%s' and r.amount == %d and r.count == %d)
                if r.status == 'effective_exact' then
                  assert(r.id == '%s' and r.chemical == 'mekanism:antimatter')
                  assert(r.item == 'mekanism:pellet_antimatter' and r.tick == 27)
                else
                  assert(r.chemical == '' and r.item == '' and r.tick == -1)
                end
                return r.status
                """.formatted(RECIPE, status, amount, count, RECIPE);
        var fn = ApiRegistry.function(FN);
        ScriptRun script = ScriptEngine.IN_USE.start("crystallizing-fixture", lua,
                ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE), line -> {});
        try {
            var step = script.start();
            assert step instanceof ScriptRun.Call : step;
            var call = (ScriptRun.Call) step;
            assert call.function().equals(FN) : call;
            assert fn.decode(fn.named(call.args(), call.options())).equals(new MekanismRecipeApi.Query(RECIPE));
            var reply = encoding == null ? MekanismRecipeApi.unavailable("missing_recipe")
                    : MekanismRecipeApi.exact(RECIPE, JsonParser.parseString(encoding), 27);
            var end = script.resume(ScriptRun.Result.ok(fn.returns().encode(reply)));
            assert end instanceof ScriptRun.Done d && d.ok() && status.equals(d.value()) : end;
        } finally {
            script.close();
        }
    }
}
