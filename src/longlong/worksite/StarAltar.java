package longlong.worksite;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeType;

/** Present materials for one live altar recipe. Never a crafting or advancement receipt. */
public final class StarAltar {
    private static final String MACHINE_RECIPE = "aztech.modern_industrialization.machines.recipe.MachineRecipe";
    private static final String STAR = "allthetweaks:atm_star";
    private static final Pattern FRAGMENT = Pattern.compile("kubejs:atm_star_shard_([0-9]+)");
    private static final Assessment UNKNOWN = new Assessment(false, false, "", -1, "");

    private StarAltar() {}

    public record Assessment(boolean known, boolean ready, String route, int missingKinds, String nextItem) {}
    /** Empty nameHint keeps normal item localization. Named variants and numbered fragments use plain text. */
    record Portion(String item, int total, int missing, String nameHint) {}
    record RecipeList(String route, int missingKinds, List<Portion> items) {
        long units() { return items.stream().mapToLong(Portion::total).sum(); }
    }
    record Manifest(Assessment summary, List<RecipeList> recipes) {}
    private static final Manifest UNREADABLE = new Manifest(UNKNOWN, List.of());

    /** Only the current local player's main inventory (including the hotbar). No cached recipe or bag. */
    public static Assessment read(ServerPlayer p) {
        return inventory(p).summary();
    }

    static Manifest inventory(ServerPlayer p) {
        if (p == null || !ShopCounter.authorized(p) || !WorkshopConfig.enabled(Feature.RECIPES)) return UNREADABLE;
        try {
            var version = RunicAltarApi.version();
            if (version == RunicAltarApi.Version.MISSING || version == RunicAltarApi.Version.UNSUPPORTED) return UNREADABLE;
            return manifest(routes(p.serverLevel()), p.getInventory().items);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (e instanceof InvocationTargetException wrapped && wrapped.getCause() instanceof Error error
                    && !(error instanceof LinkageError)) throw error;
            return UNREADABLE;
        }
    }

    record Need(String item, int amount, Predicate<ItemStack> accepts, String nameHint) {
        static Need from(ItemStack sample, int amount, Predicate<ItemStack> accepts) {
            String id = BuiltInRegistries.ITEM.getKey(sample.getItem()).toString();
            return new Need(id, amount, accepts, displayHint(id, sample));
        }
    }
    record Route(String id, List<Need> needs) {}

    static String displayHint(String item, ItemStack sample) {
        var fragment = FRAGMENT.matcher(item);
        boolean numbered = fragment.matches();
        var name = sample.get(DataComponents.CUSTOM_NAME);
        if (name == null && !numbered) return "";
        if (name == null) name = sample.getHoverName();
        // Never transport the pack component's style, hover or click events into the journal or studio JSON.
        String plain = name.getString(96).replaceAll("§.|[\\p{Cc}\\p{Cf}]", " ").strip();
        return numbered ? plain + " #" + fragment.group(1) : plain;
    }

    private static List<Route> routes(ServerLevel level) throws ReflectiveOperationException {
        var registered = BuiltInRegistries.RECIPE_TYPE.get(ResourceLocation.parse(RunicAltarApi.ALTAR));
        if (registered == null) return List.of();
        // The registry erases the input type. Verify the concrete MI recipe before inspecting it.
        @SuppressWarnings("unchecked")
        var type = (RecipeType<Recipe<RecipeInput>>) registered;
        var routes = new ArrayList<Route>();
        for (var holder : level.getRecipeManager().getAllRecipesFor(type)) {
            var recipe = holder.value();
            if (!producesStar(level, recipe)) continue;
            routes.add(new Route(holder.id().toString(), materials(recipe)));
        }
        return routes;
    }

    static List<Need> materials(Recipe<?> recipe) throws ReflectiveOperationException {
        var cls = recipe.getClass();
        if (!(cls.getField("fluidInputs").get(recipe) instanceof List<?> fluids) || !fluids.isEmpty()
                || !(cls.getField("itemInputs").get(recipe) instanceof List<?> rows) || rows.isEmpty()) {
            return List.of();
        }
        return inputs(rows);
    }

