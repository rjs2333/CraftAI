package ourscraft.trial;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.LockCode;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import static ourscraft.trial.Trial.*;

/** Fresh creative fixture only. No production machine is attached to the test ME network. */
final class CheckupStage implements Stage {
    static final String QUOTE = "checkup quote minecraft:stone 4";
    private final boolean mekanism = ModList.get().isLoaded("mekanism");
    private final boolean ae = ModList.get().isLoaded("ae2");
    private boolean standalone;
    private CheckupJournal journal;
    private int step, next;
    private String receipt;
    private FurnaceBlockEntity stove;
    private BlockEntity provider, chest;
    private Object networkInventory;

    // Trial records the client's rendered messages. Resolve the same language keys instead of
    // baking in the old command-based hints (notably quote.absent and quote.busy).
    static String text(String key, Object... args) {
        String id = "craftai.command.checkup." + key;
        String value = Component.translatable(id, args).getString();
        check(!value.isBlank() && !value.equals(id), "missing checkup translation: " + id);
        return value;
    }

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) throws Exception {
        check(tick < 1300, "checkup timeout at step " + step);
        if (tick < next) return false;
        if (receipt != null && !heard(receipt)) {
            check(tick < next + 215, "missing checkup receipt: " + receipt);
            return false;
        }
        receipt = null;
        if (journal != null) {
            if (!journal.tick(player, tick)) return false;
            journal = null;
        }
        next = tick + 9;
        var level = player.serverLevel();
        var furnace = origin.offset(-6, 0, 4);
        var chamber = origin.offset(-1, 0, 5);
        var main = origin.offset(6, 0, 5);
        var other = origin.offset(1, 0, 1);
        switch (step++) {
            case 0 -> {
                // CoachSupplyStage reuses the command fixture and its exact two chat estimates.
                String scenario = Files.readString(Path.of("scenario.txt")).strip();
                standalone = scenario.equals("checkup") || scenario.equals("checkupae");
                check(player.isCreative() && level.isEmptyBlock(furnace), "creative test platform");
                stand(player, furnace.south(3));
                level.setBlockAndUpdate(furnace, Blocks.FURNACE.defaultBlockState());
                stove = (FurnaceBlockEntity)level.getBlockEntity(furnace);
            }
            case 1 -> {
                aim(player, furnace);
                var source = player.createCommandSourceStack();
                check(level.getServer().getCommands().getDispatcher().execute("ourscraft checkup detail", source) == 1,
                        "ourscraft alias checkup");
                receipt = "缺料，进料槽是空的";
            }
            case 2 -> {
                check(heard("炉内槽位 0/1/2") && heard("）· 对准") && heard("· 游戏刻") && heard("空（0 件）"),
                        "one-time source, face, time and real zero");
                stove.setItem(0, new ItemStack(Items.COBBLESTONE, 8));
                aim(player, furnace);
                command(player, "checkup");
                receipt = "火已熄，缺可用燃料";
            }
            case 3 -> {
                stove.setItem(2, new ItemStack(Items.GLASS));
                aim(player, furnace);
                freshChat();
                command(player, "checkup detail");
                receipt = "卡在出料口";
            }
            case 4 -> {
                check(heard("minecraft:glass ×1 件") && heard("minecraft:stone ×1 件"), "observed vs expected output");
                check(stove.getItem(0).getCount() == 8 && stove.getItem(2).is(Items.GLASS), "no slot edits");
                photo("checkup-furnace");
                if (standalone) journal = new CheckupJournal(furnace, CheckupJournal.Visit.FURNACE);
                next = tick + 20;
            }
            case 5 -> {
                check(level.getBlockEntity(furnace) == stove && stove.getItem(0).is(Items.COBBLESTONE)
                        && stove.getItem(0).getCount() == 8 && stove.getItem(1).isEmpty()
                        && stove.getItem(2).is(Items.GLASS) && stove.getItem(2).getCount() == 1,
                        "inspection left the blocked furnace untouched");
                stove.setItem(2, ItemStack.EMPTY);
                stove.setItem(1, new ItemStack(Items.COAL));
                aim(player, furnace);
                command(player, "checkup");
                receipt = "是否持续运转还不能确认";
            }
            case 6 -> {
                var lock = BaseContainerBlockEntity.class.getDeclaredField("lockKey");
                lock.setAccessible(true);
                lock.set(stove, new LockCode("fixture"));
                aim(player, furnace);
                check(attempt(player, "checkup detail") == 0, "locked stove withheld");
                receipt = "请对准未上锁的熔炉";
            }
            case 7 -> {
                log("checkup furnace: empty, fuel, obstructed, available, locked; fresh reads");
                if (mekanism) stand(player, chamber.south(3));
                else step = 10;
            }
            case 8 -> placeChamber(player, chamber);
            case 9 -> {
                var tile = level.getBlockEntity(chamber);
                var slots = (List<?>)tile.getClass().getMethod("getInventorySlots", Direction.class).invoke(tile, (Object)null);
                var input = slots.stream().filter(s -> s.getClass().getSimpleName().equals("InputInventorySlot"))
                        .findFirst().orElseThrow();
                var slot = Class.forName("mekanism.api.inventory.IInventorySlot");
                slot.getMethod("setStack", ItemStack.class).invoke(input, new ItemStack(Items.IRON_ORE));
                aim(player, chamber);
                command(player, "checkup detail");
                check(((ItemStack)slot.getMethod("getStack").invoke(input)).getCount() == 1, "no ore consumed");
                receipt = "电量不够再运行 1 刻";
            }
            case 10 -> {
                if (mekanism) {
                    check(heard("储能 0 J") && heard("minecraft:iron_ore ×1 件") && heard("mekanism:dust_iron ×2 件"),
                            "Mekanism native meter and enrichment recipe");
                    log("checkup chamber: one ore, two dust per recipe, insufficient energy");
                }
                if (!ae) {
                    check(attempt(player, QUOTE) == 0, "absent AE2 refused");
                    receipt = text("quote.absent");
                    if (standalone) journal = new CheckupJournal(furnace, CheckupJournal.Visit.ABSENT);
                    step = 23;
                    break;
                }
                // This provider has no placer. Even in single player an unknown owner must not be accepted.
                stand(player, other.south(3));
                place(player, other, "pattern_provider", false);
                place(player, other.east(), "creative_energy_cell", true);
                next = tick + 80;
            }
            case 11 -> {
                aim(player, other);
                check(attempt(player, QUOTE) == 0, "unowned provider refused");
                receipt = "已拒绝报价";
                place(player, other.west(), "pattern_provider", true);
                provider = place(player, main, "pattern_provider", true);
                place(player, main.east(), "creative_energy_cell", true);
                stand(player, main.south(3));
                next = tick + 85;
            }
            case 12 -> {
                aim(player, main);
                check(attempt(player, QUOTE) == 0, "no pattern yet");
                receipt = "本网络缺少 minecraft:stone";
                encodePattern();
                stand(player, other.west().south(3));
                next = tick + 20;
            }
            case 13 -> {
                // Both networks now have an owned endpoint. Only the original has a stone pattern.
                aim(player, other.west());
                check(attempt(player, QUOTE) == 0, "never substitute a nearby network with a matching pattern");
                stand(player, main.south(3));
            }
            case 14 -> {
                check(occurrences("本网络缺少 minecraft:stone") == 2, "independent network without stone pattern");
                aim(player, main);
                command(player, QUOTE);
                check(attempt(player, QUOTE) == 0, "a second quote cannot replace the first");
                command(player, "checkup cancel");
                receipt = text("quote.cancelled");
            }
            case 15 -> {
                check(occurrences(text("quote.pending", "minecraft:stone", 4)) == 1
                        && occurrences(text("quote.busy")) == 1 && occurrences(text("quote.cancelled")) == 1,
                        "one pending request, second refused, first cancelled");
                aim(player, main);
                command(player, QUOTE);
                aim(player, main.east());
                receipt = "报价已过期";
            }
            case 16 -> {
                aim(player, main);
                command(player, QUOTE);
                receipt = "还缺：minecraft:cobblestone ×4 件";
            }
            case 17 -> {
                check(heard("无在线合成 CPU") && heard("未下单"), "shortage and CPU are independent");
                check(occurrences("AE2 试算结果｜") == 1, "no cancelled or expired estimate returned");
                log("checkup AE2: owner, separate networks, no pattern, cancellation, new target, missing CPU and four cobblestone");
                place(player, main.west(), "1k_crafting_storage", true);
                chest = place(player, main.north(), "chest", true);
                next = tick + 85;
            }
            case 18 -> {
                var cell = BuiltInRegistries.ITEM.get(ResourceLocation.parse("ae2:item_storage_cell_1k"));
                check(cell != Items.AIR, "1k cell");
                chest.getClass().getMethod("setCell", ItemStack.class).invoke(chest, new ItemStack(cell));
                next = tick + 40;
            }
            case 19 -> {
                seedInventory(player);
                next = tick + 25;
            }
            case 20 -> {
                verifyIdleAndStock();
                aim(player, main);
                freshChat();
                command(player, QUOTE);
                receipt = "试算可行。开工后再看实际出料。";
            }
            case 21 -> {
                check(heard("有合适的空闲 CPU") && heard("预计取用：minecraft:cobblestone ×4 件"),
                        "available materials and idle CPU");
                verifyIdleAndStock();
                photo("checkup-ae2");
                next = tick + 30;
            }
            case 22 -> {
                verifyIdleAndStock();
                check(occurrences("AE2 试算结果｜") == 2, "one final receipt per valid query");
                log("checkup AE2: ready quote; no CPU job; all four cobblestone still stored");
                if (!standalone) return true;
                journal = new CheckupJournal(main, CheckupJournal.Visit.READY);
            }
            case 23 -> {
                if (ae) {
                    verifyIdleAndStock();
                    check(occurrences("AE2 试算结果｜") == 2, "journal estimate did not leak to chat");
                } else {
                    check(occurrences(text("quote.absent")) == 1 && !heard("AE2 试算结果｜"),
                            "one command refusal, no quote or duplicate chat from the journal");
                }
                return true;
            }
            default -> throw new AssertionError("unexpected checkup step " + step);
        }
        return false;
    }

    private static void stand(ServerPlayer owner, BlockPos pos) {
        owner.teleportTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
    }

    private static void placeChamber(ServerPlayer player, BlockPos pos) {
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("mekanism:enrichment_chamber"));
        player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atBottomCenterOf(pos));
        var picked = player.pick(5, 1, false);
        check(picked instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().equals(pos.below()) && hit.getDirection() == Direction.UP, "empty platform top");
        var held = player.getMainHandItem();
        var stack = block.asItem().getDefaultInstance();
        try {
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            var result = player.gameMode.useItemOn(player, player.serverLevel(), stack, InteractionHand.MAIN_HAND,
                    (BlockHitResult)picked);
            check(result.consumesAction() && player.serverLevel().getBlockState(pos).is(block), "chamber placed");
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, held);
        }
    }

    private static BlockEntity place(ServerPlayer owner, BlockPos pos, String name, boolean owned) {
        var level = owner.serverLevel();
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("ae2:" + name));
        check(block != Blocks.AIR && level.isEmptyBlock(pos), "fresh AE2 site: " + name);
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        if (owned) block.setPlacedBy(level, pos, level.getBlockState(pos), owner, new ItemStack(block));
        return level.getBlockEntity(pos);
    }

    private static Class<?> api(String name) throws ClassNotFoundException {
        return Class.forName("appeng.api." + name);
    }

    private static Object key(ItemStack stack) throws Exception {
        return api("stacks.AEItemKey").getMethod("of", ItemStack.class).invoke(null, stack);
    }

    private void encodePattern() throws Exception {
        var stack = api("stacks.GenericStack").getConstructor(api("stacks.AEKey"), long.class);
        var input = stack.newInstance(key(new ItemStack(Items.COBBLESTONE)), 1L);
        var output = stack.newInstance(key(new ItemStack(Items.STONE)), 1L);
        var pattern = (ItemStack)api("crafting.PatternDetailsHelper")
                .getMethod("encodeProcessingPattern", List.class, List.class).invoke(null, List.of(input), List.of(output));
        var logic = provider.getClass().getMethod("getLogic").invoke(provider);
        var patterns = logic.getClass().getMethod("getPatternInv").invoke(logic);
        api("inventories.InternalInventory").getMethod("setItemDirect", int.class, ItemStack.class)
                .invoke(patterns, 0, pattern);
    }

    private Object grid() throws Exception {
        var node = api("networking.security.IActionHost").getMethod("getActionableNode").invoke(provider);
        return api("networking.IGridNode").getMethod("getGrid").invoke(node);
    }

    // Fixture setup only. Seed the empty storage cell before the second quote, never a crafting operation.
    private void seedInventory(ServerPlayer player) throws Exception {
        var storage = api("networking.IGrid").getMethod("getStorageService").invoke(grid());
        networkInventory = api("networking.storage.IStorageService").getMethod("getInventory").invoke(storage);
        var source = api("networking.security.IActionSource");
        var actor = source.getMethod("ofPlayer", Player.class).invoke(null, player);
        var action = api("config.Actionable");
        var inserted = api("storage.MEStorage").getMethod("insert", api("stacks.AEKey"), long.class, action, source)
                .invoke(networkInventory, key(new ItemStack(Items.COBBLESTONE)), 4L, action.getField("MODULATE").get(null), actor);
        check((long)inserted == 4L, "seed four cobblestone");
    }

    void verifyIdleAndStock() throws Exception {
        var stock = api("storage.MEStorage").getMethod("getAvailableStacks").invoke(networkInventory);
        var get = api("stacks.KeyCounter").getMethod("get", api("stacks.AEKey"));
        check((long)get.invoke(stock, key(new ItemStack(Items.COBBLESTONE))) == 4L
                && (long)get.invoke(stock, key(new ItemStack(Items.STONE))) == 0L, "unchanged stock");
        var service = api("networking.IGrid").getMethod("getCraftingService").invoke(grid());
        var craft = api("networking.crafting.ICraftingService");
        var cpus = (Collection<?>)craft.getMethod("getCpus").invoke(service);
        check(cpus.size() == 1 && !(boolean)craft.getMethod("isRequestingAny").invoke(service)
                && !(boolean)api("networking.crafting.ICraftingCPU").getMethod("isBusy").invoke(cpus.iterator().next()),
                "the one online CPU was never given a job");
    }
}
