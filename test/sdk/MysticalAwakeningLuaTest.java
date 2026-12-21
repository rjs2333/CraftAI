package longlong.worksite;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiFunction;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import static longlong.worksite.MysticalAwakeningApi.*;

public final class MysticalAwakeningLuaTest {
    private static final String QUERY="workshop.mystical.awakening_recipe";
    private static final String PLAN="workshop.mystical.awakening_plan";
    private static final String ID="mysticalagriculture:awakened_supremium_block_awakening";
    private static final String CORE="mysticalagriculture:supremium_block";
    private static final String OUT="mysticalagriculture:awakened_supremium_block";
    private static final String DUST="mysticalagriculture:cognizant_dust";
    private static final String AIR="mysticalagriculture:air_essence";
    private static final AwakeningStack EMPTY=new AwakeningStack("",0,"empty");
    private static final AwakeningStack UNKNOWN=new AwakeningStack("",-1,"unknown");
    private static final AwakeningRequirement PEDESTAL=new AwakeningRequirement(List.of(new AwakeningPick("item",DUST)));
    private static final List<AwakeningPick> MAIN=List.of(new AwakeningPick("item",CORE));
    private static final List<AwakeningRequirement> PED=List.of(PEDESTAL,PEDESTAL,PEDESTAL,PEDESTAL);

    public static void main(String[] args) {
        new Observer();
        assert ApiTester.lint().isEmpty();
        assert ApiRegistry.function(QUERY).positionals().size()==1;
        assert ApiRegistry.function(PLAN).positionals().size()==4;
        reject(QUERY,List.of(42));
        reject(PLAN,List.of(0,64,2));
        reject(PLAN,List.of(0,64,2,ID,true));

        assert choices("{\"item\":\""+CORE+"\"}").equals(MAIN);
        assert choices("[{\"item\":\""+DUST+"\"},{\"tag\":\"c:dusts\",\"components\":{}}]")==null;
        assert choices("[{\"item\":\""+DUST+"\"},{\"tag\":\"c:dusts\"}]").size()==2;
        for (var text:List.of("[]","null","42","{\"item\":42}","{\"tag\":\"#c:dusts\"}","{\"type\":\"custom:any\"}")) {
            assert choices(text)==null:text;
        }

        var base=recipeDef(10,1,20);
        runRecipe(base,"""
                assert(r.status=='effective_exact' and r.tick==20 and #r.center==1 and #r.pedestals==4 and #r.essences==4)
                assert(r.center[1].id=='mysticalagriculture:supremium_block')
                assert(r.pedestals[4].one_of[1].id=='mysticalagriculture:cognizant_dust')
                assert(r.essences[1].item=='mysticalagriculture:air_essence' and r.essences[1].count==10)
                assert(r.declared_output.item=='mysticalagriculture:awakened_supremium_block' and r.declared_output.count==1)
                assert(r.output==nil and r.activated==nil)
                """);
        runRecipe(recipeDef(15,2,31),"""
                assert(r.status=='effective_exact' and r.tick==31)
                assert(r.essences[1].count==15 and r.essences[2].count==10 and r.declared_output.count==2)
                """);
        assert declaration(ID,MAIN,PED,essences(10),new AwakeningStack(OUT,1,"modified"),4).status().equals("unsupported_recipe");
        assert declaration(ID,MAIN,PED,essences(10).subList(0,3),item(OUT,1),4).status().equals("unsupported_recipe");
        assert declaration(ID,MAIN,PED,essences(10),item(OUT,1),-1).status().equals("unsupported_recipe");
        for (var status:List.of("unavailable","invalid_id","missing_recipe","wrong_recipe_type","unsupported_recipe",
                "mod_unavailable","version_unsupported","adapter_unavailable")) {
            runRecipe(absentRecipe(status),("""
                    assert(r.status=='%s' and r.id=='' and r.tick==-1 and r.declared_output.count==-1)
                    assert(#r.center==0 and #r.pedestals==0 and #r.essences==0)
                    """).formatted(status));
        }

        assert layout(4,4).equals("observed_4_4");
        assert layout(5,3).equals("observed_other");
        assert layout(4,3).equals("incomplete_observation");
        var ring=new ArrayList<AwakeningRingSlot>();
        for(var rel:List.of(List.of(3,0),List.of(0,-3),List.of(-3,0),List.of(0,3)))
            ring.add(new AwakeningRingSlot(rel.get(0),rel.get(1),"pedestal",item(DUST,1)));
        var vessels=essences(7);
        int i=0;
        for(var rel:List.of(List.of(2,2),List.of(-2,-2),List.of(2,-2),List.of(-2,2)))
            ring.add(new AwakeningRingSlot(rel.get(0),rel.get(1),"essence_vessel",vessels.get(i++)));
        runPlan(new AwakeningPlan("observed",base,"observed_4_4",item(CORE,1),EMPTY,List.copyOf(ring),
                "matches","matches","mismatch",List.of(new AwakeningDeficit(AIR,3)),"matches",20),"""
                assert(r.status=='observed' and r.recipe.tick==r.tick and r.activation==nil)
                assert(r.layout=='observed_4_4' and r.center.count==1 and r.output.count==0 and #r.ring==8)
                assert(r.center_check=='matches' and r.pedestal_check=='matches' and r.native_input_check=='matches')
                assert(r.essence_check=='mismatch' and #r.deficits==1 and r.deficits[1].missing==3)
                assert(r.ring[1].role=='pedestal' and r.ring[5].role=='essence_vessel' and r.ring[5].stack.count==7)
                """);
        ring.set(7,new AwakeningRingSlot(-2,2,"unobserved",UNKNOWN));
        runPlan(new AwakeningPlan("observed",base,"incomplete_observation",item(CORE,1),EMPTY,List.copyOf(ring),
                "matches","unknown","unknown",List.of(),"unknown",20),"""
                assert(r.layout=='incomplete_observation' and r.ring[8].role=='unobserved' and r.ring[8].stack.count==-1)
                assert(r.essence_check=='unknown' and r.pedestal_check=='unknown' and r.native_input_check=='unknown' and #r.deficits==0)
                """);
        runPlan(awakening_plan(null,new SiteQuery(0,64,2,ID)), """
                assert(r.status=='unavailable' and r.tick==-1 and r.recipe.status=='unavailable')
                assert(#r.ring==0 and r.center.count==-1 and r.output.count==-1)
                """);
        assert awakening_recipe(null,new Query(ID)).status().equals("unavailable");
        System.out.println("PASS Mystical Awakening exact two SDK calls, real Lua VM, changed recipe shape, role-vs-quantity mismatch and unread slots; synthetic observations");
    }

