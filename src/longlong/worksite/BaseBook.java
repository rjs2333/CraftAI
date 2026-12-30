package longlong.worksite;

import java.util.ArrayDeque;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.saveddata.SavedData;

/** A single owner's standing instructions. The world, not wall time, owns the shift. */
final class BaseBook extends SavedData {
    private static final Factory<BaseBook> FACTORY = new Factory<>(BaseBook::new, BaseBook::load, DataFixTypes.LEVEL);

    record Receipt(long number, long day, String action, String item, int quantity, int earned, String witness) {}

    UUID grant;
    String dimension = "";
    BlockPos goods, till, bench, road;
    Direction along = Direction.NORTH;
    String product = "";
    int price, reserve;
    String stallItem = "";
    int stallReserve;
    boolean open;
    // The promised route is local to this visit. Only a running shop persists.
    StoryBook.Route departure;
    boolean qq;
    // A standing permission to stop the shop must survive routine ledger writes.
    UUID revision = UUID.randomUUID();
    UUID reviewRevision = UUID.randomUUID();
    JournalBusiness.Preferences preferences = JournalBusiness.Preferences.DEFAULT;
    int limit = 2;
    long shift = -1;
    int trades;
    int lastCost, autoMade;
    long sold, earnings, produced;
    int lampMask;
    int roadMade;
    long siteVersion;
    boolean inspected;
    long orderNumber;
    int requested, delivered;
    boolean cancelled;
    String focus = "balance";
    long serial;
    final ArrayDeque<Receipt> receipts = new ArrayDeque<>();
    // These four entries still matter to a pending village request after a busy day of crafting.
    final ArrayDeque<Receipt> roadReceipts = new ArrayDeque<>();

    // These are observations, never permissions or previously measured live quantities.
    String reason = "check";
    int stock = -1;
    long observed = -1;
    BaseIdeas ideas;
    long nextIdeaAt;
    BaseAnnex annex;

    static BaseBook find(ServerPlayer owner) {
        return owner.serverLevel().getServer().overworld().getDataStorage().get(FACTORY, "ourscraft_base_" + owner.getUUID());
    }

    static BaseBook of(ServerPlayer owner) {
        return owner.serverLevel().getServer().overworld().getDataStorage().computeIfAbsent(
                FACTORY, "ourscraft_base_" + owner.getUUID());
    }

    boolean pending() { return !cancelled && requested > delivered; }
    static long currentShift(ServerPlayer owner) {
        return owner.serverLevel().getServer().overworld().getGameTime() / 24_000L;
    }
    int salesThisShift(ServerPlayer owner) { return shift == currentShift(owner) ? trades : 0; }
    int lamps() { return Integer.bitCount(lampMask); }
    BlockPos tile(int index) { return road.relative(along, index); }
    Item item() { return BuiltInRegistries.ITEM.get(ResourceLocation.parse(product)); }

    // Keep the reservation, never the manual stall's permission to read a chest.
    int keep(Item item) {
        int base = item == item() ? reserve : 0;
        return stallReserve > 0 && stallItem.equals(BuiltInRegistries.ITEM.getKey(item).toString())
                ? Math.max(base, stallReserve) : base;
    }

    record ReducedFloor(String product, int before, int after, boolean pause) {}

    // Editing the same item's reserve is an explicit choice. Choosing a different
    // item must not silently let a running workshop spend the old reservation.
    ReducedFloor reducedFloor(String nextItem, int nextReserve) {
        if (stallReserve == 0) return null;
        int managed = stallItem.equals(product) ? reserve : 0;
        boolean changedItem = !stallItem.equals(nextItem);
        int after = changedItem ? managed : Math.max(managed, nextReserve);
        return after < stallReserve ? new ReducedFloor(stallItem, stallReserve, after, open && changedItem) : null;
    }

    // All durable changes invalidate journal reviews, including a sale, a new
    // shared reserve, and changes made by the original commands.
    @Override public void setDirty() {
        reviewRevision = UUID.randomUUID();
        super.setDirty();
    }

