package longlong.worksite;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import longlong.worksite.BlueprintReview.Mark;
import longlong.worksite.BlueprintReview.Obstacle;
import longlong.worksite.BlueprintReview.Reading;
import static longlong.worksite.BuildRelayPlan.*;

/** Loaded, owner-selected plot. The ground is not part of the editable volume. */
final class BuildRelaySite implements BuildRelayGame.Board {
    private static final Map<BlockState, Paint> COLORS = new IdentityHashMap<>();
    static {
        for (var paint : Paint.values()) COLORS.put(block(paint).defaultBlockState(), paint);
    }

    static Block block(Paint paint) {
        return switch (paint) {
            case STONE -> Blocks.STONE;
            case COBBLESTONE -> Blocks.COBBLESTONE;
            case STONE_BRICKS -> Blocks.STONE_BRICKS;
            case BRICKS -> Blocks.BRICKS;
            case QUARTZ_BLOCK -> Blocks.QUARTZ_BLOCK;
            case GLASS -> Blocks.GLASS;
            case SEA_LANTERN -> Blocks.SEA_LANTERN;
            case OAK_PLANKS -> Blocks.OAK_PLANKS;
            case BIRCH_PLANKS -> Blocks.BIRCH_PLANKS;
            case SPRUCE_PLANKS -> Blocks.SPRUCE_PLANKS;
            case WHITE_WOOL -> Blocks.WHITE_WOOL;
            case WHITE_CONCRETE -> Blocks.WHITE_CONCRETE;
            case CYAN_CONCRETE -> Blocks.CYAN_CONCRETE;
            case LIGHT_BLUE_CONCRETE -> Blocks.LIGHT_BLUE_CONCRETE;
            case ORANGE_CONCRETE -> Blocks.ORANGE_CONCRETE;
            case LIME_CONCRETE -> Blocks.LIME_CONCRETE;
            case PINK_CONCRETE -> Blocks.PINK_CONCRETE;
        };
    }

    static Paint paint(BlockState state) { return COLORS.get(state); }

    final ServerPlayer owner;
    final ServerLevel level;
    final BlockPos center;
    final GameType mode;
    long edits;
    private Cell placing;
    private Paint expected;
    private boolean witnessed;

    private BuildRelaySite(ServerPlayer owner, BlockPos center) {
        this.owner = owner;
        this.level = owner.serverLevel();
        this.center = center;
        this.mode = owner.gameMode.getGameModeForPlayer();
    }

    static BuildRelaySite select(ServerPlayer owner) {
        var floor = OrdinaryDeliveryApi.aimed(owner);
        if (floor == null) return null;
        var site = new BuildRelaySite(owner, floor.above());
        var base = site.read(floor);
        if (!soil(base) && paint(base) == null) return null;
        for (var p : BlockPos.betweenClosed(site.center.offset(-RADIUS, 0, -RADIUS),
                site.center.offset(RADIUS, HEIGHT - 1, RADIUS))) {
            if (site.read(p) != Blocks.AIR.defaultBlockState()) return null;
        }
        return site;
    }

    // Unlike the original game, a read-only survey must be able to show an occupied selection.
    static BuildRelaySite blueprint(ServerPlayer owner) {
        var level = owner.serverLevel();
        var eye = owner.getEyePosition();
        var end = eye.add(owner.getViewVector(1).scale(Math.min(6, owner.blockInteractionRange())));
        var from = BlockPos.containing(Math.min(eye.x, end.x) - 1, eye.y, Math.min(eye.z, end.z) - 1);
        var to = BlockPos.containing(Math.max(eye.x, end.x) + 1, eye.y, Math.max(eye.z, end.z) + 1);
        for (int x = from.getX() >> 4; x <= to.getX() >> 4; x++)
            for (int z = from.getZ() >> 4; z <= to.getZ() >> 4; z++)
                if (level.getChunkSource().getChunkNow(x, z) == null) return null;
        var floor = OrdinaryDeliveryApi.aimed(owner);
        if (floor == null || !owner.canInteractWithBlock(floor, 0)) return null;
        return new BuildRelaySite(owner, floor.above());
    }

    BlockState floor() { return read(center.below()); }

    int floorState() {
        var base = floor();
        return soil(base) || paint(base) != null ? Block.getId(base) : -1;
    }

