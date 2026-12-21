package longlong.worksite;

import com.dwinovo.numen.agent.script.ApiReply;
import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiFunction;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import com.dwinovo.numen.sdk.Dispatcher;
import com.google.gson.JsonParser;
import java.util.*;
import longlong.worksite.LayoutPlanner.*;

public final class LayoutPreviewLuaTest {
    private static final String FN="workshop.layout.preview";
    private static final Site ORIGIN=new Site(100,65,200);
    private static final Sample AIR=new Sample(Access.SEEN,true,true,false,"minecraft:air");
    private static final Sample STONE=new Sample(Access.SEEN,false,true,true,"minecraft:stone");
    private static final Sample WATER=new Sample(Access.SEEN,false,false,false,"minecraft:water");

    private static final class World implements LayoutPlanner.World {
        final Map<Site, Sample> cells=new HashMap<>();
        final Set<Site> reads=new HashSet<>();
        final boolean ars;
        Fact facing=Fact.EXPECTED, binding=Fact.EXPECTED;
        boolean checkWorD;
        int boundReads=0;
        World(boolean ars) { this.ars=ars; }
        @Override public Sample geometry(Site absolute) {
            var s=local(absolute);
            assert s.localOffset():s;
            assert reads.add(s):"Duplicate geometry probe: "+s;
            return cells.getOrDefault(s,s.y()==-1 && (ars && (s.x()!=0 || s.z()!=0)
                    || (!ars && (s.z()==1 || s.z()==0 && (s.x()==1 || s.x()==2))))?STONE:AIR);
        }
        @Override public Fact face(Site absolute, Role role, String id, Side side) {
            assert role.matches(id);
            var p=local(absolute);
            assert reads.contains(p) : p;
            if (checkWorD && role==Role.ROD && side!=Side.W) return Fact.WRONG;
            return facing;
        }
        @Override public Fact binding(Site rod, String id, Site orb) {
            boundReads++;
            assert Role.ROD.matches(id);
            assert local(rod).equals(p(3,0,0)) && local(orb).equals(p(4,0,0));
            return binding;
        }
        void put(int x,int y,int z,String id) { cells.put(p(x,y,z),new Sample(Access.SEEN,false,true,false,id)); }
        void installPower() {
            put(0,0,0,"powah:energy_cell_nitro");
            put(3,0,0,"powah:energizing_rod_starter");
            put(4,0,0,"powah:energizing_orb");
            put(1,0,0,"powah:energy_cable_starter");
            put(2,0,0,"powah:energy_cable_starter");
        }
    }

    private static Site p(int x,int y,int z) { return new Site(x,y,z); }
    private static Site local(Site absolute) { return p(absolute.x()-ORIGIN.x(),absolute.y()-ORIGIN.y(),absolute.z()-ORIGIN.z()); }
    private static Plot plot(String mod,boolean shared,Site... noTouch) { return new Plot(mod,ORIGIN,shared,Set.of(noTouch)); }
    private static LayoutPreviewApi.LayoutResponse evaluate(Plot plot,World world) {
        var result=LayoutPreviewApi.format(plot,world,42,plot.profile().equals("ars")?LayoutPlanner.ARS_RECIPE:"");
        assert world.reads.size()<=LayoutPlanner.MAX_GEOMETRY_READS;
        return result;
    }
    private static void relevant(LayoutPreviewApi.LayoutOption c,String status,String reason) {
        assert c.status().equals(status) && c.reasons().contains(reason) : c;
        assert c.diagram().isEmpty() && c.exposed_cables()==-1 && c.service_walk_sum()==-1 : c;
    }

