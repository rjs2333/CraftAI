package longlong.worksite;

import java.util.Arrays;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlastFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.HitResult;
import static longlong.worksite.SkillNotebookData.*;

/** One manual crosshair observation. A null side selects the actual hit; otherwise follow a learned relative face. */
final class SkillNotebookTarget {
    private SkillNotebookTarget() {}

    // Outline clipping must not load a missing chunk or obtain container data along the ray.
    private record Geometry(ServerLevel level) implements BlockGetter {
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public BlockState getBlockState(BlockPos pos) {
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            return chunk == null ? Blocks.BARRIER.defaultBlockState() : chunk.getBlockState(pos);
        }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
    }

    static Reading aimed(ServerPlayer player, Task task, String expectedBlock, String side) {
        var level = player.serverLevel();
        var eye = player.getEyePosition();
        var ray = player.getViewVector(1).scale(Math.min(6, player.blockInteractionRange()));
        var hit = new Geometry(level).clip(new ClipContext(eye, eye.add(ray), ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK || hit.isInside()) return null;
        var end = hit.getLocation();
        if (ProjectileUtil.getEntityHitResult(player, eye, end, player.getBoundingBox().expandTowards(ray).inflate(1),
                entity -> entity.isPickable() && !entity.isSpectator(), eye.distanceToSqr(end)) != null) return null;
        var pos = hit.getBlockPos();
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null || level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)
                || !player.mayInteract(level, pos) || !player.canInteractWithBlock(pos, 0)) return null;
        var state = chunk.getBlockState(pos);
        String block = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        if (expectedBlock != null && !expectedBlock.equals(block)) return null;
        var site = new Site(level.dimension().location().toString(), pos.asLong());
        if (!Policy.registryId(block) || !Policy.registryId(site.dimension())) return null;
        var direction = hit.getDirection();
        if (task == Task.TRIM) return layout(site, state, direction, side, task,
                () -> adjacent(player, pos.relative(direction)));
        var tile = chunk.getBlockEntities().get(pos);
        if (tile == null || tile.isRemoved() || tile.getLevel() != level || !pos.equals(tile.getBlockPos())
                || tile.getBlockState() != state) return null;
        if (task == Task.LABEL) {
            if (!(OrdinaryDeliveryApi.chestAt(level, pos) instanceof BaseContainerBlockEntity box)
                    || !Observer.LockMetadata.unlocked(box)
                    || state.is(Blocks.CHEST) && ChestBlock.isChestBlockedAt(level, pos)) return null;
            return layout(site, state, direction, side, task, () -> adjacent(player, pos.relative(direction)));
        }
        if (block.startsWith("mekanism:") && task != Task.FUEL) {
            var id = player.getUUID();
            var live = MekanismMachineSidesApi.readVisible(level, pos, block, id, id);
            return mekanism(site, live, direction.getSerializedName(), side, task);
        }
        return furnace(site, tile, direction, side, task);
    }

    // Vanilla: left and right as seen by someone looking at the front (at the high end for stairs).
    private static Face orient(Site site, String block, Direction front, Direction hit, String side, String mode) {
        if (!front.getAxis().isHorizontal()) return null;
        if (side == null) {
            if (hit == front) side = "front";
            else if (hit == front.getOpposite()) side = "back";
            else if (hit == front.getClockWise()) side = "left";
            else if (hit == front.getCounterClockWise()) side = "right";
            else side = hit == Direction.UP ? "top" : "bottom";
        }
        var world = switch (side) {
            case "front" -> front;
            case "back" -> front.getOpposite();
            case "left" -> front.getClockWise();
            case "right" -> front.getCounterClockWise();
            case "top" -> Direction.UP;
            case "bottom" -> Direction.DOWN;
            default -> throw new IllegalArgumentException(side);
        };
        return new Face(block, site, front.getSerializedName(), side, world.getSerializedName(), mode);
    }

    static Reading furnace(Site site, BlockEntity tile, Direction hit, String side, Task task) {
        if (!(tile instanceof AbstractFurnaceBlockEntity furnace) || !Observer.LockMetadata.unlocked(furnace)) return null;
        var state = tile.getBlockState();
        if (!(state.is(Blocks.FURNACE) && tile.getClass() == FurnaceBlockEntity.class
                || state.is(Blocks.SMOKER) && tile.getClass() == SmokerBlockEntity.class
                || state.is(Blocks.BLAST_FURNACE) && tile.getClass() == BlastFurnaceBlockEntity.class)) return null;
        String block = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        var face = orient(site, block, state.getValue(AbstractFurnaceBlock.FACING), hit, side, "");
        var world = Direction.byName(face.direction());
        // The lower face also exposes slot 1 for bucket handling. It is NOT a fuel inlet.
        var slots = furnace.getSlotsForFace(world);
        String mode;
        if (world == Direction.UP && Arrays.equals(slots, new int[]{0})) mode = "ingredient";
        else if (world == Direction.DOWN && Arrays.equals(slots, new int[]{2, 1})) mode = "result";
        else if (world.getAxis().isHorizontal() && Arrays.equals(slots, new int[]{1})) mode = "fuel";
        else return null;
        return new Reading(new Face(block, site, face.front(), face.side(), face.direction(), mode),
                task.accepts(block, mode) ? Access.READY : Access.BLOCKED);
    }

    static Reading mekanism(Site site, MekanismMachineSidesApi.MekanismMachineSidesObservation live,
                             String hit, String side, Task task) {
        if (!"observed".equals(live.status()) || !live.block().startsWith("mekanism:")
                || task != Task.INPUT && task != Task.OUTPUT) return null;
        for (var row : live.faces()) {
            if (side == null ? !row.direction().equals(hit) : !row.relative().equals(side)) continue;
            for (var item : row.channels()) {
                if (!item.resource().equals("item")) continue;
                String mode = item.mode();
                boolean input = task == Task.INPUT;
                var permission = input ? item.input() : item.output();
                if ("disabled_by_machine".equals(item.native_side())) mode = "disabled";
                else if (!"enabled".equals(item.native_side())
                        || !"allowed".equals(permission) && !"blocked".equals(permission)) return null;
                var face = new Face(live.block(), site, live.facing(), row.relative(), row.direction(), mode);
                return new Reading(face, task.accepts(live.block(), mode) && "allowed".equals(permission)
                        ? Access.READY : Access.BLOCKED);
            }
        }
        return null;
    }

    static Reading layout(Site site, BlockState state, Direction hit, String side, Task task, Supplier<BlockState> outside) {
        String block = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        Direction front;
        String mode;
        if (task == Task.TRIM && state.getBlock() instanceof StairBlock
                && state.getValue(StairBlock.SHAPE) == StairsShape.STRAIGHT) {
            front = state.getValue(StairBlock.FACING);
            mode = state.getValue(StairBlock.HALF) == Half.TOP ? "inverted" : "upright";
        } else if (task == Task.LABEL && (state.is(Blocks.CHEST) || state.is(Blocks.BARREL))) {
            front = state.getValue(state.is(Blocks.CHEST) ? ChestBlock.FACING : BarrelBlock.FACING);
            mode = "space";
        } else return null;
        if (!task.accepts(block, mode)) return null;
        var face = orient(site, block, front, hit, side, mode);
        if (face == null) return null;
        // An adjacent cell is a separate observation: first ask the owner to sight that face.
        if (!hit.getSerializedName().equals(face.direction())) return new Reading(face, Access.AIM);
        var next = outside.get();
        if (next == null) return null;
        if (next.isAir()) return new Reading(face, Access.READY);
        return new Reading(new Face(block, site, face.front(), face.side(), face.direction(), "occupied"), Access.BLOCKED);
    }

    private static BlockState adjacent(ServerPlayer player, BlockPos next) {
        var level = player.serverLevel();
        var chunk = level.getChunkSource().getChunkNow(next.getX() >> 4, next.getZ() >> 4);
        if (chunk == null || level.isOutsideBuildHeight(next) || !level.getWorldBorder().isWithinBounds(next)
                || !player.mayInteract(level, next) || !player.canInteractWithBlock(next, 0)) return null;
        return chunk.getBlockState(next);
    }
}
