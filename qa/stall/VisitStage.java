package ourscraft.trial;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import static ourscraft.trial.Trial.*;

/** Same returning customer as the first sale. Only fixture setup moves them, away from the shop. */
final class VisitStage implements Stage {
    private ChestBlockEntity chest;
    private long startTime;
    private Vec3 previous;
    private int movingTicks, departed = -1, arrival = -1;
    private boolean midway;
    private boolean descent, divert;
    private int interrupted = -1;
    private boolean preserved;

    // Change the walk after the villager's AI tick. Inspect it before the next one:
    // during a fall vanilla may itself discard the new walk if no route is available.
    private void divertOnNextTick(Villager guest, BlockPos destination) {
        var alternate = new WalkTarget(destination, Villager.SPEED_MODIFIER, 0);
        final class Diversion {
            boolean changed;
            final Consumer<EntityTickEvent.Post> post = e -> {
                if (e.getEntity() != guest || changed || guest.onGround()) return;
                var brain = guest.getBrain();
                if (!brain.hasMemoryValue(MemoryModuleType.WALK_TARGET)) return;
                brain.setMemory(MemoryModuleType.WALK_TARGET, alternate);
                changed = true;
            };
            final Consumer<EntityTickEvent.Pre> pre = this::before;
            void before(EntityTickEvent.Pre e) {
                if (e.getEntity() != guest || !changed) return;
                preserved = guest.getBrain().isMemoryValue(MemoryModuleType.WALK_TARGET, alternate)
                        && !guest.getBrain().hasMemoryValue(MemoryModuleType.PATH);
                NeoForge.EVENT_BUS.unregister(post);
                NeoForge.EVENT_BUS.unregister(pre);
            }
        }
        var handler = new Diversion();
        NeoForge.EVENT_BUS.addListener(EntityTickEvent.Post.class, handler.post);
        NeoForge.EVENT_BUS.addListener(EntityTickEvent.Pre.class, handler.pre);
    }