    public static void main(String[] args) {
        new Observer();
        var fn=ApiRegistry.function(FN);
        assert fn!=null && fn.positionals().size()==4;
        assert ApiTester.lint().isEmpty():ApiTester.lint();
        reject(fn,List.of("powah",1,64));
        reject(fn,List.of("powah",1.25,64,2));
        reject(fn,List.of("powah",true,64,2));
        reject(fn,List.of("powah",1,64,2,3));

        var positive=evaluate(plot("powah",false),new World(false));                           // 1. same footprint alternatives
        var a=positive.options().getFirst();var b=positive.options().getLast();
        assert a.area()==10 && b.area()==10 && a.walking_area()==10 && b.walking_area()==10;
        assert a.cable_blocks()==2 && a.exposed_cables()==2 && b.cable_blocks()==6 && b.exposed_cables()==0;
        assert a.service_walk_sum()==7 && b.service_walk_sum()==7;
        assert a.status().equals("blueprint_only") && b.status().equals("blueprint_only");
        assert a.diagram().contains("E==RO") && b.diagram().contains("y=-2\n====.");
        runLua(fn,positive,"powah","""
                assert(r.profile == 'powah' and r.tick == 42 and r.recipe == '')
                assert(#r.options == 2 and r.options[1].name == 'surface' and r.options[2].name == 'trench')
                assert(r.options[1].status == 'blueprint_only' and r.options[2].status == 'blueprint_only')
                assert(r.options[1].exposed_cables == 2 and r.options[2].exposed_cables == 0)
                assert(string.find(r.options[1].diagram, 'E==RO', 1, true))
                """);

        var w=new World(false);w.cells.put(p(1,0,0),STONE);
        var obs=evaluate(plot("powah",false),w);
        relevant(obs.options().getFirst(),"cannot_place","cable_slot_occupied_or_wrong_tier"); // 2. protected obstacle without replacement
        assert obs.options().getLast().status().equals("blueprint_only");

        w=new World(false);w.cells.put(p(2,1,1),STONE);
        for (var opt:evaluate(plot("powah",false),w).options())
            relevant(opt,"cannot_place","maintenance_aisle_blocked");                         // 3. headroom hard

        w=new World(false);
        var protectedSite=p(1,0,0);
        obs=evaluate(plot("powah",false,protectedSite),w);
        relevant(obs.options().getFirst(),"cannot_place","protected_or_not_permitted");      // 4. owner keeps a slot out
        assert !w.reads.contains(protectedSite);
        assert obs.options().getLast().status().equals("blueprint_only");

        w=new World(false);w.cells.put(p(2,-2,0),Sample.withheld(Access.UNLOADED));
        obs=evaluate(plot("powah",false),w);
        relevant(obs.options().getLast(),"unknown","chunk_unloaded");                         // 5. unavailable chunk never air
        assert obs.options().getFirst().status().equals("blueprint_only");
        runLua(fn,obs,"powah","assert(r.options[2].status == 'unknown' and r.options[2].diagram == '')");

        w=new World(false);w.cells.put(p(4,0,1),Sample.withheld(Access.DENIED));
        for (var opt:evaluate(plot("powah",false),w).options())
            relevant(opt,"cannot_place","maintenance_aisle_blocked");                         // 6. claim denial

        w=new World(false);w.cells.put(p(1,0,0),WATER);
        relevant(evaluate(plot("powah",false),w).options().getFirst(),"cannot_place","reserved_cell_has_fluid"); // 7. water not air

        w=new World(false);w.installPower();w.checkWorD=true;
        obs=evaluate(plot("powah",false),w);                                                   // 8. correct/rotated face
        assert obs.options().getFirst().status().equals("local_facts_observed");
        assert obs.options().getFirst().reasons().contains("cable_modes_net_membership_and_flow_unverified");
        relevant(obs.options().getLast(),"cannot_place","port_facing_or_direction_wrong");
        assert w.boundReads==1; // Shared between both plans in this one logical tick.
        runLua(fn,obs,"powah","assert(r.options[1].status == 'local_facts_observed' and r.options[2].diagram == '')");

        w=new World(false);w.installPower();w.facing=Fact.UNKNOWN;
        relevant(evaluate(plot("powah",false),w).options().getFirst(),"unknown","port_face_unobserved"); // 9. hidden face vs empty pad

        w=new World(false);w.installPower();w.facing=Fact.SIGNAL_DEPENDENT;
        relevant(evaluate(plot("powah",false),w).options().getFirst(),"unknown","powah_redstone_signal_unobserved");

        w=new World(false);w.installPower();w.binding=Fact.WRONG;
        relevant(evaluate(plot("powah",false),w).options().getFirst(),"cannot_place","other_or_out_of_range_bound_target"); // 10. actual wrong bind

        w=new World(false);w.installPower();w.binding=Fact.UNKNOWN;
        relevant(evaluate(plot("powah",false),w).options().getFirst(),"unknown","binding_or_live_range_unobserved"); // 11. no false success

        w=new World(false);w.installPower();w.put(1,0,0,"powah:energy_cable_nitro");
        relevant(evaluate(plot("powah",false),w).options().getFirst(),"cannot_place","cable_slot_occupied_or_wrong_tier"); // 12. mixed tiers

        w=new World(false);w.cells.put(p(1,-1,0),AIR);
        relevant(evaluate(plot("powah",false),w).options().getLast(),"cannot_place","trench_cover_not_observed"); // 13. exposed trench cannot certify 0
        w=new World(false);w.cells.put(p(1,-2,0),Sample.withheld(Access.OUTSIDE));
        relevant(evaluate(plot("powah",false),w).options().getLast(),"unknown","outside_observation"); // 14. partial range

        w=new World(true);
        obs=evaluate(plot("ars",false),w);                                                     // 15. no unauthorized hall reads
        relevant(obs.options().getFirst(),"cannot_place","shared_walkway_not_approved");
        assert obs.options().getLast().status().equals("blueprint_only") && obs.options().getLast().area()==15;
        assert w.reads.stream().noneMatch(r->r.z()<0);

        w=new World(true);obs=evaluate(plot("ars",true),w);                                    // 16. real separate walking envelope
        assert obs.options().getFirst().status().equals("blueprint_only") : obs;
        assert obs.options().getLast().status().equals("blueprint_only") : obs;
        assert obs.options().getFirst().area()==9 && obs.options().getFirst().walking_area()==20;
        assert obs.options().getLast().area()==15 && obs.options().getLast().walking_area()==15;
        assert obs.options().getFirst().service_walk_sum()==11 && obs.options().getLast().service_walk_sum()==9 : obs;
        runLua(fn,obs,"ars","""
                assert(r.recipe == 'ars_nouveau:magebloom_crop')
                assert(r.options[1].area == 9 and r.options[1].walking_area == 20)
                assert(r.options[2].area == 15 and r.options[2].walking_area == 15)
                """);

        w=new World(true);w.put(-1,0,0,"minecraft:obsidian");
        relevant(evaluate(plot("ars",true),w).options().getFirst(),"cannot_place","reserved_cell_occupied"); // 17. blocked pedestal

        w=new World(true);w.put(0,-1,0,"ars_nouveau:arcane_core");w.facing=Fact.WRONG;
        relevant(evaluate(plot("ars",true),w).options().getLast(),"cannot_place","mount_axis_or_facing_wrong"); // 18. mount axis

        w=new World(true);w.put(0,-1,0,"ars_nouveau:arcane_core");w.facing=Fact.UNKNOWN;
        relevant(evaluate(plot("ars",true),w).options().getLast(),"unknown","mount_orientation_unobserved"); // 19. hidden core

        w=new World(true);w.cells.put(p(0,0,2), Sample.withheld(Access.UNLOADED));
        relevant(evaluate(plot("ars",true),w).options().getLast(),"unknown","chunk_unloaded"); // 20. unloaded service path diagnostic

        w=new World(true);
        for (var p:List.of(p(-2,0,1),p(2,0,1),p(-1,0,0),p(1,0,0),p(0,0,1))) w.cells.put(p,STONE);
        relevant(evaluate(plot("ars",true),w).options().getLast(),"cannot_place","station_access_blocked"); // 21. disconnected station

        w=new World(true);w.cells.put(p(-1,0,2),Sample.withheld(Access.UNLOADED));
        obs=evaluate(plot("ars",true),w);
        relevant(obs.options().getFirst(),"unknown","maintenance_area_unobserved");            // 22. optional common hall unknown
        assert obs.options().getFirst().reasons().contains("chunk_unloaded");

        var manifest="""
                {"isolated_fixture":true,"enabled":true,"owner":"00000000-0000-0000-0000-000000000001",
                "dimension":"minecraft:overworld","companions":["00000000-0000-0000-0000-000000000002"],
                "radius":10,"sites":[]}
                """;
        assert Observer.parse(manifest).layoutPlots().isEmpty();                              // 23. old owner manifests don't opt in
        var plots=manifest.replace("\"sites\":[]","""
                "layout_preview_plots":[{"profile":"ars","x":100,"y":65,"z":200,"shared_walkway":true,
                    "keep_out":[{"dx":-2,"dy":0,"dz":1}]}], "sites":[]
                """);
        assert Observer.parse(plots).layoutPlots().getFirst().keepOut().equals(Set.of(p(-2,0,1)));
        for (var bad:List.of(plots.replace("\"ars\"","\"other\""),plots.replace("\"dx\":-2","\"dx\":-999"),plots.replace("\"x\":100","\"x\":100.1"),
                plots.replace("\"shared_walkway\":true","\"shared_walkway\":\"true\""))) {
            boolean refused=false;
            try{Observer.parse(bad);}catch(IllegalArgumentException|ArithmeticException e){refused=true;}
            assert refused : bad;
        }
        boolean overlapRefused=false;
        try {
            var over=JsonParser.parseString("""
                    {"layout_preview_plots":[{"profile":"powah","x":100,"y":65,"z":200},
                                             {"profile":"ars","x":105,"y":65,"z":200}]}
                    """).getAsJsonObject();
            LayoutPreviewApi.parsePlots(over);
        } catch(IllegalArgumentException e) { overlapRefused=true; }
        assert overlapRefused;
        assert LayoutPreviewApi.parsePlots(JsonParser.parseString("{}").getAsJsonObject()).isEmpty();
        runLua(fn,null,"powah","assert(#r.options == 0 and r.tick == -1 and r.profile == '')"); // 24. real no-body call
        System.out.println("PASS layout: 24 fixture/authorization cases, real MineAI Lua registration + DTO round-trip and real no-body dispatcher denial; no world started");
    }

