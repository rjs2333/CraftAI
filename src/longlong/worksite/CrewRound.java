package longlong.worksite;

import java.util.UUID;

/** One sale, one new emerald, one destination. Numbers alone never establish a trade or a pickup. */
final class CrewRound {
    static final int LIMIT = 20 * 180;
    enum Step { INVITED, RESERVED, SOLD, IN_BAG, TOSSED, DELIVERED }
    enum End { COMPLETE, CANCELLED, TIMEOUT, LEFT, TERMS, TALLY, LOST, PICKUP, DISABLED }

    record Offer(UUID buyer, String job, String item, int row, int price, int uses, int remaining) {}

    final long id;
    final Offer offer;
    final long deadline;
    Step step = Step.INVITED;
    UUID maid;
    int stock = -1, purse = -1, vault = -1, paid = -1;

    CrewRound(long id, Offer offer, long now) {
        this.id = id;
        this.offer = offer;
        deadline = now + LIMIT;
    }

    boolean expired(long now) { return now >= deadline; }

    boolean reserve(int goods, int emeralds, int stored, UUID helper) {
        if (step != Step.INVITED || goods < offer.price() || emeralds < 0 || stored < 0) return false;
        stock = goods;
        purse = emeralds;
        vault = stored;
        maid = helper;
        step = Step.RESERVED;
        return true;
    }

    // Confirm both the menu opening balance and the native offer's use counter. A discount is OK.
    boolean sale(int beforeGoods, int beforeCash, int cost, int used) {
        if (step != Step.RESERVED || beforeGoods != stock || beforeCash != purse
                || cost <= 0 || cost > offer.price() || used != offer.uses() + 1) return false;
        paid = cost;
        step = Step.SOLD;
        return true;
    }

    boolean collected(int goods, int cash) {
        if (step != Step.SOLD || goods != stock - paid || cash != purse + 1) return false;
        step = Step.IN_BAG;
        return true;
    }

    boolean tossed(int cash, int quantity) {
        if (step != Step.IN_BAG || maid == null || cash != purse || quantity != 1) return false;
        step = Step.TOSSED;
        return true;
    }

    // The server supplies the two sides of the *same* open chest or TLM pre/post pickup.
    boolean delivered(int before, int after, int cash) {
        if (step != (maid == null ? Step.IN_BAG : Step.TOSSED)
                || before != vault || after != vault + 1 || cash != purse) return false;
        step = Step.DELIVERED;
        return true;
    }

    boolean hasBagProof() {
        return step == Step.IN_BAG || step == Step.TOSSED || step == Step.DELIVERED;
    }

    /** For the bound desktop only. Never interpolate a registry id, nickname or saved text. */
    String summary(boolean depositSeen) {
        return switch (step) {
            case INVITED -> "小队已邀请村民，第" + offer.row() + "行报价" + offer.price()
                    + "件换1颗绿宝石。备齐货物，对准收款单箱，在「小队接力」选「约好交到钱箱」，我来验料。";
            case RESERVED -> "同伴已验料" + stock + "件，" + (maid == null ? "单箱收款" : "女仆接款")
                    + "。主人请和原村民按第" + offer.row() + "行只卖一次，最多交" + offer.price() + "件，收钱后关窗。";
            case SOLD -> "村民收下" + paid + "件，尚未核实到账。主人请把1颗绿宝石收进背包并关交易窗。";
            case IN_BAG -> maid != null
                    ? "主人新收到1颗绿宝石。请靠近接款女仆，朝她脚边按一次Q丢出这1颗。"
                    : depositSeen ? "已看到主人存入1颗绿宝石，等待复核。别再存了，对准原单箱，在「小队接力」点「核实钱箱」。"
                    : "主人新收到1颗绿宝石。请亲自存1颗进原单箱，关箱后对准它，在「小队接力」点「核实钱箱」。";
            case TOSSED -> "主人已丢出1颗绿宝石，等待指定女仆拾取。请留在附近，不要再丢。";
            case DELIVERED -> "这次接力已核实。想看看每一棒是谁接的？翻开手账「伙伴小队」，点「伙伴见闻」。";
        };
    }
}
