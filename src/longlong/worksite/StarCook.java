package longlong.worksite;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.neoforged.neoforge.common.extensions.IItemStackExtension;
import static longlong.worksite.StarMachine.*;

/** One adapter for the vanilla cooking family. All recipes are taken from this level's live manager. */
final class StarCook {
    private StarCook() {}

    static AbstractFurnaceBlockEntity kiln(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        if (!level.hasChunkAt(pos) || type(level.getBlockState(pos).getBlock()) == null || !level.mayInteract(player, pos)
                || !(level.getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity tile)
                || !Observer.LockMetadata.unlocked(tile)) return null;
        return tile;
    }

    static RecipeType<? extends AbstractCookingRecipe> type(Block block) {
        if (block == Blocks.FURNACE) return RecipeType.SMELTING;
        if (block == Blocks.BLAST_FURNACE) return RecipeType.BLASTING;
        if (block == Blocks.SMOKER) return RecipeType.SMOKING;
        return null;
    }

    static Plan plan(ServerPlayer player, AbstractFurnaceBlockEntity tile, ItemStack raw) {
        if (raw.isEmpty() || !tile.canPlaceItemThroughFace(0, raw, Direction.UP)) return null;
        var input = new SingleRecipeInput(raw.copyWithCount(1));
        var level = player.serverLevel();
        var recipe = level.getRecipeManager().getRecipeFor(type(tile.getBlockState().getBlock()), input, level).orElse(null);
        if (recipe == null) return null;
        var result = recipe.value().assemble(input, level.registryAccess());
        if (result.isEmpty() || !result.isItemEnabled(level.enabledFeatures())) return null;
        return new Plan(recipe, input.item(), result.copy(), recipe.value().getCookingTime());
    }

    static List<Plan> recipes(ServerPlayer player, AbstractFurnaceBlockEntity tile, Player actor) {
        var choices = new LinkedHashMap<String, Plan>();
        var candidates = new ArrayList<ItemStack>();
        candidates.add(tile.getItem(0));
        candidates.add(actor.getMainHandItem());
        candidates.addAll(actor.getInventory().items);
        for (var stack : candidates) {
            var plan = plan(player, tile, stack);
            if (plan != null) choices.putIfAbsent(plan.id(), plan);
        }
        return List.copyOf(choices.values());
    }

    static Sample read(ServerPlayer player, AbstractFurnaceBlockEntity tile) {
        var state = tile.getBlockState();
        var tag = tile.saveWithoutMetadata(player.registryAccess());
        ItemStack raw = tile.getItem(0).copy();
        return new Sample(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(),
                state.getValue(AbstractFurnaceBlock.FACING).getName(), "1.21.1", raw, tile.getItem(2).copy(),
                tag.getInt("CookTime"), tag.getInt("CookTimeTotal"), tag.getInt("BurnTime"), 1,
                tile.getItem(1).isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(tile.getItem(1).getItem()).toString(), plan(player, tile, raw), -1);
    }

    static int uses(ServerPlayer p, AbstractFurnaceBlockEntity tile, Plan plan) {
        return tile.saveWithoutMetadata(p.registryAccess()).getCompound("RecipesUsed").getInt(plan.id());
    }

    static ItemStack stack(Player actor, ItemStack wanted) {
        return stack(actor.getInventory().items, wanted);
    }

    private static ItemStack stack(List<ItemStack> items, ItemStack wanted) {
        for (var stack : items)
            if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, wanted)) return stack;
        return ItemStack.EMPTY;
    }

    private static int burn(AbstractFurnaceBlockEntity tile, ItemStack fuel) {
        if (fuel.isEmpty()) return 0;
        var recipeType = type(tile.getBlockState().getBlock());
        // NeoForge asks the stack for this recipe type; the unpatched Minecraft runtime uses its fuel map.
        int ticks = (Object) fuel instanceof IItemStackExtension stack ? stack.getBurnTime(recipeType)
                : AbstractFurnaceBlockEntity.getFuel().getOrDefault(fuel.getItem(), 0);
        return recipeType == RecipeType.SMELTING ? ticks : ticks / 2;
    }

    static long heat(AbstractFurnaceBlockEntity tile, long lit) {
        var stock = tile.getItem(1);
        // The furnace decrements an existing fire before cooking. New fuel lights on the cooking tick.
        return Math.max(0, lit - 1) + (long) burn(tile, stock) * stock.getCount();
    }

    record Batch(ItemStack raw, ItemStack fuel, String problem) {
        Batch(String problem) { this(ItemStack.EMPTY, ItemStack.EMPTY, problem); }
    }

    /** Reserve one input before looking for fuel: coal itself can be a recipe ingredient. */
    static Batch prepare(AbstractFurnaceBlockEntity tile, Plan plan, List<ItemStack> items, long heat) {
        if (!tile.getItem(0).isEmpty() || !StarProof.room(tile.getItem(2), plan.output())) return new Batch("full");
        var raw = stack(items, plan.input());
        if (raw.isEmpty()) return new Batch("empty");
        if (heat >= plan.ticks()) return new Batch(raw, ItemStack.EMPTY, "");
        for (var stack : items) {
            if (stack.isEmpty() || stack == raw && stack.getCount() == 1 || !stack.getComponentsPatch().isEmpty()
                    || !(stack.is(Items.COAL) || stack.is(Items.CHARCOAL))) continue;
            var one = stack.copyWithCount(1);
            if (StarProof.room(tile.getItem(1), one) && tile.canPlaceItemThroughFace(1, one, Direction.NORTH)
                    && heat + burn(tile, one) >= plan.ticks()) return new Batch(raw, stack, "");
        }
        return new Batch("fuel");
    }

    static boolean insert(AbstractFurnaceBlockEntity tile, ItemStack stack, Direction face) {
        if (stack.isEmpty() || !HopperBlockEntity.addItem(null, tile, stack.copyWithCount(1), face).isEmpty())
            return false;
        stack.shrink(1);
        tile.setChanged();
        return true;
    }
}
