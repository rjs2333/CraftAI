package ourscraft.trial;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeType;
import static ourscraft.trial.Trial.check;
import static ourscraft.trial.Trial.log;

/** Independent reference: query MI's actual item inputs, not the product's material evaluator. */
final class StarAltarQaMaterials {
    static final String ALTAR = "modern_industrialization:star_altar";
    static final String STAR = "allthetweaks:atm_star";
    private static final String ALLOY = "allthemodium:unobtainium_vibranium_alloy_block";
    private static final String PATRICK = "allthetweaks:patrick_star";
    private static final String SHARD = "kubejs:atm_star_shard_1";

    record Part(String item, ItemStack sample, int amount, Object input) {
        boolean matches(ItemStack stack) throws ReflectiveOperationException {
            return (boolean) input.getClass().getMethod("matches", ItemStack.class).invoke(input, stack);
        }

        String describe() {
            return amount + "x" + item + (sample.has(DataComponents.CUSTOM_NAME) ? "+name" : "")
                    + (sample.isEnchanted() ? "+ench" : "");
        }
    }

    record Route(RecipeHolder<?> holder, List<Part> parts, ItemStack output, int eu, long total) {
        String id() { return holder.id().toString(); }
        Part part(String item) {
            return parts.stream().filter(p -> p.item().equals(item)).findFirst().orElse(null);
        }
    }

    static Object call(Object target, String name) throws ReflectiveOperationException {
        return target.getClass().getMethod(name).invoke(target);
    }

    static String item(ItemStack stack) {
        return stack.isEmpty() ? "empty" : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    static List<Route> discover(ServerPlayer player) throws ReflectiveOperationException {
        var level = player.serverLevel();
        var key = ResourceLocation.parse(ALTAR);
        @SuppressWarnings("unchecked")
        var type = (RecipeType<Recipe<RecipeInput>>) BuiltInRegistries.RECIPE_TYPE.get(key);
        log("starsaltar registry: block=" + BuiltInRegistries.BLOCK.containsKey(key) + " type="
                + (type == null ? "absent" : type.getClass().getName()) + " star="
                + BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(STAR)));
        check(type != null, "starsaltar missing MI recipe type; needs full KubeJS startup scripts");
        var holders = level.getRecipeManager().getAllRecipesFor(type);
        var stars = new ArrayList<Route>();
        log("starsaltar live altar recipes=" + holders.size());
        for (var holder : holders) {
            var recipe = holder.value();
            var result = recipe.getResultItem(level.registryAccess());
            log("starsaltar recipe " + holder.id() + " -> " + result.getCount() + "x" + item(result));
            if (!item(result).equals(STAR)) continue;
            var cls = recipe.getClass();
            var rows = (List<?>) cls.getField("itemInputs").get(recipe);
            var fluids = (List<?>) cls.getField("fluidInputs").get(recipe);
            int eu = cls.getField("eu").getInt(recipe);
            long total = (long) call(recipe, "getTotalEu");
            log("starsaltar route " + holder.id() + " class=" + cls.getName() + " items=" + rows.size()
                    + " fluids=" + fluids.size() + " eu/t=" + eu + " energy=" + total);
            check(!rows.isEmpty() && fluids.isEmpty() && eu > 0 && total > 0, "unexpected live route " + holder.id());
            var parts = new ArrayList<Part>();
            for (var row : rows) {
                var ingredient = (Ingredient) call(row, "ingredient");
                int amount = (int) call(row, "amount");
                var matches = row.getClass().getMethod("matches", ItemStack.class);
                ItemStack sample = ItemStack.EMPTY;
                for (var stack : ingredient.getItems()) {
                    if (!stack.isEmpty() && (boolean) matches.invoke(row, stack)) {
                        sample = stack.copyWithCount(1);
                        break;
                    }
                }
                check(!sample.isEmpty() && amount > 0, "unusable input " + holder.id() + " row=" + parts.size()
                        + " options=" + ingredient.getItems().length + " amount=" + amount);
                parts.add(new Part(item(sample), sample, amount, row));
            }
            log("starsaltar inputs " + holder.id() + " " + parts.stream().map(Part::describe).toList());
            stars.add(new Route(holder, List.copyOf(parts), result.copy(), eu, total));
        }
        var alloy = stars.stream().filter(r -> r.part(ALLOY) != null && r.part(SHARD) == null).findFirst();
        var fragments = stars.stream().filter(r -> r.part(SHARD) != null && r.part(PATRICK) != null).findFirst();
        check(alloy.isPresent() && fragments.isPresent(), "expected alloy and shard routes, live IDs="
                + stars.stream().map(Route::id).toList());
        var a = alloy.get();
        var b = fragments.get();
        if (stars.size() != 2 || a.parts().size() != 13 || b.parts().size() != 9) {
            log("starsaltar PACK_DIFFERENCE expected 2 routes (13/9), found " + stars.size()
                    + " (" + a.parts().size() + "/" + b.parts().size() + "); testing live amounts");
        }
        return List.of(a, b);
    }

