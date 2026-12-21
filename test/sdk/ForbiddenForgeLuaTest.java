package longlong.worksite;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiFunction;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import longlong.worksite.ForbiddenForgeApi.Current;
import longlong.worksite.ForbiddenForgeApi.Essences;
import longlong.worksite.ForbiddenForgeApi.Snapshot;

public final class ForbiddenForgeLuaTest {
    private static final String FN="workshop.forbidden_forge.inspect";
    private static final String T1="forbidden_arcanus:hephaestus_forge_tier_1";
    private static final String T5="forbidden_arcanus:hephaestus_forge_tier_5";
    private static final String UPGRADE="forbidden_arcanus:upgrade_tier_5";
    private static final Essences ZERO=new Essences(0,0,0,0);
    private static final Essences T5_CAP=new Essences(20000,1000,100000,7500);

    public static void main(String[] args) {
        new Observer();
        assert ApiTester.lint().isEmpty() : ApiTester.lint();
        var fn=ApiRegistry.function(FN);
        for(var bad:List.<List<Object>>of(List.of(1,2),List.of(1,2,"64"))) {
            try {
                fn.decode(fn.named(bad, Map.of()));
                throw new AssertionError("accepted wrong forge coordinates");
            } catch(ApiFunction.BadArgument expected) {}
        }
        var notRequested=ForbiddenForgeApi.declaration("not_requested");
        var idle=new Current("idle",-1,notRequested);
        var recipe=ForbiddenForgeApi.declared(UPGRADE,new Essences(5000,500,20000,0),4,true,100);
        var small=ForbiddenForgeApi.project(T1,1,false,ZERO,new Essences(1000,10,10000,900),idle,recipe,30);
        lua(small,UPGRADE,"""
                assert(r.tier==1 and r.structure=='not_activated' and r.current.state=='idle')
                assert(r.stored.aureal==0 and r.stored.souls==0 and r.stored.blood==0 and r.stored.experience==0)
                assert(r.tier_capacity.aureal==1000 and r.current.elapsed_ticks==-1)
                assert(r.requested.id=='forbidden_arcanus:upgrade_tier_5' and r.requested.tier==4 and r.requested.tier_rule=='exact')
                assert(r.requested.base_essences.aureal==5000 and r.requested.base_essences.souls==500)
                assert(r.requested.base_essences.blood==20000 and r.requested.base_essences.experience==0)
                """);
        var live=new Essences(635,3,400,55);
        var different=ForbiddenForgeApi.declared("forbidden_arcanus:fixture_other",new Essences(500,3,30,8),1,false,180);
        var running=new Current("running",17,different);
        lua(ForbiddenForgeApi.project(T5,5,true,live,T5_CAP,running,recipe,31),UPGRADE,"""
                assert(r.tier==5 and r.structure=='activated' and r.stored.blood==400 and r.stored.experience==55)
                assert(r.tier_capacity.blood==100000 and r.current.state=='running' and r.current.elapsed_ticks==17)
                assert(r.current.declaration.id=='forbidden_arcanus:fixture_other' and r.current.declaration.tier_rule=='minimum')
                assert(r.current.declaration.duration_ticks==180 and r.requested.tier_rule=='exact')
                assert(r.current.started_by==nil and r.owner==nil and r.raw_nbt==nil)
                """);
        lua(ForbiddenForgeApi.project(T5,5,true,live,T5_CAP,new Current("candidate",-1,different),notRequested,32),
                null,"assert(r.current.state=='candidate' and r.current.elapsed_ticks==-1 and r.requested.status=='not_requested')");
        lua(ForbiddenForgeApi.project(T5,5,true,live,T5_CAP,new Current("running",-1,ForbiddenForgeApi.declaration("unknown")),
                ForbiddenForgeApi.declaration("not_found"),33),
                UPGRADE,"assert(r.status=='partial' and r.current.state=='running' and r.current.elapsed_ticks==-1 and r.requested.status=='not_found')");
        for(var s:List.of(ForbiddenForgeApi.inspect(null,new ForbiddenForgeApi.Query(1,64,2,Optional.empty())),
                ForbiddenForgeApi.withheld("mod_unavailable"),ForbiddenForgeApi.withheld("version_unsupported"),
                ForbiddenForgeApi.project(T1,5,true,live,T5_CAP,idle,notRequested,34))) {
            lua(s,null,"assert(r.block=='' and r.tick==-1 and r.tier==-1 and r.stored.blood==-1 and r.current.state=='unknown')");
        }
        System.out.println("PASS original MineAI Lua VM: native forge DTO, tier/current/requirements separation and withheld data; projection only");
    }

    private static void lua(Snapshot s,String requested,String checks) {
        var code="local r="+FN+"(1,64,2"+(requested==null?"":",{ritual_id='"+requested+"'}")+")\n"
                +"assert(r.status=='"+s.status()+"' and r.write_policy=='read_only')\n"+checks+"\nreturn r.status";
        var fn=ApiRegistry.function(FN);
        var run=ScriptEngine.IN_USE.start("forbidden_forge_contract",code,ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),ignored->{});
        try {
            assert run.start() instanceof ScriptRun.Call call && call.function().equals(FN)
                    && fn.decode(fn.named(call.args(),call.options()))
                    .equals(new ForbiddenForgeApi.Query(1,64,2,Optional.ofNullable(requested)));
            var done=run.resume(ScriptRun.Result.ok(fn.returns().encode(s)));
            assert done instanceof ScriptRun.Done d && d.ok() && d.value().equals(s.status()) : done;
        } finally { run.close(); }
    }
}
