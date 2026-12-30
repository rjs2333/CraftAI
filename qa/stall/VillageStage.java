package ourscraft.trial;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import static ourscraft.trial.Trial.*;

/** Native residents and offers. Only the door regression sets a guest's position, before the invitation. */
final class VillageStage implements Stage {
    private static final BlockPos DOOR = new BlockPos(145, 128, -527);
    private record Site(BlockPos road, BlockPos chest, BlockPos player) {}

    private BlockPos village;
    private Site site;
    private boolean doorway, crossedDoor, descended, sawRecompute, tookPhoto;
    private Villager guest;
    private MerchantOffer deal;
    private ChestBlockEntity stock;
    private Vec3 previous;
    private int phase, since, moves;

    @Override public boolean tick(ServerPlayer owner, BlockPos spawn, Villager unused, int tick) throws Exception {
        check(tick < 2650, "village stalled on phase " + phase);
        var level = owner.serverLevel();
        int age = tick - since;
        switch (phase) {
            case 0 -> {
                check(!owner.hasPermissions(2) && !owner.isCreative(), "ordinary survival");
                doorway = java.nio.file.Files.readString(java.nio.file.Path.of("scenario.txt")).equals("door");
                // A fixed search origin avoids selecting a different village as the spawn radius varies.
                var loc = level.findNearestMapStructure(StructureTags.VILLAGE, new BlockPos(7, 79, -6), 60, false);
                check(loc != null, "no village");
                // The structure locator returns an X/Z before terrain is loaded. Resolve its surface in the full chunk.
                var chunk = level.getChunkAt(loc);
                int ground = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, loc.getX() & 15, loc.getZ() & 15);
                check(ground >= level.getMinBuildHeight() + 1, "village surface required");
                village = new BlockPos(loc.getX(), ground + 1, loc.getZ());
                level.setDayTime(3500);
                level.setWeatherParameters(5000, 0, false, false);
                move(owner, village);
                log("generated village " + village.toShortString() + " " + level.getBiome(village).unwrapKey().orElseThrow().location());
            }
            case 1 -> {
                if (age < 150 || age % 25 != 0) return false;
                check(owner.isAlive(), "survival scout must be alive");
                var residents = residents(level);
                // A newly generated village starts with unemployed residents. Let the work
                // period run until they have actually claimed jobs before skipping to leisure.
                long jobs = residents.stream().map(v -> v.getVillagerData().getProfession())
                        .filter(p -> p != VillagerProfession.NONE && p != VillagerProfession.NITWIT).count();
                if (jobs < 2 && age < 1000) return false;
                log("residents " + residents.size() + ": " + residents.stream().map(v -> v.getVillagerData()
                        .getProfession().toString()).toList());
                check(jobs > 0, "no resident claimed a work station");
                photo("village");
                level.setDayTime(11030);
            }
            case 2 -> {
                if (age < 30 || age % 10 != 0) return false;
                if (!select(level)) {
                    check(age < 570, "no idle merchant near a usable village path");
                    return false;
                }
                var goods = deal.getCostA();
                String item = BuiltInRegistries.ITEM.getKey(goods.getItem()).toString();
                log("original " + guest.getVillagerData().getProfession() + ": " + goods.getCount() + " " + item
                        + " for 1 emerald; position=" + guest.position() + ", road=" + site.road.toShortString());
                level.setBlockAndUpdate(site.chest, Blocks.CHEST.defaultBlockState());
                stock = (ChestBlockEntity)level.getBlockEntity(site.chest);
                stock.setItem(0, goods.copy());
                stock.setItem(1, goods.copy());
                stock.setItem(2, goods.copyWithCount(3));
                stock.setChanged();
                move(owner, site.player);
                aim(owner, site.chest);
                check(attempt(owner, "shop hand 3") == 0, "empty hand is not a product");
                collect(owner, 0);
                int slot = owner.getInventory().findSlotMatchingItem(goods);
                check(slot >= 0 && slot < 9, "stock in hotbar");
                owner.getInventory().selected = slot;
                aim(owner, site.chest);
                command(owner, "shop hand 3");
                check(owner.getMainHandItem().getCount() == goods.getCount(), "opening preserves the sample");
                // Walk-up trade using the real actor and its own offer. No job, AI or navigation edits.
                move(owner, meetingPlace(guest));
                beginTrade(owner);
            }
            case 3 -> {
                if (age == 20) photo("village-offer");
                if (age < 28) return false;
                pay(owner, 1);
                move(owner, site.player);
                aim(owner, guest.blockPosition().above());
                command(owner, "shop status");
            }
            case 4 -> {
                if (age == 14) photo("village-counter");
                if (age < 18) return false;
                check(age < 400 && (doorway || site.road.closerToCenterThan(guest.position(), 16)), "customer unavailable");
                if (!idle(guest)) return false;
                check(heard("成交 1 笔") && !guest.isNoAi(), "customer and first sale");
                if (doorway) {
                    // Reproduce the entrance of the cartography house in this seed. No movement after invitation.
                    var state = level.getBlockState(DOOR);
                    check(state.getBlock() instanceof DoorBlock && level.getBlockState(DOOR.north(2).below())
                            .is(Blocks.SPRUCE_STAIRS), "house entrance and stairs");
                    ((DoorBlock)state.getBlock()).setOpen(null, level, state, DOOR, false);
                    guest.moveTo(146.34, 128, -525.45, 90, 0);
                    guest.setOnGround(true);
                    log("door fixture: positioned guest inside before the invitation");
                }
                aim(owner, site.road.below());
                int reply = attempt(owner, "shop invite");
                log("village invite result=" + reply + " guest=" + guest.position() + " day=" + level.getDayTime());
                if (reply == 0) {
                    phase = 99;
                    since = tick;
                    return false;
                }
                var path = guest.getNavigation().getPath();
                check(path != null && path.canReach() && site.road.equals(path.getEndNode().asBlockPos()),
                        "native path to customer service point");
                previous = guest.position();
                aim(owner, guest.blockPosition().above());
            }
            case 5 -> {
                double step = guest.position().distanceTo(previous);
                check(step < 1 && !guest.isNoAi(), "must walk on own AI");
                previous = guest.position();
                if (step > .01 && ++moves == 12) photo("village-walk");
                if (doorway) {
                    if (guest.blockPosition().equals(DOOR) && level.getBlockState(DOOR).getValue(DoorBlock.OPEN))
                        crossedDoor = true;
                    if (crossedDoor && !tookPhoto && guest.getZ() < DOOR.getZ() - .8) {
                        tookPhoto = true;
                        photo("village-stairs");
                    }
                    if (crossedDoor && guest.getY() == 127.5 && guest.onGround()) descended = true;
                    if (!guest.onGround() && guest.getNavigation().getPath() == null
                            && guest.getBrain().hasMemoryValue(MemoryModuleType.PATH)) {
                        if (!sawRecompute) log("native path temporarily absent on descent at " + guest.position());
                        sawRecompute = true;
                    }
                }
                check(!heard("没法安全走到指定格") && age < 400, "arrival failed at " + guest.position());
                if (!heard("熟客到店！")) return false;
                if (doorway) {
                    check(crossedDoor && descended, "walk through open door and down spruce steps");
                    log("crossed door and stairs; airborne path gap=" + sawRecompute);
                }
                check(moves > 5, "walked to counter");
                check(deal.getUses() == 1 && owner.getInventory().countItem(Items.EMERALD) == 1, "arrival is not payment");
                log("customer reached village path at " + guest.position() + ", moving ticks=" + moves);
                aim(owner, site.road.above());
            }
            case 6 -> {
                if (age == 12) {
                    // Let momentum settle. At the edge the villager's heels may still rest on the higher grass.
                    var road = site.road;
                    double drop = road.getY() - guest.getY();
                    check(guest.onGround() && guest.getBlockX() == road.getX() && guest.getBlockZ() == road.getZ()
                            && (drop == 1.0/16 || drop == 0 && !level.noCollision(guest, guest.getBoundingBox().move(0, -.01, 0)))
                            && level.getBlockState(road.below()).is(Blocks.DIRT_PATH),
                            "must stand on the selected path tile: " + guest.position());
                    log("settled at " + guest.position());
                    photo("village-arrival");
                }
                if (age < 24) return false;
                collect(owner, 1);
                beginTrade(owner);
            }
            case 7 -> {
                if (age == 14) photo("village-regular");
                if (age < 25) return false;
                pay(owner, 2);
                command(owner, "shop status");
            }
            case 8 -> {
                if (age == 16) photo("village-receipt");
                if (age < 30) return false;
                check(heard("成交 2 笔") && VisitStage.heardReturnVisit()
                        && stock.countItem(deal.getCostA().getItem()) == 3, "sales, visit and reserve");
                command(owner, "shop close");
                command(owner, "wish offer");
            }
            case 9 -> {
                if (age == 15) photo("village-opening");
                if (age < 25) return false;
                check(heard("开张那天 · 第 1 天") && heard(" × " + deal.getCostA().getCount() + "，付给我们 1 颗绿宝石")
                        && heard("大肥鱼的愿望 · 第一颗绿宝石"), "wish remembers first buyer and receipt");
                log("PASS village: native residents, unmodified offers, dirt path arrival, two real sales, reserve 3");
                return true;
            }
            case 99 -> {
                if (age == 15) photo("village-failure");
                check(age < 22, "village invitation refused; see client feedback");
                return false;
            }
        }
        since = tick;
        phase++;
        return false;
    }

    private List<Villager> residents(ServerLevel level) {
        return level.getEntities(EntityType.VILLAGER, new AABB(village).inflate(56), v -> v.isAlive() && !v.isBaby());
    }

    private boolean select(ServerLevel level) {
        for (var v : residents(level)) {
            if (!idle(v) || meetingPlace(v) == null) continue;
            var offer = v.getOffers().stream().filter(o -> o.getUses() == 0 && o.getResult().is(Items.EMERALD)
                    && o.getResult().getCount() == 1 && o.getCostB().isEmpty() && o.getItemCostA().components().alwaysMatches()
                    && o.getCostA().getComponentsPatch().isEmpty()).findFirst().orElse(null);
            if (offer == null) continue;
            if (doorway) {
                var road = new BlockPos(145, 126, -534);
                site = new Site(road, road.east(), road.north(2));
                check(level.getBlockState(road.below()).is(Blocks.DIRT_PATH) && clear(level, road)
                        && clear(level, site.chest) && clear(level, site.player), "seeded doorstep: road "
                        + clear(level, road) + ", chest " + clear(level, site.chest) + ", owner " + clear(level, site.player));
                guest = v;
                deal = offer;
                return true;
            }
            var pos = v.blockPosition();
            for (var foot : BlockPos.betweenClosed(pos.offset(-9,-2,-9), pos.offset(9,2,9))) {
                if (foot.distSqr(pos) < 36 || foot.distSqr(pos) > 100 || !level.getBlockState(foot.below()).is(Blocks.DIRT_PATH)
                        || !clear(level, foot)) continue;
                for (var back : Direction.Plane.HORIZONTAL) {
                    var chest = foot.relative(back.getClockWise());
                    var player = foot.relative(back, 2);
                    if (pos.distSqr(player) <= pos.distSqr(foot) || !clear(level, chest)
                            || !clear(level, player) || !clear(level, foot.relative(back))) continue;
                    var path = v.getNavigation().createPath(foot.immutable(), 0);
                    if (path == null || !path.canReach() || !foot.equals(path.getEndNode().asBlockPos())) continue;
                    site = new Site(foot.immutable(), chest, player);
                    guest = v;
                    deal = offer;
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean idle(Villager v) {
        return v.getBrain().isActive(Activity.IDLE) && v.onGround() && !v.isTrading() && v.getNavigation().isDone()
                && !v.getBrain().hasMemoryValue(MemoryModuleType.WALK_TARGET)
                && !v.getBrain().hasMemoryValue(MemoryModuleType.PATH);
    }

    private static BlockPos meetingPlace(Villager v) {
        var foot = v.blockPosition();
        var level = (ServerLevel)v.level();
        if (level.getBlockState(foot).is(Blocks.DIRT_PATH)) foot = foot.above();
        for (var d : Direction.Plane.HORIZONTAL)
            if (clear(level, foot.relative(d))) return foot.relative(d);
        return null;
    }

    private static boolean clear(ServerLevel level, BlockPos feet) {
        var floor = level.getBlockState(feet.below());
        return level.isPositionEntityTicking(feet) && level.isEmptyBlock(feet) && level.isEmptyBlock(feet.above())
                && (floor.isFaceSturdy(level, feet.below(), Direction.UP) || floor.is(Blocks.DIRT_PATH));
    }

    private static void move(ServerPlayer owner, BlockPos feet) {
        owner.teleportTo(feet.getX()+.5, feet.getY(), feet.getZ()+.5);
    }

    private void collect(ServerPlayer owner, int slot) {
        aim(owner, site.chest);
        check(owner.openMenu(stock).isPresent() && owner.containerMenu.stillValid(owner), "reachable stock");
        owner.containerMenu.clicked(slot, 0, ClickType.QUICK_MOVE, owner);
        owner.closeContainer();
    }

    private void beginTrade(ServerPlayer owner) {
        aim(owner, guest.blockPosition().above());
        check(owner.hasLineOfSight(guest) && owner.distanceTo(guest) < owner.entityInteractionRange(), "face to face");
        owner.interactOn(guest, InteractionHand.MAIN_HAND);
        check(owner.containerMenu instanceof MerchantMenu, "native village trade menu");
        var menu = (MerchantMenu)owner.containerMenu;
        int index = menu.getOffers().indexOf(deal);
        check(index >= 0, "same offer");
        menu.setSelectionHint(index);
        menu.tryMoveItems(index);
        menu.broadcastChanges();
        check(menu.getSlot(2).getItem().is(Items.EMERALD), "real result");
    }

    private void pay(ServerPlayer owner, int count) {
        owner.containerMenu.clicked(2, 0, ClickType.QUICK_MOVE, owner);
        owner.closeContainer();
        check(deal.getUses() == count && owner.getInventory().countItem(Items.EMERALD) == count, "native payment");
    }
}
