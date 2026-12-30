package longlong.worksite;

/** One server-thread reading. A past sale never supplies a missing price. */
record ShopSnapshot(String item, int reserve, int stock, ShopTrades.Quote offer, ShopBook.Totals totals) {
    int shortfall() {
        if (stock < 0 || offer == null || offer.remaining() == 0) return -1;
        return Math.max(0, reserve + offer.cost() - stock);
    }

    int availableTrades() {
        if (offer == null || stock < 0) return -1;
        return Math.min(offer.remaining(), Math.max(0, stock - reserve) / offer.cost());
    }

    String wire(String scope) {
        String quote = offer == null ? "0|0|0|0" :
                offer.cost() + "|" + offer.payout() + "|" + offer.remaining() + "|" + (totals.returning() ? 1 : 0);
        return "CWSH1|" + scope + "|" + item + "|" + reserve + "|" + stock + "|" + quote
                + "|" + totals.sales() + "|" + totals.earned() + "|" + totals.lastCost() + "|" + totals.lastPayout();
    }
}
