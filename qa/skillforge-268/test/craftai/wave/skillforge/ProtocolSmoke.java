package craftai.wave.skillforge;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.core.tools.perception.ScanApi;
import com.dwinovo.numen.sdk.ApiFunction;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.BlockAt;
import java.util.*;
import net.minecraft.core.BlockPos;
import longlong.worksite.Observer;
import longlong.worksite.PowahOrbApi;
import static craftai.wave.skillforge.ReadProtocol.need;
import static craftai.wave.skillforge.ReadProtocol.Point.*;

/** SDK registry and actual Lua VM; stock world values are fixtures. NEVER launches Minecraft. */
public final class ProtocolSmoke {
    static final String TOKEN="65d5226eb2be4f71813831791a257e32";
    static final BlockPos AT=new BlockPos(9,98,6);
    static int okay;
    static void pass(String c){okay++;System.out.println("PASS "+c);}
    static void fail(String reason,Runnable f){
        try{f.run();throw new AssertionError("did not reject "+reason);}
        catch(IllegalStateException e){need(reason.equals(e.getMessage()),"incorrect_rejection");}
    }
    static ReadProtocol.Check allowed(){return new ReadProtocol.Check(true,"current");}
    static ReadProtocol.Check revoked(){return new ReadProtocol.Check(false,"revoked");}

    static void guardCases(){
        var reads=new int[1];var samples=new int[1];
        var yes=ReadProtocol.read(()->{samples[0]++;return allowed();},()->{reads[0]++;return "raw";});
        need(yes.released()&&"raw".equals(yes.value())&&reads[0]==1&&samples[0]==2,"guard_accept");
        var no=ReadProtocol.read(ProtocolSmoke::revoked,()->{reads[0]++;return "raw";});
        need(no.scopeStable()&&!no.released()&&no.nativeReads()==0&&reads[0]==1,"guard_zero_raw_after_real_revocation");
        var race=ReadProtocol.read(()->++samples[0]==3?allowed():revoked(),()->{reads[0]++;return "privileged";});
        need(race.allowedBefore()&&!race.allowedAfter()&&race.value()==null&&!race.scopeStable()&&reads[0]==2,"guard_race_discard");
        var changed=ReadProtocol.read(()->new ReadProtocol.Check(true,"lease-"+(++samples[0])),()->"discard");
        need(!changed.released()&&!changed.scopeStable(),"guard_lease_replacement_aba");
        int pre=samples[0];
        fail("test_native_failure",()->ReadProtocol.read(()->{samples[0]++;return allowed();},
                        ()->{throw new IllegalStateException("test_native_failure");}));
        need(samples[0]==pre+2,"guard_missing_post_after_failure");
        pass("single_native_read_bracket_real_revoke_race_swap_and_failure");
    }
    static void wireCases(){
        var s=new ReadProtocol.Sequence();
        for(var p:List.of(STARTED,ENDED,FINISHED,CALLED,SETTLED))s.accept(p);
        need(s.complete(),"guard_callback_sequence");
        fail("forge_protocol_order",()->s.accept(SETTLED)); // Duplicate settlement.
        var late=new ReadProtocol.Sequence();
        late.accept(STARTED);
        fail("forge_protocol_order",()->late.accept(CALLED)); // Actual MineAI callback is not the preflight gate.
        late.accept(ENDED);late.accept(FINISHED);
        fail("forge_protocol_order",()->late.accept(SETTLED));
        String expected="FORGEQA|withheld|END";
        ReadProtocol.frame(ReadProtocol.WITHHELD,"Result: "+expected);
        fail("forge_wire_marker",()->ReadProtocol.frame(ReadProtocol.WITHHELD,expected+" "+expected));
        fail("forge_wire_shape",()->ReadProtocol.frame(ReadProtocol.WITHHELD,"FORGEQA|withheld|fake|END"));
        fail("forge_wire_size",()->ReadProtocol.frame(ReadProtocol.WITHHELD," ".repeat(2051)+expected));
        fail("forge_single_call",()->ReadProtocol.guardedSource("x()\nx()","x()","craftaiqa.skillforge.orb",TOKEN));
        fail("forge_route",()->ReadProtocol.guardedSource("x()","x()","numen.inv.drop",TOKEN));
        fail("forge_route",()->ReadProtocol.guardedSource("x()","x()","craftaiqa.skillforge.orb",TOKEN+"'"));
        pass("exact_envelope_order_no_duplicate_no_arbitrary_call");
    }

