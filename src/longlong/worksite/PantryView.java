package longlong.worksite;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.level.Level;
import static longlong.worksite.PantryRecipes.Key;
import static longlong.worksite.PantryRecipes.Recipe;

/** Detached display data. Text and the native item grid are projections of exactly the same snapshot. */
public record PantryView(MinecraftServer server, UUID owner, ResourceKey<Level> dimension, long tick,
                         String source, boolean ideas, boolean limited, List<Card> cards, List<Row> reserved) {
    public record Card(String theme, Component title, ItemStack icon, boolean ready,
                       List<String> issues, List<Row> rows, List<Step> steps) {
        /** A link to a matching output, not a claim that every unit came from that step. */
        public int earlierOutput(int current, ItemStack input) {
            for (int i = current - 1; i >= 0; i--) {
                var candidate = steps.get(i);
                if (ItemStack.isSameItemSameComponents(candidate.output(), input)) return i;
                for (var returned : candidate.returns())
                    if (ItemStack.isSameItemSameComponents(returned.item(), input)) return i;
            }
            return -1;
        }
    }
    public record Row(String label, ItemStack item, int amount, int available) {
        public Component text() {
            return PantryView.text("row." + label, name(item), amount, available);
        }
    }

    public record Cell(ItemStack selected, List<ItemStack> options, boolean limited, boolean blank) {}
    public record Step(String id, String type, String kind, int width, int height, List<Cell> cells,
                       ItemStack output, int batches, List<Row> returns, boolean limited, int cookTicks) {
        public Component heatNote() { return text("cook", cookTicks); }
    }

    public static Component text(String key, Object... args) {
        return WorkshopCommands.message("pantry." + key, args);
    }

    public static String id(ItemStack stack) { return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(); }

    public static Component name(ItemStack stack) {
        return stack.getComponentsPatch().isEmpty() ? stack.getHoverName() : text("variant", stack.getHoverName());
    }

    static List<Row> reserved(Map<Key, Integer> withheld) {
        var rows = new ArrayList<Row>();
        add(rows, "held", withheld, Map.of());
        return List.copyOf(rows);
    }

    static Card reference(PantryRecipes recipes, Recipe recipe) {
        var example = recipes.example(recipe);
        if (example.isEmpty() && (recipe.usable() || recipe.kind() == PantryRecipes.Kind.COOK)) {
            String issue = recipes.expired() || recipe.moreExamples() ? "limit" : "conflict";
            return new Card("", Component.literal(recipe.id().toString()), recipe.output().stack().copy(),
                    false, List.of(issue), List.of(), List.of());
        }
        var inputs = example.map(PantryRecipes.Choice::inputs).orElse(List.of());
        var step = step(recipe, inputs, 1, List.of());
        var rows = new ArrayList<Row>();
        var examples = new LinkedHashMap<Key, Integer>();
        for (var cell : step.cells()) {
            if (cell.selected().isEmpty()) continue;
            examples.merge(new Key(cell.selected()), 1, Integer::sum);
        }
        // Grid occurrences are quantities only for recipes with known one-item slot semantics.
        add(rows, recipe.usable() ? "sample" : "example", examples, Map.of());
        return new Card("", text("product", name(step.output()), recipe.yield()), step.output().copy(),
                false, recipe.locked() ? List.of("locked") : List.of(), List.copyOf(rows), List.of(step));
    }

    /** The requested quantity is already the net addition (including when linked from the coach). */
    static Card cooking(PantryRecipes.Choice example, int quantity, Map<Key, Integer> stock) {
        var recipe = example.recipe();
        var input = example.inputs().getFirst();
        int runs = Math.ceilDiv(quantity, recipe.yield());
        int available = stock.getOrDefault(input, 0);
        var rows = List.of(new Row("need", input.stack().copy(), runs, available),
                new Row("available", input.stack().copy(), available, available),
                new Row("gap", input.stack().copy(), Math.max(0, runs - available), available));
        var icon = recipe.output().stack().copy();
        return new Card("", text("product", name(icon), quantity), icon, false, List.of("heat"), rows,
                List.of(step(recipe, example.inputs(), runs, List.of())));
    }

    static Card plan(String theme, PantryPlanner.Plan plan, Map<Key, Integer> stock) {
        var title = Component.empty();
        plan.goals().forEach((key, count) -> {
            if (!title.getSiblings().isEmpty()) title.append(" + ");
            title.append(text("product", name(key.stack()), count));
        });
        var icon = plan.goals().keySet().iterator().next().stack().copy();
        var rows = new ArrayList<Row>();
        boolean unknown = plan.issues().contains(PantryPlanner.Issue.UNKNOWN)
                || plan.issues().contains(PantryPlanner.Issue.LOCKED);
        add(rows, unknown ? "unknown" : "gap", plan.gaps(), Map.of());
        add(rows, "use", plan.used(), stock);
        add(rows, "extra", plan.surplus(), Map.of());
        if (rows.isEmpty() && !plan.ready()) add(rows, "target", plan.goals(), Map.of());
        var steps = new ArrayList<Step>();
        for (var batch : plan.batches()) {
            var returned = new ArrayList<Row>();
            if (plan.ready()) {
                batch.proof().tools().forEach((key, count) ->
                        returned.add(new Row("tool", key.stack().copy(), count, 0)));
                batch.proof().returns().forEach((key, count) ->
                        returned.add(new Row("returned", key.stack().copy(), count * batch.runs(), 0)));
            }
            steps.add(step(batch.choice().recipe(), batch.choice().inputs(), batch.runs(), List.copyOf(returned)));
        }
        for (var recipe : plan.references()) {
            // A rejected furnace input is not a usable one-batch example.
            if (recipe.kind() != PantryRecipes.Kind.COOK) steps.add(step(recipe, List.of(), 1, List.of()));
        }
        var issues = plan.issues().stream().sorted().map(i -> i.name().toLowerCase(Locale.ROOT)).toList();
        return new Card(theme, title, icon, plan.ready(), issues, List.copyOf(rows), List.copyOf(steps));
    }

    private static void add(List<Row> rows, String label, Map<Key, Integer> counts, Map<Key, Integer> stock) {
        counts.forEach((key, count) -> rows.add(new Row(label, key.stack().copy(), count,
                stock.getOrDefault(key, 0))));
    }

    private static Step step(Recipe recipe, List<Key> selected, int runs, List<Row> returned) {
        int index = 0;
        var cells = new ArrayList<Cell>();
        for (var slot : recipe.slots()) {
            var options = slot.options().stream().map(k -> k.stack().copy()).toList();
            var item = ItemStack.EMPTY;
            if (!slot.blank()) {
                if (!selected.isEmpty()) item = selected.get(index++).stack().copy();
                else if (!options.isEmpty()) item = options.getFirst().copy();
            }
            cells.add(new Cell(item, options, slot.limited(), slot.blank()));
        }
        var value = recipe.holder().value();
        var type = BuiltInRegistries.RECIPE_TYPE.getKey(value.getType());
        int ticks = value instanceof AbstractCookingRecipe cooking ? cooking.getCookingTime() : 0;
        return new Step(recipe.id().toString(), type == null ? "?" : type.toString(),
                recipe.kind().name().toLowerCase(Locale.ROOT), recipe.width(), recipe.height(),
                List.copyOf(cells), recipe.output().stack().copyWithCount(recipe.yield()), runs, returned,
                recipe.limited() || !recipe.usable() && recipe.kind() != PantryRecipes.Kind.COOK, ticks);
    }
}
