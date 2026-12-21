package longlong.worksite;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiFunction;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import java.util.List;
import java.util.Map;

public final class MekanismSpsPortLuaTest {
    private static final String FN = "workshop.mekanism_multiblock.sps_port";
    public static void main(String[] args) {
        new Observer();
        assert ApiTester.lint().isEmpty() : ApiTester.lint();
        var fn = ApiRegistry.function(FN);
        assert fn.positionals().size() == 3;
        for(var bad : List.<List<Object>>of(List.of(1,2),List.of(1,2,false),List.of(1,2,3,4))) {
            try {
                fn.decode(fn.named(bad,Map.of()));
                throw new AssertionError("invalid geometry args accepted");
            } catch (ApiFunction.BadArgument expected) {}
        }
        run(MekanismSpsPortApi.project(true,List.of("north"),false,true,301), """
            assert(r.status=='observed' and r.formation=='formed' and r.block=='mekanism:sps_port')
            assert(r.outside_face=='north' and r.chemical_mode=='input_mode' and r.chemical_auto_eject=='disabled')
            assert(r.declared_feedstock=='mekanism:polonium' and r.declared_product=='mekanism:antimatter')
            assert(r.coil_state=='linked' and r.tick==301 and r.power==nil and r.quantity==nil)
            """);
        run(MekanismSpsPortApi.project(true,List.of("up"),true,false,302), """
            assert(r.status=='observed' and r.outside_face=='up' and r.chemical_mode=='output_mode')
            assert(r.chemical_auto_eject=='enabled' and r.coil_state=='not_linked' and r.tick==302)
            """);
        run(MekanismSpsPortApi.project(false,List.of("west"),true,true,303), """
            assert(r.status=='unformed' and r.formation=='unformed' and r.tick==303)
            assert(r.outside_face=='' and r.chemical_mode=='unknown' and r.coil_state=='unknown')
            assert(r.declared_feedstock=='' and r.declared_product=='')
            """);
        for(var sample : List.of(
                MekanismSpsPortApi.project(true,List.of(),true,true,304),
                MekanismSpsPortApi.project(true,List.of("relative_left"),true,true,304),
                MekanismSpsPortApi.project(true,List.of("west","east"),true,true,305),
                MekanismSpsPortApi.project(true,List.of("south"),true,null,306))) {
            run(sample,"assert(r.status=='partial' and r.formation=='formed' and r.outside_face=='' and r.coil_state=='unknown')");
        }
        for(var sample : List.of(MekanismSpsPortApi.withheld("unavailable"),
                MekanismSpsPortApi.withheld("mod_unavailable"), MekanismSpsPortApi.withheld("version_unsupported"),
                MekanismSpsPortApi.project(true,List.of("east"),true,true,9_007_199_254_740_992L))) {
            run(sample,"assert(r.block=='' and r.formation=='unknown' and r.outside_face=='' and r.tick==-1)");
        }
        System.out.println("PASS original MineAI Lua VM: SPS one-valve fixture outcomes, independent modes and coil, unknown withheld; no world launched");
    }
    static void run(MekanismSpsPortApi.Port output, String checks) {
        var code = "local r="+FN+"(1,64,2)\nassert(r.write_policy=='read_only' and r.status=='"+output.status()+"')\n"
            +checks+"\nreturn r.status";
        var fn=ApiRegistry.function(FN);
        var run=ScriptEngine.IN_USE.start("craftai_sps_port",code,ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),x->{});
        try {
            assert run.start() instanceof ScriptRun.Call c && c.function().equals(FN)
                    && fn.decode(fn.named(c.args(),c.options())).equals(new MekanismSpsPortApi.Position(1,64,2));
            var result=run.resume(ScriptRun.Result.ok(fn.returns().encode(output)));
            assert result instanceof ScriptRun.Done d && d.ok() && d.value().equals(output.status()) : result;
        } finally { run.close(); }
    }
}
