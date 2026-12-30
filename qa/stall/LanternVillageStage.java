package ourscraft.trial;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import static ourscraft.trial.LanternVillageShop.*;
import static ourscraft.trial.Trial.*;

/** One ordinary survival owner, one native paper bid. Only the scenery and initial supplies are fixtures. */
final class LanternVillageStage extends LanternVillageRun {
    private int phase, since;
    private boolean portrait;

    LanternVillageStage() { super(ROAD); }

    @Override public boolean tick(ServerPlayer owner, BlockPos spawn, Villager unused, int tick) throws Exception {
        var level = owner.serverLevel();
        int age = tick - since;
        check(tick < 2700 && owner.isAlive(), "snow village stalled on phase " + phase);
        switch (phase) {
            case 0 -> enterVillage(owner, unused);
            case 1 -> {
                if (!prepareVillage(level, tick, age)) return false;
                level.setDayTime(11900);
                view(owner, new BlockPos(153, 128, -515), new Vec3(143.5, 130.9, -523), 53, false);
            }
            case 2 -> {
                if (age == 48) photo("lantern-dusk");
                if (age < 65) return false;
                level.setDayTime(24000 + 2700);
                view(owner, GOODS.south(2), Vec3.atCenterOf(GOODS.above()), 52, false);
            }
            case 3 -> {
                // Wait for an adult to claim the existing workstation and come within sight of the hatch.
                if (age < 40 || age % 5 != 0) return false;
                if (!select(owner)) {
                    if (age % 300 == 0) log("waiting for native paper bid: " + level.getEntities(EntityType.VILLAGER,
                            new AABB(GOODS).inflate(40), v -> v.getVillagerData().getProfession() == VillagerProfession.CARTOGRAPHER)
                            .stream().map(Villager::position).toList());
                    check(age < 1850, "no native paper buyer in reach of cartographer window");
                    return false;
                }
                authorize(owner);
                markRoad(owner);
                view(owner, GOODS.south(2), guest.getEyePosition().add(0, -.27, 0), 49, false);
            }
            case 4 -> {
                if (age < 15 || !atWindow(owner, guest)) return false;
                if (!portrait) {
                    owner.lookAt(EntityAnchorArgument.Anchor.EYES, guest.getEyePosition().add(0, -.27, 0));
                    photo("lantern-customer");
                    portrait = true;
                    since = tick;
                    return false;
                }
                // Depart before the next normal 40-tick shift check, while this bid is actually available.
                if (owner.getServer().getTickCount() % 40 != 39) return false;
                openAndLeave(owner);
            }
            case 5 -> {
                if (observeShift(owner, tick)) level.setDayTime(24000 + 11800);
                if (age == 45) photo("lantern-away");
                if (age < 215 || !sold || lamps != 3) {
                    check(age < 550, "away shift incomplete: sale=" + sold + ", lamps=" + lamps);
                    return false;
                }
                verify(level);
                check(attempt(owner, "base inspect") == 0, "cannot sign off remotely");
                level.setDayTime(24000 + 13200);
                view(owner, new BlockPos(142, 131, -510), new Vec3(145.5, 129.55, -521.5), 58, false);
            }
            case 6 -> {
                if (age == 45) photo("lantern-home");
                if (age < 65) return false;
                view(owner, new BlockPos(149, 128, -514), new Vec3(144.5, 130, -522), 70, false);
                showChat();
            }
            case 7 -> {
                if (age < 16) return false;
                verify(level);
                command(owner, "base inspect");
                command(owner, "base ledger");
            }
            case 8 -> {
                if (age == 22) {
                    check(heard("钱箱收到 1 颗绿宝石") && heard("为村路做了") && heard("七格通行"),
                            "live sale, craft and inspection receipts");
                    photo("lantern-ledger");
                }
                if (age < 40) return false;
                log("PASS natural snow village: one native sale, reserve 3, crafted 4, placed 3, inspected at home");
                return true;
            }
        }
        phase++;
        since = tick;
        return false;
    }
}

/** Shared snow village fixture and live observations. Each story owns its own clock and commands. */
abstract class LanternVillageRun implements Stage {
    final BlockPos road;
    Villager guest;
    int price, lamps;
    boolean sold;
    private MerchantOffer deal;
    private Container stock, cash;

    LanternVillageRun(BlockPos road) { this.road = road; }

