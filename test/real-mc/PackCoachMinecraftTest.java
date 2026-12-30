package longlong.worksite;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.serialization.JsonOps;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.AdvancementTree;
import net.minecraft.advancements.AdvancementType;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.advancements.critereon.ImpossibleTrigger;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapedRecipePattern;

/** Native 1.21.1 evaluator, ingredients, Brigadier and network components; no loaded world required. */
public final class PackCoachMinecraftTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        var root = dispatcher.register(Commands.literal("craftai").then(PackCoach.command()));
        dispatcher.register(Commands.literal("ourscraft").redirect(root));
        for (String input : List.of("craftai coach", "ourscraft coach", "ourscraft coach minecraft:story/mine_stone",
                "craftai coach ftbquests:1122abc", "craftai coach book ftbquests:1122abc",
                "craftai coach pantry ftbquests:ca11 00000000-0000-0000-0000-000000000001",
                "ourscraft coach me ftbquests:ca11 00000000-0000-0000-0000-000000000001",
                "craftai coach recipe ourscraft:kit/crafting_table")) {
            var parse = dispatcher.parse(input, null);
            assert parse.getContext().getLastChild().getCommand() != null && !parse.getReader().canRead() : input;
        }
        for (String input : List.of("craftai coach submit abc", "craftai coach claim all", "craftai coach book :!",
                "craftai coach ftbquests:ff /say no", "craftai coach ftbquests:ABC",
                "craftai coach pantry ftbquests:ca11 minecraft:stone 4", "craftai coach me ftbquests:ca11",
                "craftai coach me ftbquests:ca11 00000000-0000-0000-0000-000000000001 4")) {
            var parse = dispatcher.parse(input, null);
            assert parse.getContext().getLastChild().getCommand() == null || parse.getReader().canRead() : input;
        }
        checkTree();
        checkBag();
        System.out.println("PASS coach: native visibility, progress, command parsing, safe clicks and starter recipes");
    }

    private static AdvancementHolder entry(AdvancementHolder parent, String id, boolean hidden) {
        var result = Advancement.Builder.advancement()
                .display(Items.STONE, Component.literal(id), Component.literal("Step " + id),
                        null, AdvancementType.TASK, false, false, hidden)
                .addCriterion("one", CriteriaTriggers.IMPOSSIBLE.createCriterion(new ImpossibleTrigger.TriggerInstance()))
                .addCriterion("two", CriteriaTriggers.IMPOSSIBLE.createCriterion(new ImpossibleTrigger.TriggerInstance()));
        if (parent != null) result.parent(parent);
        return result.build(ResourceLocation.parse(id));
    }

    private static void checkTree() {
        var root = entry(null, "minecraft:story/root", false);
        var a = entry(root, "minecraft:story/a", false);
        var b = entry(root, "minecraft:story/b", false);
        var c = entry(root, "minecraft:story/c", false);
        var d = entry(root, "minecraft:story/d", false);
        var secret = entry(root, "minecraft:story/0_hidden", true);
        var unrelated = entry(root, "anotherpack:modded", false);
        var later = entry(a, "minecraft:story/aa", false);
        var all = List.of(root, a, b, c, d, secret, unrelated, later);
        var tree = new AdvancementTree();
        tree.addAll(all);
        Map<AdvancementHolder, AdvancementProgress> progress = new HashMap<>();
        for (var holder : all) {
            var state = new AdvancementProgress();
            state.update(holder.value().requirements());
            progress.put(holder, state);
        }
        assert PackCoachVanilla.advancements(tree, progress::get).isEmpty();
        progress.get(root).grantProgress("one");
        progress.get(root).grantProgress("two");
        progress.get(d).grantProgress("one");
        var routes = PackCoachVanilla.advancements(tree, progress::get);
        assert routes.stream().map(PackCoach.Route::id).toList().equals(List.of(d.id(), a.id(), b.id()));
        assert routes.getFirst().progress().getString().contains("1/2");
        progress.get(a).grantProgress("one");
        progress.get(a).grantProgress("two");
        routes = PackCoachVanilla.advancements(tree, progress::get);
        assert routes.stream().map(PackCoach.Route::id).toList().equals(List.of(d.id(), later.id(), b.id()));
        var click = PackCoach.card(routes.getFirst());
        var encoded = ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, click).getOrThrow();
        var decoded = ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        var event = decoded.getStyle().getClickEvent();
        assert event.getAction() == ClickEvent.Action.RUN_COMMAND;
        assert event.getValue().equals("/craftai coach minecraft:story/d");
        assert !encoded.toString().contains("hidden");
        var hostile = Component.literal("safe\nname").withStyle(style ->
                style.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/say injected")));
        var clean = PackCoach.label(hostile);
        assert clean.getStyle().getClickEvent() == null && !clean.getString().contains("\n");
    }

    private static void checkBag() {
        var wood = Ingredient.of(Items.OAK_PLANKS, Items.SPRUCE_PLANKS);
        var pattern = ShapedRecipePattern.of(Map.of('#', wood), "##", "##");
        var table = new ShapedRecipe("", CraftingBookCategory.MISC, pattern, new ItemStack(Items.CRAFTING_TABLE));
        var id = ResourceLocation.withDefaultNamespace("crafting_table");
        var bag = List.of(new ItemStack(Items.OAK_PLANKS, 2), new ItemStack(Items.SPRUCE_PLANKS),
                new ItemStack(Items.STICK, 10));
        var recipe = PackCoachVanilla.kit(id, table, RegistryAccess.EMPTY, bag);
        assert recipe.id().toString().equals("ourscraft:kit/crafting_table");
        assert recipe.target() == null && PackCoachVanilla.starterRecipe(recipe.id()).equals(id);
        var input = PackCoachVanilla.sample(table, bag);
        assert input.items().stream().filter(i -> i.is(Items.SPRUCE_PLANKS)).count() == 1;
        assert PackCoachVanilla.starterRecipe(ResourceLocation.parse("ftbquests:ca11")) == null;
        assert PackCoachVanilla.starterRecipe(ResourceLocation.parse("ourscraft:kit/diamond")) == null;
        var gap = (TranslatableContents) recipe.progress().getContents();
        assert gap.getKey().equals("craftai.command.coach.need") && gap.getArgs()[0].equals(1L);
        var changed = new ShapedRecipe("", CraftingBookCategory.MISC,
                ShapedRecipePattern.of(Map.of('#', wood, 'S', Ingredient.of(Items.STICK)), "#S", "##"),
                new ItemStack(Items.CRAFTING_TABLE));
        assert PackCoachVanilla.kit(id, changed, RegistryAccess.EMPTY, bag) == null;
        var furnace = new ShapedRecipe("", CraftingBookCategory.MISC,
                ShapedRecipePattern.of(Map.of('#', Ingredient.of(Items.COBBLESTONE)), "###", "# #", "###"),
                new ItemStack(Items.FURNACE));
        assert PackCoachVanilla.kit(id, furnace, RegistryAccess.EMPTY, bag) == null;
        var enough = PackCoachVanilla.kit(ResourceLocation.withDefaultNamespace("furnace"),
                furnace, RegistryAccess.EMPTY, List.of(new ItemStack(Items.COBBLESTONE, 8)));
        assert PackCoachVanilla.starterRecipe(enough.id()).equals(ResourceLocation.withDefaultNamespace("furnace"));
        assert ((TranslatableContents) enough.progress().getContents()).getKey().equals("craftai.command.coach.enough");
    }
}
