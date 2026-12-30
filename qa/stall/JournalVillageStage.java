package ourscraft.trial;

import java.util.concurrent.CompletableFuture;
import longlong.worksite.CampPage;
import longlong.worksite.LanternWalk.Step;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import static ourscraft.trial.DeskDriver.Action;
import static ourscraft.trial.LanternVillageShop.*;
import static ourscraft.trial.Trial.*;

/** A natural paper buyer and a survival owner. Every business decision goes through J. */
final class JournalVillageStage extends LanternVillageRun {
    private final DeskDriver desk = new DeskDriver();
    private CompletableFuture<Boolean> sight;
    private int phase, since, opportunities;
    private long trade;

    JournalVillageStage() { super(ROAD); }

    @Override public boolean tick(ServerPlayer owner, BlockPos spawn, Villager unused, int tick) {
        int age = tick - since;
        var level = owner.serverLevel();
        var facts = CampPage.current(owner.getServer(), owner.getUUID());
        check(facts != null && owner.isAlive() && owner.gameMode.getGameModeForPlayer() == GameType.SURVIVAL
                && tick < 3980, "journalvillage stalled or lost survival owner at phase " + phase);
        if (age > 0 && age % 200 == 0)
            log("journalvillage: phase " + phase + ", step=" + facts.walk().step() + ", tick=" + tick
                    + (guest == null ? "" : ", cartographer=" + guest.position()));
        if (phase >= 3) {
            check(owner.getInventory().countItem(Items.PAPER) == 1 && owner.getInventory().countItem(Items.EMERALD) == 0,
                    "one sample in the bag, no personal payment");
            if (phase <= 9) {
                verifyUnspent(owner);
                check(facts.receipts().isEmpty() && facts.sales() == 0 && facts.earned() == 0
                        && facts.crafted() == 0 && facts.lit() == 0, "no work before leaving the counter");
            }
        }
        switch (phase) {
            case 0 -> {
                check(!facts.configured() && facts.walk().step() == Step.GOODS, "new, unregistered shop");
                enterVillage(owner, unused);
            }
            case 1 -> {
                if (!prepareVillage(level, tick, age)) return false;
                move(owner, GOODS.south(2));
                aim(owner, GOODS);
            }
            case 2 -> {
                check(tick < 2600, "no native paper bid at the snow village window");
                if (age % 5 != 0 || !select(owner)) return false;
                check(price == 24, "expected a native 24 paper bid, got " + price);
                prepareStock(owner);
                owner.inventoryMenu.broadcastFullState();
            }
            case 3 -> {
                if (!pointed(facts, GOODS) || !desk.follow(facts, tick, Step.GOODS, Action.VILLAGE_PAPER,
                        null, "villagegui-stock")) return false;
                desk.requireLine("base.goods", null, "24", "3");
                desk.requireLine("base.stock_once", "27", "3", "24");
                check(facts.configured() && facts.product() == Items.PAPER && facts.price() == price
                        && facts.keep() == 3 && !facts.till() && !facts.working(), "registered only the paper chest");
                move(owner, TILL.south(2));
                aim(owner, TILL);
            }
            case 4 -> {
                if (!pointed(facts, TILL) || !desk.follow(facts, tick, Step.TILL, Action.TILL)) return false;
                desk.requireLine("base.till");
                check(facts.till() && !facts.bench() && !facts.path(), "separate cash chest");
                move(owner, BENCH.south(2));
                aim(owner, BENCH);
            }
            case 5 -> {
                if (!pointed(facts, BENCH) || !desk.follow(facts, tick, Step.ROAD, Action.BENCH)) return false;
                desk.requireLine("base.bench");
                check(facts.bench() && !facts.path(), "workbench before marking the lane");
                aimRoad(owner);
            }
            case 6 -> {
                if (!pointed(facts, road) || !desk.follow(facts, tick, Step.ROAD, Action.ROAD)) return false;
                desk.requireLine("base.stripmarked");
                check(facts.path() && !facts.working(), "marking is not opening");
                move(owner, GOODS.south(2));
                aim(owner, GOODS.above());
            }
            case 7 -> {
                if (!desk.follow(facts, tick, Step.INVITE, Action.PROMISE)) return false;
                desk.requireLine("story.depart");
                check(!facts.working() && !facts.walk().invited(), "story only, no commission");
            }
            case 8 -> {
                if (!desk.follow(facts, tick, Step.READY, Action.TRADE, null, "villagegui-booked")) return false;
                desk.requireLine("base.depart_trade", null, "1");
                desk.requireLine("base.state", null, "24", "3", "1");
                desk.requireLine("base.totals", "0", "0", "0");
            }
            case 9 -> {
                check(facts.working() && facts.limit() == 1 && facts.reason().equals("departure")
                        && facts.walk().step() == Step.WALK && GOODS.closerToCenterThan(owner.position(), 12),
                        "booked at home, not yet trading");
                // Count real market opportunities, not elapsed time while the cartographer was elsewhere.
                int cycle = owner.getServer().getTickCount() % 40;
                if (cycle == 0 && bidReady(owner)) opportunities++;
                check(tick < 3300, "no return to the window: buyer=" + guest.position() + ", eligible=" + opportunities);
                if (opportunities == 0 || cycle != 39 || !bidReady(owner)) return false;
                log("journalvillage: " + opportunities + " eligible cycles at home; 27 paper, coal and stick intact");
                move(owner, new BlockPos(138, 133, -504));
                aim(owner, GOODS.above());
                check(!GOODS.closerToCenterThan(owner.position(), 16), "crossed the departure boundary");
            }
            case 10 -> {
                if (observeShift(owner, tick)) {
                    var payment = facts.receipts().getLast();
                    check(guest.isAlive() && guest.getVillagerData().getProfession() == VillagerProfession.CARTOGRAPHER
                            && payment.event().equals("trade") && payment.item() == Items.PAPER
                            && payment.quantity() == price && payment.earned() == 1 && facts.walk().step() == Step.MAIL,
                            "the original bid earned the trade letter");
                    trade = payment.id();
                }
                check(tick < 3660, "shift incomplete: " + facts.reason() + ", sale=" + sold + ", lamps=" + lamps);
                if (!sold || lamps != 3 || !lightReady(level)) return false;
                verifyShift(owner, facts);
            }
            case 11 -> {
                check(!GOODS.closerToCenterThan(owner.position(), 16) && !facts.inspected(), "mail from the ridge");
                if (!desk.follow(facts, tick, Step.MAIL, Action.MAIL, null, "villagegui-sale")) return false;
                desk.requireLine("story.home.trade", Long.toString(trade));
                check(facts.walk().step() == Step.RETURN, "trade letter asks the owner to return");
                move(owner, new BlockPos(149, 128, -514));
                aim(owner, road.south(3).above());
            }
            case 12 -> {
                verify(level);
                if (!desk.follow(facts, tick, Step.CHECK, Action.INSPECT)) return false;
                desk.requireLine("base.welcome", "3", "1");
                inspection(facts);
            }
            case 13 -> {
                if (!desk.follow(facts, tick, Step.SIGN, Action.SIGN, null, "villagegui-home")) return false;
                desk.requireLine("story.end.trade", Long.toString(trade));
                desk.requireLine("story.done", "6");
                check(facts.working() && facts.walk().step() == Step.PRINT, "signed without printing or stopping");
            }
            case 14 -> {
                if (!desk.follow(facts, tick, Step.PRINT, Action.STOP)) return false;
                desk.requireLine("base.stopped");
                check(!facts.working(), "stop acknowledged");
            }
            case 15 -> {
                check(!facts.working() && facts.reason().equals("paused") && facts.sales() == 1
                        && facts.earned() == 1 && facts.crafted() == 4 && facts.lit() == 3, "final shop totals");
                inspection(facts);
                verify(level);
                if (age < 40) return false; // Include a complete market interval after the stop.
                log("PASS journalvillage: J only, native 24:1 sale B" + trade
                        + ", reserve 3, four torches, three lamps, trade letter, inspection B6, signed and stopped");
                return true;
            }
            default -> throw new AssertionError("unexpected village phase " + phase);
        }
        since = tick;
        phase++;
        return false;
    }

