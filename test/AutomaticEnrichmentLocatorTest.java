import static longlong.learning.EnrichmentLocator.*;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Repeatable local controller comparison. Neither controller constitutes autonomous model choice. */
public final class AutomaticEnrichmentLocatorTest {
    private static final Point A=new Point(3,64,3), B=new Point(6,64,3);
    private static final Scope WORLD=new Scope(new UUID(0,1),"minecraft:overworld",new UUID(0,2),new UUID(0,3));

    private static final class Native implements Bridge {
        long epoch=0, tick=40, reload=0, seq=0;
        int locates, reads, authorizations;
        boolean permitted=true, viable=true, replay=false;
        Route route;
        Point lastRead;
        Map<Point,Placement> machines=new HashMap<>();

        Native(Route initial) {
            route=initial;
            machines.put(A,new Placement(A,new UUID(0,4),BLOCK));
            machines.put(B,new Placement(B,new UUID(0,5),BLOCK));
        }

        @Override public Optional<Grant> authorize(Scope scope) {
            authorizations++;
            return permitted && scope.equals(WORLD)?Optional.of(new Grant(WORLD,epoch)):Optional.empty();
        }

        @Override public Optional<Site> approvedSite(Grant grant,Point at) {
            locates++;
            var found=machines.get(at);
            return permitted && grant.scope().equals(WORLD) && grant.authorizationEpoch()==epoch && found!=null
                    ? Optional.of(new Site(found,tick,reload)):Optional.empty();
        }

        @Override public Optional<NativeRead> readOnce(Grant grant,Site site) {
            reads++;
            lastRead=site.placement().at();
            check(permitted && grant.scope().equals(WORLD) && grant.authorizationEpoch()==epoch
                    && machines.get(site.placement().at()).equals(site.placement()) && site.reloadEpoch()==reload,
                    "unapproved native read");
            if (!replay) seq++;
            return Optional.of(new NativeRead(site,seq,route,viable,true,1));
        }

        void next() { tick++; }
    }

    private static final class Task {
        final Store store;
        final Native bridge;
        final Session session;
        final Point approvedDirectory;
        int toolCalls,registrationCalls;

        Task(Store store,Native bridge,Point approvedDirectory,boolean automatic) {
            this.store=store; this.bridge=bridge; this.approvedDirectory=approvedDirectory;
            session=automatic?store.automaticSession(WORLD,bridge):store.session(WORLD,bridge);
        }

        // Deterministic directory in this test, separate from the native recipe read.
        Point find() { toolCalls++; return approvedDirectory; }
        Reply read(Point site) { toolCalls++; return session.read(site); }
        Reply recall() { toolCalls++; return session.recall(); }
        Reply remember(UUID ticket) { toolCalls++; registrationCalls++; return session.remember(ticket); }
    }

    private static Route row(String[] a,int from) {
        return new Route(a[from],a[from+1],Integer.parseInt(a[from+2]),a[from+3],Integer.parseInt(a[from+4]));
    }
    private static void check(boolean p,String why) { if (!p) throw new AssertionError(why); }
    private static void status(Reply r,Status s) {
        check(r.status()==s,"wrong gate result "+s);
        if (s!=Status.READ_CURRENT) check(r.route()==null && r.observation()==null,"withheld payload leaked");
    }
    private static void result(Reply r,Route expected) {
        status(r,Status.READ_CURRENT);
        check(r.observation()!=null && expected.equals(r.route()),"fresh route mismatch");
    }

