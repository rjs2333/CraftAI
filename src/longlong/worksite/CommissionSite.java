package longlong.worksite;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;

import static longlong.worksite.CommissionBook.*;

/** Read-only observations on the owner's server thread. Neither a path search nor a grant to build. */
final class CommissionSite {
    private CommissionSite() {}

    record Aim(Villager villager, BlockPos block) {}
    record Survey(String issue, int low, int torches) {
        static Survey unavailable(String reason) { return new Survey(reason, -1, -1); }
    }

    // A nearer entity or block wins, even if it isn't a valid resident. Never select a neighbour behind it.
    static Aim aim(ServerPlayer player) {
        var level = player.serverLevel();
        var eyes = player.getEyePosition();
        double reach = Math.min(6, Math.max(player.entityInteractionRange(), player.blockInteractionRange()));
        var ray = player.getViewVector(1).scale(reach);
        var end = eyes.add(ray);
        var bounds = new AABB(eyes, end).inflate(.01);
        for (int x = (int) Math.floor(bounds.minX) >> 4; x <= (int) Math.floor(bounds.maxX) >> 4; x++)
            for (int z = (int) Math.floor(bounds.minZ) >> 4; z <= (int) Math.floor(bounds.maxZ) >> 4; z++)
                if (level.getChunkSource().getChunkNow(x, z) == null) return new Aim(null, null);
        var block = level.clip(new ClipContext(eyes, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        if (block.getType() != HitResult.Type.MISS) end = block.getLocation();
        var hit = ProjectileUtil.getEntityHitResult(player, eyes, end, player.getBoundingBox().expandTowards(ray).inflate(1),
                e -> e.isPickable() && !e.isSpectator(), eyes.distanceToSqr(end));
        if (hit != null) {
            if (hit.getEntity() instanceof Villager v && v.getType() == EntityType.VILLAGER
                    && eyes.distanceTo(hit.getLocation()) <= player.entityInteractionRange()
                    && BaseOperations.ticking(level, v.blockPosition()) && v.isAlive() && !v.isBaby()
                    && !v.isTrading() && !v.isSleeping() && !v.getBrain().isActive(Activity.PANIC))
                return new Aim(v, null);
            return new Aim(null, null);
        }
        return new Aim(null, block.getType() == HitResult.Type.BLOCK && eyes.distanceTo(end) <= player.blockInteractionRange()
                ? block.getBlockPos() : null);
    }

    static Resident resident(ServerPlayer owner, Villager v, Place place) {
        var book = ShopBook.existing(owner);
        boolean regular = book != null && book.totals(v.getUUID()).returning();
        var job = BuiltInRegistries.VILLAGER_PROFESSION.getKey(v.getVillagerData().getProfession());
        return new Resident(job.toString(), regular, place);
    }

    static boolean near(BaseBook b, BlockPos pos) {
        for (int i = 0; i <= 6; i++)
            if (b.tile(i).distSqr(pos) <= 25 && Math.abs(b.road.getY() - pos.getY()) <= 2) return true;
        return false;
    }

    static Spot spot(ServerLevel level, BaseBook b, Villager v) {
        if (!near(b, v.blockPosition())) return null;
        var brain = v.getBrain();
        var home = remembered(level, b, v, brain.getMemory(MemoryModuleType.HOME).orElse(null), Place.HOME);
        if (home != null) return home;
        var work = remembered(level, b, v, brain.getMemory(MemoryModuleType.JOB_SITE).orElse(null), Place.WORK);
        if (work != null) return work;
        var floor = v.getOnPos();
        if (!near(b, floor) || !BaseOperations.ticking(level, floor)) return null;
        // A stationary resident need not have taken a movement tick. Check the surface under its feet.
        var support = level.getBlockState(floor).getCollisionShape(level, floor);
        if (support.isEmpty() || Math.abs(v.getY() - (floor.getY() + support.max(Direction.Axis.Y))) > .125) return null;
        return new Spot(Place.MEETING, floor, blockId(level, floor));
    }

    private static Spot remembered(ServerLevel level, BaseBook b, Villager v, GlobalPos memory, Place kind) {
        if (memory == null || !memory.dimension().equals(level.dimension())) return null;
        var pos = memory.pos();
        if (!near(b, pos) || pos.distSqr(v.blockPosition()) > 16 || !BaseOperations.ticking(level, pos)) return null;
        var poi = PoiTypes.forState(level.getBlockState(pos));
        if (poi.isEmpty() || !(kind == Place.HOME ? poi.get().is(PoiTypes.HOME)
                : v.getVillagerData().getProfession().heldJobSite().test(poi.get()))) return null;
        return new Spot(kind, pos, blockId(level, pos));
    }

    private static String blockId(ServerLevel level, BlockPos pos) {
        return BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString();
    }

    static boolean originalSpot(ServerLevel level, BaseBook b, Spot spot) {
        return near(b, spot.pos()) && BaseOperations.ticking(level, spot.pos())
                && spot.block().equals(blockId(level, spot.pos()));
    }

    static boolean canLeave(ServerLevel level, BaseBook b, Order order, Aim aim) {
        var pos = order.spot().pos();
        return pos.equals(aim.block()) && originalSpot(level, b, order.spot())
                && level.getEntities(EntityType.VILLAGER, new AABB(pos).expandTowards(0, 1, 0),
                        other -> other.isAlive() && !order.villager().equals(other.getUUID())).isEmpty();
    }

    static void mark(ServerPlayer player, BaseBook b, Spot spot) {
        VillageRoad.mark(player, b);
        var pos = spot.pos();
        if (originalSpot(player.serverLevel(), b, spot))
            player.serverLevel().sendParticles(player, ParticleTypes.NOTE, false,
                    pos.getX() + .5, pos.getY() + 1.2, pos.getZ() + .5, 4, .06, .18, .06, 0);
    }

    // VillageRoad.preview is a write (it pauses the shop and resets the grant). Inspect without calling it.
    static Survey survey(ServerPlayer player, BaseBook b, boolean before) {
        if (b == null || b.grant == null || b.goods == null || b.till == null) return Survey.unavailable("shop");
        if (!b.dimension.equals(BaseOperations.dimension(player))) return Survey.unavailable("away");
        if (b.road == null) return Survey.unavailable("road");
        if (before && (b.lampMask != 0 || b.inspected)) return Survey.unavailable("spent");
        if (!b.tile(3).closerToCenterThan(player.position(), 16)) return Survey.unavailable("far");
        var level = player.serverLevel();
        if (!BaseOperations.inYard(b, b.till) || !BaseOperations.ticking(level, b.goods)
                || !BaseOperations.ticking(level, b.till)) return Survey.unavailable("asleep");
        var goods = BaseOperations.box(level, player, b.goods, b.grant);
        if (goods == null || BaseOperations.box(level, player, b.till, b.grant) == null)
            return Survey.unavailable("boxes");
        int low = 15;
        for (int i = 0; i <= 6; i++) {
            var tile = b.tile(i);
            if (!BaseOperations.inYard(b, tile) || !BaseOperations.ticking(level, tile)) return Survey.unavailable("asleep");
            if (!level.getWorldBorder().isWithinBounds(tile) || level.isOutsideBuildHeight(tile)
                    || level.isOutsideBuildHeight(tile.above(2)) || !level.mayInteract(player, tile.above()))
                return Survey.unavailable("blocked");
            var floor = level.getBlockState(tile);
            var feet = level.getBlockState(tile.above());
            boolean lamp = i % 3 == 0 && (b.lampMask & (1 << (i / 3))) != 0;
            if (!before && i % 3 == 0 && !lamp && feet.is(Blocks.TORCH)) return Survey.unavailable("manual");
            if (floor.hasBlockEntity() || floor.canBeReplaced() || !floor.isFaceSturdy(level, tile, Direction.UP)
                    || !floor.getFluidState().isEmpty() || !level.getBlockState(tile.above(2)).isAir()
                    || (lamp ? !feet.is(Blocks.TORCH) : !feet.isAir())) return Survey.unavailable("blocked");
            low = Math.min(low, level.getBrightness(LightLayer.BLOCK, tile.above()));
        }
        if (before && low >= 8) return Survey.unavailable("bright");
        if (!before && b.lampMask == 7 && !VillageRoad.ready(level, b)) return Survey.unavailable("notlit");
        return new Survey(null, low, BaseStock.count(goods, Items.TORCH));
    }
}
