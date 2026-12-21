package longlong.worksite;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiFunction;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import java.util.List;
import java.util.Map;

public final class PowahOrbLuaTest {
    private static final String FN = "workshop.powah.orb";
    private static final String RECIPE = "powah:energizing/nitro_crystal";
    private static final String ITEM = "powah:crystal_nitro";
    private static final List<PowahOrbApi.Slot> INPUT = List.of(new PowahOrbApi.Slot(1, "minecraft:nether_star", 1));
    private static final List<PowahOrbApi.Slot> OUTPUT = List.of(new PowahOrbApi.Slot(0, ITEM, 16));

    private static PowahOrbApi.Evidence evidence(boolean flag, boolean fresh, boolean match,
                                                 long stored, long capacity, long scaled) {
        return new PowahOrbApi.Evidence(flag, fresh, match, stored, capacity, scaled, RECIPE, ITEM, 16);
    }

    public static void main(String[] args) {
        new Observer();
        var fn = ApiRegistry.function(FN);
        assert fn.positionals().size() == 3 : fn;
        assert ApiTester.lint().isEmpty();
        reject(fn, List.of("101", 64, 8, 123));
        reject(fn, List.of("invalid", true, 8));
        run(PowahOrbApi.readback(evidence(true, true, true, 5_000_000, 24_000_000, 24_000_000), INPUT, 41),
                "observed", "matching_recipe", 5_000_000, 24_000_000, 19_000_000, 1, "minecraft:nether_star", 1);
        run(PowahOrbApi.readback(evidence(true, true, true, 2, 30, 30), INPUT, 41),
                "observed", "matching_recipe", 2, 30, 28, 1, "minecraft:nether_star", 1);
        run(PowahOrbApi.readback(evidence(false, true, false, 0, 0, 20), OUTPUT, 41),
                "observed", "idle", -1, -1, -1, 0, ITEM, 16);
        run(PowahOrbApi.readback(evidence(false, false, false, 0, 0, 20), List.of(), 41),
                "observed", "idle", -1, -1, -1, -1, "", -1);
        for (var contradicted : List.of(evidence(true, false, true, 4, 20, 20),
                evidence(true, true, false, 4, 20, 20), evidence(false, true, true, 4, 20, 20),
                evidence(true, true, true, 4, 21, 20), evidence(true, true, true, -1, 20, 20),
                evidence(true, true, true, 20, 20, 20),
                evidence(true, true, true, 0, 9_007_199_254_740_992L, 9_007_199_254_740_992L))) {
            run(PowahOrbApi.readback(contradicted, INPUT, 41), "observed", "unconfirmed_recipe",
                    -1, -1, -1, 1, "minecraft:nether_star", 1);
        }
        run(PowahOrbApi.readback(evidence(true, true, true, 4, 20, 20), OUTPUT, 41),
                "observed", "unconfirmed_recipe", -1, -1, -1, 0, ITEM, 16);
        run(PowahOrbApi.readback(null, OUTPUT, 41), "observed", "unconfirmed_recipe",
                -1, -1, -1, 0, ITEM, 16);
        run(PowahOrbApi.readback(null, List.of(INPUT.getFirst(), INPUT.getFirst()), 41),
                "adapter_unavailable", "unknown", -1, -1, -1, -1, "", -1);
        for (String reason : List.of("unavailable", "adapter_unavailable", "mod_unavailable", "version_unsupported")) {
            run(PowahOrbApi.unavailable(reason), reason, "unknown", -1, -1, -1, -1, "", -1);
        }
        System.out.println("PASS native MineAI 0.1.4 Lua VM: scaled FE, fresh recipe, actual slots and withheld negatives; world responses are fixtures");
    }

    private static void reject(ApiFunction fn, List<Object> args) {
        try {
            fn.decode(fn.named(args, Map.of()));
            throw new AssertionError("invalid arguments unexpectedly accepted");
        } catch (ApiFunction.BadArgument expected) {
            // Rejected before reaching the registered callback.
        }
    }

    private static void run(PowahOrbApi.Orb reply, String status, String state, long stored, long required,
                            long remainder, int idx, String held, int count) {
        String lua = """
                local r = workshop.powah.orb(123, 64, -5)
                assert(r.status == '%s' and r.state == '%s')
                assert(r.stored_fe == %d and r.required_fe == %d and r.remaining_fe == %d)
                if r.state == 'matching_recipe' then
                  assert(r.recipe == '%s' and r.expected_item == '%s' and r.expected_count == 16)
                else
                  assert(r.recipe == '' and r.expected_item == '' and r.expected_count == -1)
                end
                if %d < 0 then
                  assert(#r.slots == 0)
                else
                  assert(#r.slots == 1 and r.slots[1].index == %d and r.slots[1].item == '%s' and r.slots[1].count == %d)
                end
                if r.status == 'observed' then assert(r.tick == 41) else assert(r.tick == -1) end
                return r.state
                """.formatted(status, state, stored, required, remainder, RECIPE, ITEM, idx, idx, held, count);
        var fn = ApiRegistry.function(FN);
        ScriptRun script = ScriptEngine.IN_USE.start("powah-orb-fixture", lua,
                ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE), line -> {});
        try {
            var start = script.start();
            assert start instanceof ScriptRun.Call : start;
            var call = (ScriptRun.Call) start;
            assert call.function().equals(FN) : call;
            assert fn.decode(fn.named(call.args(), call.options())).equals(new PowahOrbApi.At(123, 64, -5));
            var end = script.resume(ScriptRun.Result.ok(fn.returns().encode(reply)));
            assert end instanceof ScriptRun.Done d && d.ok() && state.equals(d.value()) : end;
        } finally {
            script.close();
        }
    }
}