    public static void main(String[] args) {
        check(args.length==0 || args.length==10,"expected zero or two recipes");
        var original=args.length==10?row(args,0):new Route("mekanism:processing/iron/dust/from_ore","minecraft:iron_ore",1,TARGET,2);
        var changed=args.length==10?row(args,5):new Route(original.recipe(),"minecraft:iron_nugget",1,TARGET,2);
        check(original.recipe().equals(changed.recipe()) && !original.input().equals(changed.input()),"not a same-ID rebind");
        var bridge=new Native(original);
        var control=new Store();
        var auto=new Store();

        // Same native world/stock and fresh independent sessions. A control with no notes must again find.
        var c1=new Task(control,bridge,A,false);
        result(c1.read(c1.find()),original);
        bridge.next();
        var c2=new Task(control,bridge,A,false);
        result(c2.read(c2.find()),original);
        status(control.session(WORLD,bridge).recall(),Status.NO_LOCATOR);
        bridge.next();
        var a1=new Task(auto,bridge,A,true);
        int before=bridge.reads, sites=bridge.locates;
        var cold=a1.read(a1.find());
        result(cold,original);
        check(bridge.reads==before+1 && bridge.locates==sites+1 && a1.registrationCalls==0,
                "recording required an extra tool or native call");

        // A second identical machine exists; warm does not wander to its directory default.
        bridge.next();
        var a2=new Task(auto,bridge,B,true);
        before=bridge.reads;
        result(a2.recall(),original);
        check(bridge.reads==before+1 && a2.toolCalls==1 && a2.registrationCalls==0 && A.equals(bridge.lastRead),
                "warm skipped, duplicated or substituted actual native read");
        bridge.next();
        var a3=new Task(auto,bridge,B,true);
        result(a3.recall(),original);
        bridge.next();
        var known=new Task(new Store(),bridge,A,true);
        result(known.read(A),original);

        bridge.next(); bridge.reload++; bridge.route=changed;
        var afterReload=new Task(auto,bridge,B,true);
        var changedResult=afterReload.recall();
        result(changedResult,changed);
        check(!cold.observation().equals(changedResult.observation()),"reused receipt");

        // Missing original does not silently jump to another identical machine. Count the failed check.
        bridge.next(); bridge.machines.remove(A);
        var relocate=new Task(auto,bridge,B,true);
        before=bridge.reads;
        status(relocate.recall(),Status.NO_LOCATOR);
        check(bridge.reads==before,"read a substitute on locator miss");
        result(relocate.read(relocate.find()),changed);
        bridge.next();
        result(new Task(auto,bridge,A,true).recall(),changed);
        check(B.equals(bridge.lastRead),"reacquired location wasn't recorded");

        // Same position, new BlockEntity. Failed authorized reads cannot seed recording.
        bridge.next(); bridge.machines.put(B,new Placement(B,new UUID(0,9),BLOCK));
        before=bridge.reads;
        var replacement=new Task(auto,bridge,B,true);
        status(replacement.recall(),Status.NO_LOCATOR);
        check(bridge.reads==before,"queried replacement via old locator");
        bridge.viable=false;
        status(replacement.read(replacement.find()),Status.NO_VIABLE_ROUTE);
        status(new Task(auto,bridge,B,true).recall(),Status.NO_LOCATOR);
        bridge.viable=true; bridge.replay=true;
        status(replacement.read(B),Status.NOT_CURRENT);
        status(new Task(auto,bridge,B,true).recall(),Status.NO_LOCATOR);
        bridge.replay=false; bridge.next();
        result(replacement.read(B),changed);

        // Observer withdrawal prevents even checking a coordinate, not just withholding a result.
        bridge.permitted=false; bridge.next();
        before=bridge.reads; sites=bridge.locates;
        var revoked=new Task(auto,bridge,B,true);
        status(revoked.recall(),Status.NOT_AVAILABLE);
        status(revoked.read(B),Status.NOT_AVAILABLE);
        check(bridge.reads==before && bridge.locates==sites,"revoked task read a position or recipe");
        bridge.epoch++; bridge.permitted=true;
        status(new Task(auto,bridge,B,true).recall(),Status.NO_LOCATOR);
        // Manual registration remains a different operation; it cannot be reused in auto mode.
        status(auto.automaticSession(WORLD,bridge).remember(cold.observation()),Status.NOT_AVAILABLE);

        int firstGain=c2.toolCalls-a2.toolCalls-a1.registrationCalls;
        int twoGain=c2.toolCalls*2-a2.toolCalls-a3.toolCalls-a1.registrationCalls;
        check(c1.toolCalls==2 && c2.toolCalls==2 && a1.toolCalls==2 && a2.toolCalls==1 && a3.toolCalls==1
              && afterReload.toolCalls==1 && firstGain==1 && twoGain==2 && known.toolCalls==1
              && relocate.toolCalls==3 && a1.registrationCalls==0,"comparison step count");
        System.out.printf("PASS automatic position-only note: control %d/%d, auto %d/%d/%d, reload %d, registration %d; net %d then %d.%n",
                c1.toolCalls,c2.toolCalls,a1.toolCalls,a2.toolCalls,a3.toolCalls,afterReload.toolCalls,a1.registrationCalls,firstGain,twoGain);
        System.out.println("PASS known-position 1/1, moved miss+reacquire 3, same-type substitution/replay/revocation never reuses old recipe.");
    }
}