    private static AwakeningStack item(String id,int count) { return new AwakeningStack(id,count,"default"); }
    private static List<AwakeningStack> essences(int air) {
        return List.of(item(AIR,air),item("mysticalagriculture:earth_essence",10),
                item("mysticalagriculture:fire_essence",10),item("mysticalagriculture:water_essence",10));
    }
    private static AwakeningRecipeView recipeDef(int air,int count,long tick) {
        return declaration(ID,MAIN,PED,essences(air),item(OUT,count),tick);
    }
    private static List<AwakeningPick> choices(String json) { return parseChoices(JsonParser.parseString(json)); }
    private static void reject(String name,List<Object> args) {
        var fn=ApiRegistry.function(name);
        try {
            fn.decode(fn.named(args,Map.of()));
            throw new AssertionError("unexpected argument accepted");
        } catch (ApiFunction.BadArgument expected) {}
    }
    private static void runRecipe(AwakeningRecipeView response,String assertions) {
        run(QUERY,new Query(ID),"'"+ID+"'",response,assertions);
    }
    private static void runPlan(AwakeningPlan response,String assertions) {
        run(PLAN,new SiteQuery(0,64,2,ID),"0,64,2,'"+ID+"'",response,assertions);
    }
    private static void run(String name,Object decoded,String args,Object expected,String assertions) {
        var fn=ApiRegistry.function(name);
        var vm=ScriptEngine.IN_USE.start("mystical-awakening-fixture",
                "local r = "+name+"("+args+")\n"+assertions+"\nreturn 'ok'",
                ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),unused->{});
        try {
            var front=vm.start();
            assert front instanceof ScriptRun.Call : front;
            var call=(ScriptRun.Call)front;
            assert call.function().equals(name) && fn.decode(fn.named(call.args(),call.options())).equals(decoded);
            var finish=vm.resume(ScriptRun.Result.ok(fn.returns().encode(expected)));
            assert finish instanceof ScriptRun.Done end && end.ok() && "ok".equals(end.value()) : finish;
        } finally {vm.close();}
    }
}
