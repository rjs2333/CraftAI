package ourscraft.trial;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.storage.LevelResource;

import static ourscraft.trial.Trial.*;

/** The fixture supplies only creative materials. All machine/chest transfers go through vanilla menu clicks. */
final class FactoryStage implements Stage {
    private ChestBlockEntity box;
    private FurnaceBlockEntity kiln;
    private long sprintStart;
    private int made;

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) throws Exception {
        var level = player.serverLevel();
        var chest = origin.offset(-2, 0, 2);
        var furnace = origin.south(3);
        if (tick > 568 && tick <= 1198) {
            check(level.getBlockEntity(furnace) == kiln, "same sprint furnace throughout");
            var output = kiln.getItem(2);
            var input = kiln.getItem(0);
            long elapsed = level.getGameTime() - sprintStart;
            int expected = Math.min(3, (int)((elapsed - 20) / 200));
            check(output.getCount() == expected && (expected == 0 || output.is(Items.STONE))
                    && input.getCount() == 3 - expected && (expected == 3 || input.is(Items.COBBLESTONE)),
                    "native sprint input/output at elapsed tick " + elapsed);
            if (expected != made) {
                check(expected == made + 1 && elapsed == 20 + 200L * expected, "one smelt per 200 ticks");
                made = expected;
                log("factory: sprint elapsed=" + elapsed + " input=" + input.getCount() + " output=" + made);
            }
        }
        switch (tick) {
            case 0 -> {
                workshop(level, furnace.south(2), net.minecraft.core.Direction.NORTH);
                check(level.isEmptyBlock(chest) && level.isEmptyBlock(chest.above()) && level.isEmptyBlock(furnace),
                        "factory fixture needs three empty cells");
                check(level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState()), "place test chest");
                check(level.setBlockAndUpdate(furnace, Blocks.FURNACE.defaultBlockState()), "place test furnace");
                box = (ChestBlockEntity)level.getBlockEntity(chest);
                kiln = (FurnaceBlockEntity)level.getBlockEntity(furnace);
                check(box != null && kiln != null, "factory block entities");
                aim(player, furnace);
                check(attempt(player, "factory stock") == 0, "reject a furnace as a stock chest");
                openKiln(player);
                supply(player, 0, Items.SAND, 1);
                supply(player, 1, Items.COAL, 1);
                player.closeContainer();
                log("factory: smelting one sand with one coal while testing a separate chest");
            }
            case 8 -> {
                check(kiln.getItem(0).is(Items.SAND) && kiln.getItem(1).isEmpty(), "real fuel consumed");
                openBox(player);
                supply(player, 0, Items.COBBLESTONE, 6);
                player.closeContainer();
                aim(player, chest);
                command(player, "factory stock");
                check(attempt(player, "factory stock") == 0, "no second active target");
                command(player, "factory next");
            }
            case 21 -> {
                aim(player, chest);
                command(player, "factory stock");
            }
            case 27 -> {
                openBox(player);
                click(player, 0, 1);
                check(box.getItem(0).getCount() == 3 && carried(player, Items.COBBLESTONE, 3),
                        "player actually took half of six");
            }
            case 78 -> {
                check(heard("本局已取消") && heard("45 秒能烧出"), "next cancelled and offered the sprint");
                check(heard("只剩 3 块了") && !heard("补货通过"), "shortage alone must not pass");
                check(box.getItem(0).getCount() == 3 && carried(player, Items.COBBLESTONE, 3),
                        "observer left all six pieces alone");
                click(player, 0, 0);
                check(box.getItem(0).getCount() == 6 && player.containerMenu.getCarried().isEmpty(),
                        "player returned the original three");
                player.closeContainer();
            }
            case 114 -> {
                check(heard("6 → 3 → 6，补货通过") && !heard("第 1 块石头出炉了。"), "restock is not production");
                photo("factory-stock");
                log("factory: wrong target and duplicate refused, next cancelled, chest 6 -> 3 -> 6 confirmed");
            }
            case 132 -> {
                aim(player, chest);
                command(player, "factory stock");
                check(level.setBlockAndUpdate(chest.above(), Blocks.SMOOTH_STONE.defaultBlockState()),
                        "obstruct the test chest");
            }
            case 183 -> {
                check(heard("原目标、距离、许可或配方已变"), "obstruction revoked the grant");
                check(level.removeBlock(chest.above(), false), "remove fixture obstruction");
                check(box.getItem(0).getCount() == 6, "revocation preserved stock");
                command(player, "factory cancel");
            }
            case 218 -> {
                String key = "craftai.command.factory.idle";
                String idle = Component.translatable(key).getString();
                check(!idle.isBlank() && !idle.equals(key), "missing translation: " + key);
                check(heard(idle), "removing obstruction did not reactivate the round");
                check(kiln.getItem(0).isEmpty() && kiln.getItem(2).is(Items.GLASS)
                        && kiln.getItem(2).getCount() == 1, "one real glass smelted");
                aim(player, furnace);
                check(attempt(player, "factory sprint") == 0, "hot furnace with old output cannot start sprint");
                command(player, "factory jam");
            }
            case 228 -> {
                openKiln(player);
                supply(player, 0, Items.COBBLESTONE, 1);
            }
            case 266 -> {
                var menu = (FurnaceMenu)player.containerMenu;
                check(menu.isLit() && menu.getBurnProgress() == 0 && kiln.getItem(0).is(Items.COBBLESTONE)
                        && kiln.getItem(2).is(Items.GLASS), "burning but blocked by incompatible output");
                check(heard("堵住了，进度没动") && !heard("第 1 块石头出炉了。"), "stall alone is not a pass");
                photo("factory-jam");
                log("factory: lit furnace, input cobblestone, output glass, progress zero; stall acknowledged");
            }
            case 283 -> {
                collect(player, 2, Items.GLASS, 1);
                check(kiln.getItem(2).isEmpty() && kiln.getItem(0).getCount() == 1, "cleared glass only");
            }
            case 321 -> {
                var menu = (FurnaceMenu)player.containerMenu;
                check(menu.isLit() && menu.getBurnProgress() > 0 && menu.getBurnProgress() < 1,
                        "native smelt progress resumed");
                check(heard("已新出炉 0/1 块石头") && !heard("第 1 块石头出炉了。"), "restart is not output");
                menu.setCarried(new ItemStack(Items.STONE));
                click(player, 2, 0);
                check(carried(player, Items.STONE, 1) && kiln.getItem(2).isEmpty(),
                        "vanilla result slot refused manual stone");
                menu.setCarried(ItemStack.EMPTY);
                log("factory: native progress=" + menu.getBurnProgress() + ", insertion refused, no output yet");
                player.closeContainer();
                command(player, "factory status");
            }
            case 457 -> {
                check(!heard("第 1 块石头出炉了。") && kiln.getItem(0).is(Items.COBBLESTONE)
                        && kiln.getItem(2).isEmpty(), "no early output or credit");
            }
            case 509 -> {
                check(level.getBlockEntity(furnace) == kiln && kiln.getItem(0).isEmpty()
                        && kiln.getItem(2).is(Items.STONE) && kiln.getItem(2).getCount() == 1,
                        "same furnace consumed one cobblestone and produced one stone");
                check(heard("玻璃一拿走，炉子又烧起来啦！第 1 块石头出炉了。"), "client received the production result");
                check(!heard("没能连续确认") && !heard("本档个人最快"), "no broken chain or sprint credit");
                photo("factory-stone");
                log("factory: one fresh stone after glass removal, zero input, client confirmed jam pass");
            }
            case 529 -> {
                command(player, "factory status");
                check(kiln.getItem(2).getCount() == 1, "status cannot pay or take another item");
                openKiln(player);
                collect(player, 2, Items.STONE, 1);
                player.closeContainer();
                openBox(player);
                collect(player, 0, Items.COBBLESTONE, 6);
                player.closeContainer();
                check(box.isEmpty() && kiln.isEmpty(), "test containers empty");
                check(level.getBlockEntity(chest) == box && level.getBlockEntity(furnace) == kiln,
                        "cleanup only fixture instances");
                check(level.removeBlock(chest, false) && level.removeBlock(furnace, false), "remove test blocks");
            }
            case 540 -> {
                // A brand-new cold furnace: never shorten remaining burn time via NBT.
                check(level.isEmptyBlock(furnace) && level.setBlockAndUpdate(furnace, Blocks.FURNACE.defaultBlockState()),
                        "place cold sprint furnace");
                var fresh = (FurnaceBlockEntity)level.getBlockEntity(furnace);
                check(fresh != null && fresh != kiln && fresh.isEmpty(), "new furnace, no inherited output");
                kiln = fresh;
                openKiln(player);
                supply(player, 0, Items.COBBLESTONE, 3);
                player.closeContainer();
            }
            case 548 -> {
                aim(player, furnace);
                command(player, "factory sprint");
                sprintStart = level.getGameTime();
            }
            case 568 -> {
                openKiln(player);
                check(!((FurnaceMenu)player.containerMenu).isLit() && kiln.getItem(0).getCount() == 3
                        && kiln.getItem(2).isEmpty(), "waiting for player fuel, not a preheated run");
                supply(player, 1, Items.COAL, 1);
                player.closeContainer();
            }
            case 1002 -> {
                check(made == 2 && heard("已新出炉 1/3 块石头") && heard("已新出炉 2/3 块石头")
                        && !heard("本档个人最快"), "two new stones are not a finished race");
                command(player, "factory status");
            }
            case 1198 -> {
                check(made == 3 && heard("新出炉 3 块石头！用时 31.00 秒，本档个人最快 31.00 秒"),
                        "sprint time includes 20 ticks waiting for fuel plus 600 ticks of smelting");
                check(!heard("原料、火候或出炉记录没对上"), "no competing sprint failure");
                command(player, "factory status");
                var server = level.getServer();
                server.saveEverything(false, true, true);
                var file = server.getWorldPath(LevelResource.ROOT).resolve("data/craftai_factory_" + player.getUUID() + ".dat");
                var saved = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data");
                check(saved.getInt("sprintTicks") == 620, "disk best agrees with the three observed smelts");
                log("factory: disk sprintTicks=" + saved.getInt("sprintTicks") + ", client best=31.00 seconds");
            }
            case 1222 -> {
                check(heard("本档个人最快：3 块石头，31.00 秒"), "status reports the same personal best");
                photo("factory-sprint");
            }
            case 1240 -> {
                openKiln(player);
                collect(player, 2, Items.STONE, 3);
                player.closeContainer();
                check(level.getBlockEntity(furnace) == kiln && kiln.isEmpty()
                        && level.removeBlock(furnace, false), "remove only the emptied sprint fixture");
                return true;
            }
        }
        return false;
    }

    // Server equivalents of right-clicking the two fixture blocks; no client input automation.
    private void openKiln(ServerPlayer player) {
        aim(player, kiln.getBlockPos());
        check(player.openMenu(kiln).isPresent() && player.containerMenu instanceof FurnaceMenu menu
                && menu.stillValid(player) && menu.getSlot(0).container == kiln, "open actual furnace menu");
    }

    private void openBox(ServerPlayer player) {
        aim(player, box.getBlockPos());
        check(player.openMenu(box).isPresent() && player.containerMenu instanceof ChestMenu menu
                && menu.stillValid(player) && menu.getContainer() == box, "open actual chest menu");
    }

    private static void click(ServerPlayer player, int slot, int button) {
        var menu = player.containerMenu;
        menu.clicked(slot, button, ClickType.PICKUP, player);
        menu.broadcastChanges();
    }

    private static boolean carried(ServerPlayer player, Item item, int count) {
        var stack = player.containerMenu.getCarried();
        return stack.is(item) && stack.getCount() == count;
    }

    static void supply(ServerPlayer player, int slot, Item item, int count) {
        var menu = player.containerMenu;
        check(menu.getCarried().isEmpty() && !menu.getSlot(slot).hasItem(), "empty cursor and input");
        menu.setCarried(new ItemStack(item, count));
        click(player, slot, 0);
        check(menu.getCarried().isEmpty() && menu.getSlot(slot).getItem().is(item)
                && menu.getSlot(slot).getItem().getCount() == count, "creative supply accepted by native slot");
    }

    private static void collect(ServerPlayer player, int slot, Item item, int count) {
        var menu = player.containerMenu;
        check(menu.getCarried().isEmpty(), "cursor clear before collection");
        click(player, slot, 0);
        check(carried(player, item, count) && !menu.getSlot(slot).hasItem(), "player picked up fixture stack");
        menu.setCarried(ItemStack.EMPTY); // Discard only verified fixture materials, not player inventory.
        menu.broadcastChanges();
    }
}
