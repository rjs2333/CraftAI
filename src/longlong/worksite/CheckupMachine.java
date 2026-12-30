package longlong.worksite;

import longlong.learning.MachineStallExperiment.Finding;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.BlastingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.crafting.SmokingRecipe;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlastFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;

import static longlong.worksite.Checkup.line;

/** A single server-thread reading. No tick deltas, multi-face sums or inference from old trials. */
final class CheckupMachine {
    private CheckupMachine() {}

    record Reading(ItemStack input, ItemStack output, ResourceLocation recipe, ItemStack product, Finding fit,
                   int progress, int required, ItemStack fuel, long remaining, long cost) {
        boolean electric() { return fuel == null; }

        String result() {
            if (input.isEmpty()) return "input";
            if (fit == Finding.BLOCKING) return "output";
            if (fit != Finding.CLEAR || remaining < 0 || cost < 0) return "unknown";
            if (electric()) {
                if (cost == 0) return "unknown";
                if (remaining < cost) return "energy";
            } else if (remaining == 0 && cost == 0) return "fuel";
            // Ready for one operation does not establish that it has run.
            return "ready";
        }

        Component evidence() {
            boolean meters = progress >= 0 && required > 0 && progress <= required;
            boolean complete = fit != Finding.UNKNOWN && meters && remaining >= 0 && cost >= 0
                    && (!electric() || cost > 0);
            var body = line(electric() ? "mek" : "furnace", line(complete ? "complete" : "partial"))
                    .append("\n").append(line("slots", stack(input), stack(output)));
            if (electric()) body.append("\n").append(line("power", value(remaining), cost > 0 ? cost : "?"));
            else if (fuel.isEmpty()) body.append("\n").append(line("no_fuel", stack(fuel), value(remaining)));
            else body.append("\n").append(line("burn", stack(fuel), value(remaining), value(cost)));
            body.append("\n").append(line("recipe", recipe == null ? "?" : recipe.toString(), stack(product),
                    meters ? progress + "/" + required : "?"));
            if (fit == Finding.BLOCKING) {
                boolean incompatible = !output.isEmpty() && !ItemStack.isSameItemSameComponents(output, product);
                body.append("\n").append(line(incompatible ? "incompatible" : "full"));
            }
            return body;
        }

        private static String value(long n) { return n < 0 ? "?" : Long.toString(n); }

        private static Component stack(ItemStack stack) {
            if (stack == null) return Component.literal("?");
            if (stack.isEmpty()) return line("empty");
            return line("stack", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount());
        }
    }

    static Reading read(ServerPlayer owner, Checkup.Site site) throws ReflectiveOperationException {
        var tile = site.tile();
        if (tile instanceof AbstractFurnaceBlockEntity furnace) {
            if (!Observer.LockMetadata.unlocked(furnace)) return null;
            var state = furnace.getBlockState();
            var level = site.level();
            RecipeHolder<? extends AbstractCookingRecipe> recipe;
            if (tile.getClass() == FurnaceBlockEntity.class && state.is(Blocks.FURNACE))
                recipe = unique(level, furnace.getItem(0), RecipeType.SMELTING, SmeltingRecipe.class);
            else if (tile.getClass() == BlastFurnaceBlockEntity.class && state.is(Blocks.BLAST_FURNACE))
                recipe = unique(level, furnace.getItem(0), RecipeType.BLASTING, BlastingRecipe.class);
            else if (tile.getClass() == SmokerBlockEntity.class && state.is(Blocks.SMOKER))
                recipe = unique(level, furnace.getItem(0), RecipeType.SMOKING, SmokingRecipe.class);
            else return null;
            return furnace(furnace, recipe, level.registryAccess());
        }
        if (!site.block().equals("mekanism:enrichment_chamber")
                || !tile.getClass().getName().equals("mekanism.common.tile.machine.TileEntityEnrichmentChamber")) return null;
        // Reuse the native version and security gate, with the player as BOTH owner and viewer.
        var id = owner.getUUID();
        var access = MekanismMachineSidesApi.readVisible(site.level(), tile.getBlockPos(), site.block(), id, id);
        if (access.tick() != site.tick() || !site.block().equals(access.block())
                || !("observed".equals(access.status()) || "partial".equals(access.status()))) return null;
        return chamber(site.level(), tile);
    }

