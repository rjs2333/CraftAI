package longlong.worksite;

import com.dwinovo.numen.agent.script.ApiReply;
import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import com.dwinovo.numen.sdk.Dispatcher;
import java.util.ArrayList;
import java.util.List;
import longlong.worksite.Ae2ProcessingApi.Material;
import longlong.worksite.Ae2ProcessingApi.Output;
import longlong.worksite.Ae2ProcessingApi.Pattern;

public final class Ae2ProcessingLuaTest {
    private static final String FN = "workshop.ae2.processing_routes";
    private static final String ID = "mekanism:dust_iron";
    private static final Material INPUT = new Material("item", "minecraft:iron_ore", 1, false);
    private static final Material WATER = new Material("fluid", "minecraft:water", 250, false);
    private static final Material DUST = new Material("item", ID, 2, false);
    private static final Material CUSTOM = new Material("item", ID, 3, true);
    private static final Material OTHER = new Material("item", "minecraft:gravel", 1, false);
    private static final Output EXACT = new Output(DUST, true, false);
    private static final Output VARIANT = new Output(CUSTOM, false, true);
    private static final Output NOT_TARGET = new Output(OTHER, false, false);

    public static void main(String[] args) {
        new Observer();
        assert ApiTester.lint().isEmpty(): ApiTester.lint();
        var fn = ApiRegistry.function(FN);
        assert fn != null && fn.positionals().size() == 4;
        var primary = new Pattern(List.of(INPUT, WATER), List.of(EXACT, NOT_TARGET));
        var byproduct = new Pattern(List.of(INPUT), List.of(NOT_TARGET, EXACT));
        var differentComponents = new Pattern(List.of(), List.of(VARIANT));
        var otherItem = new Pattern(List.of(), List.of(NOT_TARGET));
        var reading = Ae2ProcessingApi.project(77, "active", List.of(primary, differentComponents, otherItem, byproduct), false);
        assert reading.status().equals("observed") && reading.target_status().equals("matches") && reading.routes().size() == 2 : reading;
        assert reading.routes().getFirst().role().equals("primary") && reading.routes().getFirst().target_amount() == 2 : reading;
        assert reading.routes().getLast().role().equals("byproduct") && reading.routes().getLast().target_amount() == 2 : reading;
        assert Ae2ProcessingApi.project(78, "active", List.of(differentComponents), false).target_status().equals("variant_only");
        assert Ae2ProcessingApi.project(78, "inactive", List.of(otherItem), false).target_status().equals("none");
        assert Ae2ProcessingApi.project(78, "booting", List.of(), false).target_status().equals("none");
        assert Ae2ProcessingApi.project(78, "inactive", List.of(primary), false).routes().size() == 1;
        var uncertain = Ae2ProcessingApi.project(79, "active", List.of(otherItem), true);
        assert uncertain.status().equals("partial") && uncertain.target_status().equals("unknown") && uncertain.routes().isEmpty();
        var mixed = Ae2ProcessingApi.project(79, "active", List.of(primary), true);
        assert mixed.status().equals("partial") && mixed.target_status().equals("matches") && mixed.routes().size() == 1;
        assert Ae2ProcessingApi.project(79, "active", List.of(new Pattern(List.of(), List.of(EXACT))), false).status().equals("partial");
        assert Ae2ProcessingApi.project(79, "active", List.of(new Pattern(List.of(), List.of())), false).status().equals("partial");
        var tooLarge = new Output(new Material("item", ID, (1L << 53) - 1, false), true, false);
        var overflow = Ae2ProcessingApi.project(79, "active", List.of(new Pattern(List.of(INPUT), List.of(tooLarge, EXACT))), false);
        assert overflow.status().equals("partial") && overflow.routes().isEmpty();
        assert Ae2ProcessingApi.project(-1, "active", List.of(primary), false).routes().isEmpty();

        lua(reading, "12,64,-8,'mekanism:dust_iron'", """
                assert(r.status=='observed' and r.provider=='active' and r.target_status=='matches' and r.tick==77)
                assert(#r.routes==2 and r.routes[1].role=='primary' and r.routes[2].role=='byproduct')
                assert(r.routes[1].target_amount==2 and r.routes[2].target_amount==2)
                assert(r.routes[1].inputs[1].kind=='item' and r.routes[1].inputs[1].amount==1)
                assert(r.routes[1].inputs[2].kind=='fluid' and r.routes[1].inputs[2].amount==250)
                assert(r.routes[2].outputs[1].id=='minecraft:gravel' and not r.routes[2].outputs[2].customized)
                """, "observed");
        lua(null, "12,64,-8,'mekanism:dust_iron'", """
                assert(r.status=='unavailable' and r.target_status=='unknown' and r.tick==-1)
                assert(r.provider=='unknown' and #r.routes==0)
                """, "unavailable");
        lua(null, "12,64,-8,'not a registry id'", """
                assert(r.status=='invalid_item' and r.tick==-1 and #r.routes==0)
                """, "invalid_item");
        System.out.println("PASS AE2 installed processing route Lua schema, variants, byproducts, uncertainty, and no-body denial; no game launched");
    }

    private static void lua(Ae2ProcessingApi.Reading reading, String arguments, String assertions, String expected) {
        var fn = ApiRegistry.function(FN);
        var script = "local r=workshop.ae2.processing_routes(" + arguments + ")\n" + assertions + "\n"
                + "assert(r.craftable==nil and r.network==nil and r.actions==nil)\nreturn r.status";
        var run = ScriptEngine.IN_USE.start("ae2-provider-locked-sdk", script,
                ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE), line -> {});
        try {
            var start = run.start();
            assert start instanceof ScriptRun.Call : start;
            var call = (ScriptRun.Call) start;
            assert call.function().equals(FN);
            var args = (Ae2ProcessingApi.Target)fn.decode(fn.named(call.args(), call.options()));
            assert args.x() == 12 && args.y() == 64 && args.z() == -8 : args;
            var inv = Dispatcher.invocation(call);
            assert Dispatcher.runsOnServer(inv);
            Object result;
            if (reading == null) {
                var replies = new ArrayList<String>();
                Dispatcher.serve(inv.function(), inv.args(), null, "ae2-provider-no-body", replies::add);
                assert replies.size() == 1 : replies;
                var reply = ApiReply.parse(replies.getFirst());
                assert reply.ok() : reply;
                result = reply.value();
            } else result = fn.returns().encode(reading);
            var done = run.resume(ScriptRun.Result.ok(result));
            assert done instanceof ScriptRun.Done d && d.ok() && expected.equals(d.value()) : done;
        } finally { run.close(); }
    }
}
