package longlong.worksite;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiFunction;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;

public final class IndustrialFluidLaserSiteLuaTest {
    private static final String FN="workshop.industrial.fluid_laser_site";
    private static final IndustrialFluidLaserSiteApi.FluidLaserPair PAIR=
            new IndustrialFluidLaserSiteApi.FluidLaserPair(8,64,-3,10,64,-3);

    public static void main(String[] args)throws Exception{
        try{
            Class.forName("com.buuz135.industrial.block.resourceproduction.tile.FluidLaserBaseTile",false,Observer.class.getClassLoader());
            throw new AssertionError("optional IF should not be on the fixed build classpath");
        }catch(ClassNotFoundException expected){}
        new Observer();
        var fn=ApiRegistry.function(FN);
        assert fn.positionals().size()==6 : fn;
        assert ApiRegistry.function("workshop.industrial.fluid_laser_recipe")!=null;
        assert ApiTester.lint().isEmpty();
        reject(fn,List.of(8,64,-3,10,64));
        reject(fn,List.of(8,64,-3,10,true,-3));
        var base=new BlockPos(8,64,-3);
        assert IndustrialFluidLaserSiteApi.targetState(base,base).equals("latched_to_this_base");
        assert IndustrialFluidLaserSiteApi.targetState(BlockPos.ZERO,base).equals("no_target");
        assert IndustrialFluidLaserSiteApi.targetState(new BlockPos(219,150,311),base).equals("not_this_base");
        run(IndustrialFluidLaserSiteApi.checked("latched_to_this_base","east",128,64,"industrialforegoing:orange_laser_lens",1,
                3,5,"minecraft:lava",5,32000,72),"""
                assert(r.status == 'observed' and r.connection == 'latched_to_this_base' and r.head_facing == 'east')
                assert(r.head_energy_fe == 128 and r.head_operation_fe == 64 and r.head_energy_for_operation == 'enough')
                assert(r.lens_item == 'industrialforegoing:orange_laser_lens' and r.lens_count == 1)
                assert(r.progress == 3 and r.progress_max == 5 and r.tick == 72)
                assert(r.output_fluid == 'minecraft:lava' and r.output_mb == 5 and r.output_capacity_mb == 32000)
                assert(r.target == nil and r.target_x == nil and r.recipe == nil)
                """);
        run(IndustrialFluidLaserSiteApi.checked("latched_to_this_base","east",0,64,"",0,
                0,5,"",0,32000,73),"""
                assert(r.status == 'observed' and r.connection == 'latched_to_this_base')
                assert(r.head_energy_for_operation == 'insufficient' and r.head_energy_fe == 0)
                assert(r.lens_item == '' and r.lens_count == 0 and r.output_fluid == '' and r.output_mb == 0)
                """);
        for(String link:List.of("no_target","not_this_base")){
            run(IndustrialFluidLaserSiteApi.checked(link,"west",64,64,"",0,0,5,"minecraft:lava",7,32000,74),"""
                    assert(r.connection == '%s' and r.head_energy_for_operation == 'enough')
                    assert(r.output_mb == 7 and r.target == nil and r.target_z == nil)
                    """.formatted(link));
        }
        for(var malformed:List.of(
                IndustrialFluidLaserSiteApi.checked("hidden_target","east",0,64,"",0,0,5,"",0,32000,75),
                IndustrialFluidLaserSiteApi.checked("no_target","east",0,64,"",0,2,1,"",0,32000,75),
                IndustrialFluidLaserSiteApi.checked("no_target","east",0,64,"",0,0,5,"",1,32000,75),
                IndustrialFluidLaserSiteApi.checked("no_target","east",0,64,"",0,0,5,"minecraft:lava",0,32000,75),
                IndustrialFluidLaserSiteApi.checked("no_target","east",0,64,"",0,0,5,"minecraft:lava",32001,32000,75))){
            assert malformed.status().equals("adapter_unavailable") && malformed.output_mb()==-1 && malformed.tick()==-1;
        }
        for(String status:List.of("unavailable","mod_unavailable","version_unsupported","adapter_unavailable")){
            run(IndustrialFluidLaserSiteApi.unavailable(status),"""
                    assert(r.status == '%s' and r.connection == 'unknown')
                    assert(r.head_facing == '' and r.head_energy_for_operation == 'unknown')
                    assert(r.head_energy_fe == -1 and r.head_operation_fe == -1)
                    assert(r.lens_count == -1 and r.progress == -1 and r.tick == -1)
                    assert(r.output_fluid == '' and r.output_mb == -1 and r.output_capacity_mb == -1)
                    """.formatted(status));
        }
        assert IndustrialFluidLaserApi.fluid_laser_site(null,PAIR).status().equals("unavailable");
        System.out.println("PASS native MineAI Lua VM: IF head latch, lens, energy/progress and actual tank separated; positive readings are fixtures");
    }

    private static void reject(ApiFunction fn,List<Object> args){
        try{fn.decode(fn.named(args,Map.of()));throw new AssertionError("invalid arguments accepted");}
        catch(ApiFunction.BadArgument expected){}
    }
    private static void run(IndustrialFluidLaserSiteApi.FluidLaserSite expected,String assertions){
        var fn=ApiRegistry.function(FN);
        ScriptRun script=ScriptEngine.IN_USE.start("fluid-laser-site-fixture",
                "local r="+FN+"(8,64,-3,10,64,-3)\n"+assertions+"\nreturn r.status",
                ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),line->{});
        try{
            var argument=script.start();
            assert argument instanceof ScriptRun.Call : argument;
            var call=(ScriptRun.Call)argument;
            assert call.function().equals(FN) && fn.decode(fn.named(call.args(),call.options())).equals(PAIR);
            var result=script.resume(ScriptRun.Result.ok(fn.returns().encode(expected)));
            assert result instanceof ScriptRun.Done end && end.ok() && expected.status().equals(end.value()) : result;
        }finally{script.close();}
    }
}
