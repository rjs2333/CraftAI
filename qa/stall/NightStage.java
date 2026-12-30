package ourscraft.trial;

import longlong.worksite.CampPage;
import longlong.worksite.LanternWalk.Step;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import static ourscraft.trial.DeskDriver.Action.*;
import static ourscraft.trial.Trial.*;

/** Follow the highlighted next action in a new survival world, without a villager, model or cheats. */
final class NightStage implements Stage {
    private int phase, next;
    private boolean reload;
    private final DeskDriver desk = new DeskDriver();

    boolean reload() {
        boolean request = reload;
        reload = false;
        return request;
    }

    private void advance(int tick, int delay) {
        log("night step " + phase + " @" + tick);
        phase++;
        next = tick + delay;
    }

    private void click(CampPage facts, int tick, Step step, DeskDriver.Action action, String photoName) {
        if (desk.follow(facts, tick, step, action, photoName == null ? null : "night-" + photoName, null))
            advance(tick, 10);
    }

    private static void travel(ServerPlayer p, BlockPos pos) {
        p.teleportTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
    }

    @Override public boolean tick(ServerPlayer p, BlockPos origin, Villager unused, int tick) throws Exception {
        if (tick < next) return false;
        check(tick < 1600, "night timed out at " + phase);
        var level = p.serverLevel();
        var goods = origin.north(2);
        var till = origin.west(2);
        var path = origin.south(2).below();
        var stock = (Container) level.getBlockEntity(goods);
        var facts = CampPage.current(level.getServer(), p.getUUID());
        switch (phase) {
            case 0 -> {
                check(!p.isCreative() && !p.hasPermissions(2), "survival owner");
                level.setBlockAndUpdate(goods, Blocks.CHEST.defaultBlockState());
                level.setBlockAndUpdate(till, Blocks.BARREL.defaultBlockState());
                stock = (Container) level.getBlockEntity(goods);
                stock.setItem(0, new ItemStack(Items.TORCH, 3));
                stock.setChanged();
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
                level.setDayTime(14500);
                aim(p, goods);
                advance(tick, 15);
            }
            case 1 -> {
                if (!desk.follow(facts, tick, Step.GOODS, STOCK, "night-stock", null)) return false;
                aim(p, till);
                advance(tick, 10);
            }
            case 2 -> {
                if (!desk.follow(facts, tick, Step.TILL, TILL)) return false;
                aim(p, path);
                advance(tick, 10);
            }
            case 3 -> click(facts, tick, Step.ROAD, ROAD, "road");
            case 4 -> {
                if (desk.idle()) check(attempt(p, "base depart 1") == 0, "arming without a promise must fail");
                click(facts, tick, Step.INVITE, PROMISE, null);
            }
            case 5 -> click(facts, tick, Step.READY, DEPART, "ready");
            case 6 -> {
                check(facts.working() && facts.walk().step() == Step.WALK && stock.countItem(Items.TORCH) == 3,
                        "no action at the counter");
                check(attempt(p, "base order 3") == 0, "no overlapping order before departure");
                reload = true;
                advance(tick, 95);
            }
            case 7 -> {
                if (desk.idle()) check(!facts.working() && facts.lit() == 0 && stock.countItem(Items.TORCH) == 3,
                        "quit cancels an untriggered departure");
                click(facts, tick, Step.READY, DEPART, null);
            }
            case 8 -> {
                if (!desk.follow(facts, tick, Step.WALK, STOP)) return false;
                check(!facts.working(), "stop acknowledged at home");
                travel(p, origin.east(12));
                advance(tick, 105);
            }
            case 9 -> {
                check(!facts.working() && facts.lit() == 0 && stock.countItem(Items.TORCH) == 3,
                        "no delayed work after explicit stop");
                travel(p, origin);
                advance(tick, 20);
            }
            case 10 -> click(facts, tick, Step.READY, DEPART, null);
            case 11 -> advance(tick, 125);
            case 12 -> {
                check(facts.reason().equals("departure") && facts.lit() == 0 && stock.countItem(Items.TORCH) == 3,
                        "three full cycles at home spent no materials");
                travel(p, origin.east(12));
                advance(tick, 165);
            }
            case 13 -> {
                check(facts.lit() == 3 && stock.isEmpty() && facts.sales() == 0 && facts.earned() == 0,
                        "three torches, no imaginary customer");
                if (desk.idle()) {
                    // This is the unsolicited lamp notification, not a reply to a desk action.
                    check((heard("三盏灯亮了。先看约好的回执") || heard("All three lights are on. Check for the receipt"))
                            && !heard("/ourscraft base inspect"),
                            "wait for the letter before inviting the owner back");
                    travel(p, origin.south(5).east(2));
                    check(attempt(p, "base inspect") == 0, "coming back early must not consume the only inspection");
                    travel(p, origin.east(12));
                    log("PASS night: returned before mailing; path still available for the last act");
                }
                click(facts, tick, Step.MAIL, MAIL, "mail");
            }
            case 14 -> {
                check(facts.walk().step() == Step.RETURN && !facts.inspected(), "return to inspect");
                travel(p, origin.south(5).east(2));
                aim(p, path.south(3).above());
                advance(tick, 18);
            }
            case 15 -> click(facts, tick, Step.CHECK, INSPECT, "check");
            case 16 -> click(facts, tick, Step.SIGN, SIGN, "sign");
            case 17 -> {
                check(facts.walk().step() == Step.PRINT && facts.inspected()
                        && facts.receipts().size() == 4 && facts.receipts().getLast().event().equals("inspect"),
                        "a real dated ending, without extra payment");
                if (!desk.follow(facts, tick, Step.PRINT, STOP)) return false;
                check(!facts.working(), "stopped after signing");
                log("PASS night: J, grants, untriggered quit, stop and rearm, 3 placements only after 12 blocks, mail, inspection, ending");
                return true;
            }
            default -> throw new AssertionError("unexpected night step " + phase);
        }
        return false;
    }
}
