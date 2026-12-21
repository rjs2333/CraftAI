package longlong.worksite;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import longlong.worksite.LayoutPlanner.*;

public final class LayoutContainmentTest {
    private static final Site ANCHOR=new Site(100,65,200);
    private static Site p(int x,int y,int z){return new Site(x,y,z);}

    /** Fake backing world: all rejected targets are online unless explicitly marked offline. */
    private static final class Instrumented implements LayoutFence.Permissions {
        final Map<Site,Integer> stateReads=new HashMap<>(), fluidReads=new HashMap<>(), chunkChecks=new HashMap<>();
        final Set<Site> denied=new HashSet<>(), notLocal=new HashSet<>(), offline=new HashSet<>();
        final LayoutFence fence;
        Instrumented(Plot plot){fence=new LayoutFence(plot,this);}
        @Override public boolean local(Site p){return !notLocal.contains(p);}
        @Override public boolean permitted(Site p){return !denied.contains(p);}
        @Override public boolean loaded(Site p){chunkChecks.merge(p,1,Integer::sum);return !offline.contains(p);}
        String block(Site p) { return fence.read(p,counted(stateReads,p,"real block"),()->"opaque"); }
        String fluid(Site p) { return fence.read(p,counted(fluidReads,p,"real fluid"),()->"withheld fluid"); }
        private static Supplier<String> counted(Map<Site,Integer> map, Site s, String value){
            return ()->{map.merge(s,1,Integer::sum);return value;};
        }
        void neverWorld(Site p){
            assert !stateReads.containsKey(p) && !fluidReads.containsKey(p) : p;
        }
    }

    public static void main(String[] args)throws Exception{
        var keep=p(1,0,1);
        var allowed=ANCHOR.shift(p(0,0,1));
        var protectedOnline=ANCHOR.shift(keep);
        var outsideOnline=ANCHOR.shift(p(-1,0,1));
        var movedClaim=ANCHOR.shift(p(2,0,1));
        var unloaded=ANCHOR.shift(p(3,0,1));
        var tooFar=ANCHOR.shift(p(4,0,1));
        var fence=new Instrumented(new Plot("powah",ANCHOR,false,Set.of(keep)));
        fence.offline.add(unloaded);
        fence.notLocal.add(tooFar);
        assert fence.fence.guarded(()->fence.block(allowed)).equals("real block");
        assert fence.fence.guarded(()->fence.fluid(allowed)).equals("real fluid");

        var knownPositiveShape=fence.fence.guarded(()->{
            assert fence.block(allowed).equals("real block");
            assert fence.fluid(ANCHOR.shift(p(0,-1,1))).equals("real fluid");
            return true;
        });
        assert Boolean.TRUE.equals(knownPositiveShape);

        // A mod's support/outline falsely says "valid" after asking for a protected loaded neighbor.
        var protectedShape=fence.fence.guarded(()->{
            assert fence.block(allowed).equals("real block");
            assert fence.block(protectedOnline).equals("opaque");
            assert fence.fluid(protectedOnline).equals("withheld fluid");
            return true;
        });
        assert protectedShape==null;
        fence.neverWorld(protectedOnline);
        assert !fence.chunkChecks.containsKey(protectedOnline);

        // The ray could otherwise succeed across an already-loaded outside cell; no backing access.
        var forgedLineOfSight=fence.fence.guarded(()->{
            assert fence.block(outsideOnline).equals("opaque");
            assert fence.fluid(outsideOnline).equals("withheld fluid");
            return true;
        });
        assert forgedLineOfSight==null;
        fence.neverWorld(outsideOnline);
        assert !fence.chunkChecks.containsKey(outsideOnline);

        // Every indirect read rechecks permissions, even after a prior true observation in this same preview.
        assert fence.block(movedClaim).equals("real block");
        fence.stateReads.clear();fence.fluidReads.clear();fence.chunkChecks.clear();
        fence.denied.add(movedClaim);
        assert fence.fence.guarded(()->fence.block(movedClaim))==null;
        assert fence.fence.guarded(()->fence.fluid(movedClaim))==null;
        fence.neverWorld(movedClaim);
        assert !fence.chunkChecks.containsKey(movedClaim);

        assert fence.fence.access(unloaded)==Access.UNLOADED;
        assert fence.fence.guarded(()->fence.block(unloaded))==null;
        fence.neverWorld(unloaded);
        assert fence.chunkChecks.containsKey(unloaded);

        assert fence.fence.access(tooFar)==Access.OUTSIDE;
        assert fence.fence.guarded(()->fence.fluid(tooFar))==null;
        fence.neverWorld(tooFar);
        assert !fence.chunkChecks.containsKey(tooFar);

        var arsClosed=new Instrumented(new Plot("ars",ANCHOR,false,Set.of()));
        var arsShared=new Instrumented(new Plot("ars",ANCHOR,true,Set.of()));
        var sharedOnly=ANCHOR.shift(p(0,0,-1));
        assert arsClosed.fence.guarded(()->arsClosed.block(sharedOnly))==null;
        arsClosed.neverWorld(sharedOnly);
        assert arsShared.fence.guarded(()->arsShared.block(sharedOnly)).equals("real block");

        var powerGetterCalls=new AtomicInteger();
        LayoutPreviewApi.LocalModeRead shouldNotScan=()->{powerGetterCalls.incrementAndGet();return true;};
        assert LayoutPreviewApi.localPort("ON",shouldNotScan)==Fact.SIGNAL_DEPENDENT;
        assert LayoutPreviewApi.localPort("OFF",shouldNotScan)==Fact.SIGNAL_DEPENDENT;
        assert LayoutPreviewApi.localPort(null,shouldNotScan)==Fact.UNKNOWN;
        assert powerGetterCalls.get()==0;
        assert LayoutPreviewApi.localPort("IGNORE",shouldNotScan)==Fact.EXPECTED && powerGetterCalls.get()==1;
        assert LayoutPreviewApi.localPort("IGNORE",()->false)==Fact.WRONG;
        assert LayoutPreviewApi.localPort("IGNORE",()->null)==Fact.UNKNOWN;
        System.out.println("PASS layout containment: opaque/unknown shape + sight, tracked block/fluid reads zero on protected/outside/denied/unloaded cells, permit freshness and redstone ON/OFF no native transfer probe; synthetic backing world");
    }
}
