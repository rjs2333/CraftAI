package longlong.worksite;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import longlong.worksite.WorkshopFeatures.Feature;
import longlong.worksite.client.PantryScreen;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import static longlong.worksite.PantryRecipes.Key;
import static longlong.worksite.PantryView.text;

/** /ourscraft pantry: native recipe diagram, shared bill of materials or three independent ideas. */
public final class Pantry {
    static final int MAX_TARGETS = 4;
    static final int MAX_COUNT = 256;
    static final int PLAN_BUDGET = 8_192;
    private static final long QUERY_NS = 75_000_000L;
    private static volatile Consumer<PantryView> show;

    private Pantry() {}

    @EventBusSubscriber(modid = WorkshopConfig.MOD_ID, value = Dist.CLIENT)
    public static final class Screens {
        @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
            show = PantryScreen::open;
        }
    }

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        return scope("pantry", false)
                .then(Commands.literal("recipe").then(Commands.argument("id", ResourceLocationArgument.id())
                        .suggests((c, b) -> SharedSuggestionProvider.suggestResource(c.getSource().getRecipeNames(), b))
                        .executes(c -> reference(c.getSource(), ResourceLocationArgument.getId(c, "id")))))
                .then(scope("chest", true));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> scope(String name, boolean chest) {
        return Commands.literal(name).executes(c -> calculate(c, chest, 0, false))
                .then(Commands.literal("ideas").executes(c -> calculate(c, chest, 0, false)))
                .then(Commands.literal("plan").then(target(chest, 1)))
                .then(Commands.literal("hand").executes(c -> calculate(c, chest, -1, false))
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, MAX_COUNT))
                                .executes(c -> calculate(c, chest, -1, true))));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, ResourceLocation> target(boolean chest, int n) {
        var count = Commands.argument("count" + n, IntegerArgumentType.integer(1, MAX_COUNT))
                .executes(c -> calculate(c, chest, n, true));
        if (n < MAX_TARGETS) count.then(target(chest, n + 1));
        return Commands.argument("item" + n, ResourceLocationArgument.id())
                .suggests((c, b) -> SharedSuggestionProvider.suggestResource(BuiltInRegistries.ITEM.keySet(), b))
                .executes(c -> calculate(c, chest, n, false)).then(count);
    }

    static boolean allowed(CommandSourceStack source, boolean stock) {
        if (!WorkshopCommands.localOwner(source) || !source.getServer().isSameThread()) return false;
        var player = source.getPlayer();
        return player.isAlive() && !player.isSpectator() && player.serverLevel() == source.getLevel()
                && WorkshopConfig.enabled(Feature.RECIPES) && (!stock || WorkshopConfig.enabled(Feature.INVENTORY));
    }

    static PantryRecipes recipes(ServerPlayer owner) {
        var level = owner.serverLevel();
        var required = level.getGameRules().getBoolean(GameRules.RULE_LIMITED_CRAFTING) ? owner.getRecipeBook() : null;
        return new PantryRecipes(level.getRecipeManager(), level.registryAccess(), level, required,
                System.nanoTime() + QUERY_NS);
    }

    static int reference(CommandSourceStack source, ResourceLocation id) {
        if (!allowed(source, false)) return fail(source, "disabled");
        var owner = source.getPlayer();
        try {
            var recipes = recipes(owner);
            var recipe = recipes.lookup(id);
            if (recipe.isEmpty()) return fail(source, "unreadable", id.toString());
            var card = PantryView.reference(recipes, recipe.get());
            return present(source, "recipe", false, recipes.partial(), List.of(card), List.of());
        } catch (RuntimeException | LinkageError unavailable) {
            return fail(source, "unreadable", id.toString());
        }
    }

    private static int calculate(CommandContext<CommandSourceStack> context, boolean chest, int n, boolean counted) {
        var source = context.getSource();
        if (!allowed(source, true)) return fail(source, "disabled");
        var owner = source.getPlayer();
        try {
            var goals = new LinkedHashMap<Key, Integer>();
            if (n == -1) {
                var hand = owner.getMainHandItem();
                if (hand.isEmpty()) return fail(source, "empty_hand");
                goals.put(new Key(hand), counted ? IntegerArgumentType.getInteger(context, "count") : 1);
            }
            for (int i = 1; i <= n; i++) {
                var id = ResourceLocationArgument.getId(context, "item" + i);
                var item = BuiltInRegistries.ITEM.getOptional(id).orElse(Items.AIR);
                if (item == Items.AIR) return fail(source, "unknown_item", id.toString());
                int amount = i == n && !counted ? 1 : IntegerArgumentType.getInteger(context, "count" + i);
                goals.merge(new Key(new ItemStack(item)), amount, Integer::sum);
            }
            return calculate(source, chest, goals);
        } catch (RuntimeException | LinkageError unavailable) {
            return fail(source, "unavailable");
        }
    }

    /** A single requested net addition. The planner already protects existing units of the target. */
    static int plan(CommandSourceStack source, Key target, int count) {
        if (!allowed(source, true)) return fail(source, "disabled");
        if (count < 1 || count > MAX_COUNT) return fail(source, "unavailable");
        return calculate(source, false, Map.of(target, count));
    }

    private static int calculate(CommandSourceStack source, boolean chest, Map<Key, Integer> goals) {
        var owner = source.getPlayer();
        try {
            var stock = chest ? PantryStock.chest(owner) : PantryStock.bag(owner);
            if (stock == null) return fail(source, "chest_denied");
            var bill = calculate(recipes(owner), stock, goals);
            return present(source, chest ? "chest" : "bag", goals.isEmpty(), bill.limited(),
                    bill.cards(), PantryView.reserved(stock.reserved()));
        } catch (RuntimeException | LinkageError unavailable) {
            return fail(source, "unavailable");
        }
    }

    record Bill(List<PantryView.Card> cards, boolean limited) {}

    /** All callers use the same bounded solver, recipe access policy and stock after reservations. */
    static Bill calculate(PantryRecipes recipes, PantryStock stock, Map<Key, Integer> goals) {
        recipes.index();
        if (goals.isEmpty()) {
            var selection = PantryIdeas.pick(recipes, stock.available());
            var cards = selection.ideas().stream()
                    .map(idea -> PantryView.plan(idea.theme(), idea.plan(), stock.available())).toList();
            return new Bill(cards, selection.limited());
        }
        var plan = new PantryPlanner(recipes, stock.available(), goals).solve(PLAN_BUDGET);
        // Cooking is a display-only alternative, never a source of inventory for the planner or ideas.
        if (goals.size() == 1 && plan.issues().contains(PantryPlanner.Issue.UNKNOWN)) {
            var target = goals.entrySet().iterator().next();
            for (var route : recipes.routes(target.getKey())) {
                var example = recipes.cookingExample(route, stock.available());
                if (example.isEmpty()) continue;
                var card = PantryView.cooking(example.get(), target.getValue(), stock.available());
                return new Bill(List.of(card), recipes.partial());
            }
        }
        return new Bill(List.of(PantryView.plan("", plan, stock.available())),
                recipes.partial() || recipes.expired() || plan.issues().contains(PantryPlanner.Issue.LIMIT));
    }

    private static int present(CommandSourceStack source, String kind, boolean ideas, boolean limited,
                               List<PantryView.Card> cards, List<PantryView.Row> held) {
        var owner = source.getPlayer();
        var view = new PantryView(source.getServer(), owner.getUUID(), owner.serverLevel().dimension(),
                owner.serverLevel().getGameTime(), kind, ideas, limited, cards, held);
        tell(source, text("stamp", text("source." + kind), view.tick()));
        if (!held.isEmpty()) tell(source, rows(held));
        if (ideas) {
            tell(source, cards.isEmpty() ? text("none") : text("choices", cards.size()));
            for (var card : cards) tell(source, text("idea", text("theme." + card.theme()), card.title(), rows(card.rows())));
        } else {
            var card = cards.getFirst();
            boolean reference = kind.equals("recipe");
            String label = reference ? card.steps().isEmpty() ? "unchecked" : "reference"
                    : card.ready() ? "ready" : "estimate";
            tell(source, text(label, card.title()));
            for (String issue : card.issues()) tell(source, text("issue." + issue));
            if (!reference && !card.rows().isEmpty()) tell(source, rows(card.rows()));
            for (var step : card.steps().stream().limit(6).toList()) {
                var link = Component.literal(step.id()).withStyle(style -> style.withColor(ChatFormatting.AQUA)
                        .withClickEvent(JournalReply.link(ClickEvent.Action.SUGGEST_COMMAND,
                                "/craftai pantry recipe " + step.id())));
                tell(source, text("batch", link, step.type(), text("kind." + step.kind()),
                        step.batches(), step.output().getCount(), PantryView.name(step.output())));
                if (!step.returns().isEmpty()) tell(source, rows(step.returns()));
                if (step.cookTicks() > 0) tell(source, step.heatNote());
                if (reference) describe(source, step);
            }
            if (card.steps().size() > 6) tell(source, text("more", card.steps().size() - 6));
        }
        if (limited) tell(source, text("partial"));
        var screen = show;
        if (screen != null) JournalReply.present(owner, () -> screen.accept(view));
        return 1;
    }

    private static void describe(CommandSourceStack source, PantryView.Step step) {
        if (step.limited()) tell(source, text("reference_partial"));
        var row = new ArrayList<String>();
        for (int index = 0; index < step.cells().size(); index++) {
            var cell = step.cells().get(index);
            row.add(cell.blank() ? "·" : cell.selected().isEmpty() ? "?" : PantryView.id(cell.selected()));
            if (row.size() == step.width() || index + 1 == step.cells().size()) {
                tell(source, Component.literal(String.join(" | ", row)));
                row.clear();
            }
        }
    }

    private static Component rows(List<PantryView.Row> rows) {
        var line = Component.empty();
        for (var row : rows.stream().limit(9).toList()) {
            if (!line.getSiblings().isEmpty()) line.append(" · ");
            line.append(row.text());
        }
        if (rows.size() > 9) line.append(" …");
        return line;
    }

    private static void tell(CommandSourceStack source, Component message) {
        source.sendSuccess(() -> message, false);
    }

    private static int fail(CommandSourceStack source, String key, Object... args) {
        source.sendFailure(text(key, args));
        return 0;
    }
}
