package longlong.worksite;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import longlong.ledger.BagTarget;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.AdvancementTree;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.advancements.AdvancementVisibilityEvaluator;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.GameRules;
import static longlong.worksite.PackCoach.Route;
import static longlong.worksite.PackCoach.label;
import static longlong.worksite.WorkshopCommands.message;

/** The same visibility evaluator and current progress used by the server for its advancement packets. */
final class PackCoachVanilla {
    private PackCoachVanilla() {}

    static ResourceLocation starterRecipe(ResourceLocation route) {
        if (!route.getNamespace().equals("ourscraft")) return null;
        return switch (route.getPath()) {
            case "kit/crafting_table" -> ResourceLocation.withDefaultNamespace("crafting_table");
            case "kit/furnace" -> ResourceLocation.withDefaultNamespace("furnace");
            default -> null;
        };
    }

    static List<Route> read(ServerPlayer player, boolean recipes) {
        var level = player.serverLevel();
        var server = level.getServer();
        var visible = advancements(server.getAdvancements().tree(), player.getAdvancements()::getOrStartProgress);
        if (!recipes) return visible;

        // Trading can reveal two distant challenges before the owner has even made a table.
        // Keep one useful bag-based route alongside visible advancements, not instead of them.
        var root = server.getAdvancements().get(ResourceLocation.withDefaultNamespace("story/root"));
        boolean hadTable = root != null && player.getAdvancements().getOrStartProgress(root).isDone();
        var bag = player.getInventory().items;
        for (String name : List.of("crafting_table", "furnace")) {
            ResourceLocation id = ResourceLocation.withDefaultNamespace(name);
            boolean table = name.equals("crafting_table");
            if (table && hadTable || WorkshopCommands.count(player, id) > 0
                    || player.getStats().getValue(Stats.ITEM_CRAFTED, table ? Items.CRAFTING_TABLE : Items.FURNACE) > 0)
                continue;
            var holder = server.getRecipeManager().byKey(id);
            if (holder.isEmpty() || level.getGameRules().getBoolean(GameRules.RULE_LIMITED_CRAFTING)
                    && !player.getRecipeBook().contains(holder.get())) continue;
            var value = holder.get().value();
            Route kit = kit(id, value, player.registryAccess(), bag);
            if (kit == null || !visible.isEmpty() && kit.gap() == (table ? 4 : 8)) continue;
            // Test the real mix of planks/stones. For a shortfall only, fill missing slots with the shown example.
            var input = sample((ShapedRecipe)value, bag);
            var match = server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level);
            if (match.isEmpty() || match.get().value() != value) continue;
            var result = match.get().value().assemble(input, player.registryAccess());
            if (!result.isItemEnabled(level.enabledFeatures())
                    || !ItemStack.matches(result, value.getResultItem(player.registryAccess()))) continue;
            return withStarter(kit, visible);
        }
        return visible;
    }

    static List<Route> withStarter(Route starter, List<Route> visible) {
        var routes = new ArrayList<Route>();
        routes.add(starter);
        routes.addAll(visible.subList(0, Math.min(visible.size(), PackCoach.LIMIT - 1)));
        return List.copyOf(routes);
    }

    static CraftingInput sample(ShapedRecipe recipe, List<ItemStack> bag) {
        boolean table = recipe.getWidth() == 2;
        int target = table ? 4 : 8;
        var ingredient = recipe.getIngredients().getFirst();
        var cells = new ArrayList<ItemStack>();
        for (var stack : bag) {
            if (stack.isEmpty() || !ingredient.test(stack)) continue;
            for (int i = 0; i < stack.getCount() && cells.size() < target; i++) cells.add(stack.copyWithCount(1));
            if (cells.size() == target) break;
        }
        while (cells.size() < target) cells.add(new ItemStack(table ? Items.OAK_PLANKS : Items.COBBLESTONE));
        if (!table) cells.add(4, ItemStack.EMPTY);
        return CraftingInput.of(recipe.getWidth(), recipe.getHeight(), cells);
    }

    static List<Route> advancements(AdvancementTree tree, Function<AdvancementHolder, AdvancementProgress> progress) {
        var candidates = new ArrayList<AdvancementNode>();
        for (var root : tree.roots()) {
            if (!vanilla(root) || root.advancement().display().isEmpty()) continue;
            AdvancementVisibilityEvaluator.evaluateVisibility(root, n -> progress.apply(n.holder()).isDone(), (n, shown) -> {
                if (!shown || !vanilla(n) || !hasDisplay(n) || progress.apply(n.holder()).isDone()) return;
                // Parents govern the UI tree, not whether a player is allowed to earn the advancement.
                var parent = n.parent();
                if (parent != null && vanilla(parent) && hasDisplay(parent)
                        && progress.apply(parent.holder()).isDone()) candidates.add(n);
            });
        }
        candidates.sort(Comparator.<AdvancementNode, Boolean>comparing(n -> !progress.apply(n.holder()).hasProgress())
                .thenComparing(n -> !n.holder().id().getPath().startsWith("story/"))
                .thenComparing(n -> n.holder().id()));
        return candidates.stream().limit(PackCoach.LIMIT).map(n -> {
            var display = n.advancement().display().orElseThrow();
            var previous = n.parent().advancement().display().orElseThrow();
            Component status = progress.apply(n.holder()).getProgressText();
            return new Route(n.holder().id(), label(display.getTitle()), label(display.getDescription()),
                    status == null ? message("coach.pending") : status,
                    message("coach.previous", label(previous.getTitle())), null, -1);
        }).toList();
    }

    private static boolean vanilla(AdvancementNode node) {
        return "minecraft".equals(node.holder().id().getNamespace());
    }

    private static boolean hasDisplay(AdvancementNode node) {
        return node.advancement().display().filter(display -> !display.isHidden()).isPresent();
    }

    // A bag gap for one verified pattern, never an assertion that a station is available or a task is done.
    static Route kit(ResourceLocation id, Recipe<?> recipe, HolderLookup.Provider registries, List<ItemStack> bag) {
        boolean table = id.equals(ResourceLocation.withDefaultNamespace("crafting_table"));
        if (!table && !id.equals(ResourceLocation.withDefaultNamespace("furnace"))) return null;
        int size = table ? 2 : 3;
        var result = table ? Items.CRAFTING_TABLE : Items.FURNACE;
        var example = table ? Items.OAK_PLANKS : Items.COBBLESTONE;
        if (!(recipe instanceof ShapedRecipe grid) || grid.getClass() != ShapedRecipe.class
                || grid.getWidth() != size || grid.getHeight() != size || grid.isSpecial()) return null;
        var output = grid.getResultItem(registries);
        if (!output.is(result) || output.getCount() != 1) return null;
        var slots = grid.getIngredients();
        var ingredient = slots.getFirst();
        if (!ingredient.test(new ItemStack(example))) return null;
        for (int i = 0; i < slots.size(); i++) {
            if (!table && i == 4 ? !slots.get(i).isEmpty() : !slots.get(i).equals(ingredient)) return null;
        }
        int target = table ? 4 : 8;
        long count = bag.stream().filter(s -> !s.isEmpty() && ingredient.test(s)).mapToLong(ItemStack::getCount).sum();
        long gap = BagTarget.shortfall(count, target);
        if (gap < 0) return null;
        return new Route(ResourceLocation.fromNamespaceAndPath("ourscraft", "kit/" + id.getPath()),
                message("coach.kit", result.getDescription()),
                message(table ? "coach.table" : "coach.furnace", example.getDescription()),
                gap == 0 ? message("coach.enough") : message("coach.need", gap),
                message("coach.recipe", id), message("coach.kit_bag", count, target), gap);
    }
}
