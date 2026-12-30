package ourscraft.trial;

import java.util.Arrays;
import longlong.worksite.CampPage;
import longlong.worksite.LanternWalk.Step;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import static ourscraft.trial.DeskDriver.Action.*;
import static ourscraft.trial.Trial.*;

/** Nobody buys paper. Change the promise, not the buyer, the road or its one inspection. */
final class RerouteStage implements Stage {
    private int phase, next;
    private final DeskDriver desk = new DeskDriver();

    @Override public boolean tick(ServerPlayer p, BlockPos start, Villager customer, int tick) throws Exception {
        check(tick < 1200, "reroute timeout at " + phase);
        if (tick < next) return false;
        var level = p.serverLevel();
        var goods = start.north(2);
        var stock = (ChestBlockEntity) level.getBlockEntity(goods);
        var till = start.west(2);
        var bench = start.east(2).north(2);
        var road = start.south(2).below();
        var away = start.west(10).south(7);
        var facts = CampPage.current(p.getServer(), p.getUUID());
        switch (phase) {
            case 0 -> {
                check(!facts.configured() && stock.countItem(Items.IRON_INGOT) == 2, "original counter after one sale");
                level.setDayTime(14500);
                shopfront(level, start);
                level.setBlockAndUpdate(till, Blocks.BARREL.defaultBlockState());
                level.setBlockAndUpdate(bench, Blocks.CRAFTING_TABLE.defaultBlockState());
                int slot = p.getInventory().getFreeSlot();
                check(slot >= 0 && slot < 9, "empty sample slot");
                p.getInventory().selected = slot;
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.PAPER));
                stock.setItem(1, new ItemStack(Items.PAPER, 27));
                stock.setItem(2, new ItemStack(Items.COAL));
                stock.setItem(3, new ItemStack(Items.STICK));
                stock.setChanged();
                aim(p, goods);
                advance(tick, 12);
            }
            case 1 -> {
                if (!desk.follow(facts, tick, Step.GOODS, PAPER)) return false;
                aim(p, till);
                advance(tick, 6);
            }
            case 2 -> {
                if (!desk.follow(facts, tick, Step.TILL, TILL)) return false;
                aim(p, bench);
                advance(tick, 6);
            }
            case 3 -> {
                if (!desk.follow(facts, tick, Step.ROAD, BENCH)) return false;
                aim(p, road);
                advance(tick, 6);
            }
            case 4 -> {
                if (!desk.follow(facts, tick, Step.ROAD, ROAD)) return false;
                advance(tick, 24);
            }
            case 5 -> {
                lane(level, road, false);
                noSale(p, customer, facts, stock, till);
                check(facts.product() == Items.PAPER && facts.keep() == 3 && facts.price() == 24 && facts.bench(),
                        "paper sample, 24 for sale and three reserved");
                if (!desk.follow(facts, tick, Step.INVITE, PROMISE)) return false;
                face(p, customer);
                advance(tick, 6);
            }
            case 6 -> {
                if (!desk.follow(facts, tick, Step.READY, OFFER)) return false;
                face(p, customer);
                advance(tick, 6);
            }
            case 7 -> {
                if (!desk.follow(facts, tick, Step.OFFER, ACCEPT)) return false;
                check(facts.walk().accepted(), "accepted the original toolsmith's offer");
                advance(tick, 6);
            }
            case 8 -> {
                if (!desk.follow(facts, tick, Step.READY, TRADE)) return false;
                advance(tick, 55);
            }
            case 9 -> {
                check(facts.walk().step() == Step.WALK && facts.working() && facts.walk().accepted()
                        && facts.receipts().isEmpty() && facts.lit() == 0
                        && stock.countItem(Items.COAL) == 1 && stock.countItem(Items.STICK) == 1,
                        "reservation at home did not spend anything");
                stand(p, away);
                check(!goods.closerToCenterThan(p.position(), 12) && goods.closerToCenterThan(p.position(), 16),
                        "nearby departure outside twelve blocks");
                aim(p, start.above());
                advance(tick, 215); // Craft, place three times, then give the market another turn.
            }
            case 10 -> {
                if (!desk.follow(facts, tick, Step.ALTERNATE, STATUS)) return false;
                desk.requireLine("base.road", "3");
                desk.requireLine("base.totals", "0", "0", "4");
                lane(level, road, true);
                noSale(p, customer, facts, stock, till);
                check(facts.reason().equals("waiting") && facts.stock() == 27 && facts.crafted() == 4
                        && facts.receipts().size() == 4 && stock.countItem(Items.COAL) == 0
                        && stock.countItem(Items.STICK) == 0 && stock.countItem(Items.TORCH) == 1,
                        "one real batch of four torches, no paper buyer");
                receipt(facts.receipts().getFirst(), 1, "torches", 4);
                for (int i = 1; i <= 3; i++) receipt(facts.receipts().get(i), i + 1, "lamp", 1);
                stand(p, start.east(2).south(5));
                check(attempt(p, "base inspect") == 0, "a visit before the letter cannot use the only inspection");
                stand(p, away);
                aim(p, start.above());
                log("PASS reroute: personal iron sale only; base sales=0, earnings=0, paper=27, B1 made 4 torches, B2-B4 lit");
                advance(tick, 12);
            }
            case 11 -> atLane(facts, tick, Step.ALTERNATE, SWITCH_STOCK, "reroute-choice");
            case 12 -> atLane(facts, tick, Step.STOCK, ORDER, null);
            case 13 -> {
                check(facts.walk().step() == Step.MAKING && facts.requested() == 4 && facts.made() == 0
                        && facts.receipts().size() == 4, "fresh order without credit for old lamps or existing paper");
                check(attempt(p, "story check") == 0, "the three earlier lamps are not a new delivery");
                advance(tick, 2);
            }
            case 14 -> {
                if (!desk.follow(facts, tick, Step.REPAIR, RETRY)) return false;
                cane(stock);
                advance(tick, 55);
            }
            case 15 -> {
                if (!desk.follow(facts, tick, Step.MAKING, STATUS)) return false;
                desk.requireLine("base.order", null, null, "3", "4");
                batch(facts, stock, 3, 5);
                advance(tick, 10);
            }
            case 16 -> atLane(facts, tick, Step.MAKING, PAGE, "reroute-partial");
            case 17 -> {
                check(attempt(p, "story check") == 0, "3/4 cannot send the letter");
                advance(tick, 2);
            }
            case 18 -> {
                if (!desk.follow(facts, tick, Step.REPAIR, RETRY)) return false;
                log("PASS reroute: reviewed route and quantity; old lamps and B5 (3/4) refused");
                cane(stock);
                advance(tick, 55);
            }
            case 19 -> {
                if (!desk.follow(facts, tick, Step.MAIL, STATUS)) return false;
                desk.requireLine("base.order", null, null, "6", "4");
                desk.requireLine("base.totals", "0", "0", "10");
                batch(facts, stock, 6, 6);
                noSale(p, customer, facts, stock, till);
                advance(tick, 6);
            }
            case 20 -> {
                if (!desk.follow(facts, tick, Step.MAIL, MAIL)) return false;
                advance(tick, 10);
            }
            case 21 -> {
                check(facts.walk().step() == Step.RETURN && !facts.inspected() && facts.walk().accepted(),
                        "letter sent away, same agreement still open");
                stand(p, start.east(2).south(5));
                aim(p, road.south(3).above());
                advance(tick, 12);
            }
            case 22 -> {
                lane(level, road, true);
                if (!desk.follow(facts, tick, Step.CHECK, INSPECT)) return false;
                advance(tick, 6);
            }
            case 23 -> {
                if (!desk.follow(facts, tick, Step.SIGN, SIGN)) return false;
                advance(tick, 12);
            }
            case 24 -> {
                check(facts.walk().step() == Step.DELIVER, "same commission awaiting delivery");
                receipt(facts.receipts().getLast(), 7, "inspect", 3);
                check(facts.inspected() && attempt(p, "base inspect") == 0, "no duplicate inspection");
                stand(p, start);
                face(p, customer);
                advance(tick, 10);
            }
            case 25 -> {
                if (!desk.follow(facts, tick, Step.DELIVER, DELIVER, null, "reroute-delivery")) return false;
                desk.requireLine("commission.letter", "1");
                check(facts.walk().step() == Step.PRINT && !facts.walk().accepted(), "original note delivered once");
                freshChat();
                advance(tick, 8);
            }
            case 26 -> {
                // Compatibility only: re-read the signed ending and the existing note. Never deliver twice.
                command(p, "story");
                command(p, "commission note 1");
                stand(p, start.west(2).south(10));
                aim(p, start.above());
                advance(tick, 25);
            }
            case 27 -> {
                check(facts.walk().step() == Step.PRINT, "ready to print");
                check(suggestion("/craftai souvenir lamps").equals("craftai souvenir lamps"),
                        "thank-you note linked the lamp ticket");
                photo("reroute-fullsheet");
                advance(tick, 24);
            }
            case 28 -> {
                if (!desk.follow(facts, tick, Step.PRINT, STOP)) return false;
                lane(level, road, true);
                noSale(p, customer, facts, stock, till);
                check(!facts.working() && stock.countItem(Items.PAPER) == 33 && stock.countItem(Items.TORCH) == 1,
                        "no additional sale, lamp or material spent on delivery");
                verifyBooks(p);
                return true;
            }
            default -> throw new AssertionError("unexpected phase " + phase);
        }
        return false;
    }

    private void advance(int tick, int delay) {
        phase++;
        next = tick + delay;
    }

    private void atLane(CampPage facts, int tick, Step expected, DeskDriver.Action action, String picture) {
        check(facts.walk().accepted() && facts.lit() == 3 && !facts.inspected(), "same lit, uninspected lane");
        if (desk.follow(facts, tick, expected, action, picture, null)) {
            advance(tick, 10);
            return;
        }
        if (action != PAGE && desk.beforeConfirm())
            check(facts.requested() == 0 && facts.made() == 0, "no order before confirmation");
    }

    private static void stand(ServerPlayer p, BlockPos pos) {
        p.teleportTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
    }

    private static void face(ServerPlayer p, Villager customer) {
        p.lookAt(EntityAnchorArgument.Anchor.EYES, customer.getEyePosition());
        check(p.hasLineOfSight(customer) && p.getEyePosition().distanceTo(customer.getEyePosition())
                <= p.entityInteractionRange(), "face the original toolsmith within reach");
    }

    private static void noSale(ServerPlayer p, Villager customer, CampPage facts, ChestBlockEntity stock, BlockPos till) {
        var level = p.serverLevel();
        var counter = Vec3.atBottomCenterOf(stock.getBlockPos()).add(0, 1.3, 0);
        check(customer.isAlive() && !customer.isBaby() && !customer.isTrading() && !customer.isSleeping()
                && customer.getVillagerData().getProfession() == VillagerProfession.TOOLSMITH
                && customer.getEyePosition().distanceToSqr(counter) <= 16
                && level.clip(new ClipContext(counter, customer.getEyePosition(), ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE, customer)).getType() == HitResult.Type.MISS, "visible adult at counter");
        var offers = customer.getOffers();
        check(offers.size() == 1, "one original quote");
        var offer = offers.getFirst();
        check(offer.getCostA().is(Items.IRON_INGOT) && offer.getCostA().getCount() == 4 && offer.getItemCostB().isEmpty()
                && offer.getResult().is(Items.EMERALD) && offer.getResult().getCount() == 1
                && offer.getUses() == 1 && !offer.isOutOfStock(), "unchanged 4 iron for 1 emerald, used once");
        check(facts.sales() == 0 && facts.earned() == 0 && ((Container) level.getBlockEntity(till)).isEmpty()
                && stock.countItem(Items.IRON_INGOT) == 2 && p.getInventory().countItem(Items.EMERALD) == 1
                && p.getMainHandItem().is(Items.PAPER), "no base income; original sale and sample intact");
    }

    private static void lane(ServerLevel level, BlockPos road, boolean lit) {
        for (int i = 0; i <= 6; i++) {
            var feet = road.south(i).above();
            var state = level.getBlockState(feet);
            check(level.getBlockState(feet.below()).is(Blocks.SMOOTH_STONE) && level.isEmptyBlock(feet.above())
                    && (lit && i % 3 == 0 ? state.is(Blocks.TORCH) : state.isAir())
                    && (level.getBrightness(LightLayer.BLOCK, feet) >= 8) == lit, "original lane at " + i + ", lit=" + lit);
        }
    }

    private static void cane(Container stock) {
        check(stock.getItem(8).isEmpty() && stock.countItem(Items.SUGAR_CANE) == 0, "no leftover cane");
        stock.setItem(8, new ItemStack(Items.SUGAR_CANE, 3));
        stock.setChanged();
    }

    private static void batch(CampPage facts, Container stock, int made, long id) {
        check(facts.requested() == 4 && facts.made() == made && !facts.cancelled() && facts.crafted() == 4 + made
                && facts.stock() == 27 + made
                && stock.countItem(Items.SUGAR_CANE) == 0 && stock.countItem(Items.PAPER) == 27 + made,
                "new paper " + made + "/4, separate from old stock and torch production");
        receipt(facts.receipts().getLast(), id, "made", 3);
        log("reroute B" + id + ": paper " + made + "/4, stock=" + (27 + made) + ", workshop=" + facts.crafted());
    }

    private static void receipt(CampPage.Line row, long id, String event, int count) {
        check(row.id() == id && row.event().equals(event) && row.quantity() == count && row.earned() == 0
                && row.item() == (event.equals("made") ? Items.PAPER : Items.TORCH), "receipt B" + id + ": " + row);
    }

    private static CompoundTag book(ServerPlayer p, String name) throws Exception {
        var file = p.getServer().getWorldPath(LevelResource.ROOT).resolve("data/ourscraft_" + name + "_" + p.getUUID() + ".dat");
        return NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data");
    }

    private static void verifyBooks(ServerPlayer p) throws Exception {
        p.getServer().saveEverything(false, true, true);
        var story = book(p, "story");
        check(story.getString("act").equals("DONE") && story.getString("route").equals("STOCK")
                && story.getLong("work") == 6 && story.getLong("inspection") == 7, "signed for B6, inspected B7");
        var commission = book(p, "commission");
        var notes = commission.getList("notes", Tag.TAG_COMPOUND);
        check(!commission.contains("current") && notes.size() == 1, "one completed commission");
        var note = notes.getCompound(0);
        check(note.getInt("id") == 1 && note.getBoolean("byHand") && note.getBoolean("regular")
                && note.getInt("dark") < 8 && note.getInt("light") >= 8 && note.getLong("inspection") == 7
                && Arrays.equals(note.getLongArray("lamps"), new long[]{2, 3, 4}), "same three lamps and inspection");
        log("PASS reroute: STOCK B6, inspection B7; hand-delivered note #1 cites B2/B3/B4 and B7; base earnings=0");
    }

    private static void shopfront(ServerLevel level, BlockPos start) {
        workshop(level, start.north(5), Direction.SOUTH);
        for (int x = -5; x <= 5; x++) {
            var edge = start.offset(x, 0, -1);
            for (int z = 0; z < 4; z++)
                level.setBlockAndUpdate(edge.north(z).above(4), Blocks.DARK_OAK_PLANKS.defaultBlockState());
            level.setBlockAndUpdate(edge.above(3), (x % 2 == 0 ? Blocks.WHITE_WOOL : Blocks.CYAN_WOOL).defaultBlockState());
            if (Math.abs(x) == 5) for (int y = 0; y < 3; y++)
                level.setBlockAndUpdate(edge.above(y), Blocks.SPRUCE_LOG.defaultBlockState());
        }
    }
}
