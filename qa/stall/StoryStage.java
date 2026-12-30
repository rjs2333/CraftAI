package ourscraft.trial;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import static ourscraft.trial.Trial.*;

/** The fixture supplies raw materials and obstacles. The actual shop must craft, place and inspect. */
final class StoryStage implements Stage {
    private int emeralds;

    private static void planks(Container box) {
        box.setItem(8, new ItemStack(Items.OAK_PLANKS, 2));
        box.setChanged();
    }

    @Override public boolean tick(ServerPlayer p, BlockPos start, Villager customer, int tick) throws Exception {
        var level = p.serverLevel();
        var goods = start.north(2);
        var till = start.west(2);
        var bench = start.east(2).north(2);
        var road = start.south(2).below();
        var detour = road.west();
        var stock = (Container)level.getBlockEntity(goods);
        switch (tick) {
            case 0 -> {
                check(p.getServer().getCommands().getDispatcher().execute("ourscraft story",
                        p.createCommandSourceStack()) == 1, "public story alias");
                check(attempt(p, "story start") == 0, "no shop without explicit grants");
                command(p, "story decline");
                check(attempt(p, "story lights") == 0, "a declined promise cannot advance");
                workshop(level, start.north(5), Direction.SOUTH);
                level.setBlockAndUpdate(till, Blocks.BARREL.defaultBlockState());
                level.setBlockAndUpdate(bench, Blocks.CRAFTING_TABLE.defaultBlockState());
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
                emeralds = p.getInventory().countItem(Items.EMERALD);
                aim(p, goods);
                command(p, "base goods 32 3");
                aim(p, till);
                command(p, "base till");
                aim(p, bench);
                command(p, "base bench");
                aim(p, road);
                command(p, "base road");
                level.setBlockAndUpdate(road.south(3).above(), Blocks.GLASS.defaultBlockState());
                planks(stock);
                command(p, "base open 1");
                command(p, "base order 4");
            }
            case 62 -> {
                check(stock.countItem(Items.STICK) == 4, "a real order before the story");
                command(p, "story start");
                check(attempt(p, "story trade") == 0, "must leave home first");
                p.teleportTo(start.getX() + 10.5, start.getY(), start.getZ() + 10.5);
                command(p, "story trade");
                check(attempt(p, "story check") == 0, "the toolsmith did not buy sticks");
                command(p, "story stock");
                check(attempt(p, "story check") == 0, "old delivery rejected after switching");
                command(p, "story retry");
                planks(stock);
                command(p, "base order 8");
            }
            case 123 -> {
                check(stock.countItem(Items.STICK) == 8, "only four of the new eight delivered");
                command(p, "story");
                check(attempt(p, "story check") == 0, "partial delivery is not a full order");
                command(p, "story retry");
                command(p, "story pause");
                planks(stock);
            }
            case 187 -> {
                check(stock.countItem(Items.STICK) == 12, "pausing the story did not pause the shop");
                check(attempt(p, "story check") == 0, "no progress while paused");
                command(p, "story resume");
                check(attempt(p, "story check") == 0, "paused delivery cannot be reused");
                command(p, "story retry");
                planks(stock);
                stock.setItem(9, new ItemStack(Items.TORCH, 3));
                stock.setChanged();
                command(p, "base order 4");
                log("PASS story decline, required departure, failed sale, old and partial orders, pause boundary");
            }
            case 252 -> {
                check(stock.countItem(Items.STICK) == 16, "new order filled");
                command(p, "story check");
                check(attempt(p, "story check") == 0, "cannot finish while away");
                p.teleportTo(start.getX() + .5, start.getY(), start.getZ() + .5);
                check(attempt(p, "base inspect") == 0, "original road obstructed");
                check(attempt(p, "story check") == 0, "no story credit for an unlit road");
                aim(p, detour);
                command(p, "base road");
                command(p, "base open 1");
                command(p, "story retry");
                level.setDayTime(15000);
            }
            case 418 -> {
                check(level.getBlockState(road.south(3).above()).is(Blocks.GLASS), "old obstruction still there");
                check(stock.countItem(Items.TORCH) == 0, "real torch stock consumed");
                for (int i = 0; i <= 6; i += 3)
                    check(level.getBlockState(detour.south(i).above()).is(Blocks.TORCH), "detour lamp " + i);
                command(p, "base inspect");
                level.setBlockAndUpdate(detour.south().above(), Blocks.GLASS.defaultBlockState());
                check(attempt(p, "story check") == 0, "recheck the actual path after inspection");
                level.setBlockAndUpdate(detour.south().above(), Blocks.AIR.defaultBlockState());
                command(p, "story retry");
            }
            case 446 -> {
                freshChat();
                p.teleportTo(start.getX() + 1.5, start.getY(), start.getZ() + 10.5);
                aim(p, goods.above());
                command(p, "story check");
                check(p.getInventory().countItem(Items.EMERALD) == emeralds
                        && ((Container)level.getBlockEntity(till)).isEmpty(), "no invented reward");
            }
            case 470 -> {
                check(heard("这回没交上") && heard("已交 4 / 8") && heard("最后一步没过")
                        && heard("归途的三盏灯 · 满架") && heard("村路已验收 #"), "story and evidence in chat");
                photo("story-home");
                log("PASS stock ending, detour, three real torches, live recheck and no fake reward");
            }
            case 500 -> {
                check(attempt(p, "story check") == 0, "only one ending");
                p.teleportTo(start.getX() + .5, start.getY(), start.getZ() + .5);
                command(p, "story start");
                p.teleportTo(start.getX() + 10.5, start.getY(), start.getZ() + 10.5);
                command(p, "story lights");
                check(attempt(p, "story check") == 0, "previous season lamps do not count");
                command(p, "story decline");
                command(p, "base stop");
                return true;
            }
        }
        return false;
    }
}
