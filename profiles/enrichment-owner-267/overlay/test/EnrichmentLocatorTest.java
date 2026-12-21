import static longlong.learning.EnrichmentLocator.*;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

public final class EnrichmentLocatorTest {
    private static final Point A=new Point(3,64,3), B=new Point(4,64,3);
    private static final Scope ONE=new Scope(new UUID(0,1),"minecraft:overworld",new UUID(0,2),new UUID(0,3));
    private static final Scope TWO=new Scope(new UUID(0,4),"minecraft:overworld",new UUID(0,2),new UUID(0,3));
    private static final Scope OTHER_BODY=new Scope(ONE.worldInstance(),ONE.dimension(),ONE.owner(),new UUID(0,6));

    private static final class Native implements Bridge {
        long authority=1, tick=40, reload=0, readID=0;
        int lookups, auths, locations;
        boolean authorized=true, powered=true, output=true, replay=false, drift=false;
        int available=1;
        Placement at=new Placement(A,new UUID(0,100),BLOCK);
        Route actual;
        Scope claimed;
        Native(Route r){actual=r;}
        public Optional<Grant> authorize(Scope s) {
            auths++;
            return authorized?Optional.of(new Grant(claimed==null?s:claimed,authority)):Optional.empty();
        }
        public Optional<Site> approvedSite(Grant g,Point coord) {
            locations++;
            return at.at().equals(coord)?Optional.of(new Site(at,tick,reload)):Optional.empty();
        }
        public Optional<NativeRead> readOnce(Grant g,Site site) {
            lookups++;
            if (!replay) readID++;
            var stamped=drift?new Site(site.placement(),site.tick()+1,site.reloadEpoch()):site;
            return Optional.of(new NativeRead(stamped,readID,actual,powered,output,available));
        }
    }
    private static Route route(String spec, String input){
        return new Route(spec,input,1,TARGET,2);
    }
    private static Route projected(String[] a,int i) {
        return new Route(a[i],a[i+1],Integer.parseInt(a[i+2]),a[i+3],Integer.parseInt(a[i+4]));
    }
    private static void status(Reply reply,Status status) {
        if (reply.status()!=status || ((status==Status.READ_CURRENT)!=(reply.route()!=null && reply.observation()!=null)))
            throw new AssertionError(status.name());
    }
    private static void require(boolean p) {
        if (!p) throw new AssertionError("locator contract");
    }
    private static final class ToolSteps {
        int count;
        Point knownDirectory(Point site){count++; return site;}
        Reply read(Session session,Point site){count++; return session.read(site);}
        Reply recall(Session session){count++; return session.recall();}
        Reply register(Session session,UUID receipt){count++; return session.remember(receipt);}
    }

