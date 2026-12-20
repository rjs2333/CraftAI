package longlong.worksite;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiFunction;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import longlong.worksite.MekanismMachineSidesApi.Matrix;
import longlong.worksite.MekanismMachineSidesApi.MekanismMachineSidesObservation;
import longlong.worksite.MekanismMachineSidesApi.ReadFace;

public final class MekanismMachineSidesLuaTest {
    static final String FN = "workshop.mekanism_machine.sides";
    static final String NEW = "fixture_new:unknown_issued_machine";
    static final Map<String,String> SOUTH = Map.of("front","south","back","north",
            "left","west","right","east","top","up","bottom","down");
    static final Map<String,String> WEST = Map.of("front","west","back","east",
            "left","north","right","south","top","up","bottom","down");

    public static void main(String[] args) throws Exception {
        new Observer();
        // The integrated production Observer owns the group; test that exact registration.
        assert ApiTester.lint().isEmpty() : ApiTester.lint();
        var fn = ApiRegistry.function(FN);
        assert fn.positionals().size() == 3;
        for (List<Object> bad : List.<List<Object>>of(List.of(1, 64), List.of(1, 64, false), List.of(1, 64, 2, 0))) {
            try { fn.decode(fn.named(bad, Map.of())); throw new AssertionError("bad positional schema accepted"); }
            catch (ApiFunction.BadArgument expected) { /* rejected in native schema */ }
        }
        Matrix newType = sheet(SOUTH, Map.of("item",Set.of("none", "input_1","output_2"),
                "energy",Set.of("none","input","output")),
                Map.of("item/front",new ReadFace(true,"input_1",true,false),
                       "item/back",new ReadFace(true,"output_2",false,true),
                       "item/top",new ReadFace(false,"none",null,null),
                       "item/left",new ReadFace(true,"input_1",true,false),
                       "energy/front",new ReadFace(true,"output",false,true)));
        var e = MekanismMachineSidesApi.project(NEW,newType,37);
        assert e.status().equals("observed") && e.faces().size()==6 : e;
        lua(e, """
                assert(r.block=='fixture_new:unknown_issued_machine' and r.facing=='south' and r.tick==37)
                assert(#r.faces==6 and r.faces[1].relative=='front' and r.faces[1].direction=='south')
                assert(r.faces[3].relative=='left' and r.faces[3].direction=='west')
                assert(r.faces[4].relative=='right' and r.faces[4].direction=='east')
                local item=r.faces[1].channels[1]
                local energy=r.faces[1].channels[2]
                assert(item.resource=='item' and item.mode=='input_1' and item.input=='allowed' and item.output=='blocked')
                assert(#item.supported_modes==3 and item.native_side=='enabled')
                assert(energy.resource=='energy' and energy.mode=='output' and energy.input=='blocked' and energy.output=='allowed')
                assert(r.faces[1].channels[3].native_side=='not_configurable' and r.faces[1].channels[3].input=='unknown')
                assert(r.faces[2].channels[1].mode=='output_2' and r.faces[2].channels[1].output=='allowed')
                assert(r.faces[3].channels[1].input=='allowed' and r.faces[3].channels[1].output=='blocked')
                assert(r.faces[5].channels[1].native_side=='disabled_by_machine' and r.faces[5].channels[1].mode=='none')
                assert(r.faces[6].channels[1].native_side=='enabled' and r.faces[6].channels[1].mode=='none')
                """);
        var another = MekanismMachineSidesApi.project("fixture_new:fluid_processor",sheet(WEST,
                Map.of("fluid",Set.of("none","input"),"chemical",Set.of("none","output_1","output_2")),
                Map.of("fluid/back",new ReadFace(true,"input",true,false),
                       "chemical/left",new ReadFace(true,"output_1",false,true),
                       "chemical/right",new ReadFace(true,"output_2",false,true))),38);
        lua(another,"""
                assert(r.facing=='west' and r.faces[2].direction=='east' and r.tick==38)
                assert(r.faces[2].channels[3].resource=='fluid' and r.faces[2].channels[3].input=='allowed')
                assert(r.faces[3].channels[4].mode=='output_1' and r.faces[4].channels[4].mode=='output_2')
                assert(r.faces[3].direction=='north' and r.faces[4].direction=='south')
                """);
        var partial = MekanismMachineSidesApi.project(NEW,sheet(SOUTH,
                Map.of("item",Set.of("none","input"),"energy",Set.of("none","custom")),
                Map.of("item/front",new ReadFace(true,"input",null,null))),39);
        lua(partial,"""
                assert(r.status=='partial' and r.faces[1].channels[1].input=='unknown')
                assert(r.faces[1].channels[2].native_side=='unknown' and #r.faces[1].channels[2].supported_modes==0)
                """);
        var noConfig = MekanismMachineSidesApi.project("fixture:energy_but_not_sided_config",sheet(SOUTH,Map.of(),Map.of()),40);
        assert noConfig.status().equals("unsupported_machine");
        var wrong = new java.util.HashMap<>(SOUTH); wrong.put("top","south");
        var badMapping = MekanismMachineSidesApi.project(NEW,sheet(wrong,Map.of(),Map.of()),41);
        assert badMapping.status().equals("adapter_unavailable");
        for (var hidden : List.of(noConfig,badMapping,
                MekanismMachineSidesApi.withheld("unavailable"),MekanismMachineSidesApi.withheld("mod_unavailable"),
                MekanismMachineSidesApi.withheld("version_unsupported"))) {
            lua(hidden,"assert(r.block=='' and r.facing=='' and r.tick==-1 and #r.faces==0)");
        }
        System.out.println("PASS actual MineAI Lua VM: two new unlisted machine shapes, slot semantics, unknown and withheld responses; projections only");
    }

    static Matrix sheet(Map<String,String> sides, Map<String,Set<String>> resources, Map<String,ReadFace> cells) {
        return new Matrix() {
            public String facing() { return sides.get("front"); }
            public String worldFace(String relative) { return sides.get(relative); }
            public boolean configurable(String resource) { return resources.containsKey(resource); }
            public Set<String> modes(String resource) { return new HashSet<>(resources.get(resource)); }
            public ReadFace read(String resource, String relative, String worldFace) {
                assert sides.get(relative).equals(worldFace);
                return cells.getOrDefault(resource+"/"+relative,new ReadFace(true,"none",null,null));
            }
        };
    }

    static void lua(MekanismMachineSidesObservation outcome, String assertions) {
        var code = "local r = workshop.mekanism_machine.sides(1,64,2)\n"
                + "assert(r.status=='"+outcome.status()+"' and r.write_policy=='read_only' and r.contents==nil)\n"
                + assertions + "\nreturn r.status\n";
        var fn = ApiRegistry.function(FN);
        var run = ScriptEngine.IN_USE.start("fixture_mek_sides",code,ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),line->{});
        try {
            var start=run.start();
            assert start instanceof ScriptRun.Call : start;
            var c=(ScriptRun.Call)start;
            assert FN.equals(c.function()) && fn.decode(fn.named(c.args(),c.options()))
                    .equals(new MekanismMachineSidesApi.MekanismMachineSidesPosition(1,64,2));
            var ended=run.resume(ScriptRun.Result.ok(fn.returns().encode(outcome)));
            assert ended instanceof ScriptRun.Done d && d.ok() && outcome.status().equals(d.value()) : ended;
        } finally { run.close(); }
    }
}
