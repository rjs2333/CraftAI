package ourscraft.trial;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import static ourscraft.trial.Trial.*;

/** Only the scenery and camera are staged. All notebook changes go through the player's real dispatcher. */
final class SkillStage implements Stage {
    private int step, next;
    private String receipt;

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) throws Exception {
        check(tick < 590, "skill stage timeout at step " + step);
        if (tick < next) return false;
        if (receipt != null && !heard(receipt)) {
            check(tick < next + 60, "missing skill chat: " + receipt);
            return false;
        }
        receipt = null;
        next = tick + 9;
        var level = player.serverLevel();
        var camera = origin.offset(-8, 0, 6);
        var first = camera.east(4).north();
        var second = camera.east(4).south();
        var smoker = camera.east(2).south(3);
        var raised = camera.north(4).above(3);
        var stairs = origin.offset(-8, 0, -5);
        var south = Blocks.FURNACE.defaultBlockState().setValue(AbstractFurnaceBlock.FACING, Direction.SOUTH);
        var west = south.setValue(AbstractFurnaceBlock.FACING, Direction.WEST);
        var upright = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH);
        switch (step++) {
            case 0 -> {
                workshop(level, camera.east(9), Direction.WEST);
                for (var pos : List.of(first, second, smoker, raised, stairs, second.west()))
                    check(level.isEmptyBlock(pos), "skill test area must be empty");
                level.setBlockAndUpdate(first, south);
                level.setBlockAndUpdate(second, west);
                level.setBlockAndUpdate(smoker, Blocks.SMOKER.defaultBlockState());
                level.setBlockAndUpdate(raised, south);
                level.setBlockAndUpdate(stairs, upright);
                stand(player, camera);
                log("skill scene: two furnaces facing south and west, smoker, raised furnace and oak stairs");
            }
            case 1 -> {
                sight(player, first, Direction.WEST);
                reject(player, "skill teach output short");
                receipt = "实际设置为燃料槽，不能据此学会取货";
            }
            case 2 -> {
                sight(player, first, Direction.WEST);
                command(player, "skill teach fuel service");
                receipt = "习惯在左侧（西）添燃料，因为要方便检修";
            }
            case 3 -> {
                sight(player, second, Direction.WEST); // The new front, not the learned face.
                command(player, "skill review 1");
                receipt = "现场读数：燃料槽";
            }
            case 4 -> {
                check(heard("正面：南 → 西") && heard("左侧对应的方位：西 → 北"), "live rotation and native slot");
                photo("skill-rotation");
                log("skill rotation: west hit on south-facing furnace -> north recommendation on west-facing furnace");
                next = tick + 16;
            }
            case 5 -> {
                sight(player, smoker, Direction.NORTH);
                reject(player, "skill review 1");
                level.setBlockAndUpdate(second.west(), Blocks.STONE.defaultBlockState());
                aim(player, second);
                check(player.pick(5, 1, false) instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                                && hit.getBlockPos().equals(second.west()),
                        "test wall actually occludes the second furnace");
                reject(player, "skill review 1");
                level.removeBlock(second.west(), false);
                receipt = "没能核实这页对应的 minecraft:furnace";
            }
            case 6 -> {
                sight(player, second, Direction.WEST);
                command(player, "skill counter 1 留给小推车");
                reject(player, "skill review 1");
                command(player, "skill show 1");
                receipt = "原因：留给小推车";
            }
            case 7 -> {
                check(heard("这里不照搬：虽然左侧（北）读数相符"), "personal exception overrides a valid port");
                var pages = saved(player);
                check(pages.size() == 1, "only successful teaching created a page");
                var row = pages.getCompound(0);
                var exceptions = row.getList("exceptions", Tag.TAG_COMPOUND);
                check(row.getBoolean("rotated") && row.getString("side").equals("left")
                        && row.getLong("pos") == first.asLong() && exceptions.size() == 1
                        && exceptions.getCompound(0).getLong("pos") == second.asLong(), "persisted example and counterexample");
                log("skill disk: verified left-side habit, exactly one exception at second furnace");
                command(player, "skill restore 1 1");
                sight(player, second, Direction.WEST);
                command(player, "skill review 1");
                stand(player, first.east(3));
                receipt = skillText("restored", 1);
            }
            case 8 -> {
                sight(player, first, Direction.EAST);
                command(player, "skill revise 1 short");
                stand(player, camera);
                receipt = "习惯在右侧（东）添燃料，因为要缩短线路";
            }
            case 9 -> {
                sight(player, second, Direction.WEST);
                command(player, "skill review 1");
                receipt = "右侧对应的方位：东 → 南";
            }
            case 10 -> {
                photo("skill-revision");
                next = tick + 15;
            }
            case 11 -> stand(player, raised.above());
            case 12 -> {
                sight(player, raised, Direction.UP);
                command(player, "skill teach input short");
                stand(player, raised.below(3));
                receipt = "习惯在顶面（上）进料";
            }
            case 13 -> {
                sight(player, raised, Direction.DOWN);
                command(player, "skill teach output sort");
                stand(player, camera);
                receipt = "习惯在底面（下）取货";
            }
            case 14 -> {
                sight(player, second, Direction.WEST);
                command(player, "skill review 2");
                command(player, "skill review 3");
                receipt = "现场读数：成品槽";
            }
            case 15 -> {
                check(heard("现场读数：原料槽"), "ingredient inlet verified independently");
                stand(player, stairs.south(3));
                log("skill furnace: wrong slot, wrong model and occlusion rejected; input and output verified");
            }
            case 16 -> {
                sight(player, stairs, Direction.SOUTH);
                command(player, "skill teach trim style");
                receipt = "给檐饰留位";
            }
            case 17 -> {
                // Change a real property of the same block type at the same position.
                level.setBlockAndUpdate(stairs, upright.setValue(StairBlock.HALF, Half.TOP));
                sight(player, stairs, Direction.SOUTH);
                reject(player, "skill review 4");
                receipt = "现场是倒放楼梯";
            }
            case 18 -> {
                check(heard(conflict("front", "south", "upright", "inverted", "trim", 4)),
                        "live geometry changes prevent stale recommendations");
                photo("skill-conflict");
                next = tick + 15;
            }
            case 19 -> {
                check(level.getBlockState(first) == south && level.getBlockState(second) == west
                        && level.getBlockState(raised) == south, "furnace settings and orientations unchanged");
                for (var pos : List.of(first, second, raised, smoker))
                    check(level.getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity tile && tile.isEmpty(),
                            "no machine contents changed");
                for (int i = 1; i <= 4; i++) command(player, "skill forget " + i);
                reject(player, "skill show 1");
                receipt = "找不到第 1 页";
            }
            case 20 -> {
                check(heard("已忘记第 4 页") && saved(player).isEmpty(), "forget cleared all four saved lessons");
                stand(player, camera);
                sight(player, first, Direction.WEST);
                command(player, "skill teach fuel 给检修工具留一格");
                stand(player, origin);
                for (var pos : List.of(first, second, raised, smoker, stairs))
                    check(level.removeBlock(pos, false), "remove only skill scenery");
                log("PASS skill commands, two rotation directions, counterexample, storage, revision, live conflict and forget");
                return true;
            }
            default -> throw new AssertionError("invalid skill step");
        }
        return false;
    }

    static String skillText(String key, Object... args) {
        String id = "craftai.command.skill." + key;
        String text = Component.translatable(id, args).getString();
        check(!text.isBlank() && !text.equals(id), "missing skill translation: " + id);
        return text;
    }

    static String conflict(String side, String direction, String taught, String live, String task, int page) {
        return skillText("conflict", skillText("side." + side), skillText("direction." + direction),
                skillText("mode." + taught), skillText("mode." + live), skillText("task." + task), page);
    }

    private static void stand(ServerPlayer player, BlockPos feet) {
        player.teleportTo(feet.getX() + .5, feet.getY(), feet.getZ() + .5);
    }

    private static void sight(ServerPlayer player, BlockPos target, Direction face) {
        aim(player, target);
        check(player.pick(5, 1, false) instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().equals(target) && hit.getDirection() == face, "crosshair must hit " + face);
    }

    private static void reject(ServerPlayer player, String sub) throws Exception {
        check(attempt(player, sub) == 0, "unexpected success: " + sub);
        log("skill refused " + sub);
    }

    private static ListTag saved(ServerPlayer player) throws Exception {
        var server = player.serverLevel().getServer();
        server.saveEverything(false, true, true);
        var file = server.getWorldPath(LevelResource.ROOT).resolve("data/craftai_skill_" + player.getUUID() + ".dat");
        var data = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data");
        check(data.contains("pages", Tag.TAG_LIST), "missing saved notebook");
        return data.getList("pages", Tag.TAG_COMPOUND);
    }
}
