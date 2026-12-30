package ourscraft.trial;

import longlong.worksite.CampPage;
import longlong.worksite.FactoryChallenge;
import longlong.worksite.LanternWalk.Step;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import static ourscraft.trial.DeskDriver.Action.*;
import static ourscraft.trial.Trial.*;

/** The slower second sprint is the one we promised. An old best must never replace this score. */
final class KilnStoryStage implements Stage {
    private final FactoryStage baseline = new FactoryStage();
    private final DeskDriver desk = new DeskDriver();
    private int phase, next, prior;
    private long started;
    private boolean reload;

    boolean reload() {
        boolean request = reload;
        reload = false;
        return request;
    }

    @Override public boolean tick(ServerPlayer p, BlockPos start, Villager customer, int tick) throws Exception {
        check(tick < 2720, "kiln story timeout " + phase);
        if (tick < next) return false;
        var level = p.serverLevel();
        var away = start.east(16);
        var furnace = away.south(3);
        var counter = start.north(2);
        var till = start.west(2);
        var path = start.south(2).below();
        if (phase == 6 && !baseline.tick(p, away, customer, prior++)) return false;
        var page = CampPage.current(p.getServer(), p.getUUID());
        var step = page.walk().step();
        int delay = 6;
        switch (phase) {
            case 0 -> {
                // Extend the isolated platform far enough for a furnace away from the shop.
                for (int x = 13; x <= 22; x++) for (int z = -2; z <= 7; z++)
                    level.setBlockAndUpdate(start.offset(x, -1, z), Blocks.SMOOTH_STONE.defaultBlockState());
                workshop(level, start.north(5), Direction.SOUTH);
                level.setBlockAndUpdate(till, Blocks.BARREL.defaultBlockState());
                var goods = (Container) level.getBlockEntity(counter);
                goods.setItem(3, new ItemStack(Items.TORCH, 3));
                goods.setChanged();
                p.getInventory().selected = p.getInventory().getFreeSlot();
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
                aim(p, counter);
                delay = 12;
            }
            case 1 -> {
                if (!desk.follow(page, tick, Step.GOODS, STOCK)) return false;
                aim(p, till);
            }
            case 2 -> {
                if (!desk.follow(page, tick, Step.TILL, TILL)) return false;
                aim(p, path);
            }
            case 3 -> {
                if (!desk.follow(page, tick, Step.ROAD, ROAD)) return false;
            }
            case 4 -> {
                if (!desk.follow(page, tick, Step.INVITE, PROMISE)) return false;
            }
            case 5 -> {
                if (!desk.follow(page, tick, Step.READY, TRADE)) return false;
                check(step == Step.WALK && page.working(), "trade departure armed");
                stand(p, away);
                delay = 12;
            }
            case 6 -> {
                check(step == Step.BUYER && page.lit() == 3 && page.sales() == 0 && page.walk().canSwitchToKiln(),
                        "no buyers, three lamps and the alternative");
                aim(p, furnace);
                level.setDayTime(14600);
            }
            case 7 -> {
                if (!desk.follow(page, tick, Step.BUYER, FACTORY)) return false;
                desk.requireLine("factory.best.sprint", "31.00");
            }
            case 8 -> {
                if (!desk.follow(page, tick, Step.BUYER, SWITCH_KILN, "kiln-choice", null)) return false;
            }
            case 9 -> {
                check(step == Step.KILN && attempt(p, "story check") == 0, "old 31-second best rejected");
            }
            case 10 -> {
                if (!desk.follow(page, tick, Step.REPAIR, RETRY)) return false;
                check(level.isEmptyBlock(furnace) && level.setBlockAndUpdate(furnace, Blocks.FURNACE.defaultBlockState()),
                        "new cold furnace");
                load(p, furnace, 0);
                log("kiln: old 620-tick personal best rejected, new furnace has three cobblestone");
                delay = 12;
            }
            case 11 -> {
                if (!desk.follow(page, tick, Step.KILN, SPRINT, "kiln-start", null)) return false;
                check(step == Step.FIRING, "a real attempt from the desk");
            }
            case 12 -> {
                if (!desk.follow(page, tick, Step.FIRING, PAUSE)) return false;
            }
            case 13 -> {
                if (!desk.follow(page, tick, Step.REPAIR, RESUME)) return false;
                check(step == Step.OTHER_ROUND,
                        "a sprint crossing the pause can finish for the factory but no longer for the story");
            }
            case 14 -> {
                if (!desk.follow(page, tick, Step.OTHER_ROUND, CANCEL_SPRINT)) return false;
                check(attempt(p, "story check") == 0, "cancelled sprint rejected");
            }
            case 15 -> {
                if (!desk.follow(page, tick, Step.REPAIR, RETRY)) return false;
                check(step == Step.KILN, "can start again without changing the story");
                aim(p, furnace);
            }
            case 16 -> {
                if (!desk.follow(page, tick, Step.KILN, SPRINT)) return false;
                started = sprintStart(p);
                delay = Math.toIntExact(started + 40 - level.getGameTime());
                check(delay > 0, "receipt arrived too late to fuel at tick 40");
            }
            case 17 -> {
                check(step == Step.FIRING && level.getGameTime() == started + 40, "two real seconds before fuel");
                load(p, furnace, 1);
                delay = 430;
            }
            case 18 -> {
                var kiln = (FurnaceBlockEntity) level.getBlockEntity(furnace);
                check(kiln.getItem(0).getCount() == 1 && kiln.getItem(2).getCount() == 2 && step == Step.FIRING,
                        "two stones after two smelts");
                check(attempt(p, "story check") == 0, "2/3 is not a result");
            }
            case 19 -> {
                if (!desk.follow(page, tick, Step.REPAIR, RETRY)) return false;
                check(step == Step.FIRING && sprintStart(p) == started, "retry keeps the original clock");
                log("kiln: round spanning a pause, cancellation and two fresh stones refused; finishing this same sprint");
                delay = 190;
            }
            case 20 -> {
                if (!desk.follow(page, tick, Step.MAIL, FACTORY, null, "kiln-score")) return false;
                desk.requireLine("factory.pass.sprint", "32.00", "31.00");
                var pathHint = Component.translatable("craftai.journal.action.lights_key",
                        Component.keybind("key.craftai.journal"));
                var notice = Component.translatable("craftai.command.story.kiln.result", "32.00", pathHint);
                check(occurrences(notice.getString()) == 1, "one automatic kiln notice with the bound journal key");
                log("PASS kiln notice: 32.00 and journal key before opening the story");
            }
            case 21 -> {
                if (!desk.follow(page, tick, Step.MAIL, STORY)) return false;
                desk.requireLine("story.kiln.result", "32.00");
                check(!page.inspected(), "eligible score before saving");
                reload = true;
                delay = 65;
            }
            case 22 -> {
                var kiln = (FurnaceBlockEntity) level.getBlockEntity(furnace);
                check(kiln.getItem(2).is(Items.STONE) && kiln.getItem(2).getCount() == 3,
                        "actual stone remains through reentry");
                check(step == Step.MAIL && !page.inspected() && page.sales() == 0, "letter survives reentry");
                aim(p, furnace);
                delay = 12;
            }
            case 23 -> {
                if (!desk.follow(page, tick, Step.MAIL, STORY, null, "kiln-letter")) return false;
                desk.requireLine("story.kiln.result", "32.00");
                delay = 25;
            }
            case 24 -> {
                if (!desk.follow(page, tick, Step.MAIL, MAIL)) return false;
                check(step == Step.RETURN, "sent the letter from the furnace");
                stand(p, start.south(9).east(2));
                aim(p, start.above());
                delay = 24;
            }
            case 25 -> {
                check(page.lit() == 3, "lit path");
                if (!desk.follow(page, tick, Step.CHECK, INSPECT)) return false;
            }
            case 26 -> {
                if (!desk.follow(page, tick, Step.SIGN, SIGN, null, "kiln-home")) return false;
                desk.requireLine("story.end.kiln", "32.00");
                check(step == Step.PRINT && page.inspected() && page.earned() == 0 && page.sales() == 0
                        && page.receipts().size() == 4 && page.receipts().getLast().event().equals("inspect"),
                        "ending tied to B4 only");
                delay = 25;
            }
            case 27 -> {
                if (!desk.follow(page, tick, Step.PRINT, STOP)) return false;
                check(!page.working(), "closed after the kiln ending");
                log("PASS kiln: old best 31.00, this run 32.00, reloaded before sending, 3 lamps + B4, no sales");
                return true;
            }
            default -> throw new AssertionError("invalid kiln step " + phase);
        }
        phase++;
        next = tick + delay;
        return false;
    }

    /** Read the server's actual start, not the later frame in which the receipt closed. */
    private static long sprintStart(ServerPlayer player) throws ReflectiveOperationException {
        var current = FactoryChallenge.class.getDeclaredMethod("activeRound", ServerPlayer.class);
        current.setAccessible(true);
        var round = current.invoke(null, player);
        check(round != null, "live sprint after confirmation");
        var start = round.getClass().getDeclaredField("start");
        start.setAccessible(true);
        return start.getLong(round);
    }

    private static void stand(ServerPlayer p, BlockPos pos) {
        p.teleportTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
    }

    private static void load(ServerPlayer p, BlockPos pos, int slot) {
        aim(p, pos);
        var kiln = (FurnaceBlockEntity)p.serverLevel().getBlockEntity(pos);
        check(p.openMenu(kiln).isPresent() && p.containerMenu instanceof FurnaceMenu menu && menu.stillValid(p),
                "open this furnace");
        if (slot == 0) FactoryStage.supply(p, 0, Items.COBBLESTONE, 3);
        else FactoryStage.supply(p, 1, Items.COAL, 1);
        p.closeContainer();
    }
}
