package ourscraft.trial;

import java.util.List;
import java.util.UUID;
import longlong.worksite.CampPage;
import longlong.worksite.JournalAccess;
import longlong.worksite.JournalAction;
import longlong.worksite.JournalAction.Review;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import static ourscraft.trial.Trial.*;

/** One survival save, one native buyer, two shifts. Never edit the offer or the shop's saved data. */
final class ShiftStage implements Stage {
    private enum SharedCheck { SWITCH, RESTORE, DONE }
    private SharedCheck shared = SharedCheck.SWITCH;
    private Review lastTickOpening;
    private int phase, next, oldEntityId;
    private UUID buyer;
    private boolean reload;
    private long boundary;

    boolean reload() {
        boolean requested = reload;
        reload = false;
        return requested;
    }

    private void step(int tick, int delay) {
        phase++;
        next = tick + delay;
    }

    private static CampPage page(ServerPlayer p) {
        return CampPage.current(p.serverLevel().getServer(), p.getUUID());
    }

    private static MerchantOffer bid(Villager v) {
        return v.getOffers().stream().filter(o -> o.getCostA().is(Items.PAPER) && o.getCostB().isEmpty()
                && o.getResult().is(Items.EMERALD)).findFirst().orElse(null);
    }

    private void customer(ServerLevel level, BlockPos goods) {
        for (int i = 0; i < 16; i++) {
            var v = EntityType.VILLAGER.create(level);
            v.moveTo(goods.getX() + 1.8, goods.getY(), goods.getZ() + .5, 0, 0);
            v.setVillagerData(v.getVillagerData().setProfession(VillagerProfession.CARTOGRAPHER));
            var offer = bid(v);
            if (offer == null) continue;
            check(offer.getUses() == 0 && offer.getMaxUses() >= 3, "fresh repeatable paper bid");
            v.setNoAi(true);
            v.setPersistenceRequired();
            check(level.addFreshEntity(v), "spawn cartographer");
            buyer = v.getUUID();
            log("Native cartographer: " + offer.getCostA().getCount() + " paper for "
                    + offer.getResult().getCount() + " emerald; max uses=" + offer.getMaxUses());
            return;
        }
        throw new AssertionError("no native paper offer");
    }

    private static int count(Container box, Item item) {
        int total = 0;
        for (int i = 0; i < box.getContainerSize(); i++) {
            var stack = box.getItem(i);
            if (stack.is(item) && stack.getComponentsPatch().isEmpty()) total += stack.getCount();
        }
        return total;
    }

    private static void takeHome(ServerPlayer p, Container stock, int slot, int quantity) {
        var paper = stock.removeItem(slot, quantity);
        check(paper.is(Items.PAPER) && paper.getCount() == quantity && p.addItem(paper), "owner takes paper");
    }

    private static void audit(CampPage facts, Container stock, Container cash, Villager v, int sales, int paper) {
        var offer = bid(v);
        check(offer != null && offer.getCostA().getCount() == 24 && offer.getResult().getCount() == 1
                && !offer.isOutOfStock(), "same live 24:1 quote still usable");
        int left = count(stock, Items.PAPER), paid = count(cash, Items.EMERALD);
        log("shift audit: paper=" + left + " emeralds=" + paid + " native uses=" + offer.getUses()
                + " ledger=" + facts.sales() + "/" + facts.earned() + " shift=" + facts.shiftSales()
                + "/" + facts.limit() + " keep=" + facts.keep() + " working=" + facts.working());
        check(left == paper && paid == sales && offer.getUses() == sales
                && facts.sales() == sales && facts.earned() == sales, "expected " + paper + " paper and " + sales + " sales");
    }

