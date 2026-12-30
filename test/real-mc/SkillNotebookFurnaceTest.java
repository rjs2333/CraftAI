package longlong.worksite;

import com.mojang.brigadier.CommandDispatcher;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.BlastFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.StairsShape;
import static longlong.worksite.SkillNotebookData.*;

/** Vanilla bootstrap and native block entities, without a world, player, or game client. */
public final class SkillNotebookFurnaceTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var a = new Site("minecraft:overworld", BlockPos.ZERO.asLong());
        var b = new Site("minecraft:overworld", BlockPos.ZERO.east(3).asLong());
        var first = new FurnaceBlockEntity(BlockPos.of(a.pos()),
                Blocks.FURNACE.defaultBlockState().setValue(AbstractFurnaceBlock.FACING, Direction.SOUTH));
        var second = new FurnaceBlockEntity(BlockPos.of(b.pos()),
                Blocks.FURNACE.defaultBlockState().setValue(AbstractFurnaceBlock.FACING, Direction.WEST));
        var smoker = new SmokerBlockEntity(BlockPos.of(a.pos()), Blocks.SMOKER.defaultBlockState());
        var blast = new BlastFurnaceBlockEntity(BlockPos.of(a.pos()), Blocks.BLAST_FURNACE.defaultBlockState());
        for (var tile : List.of(first, smoker, blast)) {
            for (var hit : Direction.values()) {
                var input = SkillNotebookTarget.furnace(a, tile, hit, null, Task.INPUT);
                var fuel = SkillNotebookTarget.furnace(a, tile, hit, null, Task.FUEL);
                var output = SkillNotebookTarget.furnace(a, tile, hit, null, Task.OUTPUT);
                assert (input.access() == Access.READY) == (hit == Direction.UP);
                assert (fuel.access() == Access.READY) == hit.getAxis().isHorizontal();
                assert (output.access() == Access.READY) == (hit == Direction.DOWN);
                assert fuel.face().direction().equals(hit.getSerializedName());
            }
            assert tile.isEmpty();
        }
        var book = new SkillNotebookData();
        var demo = SkillNotebookTarget.furnace(a, first, Direction.WEST, null, Task.FUEL);
        var page = book.teach(Task.FUEL, demo, "service");
        assert page.demo().face().side().equals("left");
        var now = SkillNotebookTarget.furnace(b, second, Direction.WEST, "left", Task.FUEL);
        assert now.face().direction().equals("north") && book.review(page, now) == Result.ROTATED;
        assert page.compare(SkillNotebookTarget.furnace(a, smoker, Direction.WEST, "left", Task.FUEL)) == Result.UNKNOWN;
        assert book.counter(book.get(1), now, "aisle");
        assert book.review(book.get(1), now) == Result.EXCEPTION;
        assert book.restore(book.get(1), 1);
        var right = SkillNotebookTarget.furnace(a, first, Direction.EAST, null, Task.FUEL);
        var revised = book.revise(book.get(1), right, "short");
        assert revised.demo().face().side().equals("right") && !revised.rotated();
        var check = SkillNotebookTarget.furnace(b, second, Direction.WEST, "right", Task.FUEL);
        assert check.face().direction().equals("south") && book.review(revised, check) == Result.ROTATED;
        assert first.isEmpty() && second.isEmpty();
        assert book.summary().contains("正面朝西，习惯面朝南") && book.summary().length() <= 180;
        layout(a, b);

        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        dispatcher.register(SkillNotebook.command());
        for (String command : List.of("skill", "skill list", "skill teach fuel service", "skill teach input 方便靠墙布管",
                "skill teach output short", "skill teach label sort", "skill teach trim style", "skill review 1",
                "skill counter 1 留出一条路", "skill revise 1 short", "skill show 1", "skill restore 1 1", "skill forget 1")) {
            var parsed = dispatcher.parse(command, (CommandSourceStack) null);
            assert !parsed.getReader().canRead() && parsed.getContext().getCommand() != null : command;
        }
        System.out.println("PASS skill: six faces of three vanilla furnace types, barrel and stair rotation, clearance and Brigadier syntax");
    }

    private static void layout(Site a, Site b) {
        var book = new SkillNotebookData();
        var barrel = Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.SOUTH);
        var demo = SkillNotebookTarget.layout(a, barrel, Direction.WEST, null, Task.LABEL, Blocks.AIR::defaultBlockState);
        var page = book.teach(Task.LABEL, demo, "sort");
        var west = barrel.setValue(BarrelBlock.FACING, Direction.WEST);
        var hidden = SkillNotebookTarget.layout(b, west, Direction.WEST, "left", Task.LABEL,
                () -> { throw new AssertionError("read behind an unseen face"); });
        assert page.compare(hidden) == Result.AIM && hidden.face().direction().equals("north");
        assert page.compare(SkillNotebookTarget.layout(b, west, Direction.NORTH, "left", Task.LABEL,
                Blocks.AIR::defaultBlockState)) == Result.ROTATED;
        assert page.compare(SkillNotebookTarget.layout(b, west, Direction.NORTH, "left", Task.LABEL,
                Blocks.TORCH::defaultBlockState)) == Result.CONFLICT;
        assert SkillNotebookTarget.layout(b, west, Direction.NORTH, "left", Task.LABEL, () -> null) == null;
        assert SkillNotebookTarget.layout(b, barrel.setValue(BarrelBlock.FACING, Direction.UP), Direction.UP,
                null, Task.LABEL, Blocks.AIR::defaultBlockState) == null;

        var stair = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH);
        var trim = SkillNotebookTarget.layout(a, stair, Direction.EAST, null, Task.TRIM, Blocks.AIR::defaultBlockState);
        var rule = book.teach(Task.TRIM, trim, "style");
        var rotated = stair.setValue(StairBlock.FACING, Direction.WEST);
        assert rule.compare(SkillNotebookTarget.layout(b, rotated, Direction.SOUTH, "right", Task.TRIM,
                Blocks.AIR::defaultBlockState)) == Result.ROTATED;
        assert rule.compare(SkillNotebookTarget.layout(b, rotated.setValue(StairBlock.HALF, Half.TOP), Direction.SOUTH,
                "right", Task.TRIM, Blocks.AIR::defaultBlockState)) == Result.CONFLICT;
        assert SkillNotebookTarget.layout(b, rotated.setValue(StairBlock.SHAPE, StairsShape.INNER_LEFT), Direction.SOUTH,
                "right", Task.TRIM, Blocks.AIR::defaultBlockState) == null;
        var saved = book.save(new net.minecraft.nbt.CompoundTag(), null);
        assert SkillNotebookData.load(saved, null).pages().equals(book.pages());
    }
}
