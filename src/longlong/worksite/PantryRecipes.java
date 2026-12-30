package longlong.worksite;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.stats.RecipeBook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.BlastingRecipe;
import net.minecraft.world.item.crafting.CampfireCookingRecipe;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.crafting.SmokingRecipe;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.minecraft.world.level.Level;

/** One query on the server thread. No recipe, tag, or inventory cache survives a reload. */
final class PantryRecipes {
    static final int MAX_OPTIONS = 64;
    private static final int MAX_RECIPES = 48_000;
    private static final int MAX_ROUTES = 24;

    /** Exact, count-independent key. Never expose the inventory stack to a recipe or to the GUI. */
    record Key(ItemStack stack) {
        Key {
            if (stack.isEmpty()) throw new IllegalArgumentException("Empty ingredient");
            stack = stack.copyWithCount(1);
        }

        ResourceLocation id() { return BuiltInRegistries.ITEM.getKey(stack.getItem()); }

        @Override public boolean equals(Object other) {
            return other instanceof Key that && ItemStack.isSameItemSameComponents(stack, that.stack);
        }

        @Override public int hashCode() { return ItemStack.hashItemAndComponents(stack); }
    }

    enum Kind { SHAPED, SHAPELESS, CUT, COOK, OTHER }

    record Slot(Ingredient ingredient, List<Key> options, boolean limited) {
        boolean blank() { return ingredient == Ingredient.EMPTY; }
    }

    record Recipe(RecipeHolder<?> holder, Key output, int yield, Kind kind,
                  int width, int height, List<Slot> slots, boolean usable, boolean locked) {
        ResourceLocation id() { return holder.id(); }
        boolean limited() { return slots.stream().anyMatch(Slot::limited); }

        boolean moreExamples() {
            if (limited()) return true;
            int combinations = 1;
            for (var slot : slots) {
                if (slot.blank()) continue;
                combinations *= slot.options().size();
                if (combinations > MAX_OPTIONS) return true;
            }
            return false;
        }
    }

    record Choice(Recipe recipe, List<Key> inputs) {}
    record Proof(Map<Key, Integer> returns, Map<Key, Integer> tools) {}

    private final RecipeManager manager;
    private final RegistryAccess registries;
    private final Level level;
    private final RecipeBook requiredUnlocks;
    private final long deadline;
    private final Map<Key, List<RecipeHolder<?>>> outputs = new LinkedHashMap<>();
    private final Map<ResourceLocation, Optional<Recipe>> inspected = new HashMap<>();
    private final Map<Choice, Optional<Proof>> verified = new HashMap<>();
    private boolean partial;

    PantryRecipes(RecipeManager manager, RegistryAccess registries, Level level,
                  RecipeBook requiredUnlocks, long deadline) {
        this.manager = manager;
        this.registries = registries;
        this.level = level;
        this.requiredUnlocks = requiredUnlocks;
        this.deadline = deadline;
    }

    boolean expired() { return System.nanoTime() - deadline >= 0; }
    boolean partial() { return partial || manager.hadErrorsLoading(); }

    void index() {
        int seen = 0;
        for (var holder : manager.getRecipes()) {
            if (++seen > MAX_RECIPES || expired()) {
                partial = true;
                break;
            }
            var value = holder.value();
            // Machine recipes can have arbitrary fluids, catalysts and conditions. Read those by ID only.
            if (!(value instanceof CraftingRecipe || value instanceof StonecutterRecipe
                    || value instanceof AbstractCookingRecipe)) continue;
            try {
                if (value.isSpecial()) continue;
                var stack = value.getResultItem(registries);
                if (stack.isEmpty()) continue;
                var routes = outputs.computeIfAbsent(new Key(stack), k -> new ArrayList<>());
                if (routes.size() < MAX_ROUTES) routes.add(holder);
                else partial = true;
            } catch (RuntimeException | LinkageError unavailable) {
                partial = true;
            }
        }
    }

    Iterable<Key> outputs() { return outputs.keySet(); }

    List<Recipe> routes(Key key) {
        var result = new ArrayList<Recipe>();
        for (var holder : outputs.getOrDefault(key, List.of())) {
            if (expired()) break;
            describe(holder).filter(r -> r.output().equals(key)).ifPresent(result::add);
        }
        return result;
    }

    Optional<Recipe> lookup(ResourceLocation id) { return manager.byKey(id).flatMap(this::describe); }