    /** Test inputs are copies of real ingredient exemplars. A recipe output is never put in the bag. */
    static List<ItemStack> samples(Route route) {
        var stacks = new ArrayList<ItemStack>();
        for (var part : route.parts()) {
            int left = part.amount();
            while (left > 0) {
                int n = Math.min(left, part.sample().getMaxStackSize());
                check(n > 0 && stacks.size() < 36, "route doesn't fit main inventory: " + route.id());
                stacks.add(part.sample().copyWithCount(n));
                left -= n;
            }
        }
        return stacks;
    }

    static void bag(ServerPlayer player, List<ItemStack> stacks) {
        var inventory = player.getInventory();
        check(stacks.size() <= inventory.items.size(), "fixture exceeds main inventory");
        for (int i = 0; i < inventory.items.size(); i++) {
            inventory.items.set(i, i < stacks.size() ? stacks.get(i).copy() : ItemStack.EMPTY);
        }
        inventory.setChanged();
    }

    static void verify(ServerPlayer player, String label, Route expected, String missing) throws ReflectiveOperationException {
        var before = player.getInventory().items.stream().map(ItemStack::copy).toList();
        var read = Class.forName("longlong.worksite.StarAltar").getMethod("read", ServerPlayer.class);
        var result = read.invoke(null, player);
        log("starsaltar bag " + label + " " + result);
        for (int i = 0; i < before.size(); i++) {
            check(ItemStack.matches(before.get(i), player.getInventory().items.get(i)), "read changed slot " + i);
        }
        check((boolean) call(result, "known"), "unknown assessment for " + label + "; check player and feature access");
        var route = (String) call(result, "route");
        boolean ready = (boolean) call(result, "ready");
        int kinds = (int) call(result, "missingKinds");
        var next = (String) call(result, "nextItem");
        if (expected == null) {
            check(!ready && kinds > 0 && !route.isEmpty() && !next.isEmpty(), "unexpected ready: " + label);
        } else {
            check(route.equals(expected.id()) && ready == missing.isEmpty() && next.equals(missing)
                    && kinds == (missing.isEmpty() ? 0 : 1), "wrong route or gap: " + label + " expected "
                    + expected.id() + " missing=" + missing);
        }
    }

    static void testBags(ServerPlayer player, List<Route> routes) throws ReflectiveOperationException {
        bag(player, List.of());
        verify(player, "empty", null, "");
        for (var route : routes) {
            var full = samples(route);
            bag(player, full);
            verify(player, "complete", route, "");
            var first = full.getFirst();
            var oneShort = samples(route);
            oneShort.getFirst().shrink(1);
            bag(player, oneShort);
            verify(player, "one-short", route, item(first));
            if (first.getCount() > 1) {
                var split = samples(route);
                split.add(split.getFirst().split(1));
                bag(player, split);
                verify(player, "split-hotbar-and-main", route, "");
            }
            var special = route.part(route.part(SHARD) == null ? ALLOY : PATRICK);
            var plain = new ItemStack(special.sample().getItem());
            var noEnchant = special.sample().copy();
            noEnchant.remove(DataComponents.ENCHANTMENTS);
            for (var variant : List.of(plain, noEnchant)) {
                boolean accepts = special.matches(variant);
                var wrong = samples(route);
                wrong.replaceAll(stack -> ItemStack.isSameItemSameComponents(stack, special.sample())
                        ? variant.copyWithCount(stack.getCount()) : stack);
                bag(player, wrong);
                log("starsaltar native " + special.item() + " name=" + variant.has(DataComponents.CUSTOM_NAME)
                        + " enchanted=" + variant.isEnchanted() + " accepts=" + accepts);
                if (accepts) log("starsaltar PACK_DIFFERENCE live predicate accepts a stock component negative");
                verify(player, "component-" + special.item(), route, accepts ? "" : special.item());
            }
        }
        var mixed = new ArrayList<ItemStack>();
        for (var route : routes) {
            var full = samples(route);
            mixed.addAll(full.subList(0, full.size() / 2));
        }
        bag(player, mixed);
        verify(player, "two-incomplete-routes", null, "");
        bag(player, List.of());
        log("starsaltar MATERIALS PASS: both live recipes, counts, native component decisions and independent bags");
    }
}