    private static void reject(ApiFunction fn,List<Object> args) {
        try { fn.decode(fn.named(args,Map.of()));throw new AssertionError("accepted malformed args: "+args); }
        catch (ApiFunction.BadArgument expected) { /* rejected at SDK boundary */ }
    }
    private static void runLua(ApiFunction fn,LayoutPreviewApi.LayoutResponse reply,String mod,String assertions) {
        String status=reply==null?"unavailable":reply.status();
        String lua="""
                local r=workshop.layout.preview('%s',100,65,200)
                assert(r.status == '%s' and r.throughput == 'unmeasured')
                assert(r.actions == nil and r.measured_output == nil)
                %s
                return r.status
                """.formatted(mod,status,assertions);
        var run=ScriptEngine.IN_USE.start("layout-preview-fixture",lua,ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),line->{});
        try {
            var start=run.start();
            assert start instanceof ScriptRun.Call;
            var call=(ScriptRun.Call)start;
            assert call.function().equals(FN);
            assert fn.decode(fn.named(call.args(),call.options())).equals(new LayoutPreviewApi.LayoutAnchor(mod,100,65,200));
            var invocation=Dispatcher.invocation(call); assert Dispatcher.runsOnServer(invocation);
            Object value;
            if (reply==null) {
                var replies=new ArrayList<String>();
                Dispatcher.serve(invocation.function(),invocation.args(),null,"layout-no-body",replies::add);
                assert replies.size()==1 : replies;
                var parsed=ApiReply.parse(replies.getFirst());assert parsed.ok():parsed;
                value=parsed.value();
            } else value=fn.returns().encode(reply);
            var end=run.resume(ScriptRun.Result.ok(value));
            assert end instanceof ScriptRun.Done done && done.ok() && status.equals(done.value()) : end;
        } finally { run.close(); }
    }
}