    /** One verified example by output, independent of the bag. Try alternate grids on a collision. */
    Optional<Choice> example(Key output) {
        var candidates = routes(output);
        candidates.sort(Comparator.comparing(Recipe::usable).reversed().thenComparing(Recipe::id));
        for (var recipe : candidates) {
            if (expired()) break;
            var choice = example(recipe);
            if (choice.isPresent()) return choice;
        }
        return Optional.empty();
    }

    /** An ID lookup must keep the requested holder, even when another recipe has the same output. */
    Optional<Choice> example(Recipe recipe) {
        if (recipe.kind() == Kind.COOK) return cookingExample(recipe, Map.of());
        if (!recipe.usable()) return Optional.empty();
        // Each nonempty slot is one digit in the mixed-radix index of concrete grids.
        for (int attempt = 0; attempt < MAX_OPTIONS && !expired(); attempt++) {
            int index = attempt;
            var inputs = new ArrayList<Key>();
            for (var slot : recipe.slots()) {
                if (slot.blank()) continue;
                var options = slot.options();
                inputs.add(options.get(index % options.size()));
                index /= options.size();
            }
            if (index != 0) break;
            var choice = new Choice(recipe, List.copyOf(inputs));
            if (verify(choice).isPresent()) return Optional.of(choice);
        }
        return Optional.empty();
    }

    // Fuel and heat are not inventory ingredients. A cookery reference must never become a ready plan.
    Optional<Choice> cookingExample(Recipe recipe, Map<Key, Integer> stock) {
        if (recipe.kind() != Kind.COOK) return Optional.empty();
        var value = (AbstractCookingRecipe)recipe.holder().value();
        if (recipe.slots().size() != 1 || value.getCookingTime() <= 0
                || level != null && !recipe.output().stack().isItemEnabled(level.enabledFeatures()))
            return Optional.empty();
        RecipeType<? extends AbstractCookingRecipe> type;
        if (value.getClass() == SmeltingRecipe.class) type = RecipeType.SMELTING;
        else if (value.getClass() == SmokingRecipe.class) type = RecipeType.SMOKING;
        else if (value.getClass() == BlastingRecipe.class) type = RecipeType.BLASTING;
        else if (value.getClass() == CampfireCookingRecipe.class) type = RecipeType.CAMPFIRE_COOKING;
        else return Optional.empty();
        var slot = recipe.slots().getFirst();
        var options = new LinkedHashSet<>(slot.options());
        for (var key : stock.keySet()) if (slot.ingredient().test(key.stack().copy())) options.add(key);
        var candidates = new ArrayList<>(options);
        candidates.sort(Comparator.comparingInt((Key k) -> stock.getOrDefault(k, 0)).reversed());
        // Only uniqueness matters. Avoid sorting matches by translated output or inspecting unrelated results.
        var recipes = manager.getAllRecipesFor(type);
        for (var key : candidates) {
            if (expired()) break;
            if (key.equals(recipe.output())) continue;
            var input = new SingleRecipeInput(key.stack().copy());
            var matches = recipes.stream().filter(r -> r.value().matches(input, level)).limit(2).toList();
            if (matches.size() != 1 || matches.getFirst().value() != value) continue;
            var output = value.assemble(input, registries);
            if (output.getCount() == recipe.yield() && ItemStack.isSameItemSameComponents(output, recipe.output().stack()))
                return Optional.of(new Choice(recipe, List.of(key)));
        }
        return Optional.empty();
    }