    static boolean producesStar(ServerLevel level, Recipe<?> recipe) {
        // MI's result is its first guaranteed item output. This altar has a single result slot.
        return MACHINE_RECIPE.equals(recipe.getClass().getName())
                && RunicAltarApi.ALTAR.equals(String.valueOf(BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType())))
                && isStar(recipe.getResultItem(level.registryAccess()));
    }

    static boolean isStar(ItemStack stack) {
        return !stack.isEmpty() && STAR.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
    }

    static List<Need> inputs(List<?> rows) throws ReflectiveOperationException {
        var cls = rows.getFirst().getClass();
        if (!(MACHINE_RECIPE + "$ItemInput").equals(cls.getName())) return List.of();
        var amount = cls.getMethod("amount");
        var ingredient = cls.getMethod("ingredient");
        var needs = new ArrayList<Need>();
        for (Object row : rows) {
            if (row.getClass() != cls || !(amount.invoke(row) instanceof Integer n) || n <= 0
                    || !(ingredient.invoke(row) instanceof Ingredient input)) return List.of();
            // MI ItemInput.matches delegates to Ingredient.test. The sample is a hint only:
            // the actual predicate, including tag alternatives and components, decides every match.
            ItemStack sample = null;
            for (var candidate : input.getItems()) {
                if (!candidate.isEmpty() && input.test(candidate)) {
                    sample = candidate;
                    break;
                }
            }
            if (sample == null) return List.of();
            needs.add(Need.from(sample, n, input::test));
        }
        return needs;
    }

    static Assessment assess(List<Route> routes, List<ItemStack> inventory) {
        return manifest(routes, inventory).summary();
    }

    /** Each way of making a star has its own shopping list. Broad and strict inputs compete only within a recipe. */
    static Manifest manifest(List<Route> routes, List<ItemStack> inventory) {
        if (routes.isEmpty()) return UNREADABLE;
        var stock = inventory.stream().filter(s -> !s.isEmpty()).toList();
        var recipes = new ArrayList<RecipeList>();
        boolean incomplete = false;
        for (var route : routes) {
            if (route.needs().isEmpty()) {
                incomplete = true;
                continue;
            }
            var missing = new LinkedHashSet<String>();
            var items = new ArrayList<Portion>();
            var allocation = new Allocation(route.needs(), stock);
            for (int row = 0; row < route.needs().size(); row++) {
                var need = route.needs().get(row);
                int gap = allocation.reserve(row, need.amount());
                if (gap > 0) missing.add(need.item());
                items.add(new Portion(need.item(), need.amount(), gap, need.nameHint()));
            }
            recipes.add(new RecipeList(route.id(), missing.size(), List.copyOf(items)));
        }
        // One fully covered route is sufficient. Otherwise an unreadable alternative prevents a negative answer.
        recipes.sort(java.util.Comparator.comparingInt(RecipeList::missingKinds).thenComparing(RecipeList::route));
        if (recipes.isEmpty() || incomplete && recipes.getFirst().missingKinds() != 0) return UNREADABLE;
        var best = recipes.getFirst();
        String next = best.items().stream().filter(r -> r.missing() > 0).map(Portion::item).findFirst().orElse("");
        var summary = new Assessment(true, best.missingKinds() == 0, best.route(), best.missingKinds(), next);
        return new Manifest(summary, List.copyOf(recipes));
    }

    /** Reserve whole quantities per recipe. A broad tag may have to give a slot back to a stricter input. */
    private static final class Allocation {
        private final int[] free;
        private final boolean[][] accepts;
        private final int[][] used;

        Allocation(List<Need> needs, List<ItemStack> stock) {
            free = new int[stock.size()];
            accepts = new boolean[needs.size()][stock.size()];
            used = new int[needs.size()][stock.size()];
            for (int slot = 0; slot < stock.size(); slot++) {
                var stack = stock.get(slot);
                free[slot] = stack.getCount();
                // MI tests a one-item variant and handles the slot amount separately.
                var single = stack.copyWithCount(1);
                for (int row = 0; row < needs.size(); row++) {
                    accepts[row][slot] = needs.get(row).accepts().test(single);
                }
            }
        }

        int reserve(int row, int amount) {
            while (amount > 0) {
                int moved = claim(row, amount, new boolean[free.length]);
                if (moved == 0) break;
                amount -= moved;
            }
            return amount;
        }

        private int claim(int row, int limit, boolean[] seen) {
            for (int slot = 0; slot < free.length; slot++) {
                if (seen[slot] || !accepts[row][slot]) continue;
                seen[slot] = true;
                int moved = Math.min(limit, free[slot]);
                if (moved > 0) {
                    free[slot] -= moved;
                    used[row][slot] += moved;
                    return moved;
                }
                for (int other = 0; other < used.length; other++) {
                    if (other == row || used[other][slot] == 0) continue;
                    moved = claim(other, Math.min(limit, used[other][slot]), seen);
                    if (moved == 0) continue;
                    used[other][slot] -= moved;
                    used[row][slot] += moved;
                    return moved;
                }
            }
            return 0;
        }
    }
}
