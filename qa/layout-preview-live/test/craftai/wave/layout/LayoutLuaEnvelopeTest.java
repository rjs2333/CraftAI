package craftai.wave.layout;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiRegistry;
import java.util.List;
import longlong.worksite.LayoutPreviewApi.LayoutOption;
import longlong.worksite.LayoutPreviewApi.LayoutResponse;
import longlong.worksite.Observer;
import net.minecraft.core.BlockPos;

public final class LayoutLuaEnvelopeTest {
    private static final String FN = "workshop.layout.preview";
    private static LayoutResponse fixtures(LayoutCases.Case c,boolean incorrect){
        if(c==LayoutCases.Case.DENIED)
            return new LayoutResponse(incorrect?"preview":"unavailable","",-1,"","unmeasured",List.of());
        if(c==LayoutCases.Case.ARS)
            return new LayoutResponse("preview","ars",43,"ars_nouveau:magebloom_crop","unmeasured",List.of(
                    option("shared_hall","blueprint_only","PAP",9,20,0,0,11,"some_planned_blocks_not_built"),
                    option("closed_room","blueprint_only","P.A.P",15,incorrect?16:15,0,0,9,"some_planned_blocks_not_built")));
        var left=c==LayoutCases.Case.POWAH?
                option("surface","blueprint_only","E==RO",10,10,2,incorrect?1:2,7,"some_planned_blocks_not_built"):
                option("surface","cannot_place",incorrect?"E==RO":"",10,10,2,-1,-1,"cable_slot_occupied_or_wrong_tier");
        return new LayoutResponse("preview","powah",43,"","unmeasured",List.of(left,
                option("trench","blueprint_only","##\n====.",10,10,6,0,7,"some_planned_blocks_not_built")));
    }
    private static LayoutOption option(String id,String st,String pic,int a,int w,int c,int e,int d,String reason){
        return new LayoutOption(id,st,List.of(reason),pic,a,w,c,e,d);
    }
    private static void run(LayoutCases.Case c,boolean incorrect) {
        var script=ScriptEngine.IN_USE.start("layout-witness-synthetic",LayoutCases.lua(c,new BlockPos(3,-54,3)),
                ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),line->{});
        try {
            var started=script.start();
            assert started instanceof ScriptRun.Call : started;
            var call=(ScriptRun.Call)started;
            assert call.function().equals(FN) && call.args().size()==4 : call;
            var f=ApiRegistry.function(FN);
            var result=script.resume(ScriptRun.Result.ok(f.returns().encode(fixtures(c,incorrect))));
            assert result instanceof ScriptRun.Done r && r.ok()!=incorrect : result;
            if(!incorrect){
                var r=(ScriptRun.Done)result;
                assert ("LAYOUT_QA|"+c.status+"|"+c.left+"|"+c.right+"|"+(c.denied()?-1:43)+"|END").equals(r.value()) : result;
            }
        } finally { script.close(); }
    }
    public static void main(String[] args){
        new Observer();
        for(var c:LayoutCases.Case.values()){run(c,false);run(c,true);}
        System.out.println("PASS witness Lua assertions and receipt syntax in actual MineAI SDK VM: 4 positive, 4 bad-response controls; not a world run");
    }
}
