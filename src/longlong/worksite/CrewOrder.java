package longlong.worksite;

import java.util.UUID;
import longlong.worksite.CrewRound.End;
import longlong.worksite.CrewRound.Offer;
import longlong.worksite.CrewRound.Step;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

/** All references are live, server-thread-only and restricted to this round. */
final class CrewOrder {
    static final String EMERALD = "minecraft:emerald";
    final ServerPlayer owner;
    final ServerLevel level;
    final Villager buyer;
    final MerchantOffer trade;
    final Item goods;
    final CrewBook book;
    final CrewRound round;
    ShopCounter counter;
    CrewMaid helper;
    private MerchantMenu trading;
    private int openingStock, openingCash;
    private ChestMenu depositing;
    private int shelf = -1;
    private boolean depositSeen;
    private ItemEntity drop;
    private int pickupBefore = -1;
    private long pickupTick;

    CrewOrder(ServerPlayer owner, Villager buyer, Offer offer) {
        this.owner = owner;
        level = owner.serverLevel();
        this.buyer = buyer;
        trade = buyer.getOffers().get(offer.row() - 1);
        goods = trade.getCostA().getItem();
        book = CrewBook.of(owner);
        round = book.begin(offer, level.getGameTime());
    }

    static Offer quote(UUID buyer, String job, int row, MerchantOffer offer) {
        var product = BuiltInRegistries.ITEM.getKey(offer.getCostA().getItem()).toString();
        var price = ShopTrades.quote(buyer, offer, product);
        if (price == null || price.payout() != 1 || price.remaining() <= 0 || product.equals(EMERALD)) return null;
        return new Offer(buyer, job, product, row, price.cost(), offer.getUses(), price.remaining());
    }

    private static Offer offer(Villager buyer, int row) {
        var offers = buyer.getOffers();
        if (row < 1 || row > offers.size()) return null;
        var job = BuiltInRegistries.VILLAGER_PROFESSION.getKey(buyer.getVillagerData().getProfession()).toString();
        return quote(buyer.getUUID(), job, row, offers.get(row - 1));
    }

    static Offer choose(ServerPlayer owner, Villager buyer, int row) {
        if (row != 0) return offer(buyer, row);
        Offer first = null;
        for (int i = 1; i <= buyer.getOffers().size(); i++) {
            var candidate = offer(buyer, i);
            if (candidate == null) continue;
            var item = buyer.getOffers().get(i - 1).getCostA().getItem();
            if (BaseStock.count(owner.getInventory(), item) >= candidate.price()) return candidate;
            if (first == null) first = candidate;
        }
        return first;
    }

    int cash() { return BaseStock.count(owner.getInventory(), Items.EMERALD); }
    int stock() { return BaseStock.count(owner.getInventory(), goods); }
    String summary() { return round.summary(depositSeen); }
    boolean depositSeen() { return depositSeen; }

    End invalid() {
        if (round.expired(level.getGameTime())) return End.TIMEOUT;
        if (owner.serverLevel() != level || !owner.isAlive()) return End.LEFT;
        if (!Crew.enabled(owner)) return End.DISABLED;
        if (round.step == Step.INVITED || round.step == Step.RESERVED) {
            if (!buyer.isAlive() || level.getEntity(buyer.getUUID()) != buyer || owner.distanceToSqr(buyer) > 256)
                return End.LOST;
        }
        if (helper != null && !helper.onDuty()) return End.LOST;
        return null;
    }

    boolean lostDrop() {
        return round.step == Step.TOSSED && (drop.isRemoved() || !oneEmerald(drop));
    }

    boolean terms() {
        var requested = round.offer;
        int index = requested.row() - 1;
        return owner.distanceToSqr(buyer) <= 64 && owner.hasLineOfSight(buyer)
                && !buyer.isSleeping() && !buyer.isBaby() && buyer.getOffers().size() > index
                && buyer.getOffers().get(index) == trade && requested.equals(offer(buyer, index + 1));
    }

