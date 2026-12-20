package longlong.worksite;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiFunction;
import java.util.List;
import java.util.Map;

public final class AtmAlloyLuaTest {
    private static final String FN = "workshop.atm.awakened_alloy";
    private record FixtureStack(boolean sameId, String name, int unbreaking, String extra, int quantity) {}
    private static final String AWAKENED = "Awakened Unobtainium-Vibranium Alloy Block";
    private static final FixtureStack PLAIN = slot("", 0, "", 1);
    private static final FixtureStack EXACT = slot(AWAKENED, 1, "", 1);

    public static void main(String[] args) {
        new Observer();
        var fn = ApiRegistry.function(FN);
        assert fn.positionals().isEmpty();
        rejectsExtraArguments(fn, List.of("minecraft:diamond"), Map.of());
        rejectsExtraArguments(fn, List.of(), Map.of("target", 999));
        var mix = List.of(slot("", 0, "", 14), EXACT,
                slot(AWAKENED, 0, "", 3), slot("", 1, "", 4), slot(AWAKENED, 2, "", 5),
                slot(AWAKENED, 1, "extra patch", 6), new FixtureStack(false, AWAKENED, 1, "", 60));
        run(measure(mix, 90), "observed", 14, 1, 18, 1, 90);
        run(measure(List.of(EXACT, slot(AWAKENED, 1, "", 3)), 91), "observed", 0, 4, 0, 0, 91);
        run(measure(List.of(), 92), "observed", 0, 0, 0, 2, 92);
        run(AtmAlloyApi.unavailable("item_unavailable"), "item_unavailable", -1, -1, -1, -1, -1);
        run(AtmAlloyApi.unavailable("signature_unavailable"), "signature_unavailable", -1, -1, -1, -1, -1);
        run(AtmAlloyApi.unavailable("unavailable"), "unavailable", -1, -1, -1, -1, -1);
        System.out.println("PASS real MineAI Lua VM: separate stock alloy groups, shortfall and unavailable; component fixture only");
    }

    private static FixtureStack slot(String name, int unbreaking, String extra, int n) {
        return new FixtureStack(true, name, unbreaking, extra, n);
    }

    private static AtmAlloyApi.Result measure(List<FixtureStack> bag, long tick) {
        var counts = AtmAlloyApi.group(bag, FixtureStack::sameId, (a, b) -> a.name.equals(b.name)
                        && a.unbreaking == b.unbreaking && a.extra.equals(b.extra),
                FixtureStack::quantity, PLAIN, EXACT);
        return AtmAlloyApi.observed(counts, tick);
    }

    private static void rejectsExtraArguments(ApiFunction fn, List<Object> args, Map<String, Object> options) {
        try {
            fn.decode(fn.named(args, options));
            throw new AssertionError("argument unexpectedly accepted");
        } catch (ApiFunction.BadArgument expected) {
            // Host decoder must fail before the world callback.
        }
    }

    private static void run(AtmAlloyApi.Result reply, String status, long plain, long awake,
                            long other, long gap, long tick) {
        String lua = """
                local r = workshop.atm.awakened_alloy()
                assert(r.status == '%s' and r.ordinary == %d and r.awakened == %d and r.other == %d)
                assert(r.stock_target == 2 and r.stock_shortfall == %d and r.tick == %d)
                return r.status
                """.formatted(status, plain, awake, other, gap, tick);
        var fn = ApiRegistry.function(FN);
        ScriptRun script = ScriptEngine.IN_USE.start("atm-alloy-fixture", lua,
                ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE), line -> {});
        try {
            var step = script.start();
            assert step instanceof ScriptRun.Call : step;
            var call = (ScriptRun.Call) step;
            assert call.function().equals(FN) : call;
            assert call.args().isEmpty() : call;
            var end = script.resume(ScriptRun.Result.ok(fn.returns().encode(reply)));
            assert end instanceof ScriptRun.Done d && d.ok() && status.equals(d.value()) : end;
        } finally {
            script.close();
        }
    }
}