    private Optional<Recipe> describe(RecipeHolder<?> holder) {
        return inspected.computeIfAbsent(holder.id(), id -> {
            try {
                var value = holder.value();
                if (value.isSpecial()) return Optional.empty();
                var result = value.getResultItem(registries);
                if (result.isEmpty()) return Optional.empty();
                var ingredients = value.getIngredients();
                var kind = Kind.OTHER;
                int width = Math.min(3, ingredients.size());
                int height = (ingredients.size() + 2) / 3;
                if (value instanceof ShapedRecipe shaped) {
                    kind = Kind.SHAPED;
                    width = shaped.getWidth();
                    height = shaped.getHeight();
                } else if (value instanceof ShapelessRecipe) kind = Kind.SHAPELESS;
                else if (value instanceof StonecutterRecipe) kind = Kind.CUT;
                else if (value instanceof AbstractCookingRecipe) kind = Kind.COOK;
                boolean locked = value instanceof CraftingRecipe && requiredUnlocks != null
                        && !requiredUnlocks.contains(holder);
                boolean usable = !locked && (value.getClass() == ShapedRecipe.class
                        || value.getClass() == ShapelessRecipe.class || value.getClass() == StonecutterRecipe.class)
                        && !ingredients.isEmpty() && width <= 3 && height <= 3
                        && (kind != Kind.SHAPED || width * height == ingredients.size())
                        && (kind != Kind.CUT || ingredients.size() == 1)
                        && (level == null || result.isItemEnabled(level.enabledFeatures()));
                var slots = new ArrayList<Slot>();
                for (var ingredient : ingredients) {
                    if (slots.size() == 9 || expired()) {
                        partial = true;
                        usable = false;
                        break;
                    }
                    var options = new LinkedHashSet<Key>();
                    var sample = ingredient.getItems();
                    for (int i = 0; i < Math.min(MAX_OPTIONS, sample.length); i++) {
                        if (sample[i].isEmpty()) continue;
                        if (sample[i].getCount() != 1) usable = false;
                        if (ingredient.test(sample[i])) options.add(new Key(sample[i]));
                    }
                    if (options.isEmpty() && ingredient != Ingredient.EMPTY) usable = false;
                    slots.add(new Slot(ingredient, List.copyOf(options), sample.length > MAX_OPTIONS));
                }
                if (slots.stream().allMatch(Slot::blank)) usable = false;
                return Optional.of(new Recipe(holder, new Key(result), result.getCount(),
                        kind, width, height, List.copyOf(slots), usable, locked));
            } catch (RuntimeException | LinkageError unavailable) {
                partial = true;
                return Optional.empty();
            }
        });
    }

    /** Only a concrete grid accepted by the live recipe, with the advertised output, is a plan. */
    Optional<Proof> verify(Choice choice) {
        return verified.computeIfAbsent(choice, selected -> {
            var recipe = selected.recipe();
            if (!recipe.usable()) return Optional.empty();
            try {
                var items = new ArrayList<ItemStack>();
                int used = 0;
                for (var slot : recipe.slots()) {
                    if (slot.blank()) {
                        items.add(ItemStack.EMPTY);
                        continue;
                    }
                    var stack = selected.inputs().get(used++).stack().copy();
                    if (!slot.ingredient().test(stack)) return Optional.empty();
                    items.add(stack);
                }
                if (used != selected.inputs().size()) return Optional.empty();
                ItemStack output;
                var returned = new LinkedHashMap<Key, Integer>();
                var tools = new LinkedHashMap<Key, Integer>();
                if (recipe.holder().value() instanceof CraftingRecipe craft) {
                    while (items.size() < recipe.width() * recipe.height()) items.add(ItemStack.EMPTY);
                    var grid = CraftingInput.of(recipe.width(), recipe.height(), items);
                    // An overlapping recipe can win even when this recipe's matches() returns true.
                    var match = manager.getRecipeFor(RecipeType.CRAFTING, grid, level);
                    if (match.isEmpty() || match.get().value() != craft) return Optional.empty();
                    output = craft.assemble(grid, registries);
                    var remainders = craft.getRemainingItems(grid);
                    if (remainders.size() != grid.size()) return Optional.empty();
                    for (int i = 0; i < remainders.size(); i++) {
                        var stack = remainders.get(i);
                        if (stack.isEmpty()) continue;
                        // An unchanged implement is reusable, not a freshly manufactured target.
                        var pool = ItemStack.matches(stack, grid.getItem(i)) ? tools : returned;
                        pool.merge(new Key(stack), stack.getCount(), Math::addExact);
                    }
                } else if (recipe.holder().value() instanceof StonecutterRecipe cut) {
                    var input = new SingleRecipeInput(items.getFirst());
                    if (!cut.matches(input, level)) return Optional.empty();
                    output = cut.assemble(input, registries);
                } else return Optional.empty();
                if (output.getCount() != recipe.yield()
                        || !ItemStack.isSameItemSameComponents(output, recipe.output().stack())) return Optional.empty();
                return Optional.of(new Proof(Map.copyOf(returned), Map.copyOf(tools)));
            } catch (RuntimeException | LinkageError unavailable) {
                return Optional.empty();
            }
        });
    }
}
