package longlong.worksite;

import java.util.concurrent.atomic.AtomicInteger;

public final class LocatorOwnerWindowTest {
    public static void main(String[] args) {
        var game=new Object(); var level=new Object(); var owner=new Object(); var body=new Object();
        var exact=new LocatorWorldBoundary.Scope(game,level,owner,body);
        var wrongOwner=new LocatorWorldBoundary.Scope(game,level,new Object(),body);
        var wrongBody=new LocatorWorldBoundary.Scope(game,level,owner,new Object());
        var wrongWorld=new LocatorWorldBoundary.Scope(new Object(),level,owner,body);
        var proof=new LocatorWorldBoundary.Proof(exact,1);
        var tile=new String("same block");
        var count=new AtomicInteger();
        java.util.function.BooleanSupplier allow=()->{count.incrementAndGet(); return true;};
        var fresh=new LocatorOwnerWindow(proof,tile,1);
        assert fresh.current(wrongOwner,1,allow)==null && fresh.current(wrongBody,1,allow)==null;
        assert fresh.current(wrongWorld,1,allow)==null && count.get()==0;
        assert fresh.owns(tile) && !fresh.owns(new String("same block"));
        assert fresh.current(exact,1,allow)==proof && count.get()==1;
        assert fresh.current(exact,LocatorOwnerWindow.TTL,allow)==proof && count.get()==2;
        assert fresh.current(exact,LocatorOwnerWindow.TTL+1,allow)==null && count.get()==2;
        assert fresh.current(exact,1,allow)==null && count.get()==2 : "expired source cannot revive";

        var now=100L;
        var denied=new LocatorOwnerWindow(proof,tile,now);
        assert denied.current(exact,now,()->false)==null;
        assert denied.current(exact,now,allow)==null && count.get()==2 : "lost native access cannot revive";
        var explicit=new LocatorOwnerWindow(proof,tile,now);
        explicit.revoke();
        assert explicit.current(exact,now,allow)==null && count.get()==2;
        var rollback=new LocatorOwnerWindow(proof,tile,now);
        assert rollback.current(exact,now-1,allow)==null && count.get()==2;
        var unknown=new LocatorOwnerWindow(proof,tile,now);
        assert unknown.current(exact,now,()->{throw new IllegalStateException();})==null;
        assert unknown.current(exact,now,allow)==null && count.get()==2;
    }
}