    public static void main(String[] args) throws Exception {
        var baseline=args.length==10?projected(args,0):route("mekanism:processing/iron/clump/from_ore","minecraft:iron_ore");
        var refreshed=args.length==10?projected(args,5):route(baseline.recipe(),"minecraft:iron_nugget");
        require(args.length==0 || args.length==10);
        require(baseline.recipe().equals(refreshed.recipe()) && !baseline.input().equals(refreshed.input()));
        var store=new Store();
        var bridge=new Native(baseline);
        var cold=store.session(ONE,bridge);
        status(cold.recall(),Status.NO_LOCATOR);
        require(bridge.lookups==0);
        var coldSteps=new ToolSteps();
        var original=coldSteps.read(cold,coldSteps.knownDirectory(A));
        status(original,Status.READ_CURRENT);
        require(bridge.lookups==1 && original.route().equals(baseline));

        // An actual discovery/read alone must not silently register. Separate session cannot mint the ticket.
        var warm=store.session(ONE,bridge);
        status(warm.recall(),Status.NO_LOCATOR);
        status(warm.remember(original.observation()),Status.NOT_CURRENT);
        var registration=new ToolSteps();
        status(registration.register(cold,original.observation()),Status.LOCATOR_SAVED);
        require(bridge.lookups==1);
        status(cold.remember(original.observation()),Status.NOT_CURRENT);
        var warmSteps=new ToolSteps();
        var same=warmSteps.recall(warm);
        status(same,Status.READ_CURRENT);
        require(bridge.lookups==2 && same.route().equals(baseline) && !same.observation().equals(original.observation()));

        bridge.reload=1; bridge.tick++; bridge.actual=refreshed;
        status(warm.remember(same.observation()),Status.NOT_CURRENT);
        var changedSteps=new ToolSteps();
        var changed=changedSteps.recall(warm);
        status(changed,Status.READ_CURRENT);
        require(bridge.lookups==3 && changed.route().equals(refreshed));
        bridge.replay=true;
        status(warm.recall(),Status.NOT_CURRENT);
        bridge.replay=false; bridge.drift=true;
        status(warm.recall(),Status.NOT_CURRENT);
        bridge.drift=false;

        // Power, output and stock are live viability requirements; no data on negative.
        bridge.powered=false;
        status(warm.recall(),Status.NO_VIABLE_ROUTE);
        bridge.powered=true; bridge.output=false;
        status(warm.recall(),Status.NO_VIABLE_ROUTE);
        bridge.output=true; bridge.available=0;
        status(warm.recall(),Status.NO_VIABLE_ROUTE);
        bridge.available=1;
        int before=bridge.lookups;
        status(store.session(TWO,bridge).recall(),Status.NO_LOCATOR);
        status(store.session(OTHER_BODY,bridge).recall(),Status.NO_LOCATOR);
        require(bridge.lookups==before);
        bridge.claimed=TWO;
        status(warm.recall(),Status.NOT_AVAILABLE);
        require(bridge.lookups==before);
        bridge.claimed=null;

        // Machine move and same-cell replacement must not use the stored placement or query it again.
        var armed=cold.read(A);
        status(cold.remember(armed.observation()),Status.LOCATOR_SAVED);
        bridge.at=new Placement(B,new UUID(0,101),BLOCK);
        before=bridge.lookups;
        status(warm.recall(),Status.NO_LOCATOR);
        require(bridge.lookups==before);
        var relocated=warm.read(B);
        status(relocated,Status.READ_CURRENT);
        status(warm.remember(relocated.observation()),Status.LOCATOR_SAVED);
        bridge.at=new Placement(B,new UUID(0,102),BLOCK);
        before=bridge.lookups;
        status(warm.recall(),Status.NO_LOCATOR);
        require(bridge.lookups==before);

        // Observed denial invalidates pending register tickets across sessions and does no native reads at all.
        var last=cold.read(B);
        status(cold.remember(last.observation()),Status.LOCATOR_SAVED);
        var pending=cold.recall();
        bridge.authorized=false;
        before=bridge.lookups;
        int cells=bridge.locations;
        status(warm.recall(),Status.NOT_AVAILABLE);
        require(bridge.lookups==before && bridge.locations==cells);
        bridge.authorized=true; bridge.authority++;
        status(cold.remember(pending.observation()),Status.NOT_CURRENT);
        status(warm.recall(),Status.NO_LOCATOR);
        require(bridge.lookups==before);
        var another=cold.read(B);
        bridge.tick+=1201;
        status(cold.remember(another.observation()),Status.NOT_CURRENT);

        before=bridge.auths;
        var result=new AtomicReference<Reply>();
        var async=new Thread(()->result.set(warm.read(B)));
        async.start(); async.join();
        status(result.get(),Status.NOT_AVAILABLE);
        require(before==bridge.auths);
        System.out.println("PASS ephemeral explicit register; typed read bridge re-queries same-ID current ingredients");
        System.out.println("PASS cross-world/body, move/same-cell rebuild, revoked power/state, replay, expiry, wrong-thread all refuse");
        int net=coldSteps.count-warmSteps.count-registration.count;
        require(coldSteps.count==2 && warmSteps.count==1 && changedSteps.count==1 && registration.count==1 && net==0);
        System.out.printf("cold %d / warm %d / changed %d under deterministic harness; optional registration %d; first same-epoch revisit net %d.%n",
                          coldSteps.count,warmSteps.count,changedSteps.count,registration.count,net);
    }
}
