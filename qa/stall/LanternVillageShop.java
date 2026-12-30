package ourscraft.trial;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import static ourscraft.trial.Trial.check;

/** The back wall of the naturally generated cartographer's house in Trial seed 42814. */
final class LanternVillageShop {
    static final BlockPos GOODS = new BlockPos(147, 128, -524);
    static final BlockPos TILL = GOODS.west(4);
    static final BlockPos BENCH = GOODS.west();
    static final BlockPos ROAD = BENCH.south(3).below();

    private LanternVillageShop() {}

    static void prepare(ServerLevel level) {
        check(level.getBlockState(GOODS.east().north(3)).is(Blocks.CARTOGRAPHY_TABLE)
                && level.getBlockState(GOODS).is(Blocks.STRIPPED_SPRUCE_LOG)
                && level.getBlockState(TILL).is(Blocks.STRIPPED_SPRUCE_LOG)
                && level.getBlockState(BENCH).is(Blocks.STRIPPED_SPRUCE_LOG)
                && level.getBlockState(GOODS.east().above()).is(Blocks.GLASS_PANE),
                "expected the original snow village shop wall and job site");
        // A service hatch, not a new entrance. Leave the original chest, job site and front door alone.
        for (int x = 146; x <= 148; x++)
            level.setBlockAndUpdate(new BlockPos(x, 129, -524), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(TILL.above(), Blocks.AIR.defaultBlockState());
        var chest = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH);
        level.setBlockAndUpdate(GOODS, chest);
        level.setBlockAndUpdate(TILL, chest);
        level.setBlockAndUpdate(BENCH, Blocks.CRAFTING_TABLE.defaultBlockState());
        for (int x = 141; x <= 149; x++) {
            var post = new BlockPos(x, 128, -522);
            for (int i = 0; i <= 1; i++)
                level.setBlockAndUpdate(post.below().north(i), Blocks.SPRUCE_PLANKS.defaultBlockState());
            if (x == 141 || x == 149) {
                level.setBlockAndUpdate(post, Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState());
                for (int h = 1; h <= 2; h++)
                    level.setBlockAndUpdate(post.above(h), Blocks.SPRUCE_FENCE.defaultBlockState());
            }
            var awning = x == 143 || x == 147 ? Blocks.WHITE_WOOL : Blocks.RED_WOOL;
            level.setBlockAndUpdate(post.above(3), awning.defaultBlockState());
            level.setBlockAndUpdate(post.above(4), Blocks.SNOW.defaultBlockState());
            if (x == 142 || x == 148)
                level.setBlockAndUpdate(post.above(2), Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
        }
        for (int x : new int[]{142, 145}) {
            var window = new BlockPos(x, 129, -524);
            level.setBlockAndUpdate(window, Blocks.SHROOMLIGHT.defaultBlockState());
            level.setBlockAndUpdate(window.south(), Blocks.ORANGE_STAINED_GLASS_PANE.defaultBlockState());
        }
        var board = new BlockPos(145, 130, -523);
        level.setBlockAndUpdate(board, Blocks.SPRUCE_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, Direction.SOUTH));
        var sign = (SignBlockEntity)level.getBlockEntity(board);
        sign.setText(sign.getFrontText().setColor(DyeColor.WHITE).setHasGlowingText(true)
                .setMessage(1, Component.literal("松雪小铺"))
                .setMessage(2, Component.literal("纸 · 绿宝石")), true);
        var chimney = new BlockPos(142, 134, -526);
        level.setBlockAndUpdate(chimney, Blocks.BRICKS.defaultBlockState());
        level.setBlockAndUpdate(chimney.above(), Blocks.CAMPFIRE.defaultBlockState());
        level.setBlockAndUpdate(chimney.above(2), Blocks.BRICK_SLAB.defaultBlockState());
        path(level);
    }

    private static void path(ServerLevel level) {
        // The eastern edge belongs to /base road. No torches or ready-made light sources on the strip.
        for (int i = 0; i <= 6; i++) {
            var tile = ROAD.south(i);
            for (int w = 0; w < 3; w++) {
                var p = tile.west(w);
                var block = w == 0 ? Blocks.STONE_BRICKS : (i + w) % 3 == 0 ? Blocks.COBBLESTONE : Blocks.ANDESITE;
                level.setBlockAndUpdate(p, block.defaultBlockState());
                level.setBlockAndUpdate(p.above(), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(p.above(2), Blocks.AIR.defaultBlockState());
            }
            for (var edge : new BlockPos[]{tile.west(3), tile.east()}) {
                level.setBlockAndUpdate(edge, Blocks.SNOW_BLOCK.defaultBlockState());
                if (i < 3) {
                    level.setBlockAndUpdate(edge.above(), Blocks.SPRUCE_LEAVES.defaultBlockState()
                            .setValue(LeavesBlock.PERSISTENT, true));
                    level.setBlockAndUpdate(edge.above(2), Blocks.SNOW.defaultBlockState());
                }
            }
        }
        // Join the flat lane to the rising hillside without cutting a trench across the village.
        var step = Blocks.SPRUCE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH);
        for (int i = 0; i <= 2; i++) {
            for (int x = 143; x <= 146; x++) {
                var p = new BlockPos(x, 127 + i, -514 + i);
                level.setBlockAndUpdate(p, i == 0 ? Blocks.STONE_BRICKS.defaultBlockState() : step);
                level.setBlockAndUpdate(p.above(), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(p.above(2), Blocks.AIR.defaultBlockState());
            }
        }
    }
}
