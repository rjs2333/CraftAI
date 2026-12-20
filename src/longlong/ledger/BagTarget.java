package longlong.ledger;

/** Target math without reading game state or treating unknown as empty. */
public final class BagTarget {
    private BagTarget() {}

    public static boolean valid(int target) {
        return target > 0 && target <= 36_000_000;
    }

    /** -1 means no usable amount; callers must only pass a fresh authorized count. */
    public static long shortfall(long current, int target) {
        if (!valid(target) || current < 0 || current > 36_000_000) return -1;
        return Math.max(0L, target - current);
    }
}