    // A furnace's cached choice can differ from the first match. Don't guess on overlapping datapacks.
    private static <R extends AbstractCookingRecipe> RecipeHolder<R> unique(
            ServerLevel level, ItemStack input, RecipeType<R> type, Class<R> expected) {
        if (input.isEmpty()) return null;
        var recipes = level.getRecipeManager().getRecipesFor(type, new SingleRecipeInput(input.copy()), level);
        return recipes.size() == 1 && recipes.getFirst().value().getClass() == expected ? recipes.getFirst() : null;
    }

    static Reading furnace(AbstractFurnaceBlockEntity furnace, RecipeHolder<? extends AbstractCookingRecipe> recipe,
                           HolderLookup.Provider registries) throws ReflectiveOperationException {
        // These are the actual menu counters, not the block's LIT flag or the recipe-use history.
        var access = AbstractFurnaceBlockEntity.class.getDeclaredField("dataAccess");
        if (!access.trySetAccessible()) throw new IllegalAccessException();
        var data = (ContainerData)access.get(furnace);
        var fuel = furnace.getItem(1);
        int duration = 0;
        if (!fuel.isEmpty()) {
            var burn = AbstractFurnaceBlockEntity.class.getDeclaredMethod("getBurnDuration", ItemStack.class);
            if (!burn.trySetAccessible()) throw new IllegalAccessException();
            duration = (int)burn.invoke(furnace, fuel.copy());
        }
        var output = furnace.getItem(2);
        var product = recipe == null ? null
                : recipe.value().assemble(new SingleRecipeInput(furnace.getItem(0).copy()), registries);
        var fit = product == null || product.isEmpty() ? Finding.UNKNOWN
                : ProductionDiagnosisApi.outputFit(output, product, furnace.getMaxStackSize(product));
        return new Reading(furnace.getItem(0), output, recipe == null ? null : recipe.id(), product, fit,
                data.get(AbstractFurnaceBlockEntity.DATA_COOKING_PROGRESS),
                data.get(AbstractFurnaceBlockEntity.DATA_COOKING_TOTAL_TIME), fuel,
                data.get(AbstractFurnaceBlockEntity.DATA_LIT_TIME), duration);
    }

    private static Reading chamber(ServerLevel level, BlockEntity tile) throws ReflectiveOperationException {
        var input = ProductionDiagnosisApi.nativeSlot(tile, "InputInventorySlot");
        if (input == null) return null;
        var meters = ProductionDiagnosisApi.meters(tile);
        if (!input.isEmpty() && tile.getClass().getMethod("getRecipe", int.class).invoke(tile, 0) instanceof Recipe<?> actual) {
            // Resolve the chamber's own selected recipe by identity, never by looking up an old recipe id.
            // BasicEnrichingRecipe is a single-input recipe. nativeRecipe verifies that class before use.
            @SuppressWarnings("unchecked")
            var type = (RecipeType<Recipe<SingleRecipeInput>>) actual.getType();
            for (var holder : level.getRecipeManager().getAllRecipesFor(type)) {
                if (holder.value() != actual) continue;
                var recipe = ProductionDiagnosisApi.nativeRecipe(holder);
                if (recipe == null || !Boolean.TRUE.equals(actual.getClass().getMethod("test", ItemStack.class)
                        .invoke(actual, input.copy()))) break;
                var out = ProductionDiagnosisApi.nativeOutput(tile, recipe);
                if (out == null) return null;
                return new Reading(input, out.stack(), holder.id(), recipe.output(), out.fit(),
                        meters.progress(), meters.required(), null, meters.stored(), meters.perTick());
            }
        }
        var output = ProductionDiagnosisApi.nativeSlot(tile, "OutputInventorySlot");
        return output == null ? null : new Reading(input, output, null, null, Finding.UNKNOWN,
                meters.progress(), meters.required(), null, meters.stored(), meters.perTick());
    }
}
