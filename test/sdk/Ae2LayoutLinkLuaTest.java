package longlong.worksite;

import com.dwinovo.numen.agent.script.ApiReply;
import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import com.dwinovo.numen.sdk.Dispatcher;
import com.google.gson.JsonParser;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import longlong.worksite.Ae2LayoutLink.EdgeSample;
import longlong.worksite.Ae2LayoutLink.Face;

public final class Ae2LayoutLinkLuaTest {
    private static final String FN="workshop.layout.ae2_link";
    private static final String ONLINE="CONTROLLER_ONLINE";

    public static void main(String[] args) throws ReflectiveOperationException {
        new Observer();
        assert ApiTester.lint().isEmpty():ApiTester.lint();
        var fn=ApiRegistry.function(FN);
        assert fn!=null && fn.positionals().size()==4;
        assert Ae2LayoutLink.side("East")==Face.EAST && Ae2LayoutLink.side("up")==Face.UP;
        assert Ae2LayoutLink.side("east-ish")==null && Ae2LayoutLink.side(null)==null && Ae2LayoutLink.side("left")==null;
        check(null,"unknown","unknown",-1,"native_evidence_unavailable");
        check(new EdgeSample(false,true,true,ONLINE,4,6,8),"unknown","unknown",-1,"network_booting");
        check(new EdgeSample(true,false,false,ONLINE,null,null,null),"no_native_edge","unknown",-1,"no_native_edge_on_selected_side");
        check(new EdgeSample(true,true,false,ONLINE,2,3,8),"connected","unknown",-1,"network_unpowered");
        check(new EdgeSample(true,true,true,"NO_CONTROLLER",1,2,8),"connected","unknown",-1,"ad_hoc_budget_shared");
        check(new EdgeSample(true,true,true,"CONTROLLER_CONFLICT",2,2,8),"connected","unknown",-1,"controller_state_unverified");
        check(new EdgeSample(true,true,true,ONLINE,1,1,Integer.MAX_VALUE),"connected","uncapped_mode",-1,"no_local_cable_cap");
        check(new EdgeSample(true,true,true,ONLINE,2,2,8),"connected","node_headroom",2,"local_cable_only");
        check(new EdgeSample(true,true,true,ONLINE,2,8,8),"connected","node_at_limit",2,"local_cable_only");
        check(new EdgeSample(true,true,true,ONLINE,8,8,8),"connected","node_at_limit",8,"local_cable_only");
        check(new EdgeSample(true,true,true,ONLINE,0,0,32),"connected","node_headroom",0,"local_cable_only");
        for(var sample:List.of(new EdgeSample(true,true,true,ONLINE,3,2,8),
                new EdgeSample(true,true,true,ONLINE,-1,0,8),
                new EdgeSample(true,true,true,ONLINE,1,1,null),
                new EdgeSample(true,true,true,ONLINE,0,0,0),
                new EdgeSample(true,true,true,ONLINE,2,9,8))){
            check(sample,"connected","unknown",-1,"channel_values_unverified");
        }
        assert Ae2LayoutLink.classify(new EdgeSample(true,true,true,ONLINE,1,2,8),-1).tick()==-1;

        record Edge(Face dir){}
        var remoteLogical=new Edge(null);var side=new Edge(Face.EAST);var branch=new Edge(Face.WEST);
        var calls=new AtomicInteger();
        Ae2LayoutLink.EdgeDirection reader=e->{calls.incrementAndGet();return ((Edge)e).dir;};
        assert Ae2LayoutLink.select(List.of(remoteLogical,side,branch),Face.EAST,Edge.class::isInstance,reader)==side;
        assert Ae2LayoutLink.select(List.of(remoteLogical,side,branch),Face.UP,Edge.class::isInstance,reader)==null;
        mustReject(()->Ae2LayoutLink.select(List.of(side,new Edge(Face.EAST)),Face.EAST,Edge.class::isInstance,reader));
        calls.set(0);
        mustReject(()->Ae2LayoutLink.select(Collections.nCopies(13,side),Face.EAST,Edge.class::isInstance,reader));
        mustReject(()->Ae2LayoutLink.select(List.of("extension"),Face.EAST,Edge.class::isInstance,reader));
        assert calls.get()==0;

        var plots=JsonParser.parseString("""
                {"layout_preview_plots":[{"profile":"ae2","x":100,"y":65,"z":200,"ae2_faces":["east","north"],"keep_out":[{"dx":1,"dy":0,"dz":0}]}]}
                """).getAsJsonObject();
        var plot=LayoutPreviewApi.parsePlots(plots).getFirst();
        assert LayoutPlanner.observationCells(plot).size()==75 && plot.ae2Faces().equals(Set.of("east","north"));
        var chunkChecks=new AtomicInteger();
        var fence=new LayoutFence(plot,new LayoutFence.Permissions(){
            @Override public boolean local(LayoutPlanner.Site c){return true;}
            @Override public boolean permitted(LayoutPlanner.Site c){return c.z()!=201;}
            @Override public boolean loaded(LayoutPlanner.Site c){chunkChecks.incrementAndGet();return c.x()!=99;}
        });
        var anchor=plot.anchor();
        assert fence.access(anchor.shift(new LayoutPlanner.Site(1,0,0)))==LayoutPlanner.Access.DENIED;
        assert fence.access(anchor.shift(new LayoutPlanner.Site(0,0,1)))==LayoutPlanner.Access.DENIED;
        assert fence.access(anchor.shift(new LayoutPlanner.Site(3,0,0)))==LayoutPlanner.Access.OUTSIDE;
        assert chunkChecks.get()==0;
        assert fence.access(anchor.shift(new LayoutPlanner.Site(-1,0,0)))==LayoutPlanner.Access.UNLOADED;
        assert fence.access(anchor.shift(new LayoutPlanner.Site(0,1,0)))==LayoutPlanner.Access.SEEN;
        assert chunkChecks.get()==2;
        // A cable with genuinely cached connected/used values must not leak them without second-cell proof.
        var nativeReads=new AtomicInteger();var sightChecks=new AtomicInteger();
        Ae2LayoutLink.LocalRead cached=()->{
            nativeReads.incrementAndGet();
            return Ae2LayoutLink.classify(new EdgeSample(true,true,true,ONLINE,2,4,8),72);
        };
        var notAuthorized=Ae2LayoutLink.withFacingProof(false,()->{sightChecks.incrementAndGet();return true;},cached);
        assert sightChecks.get()==0;
        var protectedCell=Ae2LayoutLink.withFacingProof(true,()->fence.access(anchor.shift(new LayoutPlanner.Site(1,0,0)))==LayoutPlanner.Access.SEEN,cached);
        var notLoaded=Ae2LayoutLink.withFacingProof(true,()->fence.access(anchor.shift(new LayoutPlanner.Site(-1,0,0)))==LayoutPlanner.Access.SEEN,cached);
        var notVisible=Ae2LayoutLink.withFacingProof(true,()->false,cached);
        for(var blocked:List.of(notAuthorized,protectedCell,notLoaded,notVisible)){
            assert blocked.status().equals("unknown") && blocked.reason().equals("facing_cell_unobserved")
                    && blocked.connection().equals("unknown") && blocked.edge_channels()==-1 : blocked;
        }
        assert nativeReads.get()==0;
        var allowed=Ae2LayoutLink.withFacingProof(true,()->true,cached);
        assert nativeReads.get()==1 && allowed.connection().equals("connected") && allowed.edge_channels()==2;
        boolean overlap=false;
        try {
            LayoutPreviewApi.parsePlots(JsonParser.parseString("""
                    {"layout_preview_plots":[{"profile":"ae2","x":100,"y":65,"z":200},
                                             {"profile":"ars","x":100,"y":65,"z":196}]}
                    """).getAsJsonObject());
        } catch(IllegalArgumentException e){overlap=true;}
        assert overlap;

        lua(Ae2LayoutLink.classify(new EdgeSample(true,true,true,ONLINE,2,8,8),72),
                "observed","connected","node_at_limit",2,72);
        lua(Ae2LayoutLink.classify(new EdgeSample(false,true,true,ONLINE,3,4,8),72),
                "unknown","unknown","unknown",-1,-1);
        lua(null,"unavailable","unknown","unknown",-1,-1);
        System.out.println("PASS AE2 layout local side: native Lua DTO and no-body rejection; synthetic boot/power/ad-hoc/limits/edge/scope controls + cached edge reads remain zero behind unapproved/unloaded/occluded face; no world");
    }

