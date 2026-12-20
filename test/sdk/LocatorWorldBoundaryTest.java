package longlong.worksite;

import java.util.concurrent.atomic.AtomicInteger;

public final class LocatorWorldBoundaryTest {
    private static final Object PACKS=new Object(), RECIPES=new Object();
    private static final AtomicInteger READS=new AtomicInteger();

    private static LocatorWorldBoundary.Published nativeAccess() {
        READS.incrementAndGet();
        return new LocatorWorldBoundary.Published(PACKS,RECIPES);
    }
    private static void removed(LocatorWorldBoundary.Lease lease, LocatorWorldBoundary.Proof proof,
                                LocatorWorldBoundary.Scope scope) {
        int n=READS.get();
        assert lease.current(proof,scope,LocatorWorldBoundaryTest::nativeAccess).isEmpty();
        assert READS.get()==n : "retired access touched resource read";
    }
    public static void main(String[] args) {
        var gate=new LocatorWorldBoundary();
        var serverA=new String("same-server-name");
        var serverB=new String("same-server-name");
        var serverA2=new String("same-server-name");
        var levelA=new String("minecraft:overworld");
        var levelB=new String("minecraft:overworld");
        var levelA2=new String("minecraft:overworld");
        var owner=new String("same-owner");
        var body=new String("same-companion");
        var a=new LocatorWorldBoundary.Scope(serverA,levelA,owner,body);
        var b=new LocatorWorldBoundary.Scope(serverB,levelB,owner,body);
        var restarted=new LocatorWorldBoundary.Scope(serverA2,levelA2,owner,body);
        var allowA=new LocatorWorldBoundary.Proof(a,1);

        assert gate.open(allowA,a)==null : "pre-start";
        gate.started(serverA);
        assert gate.open(null,a)==null : "no owner consent";
        assert gate.open(allowA,b)==null : "equal names cannot grant";
        var live=gate.open(allowA,a);
        assert live.current(allowA,a,LocatorWorldBoundaryTest::nativeAccess).orElseThrow()==0;
        assert live.current(allowA,a,()->new LocatorWorldBoundary.Published(new Object(),RECIPES)).orElseThrow()==1;
        assert live.current(allowA,a,()->new LocatorWorldBoundary.Published(PACKS,new Object())).orElseThrow()==2;
        gate.actorLeft(new String("same-owner")); // irrelevant entity, even with equal value
        gate.levelLeft(levelB);
        gate.stopped(serverB);
        gate.started(serverA); // duplicate start doesn't reset consumed generation
        assert live.current(allowA,a,LocatorWorldBoundaryTest::nativeAccess).orElseThrow()==3;

        gate.actorLeft(owner); // logout while live
        removed(live,allowA,a);
        assert gate.open(allowA,a)==null : "same-generation rejoin";
        var allowA2=new LocatorWorldBoundary.Proof(a,2);
        var beforeMove=gate.open(allowA2,a);
        assert beforeMove.current(allowA2,a,LocatorWorldBoundaryTest::nativeAccess).isPresent();
        gate.actorLeft(body); // dimension-change event, even if identity later returns to A
        removed(beforeMove,allowA2,a);
        assert gate.open(allowA2,a)==null : "A-B-A dimension lease returned";

        var allowA3=new LocatorWorldBoundary.Proof(a,3);
        var beforeUnload=gate.open(allowA3,a);
        assert beforeUnload.current(allowA3,a,LocatorWorldBoundaryTest::nativeAccess).isPresent();
        gate.levelLeft(levelA);
        removed(beforeUnload,allowA3,a);

        var allowA4=new LocatorWorldBoundary.Proof(a,4);
        var beforeStop=gate.open(allowA4,a);
        assert beforeStop.current(allowA4,a,LocatorWorldBoundaryTest::nativeAccess).isPresent();
        gate.stopped(serverA); // stop while grant remains active
        removed(beforeStop,allowA4,a);
        assert gate.open(allowA4,a)==null : "can't open outside a server lifecycle";
        gate.started(serverB);
        assert gate.open(allowA4,a)==null;
        assert gate.open(allowA4,b)==null : "cannot retarget existing owner proof";
        var allowB=new LocatorWorldBoundary.Proof(b,1);
        var differentSave=gate.open(allowB,b);
        beforeStop.close(); // delayed close must not affect later lease
        assert differentSave.current(allowB,b,LocatorWorldBoundaryTest::nativeAccess).isPresent();

        gate.started(serverA2); // no stop for B: fail closed on server replacement too
        removed(differentSave,allowB,b);
        removed(beforeStop,allowA4,restarted);
        assert gate.open(allowA4,restarted)==null : "can't replay even when save name and UUIDs match";
        assert gate.open(null,restarted)==null : "no renewed owner action";
        var allowRestart=new LocatorWorldBoundary.Proof(restarted,1);
        var afterRestart=gate.open(allowRestart,restarted);
        assert afterRestart.current(allowRestart,restarted,LocatorWorldBoundaryTest::nativeAccess).orElseThrow()==0;
        // Both genuinely-live earlier handles must remain dead during the new A positive scope.
        removed(beforeStop,allowA4,restarted);
        removed(differentSave,allowB,restarted);
        assert afterRestart.current(allowRestart,restarted,LocatorWorldBoundaryTest::nativeAccess).orElseThrow()==0;
        removed(afterRestart,new LocatorWorldBoundary.Proof(restarted,1),restarted); // fabricated equal proof
        assert gate.open(allowRestart,restarted)==null : "source replacement burns the grant";

        var allowRevokedWorld=new LocatorWorldBoundary.Proof(restarted,2);
        var withdrawn=gate.open(allowRevokedWorld,restarted);
        removed(withdrawn,null,restarted);
        assert gate.open(allowRevokedWorld,restarted)==null : "withdrawn proof cannot reopen";

        var allowUnknown=new LocatorWorldBoundary.Proof(restarted,3);
        var unknown=gate.open(allowUnknown,restarted);
        assert unknown.current(allowUnknown,restarted,()->new LocatorWorldBoundary.Published(PACKS,null)).isEmpty();
        removed(unknown,allowUnknown,restarted);
        var allowError=new LocatorWorldBoundary.Proof(restarted,4);
        var errored=gate.open(allowError,restarted);
        assert errored.current(allowError,restarted,()->{throw new IllegalStateException();}).isEmpty();
        removed(errored,allowError,restarted);
    }
}