    @Override
    public boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) throws Exception {
        var level = player.serverLevel();
        var counter = origin.north(2);
        var stop = origin.east(2).north();
        if (tick == 0) {
            String scenario = Files.readString(Path.of("scenario.txt")).trim();
            divert = scenario.equals("divert");
            descent = divert || scenario.equals("descent");
            if (descent) {
                for (var pos : BlockPos.betweenClosed(stop.offset(4, 0, -2), stop.offset(10, 0, 2)))
                    level.setBlockAndUpdate(pos.immutable(), Blocks.STONE.defaultBlockState());
            }
        }
        var start = stop.east(8).above(descent ? 1 : 0);
        check(customer != null && customer.isAlive(), "returning customer missing");
        check(tick < 550, "visit timed out: customer at " + customer.blockPosition().toShortString()
                + ", moving ticks=" + movingTicks + ", arrival=" + arrival);
        var offer = customer.getOffers().getFirst();
        if (tick == 0) {
            startTime = level.getDayTime();
            level.setDayTime(1000);
            chest = (ChestBlockEntity)level.getBlockEntity(counter);
            check(chest != null && chest.countItem(Items.IRON_INGOT) == 2 && chest.getItem(1).isEmpty(),
                    "expected the original two reserved ingots");
            check(offer.getUses() == 1 && !offer.isOutOfStock() && customer.isNoAi(), "first sale fixture");
            check(player.getInventory().countItem(Items.EMERALD) == 1
                    && player.getInventory().countItem(Items.IRON_INGOT) == 0, "original earnings, no spare iron");
            customer.moveTo(start.getBottomCenter());
            enclosure(level, start, true);
            aim(player, stop.below());
            check(attempt(player, "shop invite") == 0, "reserved stock cannot fund a visit");
            chest.setItem(1, new ItemStack(Items.IRON_INGOT, 4));
            chest.setChanged();
            check(attempt(player, "shop invite") == 0 && customer.isNoAi(), "unavailable guest cannot be forced");
            // A newly loaded NoAI fixture may never have run ground physics. Let it settle naturally.
            customer.setNoAi(false);
            aim(player, start.above());
        }
        if (tick < 16) return false;
        if (departed < 0) {
            check(tick < 160, "guest never became idle: onGround=" + customer.onGround()
                    + ", navigating=" + customer.getNavigation().isInProgress());
            if (!customer.onGround() || !customer.getNavigation().isDone()
                    || customer.getBrain().hasMemoryValue(MemoryModuleType.PATH)
                    || customer.getBrain().hasMemoryValue(MemoryModuleType.WALK_TARGET)) return false;
            check(customer.blockPosition().equals(start), "guest settled at start");
            aim(player, stop.below());
            check(attempt(player, "shop invite") == 0 && customer.getNavigation().isDone(),
                    "two-high enclosure must reject the route");
            enclosure(level, start, false);
            // The hand stall leaves two. A standing grant on that same chest protects three.
            var held = player.getMainHandItem();
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_INGOT));
            aim(player, counter);
            command(player, "base goods 4 3");
            player.setItemInHand(InteractionHand.MAIN_HAND, held);
            aim(player, stop.below());
            check(attempt(player, "shop invite") == 0 && customer.getNavigation().isDone(),
                    "six minus the higher floor of three is short of the buyer's four");
            chest.setItem(2, new ItemStack(Items.IRON_INGOT));
            command(player, "shop invite");
            command(player, "shop cancel");
            released(customer);
            command(player, "base revoke");
            chest.setItem(2, ItemStack.EMPTY);
            chest.setChanged();
            log("PASS invitation used the higher floor: 6 refused, 7 sufficient");
            command(player, "shop invite");
            check(attempt(player, "shop invite") == 0, "no parallel invitations");
            command(player, "shop cancel");
            released(customer);
            command(player, "shop invite");
            command(player, "shop close");
            released(customer);
            check(attempt(player, "shop invite") == 0, "no invitation after closing");
            aim(player, counter);
            command(player, "shop open minecraft:iron_ingot 2");
            aim(player, stop.below());
            command(player, "shop invite");
            var path = customer.getNavigation().getPath();
            check(path != null && !path.isDone() && path.canReach() && stop.equals(path.getTarget())
                    && stop.equals(path.getEndNode().asBlockPos()), "native path must reach the exact shop stop");
            departed = tick;
            previous = customer.position();
            check(customer.blockPosition().equals(start), "invitation must not move the customer instantly");
            log("visit native path: " + start.toShortString() + " -> " + stop.toShortString()
                    + ", nodes=" + path.getNodeCount() + ", original uses=" + offer.getUses());
            aim(player, stop.east(4).above());
            return false;
        }
        if (arrival < 0) {
            var pos = customer.position();
            double step = pos.distanceTo(previous);
            check(step < 1.0 && !customer.isNoAi(), "unexpected jump or disabled AI on the way: " + step);
            if (step > 0.01) movingTicks++;
            previous = pos;
            if (descent && interrupted < 0 && !customer.onGround() && customer.getDeltaMovement().y < 0) {
                // Reproduce a block update at precisely the point where GroundPathNavigation
                // cannot find a path. Do not give the customer a route or move them.
                var nav = customer.getNavigation();
                check(nav.getPath() != null && !nav.isDone(), "walking before native recomputation");
                nav.recomputePath();
                check(nav.getPath() == null && customer.getBrain().hasMemoryValue(MemoryModuleType.PATH)
                        && stop.equals(nav.getTargetPos()), "native path gap during descent");
                interrupted = tick;
                log("native recomputation cleared path on descent at " + pos);
                if (divert) divertOnNextTick(customer, stop.south(5));
            } else if (divert && interrupted >= 0) {
                if (tick >= interrupted + 15) {
                    check(preserved, "only the old route must be released");
                    var nav = customer.getNavigation();
                    check(occurrences("熟客没法安全走到指定格") == 2 && !heard("熟客到店！")
                            && (!nav.isInProgress() || !stop.equals(nav.getTargetPos()))
                            && attempt(player, "shop cancel") == 0, "new walk supersedes the appointment");
                    check(offer.getUses() == 1 && chest.countItem(Items.IRON_INGOT) == 6, "no sale after diversion");
                    log("PASS diverted while airborne; no retry, no arrival and no payment");
                    return true;
                }
                return false;
            }
            if (!midway && pos.distanceTo(start.getBottomCenter()) > 2 && pos.distanceTo(stop.getBottomCenter()) > 2) {
                midway = true;
                log("visit intermediate position " + pos + " at tick " + tick);
                photo("visit-walk");
            }
            if (!heard("熟客到店！")) return false;
            if (descent) check(interrupted > 0 && !divert, "must recover after a real airborne path gap");
            check(midway && movingTicks >= 8 && stop.equals(customer.blockPosition()) && customer.onGround()
                    && customer.getNavigation().isDone(), "arrival needs a real walk to the selected block");
            check(offer.getUses() == 1 && chest.countItem(Items.IRON_INGOT) == 6
                    && player.getInventory().countItem(Items.EMERALD) == 1, "walking must not buy or collect stock");
            String key = "craftai.command.visit.pending";
            String pending = Component.translatable(key).getString();
            check(!pending.isBlank() && !pending.equals(key), "missing translation: " + key);
            check(heard("扣除预留后") && heard("熟客正忙") && heard("没法安全走到指定格")
                    && heard(pending) && heard("已取消邀请") && heard("打烊了，这次预约")
                    && heard("熟客正走向"), "missing client feedback for rejection, cancel, closing or departure");
            arrival = tick;
            aim(player, stop.above());
            command(player, "shop visit");
            command(player, "shop status");
            log("visit reached " + customer.blockPosition().toShortString() + " in " + (tick - departed)
                    + " ticks, " + movingTicks + " moving ticks, box=6, uses=1, emeralds=1");
            return false;
        }
        switch (tick - arrival) {
            case 10 -> photo("visit-arrival");
            case 24 -> {
                // Native server menu actions equivalent to opening the chest and shift-clicking slot 1.
                aim(player, counter);
                check(player.openMenu(chest).isPresent() && player.containerMenu instanceof ChestMenu
                        && player.containerMenu.stillValid(player), "stock chest must be usable");
                player.containerMenu.clicked(1, 0, ClickType.QUICK_MOVE, player);
                player.containerMenu.broadcastChanges();
                check(chest.countItem(Items.IRON_INGOT) == 2 && player.getInventory().countItem(Items.IRON_INGOT) == 4,
                        "only the four unreserved ingots were collected");
                player.closeContainer();
            }
            case 32 -> {
                aim(player, stop.above());
                check(player.hasLineOfSight(customer) && player.distanceTo(customer) < player.entityInteractionRange()
                        && customer.blockPosition().equals(stop), "must trade in person at the counter");
                player.interactOn(customer, InteractionHand.MAIN_HAND);
                check(player.containerMenu instanceof MerchantMenu && customer.getTradingPlayer() == player,
                        "right-click must open the actual returning customer's trade menu");
                released(customer);
                var menu = (MerchantMenu)player.containerMenu;
                // Same sequence as the native select-trade packet handler.
                menu.setSelectionHint(0);
                menu.tryMoveItems(0);
                menu.broadcastChanges();
                check(menu.getSlot(0).getItem().getCount() == 4 && menu.getSlot(2).getItem().is(Items.EMERALD)
                        && offer.getUses() == 1, "quoting does not count as a second sale");
            }
            case 47 -> photo("visit-trade");
            case 60 -> {
                check(player.containerMenu instanceof MerchantMenu && player.containerMenu.stillValid(player),
                        "trade window stays open for the player");
                player.containerMenu.clicked(2, 0, ClickType.QUICK_MOVE, player);
                player.containerMenu.broadcastChanges();
                check(player.containerMenu.getSlot(0).getItem().isEmpty(), "payment actually consumed");
                player.closeContainer();
                command(player, "shop status");
                command(player, "shop status");
                check(attempt(player, "shop cancel") == 0, "sale must finish the appointment");
            }
            case 80 -> photo("visit-receipt");
            case 100 -> {
                check(!customer.isTrading() && !customer.isNoAi() && offer.getUses() == 2, "normal AI after payment");
                check(chest.countItem(Items.IRON_INGOT) == 2 && player.getInventory().countItem(Items.IRON_INGOT) == 0
                        && player.getInventory().countItem(Items.EMERALD) == 2, "exactly one additional payment");
                check(heardReturnVisit() && heard("铁锭，收入")
                        && heard("铁锭：成交 2 笔"), "missing localized client receipt or visit total");
                var server = level.getServer();
                server.saveEverything(false, true, true);
                var file = server.getWorldPath(LevelResource.ROOT).resolve("data/craftai_shop_" + player.getUUID() + ".dat");
                var row = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data")
                        .getCompound("products").getCompound("minecraft:iron_ingot");
                check(row.getLong("visits") == 1 && row.getLong("sales") == 2 && row.getLong("earned") == 2,
                        "saved visit and sale totals after repeated queries: " + row.getLong("visits")
                                + "/" + row.getLong("sales") + "/" + row.getLong("earned"));
                log("visit disk visits=1 sales=2 earned=2; uses=2, chest=2, customer released");
                level.setDayTime(startTime + tick);
                command(player, "shop close");
                return true;
            }
        }
        return false;
    }

    static boolean heardReturnVisit() {
        String key = "craftai.command.visit.ready";
        String total = Component.translatable(key, 1).getString();
        check(!total.equals(key) && total.contains("1 次"), "missing localized visit count");
        return heard(total) && heard("这趟生意做成了");
    }

    private static void released(Villager customer) {
        check(customer.getNavigation().isDone() && !customer.getBrain().hasMemoryValue(MemoryModuleType.PATH)
                && !customer.getBrain().hasMemoryValue(MemoryModuleType.WALK_TARGET), "visit route must be released");
    }

    private static void enclosure(ServerLevel level, BlockPos start, boolean build) {
        for (var at : BlockPos.betweenClosed(start.offset(-1, 0, -1), start.offset(1, 1, 1))) {
            if (at.getX() == start.getX() && at.getZ() == start.getZ()) continue;
            check(build ? level.getBlockState(at).isAir() : level.getBlockState(at).is(Blocks.GLASS), "fixture wall space");
            level.setBlockAndUpdate(at.immutable(), (build ? Blocks.GLASS : Blocks.AIR).defaultBlockState());
        }
    }
}