    static void enterVillage(ServerPlayer owner, Villager unused) {
        var level = owner.serverLevel();
        check(!owner.hasPermissions(2) && !owner.isCreative() && unused == null, "natural survival fixture");
        // Same locator as VillageStage. Let the player load the village before touching the house.
        var loc = level.findNearestMapStructure(StructureTags.VILLAGE, new BlockPos(7, 79, -6), 60, false);
        check(loc != null && loc.getX() == 160 && loc.getZ() == -528, "expected Trial snow village");
        level.setWeatherParameters(5000, 0, false, false);
        level.setDayTime(3500);
        move(owner, new BlockPos(loc.getX(), 126, loc.getZ()));
    }

    boolean prepareVillage(ServerLevel level, int tick, int age) {
        if (age < 150 || age % 25 != 0 || !level.isPositionEntityTicking(GOODS)
                || !level.isPositionEntityTicking(road.south(6)))
            return false;
        // As in VillageStage, let residents claim jobs during work hours, before the first sunset.
        var cartographers = level.getEntities(EntityType.VILLAGER, new AABB(GOODS).inflate(56),
                v -> v.isAlive() && !v.isBaby() && v.getVillagerData().getProfession() == VillagerProfession.CARTOGRAPHER);
        if (cartographers.isEmpty()) {
            check(age < 1200, "no resident claimed the village cartography table");
            return false;
        }
        log("natural cartographer at " + cartographers.getFirst().position() + " before sunset, tick " + tick);
        check(level.getBiome(GOODS).is(Biomes.SNOWY_PLAINS), "snowy plains at the counter");
        prepare(level);
        check(lights(level) == 0, "an unlit road");
        log("snow village: natural cartography house, window " + GOODS.toShortString()
                + ", seven unlit pavers south from " + road.toShortString());
        return true;
    }

    void openAndLeave(ServerPlayer owner) throws Exception {
        check(deal.getUses() == 0 && cash.isEmpty() && lights(owner.serverLevel()) == 0, "opening stock only");
        command(owner, "base open 1");
        leaveForRidge(owner);
    }

    static void leaveForRidge(ServerPlayer owner) {
        view(owner, new BlockPos(138, 133, -504), new Vec3(139.5, 130, -523.5), 46, true);
        log("owner away at " + owner.position() + "; offer unused, till empty");
    }

    void verifyUnspent(ServerPlayer owner) {
        check(deal.getUses() == 0 && cash.isEmpty() && owner.getInventory().countItem(Items.EMERALD) == 0
                && stock.countItem(Items.PAPER) == price + 3 && stock.countItem(Items.COAL) == 1
                && stock.countItem(Items.STICK) == 1 && stock.countItem(Items.TORCH) == 0
                && lights(owner.serverLevel()) == 0, "reserved shift must not sell, craft or light before departure");
    }

    boolean bidReady(ServerPlayer owner) {
        return atWindow(owner, guest) && owner.serverLevel().isPositionEntityTicking(guest.blockPosition())
                && guest.getOffers().contains(deal) && !deal.isOutOfStock() && deal.getCostA().getCount() == price;
    }

    /** Returns true only on the tick where the original bid and both inventories confirm payment. */
    boolean observeShift(ServerPlayer owner, int tick) {
        var level = owner.serverLevel();
        check(!GOODS.closerToCenterThan(owner.position(), 16), "owner away from counter");
        int now = lights(level);
        if (now != lamps) {
            check(now == lamps + 1, "one new torch at a time");
            log("lamp " + now + " while owner away, tick " + tick);
            lamps = now;
        }
        if (!sold && !cash.isEmpty()) {
            check(guest.getOffers().contains(deal) && deal.getUses() == 1 && !guest.isNoAi()
                    && cash.countItem(Items.EMERALD) == 1 && stock.countItem(Items.PAPER) == 3
                    && owner.getInventory().countItem(Items.EMERALD) == 0, "native sale to the till");
            sold = true;
            log("native sale while away: " + price + " paper for 1 emerald; uses=1, reserve=3, tick " + tick);
            return true;
        }
        return false;
    }

    boolean select(ServerPlayer owner) {
        for (var v : owner.serverLevel().getEntities(EntityType.VILLAGER, new AABB(GOODS).inflate(4),
                v -> atWindow(owner, v))) {
            for (var bid : v.getOffers()) {
                if (bid.getUses() != 0 || bid.isOutOfStock() || !bid.getCostA().is(Items.PAPER)
                        || !bid.getCostB().isEmpty() || !bid.getItemCostA().components().alwaysMatches()
                        || !bid.getCostA().getComponentsPatch().isEmpty() || !bid.getResult().is(Items.EMERALD)
                        || bid.getResult().getCount() != 1) continue;
                guest = v;
                deal = bid;
                price = bid.getCostA().getCount();
                log("native cartographer at " + guest.position() + ": " + price + " paper / emerald");
                return true;
            }
        }
        return false;
    }

