package longlong.worksite;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;

/** A single server-tick reading. Stacks are snapshots, never mutable handles to the machine. */
final class StarMachine {
    private StarMachine() {}

    record Plan(RecipeHolder<?> recipe, ItemStack input, ItemStack output, int ticks, String chemical) {
        Plan(RecipeHolder<?> recipe, ItemStack input, ItemStack output, int ticks) {
            this(recipe, input, output, ticks, "");
        }
        String id() { return recipe.id().toString(); }
    }

    record Sample(String block, String front, String version, ItemStack input, ItemStack output,
                  int progress, int duration, long energy, long perTick, String supply,
                  Plan plan, int completions) {}
}