    void prefer(JournalBusiness.Preferences next) {
        if (preferences.equals(next)) return;
        boolean stop = open && next.relaxes(preferences);
        preferences = next;
        if (stop) pause();
        else setDirty();
    }

    void pause() {
        BaseIdeas.revoke(this);
        open = false;
        departure = null;
        revision = UUID.randomUUID();
        reason = "paused";
        observed = -1;
        stock = -1;
        setDirty();
    }

    void revoke() {
        pause();
        grant = null;
        annex = null;
        qq = false;
        goods = till = bench = road = null;
        dimension = product = "";
        stallItem = "";
        stallReserve = 0;
        reserve = price = lampMask = roadMade = lastCost = 0;
        roadReceipts.clear();
        inspected = false;
        requested = delivered = 0;
        cancelled = false;
        focus = "balance";
    }

    void record(long day, String action, String id, int quantity, int earned, String witness) {
        if (receipts.size() == 32) receipts.removeFirst();
        var receipt = new Receipt(++serial, day, action, id, quantity, earned, witness);
        receipts.addLast(receipt);
        if (road != null && (action.equals("lamp") || action.equals("inspect"))) roadReceipts.addLast(receipt);
        setDirty();
    }

    /** A busy shop can fill the recent ledger before the owner gets back to claim a memento. */
    Iterable<Receipt> memories() {
        if (roadReceipts.isEmpty() || receipts.isEmpty()
                || roadReceipts.getFirst().number() >= receipts.getFirst().number()) return receipts.reversed();
        var history = new java.util.ArrayList<>(receipts.reversed());
        for (var r : roadReceipts.reversed())
            if (r.number() < receipts.getFirst().number()) history.add(r);
        return history;
    }

    private static BlockPos pos(CompoundTag n, String key) {
        return n.contains(key, Tag.TAG_LONG) ? BlockPos.of(n.getLong(key)) : null;
    }

    private static void readJournal(ListTag journal, ArrayDeque<Receipt> target, int limit) {
        for (int i = Math.max(0, journal.size() - limit); i < journal.size(); i++) {
            CompoundTag r = journal.getCompound(i);
            target.add(new Receipt(r.getLong("id"), r.getLong("day"), r.getString("action"),
                    r.getString("item"), r.getInt("quantity"), r.getInt("earned"), r.getString("witness")));
        }
    }

    static BaseBook load(CompoundTag n, HolderLookup.Provider provider) {
        BaseBook b = new BaseBook();
        var saved = JournalBusiness.Preferences.read(n);
        b.preferences = saved == null ? JournalBusiness.Preferences.RESTRICTED : saved;
        b.serial = n.getLong("serial");
        b.sold = n.getLong("sold");
        b.earnings = n.getLong("earnings");
        b.produced = n.getLong("produced");
        b.orderNumber = n.getLong("orderNumber");
        b.shift = n.getLong("shift");
        b.trades = n.getInt("trades");
        b.lastCost = n.getInt("lastCost");
        b.autoMade = n.getInt("autoMade");
        readJournal(n.getList("journal", Tag.TAG_COMPOUND), b.receipts, 32);
        // Shift terms survive a change of counter, even when saved between revoke and registration.
        int savedLimit = n.getInt("limit");
        if (savedLimit >= 1 && savedLimit <= 16) b.limit = savedLimit;
        else if (n.hasUUID("grant")) {
            b.revoke();
            return b;
        }
        if (n.getInt("version") != 1 || !n.hasUUID("grant")) return b;
        b.goods = pos(n, "goods");
        b.till = pos(n, "till");
        b.bench = pos(n, "bench");
        b.road = pos(n, "road");
        b.roadMade = n.getInt("roadMade");
        b.siteVersion = n.getLong("siteVersion");
        readJournal(n.getList("roadReceipts", Tag.TAG_COMPOUND), b.roadReceipts, 4);
        if (n.contains("annex")) {
            b.annex = BaseAnnex.load(n.getCompound("annex"));
            if (b.annex == null) {
                b.revoke();
                return b;
            }
        }
        b.along = Direction.byName(n.getString("along"));
        b.price = n.getInt("price");
        b.reserve = n.getInt("reserve");
        b.stallReserve = n.getInt("stallReserve");
        b.stallItem = n.getString("stallItem");
        b.product = n.getString("product");
        b.dimension = n.getString("dimension");
        b.lampMask = n.getInt("lampMask");
        b.inspected = n.getBoolean("inspected");
        b.requested = n.getInt("requested");
        b.delivered = n.getInt("delivered");
        b.cancelled = n.getBoolean("cancelled");
        if (n.getString("focus").equals("road") || n.getString("focus").equals("sales")) {
            b.focus = n.getString("focus");
        }
        if (b.goods == null || b.goods.equals(b.till) || b.along == null || !b.along.getAxis().isHorizontal()
                || b.price < 1 || b.price > 64 || b.reserve < 0
                || b.stallReserve < 0 || b.stallReserve > 36_000_000
                || b.stallReserve > 0 && !Policy.registryId(b.stallItem)
                || b.trades < 0 || b.trades > 16 || b.lastCost < 0 || b.lastCost > 64 || b.autoMade < 0
                || b.lampMask < 0 || b.lampMask > 7 || b.delivered < 0 || b.roadMade < 0 || b.siteVersion < 0
                || b.requested < 0 || b.requested > 256 || !Policy.registryId(b.product)
                || ResourceLocation.tryParse(b.dimension) == null) {
            b.revoke();
            return b;
        }
        b.grant = n.getUUID("grant");
        b.qq = n.getBoolean("qq");
        b.open = saved != null && n.getBoolean("open") && b.till != null;
        return b;
    }