    // Wait for the actual client crosshair and inventory after each server-side move, before pressing J.
    private boolean pointed(CampPage facts, BlockPos target) {
        if (!desk.idle()) return true;
        if (sight != null) {
            if (!sight.isDone()) return false;
            boolean ready = sight.join();
            sight = null;
            if (ready) return true;
        }
        var mc = Minecraft.getInstance();
        sight = mc.submit(() -> mc.getSingleplayerServer() == facts.server() && mc.player != null
                && mc.player.getUUID().equals(facts.owner()) && mc.screen == null
                && mc.player.getInventory().countItem(Items.PAPER) == 1
                && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && target.equals(hit.getBlockPos()));
        return false;
    }

    private boolean lightReady(ServerLevel level) {
        for (int i = 0; i < 7; i++)
            if (level.getBrightness(LightLayer.BLOCK, road.south(i).above()) < 8) return false;
        return true;
    }

    private void verifyShift(ServerPlayer owner, CampPage facts) {
        var level = owner.serverLevel();
        verify(level);
        check(facts.stock() == 3 && facts.sales() == 1 && facts.shiftSales() == 1 && facts.earned() == 1
                && facts.crafted() == 4 && facts.lit() == 3 && facts.receipts().size() == 5, "shop and ledger totals");
        check(((Container) level.getBlockEntity(GOODS)).countItem(Items.PAPER) == 3
                && ((Container) level.getBlockEntity(TILL)).countItem(Items.EMERALD) == 1, "original marked chests");
        // A moving buyer may return after some road work. Keep the real sale ID, not a guessed B1.
        boolean crafted = false;
        int placed = 0;
        long serial = 0;
        for (var row : facts.receipts()) {
            check(row.id() == ++serial && row.day() == 1, "receipt sequence " + row);
            if (row.id() == trade) continue;
            check(row.item() == Items.TORCH && row.earned() == 0, "torch receipt " + row);
            if (!crafted) {
                check(row.event().equals("torches") && row.quantity() == 4, "one workbench batch");
                crafted = true;
            } else {
                check(row.event().equals("lamp") && row.quantity() == 1, "single lamp placement");
                placed++;
            }
        }
        check(placed == 3, "three receipts for three lamps");
        log("journalvillage: away shift " + facts.receipts());
    }

    private static void inspection(CampPage facts) {
        var row = facts.receipts().getLast();
        check(facts.inspected() && row.day() == 1 && row.id() == 6 && row.event().equals("inspect") && row.item() == Items.TORCH
                && row.quantity() == 3 && row.earned() == 0, "one inspection, no extra sale");
    }
}
