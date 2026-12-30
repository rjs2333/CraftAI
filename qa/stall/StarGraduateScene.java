package ourscraft.trial;

import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import static ourscraft.trial.Trial.check;
import static ourscraft.trial.Trial.log;

/** An overworld viewing terrace and a 40-block lantern walk, outside MI's native shape. */
final class StarGraduateScene {
    final BlockPos controller, front, home, far;
    private final ServerLevel level;

    StarGraduateScene(ServerPlayer p, BlockPos controller) {
        this.controller = controller;
        level = p.serverLevel();
        front = controller.north(3);
        home = controller.north(9).above(5);
        far = home.north(40);
        // Frame the 15-wide native altar without replacing a template cell or its hatches.
        for (int z = -3; z <= 14; z++) {
            int width = z < 0 ? 9 + z : 9;
            for (int x = -width; x <= width; x++) {
                if ((z >= 0 && Math.abs(x) < 8) || (z == -3 && x == 0)) continue;
                var tile = Math.abs(x) == width ? Blocks.POLISHED_BLACKSTONE_BRICKS
                        : Math.abs(x) == 1 && z < 0 ? Blocks.CUT_COPPER : Blocks.DEEPSLATE_TILES;
                place(controller.offset(x, -1, z), tile);
            }
        }
        for (int z = -3; z <= 42; z++) {
            int width = z <= 2 || z >= 38 ? 5 : 2;
            for (int x = -width; x <= width; x++) {
                if (z < 0 && Math.abs(x) < 3) continue; // Leave the sight line down to the controller open.
                var floor = home.offset(x, -1, -z);
                int radius = Math.abs(x) + Math.abs(z);
                var tile = Math.abs(x) == width ? Blocks.POLISHED_BLACKSTONE_BRICKS
                        : radius == 2 || x == 0 && z % 8 == 0 ? Blocks.OCHRE_FROGLIGHT
                        : Math.abs(x) == 1 ? Blocks.STRIPPED_CHERRY_WOOD : Blocks.DEEPSLATE_TILES;
                place(floor, tile);
            }
        }
        for (int side : new int[]{-1, 1}) {
            for (int z = 4; z <= 36; z += 8) {
                var foot = home.offset(2 * side, 0, -z);
                place(foot, Blocks.DEEPSLATE_TILE_WALL);
                place(foot.above(), Blocks.LANTERN);
            }
            for (int z : new int[]{3, -39}) {
                var base = home.offset(3 * side, 0, z);
                place(base, Blocks.CHISELED_POLISHED_BLACKSTONE);
                place(base.above(), Blocks.OCHRE_FROGLIGHT);
                place(base.above(2), Blocks.DEEPSLATE_TILE_WALL);
                place(base.above(3), Blocks.LANTERN);
            }
            for (int z : new int[]{1, 7, 13}) {
                var lamp = controller.offset(9 * side, 0, z);
                place(lamp, Blocks.POLISHED_BLACKSTONE_BRICKS);
                place(lamp.above(), Blocks.PEARLESCENT_FROGLIGHT);
                place(lamp.above(2), Blocks.SOUL_LANTERN);
            }
            var near = controller.offset(5 * side, 0, -2);
            place(near, Blocks.OCHRE_FROGLIGHT);
            place(near.above(), Blocks.LANTERN);
        }
        level.setDayTime(12200);
        log("starsgraduate terrace overworld=" + home.toShortString() + " far=" + far.toShortString());
    }

    private void place(BlockPos pos, Block block) {
        check(level.isEmptyBlock(pos) && level.setBlockAndUpdate(pos, block.defaultBlockState()),
                "occupied or invalid scenic fixture " + pos.toShortString());
    }

    void move(ServerPlayer p, BlockPos to) {
        check(level == p.serverLevel() && level.isEmptyBlock(to) && level.isEmptyBlock(to.above())
                && !level.isEmptyBlock(to.below()), "unsafe graduation landing");
        p.teleportTo(to.getX() + .5, to.getY(), to.getZ() + .5);
        var focus = to.equals(front) ? controller : controller.south(6).above(2);
        p.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(focus));
        log("starsgraduate QA teleport to " + to.toShortString() + " distanceFromHome="
                + Math.sqrt(home.distSqr(p.blockPosition())));
    }
}
