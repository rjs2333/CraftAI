package longlong.worksite;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.sdk.ApiFunction;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import com.dwinovo.numen.sdk.ServerCall;
import java.util.List;
import java.util.Map;
import java.util.Set;
import longlong.worksite.MekanismConfiguratorApi.MekanismItemPreflightReply;
import longlong.worksite.MekanismConfiguratorApi.MekanismItemPreflightRequest;
import longlong.worksite.MekanismMachineSidesApi.MekanismMachineSidesObservation;
import longlong.worksite.MekanismMachineSidesApi.ReadFace;

public final class MekanismConfiguratorLuaTest {
    private static final String FN="workshop.mekanism_configurator.preflight_item";
    private static final String REMOVED="workshop.mekanism_configurator.advance_item";
    private static final List<String> ORDER=MekanismControlPreflightLuaTest.ORDER;
    private static final String MACHINE="mekanism:electrolytic_separator";
    private static final MekanismItemPreflightRequest REQUEST=req("left","west","output_1","output_2");
    public static void main(String[] args) throws Exception {
        new Observer();
        assert ApiTester.lint().isEmpty();
        var fn=ApiRegistry.function(FN);
        assert fn!=null&&fn.positionals().size()==7&&ApiRegistry.function(REMOVED)==null;
        var ctor=ServerCall.class.getDeclaredConstructor(NumenPlayer.class,ApiFunction.class,Record.class,String.class);
        ctor.setAccessible(true);
        var detached=ctor.newInstance(null,fn,REQUEST,"closed-program#2");
        var different=ctor.newInstance(null,fn,REQUEST,"replacement-program#1");
        var denial=new MekanismItemPreflightReply("unavailable","live_companion_required","","","",false);
        assert MekanismConfiguratorApi.preflight_item(detached,REQUEST).equals(denial);
        assert MekanismConfiguratorApi.preflight_item(different,REQUEST).equals(denial);
        lua("closed-program",denial);

        var base=project(MACHINE,"output_1",true);
        var good=MekanismConfiguratorApi.evaluate(REQUEST,base,ORDER);
        assert good.equals(new MekanismItemPreflightReply("candidate_read_only","program_lifetime_not_supported",
                                                        "output_1","output_2","west",false));
        lua("new-program",good);
        assert MekanismConfiguratorApi.evaluate(REQUEST,project("fixture:future_native_machine","output_1",true),ORDER).equals(good);
        check(req("left","east","output_1","output_2"),base,ORDER,"unexpected_world_face");
        check(req("left","west","output","output_2"),base,ORDER,"unexpected_old_mode");
        check(req("left","west","output_1","input_output"),base,ORDER,"not_one_native_item_step");
        check(req("left","west","output_2","output_1"),project(MACHINE,"output_2",true),ORDER,"not_one_native_item_step");
        check(REQUEST,base,List.of("none","output_1","output_1"),"unknown_mode_order");
        check(req("left","west","output_1","output_1"),base,ORDER,"one_exact_item_target_required");
        check(REQUEST,project(MACHINE,"output_1",false),ORDER,"unsupported_item_face");
        check(REQUEST,null,ORDER,"native_observation_unavailable");
        oldWriteCannotDispatch("stale-original-program");
        oldWriteCannotDispatch("new-program-same-companion");
        oldWriteCannotDispatch("stale-original-program-reused-label");
        System.out.println("PASS actual MineAI Lua: preflight typed without an action, old writer unregisters even across old/new/replayed-label scripts");
    }

    private static MekanismItemPreflightRequest req(String relative,String world,String from,String to) {
        return new MekanismItemPreflightRequest(1,64,2,relative,world,from,to);
    }
    private static void check(MekanismItemPreflightRequest r,MekanismMachineSidesObservation seen,List<String> order,String expected) {
        var out=MekanismConfiguratorApi.evaluate(r,seen,order);
        assert expected.equals(out.reason())&&!out.applied()&&out.observed_mode().isEmpty()
                &&out.proposed_mode().isEmpty()&&out.world_direction().isEmpty() : out;
    }
    private static MekanismMachineSidesObservation project(String id,String leftItem,boolean enabled) throws Exception {
        return MekanismMachineSidesApi.project(id,MekanismMachineSidesLuaTest.sheet(
                MekanismMachineSidesLuaTest.SOUTH,
                Map.of("item",Set.of("none","input","output_1","output_2","input_output","energy"),
                       "chemical",Set.of("none","output_1","output_2"),"energy",Set.of("none","input"),"fluid",Set.of("none","input")),
                Map.of("item/left",new ReadFace(enabled,leftItem,true,true),
                       "item/right",new ReadFace(true,"output_2",true,true),
                       "chemical/left",new ReadFace(true,"output_1",false,true))),40);
    }
    private static void lua(String id,MekanismItemPreflightReply out) {
        var fn=ApiRegistry.function(FN);
        var code=("local r=%s(1,64,2,'left','west','output_1','output_2')\nassert(r.status=='%s' and r.reason=='%s'"
                  +" and r.applied==false and r.observed_mode=='%s' and r.proposed_mode=='%s' and r.world_direction=='%s')\nreturn r.status")
            .formatted(FN,out.status(),out.reason(),out.observed_mode(),out.proposed_mode(),out.world_direction());
        var run=ScriptEngine.IN_USE.start(id,code,ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),s->{});
        try {
            var entry=run.start();assert entry instanceof ScriptRun.Call : entry;
            var c=(ScriptRun.Call)entry;assert FN.equals(c.function())&&REQUEST.equals(fn.decode(fn.named(c.args(),c.options())));
            var done=run.resume(ScriptRun.Result.ok(fn.returns().encode(out)));
            assert done instanceof ScriptRun.Done d&&d.ok()&&d.value().equals(out.status()) : done;
        } finally {run.close();}
    }

    /** No unsupported live guard claim: all Lua generations must lack the writer, even under same program labels. */
    private static void oldWriteCannotDispatch(String id) {
        var code="local f="+REMOVED+"; if f==nil then return 'not_registered' end; return f(1,64,2,'left','west','output_1','output_2')";
        var run=ScriptEngine.IN_USE.start(id,code,ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),s->{});
        try {
            var step=run.start();
            assert step instanceof ScriptRun.Done done&&(!done.ok()||"not_registered".equals(done.value())): step;
        } finally {run.close();}
    }
}
