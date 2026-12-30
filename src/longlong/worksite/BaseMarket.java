package longlong.worksite;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/** A NeoForge automation actor trades at the counter, not as the absent owner. */
final class BaseMarket {
    private static final GameProfile COUNTER =
            new GameProfile(UUID.fromString("044cf002-08aa-44df-9ad7-c2e693cc840b"), "[ourscraft]");

    private BaseMarket() {}

    static FakePlayer station(ServerLevel level, Vec3 at) {
        FakePlayer agent = FakePlayerFactory.get(level, COUNTER);
        agent.setPos(at);
        return agent;
    }

    private record Bid(Villager villager, MerchantOffer offer, ShopTrades.Quote quote) {
        boolean betterThan(Bid best) {
            return best == null || (long) quote.cost() * best.quote.payout() < (long) best.quote.cost() * quote.payout();
        }
    }

    private static boolean available(ServerLevel level, Vec3 at, Villager v) {
        if (v.getType() != EntityType.VILLAGER || !v.isAlive() || v.isBaby() || v.isTrading() || v.isSleeping()
                || !BaseOperations.ticking(level, v.blockPosition()) || v.getEyePosition().distanceToSqr(at) > 16)
            return false;
        return level.clip(new ClipContext(at, v.getEyePosition(), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, v)).getType() == HitResult.Type.MISS;
    }

    static String work(ServerPlayer owner, ServerLevel level, BaseBook b, Container box, Container till) {
        if (b.trades >= b.limit) return "limit";
        var at = Vec3.atBottomCenterOf(b.goods).add(0, 1.3, 0);
        var buyers = level.getEntities(EntityType.VILLAGER, new AABB(b.goods).inflate(4),
                v -> available(level, at, v));
        boolean priceMismatch = false, soldOut = false;
        Bid best = null;
        for (Villager v : buyers) {
            for (var offer : v.getOffers()) {
                var quote = ShopTrades.quote(v.getUUID(), offer, b.product);
                if (quote == null || quote.cost() < 1 || quote.payout() < 1) continue;
                if (offer.isOutOfStock()) { soldOut = true; continue; }
                if (quote.cost() > (long) b.price * quote.payout()) { priceMismatch = true; continue; }
                Bid bid = new Bid(v, offer, quote);
                if (bid.betterThan(best)) best = bid;
            }
        }
        if (best == null) return priceMismatch ? "price" : soldOut ? "soldout" : "waiting";
        if (BaseStock.count(box, b.item()) - b.keep(b.item()) < best.quote.cost()) {
            return b.preferences.autoStock() && BaseWorkshop.supported(b.item())
                    ? BaseWorkshop.craft(owner, b, level, box, b.item(), false) : "supply";
        }
        return exchange(owner, level, b, box, till, best, at);
    }

    private static String exchange(ServerPlayer owner, ServerLevel level, BaseBook b,
                                   Container box, Container till, Bid bid, Vec3 at) {
        Villager v = bid.villager;
        int cost = bid.quote.cost(), payout = bid.quote.payout();
        BaseStock goods = new BaseStock(box);
        BaseStock income = new BaseStock(till);
        if (!goods.take(b.item(), cost, b.keep(b.item()))) return "supply";
        ItemStack payment = new ItemStack(b.item(), cost);
        ItemStack result = bid.offer.assemble();
        if (!BaseStock.plain(result, Items.EMERALD) || result.getCount() != payout || !income.put(result))
            return "tillfull";
        FakePlayer agent = station(level, at);
        if (!level.mayInteract(agent, b.goods) || !level.mayInteract(agent, b.till)
                || !bid.offer.take(payment, ItemStack.EMPTY) || !payment.isEmpty()) return "blocked";
        int uses = bid.offer.getUses();
        // No tick, asynchronous request, or player menu between validating the two containers
        // and consuming this exact offer. Never award a player trade for the workstation's work.
        v.setTradingPlayer(agent);
        try {
            if (!BaseStock.commit(goods, income)) return "audit";
            v.notifyTrade(bid.offer);
        } finally {
            if (v.getTradingPlayer() == agent) v.setTradingPlayer(null);
        }
        if (bid.offer.getUses() != uses + 1) return "audit";
        String job = BuiltInRegistries.VILLAGER_PROFESSION.getKey(v.getVillagerData().getProfession()).toString();
        long day = BaseOperations.day(level);
        var ledger = ShopBook.of(owner);
        boolean opening = !ledger.hasSale();
        ledger.recordSale(b.product, v.getUUID(), cost, payout, job, day);
        b.trades++;
        b.lastCost = cost;
        b.sold++;
        b.earnings += payout;
        b.record(day, "trade", b.product, cost, payout, job);
        if (opening) StarEvents.emit(owner, "shop", "opening", 1);
        StarEvents.emit(owner, "shop", "managed", 1);
        return "traded";
    }
}
