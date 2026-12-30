package longlong.worksite;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;

/** Three standing torches on a seven-block walking route. No replacement or repair by inference. */
final class VillageRoad {
    private VillageRoad() {}

    static boolean preview(ServerPlayer owner, BaseBook b, BlockPos start, Direction along) {
        var level = owner.serverLevel();
        for (int i = 0; i <= 6; i++) {
            BlockPos tile = start.relative(along, i);
            if (b.annex != null && b.annex.crosses(tile)) return false;
            if (!BaseOperations.inYard(b, tile) || !walkable(level, tile)
                    || !level.mayInteract(owner, tile.above()) || !level.getBlockState(tile.above()).isAir()) return false;
        }
        b.pause();
        b.road = start;
        b.along = along;
        b.lampMask = 0;
        b.roadMade = 0;
        b.siteVersion++;
        b.roadReceipts.clear();
        b.inspected = false;
        mark(owner, b);
        return true;
    }

    static void mark(ServerPlayer owner, BaseBook b) {
        for (int i = 0; i <= 6; i++) {
            var tile = b.tile(i);
            boolean lamp = i % 3 == 0;
            owner.serverLevel().sendParticles(owner, lamp ? ParticleTypes.END_ROD : ParticleTypes.HAPPY_VILLAGER,
                    false, tile.getX() + .5, tile.getY() + 1.3, tile.getZ() + .5,
                    lamp ? 10 : 3, .06, .15, .06, .01);
        }
    }

    private static boolean walkable(ServerLevel level, BlockPos tile) {
        if (!BaseOperations.ticking(level, tile) || !level.getWorldBorder().isWithinBounds(tile)
                || level.isOutsideBuildHeight(tile.above(2))) return false;
        var floor = level.getBlockState(tile);
        return !floor.hasBlockEntity() && !floor.canBeReplaced() && floor.isFaceSturdy(level, tile, Direction.UP)
                && floor.getFluidState().isEmpty() && level.getBlockState(tile.above(2)).isAir();
    }

    static boolean ready(ServerLevel level, BaseBook b) {
        if (b.road == null) return false;
        for (int i = 0; i <= 6; i++) {
            BlockPos tile = b.tile(i);
            if (!walkable(level, tile)) return false;
            var light = level.getBlockState(tile.above());
            if (i % 3 == 0 ? !light.is(Blocks.TORCH) : !light.isAir()) return false;
            if (level.getBrightness(LightLayer.BLOCK, tile.above()) < 8) return false;
        }
        return true;
    }

    static String work(ServerPlayer owner, ServerLevel level, BaseBook b, Container box) {
        BlockPos target = null;
        int bit = 0;
        for (int i = 0; i <= 6; i++) {
            BlockPos tile = b.tile(i);
            if (!BaseOperations.ticking(level, tile)) return "asleep";
            if (!walkable(level, tile)) return "roadblocked";
            var state = level.getBlockState(tile.above());
            int mask = 1 << (i / 3);
            if (i % 3 != 0) {
                if (!state.isAir()) return "roadblocked";
            } else if ((b.lampMask & mask) != 0) {
                // The one placement grant is spent even if someone subsequently breaks the lamp.
                if (!state.is(Blocks.TORCH)) return "roadblocked";
            } else if (!state.isAir()) {
                return "roadblocked";
            } else if (target == null) {
                target = tile;
                bit = mask;
            }
        }
        if (target == null) return "inspect";
        String result = BasePlacement.place(owner, level, b, box, target.above(), Direction.UP, Blocks.TORCH);
        if (result.equals("material")) return BaseWorkshop.craft(owner, b, level, box, Items.TORCH, true);
        if (!result.equals("placed")) return result;
        b.lampMask |= bit;
        b.record(BaseOperations.day(level), "lamp", "minecraft:torch", 1, 0, "");
        return b.lampMask == 7 ? "inspect" : "lit";
    }
}
