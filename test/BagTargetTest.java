import longlong.ledger.BagTarget;

public final class BagTargetTest {
    public static void main(String[] args) {
        assert BagTarget.shortfall(20, 32) == 12;
        assert BagTarget.shortfall(32, 32) == 0 && BagTarget.shortfall(50, 32) == 0;
        assert BagTarget.shortfall(0, 32) == 32 && BagTarget.shortfall(-1, 32) == -1;
        assert BagTarget.shortfall(0, 0) == -1 && BagTarget.shortfall(0, -1) == -1;
        assert BagTarget.shortfall(0, 36_000_000) == 36_000_000;
        assert BagTarget.shortfall(36_000_000, 1) == 0;
        assert BagTarget.shortfall(0, 36_000_001) == -1;
        assert BagTarget.shortfall(Long.MAX_VALUE, 32) == -1;
        System.out.println("PASS bag target: deficit, enough, true zero, unknown and numeric bounds");
    }
}
