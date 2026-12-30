package longlong.worksite;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import static net.minecraft.world.entity.ai.memory.MemoryModuleType.PATH;
import static net.minecraft.world.entity.ai.memory.MemoryModuleType.WALK_TARGET;

/** A single native ground route. Do not displace a villager's own walk or reissue a lost target. */
final class ShopVisitsPath {
    final Villager guest;
    final BlockPos stop;
    private final WalkTarget target;
    private Path path;
    private int descentTicks;
    private boolean resumed;

    private ShopVisitsPath(Villager guest, BlockPos stop, Path path) {
        this.guest = guest;
        this.stop = stop;
        this.path = path;
        target = new WalkTarget(stop, Villager.SPEED_MODIFIER, 0);
        // As in MoveToTargetSink, the actual PATH lets InteractWithDoor handle wooden doors.
        // Both memories are temporary; while present they also prevent a second idle walk.
        var brain = guest.getBrain();
        brain.setMemoryWithExpiry(WALK_TARGET, target, ShopVisits.MAX_WALK + ShopVisits.MAX_WAIT);
        brain.setMemoryWithExpiry(PATH, path, ShopVisits.MAX_WALK + ShopVisits.MAX_WAIT);
    }

    static boolean standingRoom(ServerPlayer owner, BlockPos stop) {
        var level = owner.serverLevel();
        var ground = stop.below();
        if (!level.isInWorldBounds(stop.above()) || !level.isPositionEntityTicking(stop)
                || !level.getWorldBorder().isWithinBounds(stop) || !level.mayInteract(owner, ground)
                || !level.mayInteract(owner, stop)) return false;
        var floor = level.getBlockState(ground);
        return (floor.isFaceSturdy(level, ground, Direction.UP) || floor.is(Blocks.DIRT_PATH))
                && level.getBlockState(stop).isAir() && level.getBlockState(stop.above()).isAir();
    }

    static boolean idle(Villager guest) {
        var brain = guest.getBrain();
        return guest.onGround() && guest.getNavigation().isDone()
                && !brain.hasMemoryValue(WALK_TARGET) && !brain.hasMemoryValue(PATH);
    }

    static ShopVisitsPath start(Villager guest, BlockPos stop) {
        var path = walk(guest, stop);
        return path == null ? null : new ShopVisitsPath(guest, stop, path);
    }

    private static Path walk(Villager guest, BlockPos stop) {
        var nav = guest.getNavigation();
        var path = nav.createPath(stop, 0);
        if (!safeRoute(guest, path, stop) || !nav.moveTo(path, Villager.SPEED_MODIFIER)) return null;
        // moveTo can trim a path. A partial path or a different floor isn't a visit.
        if (!reaches(path, stop)) {
            nav.stop();
            return null;
        }
        return path;
    }

    static boolean reaches(Path path, BlockPos stop) {
        if (path == null || !path.canReach() || path.isDone() || path.getNodeCount() > 48
                || !stop.equals(path.getTarget()) || !stop.equals(path.getEndNode().asBlockPos())) return false;
        for (int i = 0; i < path.getNodeCount(); i++) {
            var node = path.getNode(i);
            if (node.type != PathType.WALKABLE && node.type != PathType.WALKABLE_DOOR
                    && node.type != PathType.DOOR_OPEN) return false;
            if (i > 0 && Math.abs(node.y - path.getNode(i - 1).y) > 1) return false;
        }
        return true;
    }

    private static boolean safeStep(Villager guest, BlockPos pos) {
        var level = (ServerLevel) guest.level();
        if (!level.isPositionEntityTicking(pos) || !level.getWorldBorder().isWithinBounds(pos)
                || !guest.isWithinRestriction(pos)) return false;
        // Node.type is a snapshot. Check the live floor again before walking onto it.
        return switch (WalkNodeEvaluator.getPathTypeStatic(guest, pos)) {
            case WALKABLE -> level.getBlockState(pos.above()).isAir();
            case DOOR_WOOD_CLOSED, DOOR_OPEN -> level.getBlockState(pos).is(BlockTags.MOB_INTERACTABLE_DOORS);
            default -> false;
        };
    }

    private static boolean safeRoute(Villager guest, Path path, BlockPos stop) {
        if (!reaches(path, stop)) return false;
        for (int i = 0; i < path.getNodeCount(); i++)
            if (!safeStep(guest, path.getNodePos(i))) return false;
        return true;
    }

    boolean intact() {
        var brain = guest.getBrain();
        if (!brain.isMemoryValue(WALK_TARGET, target) || !brain.isMemoryValue(PATH, path)) return false;
        var nav = guest.getNavigation();
        var current = nav.getPath();
        if (current != path) {
            if (current == null) {
                // Closing a door can trigger recomputePath mid-step. Ground navigation clears
                // its path first, then cannot create one until the villager lands.
                if (resumed || nav.isStuck() || path.isDone() || !stop.equals(nav.getTargetPos())) return false;
                if (!guest.onGround()) {
                    int next = path.getNextNodeIndex();
                    if (guest.getDeltaMovement().y >= 0 || path.getNode(Math.max(0, next - 2)).y <= path.getNode(next).y)
                        return false;
                    return ++descentTicks <= 6 && clearAhead();
                }
                if (descentTicks == 0) return false;
                resumed = true;
                current = walk(guest, stop);
                if (current == null) return false;
            } else if (!safeRoute(guest, current, stop)) return false;
            descentTicks = 0;
            path = current;
            brain.setMemoryWithExpiry(PATH, path, brain.getTimeUntilExpiry(WALK_TARGET));
        }
        return clearAhead() && (!path.isDone() || onLanding());
    }

    private boolean clearAhead() {
        for (int i = path.getNextNodeIndex(); i < Math.min(path.getNodeCount(), path.getNextNodeIndex() + 2); i++)
            if (!safeStep(guest, path.getNodePos(i))) return false;
        return true;
    }

    boolean atCounter() {
        return path.isDone() && guest.onGround() && onLanding();
    }

    private boolean onLanding() {
        // Navigation targets the air block above a village path. Feet rest one pixel below that cell.
        var feet = guest.blockPosition();
        return stop.equals(feet) || stop.below().equals(feet) && guest.level().getBlockState(feet).is(Blocks.DIRT_PATH)
                && Math.abs(guest.getY() - (stop.getY() - 1.0 / 16)) < 1.0e-4;
    }

    void release() {
        var brain = guest.getBrain();
        var nav = guest.getNavigation();
        boolean ours = brain.isMemoryValue(WALK_TARGET, target);
        boolean samePath = brain.isMemoryValue(PATH, path);
        if (nav.getPath() == path || ours && samePath && stop.equals(nav.getTargetPos())) nav.stop();
        if (ours) brain.eraseMemory(WALK_TARGET);
        if (samePath) brain.eraseMemory(PATH);
    }
}