    private boolean linked(MerchantMenu menu) {
        return menu == owner.containerMenu && menu.stillValid(owner)
                && buyer.getTradingPlayer() == owner && buyer.getOffers() == menu.getOffers()
                && menu.getOffers().size() >= round.offer.row() && menu.getOffers().get(round.offer.row() - 1) == trade
                && owner.distanceToSqr(buyer) <= 64 && owner.hasLineOfSight(buyer);
    }

    void opened(AbstractContainerMenu menu) {
        if (round.step == Step.RESERVED && menu instanceof MerchantMenu merchant && linked(merchant)) {
            trading = merchant;
            openingStock = stock();
            openingCash = cash();
        }
        if (round.step == Step.IN_BAG && counter != null && menu instanceof ChestMenu chest
                && chest.getContainer() instanceof ChestBlockEntity box && counter.owns(owner, box)
                && chest.stillValid(owner) && cash() == round.purse + 1) {
            depositing = chest;
            shelf = counter.stock(owner, EMERALD);
        }
    }

    void closed(AbstractContainerMenu menu) {
        if (menu == trading) trading = null;
        if (menu == depositing) {
            depositSeen = depositing.stillValid(owner) && shelf == round.vault
                    && counter.stock(owner, EMERALD) == shelf + 1 && cash() == round.purse;
            depositing = null;
            if (depositSeen) Crew.hint(this);
        }
    }

    void sold(Villager actual, MerchantOffer offer) {
        if (round.step != Step.RESERVED || trading == null || actual != buyer || offer != trade
                || !linked(trading)) return;
        var price = ShopTrades.quote(actual.getUUID(), offer, round.offer.item());
        if (price == null || price.payout() != 1
                || !round.sale(openingStock, openingCash, price.cost(), offer.getUses())) {
            Crew.close(this, End.TERMS);
            return;
        }
        Crew.say(owner, "sold", round.id, round.paid, ShopCommands.itemName(round.offer.item()));
    }

    // TradeWithVillagerEvent precedes delivery into the pack. Wait for the real screen to close.
    void settle() {
        if (round.step != Step.SOLD || owner.containerMenu != owner.inventoryMenu) return;
        if (trade.getUses() != round.offer.uses() + 1 || !round.collected(stock(), cash())) {
            Crew.close(this, End.TALLY);
            return;
        }
        if (helper != null) {
            try {
                if (helper.count(true) != round.vault) {
                    Crew.close(this, End.LOST);
                    return;
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                CrewMaid.propagate(failure);
                Crew.close(this, End.LOST);
                return;
            }
        }
        Crew.hint(this);
    }

    boolean deposit(ChestBlockEntity box) {
        return counter != null && depositSeen && counter.owns(owner, box)
                && round.delivered(shelf, counter.stock(owner, EMERALD), cash());
    }

    private static boolean oneEmerald(ItemEntity item) {
        return BaseStock.plain(item.getItem(), Items.EMERALD) && item.getItem().getCount() == 1;
    }

    void toss(ItemEntity item) {
        if (helper == null || round.step != Step.IN_BAG || !BaseStock.plain(item.getItem(), Items.EMERALD)) return;
        if (owner.containerMenu != owner.inventoryMenu || owner.distanceToSqr(helper.maid) > 16
                || !round.tossed(cash(), item.getItem().getCount())) {
            // A coin already left the player's hand. Never ask for a second toss to repair the first one.
            Crew.close(this, End.PICKUP);
            return;
        }
        drop = item;
        Crew.hint(this);
    }

    void pickup(ItemEntity before) throws ReflectiveOperationException {
        if (round.step != Step.TOSSED) return;
        if (before != null) {
            pickupBefore = -1;
            if (before == drop && oneEmerald(drop) && drop.isAlive() && helper.maid.distanceToSqr(drop) <= 16) {
                pickupBefore = helper.count(true);
                pickupTick = level.getGameTime();
            }
            return;
        }
        // TLM's post event carries no item entity. Pair the non-simulated pre with the synchronous
        // post, the disappearance of that exact drop and the gain in that same maid's inventory.
        if (pickupTick != level.getGameTime() || pickupBefore < 0 || !drop.isRemoved()) return;
        boolean verified = round.delivered(pickupBefore, helper.count(false), cash());
        Crew.close(this, verified ? End.COMPLETE : End.PICKUP);
    }
}
