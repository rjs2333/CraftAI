package longlong.worksite;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.inventory.MerchantContainer;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.TradeWithVillagerEvent;

/** Observe vanilla trading on the server thread. The menu owns payment and delivery. */
@EventBusSubscriber(modid = WorkshopConfig.MOD_ID)
public final class ShopTrades {
    record Quote(UUID buyer, int cost, int payout, int remaining) {}

    private static final Map<MerchantMenu, Session> sessions = new WeakHashMap<>();

    private ShopTrades() {}

    // Bind before ShopCommands reads its opening snapshot. MerchantMenu exposes the
    // trader's actual offers list, not the trader itself. Never pick the nearest NPC.
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void opened(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !(event.getContainer() instanceof MerchantMenu menu) || menu != player.containerMenu
                || ShopBook.active(player) == null || !menu.stillValid(player)) return;
        var bounds = player.getBoundingBox().inflate(player.entityInteractionRange() + 1.0);
        var buyers = player.serverLevel().getEntities(EntityType.VILLAGER, bounds,
                villager -> trading(player, menu, villager));
        if (buyers.size() != 1) return;
        var session = new Session(buyers.getFirst().getUUID(), menu.getOffers());
        sessions.put(menu, session);
        ShopVisits.trading(player, buyers.getFirst());
    }

    @SubscribeEvent
    public static void closed(PlayerContainerEvent.Close event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getContainer() instanceof MerchantMenu menu) {
            sessions.remove(menu);
            ShopTradeWindow.closed(player, menu.containerId);
        }
    }

    private static boolean trading(ServerPlayer player, MerchantMenu menu, Villager villager) {
        return villager.getType() == EntityType.VILLAGER && villager.isAlive() && !villager.isBaby()
                && villager.getTradingPlayer() == player && villager.getOffers() == menu.getOffers();
    }

    static Quote current(ServerPlayer player, String itemId) {
        if (!(player.containerMenu instanceof MerchantMenu menu)) return null;
        var book = ShopBook.active(player);
        if (book == null || !book.itemId().equals(itemId)) return null;
        var session = live(player, menu);
        return session == null ? null : session.current(menu, itemId);
    }

    static Session live(ServerPlayer player, MerchantMenu menu) {
        var session = sessions.get(menu);
        if (session == null || !menu.stillValid(player)
                || !(player.serverLevel().getEntity(session.buyer) instanceof Villager villager)
                || !trading(player, menu, villager)) return null;
        return session;
    }

    @SubscribeEvent
    public static void sold(TradeWithVillagerEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !(player.containerMenu instanceof MerchantMenu menu)
                || !(event.getAbstractVillager() instanceof Villager villager)) return;
        var book = ShopBook.active(player);
        if (book == null) return;
        var session = sessions.get(menu);
        if (session == null || !menu.stillValid(player)
                || player.serverLevel().getEntity(session.buyer) != villager
                || !trading(player, menu, villager)) return;
        var offer = event.getMerchantOffer();
        if (!menu.getOffers().contains(offer)) return;
        var job = BuiltInRegistries.VILLAGER_PROFESSION.getKey(villager.getVillagerData().getProfession());
        var before = book.totals(session.buyer);
        boolean opening = !book.hasSale();
        var sale = session.record(book, offer, job == null ? "minecraft:none" : job.toString(),
                Math.max(1, player.serverLevel().getDayTime() / 24000 + 1));
        if (sale != null) {
            player.sendSystemMessage(WorkshopCommands.message("shop.sold", sale.cost(),
                    ShopCommands.itemName(book.itemId()), sale.payout()));
            boolean served = ShopVisits.sold(player, villager);
            if (opening) StarEvents.emit(player, "shop", "opening", 1);
            StarEvents.emit(player, "shop", StarTown.saleTarget(before, served), 1);
        }
    }

    private static String plainId(ItemStack stack) {
        return stack.isEmpty() || !stack.getComponentsPatch().isEmpty() ? null
                : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    static Quote quote(UUID buyer, MerchantOffer offer, String itemId) {
        if (offer.getItemCostB().isPresent() || !offer.getItemCostA().components().alwaysMatches()) return null;
        var cost = offer.getCostA();
        var result = offer.getResult();
        if (!itemId.equals(plainId(cost)) || !result.is(Items.EMERALD)
                || !result.getComponentsPatch().isEmpty()) return null;
        return new Quote(buyer, cost.getCount(), result.getCount(),
                Math.max(0, offer.getMaxUses() - offer.getUses()));
    }

    // Preflight only: discounts are applied by Villager.startTrading, never advertised here.
    static Quote demand(UUID buyer, Iterable<MerchantOffer> offers, String itemId) {
        Quote best = null;
        for (var offer : offers) {
            var price = quote(buyer, offer, itemId);
            if (price == null) continue;
            if (best == null || price.remaining() > 0 && (best.remaining() == 0 || price.cost() < best.cost()))
                best = price;
        }
        return best;
    }

    static final class Session {
        private final UUID buyer;
        private final Map<MerchantOffer, Integer> uses = new IdentityHashMap<>();

        Session(UUID buyer, Iterable<MerchantOffer> offers) {
            this.buyer = buyer;
            for (var offer : offers) uses.put(offer, offer.getUses());
        }

        Quote quote(MerchantOffer offer, String itemId) {
            return ShopTrades.quote(buyer, offer, itemId);
        }

        Quote current(MerchantMenu menu, String itemId) {
            var active = ((MerchantContainer) menu.getSlot(0).container).getActiveOffer();
            Quote first = null;
            for (var offer : menu.getOffers()) {
                var price = quote(offer, itemId);
                if (price == null) continue;
                if (offer == active && price.remaining() > 0) return price;
                if (first == null || first.remaining() == 0 && price.remaining() > 0) first = price;
            }
            return first;
        }

        // Native notifyTrade increments the live offer before firing the event.
        // The last use is a sale too, even when the payment stack is now empty.
        Quote record(ShopBook book, MerchantOffer offer, String profession, long day) {
            var previous = uses.get(offer);
            int now = offer.getUses();
            if (previous == null || now <= previous || now > offer.getMaxUses()) return null;
            uses.put(offer, now);
            var sale = quote(offer, book.itemId());
            if (sale != null) book.recordSale(buyer, sale.cost(), sale.payout(), profession, day);
            return sale;
        }
    }
}
