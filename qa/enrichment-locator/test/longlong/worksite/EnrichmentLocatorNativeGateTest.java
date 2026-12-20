package longlong.worksite;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import static longlong.worksite.MekanismEnrichmentHostBridge.Gate;

/** Rehearses the exact gate helpers using fake principals. Never loads a world, player, or native recipe. */
public final class EnrichmentLocatorNativeGateTest {
    private static final UUID OWNER=new UUID(0,1), BODY=new UUID(0,2);
    private static final class FakeNative {
        final Set<UUID> uuidAllowed;
        final List<UUID> checked=new ArrayList<>();
        int operatorCalls, holders, stockReads;
        final Object companionBag=new Object();
        boolean grantEnabled=true;
        FakeNative(Set<UUID> allowed) { uuidAllowed=allowed; }
        boolean asOperatorPlayer(UUID ignored) { operatorCalls++; return true; }
        boolean asUuid(UUID id) { checked.add(id); return uuidAllowed.contains(id); }
        String holder(Object site) { holders++; return "baseline"; }
        Object currentBag(Object site) { stockReads++; return companionBag; }
    }

    public static void main(String[] args) {
        var deniedOwner=new FakeNative(Set.of(BODY));
        // The alternate API would permit this operator; the UUID route used below does not.
        require(deniedOwner.asOperatorPlayer(OWNER) && deniedOwner.operatorCalls==1);
        require(!Gate.both(OWNER,BODY,deniedOwner::asUuid));
        require(deniedOwner.checked.equals(List.of(OWNER)) && deniedOwner.operatorCalls==1);

        var deniedBody=new FakeNative(Set.of(OWNER));
        require(deniedBody.asOperatorPlayer(BODY) && deniedBody.operatorCalls==1);
        require(baseline(deniedBody,true).isEmpty());
        require(deniedBody.checked.equals(List.of(OWNER,BODY)) && deniedBody.holders==0 && deniedBody.operatorCalls==1);

        var invisible=new FakeNative(Set.of(OWNER,BODY));
        require(baseline(invisible,false).isEmpty() && invisible.checked.isEmpty() && invisible.holders==0);
        var positive=new FakeNative(Set.of(OWNER,BODY));
        require(baseline(positive,true).orElseThrow().equals("baseline"));
        require(positive.checked.equals(List.of(OWNER,BODY)) && positive.holders==1 && positive.operatorCalls==0);
        var same=new FakeNative(Set.of(OWNER,BODY));
        require(!Gate.both(OWNER,OWNER,same::asUuid) && same.checked.isEmpty());
        var changed=new FakeNative(Set.of(OWNER,BODY));
        require(stock(changed,true).orElseThrow()==changed.companionBag);
        require(baseline(changed,true).orElseThrow().equals("baseline"));
        require(stock(changed,true).orElseThrow()==changed.companionBag);
        require(changed.stockReads==2 && changed.holders==1);
        changed.grantEnabled=false;
        int nativeChecks=changed.checked.size();
        require(stock(changed,true).isEmpty() && baseline(changed,true).isEmpty());
        require(changed.stockReads==2 && changed.holders==1 && changed.checked.size()==nativeChecks);

        var blockedBody=new FakeNative(Set.of(OWNER));
        require(stock(blockedBody,true).isEmpty() && blockedBody.stockReads==0);
        require(stock(invisible,false).isEmpty() && invisible.stockReads==0);
        System.out.println("PASS UUID dual gate rejects operator exceptions; owner/body denial cannot read baseline holder");
        System.out.println("PASS invisible site leaves native checks/holder untouched; approved positive reads holder exactly once");
        System.out.println("PASS positive reads use the same companion bag; after revocation, neither bag nor holder is read");
    }

    private static Optional<Object> currentSite(FakeNative nativeApi,boolean visible) {
        return nativeApi.grantEnabled && visible && Gate.both(OWNER,BODY,nativeApi::asUuid)
                ? Optional.of(new Object()) : Optional.empty();
    }
    private static Optional<String> baseline(FakeNative nativeApi,boolean visible) {
        return Gate.after(currentSite(nativeApi,visible),nativeApi::holder);
    }
    private static Optional<Object> stock(FakeNative nativeApi,boolean visible) {
        return Gate.after(currentSite(nativeApi,visible),nativeApi::currentBag);
    }
    private static void require(boolean met) { if (!met) throw new AssertionError("dual native gate regression"); }
}
