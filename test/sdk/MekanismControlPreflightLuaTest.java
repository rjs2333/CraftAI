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
import longlong.worksite.MekanismMachineSidesApi.ReadFace;
import longlong.worksite.MekanismSideControlApi.MekanismControlledSidePreflight;
import longlong.worksite.MekanismSideControlApi.MekanismControlledSideRequest;

public final class MekanismControlPreflightLuaTest {
    static final String FN="workshop.mekanism_sidecheck.preflight_side";
    static final List<String> ORDER=List.of("none","input","input_1","input_2","output","output_1","output_2","input_output","energy","extra");
    static final MekanismControlledSideRequest REQUEST=request("item","right","north","output","input_output");
    static final Map<String,String> EAST=Map.of("front","east","back","west","left","south","right","north","top","up","bottom","down");

    public static void main(String[] arguments) throws Exception {
        new Observer();
        assert ApiTester.lint().isEmpty() : ApiTester.lint();
        var fn=ApiRegistry.function(FN);
        assert fn!=null && fn.positionals().size()==8;
        var noBodyCtor=ServerCall.class.getDeclaredConstructor(NumenPlayer.class,ApiFunction.class,Record.class,String.class);
        noBodyCtor.setAccessible(true);
        var noBody=noBodyCtor.newInstance(null,fn,REQUEST,"test");
        var blocked=MekanismSideControlApi.preflight_side(noBody,REQUEST);
        verify(blocked,"unavailable","live_companion_required","","","");
        lua(blocked,REQUEST);

        // Genuine native Lua VM and production DTO. This section projects fixture reads, not a live world.
        var picture=MekanismMachineSidesApi.project("fixture_new:unlisted_builder",
                MekanismMachineSidesLuaTest.sheet(EAST,
                        Map.of("item",Set.of("none","input","output","input_output","energy"),
                               "chemical",Set.of("none","output_1","output_2")),
                        Map.of("item/right",new ReadFace(true,"output",false,true),
                               "item/top",new ReadFace(false,"none",null,null),
                               "chemical/left",new ReadFace(true,"output_2",false,true))),45);
        assert picture.status().equals("observed");
        var validated=MekanismSideControlApi.evaluate(REQUEST,picture,ORDER);
        verify(validated,"client_gui_control_unavailable","no_verified_companion_screen_route","output","north","left_click");
        lua(validated,REQUEST);

        var chemical=request("chemical","left","south","output_2","output_1");
        var reverse=MekanismSideControlApi.evaluate(chemical,picture,ORDER);
        verify(reverse,"client_gui_control_unavailable","no_verified_companion_screen_route","output_2","south","right_click");
        lua(reverse,chemical);
        check(picture,request("item","right","south","output","input_output"),"stale","world_direction_changed");
        check(picture,request("item","right","north","input","input_output"),"stale","native_old_mode_changed");
        check(picture,request("item","right","north","output","output"),"already_matches","no_change_needed");
        check(picture,request("item","right","north","output","none"),"not_single_menu_step","multiple_native_clicks_required");
        check(picture,request("item","right","north","output","output_1"),"unsupported_mode","mode_not_supported");
        check(picture,request("item","top","up","none","input"),"unsupported_face","native_side_disabled");
        check(picture,request("fluid","right","north","none","input"),"unsupported_channel","native_channel_unavailable");
        check(picture,request("item","*","north","output","input_output"),"invalid_request","one_explicit_target_required");
        check(picture,request("ITEM","right","north","output","input_output"),"invalid_request","one_explicit_target_required");
        check(MekanismMachineSidesApi.withheld("unavailable"),REQUEST,"unavailable","native_observation_not_exact");
        var unknownOrder=MekanismSideControlApi.evaluate(REQUEST,picture,List.of("none","input","input"));
        verify(unknownOrder,"adapter_unavailable","native_mode_order_unavailable","","","");
        lua(unknownOrder,REQUEST);
        for (List<Object> bad:List.<List<Object>>of(
                List.of(1,64,2,"item","right","north","output"),
                List.of(1,64,2,true,"right","north","output","input_output"),
                List.of(1,64,2,"item","right","north","output","input_output","extra"))) {
            try {fn.decode(fn.named(bad,Map.of()));throw new AssertionError("unsafe Lua call accepted");}
            catch (ApiFunction.BadArgument expected) { /* genuine SDK rejection */ }
        }
        System.out.println("PASS actual MineAI Lua preflight: 2 valid blocked plans, no-body denial and 14 rejection/no-write controls; no game");
    }

    static MekanismControlledSideRequest request(String resource,String face,String world,String old,String target) {
        return new MekanismControlledSideRequest(1,64,2,resource,face,world,old,target);
    }

    static void check(MekanismMachineSidesApi.MekanismMachineSidesObservation p,MekanismControlledSideRequest r,String status,String reason) {
        var got=MekanismSideControlApi.evaluate(r,p,ORDER);
        assert !got.applied() && got.result_readback().equals("not_attempted") && got.proposed_gesture().isEmpty() : got;
        assert status.equals(got.status()) && reason.equals(got.reason()) : got;
        lua(got,r);
    }

    static void verify(MekanismControlledSidePreflight got,String status,String reason,String current,String dir,String gesture) {
        assert got.equals(new MekanismControlledSidePreflight(status,reason,current,dir,gesture,false,"not_attempted")) : got;
    }

    static void lua(MekanismControlledSidePreflight outcome,MekanismControlledSideRequest r) {
        var fn=ApiRegistry.function(FN);
        String code=("local r=%s(%d,%d,%d,'%s','%s','%s','%s','%s')\n"
                     +"assert(not r.applied and r.result_readback=='not_attempted' and r.status=='%s' and r.reason=='%s')\n"
                     +"assert(r.observed_mode=='%s' and r.world_direction=='%s' and r.proposed_gesture=='%s' and r.owner==nil)\n"
                     +"return r.status").formatted(FN,r.x(),r.y(),r.z(),r.resource(),r.relative_face(),r.expected_world_direction(),
                            r.expected_old_mode(),r.desired_mode(),outcome.status(),outcome.reason(),outcome.observed_mode(),
                            outcome.world_direction(),outcome.proposed_gesture());
        var run=ScriptEngine.IN_USE.start("fixture_mek_control",code,ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),line->{});
        try {
            var start=run.start();
            assert start instanceof ScriptRun.Call : start;
            var call=(ScriptRun.Call)start;
            assert FN.equals(call.function()) && r.equals(fn.decode(fn.named(call.args(),call.options())));
            var end=run.resume(ScriptRun.Result.ok(fn.returns().encode(outcome)));
            assert end instanceof ScriptRun.Done d && d.ok() && outcome.status().equals(d.value()) : end;
        } finally {run.close();}
    }
}