    private static Review preview(ServerPlayer p, String route, BlockPos goods) {
        var level = p.serverLevel();
        JournalAction.Target target = null;
        if (goods != null) {
            aim(p, goods);
            var pick = p.pick(p.blockInteractionRange(), 1, false);
            if (!(pick instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                    || !goods.equals(hit.getBlockPos())) throw new AssertionError("expected the shared chest under cursor");
            target = new JournalAction.Target(goods, hit.getDirection(), p.getDirection(), null);
        }
        var answer = JournalAction.begin(level.getServer(), p.getUUID(), level.dimension(),
                new JournalAction.Request(route, target, -1, null));
        if (answer instanceof Review review && !review.details().isEmpty()) return review;
        throw new AssertionError("expected a review of " + route + ", got " + answer);
    }

    private static JournalAction.Result confirm(ServerPlayer p, Review review) {
        var level = p.serverLevel();
        return JournalAction.confirm(level.getServer(), p.getUUID(), level.dimension(), review.ticket());
    }

    private static void approve(ServerPlayer p, Review review) {
        var result = confirm(p, review);
        check(result.ok(), "approval failed: " + review.details() + " -> " + result.lines());
    }

    private static void expired(ServerPlayer p, Review review) {
        var result = confirm(p, review);
        check(!result.ok() && result.lines().contains(Component.translatable("craftai.journal.action.expired")),
                "expected an expired review, got " + result.lines());
    }

    private static void floorTerms(Review review, String expected) {
        var changes = review.details().stream().filter(line -> line.getContents() instanceof TranslatableContents text
                && text.getKey().startsWith("craftai.journal.action.shared_")).toList();
        check(changes.equals(List.of(Component.translatable("craftai.journal.action." + expected,
                Items.PAPER.getDescription(), 10, 3))), "expected " + expected + "(paper,10,3), got " + changes);
    }

    private static void sharedState(ServerPlayer p, BlockPos goods, Item item, int reserve, boolean working) {
        var level = p.serverLevel();
        var access = JournalAccess.read(level.getServer(), p.getUUID(), level.dimension());
        var manual = new JournalAccess.Stall(item.getDescription(), reserve, JournalAccess.Counter.READY);
        check(access != null && manual.equals(access.stall()) && access.station() != null,
                "expected a live manual stall " + manual + " and a managed station");
        var shop = access.station().shop();
        var paper = shop.product();
        check(shop.goods().equals(goods) && shop.open() == working && paper.name().equals(Items.PAPER.getDescription())
                && paper.price() == 24 && paper.reserve() == 3 && paper.keep() == (item == Items.PAPER ? reserve : 3)
                && access.sales() == 0 && access.limit() == 1, "unexpected managed paper shop: " + shop);
    }

    private static void changeStall(ServerPlayer p, BlockPos goods) {
        sharedState(p, goods, Items.PAPER, 10, true);
        // Restore the floor in the same tick, before the cartographer can take the first sale.
        var lower = preview(p, "shop hand 3", goods);
        floorTerms(lower, "shared_active");
        sharedState(p, goods, Items.PAPER, 10, true);
        approve(p, lower);
        sharedState(p, goods, Items.PAPER, 3, true);
        approve(p, preview(p, "shop open minecraft:paper 10", goods));
        sharedState(p, goods, Items.PAPER, 10, true);
        log("PASS shared_active(paper,10,3): same-item reserve 10 -> 3 -> 10 kept the shop working");

        // A reserve of seven sticks makes a mix-up with either paper floor visible.
        String sticks = "shop open minecraft:stick 7";
        var cancelled = preview(p, sticks, goods);
        floorTerms(cancelled, "shared_pause");
        sharedState(p, goods, Items.PAPER, 10, true);
        JournalAction.cancel(p.serverLevel().getServer(), cancelled.ticket());
        sharedState(p, goods, Items.PAPER, 10, true);
        expired(p, cancelled);
        sharedState(p, goods, Items.PAPER, 10, true);
        var change = preview(p, sticks, goods);
        floorTerms(change, "shared_pause");
        approve(p, change);
        sharedState(p, goods, Items.STICK, 7, false);
        log("PASS shared_pause(paper,10,3): cancel kept paper at 10 and the shop open; confirmed stick stall live at 7");
    }

    @Override public boolean tick(ServerPlayer p, BlockPos start, Villager unused, int tick) throws Exception {
        if (tick < next) return false;
        check(tick - next < 200, "shift phase " + phase + " timed out");
        var level = p.serverLevel();
        var goods = start.north(2);
        var till = start.west(2);
        var bench = start.east(2);
        var annex = start.south(2).below();
        if (phase == 0) {
            check(!p.isCreative() && !p.hasPermissions(2) && unused == null
                    && level == level.getServer().overworld(), "fresh no-cheats survival platform");
            check(level.getEntitiesOfClass(Villager.class, new AABB(goods).inflate(4)).isEmpty(), "empty counter");
            workshop(level, start.north(5), Direction.SOUTH);
            level.setBlockAndUpdate(goods, Blocks.CHEST.defaultBlockState());
            level.setBlockAndUpdate(till, Blocks.BARREL.defaultBlockState());
            level.setBlockAndUpdate(bench, Blocks.CRAFTING_TABLE.defaultBlockState());
            customer(level, goods);
            var stock = (Container) level.getBlockEntity(goods);
            stock.setItem(0, new ItemStack(Items.PAPER, 27));
            stock.setChanged();
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.PAPER));
            aim(p, goods);
            command(p, "shop hand 10");
            command(p, "base goods 24 3");
            aim(p, till);
            command(p, "base till");
            command(p, "base open 1");
            boundary = (level.getGameTime() / 24_000L + 1) * 24_000L;
            step(tick, 90);
            return false;
        }