    static String vm(String source,String route,Object fixture){
        var spec=ApiRegistry.function(route);
        var run=ScriptEngine.IN_USE.start("qaforge-native-protocol",source,ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),line->{});
        try {
            var first=run.start();
            need(first instanceof ScriptRun.Call,"forge_test_vm_first");
            var call=(ScriptRun.Call)first;
            need(route.equals(call.function())&&call.options().isEmpty()&&call.args().size()==1&&TOKEN.equals(call.args().getFirst())
                &&new SkillForgeCases.Request(TOKEN).equals(spec.decode(spec.named(call.args(),call.options()))),"forge_test_vm_wrong_route");
            var end=run.resume(ScriptRun.Result.ok(spec.returns().encode(fixture)));
            need(end instanceof ScriptRun.Done d&&d.ok()&&d.value() instanceof String,"forge_test_vm_wrong_end:"+end);
            return (String)((ScriptRun.Done)end).value();
        }finally{run.close();}
    }

    public static void main(String[] args){
        guardCases(); wireCases();
        new Observer();
        ApiRegistry.register("numen","scan","Stock perception.",ScanApi.class);
        SkillForgeCases.install();
        var functions=ApiRegistry.functions().stream().map(ApiFunction::fullName).collect(java.util.stream.Collectors.toUnmodifiableSet());
        var pos=new MachineSkillForge.Pos(9,98,6);
        var scope=new MachineSkillForge.Lease("trial",pos,true,true,true,
                Set.of(MachineSkillForge.PROBE,MachineSkillForge.ORB),functions);
        var block=new ScanApi.BlockInfo(new BlockAt("powah:energizing_orb",AT),Optional.empty(),false,true,false,3,false,false,true,
                Optional.empty(),2.5,true);
        var probe=SkillForgeCases.framed(MachineSkillForge.probeLua(scope),false,false,AT,TOKEN);
        var f=ReadProtocol.frame(ReadProtocol.SIGHT,vm(probe,"craftaiqa.skillforge.probe",block));
        need(f.x()==9 && f.y()==98 && f.z()==6 && f.block().equals("powah:energizing_orb"),"forge_test_probe_payload");
        var sight=MachineSkillForge.parseSight(scope,Map.of("status","seen","x",f.x(),"y",f.y(),"z",f.z(),"block",f.block()),45);
        var goal=new MachineSkillForge.Goal(EnumSet.of(MachineSkillForge.Want.RECIPE,MachineSkillForge.Want.ITEM,
                MachineSkillForge.Want.AMOUNT,MachineSkillForge.Want.BATCHES,MachineSkillForge.Want.ENERGY_LEFT));
        var draft=MachineSkillForge.author(goal,sight,scope,46);
        var generated=MachineSkillForge.bind(draft,sight,scope,46,9,null);
        var command=SkillForgeCases.framed(generated,true,false,AT,TOKEN);
        need(!command.contains("lab:result")&&!command.contains("lab:recipe"),"forge_test_injected_answers");
        var orb=new PowahOrbApi.Orb("observed","matching_recipe","lab:recipe",0,187,187,"lab:result",2,List.of(),47);
        var useful=ReadProtocol.frame(ReadProtocol.ORB,vm(command,"craftaiqa.skillforge.orb",orb));
        need(useful.item().equals("lab:result")&&useful.recipe().equals("lab:recipe")&&useful.amount()==2&&useful.batches()==5&&useful.left()==187&&useful.tick()==47,"forge_test_recipe_payload");
        var current=new PowahOrbApi.Orb("observed","matching_recipe","lab:recipe",0,233,233,"lab:other",4,List.of(),49);
        var changed=ReadProtocol.frame(ReadProtocol.ORB,vm(command,"craftaiqa.skillforge.orb",current));
        need(changed.item().equals("lab:other")&&changed.amount()==4&&changed.batches()==3&&changed.tick()==49,"forge_test_changed_payload");
        var nil=new PowahOrbApi.Orb("unavailable","unknown","",-1,-1,-1,"",-1,List.of(),-1);
        ReadProtocol.frame(ReadProtocol.WITHHELD,vm(SkillForgeCases.framed("",true,true,AT,TOKEN),"craftaiqa.skillforge.orb",nil));
        pass("real_sdk_clients_single_call_probe_generated_reload_and_revoked");
        System.out.printf("RESULT sdk_fixture_groups=%d lua_vm_calls=4 games=0 model_calls=0%n",okay);
    }
}