    private boolean loaded(BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    // Only identify the two vanilla holder types. Never inspect their state, NBT or contents.
    static Mark holder(BlockEntity entity) {
        if (entity.getClass() == ChestBlockEntity.class && entity.getType() == BlockEntityType.CHEST
                || entity.getClass() == ShulkerBoxBlockEntity.class && entity.getType() == BlockEntityType.SHULKER_BOX)
            return Mark.TEMPORARY;
        return Mark.RESTRICTED;
    }

    Reading survey(Cell cell, Paint expected) {
        var pos = absolute(cell);
        if (!permitted(pos)) return new Reading(-1, Mark.RESTRICTED);
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return new Reading(-1, Mark.UNKNOWN);
        var entity = chunk.getBlockEntities().get(pos);
        if (entity != null) return new Reading(-1, holder(entity));
        var actual = chunk.getBlockState(pos);
        if (actual.hasBlockEntity()) return new Reading(-1, Mark.RESTRICTED);
        int id = Block.getId(actual);
        if (actual != Blocks.AIR.defaultBlockState()) {
            if (expected != null && paint(actual) == expected) return new Reading(id, Mark.PRESENT);
            return new Reading(id, Mark.WRONG, new Obstacle("here", actual.getBlock().getDescriptionId()));
        }
        if (expected == null) return new Reading(id, Mark.CLEAR);
        var obstacle = obstruction(pos, false);
        if (obstacle == null) return new Reading(id, Mark.OPEN);
        for (var face : Direction.values())
            if (!loaded(pos.relative(face))) return new Reading(id, Mark.UNKNOWN);
        return new Reading(id, Mark.BLOCKED, obstacle);
    }

    boolean nearby() {
        return owner.serverLevel() == level && owner.gameMode.getGameModeForPlayer() == mode
                && owner.distanceToSqr(Vec3.atCenterOf(center)) <= 16 * 16;
    }

    Cell relative(BlockPos pos) {
        return new Cell(pos.getX() - center.getX(), pos.getY() - center.getY(), pos.getZ() - center.getZ());
    }

    BlockPos absolute(Cell cell) { return center.offset(cell.x(), cell.y(), cell.z()); }

    private boolean permitted(BlockPos p) {
        return level.isInWorldBounds(p) && level.getWorldBorder().isWithinBounds(p) && level.mayInteract(owner, p);
    }

    private BlockState read(BlockPos p) {
        if (!permitted(p)) return null;
        var chunk = level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4);
        if (chunk == null || chunk.getBlockEntities().containsKey(p)) return null;
        return chunk.getBlockState(p);
    }

    private static boolean soil(BlockState state) {
        return state == Blocks.GRASS_BLOCK.defaultBlockState() || state == Blocks.DIRT.defaultBlockState();
    }

    static Obstacle neighbour(Direction face, BlockState adjacent) {
        if (adjacent == Blocks.AIR.defaultBlockState() || paint(adjacent) != null
                || face == Direction.DOWN && soil(adjacent)) return null;
        return new Obstacle(face.getSerializedName(), adjacent == null || adjacent.hasBlockEntity()
                ? null : adjacent.getBlock().getDescriptionId());
    }

    // Also avoid supporting/breaking attachments, falling blocks, fluids or machines next door.
    private Obstacle obstruction(BlockPos p, boolean removing) {
        for (var face : Direction.values()) {
            var blocked = neighbour(face, read(p.relative(face)));
            if (blocked != null) return blocked;
        }
        var box = new AABB(p);
        var hit = new ArrayList<Entity>(1);
        level.getEntities(EntityTypeTest.forClass(Entity.class), removing ? box.inflate(0.125).expandTowards(0, 1, 0) : box,
                e -> true, hit, 1);
        return hit.isEmpty() ? null : new Obstacle("entity", null);
    }

    private boolean clear(BlockPos p, boolean removing) { return obstruction(p, removing) == null; }

    @Override public boolean free(Cell cell) {
        var pos = absolute(cell);
        return cell.inside() && read(pos) == Blocks.AIR.defaultBlockState() && clear(pos, false);
    }

    @Override public boolean same(Cell cell, Paint paint) {
        return cell.inside() && read(absolute(cell)) == block(paint).defaultBlockState();
    }

    boolean occupied(Cell cell) {
        return read(absolute(cell)) != Blocks.AIR.defaultBlockState();
    }

    private boolean canWrite() {
        return mode == GameType.CREATIVE && owner.isCreative() && BuildRelay.live(this);
    }

    boolean ownPlacement(Cell cell, Paint paint) {
        if (!cell.equals(placing) || witnessed || paint != expected) return false;
        witnessed = true;
        return true;
    }

    @Override public boolean place(Cell cell, Paint paint) {
        if (!canWrite() || !free(cell)) return false;
        var pos = absolute(cell);
        var stack = new ItemStack(block(paint));
        if (!owner.mayUseItemAt(pos, Direction.UP, stack)) return false;
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        var context = new BlockPlaceContext(owner, InteractionHand.MAIN_HAND, stack, hit);
        // An independent creative stack, not the player's held item. NeoForge takes the
        // snapshot, posts EntityPlaceEvent and restores the original air on cancellation.
        placing = cell;
        expected = paint;
        witnessed = false;
        try {
            return context.getClickedPos().equals(pos) && CommonHooks.onPlaceItemIntoWorld(context).consumesAction()
                    && witnessed && same(cell, paint);
        } finally {
            placing = null;
        }
    }

    @Override public boolean erase(Cell cell, Paint paint) {
        var pos = absolute(cell);
        if (!canWrite() || !same(cell, paint) || !clear(pos, true)) return false;
        long before = edits;
        var event = CommonHooks.fireBlockBreak(level, mode, owner, pos, block(paint).defaultBlockState());
        if (event.isCanceled() || before != edits || !canWrite() || !same(cell, paint) || !clear(pos, true)) return false;
        return level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS)
                && read(pos) == Blocks.AIR.defaultBlockState();
    }

}
