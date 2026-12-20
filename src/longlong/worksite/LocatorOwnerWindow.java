package longlong.worksite;

import java.util.function.BooleanSupplier;

/** One owner-consented machine, one permission epoch, at most a thirty-second monotonic window. */
final class LocatorOwnerWindow {
    static final long TTL=30_000_000_000L;
    private final LocatorWorldBoundary.Proof proof;
    private final Object tile;
    private final long begin;
    private boolean retired;
    LocatorOwnerWindow(LocatorWorldBoundary.Proof proof,Object tile,long begin) {
        if (proof==null || tile==null) throw new IllegalArgumentException("locator_owner_window");
        this.proof=proof;
        this.tile=tile;
        this.begin=begin;
    }
    LocatorWorldBoundary.Proof current(LocatorWorldBoundary.Scope scope,long now,BooleanSupplier nativeGate) {
        if (retired || !proof.scope().same(scope)) return null;
        long elapsed=now-begin;
        if (elapsed<0 || elapsed>=TTL || !approved(nativeGate)) {
            retired=true;
            return null;
        }
        return proof;
    }
    private static boolean approved(BooleanSupplier nativeGate) {
        try { return nativeGate.getAsBoolean(); }
        catch (RuntimeException unavailable) { return false; }
    }
    boolean owns(Object candidate) { return tile==candidate; }
    void revoke(){ retired=true; }
}
