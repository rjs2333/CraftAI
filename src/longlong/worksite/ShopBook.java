package longlong.worksite;

import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

/** One owner's sales per save. The live chest grant is never serialized. */
final class ShopBook extends SavedData {
    private static final Factory<ShopBook> FACTORY =
            new Factory<>(ShopBook::new, ShopBook::load, DataFixTypes.LEVEL);

    record Totals(long sales, long earned, int lastCost, int lastPayout, boolean returning) {}
    record Opening(long day, String profession, String product, int cost, int payout) {}

    private CompoundTag products = new CompoundTag();
    private Opening opening;
    private String item = "";
    private int reserve;
    private ShopCounter counter;

    static ShopBook of(ServerPlayer player) {
        return player.serverLevel().getServer().overworld().getDataStorage()
                .computeIfAbsent(FACTORY, "craftai_shop_" + player.getUUID());
    }

    static ShopBook existing(ServerPlayer player) {
        return player.serverLevel().getServer().overworld().getDataStorage()
                .get(FACTORY, "craftai_shop_" + player.getUUID());
    }

    static ShopBook active(ServerPlayer player) {
        if (!ShopCounter.authorized(player)) return null;
        var book = of(player);
        return book.counter != null && book.counter.inDimension(player) ? book : null;
    }

    void open(ShopCounter selected, String product, int keep) {
        counter = selected;
        item = product;
        reserve = keep;
        setDirty();
    }

    void close() { counter = null; }
    ShopCounter counter() { return counter; }
    String itemId() { return item; }
    int reserve() { return reserve; }

    // A first managed sale needs a ledger page. A later shift must not rewrite a manual reopening draft.
    void rememberCounter(String product, int keep) {
        if (item.isEmpty()) {
            item = product;
            reserve = keep;
            setDirty();
        }
    }

    boolean hasSale() {
        return products.getAllKeys().stream().anyMatch(key -> products.getCompound(key).getLong("sales") > 0);
    }

    long visits() { return products.getCompound(item).getLong("visits"); }
    Opening opening() { return opening; }

    static String openingReceipt(ServerPlayer owner) {
        if (!ShopCounter.authorized(owner)) return "";
        var book = existing(owner);
        if (book == null || !book.hasSale()) return "none";
        var sale = book.opening;
        if (sale == null) return "legacy";
        return sale.day() + "|" + sale.profession() + "|" + sale.product() + "|" + sale.cost() + "|" + sale.payout();
    }

    void recordVisit(UUID buyer) {
        if (!totals(buyer).returning()) return;
        var row = products.getCompound(item);
        row.putLong("visits", visits() + 1);
        setDirty();
    }

    void recordSale(UUID buyer, int cost, int payout, String profession, long day) {
        recordSale(item, buyer, cost, payout, profession, day);
    }

    void recordSale(String product, UUID buyer, int cost, int payout, String profession, long day) {
        // Old ledgers know the last price per item, not which trade came first. Never guess.
        if (opening == null && !hasSale()) opening = new Opening(day, profession, product, cost, payout);
        var row = products.getCompound(product);
        row.putLong("sales", row.getLong("sales") + 1);
        row.putLong("earned", row.getLong("earned") + payout);
        row.putInt("cost", cost);
        row.putInt("payout", payout);
        var buyers = row.getCompound("buyers");
        buyers.putBoolean(buyer.toString(), true);
        row.put("buyers", buyers);
        products.put(product, row);
        setDirty();
    }

    Totals totals(UUID buyer) {
        var row = products.getCompound(item);
        return new Totals(row.getLong("sales"), row.getLong("earned"), row.getInt("cost"),
                row.getInt("payout"), buyer != null && row.getCompound("buyers").getBoolean(buyer.toString()));
    }

    ShopSnapshot snapshot(ServerPlayer player) {
        var offer = ShopTrades.current(player, item);
        return new ShopSnapshot(item, counter.minimum(player, item, reserve), counter.stock(player, item), offer,
                totals(offer == null ? null : offer.buyer()));
    }

    static ShopBook load(CompoundTag data, HolderLookup.Provider registries) {
        var book = new ShopBook();
        book.products = data.getCompound("products").copy();
        var first = data.getCompound("opening");
        String product = first.getString("product");
        String profession = first.getString("profession");
        int cost = first.getInt("cost"), payout = first.getInt("payout");
        long day = first.getLong("day");
        if (Policy.registryId(product) && Policy.registryId(profession) && cost > 0 && payout > 0 && day > 0
                && book.products.getCompound(product).getLong("sales") > 0)
            book.opening = new Opening(day, profession, product, cost, payout);
        var selected = data.getString("item");
        if (Policy.registryId(selected) && data.contains("reserve", Tag.TAG_INT) && data.getInt("reserve") >= 0) {
            book.item = selected;
            book.reserve = data.getInt("reserve");
        }
        return book;
    }

    @Override public CompoundTag save(CompoundTag data, HolderLookup.Provider registries) {
        data.put("products", products.copy());
        if (opening != null) {
            var first = new CompoundTag();
            first.putLong("day", opening.day());
            first.putString("profession", opening.profession());
            first.putString("product", opening.product());
            first.putInt("cost", opening.cost());
            first.putInt("payout", opening.payout());
            data.put("opening", first);
        }
        data.putString("item", item);
        data.putInt("reserve", reserve);
        return data;
    }
}
