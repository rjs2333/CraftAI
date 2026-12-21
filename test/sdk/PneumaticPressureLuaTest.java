package longlong.worksite;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiFunction;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class PneumaticPressureLuaTest {
    private static final String ID = "pneumaticcraft:pressure_chamber/compressed_iron_ingot";
    private static final String FN = "workshop.pneumatic.pressure_recipe";
    private static final String ITEM = "pneumaticcraft:ingot_iron_compressed";
    private static final PneumaticPressureApi.Input TAG = new PneumaticPressureApi.Input("tag", "c:ingots/iron", 1);
    private static final PneumaticPressureApi.Input DIRECT = new PneumaticPressureApi.Input("item", "minecraft:iron_ingot", 2);
    private static final PneumaticPressureApi.Output ONE = new PneumaticPressureApi.Output(ITEM, 1);

    public static void main(String[] args) {
        new Observer();
        var spec = ApiRegistry.function(FN);
        assert spec.positionals().size() == 1 && ApiTester.lint().isEmpty();
        reject(spec, List.of(true));
        reject(spec, List.of(ID, false));
        var tag = new JsonObject();
        tag.addProperty("tag", "c:ingots/iron");
        var direct = new JsonObject();
        direct.addProperty("item", "minecraft:iron_ingot");
        assert PneumaticPressureApi.selector(tag, 1).equals(TAG);
        assert PneumaticPressureApi.selector(direct, 2).equals(DIRECT);
        var wrapped = new JsonArray();
        wrapped.add(direct);
        var numeric = new JsonObject();
        numeric.addProperty("tag", 42);
        var components = direct.deepCopy();
        components.add("components", new JsonObject());
        var custom = new JsonObject();
        custom.addProperty("type", "neoforge:custom");
        for (var unsupported : List.of(wrapped, numeric, components, custom)) {
            assert PneumaticPressureApi.selector(unsupported, 1) == null : unsupported;
        }
        run(PneumaticPressureApi.exact(ID, 2.0, List.of(TAG), List.of(ONE), 42),
                "effective_exact", 2.0, "tag", "c:ingots/iron", 1, 1, 42);
        // Same id, separately supplied world reads. The actual reload event is a later game test.
        var altered = new ArrayList<>(List.of(DIRECT));
        var revised = PneumaticPressureApi.exact(ID, 3.25, altered,
                List.of(new PneumaticPressureApi.Output(ITEM, 3)), 65);
        altered.clear();
        run(revised, "effective_exact", 3.25, "item", "minecraft:iron_ingot", 2, 3, 65);
        for (double invalid : new double[] {Double.NaN, Double.POSITIVE_INFINITY, -1.0, 0.0, 10_001.0}) {
            unavailable(PneumaticPressureApi.exact(ID, invalid, List.of(TAG), List.of(ONE), 42), "unsupported_recipe");
        }
        unavailable(PneumaticPressureApi.exact(ID, 2.0,
                List.of(new PneumaticPressureApi.Input("alternative", "c:ingots/iron", 1)), List.of(ONE), 42),
                "unsupported_recipe");
        unavailable(PneumaticPressureApi.exact(ID, 2.0, List.of(TAG),
                List.of(new PneumaticPressureApi.Output(ITEM, -1)), 42), "unsupported_recipe");
        unavailable(PneumaticPressureApi.exact(ID, 2.0, List.of(), List.of(ONE), 42), "unsupported_recipe");
        unavailable(PneumaticPressureApi.exact(ID, 2.0, List.of(TAG), List.of(), 42), "unsupported_recipe");
        unavailable(PneumaticPressureApi.exact(ID, 2.0, List.of(TAG), List.of(ONE), -1), "unsupported_recipe");
        unavailable(PneumaticPressureApi.exact("malformed id", 2.0, List.of(TAG), List.of(ONE), 42),
                "unsupported_recipe");
        for (String status : List.of("invalid_id", "missing_recipe", "wrong_recipe_type", "mod_unavailable",
                "version_unsupported", "unavailable", "adapter_unavailable")) {
            unavailable(PneumaticPressureApi.unavailable(status), status);
        }
        System.out.println("PASS actual MineAI 0.1.4 Lua VM, fixed-pressure recipe definition and bounded reply cases; native world responses are fixtures");
    }

    private static void reject(ApiFunction fn, List<Object> args) {
        try {
            fn.decode(fn.named(args, Map.of()));
            throw new AssertionError("invalid SDK parameter unexpectedly accepted");
        } catch (ApiFunction.BadArgument expected) {
            // The call is rejected before any access to the world.
        }
    }

    private static void unavailable(PneumaticPressureApi.PressureRecipeResult reply, String status) {
        run(reply, status, -1, "", "", -1, -1, -1);
    }

    private static void run(PneumaticPressureApi.PressureRecipeResult reply, String status, double pressure,
                            String kind, String selector, int in, int out, long tick) {
        String lua = """
                local r = workshop.pneumatic.pressure_recipe('%s')
                assert(r.status == '%s' and r.required_bar == %s and r.tick == %d)
                assert(r.actual_pressure == nil and r.produced == nil)
                if r.status == 'effective_exact' then
                  assert(r.id == '%s' and #r.inputs == 1 and #r.outputs == 1)
                  assert(r.inputs[1].kind == '%s' and r.inputs[1].selector == '%s' and r.inputs[1].count == %d)
                  assert(r.outputs[1].item == '%s' and r.outputs[1].count == %d)
                else
                  assert(r.id == '' and #r.inputs == 0 and #r.outputs == 0)
                end
                return r.status
                """.formatted(ID, status, Double.toString(pressure), tick, ID, kind, selector, in, ITEM, out);
        var fn = ApiRegistry.function(FN);
        ScriptRun script = ScriptEngine.IN_USE.start("pneumatic-pressure-fixture", lua,
                ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE), line -> {});
        try {
            var start = script.start();
            assert start instanceof ScriptRun.Call : start;
            var call = (ScriptRun.Call) start;
            assert call.function().equals(FN) : call;
            assert fn.decode(fn.named(call.args(), call.options())).equals(new PneumaticPressureApi.Query(ID));
            var end = script.resume(ScriptRun.Result.ok(fn.returns().encode(reply)));
            assert end instanceof ScriptRun.Done d && d.ok() && status.equals(d.value()) : end;
        } finally {
            script.close();
        }
    }
}