        // Resolve everything again after Trial disconnects and reopens the same save.
        var v = (Villager) level.getEntity(buyer);
        if (phase == 7 && (v == null || !level.isPositionEntityTicking(goods)
                || !level.isPositionEntityTicking(till) || !level.isPositionEntityTicking(bench))) return false;
        check(v != null && v.isAlive(), "original cartographer present");
        var stock = (Container) level.getBlockEntity(goods);
        var cash = (Container) level.getBlockEntity(till);
        var facts = page(p);
        // Pause for 90 ticks, then run 90 more with the original paper terms before phase 1.
        if (phase == 1 && shared != SharedCheck.DONE) {
            audit(facts, stock, cash, v, 0, 27);
            if (shared == SharedCheck.SWITCH) {
                changeStall(p, goods);
                shared = SharedCheck.RESTORE;
            } else {
                sharedState(p, goods, Items.STICK, 7, false);
                check(!facts.working() && facts.keep() == 3 && facts.shiftSales() == 0 && !v.isTrading()
                        && !v.isSleeping() && new AABB(goods).inflate(4).contains(v.position()),
                        "affordable paper must stay untouched until explicitly reopened");
                log("PASS 90 paused ticks: 27 paper, keep 3, live 24:1 offer unused, empty till and ledger");
                approve(p, preview(p, "shop open minecraft:paper 10", goods));
                sharedState(p, goods, Items.PAPER, 10, false);
                approve(p, preview(p, "base open 1", null));
                sharedState(p, goods, Items.PAPER, 10, true);
                shared = SharedCheck.DONE;
            }
            next = tick + 90;
            return false;
        }
        switch (phase) {
            case 1 -> {
                audit(facts, stock, cash, v, 0, 27);
                check(facts.working() && facts.stock() == 27 && facts.keep() == 10, "higher shared reserve");
                command(p, "shop close");
                check(!page(p).working(), "manual close stops managed work");
                // Make a sale possible even at keep=10. It must not happen while closed.
                stock.setItem(1, new ItemStack(Items.PAPER, 7));
                stock.setChanged();
                step(tick, 90);
            }
            case 2 -> {
                audit(facts, stock, cash, v, 0, 34);
                check(!facts.working() && facts.keep() == 10, "still closed with a full order available");
                takeHome(p, stock, 1, 7);
                command(p, "base open");
                check(suggestion("/craftai shop open ").isEmpty(), "no stale draft before status");
                command(p, "shop status");
                step(tick, 5);
            }
            case 3 -> {
                var draft = suggestion("/craftai shop open ");
                if (draft.isEmpty()) return false;
                check(draft.equals("craftai shop open minecraft:paper 10"), "wrong reopening draft: " + draft);
                aim(p, goods);
                var source = p.createCommandSourceStack();
                check(source.getServer().getCommands().getDispatcher().execute(draft, source) > 0, "confirm actual draft");
                log("Confirmed shop status suggestion: " + draft);
                step(tick, 90);
            }
            case 4 -> {
                audit(facts, stock, cash, v, 0, 27);
                check(facts.working() && facts.keep() == 10 && facts.limit() == 1, "reopening retained both limits");
                log("PASS shop close stops an affordable sale; the confirmed draft still protects 10 of 27 paper");
                aim(p, goods);
                command(p, "shop hand 3");
                check(page(p).keep() == 3, "only the owner's new selection lowers the floor");
                check(page(p).working(), "explicit shop hand 3 must not pause the managed paper shop");
                step(tick, 90);
            }
            case 5 -> {
                audit(facts, stock, cash, v, 1, 3);
                check(facts.shiftSales() == 1 && facts.limit() == 1, "first shift full");
                stock.getItem(0).grow(48); // Two more sales would fit; don't confuse exhaustion with the cap.
                stock.setChanged();
                step(tick, 90);
            }
            case 6 -> {
                audit(facts, stock, cash, v, 1, 51);
                check(facts.working() && facts.reason().equals("limit"), "first cap blocks repeat business");
                command(p, "base revoke");
                check(!page(p).configured() && !page(p).working(), "no standing grant at quit");
                oldEntityId = v.getId();
                log("PASS owner changed keep to 3; one sale. Reopening save after revoke, before repricing");
                reload = true;
                step(tick, 30);
            }
            case 7 -> {
                check(v.getId() != oldEntityId && !facts.configured() && !facts.working(), "new entity, same UUID, no grant");
                audit(facts, stock, cash, v, 1, 51);
                aim(p, goods);
                command(p, "base goods 25 3");
                aim(p, till);
                command(p, "base till");
                aim(p, bench);
                command(p, "base bench");
                command(p, "base open");
                var reopened = page(p);
                check(reopened.price() == 25 && reopened.keep() == 3 && reopened.limit() == 1
                        && reopened.shiftSales() == 1, "bare open after revoke/reload must retain 1/1");
                step(tick, 90);
            }
            case 8 -> {
                audit(facts, stock, cash, v, 1, 51);
                check(facts.working() && facts.reason().equals("limit"), "reloaded counter is capped, not unavailable");
                command(p, "base stop");
                long now = level.getGameTime(), day = level.getDayTime();
                check(!page(p).working() && now < boundary - 80, "stop inside original shift");
                level.getServer().getWorldData().overworldData().setGameTime(boundary - 80);
                check(level.getGameTime() == boundary - 80 && level.getDayTime() == day, "only gameTime moved");
                log("PASS revoke/reload/reprice retained 1/1. Isolated QA save only: gameTime " + now + " -> "
                        + level.getGameTime() + "; dayTime unchanged=" + day + "; no BaseBook edits. Running final 80 ticks normally");
                step(tick, 79);
            }
            case 9 -> {
                check(level.getGameTime() == boundary - 1 && !facts.working() && facts.shiftSales() == 1,
                        "paused last tick must still report one sale");
                lastTickOpening = preview(p, "base open", null);
                check(lastTickOpening.details().contains(Component.translatable("craftai.journal.action.business",
                        Items.PAPER.getDescription(), 25, 3, 1)) && !page(p).working(),
                        "bare opening preview must retain the repriced one-sale terms without opening");
                log("Paused gameTime=" + level.getGameTime() + " CampPage.shiftSales=" + facts.shiftSales());
                step(tick, 1);
            }
            case 10 -> {
                check(level.getGameTime() == boundary && !facts.working() && facts.shiftSales() == 0
                        && facts.limit() == 1, "paused first tick must show 0/1 before any reopening");
                audit(facts, stock, cash, v, 1, 51);
                expired(p, lastTickOpening);
                var stopped = page(p);
                check(!stopped.working() && stopped.shiftSales() == 0 && stopped.limit() == 1,
                        "one-tick-old opening from the previous shift must leave the new shift closed");
                audit(stopped, stock, cash, v, 1, 51);
                log("PASS bare base open from gameTime " + (boundary - 1) + " expired at " + boundary + "; still closed");
                log("PASS paused gameTime=" + level.getGameTime() + " CampPage.shiftSales=0 before reopening");
                command(p, "base open");
                step(tick, 125);
            }
            case 11 -> {
                audit(facts, stock, cash, v, 2, 27);
                check(facts.shiftSales() == 1 && facts.limit() == 1 && facts.reason().equals("limit"),
                        "second shift permits one more sale, not two");
                log("PASS second shift 1/1 despite stock for another trade; customer leaves, owner takes 24 paper");
                v.teleportTo(start.getX() + 8.5, goods.getY(), goods.getZ() + .5);
                aim(p, annex);
                command(p, "base annex");
                check(!page(p).working() && page(p).annex().equals("auto"), "marking an empty plot pauses work");
                takeHome(p, stock, 0, 24);
                stock.setItem(1, new ItemStack(Items.SUGAR_CANE, 48));
                stock.setChanged();
                step(tick, 50); // Keep the bench paused until the buyer is verifiably out of range.
            }
            case 12 -> {
                audit(facts, stock, cash, v, 2, 3);
                check(level.getEntitiesOfClass(Villager.class, new AABB(goods).inflate(4)).isEmpty(), "customer left");
                check(!facts.working() && facts.crafted() == 0 && facts.bench() && facts.keep() == 3
                        && count(stock, Items.SUGAR_CANE) == 48 && count(stock, Items.OAK_PLANKS) == 0,
                        "only reserved paper, untouched cane, no wood, live bench");
                command(p, "base open 2");
                check(page(p).shiftSales() == 1 && page(p).limit() == 2, "raise limit, do not reset sales");
                step(tick, 420); // Eight paper batches plus two more decision opportunities.
            }
            case 13 -> {
                audit(facts, stock, cash, v, 2, 27);
                check(level.getEntitiesOfClass(Villager.class, new AABB(goods).inflate(4)).isEmpty(), "no buyer in range");
                check(facts.working() && facts.shiftSales() == 1 && facts.limit() == 2 && facts.keep() == 3
                        && facts.requested() == 0 && facts.crafted() == 24 && facts.stock() == 27
                        && count(stock, Items.SUGAR_CANE) == 24, "one autonomous 24-paper buffer, not price 25 or two orders");
                check(facts.built() == 0 && facts.annex().equals("auto") && facts.reason().equals("wood"),
                        "missing planks stop only construction");
                log("PASS shift 1/2, no buyer, no order, annex blocked by wood: cane 48->24, paper 3->27, built=0, native uses=2");
                freshChat();
                aim(p, goods);
                step(tick, 8);
            }
            case 14 -> {
                command(p, "base status");
                step(tick, 20);
            }
            case 15 -> {
                photo("shift-buffer");
                step(tick, 12);
            }
            case 16 -> {
                command(p, "base ledger");
                command(p, "base stop");
                audit(page(p), stock, cash, v, 2, 27);
                return true;
            }
        }
        return false;
    }
}