    static boolean atWindow(ServerPlayer owner, Villager v) {
        var counter = Vec3.atBottomCenterOf(GOODS).add(0, 1.3, 0);
        return v.isAlive() && !v.isBaby() && !v.isTrading() && !v.isSleeping() && !v.isNoAi()
                && v.getVillagerData().getProfession() == VillagerProfession.CARTOGRAPHER
                && v.getEyePosition().distanceToSqr(counter) <= 16 && owner.hasLineOfSight(v)
                && owner.serverLevel().clip(new ClipContext(counter, v.getEyePosition(), ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE, v)).getType() == HitResult.Type.MISS;
    }

    void prepareStock(ServerPlayer owner) {
        var level = owner.serverLevel();
        var chest = (ChestBlockEntity)level.getBlockEntity(GOODS);
        stock = chest;
        cash = (Container)level.getBlockEntity(TILL);
        check(stock.isEmpty() && cash.isEmpty(), "new dedicated chests");
        stock.setItem(0, new ItemStack(Items.PAPER, price + 3));
        stock.setItem(1, new ItemStack(Items.COAL));
        stock.setItem(2, new ItemStack(Items.STICK));
        stock.setItem(3, new ItemStack(Items.PAPER));
        stock.setChanged();
        aim(owner, GOODS);
        check(owner.openMenu(chest).isPresent() && owner.containerMenu.stillValid(owner), "reachable sample");
        owner.containerMenu.clicked(3, 0, ClickType.QUICK_MOVE, owner);
        owner.closeContainer();
        int slot = owner.getInventory().findSlotMatchingItem(new ItemStack(Items.PAPER));
        check(slot >= 0 && slot < 9, "paper in hotbar");
        owner.getInventory().selected = slot;
        aim(owner, GOODS);
    }

    void authorize(ServerPlayer owner) throws Exception {
        prepareStock(owner);
        command(owner, "base goods " + price + " 3");
        move(owner, TILL.south(2));
        aim(owner, TILL);
        command(owner, "base till");
        move(owner, BENCH.south(2));
        aim(owner, BENCH);
        command(owner, "base bench");
    }

    void aimRoad(ServerPlayer owner) {
        var level = owner.serverLevel();
        aim(owner, road);
        check(owner.getDirection() == Direction.SOUTH, "point along the lane");
        for (int i = 0; i <= 6; i++) {
            var tile = road.south(i);
            check(level.isPositionEntityTicking(tile) && level.getBlockState(tile).isFaceSturdy(level, tile, Direction.UP)
                    && level.isEmptyBlock(tile.above()) && level.isEmptyBlock(tile.above(2))
                    && level.mayInteract(owner, tile.above()), "unobstructed standing torch site " + tile.toShortString());
        }
    }

    void markRoad(ServerPlayer owner) throws Exception {
        aimRoad(owner);
        command(owner, "base road");
    }

    private int lights(ServerLevel level) {
        int count = 0;
        for (int i = 0; i <= 6; i += 3)
            if (level.getBlockState(road.south(i).above()).is(Blocks.TORCH)) count++;
        return count;
    }

    void verify(ServerLevel level) {
        check(cash.countItem(Items.EMERALD) == 1 && stock.countItem(Items.PAPER) == 3
                && stock.countItem(Items.COAL) == 0 && stock.countItem(Items.STICK) == 0
                && stock.countItem(Items.TORCH) == 1, "one sale and four torches from real inputs");
        for (int i = 0; i <= 6; i++) {
            var feet = road.south(i).above();
            var block = level.getBlockState(feet);
            check((i % 3 == 0 ? block.is(Blocks.TORCH) : block.isAir()) && level.isEmptyBlock(feet.above())
                    && level.getBrightness(LightLayer.BLOCK, feet) >= 8, "live road tile " + i);
        }
    }

    static void showChat() {
        freshChat();
        var mc = Minecraft.getInstance();
        mc.execute(() -> mc.options.hideGui = false);
    }

    static void move(ServerPlayer owner, BlockPos feet) {
        owner.teleportTo(feet.getX() + .5, feet.getY(), feet.getZ() + .5);
    }

    static void view(ServerPlayer owner, BlockPos feet, Vec3 look, int fov, boolean thirdPerson) {
        move(owner, feet);
        owner.lookAt(EntityAnchorArgument.Anchor.EYES, look);
        var mc = Minecraft.getInstance();
        mc.execute(() -> {
            mc.options.hideGui = true;
            mc.getToasts().clear();
            mc.options.fov().set(fov);
            mc.options.setCameraType(thirdPerson ? CameraType.THIRD_PERSON_BACK : CameraType.FIRST_PERSON);
        });
    }
}
