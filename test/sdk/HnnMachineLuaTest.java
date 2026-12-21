package longlong.worksite;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiFunction;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import java.util.List;
import java.util.Map;

/** Exact Minecraft/MineAI SDK with the mod absent; positive native readings are fixture data. */
public final class HnnMachineLuaTest {
    private static final String MODEL="hostilenetworks:zombie";
    private static final HnnMachineApi.HnnAt SITE=new HnnMachineApi.HnnAt(6,64,-2);
    private static final HnnMachineApi.HnnSlot DATA=slot(0,"data_model","hostilenetworks:data_model",1);
    private static final HnnMachineApi.HnnSlot MATRIX=slot(1,"simulation_input","hostilenetworks:prediction_matrix",2);
    private static final HnnMachineApi.HnnSlot PREDICTION=slot(0,"prediction","hostilenetworks:prediction",3);
    private static final HnnMachineApi.HnnSlot ACTUAL=slot(16,"loot_output","minecraft:potato",2);

    public static void main(String[] args) throws Exception {
        try {
            Class.forName("dev.shadowsoffire.hostilenetworks.tile.SimChamberTileEntity",false,Observer.class.getClassLoader());
            throw new AssertionError("optional HNN must not be on the locked SDK build classpath");
        } catch(ClassNotFoundException expected) {}
        new Observer();
        assert ApiTester.lint().isEmpty();
        for(String name:List.of("simulation","fabricator")){
            var fn=ApiRegistry.function("workshop.hnn."+name);
            assert fn!=null && fn.positionals().size()==3 : fn;
            reject(fn,List.of(1,2,3,4));
            reject(fn,List.of("wrong",true,5));
        }
        var sim=HnnMachineApi.checked("simulation","bound",MODEL,6,2,"inference","energy_mid_cycle",
                131,240,480,-1,"",-1,List.of(DATA,MATRIX),41);
        run("simulation",sim,"""
                assert(r.status == 'observed' and r.machine == 'simulation')
                assert(r.model_state == 'bound' and r.model == 'hostilenetworks:zombie')
                assert(r.model_data == 6 and r.model_iterations == 2 and r.mode == 'inference')
                assert(r.runtime_ticks == 131 and r.runtime_semantics == 'remaining' and r.cycle_ticks == 240)
                assert(r.energy_fe == 480 and r.failure_flag == 'energy_mid_cycle' and r.tick == 41)
                assert(r.selected_item == '' and r.selected_count == -1 and r.selection_index == -1)
                assert(#r.slots == 2 and r.slots[1].index == 0 and r.slots[1].role == 'data_model')
                assert(r.slots[2].index == 1 and r.slots[2].role == 'simulation_input' and r.slots[2].count == 2)
                """);
        var fabricator=HnnMachineApi.checked("fabricator","bound",MODEL,-1,-1,"","",60,60,0,
                1,"minecraft:rotten_flesh",4,List.of(PREDICTION,ACTUAL),41);
        run("fabricator",fabricator,"""
                assert(r.status == 'observed' and r.machine == 'fabricator')
                assert(r.model_state == 'bound' and r.model == 'hostilenetworks:zombie')
                assert(r.mode == '' and r.failure_flag == '' and r.model_data == -1 and r.model_iterations == -1)
                assert(r.runtime_ticks == 60 and r.runtime_semantics == 'accumulated')
                assert(r.energy_fe == 0 and r.selection_index == 1 and r.selected_count == 4)
                assert(r.selected_item == 'minecraft:rotten_flesh' and #r.slots == 2)
                assert(r.slots[2].index == 16 and r.slots[2].role == 'loot_output')
                assert(r.slots[2].item == 'minecraft:potato' and r.slots[2].count == 2)
                """);
        var empty=HnnMachineApi.checked("fabricator","empty","",-1,-1,"","",0,60,0,-1,"",-1,List.of(),42);
        run("fabricator",empty,"""
                assert(r.status == 'observed' and r.model_state == 'empty' and r.tick == 42)
                assert(r.runtime_ticks == 0 and r.energy_fe == 0 and r.selection_index == -1 and #r.slots == 0)
                """);
        var unbound=HnnMachineApi.checked("simulation","unbound","",-1,-1,"training","model",
                0,300,0,-1,"",-1,List.of(DATA),43);
        run("simulation",unbound,"assert(r.status == 'observed' and r.model_state == 'unbound' and r.model == '' and #r.slots == 1)");
        // Mode switched since a cycle began; preserve the raw counter rather than infer a bogus percentage.
        var oldCycle=HnnMachineApi.checked("simulation","bound",MODEL,0,0,"inference","redstone",
                290,240,0,-1,"",-1,List.of(DATA),44);
        assert oldCycle.status().equals("observed") && oldCycle.runtime_ticks()==290;
        for(var broken:List.of(
                HnnMachineApi.checked("fabricator","bound",MODEL,-1,-1,"","",61,60,0,1,"minecraft:carrot",1,List.of(PREDICTION),41),
                HnnMachineApi.checked("fabricator","bound",MODEL,-1,-1,"","",0,60,0,1,"bad id",1,List.of(PREDICTION),41),
                HnnMachineApi.checked("fabricator","bound",MODEL,-1,-1,"","",0,60,0,-1,"",-1,List.of(DATA),41),
                HnnMachineApi.checked("fabricator","empty","",-1,-1,"","",0,60,0,-1,"",-1,List.of(PREDICTION),41),
                HnnMachineApi.checked("fabricator","bound",MODEL,-1,-1,"","",0,60,0,-1,"",-1,List.of(PREDICTION,PREDICTION),41),
                HnnMachineApi.checked("fabricator","bound",MODEL,-1,-1,"","",0,60,0,-1,"",-1,List.of(PREDICTION,slot(17,"loot_output","minecraft:potato",1)),41))) {
            assert broken.status().equals("adapter_unavailable") && broken.slots().isEmpty() && broken.tick()==-1 : broken;
        }
        for(String status:List.of("unavailable","mod_unavailable","version_unsupported","adapter_unavailable")){
            run("simulation",HnnMachineApi.unavailable("simulation",status),"""
                    assert(r.status == '%s' and r.model_state == 'unknown')
                    assert(r.mode == '' and r.failure_flag == '' and r.model == '' and #r.slots == 0)
                    assert(r.runtime_ticks == -1 and r.runtime_semantics == 'unknown')
                    assert(r.energy_fe == -1 and r.cycle_ticks == -1 and r.tick == -1)
                    """.formatted(status));
        }
        assert HnnMachineApi.simulation(null,SITE).status().equals("unavailable");
        assert HnnMachineApi.fabricator(null,SITE).status().equals("unavailable");
        System.out.println("PASS native MineAI Lua VM: HNN model, countdown vs accumulation, configured vs physical output, fixed denials; no Minecraft world");
    }

    private static HnnMachineApi.HnnSlot slot(int i,String role,String id,int count){return new HnnMachineApi.HnnSlot(i,role,id,count);}
    private static void reject(ApiFunction fn,List<Object> args){
        try{fn.decode(fn.named(args,Map.of()));throw new AssertionError("invalid arguments accepted");}
        catch(ApiFunction.BadArgument expected){}
    }

    private static void run(String name,HnnMachineApi.HnnMachineReading reply,String assertions){
        String fnName="workshop.hnn."+name;
        var fn=ApiRegistry.function(fnName);
        ScriptRun script=ScriptEngine.IN_USE.start("hnn-fixture","local r="+fnName+"(6,64,-2)\n"+assertions+"\nreturn r.status",
                ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),line->{});
        try{
            var start=script.start();
            assert start instanceof ScriptRun.Call : start;
            var call=(ScriptRun.Call)start;
            assert call.function().equals(fnName);
            assert fn.decode(fn.named(call.args(),call.options())).equals(SITE);
            var end=script.resume(ScriptRun.Result.ok(fn.returns().encode(reply)));
            assert end instanceof ScriptRun.Done d && d.ok() && reply.status().equals(d.value()) : end;
        }finally{script.close();}
    }
}
