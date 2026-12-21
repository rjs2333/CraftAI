package longlong.worksite;

import longlong.worksite.MineAiDeliveryTakeLane.Counts;

public final class MineAiDeliveryTakeTest {
    public static void main(String[] args) {
        assert MineAiDeliveryTakeLane.wholeWithin(9, 5, 1, 4, 4) == 4;
        assert MineAiDeliveryTakeLane.wholeWithin(64, 200, 20, 64, 64) == 64;
        assert MineAiDeliveryTakeLane.wholeWithin(3, 12, 1, 4, 64) == 0; // cap
        assert MineAiDeliveryTakeLane.wholeWithin(9, 4, 1, 4, 64) == 0; // actual shortage less held
        assert MineAiDeliveryTakeLane.wholeWithin(9, 5, 1, 4, 3) == 0; // would leave cursor remainder
        assert MineAiDeliveryTakeLane.wholeWithin(64, 6, 6, 1, 64) == 0; // bag already fills need
        assert MineAiDeliveryTakeLane.wholeWithin(64, -1, 0, 1, 64) == 0; // no fresh stock
        assert MineAiDeliveryTakeLane.wholeWithin(64, 5, -1, 1, 64) == 0;
        assert MineAiDeliveryTakeLane.wholeWithin(100, 200, 0, 65, 99) == 0;
        assert MineAiDeliveryTakeLane.wholeWithin(64, 5, 0, 0, 64) == 0;
        var before = new Counts(4, 3, 5);
        assert MineAiDeliveryTakeLane.consistent(4, before, new Counts(0, 7, 9));
        assert !MineAiDeliveryTakeLane.consistent(4, before, new Counts(0, 7, 8));
        assert !MineAiDeliveryTakeLane.consistent(4, before, new Counts(0, 6, 9));
        assert !MineAiDeliveryTakeLane.consistent(4, before, new Counts(1, 7, 9));
        assert !MineAiDeliveryTakeLane.consistent(4, before, null);
        assert !MineAiDeliveryTakeLane.consistent(0, before, before);
        System.out.println("PASS TAKE policy: whole stack only under same exact consent bound, shortage and capacity; all three real readbacks must agree (offline fixtures)");
    }
}