    private static void check(EdgeSample s,String edge,String hint,int count,String reason){
        var r=Ae2LayoutLink.classify(s,72);
        assert r.connection().equals(edge)&&r.node_channel_hint().equals(hint)&&r.edge_channels()==count
                &&r.reason().equals(reason)&&r.can_add_device().equals("unknown"):r;
        assert r.status().equals(edge.equals("unknown")?"unknown":"observed"):r;
    }
    @FunctionalInterface private interface Probe{void run()throws ReflectiveOperationException;}
    private static void mustReject(Probe b)throws ReflectiveOperationException{
        try{b.run();throw new AssertionError("unexpected edge match");}catch(IllegalStateException expected){}
    }
    private static void lua(Ae2LayoutLink.LinkHint hint,String status,String edge,String value,int count,long tick){
        var fn=ApiRegistry.function(FN);
        String script="""
                local r=workshop.layout.ae2_link(100,65,200,'east')
                assert(r.status == '%s' and r.connection == '%s' and r.node_channel_hint == '%s')
                assert(r.edge_channels == %d and r.tick == %d and r.can_add_device == 'unknown')
                assert(r.nodes == nil and r.devices == nil and r.actions == nil)
                return r.status
                """.formatted(status,edge,value,count,tick);
        var run=ScriptEngine.IN_USE.start("layout-ae2-link-offline",script,ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),line->{});
        try {
            var start=run.start();assert start instanceof ScriptRun.Call:start;
            var call=(ScriptRun.Call)start;assert call.function().equals(FN);
            assert fn.decode(fn.named(call.args(),call.options())).equals(new Ae2LayoutLink.LinkRequest(100,65,200,"east"));
            var inv=Dispatcher.invocation(call);assert Dispatcher.runsOnServer(inv);
            Object output;
            if(hint==null){
                var replies=new ArrayList<String>();
                Dispatcher.serve(inv.function(),inv.args(),null,"layout-ae2-link-no-body",replies::add);
                assert replies.size()==1:replies;
                var parsed=ApiReply.parse(replies.getFirst());assert parsed.ok():parsed;
                output=parsed.value();
            } else output=fn.returns().encode(hint);
            var done=run.resume(ScriptRun.Result.ok(output));
            assert done instanceof ScriptRun.Done d && d.ok() && status.equals(d.value()):done;
        } finally {run.close();}
    }
}