    private static ListTag journal(ArrayDeque<Receipt> receipts) {
        ListTag rows = new ListTag();
        for (Receipt receipt : receipts) {
            CompoundTag r = new CompoundTag();
            r.putLong("id", receipt.number());
            r.putLong("day", receipt.day());
            r.putString("action", receipt.action());
            r.putString("item", receipt.item());
            r.putInt("quantity", receipt.quantity());
            r.putInt("earned", receipt.earned());
            r.putString("witness", receipt.witness());
            rows.add(r);
        }
        return rows;
    }

    @Override public CompoundTag save(CompoundTag n, HolderLookup.Provider provider) {
        n.putInt("version", 1);
        n.putLong("serial", serial);
        n.putLong("sold", sold);
        n.putLong("earnings", earnings);
        n.putLong("produced", produced);
        n.putLong("orderNumber", orderNumber);
        n.putLong("shift", shift);
        n.putInt("limit", limit);
        n.putInt("trades", trades);
        n.putInt("lastCost", lastCost);
        n.putInt("autoMade", autoMade);
        n.put("journal", journal(receipts));
        preferences.write(n);
        if (grant == null) return n;
        n.putUUID("grant", grant);
        n.putBoolean("qq", qq);
        n.putString("dimension", dimension);
        n.putLong("goods", goods.asLong());
        if (till != null) n.putLong("till", till.asLong());
        if (bench != null) n.putLong("bench", bench.asLong());
        n.putLong("siteVersion", siteVersion);
        if (road != null) {
            n.putLong("road", road.asLong());
            n.putInt("roadMade", roadMade);
            n.put("roadReceipts", journal(roadReceipts));
        }
        if (annex != null) n.put("annex", annex.save());
        n.putString("along", along.getName());
        n.putString("product", product);
        n.putInt("price", price);
        n.putInt("reserve", reserve);
        if (stallReserve > 0) {
            n.putString("stallItem", stallItem);
            n.putInt("stallReserve", stallReserve);
        }
        // An untriggered departure belongs to this visit only, unlike an operating shop.
        n.putBoolean("open", open && departure == null);
        n.putInt("lampMask", lampMask);
        n.putBoolean("inspected", inspected);
        n.putInt("requested", requested);
        n.putInt("delivered", delivered);
        n.putBoolean("cancelled", cancelled);
        n.putString("focus", focus);
        return n;
    }
}
