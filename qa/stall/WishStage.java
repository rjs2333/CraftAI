package ourscraft.trial;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import static ourscraft.trial.Trial.*;

final class WishStage implements Stage {
    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) throws Exception {
        var level = player.serverLevel();
        var wall = origin.north(3).above();
        switch (tick) {
            case 0 -> {
                command(player, "wish offer");
                command(player, "wish later");
                command(player, "wish accept");
                check(attempt(player, "wish check") == 0, "no frame yet");
            }
            case 12 -> {
                check(heard("工具匠买走了铁锭 × 4，付给我们 1 颗绿宝石") && heard("展示框"),
                        "the wish recalls the actual first sale, even with the stall closed");
                workshop(level, wall.below(), Direction.SOUTH);
                var frame = new ItemFrame(level, wall.south(), Direction.SOUTH);
                check(frame.survives(), "display has backing");
                check(level.addFreshEntity(frame), "placed frame");
                frame.setItem(new ItemStack(Items.IRON_INGOT));
                check(attempt(player, "wish check") == 0, "wrong display item");
                frame.setItem(new ItemStack(Items.EMERALD));
                aim(player, wall);
            }
            case 17 -> freshChat();
            case 21 -> {
                command(player, "wish check");
                check(attempt(player, "wish check") == 0, "no duplicate completion");
                command(player, "wish status");
            }
            case 36 -> {
                String key = "craftai.command.wish.not_accepted";
                String notAccepted = Component.translatable(key).getString();
                check(!notAccepted.isBlank() && !notAccepted.equals(key), "missing translation: " + key);
                check(heard("一间小店的开头") && heard("这页在第 1 天就实现啦") && !heard(notAccepted),
                        "duplicate checks recall completion, not a request to accept the same wish again");
                photo("first-emerald");
            }
            case 48 -> {
                command(player, "wish choose wool");
                check(attempt(player, "wish pass frame") == 0, "old frame link must not dismiss wool");
                command(player, "wish accept");
                command(player, "wish move");
                var colors = java.util.List.of(Blocks.WHITE_WOOL, Blocks.ORANGE_WOOL, Blocks.MAGENTA_WOOL,
                        Blocks.LIGHT_BLUE_WOOL, Blocks.YELLOW_WOOL, Blocks.LIME_WOOL, Blocks.PINK_WOOL,
                        Blocks.GRAY_WOOL, Blocks.LIGHT_GRAY_WOOL, Blocks.CYAN_WOOL, Blocks.PURPLE_WOOL,
                        Blocks.BLUE_WOOL, Blocks.BROWN_WOOL, Blocks.GREEN_WOOL, Blocks.RED_WOOL, Blocks.BLACK_WOOL);
                var start = origin.west(2).south(4);
                for (int n = 0; n < 15; n++)
                    level.setBlockAndUpdate(start.east(n % 4).above(n / 4), colors.get(n).defaultBlockState());
                aim(player, start.east(2).above(2));
                check(attempt(player, "wish check") == 0, "15 colours don't complete");
                level.setBlockAndUpdate(start.east(3).above(3), Blocks.BLACK_WOOL.defaultBlockState());
                command(player, "wish check");
                player.teleportTo(origin.getX(), origin.getY(), origin.getZ() - .5);
                player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,
                        new net.minecraft.world.phys.Vec3(origin.getX(), origin.getY() + 2, origin.getZ() + 4));
            }
            case 55 -> freshChat();
            case 63 -> command(player, "wish status");
            case 72 -> {
                check(heard("十六色，一种也没落下"), "16 colour wish confirmed");
                check(heard("已经翻到另一页"), "stale action explained");
                photo("wish-rainbow");
            }
            case 84 -> {
                command(player, "wish choose bee");
                command(player, "wish pass");
                command(player, "wish list");
                player.serverLevel().getServer().saveEverything(false, true, true);
                var path = level.getServer().getWorldPath(LevelResource.ROOT).resolve("data/ourscraft_wishes_" + player.getUUID()+".dat");
                var saved = NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap()).getCompound("data");
                check(saved.getCompound("frame").getString("state").equals("done"), "frame saved");
                check(saved.getCompound("wool").getString("state").equals("done"), "rainbow saved");
                check(saved.getCompound("bee").getString("state").equals("declined"), "no more prompts for declined wish");
                log("disk wishes: frame + wool completed, bee declined");
            }
            default -> {}
        }
        return tick == 105;
    }
}
