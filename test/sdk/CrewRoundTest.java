package longlong.worksite;

import java.util.UUID;
import longlong.worksite.CrewRound.Step;

public final class CrewRoundTest {
    private static final UUID BUYER = new UUID(1, 2), MAID = new UUID(3, 4);
    private static final CrewRound.Offer SALE =
            new CrewRound.Offer(BUYER, "minecraft:toolsmith", "minecraft:iron_ingot", 2, 4, 7, 1);

    public static void main(String[] args) {
        var r = new CrewRound(1, SALE, 500);
        assert safe(r, false).contains("报价4件");
        assert !r.expired(500 + CrewRound.LIMIT - 1) && r.expired(500 + CrewRound.LIMIT);
        assert !r.delivered(0, 1, 0) && !r.tossed(0, 1);
        assert !r.reserve(3, 10, 90, null) : "short of stock";
        assert !r.reserve(4, 10, -1, null) : "unreadable is not empty";
        assert r.reserve(4, 10, 90, null);
        assert safe(r, false).contains("单箱收款");
        assert !r.reserve(4, 10, 90, MAID) : "cannot switch the destination";
        assert !r.sale(4, 10, 4, 7) && !r.sale(4, 10, 4, 9) : "stale and multiple uses";
        assert !r.sale(4, 11, 4, 8) && !r.sale(5, 10, 4, 8) : "changed between booking and sale";
        assert !r.sale(4, 10, 5, 8) : "price over the agreed maximum";
        assert r.sale(4, 10, 3, 8) : "native discount and last use";
        assert safe(r, false).contains("尚未核实到账");
        assert !r.sale(4, 10, 3, 8) && r.step == Step.SOLD : "duplicate event";
        assert !r.collected(1, 10) && !r.collected(4, 11) && !r.collected(1, 12);
        assert r.collected(1, 11);
        assert safe(r, false).contains("请亲自存") && safe(r, true).contains("等待复核");
        assert !r.tossed(10, 1) && !r.delivered(90, 90, 10) && !r.delivered(90, 91, 11);
        assert !r.delivered(89, 91, 10) && !r.delivered(90, 92, 10);
        assert r.delivered(90, 91, 10) && !r.delivered(90, 91, 10);
        assert safe(r, true).contains("已核实");

        var maid = new CrewRound(2, SALE, 700);
        assert maid.reserve(8, 3, 12, MAID) && maid.sale(8, 3, 4, 8) && maid.collected(4, 4);
        assert safe(maid, false).contains("接款女仆");
        assert !maid.delivered(12, 13, 3) : "not this owner's toss";
        assert !maid.tossed(3, 2) && !maid.tossed(4, 1) && maid.tossed(3, 1);
        assert safe(maid, false).contains("等待指定女仆拾取");
        assert !maid.tossed(3, 1) && !maid.delivered(12, 12, 3);
        assert !maid.delivered(13, 14, 3) : "a previous pickup is not this order";
        assert maid.delivered(12, 13, 3);
        System.out.println("PASS pure crew deadlines, single use, discounted sale, three deltas, maid toss and private summaries");
    }

    private static String safe(CrewRound round, boolean depositSeen) {
        var text = round.summary(depositSeen);
        assert !text.isBlank() && text.length() <= 150 && !text.contains("|")
                && !text.contains("/craftai") && !text.contains("/ourscraft")
                && !text.contains("minecraft:") && !text.contains(BUYER.toString()) && !text.contains(MAID.toString());
        return text;
    }
}
