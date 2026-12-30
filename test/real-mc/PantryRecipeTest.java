package longlong.worksite;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Holder;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.stats.RecipeBook;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CookingBookCategory;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import static longlong.worksite.PantryRecipes.Key;

/** Vanilla 1.21.1 and pinned NeoForge recipe/tag data, matching and remainders; no world or game client. */
public final class PantryRecipeTest {
    private static RegistryAccess registries;

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        commands();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var tags = new LinkedHashMap<TagKey<Item>, List<Holder<Item>>>();
        for (String name : List.of("planks", "oak_logs", "birch_logs", "c:rods/wooden", "c:eggs", "c:nuggets/iron")) {
            var id = ResourceLocation.parse(name);
            var entries = new ArrayList<Holder<Item>>();
            for (var value : read(id.getNamespace() + "/tags/item/" + id.getPath()).getAsJsonArray("values")) {
                if (value.isJsonObject() && !value.getAsJsonObject().get("required").getAsBoolean()) continue;
                entries.add(BuiltInRegistries.ITEM.getHolder(ResourceLocation.parse(value.getAsString())).orElseThrow());
            }
            tags.put(TagKey.create(Registries.ITEM, id), entries);
        }
        BuiltInRegistries.ITEM.bindTags(tags);
        var recipes = new ArrayList<RecipeHolder<?>>();
        for (String name : List.of("oak_sign", "oak_fence", "stick", "stick_from_bamboo_item",
                "oak_planks", "birch_planks", "birch_sign", "birch_fence", "birch_slab", "birch_stairs",
                "oak_slab", "oak_stairs", "oak_trapdoor", "cake", "lantern", "iron_ingot_from_smelting_iron_ore",
                "stone_brick_slab_from_stone_stonecutting", "iron_block", "coal", "coal_block", "bucket")) {
            var json = read("minecraft/recipe/" + name);
            var decoded = Recipe.CODEC.parse(registries.createSerializationContext(JsonOps.INSTANCE), json).getOrThrow();
            recipes.add(new RecipeHolder<>(ResourceLocation.withDefaultNamespace(name), decoded));
        }
        var manager = new RecipeManager(registries);
        manager.replaceRecipes(recipes);
        var catalog = index(manager);
        var oak = key(Items.OAK_PLANKS);
        var birch = key(Items.BIRCH_PLANKS);
        var sticks = key(Items.STICK);
        var sign = key(Items.OAK_SIGN);
        var fence = key(Items.OAK_FENCE);
        var stock = Map.of(oak, 10, birch, 2);
        var goals = new LinkedHashMap<Key, Integer>();
        goals.put(sign, 3);
        goals.put(fence, 3);
        var chest = List.of(new ItemStack(Items.OAK_PLANKS, 10), new ItemStack(Items.BIRCH_PLANKS, 2),
                new ItemStack(Items.STICK, 3));
        var protectedStock = PantryStock.count(chest, sticks, 3, item -> item == Items.STICK ? 2 : 0);
        assert protectedStock.available().equals(stock) && protectedStock.reserved().equals(Map.of(sticks, 3));
        var joint = plan(catalog, protectedStock.available(), goals);
        assert joint.ready() : joint;
        assert chest.getFirst().getCount() == 10 && chest.get(1).getCount() == 2 && chest.getLast().getCount() == 3;
        var named = new ItemStack(Items.STICK, 6);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Keepsake"));
        var variants = List.of(new ItemStack(Items.STICK, 3), new ItemStack(Items.STICK, 5), named);
        var floors = PantryStock.count(variants, sticks, 3, item -> 5);
        assert floors.available().equals(Map.of(sticks, 3, new Key(named), 6));
        assert floors.reserved().equals(Map.of(sticks, 5));
        assert PantryStock.count(variants, sticks, 9, item -> 2).available().equals(Map.of(new Key(named), 6));
        assert joint.used().equals(stock) && joint.surplus().equals(Map.of(sticks, 1));
        assert joint.batches().size() == 3;
        assert joint.batches().getFirst().choice().inputs().equals(List.of(birch, birch));
        var pattern = joint.batches().get(1).choice().recipe();
        assert pattern.width() == 3 && pattern.height() == 3 && pattern.slots().get(6).blank()
                && pattern.slots().get(8).blank() && pattern.id().toString().equals("minecraft:oak_sign");
        var reference = PantryView.reference(catalog, pattern);
        assert reference.rows().size() == 2 && reference.rows().getFirst().amount() == 6;
        assert reference.rows().getLast().item().is(Items.STICK) && reference.rows().getLast().amount() == 1;
        var card = PantryView.plan("", joint, stock);
        assert card.ready() && card.steps().size() == 3;
        var first = card.steps().getFirst();
        assert first.id().equals("minecraft:stick") && first.type().equals("minecraft:crafting");
        assert first.cells().size() == 2 && first.cells().getFirst().selected().is(Items.BIRCH_PLANKS);
        assert first.cells().getFirst().options().stream().anyMatch(i -> i.is(Items.OAK_PLANKS));
        assert card.steps().get(1).cells().get(6).blank() && card.steps().get(1).cells().get(8).blank();
        assert card.earlierOutput(1, card.steps().get(1).cells().get(7).selected()) == 0;
        assert card.earlierOutput(2, sticks.stack()) == 0 && card.earlierOutput(2, oak.stack()) == -1;
        for (var row : card.rows()) ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, row.text()).getOrThrow();
        var ideas = PantryIdeas.pick(catalog, stock).ideas();
        assert ideas.size() == 3 && ideas.stream().map(PantryIdeas.Idea::theme).distinct().count() == 3;
        assert ideas.stream().allMatch(idea -> idea.plan().ready() && !idea.plan().used().isEmpty());
        assert PantryIdeas.pick(catalog, Map.of(oak, 3)).ideas().size() == 1;
        assert PantryIdeas.pick(catalog, Map.of(oak, 2)).ideas().isEmpty();
        assert PantryIdeas.pick(catalog, Map.of()).ideas().isEmpty();
        var shortOak = plan(catalog, Map.of(oak, 9, birch, 2), goals);
        assert !shortOak.ready() && shortOak.gaps().equals(Map.of(oak, 1)) : shortOak.gaps();
        assert plan(catalog, Map.of(oak, 10, birch, 1, sticks, 3), goals).ready();
        var shortChest = PantryStock.count(List.of(chest.getFirst(), new ItemStack(Items.BIRCH_PLANKS),
                chest.getLast()), sticks, 3, item -> 0);
        var shortBirch = plan(catalog, shortChest.available(), goals);
        assert !shortBirch.ready() && shortBirch.gaps().equals(Map.of(birch, 1)) : shortBirch.gaps();
        assert shortBirch.surplus().isEmpty() && shortBirch.used().equals(shortChest.available());
        assert shortBirch.batches().getFirst().choice().inputs().equals(List.of(birch, birch));
        var toppedUp = new LinkedHashMap<>(shortChest.available());
        shortBirch.gaps().forEach((key, n) -> toppedUp.merge(key, n, Integer::sum));
        assert plan(catalog, toppedUp, goals).ready() && chest.getLast().getCount() == 3;
        var purchase = PantryView.plan("", shortBirch, shortChest.available());
        assert !purchase.ready() && purchase.rows().getFirst().label().equals("gap")
                && purchase.rows().getFirst().item().is(Items.BIRCH_PLANKS)
                && purchase.rows().getFirst().amount() == 1;
        assert purchase.rows().stream().noneMatch(row -> row.item().is(Items.OAK_LOG) || row.label().equals("extra"));
        var mixed = plan(catalog, Map.of(oak, 1, birch, 1), Map.of(sticks, 1));
        assert mixed.ready() && mixed.surplus().get(sticks) == 3;
        var both = plan(catalog, Map.of(oak, 2, key(Items.BAMBOO), 2), Map.of(sticks, 5));
        assert both.ready() && both.batches().size() == 2 && both.surplus().isEmpty();
        assert both.batches().getLast().choice().recipe().id().getPath().equals("stick_from_bamboo_item");
        var nested = plan(catalog, Map.of(key(Items.OAK_LOG), 3), goals);
        assert nested.ready() && nested.surplus().equals(Map.of(sticks, 1));
        var slabs = plan(catalog, Map.of(oak, 6), Map.of(key(Items.OAK_SLAB), 7));
        assert slabs.ready() && slabs.batches().getFirst().runs() == 2 && slabs.surplus().get(key(Items.OAK_SLAB)) == 5;
        var cut = plan(catalog, Map.of(key(Items.STONE), 1), Map.of(key(Items.STONE_BRICK_SLAB), 2));
        assert cut.ready() && cut.batches().getFirst().choice().recipe().kind() == PantryRecipes.Kind.CUT;
        var hot = plan(catalog, Map.of(key(Items.IRON_ORE), 1), Map.of(key(Items.IRON_INGOT), 1));
        assert !hot.ready() && hot.issues().contains(PantryPlanner.Issue.UNKNOWN);
        var ingredients = Map.of(key(Items.MILK_BUCKET), 3, key(Items.SUGAR), 2,
                key(Items.EGG), 1, key(Items.WHEAT), 3);
        var cake = plan(catalog, ingredients, Map.of(key(Items.CAKE), 1));
        assert cake.ready() && cake.surplus().equals(Map.of(key(Items.BUCKET), 3));
        var order = new LinkedHashMap<Key, Integer>();
        order.put(key(Items.BUCKET), 3);
        order.put(key(Items.CAKE), 1);
        for (var targets : List.of(order, order.reversed())) {
            var bothGoals = plan(catalog, ingredients, targets);
            assert bothGoals.ready() && bothGoals.used().equals(ingredients) : bothGoals.issues();
            assert bothGoals.batches().size() == 1 && bothGoals.surplus().isEmpty();
        }
        order.put(key(Items.BUCKET), 4);
        assert !plan(catalog, ingredients, order).ready();
        var incomplete = new LinkedHashMap<>(ingredients);
        incomplete.remove(key(Items.EGG));
        order.put(key(Items.BUCKET), 3);
        var conditional = plan(catalog, incomplete, order);
        assert !conditional.ready() && conditional.gaps().equals(Map.of(key(Items.EGG), 1));
        assert conditional.surplus().isEmpty() && PantryView.plan("", conditional, incomplete).steps().stream()
                .allMatch(s -> s.returns().isEmpty()) : "unmade cake cannot provide current inventory";
        var coal = key(Items.COAL);
        var block = key(Items.COAL_BLOCK);
        // A coach shortfall is a net addition, not the full task count or a second discount on held items.
        var linked = PantryStock.count(List.of(new ItemStack(Items.COAL_BLOCK, 2), new ItemStack(Items.COAL, 10)),
                coal, 1, item -> 0);
        var bill = Pantry.calculate(new PantryRecipes(manager, registries, null, null, System.nanoTime() + 5_000_000_000L),
                linked, Map.of(block, Math.toIntExact(PackCoachRules.gap(4, 1, 2, true))));
        var one = bill.cards().getFirst();
        assert one.ready() && one.steps().size() == 1 && one.steps().getFirst().batches() == 1;
        assert one.rows().size() == 1 && one.rows().getFirst().item().is(Items.COAL)
                && one.rows().getFirst().amount() == 9 && one.rows().getFirst().available() == 9;
        assert linked.reserved().equals(Map.of(coal, 1)) && linked.available().get(block) == 2;
        for (int loose : List.of(0, 8, 9)) {
            var bag = new LinkedHashMap<Key, Integer>();
            bag.put(block, 1);
            if (loose > 0) bag.put(coal, loose);
            var net = plan(catalog, bag, Map.of(block, 1));
            assert net.ready() == (loose == 9) && !net.used().containsKey(block) : net;
            if (loose < 9) assert net.gaps().equals(Map.of(coal, 9 - loose)) : net.gaps();
        }
        assert plan(catalog, Map.of(block, 1), Map.of(coal, 9)).ready();
        assert !plan(catalog, Map.of(block, 1, coal, 9), Map.of(block, 1, coal, 9)).ready();
        assert !plan(catalog, Map.of(sign, 3), Map.of(sign, 3)).ready();
        assert !new PantryPlanner(catalog, stock, goals).solve(1).ready();
        var locked = new PantryRecipes(manager, registries, null, new RecipeBook(), System.nanoTime() + 1_000_000_000L);
        locked.index();
        assert plan(locked, stock, goals).issues().contains(PantryPlanner.Issue.LOCKED);
        assert PantryIdeas.pick(locked, stock).ideas().isEmpty();
        var timeout = new PantryRecipes(manager, registries, null, null, System.nanoTime() - 1);
        timeout.index();
        assert timeout.partial() && plan(timeout, stock, goals).issues().contains(PantryPlanner.Issue.LIMIT);
        customRecipes(manager);
        backtrack(manager);
        cooking(manager);
        System.out.println("PASS PantryRecipeTest: vanilla assets, joint inventory, substitutions, remainders, limits, reload");
    }

    private static void cooking(RecipeManager manager) throws IOException {
        var stone = key(Items.STONE);
        var cobble = key(Items.COBBLESTONE);
        var decoded = Recipe.CODEC.parse(registries.createSerializationContext(JsonOps.INSTANCE),
                read("minecraft/recipe/stone")).getOrThrow();
        var vanilla = new RecipeHolder<>(stone.id(), decoded);
        manager.replaceRecipes(List.of(vanilla));
        var bag = PantryStock.count(List.of(new ItemStack(Items.STONE, 2)), null, 0, i -> 0);
        int linked = Math.toIntExact(PackCoachRules.gap(4, 1, 2, true));
        var coach = bill(manager, bag, Map.of(stone, linked));
        assert !coach.ready() && coach.issues().equals(List.of("heat"));
        assert coach.rows().stream().map(PantryView.Row::label).toList().equals(List.of("need", "available", "gap"));
        assert coach.rows().stream().map(PantryView.Row::amount).toList().equals(List.of(1, 0, 1));
        var step = coach.steps().getFirst();
        assert step.batches() == 1 && step.cookTicks() == 200 && step.type().equals("minecraft:smelting");
        assert step.cells().getFirst().selected().is(Items.COBBLESTONE) && step.output().is(Items.STONE);
        assert step.heatNote().equals(PantryView.text("cook", 200));
        var chest = PantryStock.count(List.of(new ItemStack(Items.COBBLESTONE, 4),
                new ItemStack(Items.STONE, 32)), cobble, 3, item -> item == Items.COBBLESTONE ? 2 : 0);
        var two = bill(manager, chest, Map.of(stone, 2));
        assert !two.ready() && two.steps().getFirst().batches() == 2;
        assert two.rows().stream().allMatch(row -> row.item().is(Items.COBBLESTONE));
        assert two.rows().stream().map(PantryView.Row::amount).toList().equals(List.of(2, 1, 1));
        assert chest.reserved().get(cobble) == 3 && chest.available().get(stone) == 32;
        for (var row : two.rows()) ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, row.text()).getOrThrow();
        assert !plan(index(manager), chest.available(), Map.of(stone, 1)).ready();
        assert PantryIdeas.pick(index(manager), chest.available()).ideas().isEmpty();
        var multi = bill(manager, chest, Map.of(stone, 1, key(Items.BREAD), 1));
        assert !multi.ready() && !multi.issues().contains("heat") && !multi.rows().isEmpty();

        var other = new RecipeHolder<>(ResourceLocation.parse("pack:other"), new SmeltingRecipe("",
                CookingBookCategory.BLOCKS, Ingredient.of(Items.COBBLESTONE), new ItemStack(Items.GLASS), 0, 100));
        manager.replaceRecipes(List.of(vanilla, other));
        var conflict = bill(manager, chest, Map.of(stone, 2));
        assert !conflict.ready() && conflict.issues().contains("unknown") && conflict.steps().isEmpty();
        assert conflict.rows().size() == 1 && conflict.rows().getFirst().label().equals("target");
        var batch = new RecipeHolder<>(ResourceLocation.parse("pack:batch"), new SmeltingRecipe("",
                CookingBookCategory.BLOCKS, Ingredient.of(Items.COBBLESTONE, Items.ANDESITE),
                new ItemStack(Items.STONE, 2), 0, 90));
        manager.replaceRecipes(List.of(other, batch));
        var input = PantryStock.count(List.of(new ItemStack(Items.ANDESITE, 3)), null, 0, i -> 0);
        var rounded = bill(manager, input, Map.of(stone, 5));
        assert !rounded.ready() && rounded.steps().getFirst().batches() == 3;
        assert rounded.steps().getFirst().cookTicks() == 90 && rounded.steps().getFirst().output().getCount() == 2;
        assert rounded.rows().getFirst().item().is(Items.ANDESITE) && rounded.rows().getLast().amount() == 0;
        System.out.println("PASS cooking reference: coach 4-1-2, net stock 2/1/1, heat unknown, conflict and batches");
    }

    private static PantryView.Card bill(RecipeManager manager, PantryStock stock, Map<Key, Integer> targets) {
        var recipes = new PantryRecipes(manager, registries, null, null, System.nanoTime() + 5_000_000_000L);
        return Pantry.calculate(recipes, stock, targets).cards().getFirst();
    }

    private static void commands() {
        var commands = new CommandDispatcher<CommandSourceStack>();
        commands.register(Pantry.command());
        for (String command : List.of("pantry recipe pack:carpentry/table", "pantry plan oak_slab",
                "pantry chest plan minecraft:oak_sign 3 minecraft:oak_fence 3",
                "pantry plan oak_slab 12 pack:lamp 4 itemframes:tile 256 minecraft:stick 2")) {
            var parsed = commands.parse(command, (CommandSourceStack)null);
            assert !parsed.getReader().canRead() && parsed.getContext().getCommand() != null : command;
        }
        for (String command : List.of("pantry plan oak_planks -1", "pantry plan oak_planks 257",
                "pantry plan a 1 b 1 c 1 d 1 e 1")) {
            var parsed = commands.parse(command, (CommandSourceStack)null);
            assert parsed.getReader().canRead() || parsed.getContext().getCommand() == null : command;
        }
    }

    private static void backtrack(RecipeManager manager) {
        // Birch sorts before oak; its mandatory use is hidden two recipes deep, beyond direct earmarking.
        var label = custom("label", new ItemStack(Items.PAPER), Ingredient.of(Items.OAK_PLANKS, Items.BIRCH_PLANKS),
                Ingredient.of(Items.INK_SAC));
        var core = custom("core", new ItemStack(Items.DIAMOND), Ingredient.of(Items.BIRCH_PLANKS));
        var jewel = custom("jewel", new ItemStack(Items.EMERALD), Ingredient.of(Items.DIAMOND));
        manager.replaceRecipes(List.of(label, core, jewel));
        var stock = Map.of(key(Items.OAK_PLANKS), 1, key(Items.BIRCH_PLANKS), 1, key(Items.INK_SAC), 1);
        var goals = new LinkedHashMap<Key, Integer>();
        goals.put(key(Items.PAPER), 1);
        goals.put(key(Items.EMERALD), 1);
        var result = plan(index(manager), stock, goals);
        assert result.ready() && result.used().equals(stock);
        assert result.batches().getFirst().choice().inputs().getFirst().equals(key(Items.OAK_PLANKS));
    }

    private static void customRecipes(RecipeManager manager) {
        var named = new ItemStack(Items.PAPER);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Voucher"));
        var voucher = new Key(named);
        named.setCount(30);
        assert voucher.stack().getCount() == 1 && !voucher.equals(key(Items.PAPER));
        var wool = Ingredient.of(Items.WHITE_WOOL);
        var blue = Ingredient.of(Items.BLUE_WOOL);
        var dye = Ingredient.of(Items.BLUE_DYE);
        var in = Ingredient.of(Items.INK_SAC);
        var result = new ItemStack(Items.BOOK);
        var route = custom("ticket", voucher.stack(), wool, blue, dye, in);
        var alternate = custom("other", voucher.stack(), Ingredient.of(Items.DIAMOND));
        var loop = custom("cycle", new ItemStack(Items.DIAMOND), Ingredient.of(Items.EMERALD));
        var cycle = custom("cycle2", new ItemStack(Items.EMERALD), Ingredient.of(Items.DIAMOND));
        manager.replaceRecipes(List.of(route, alternate, loop, cycle));
        var catalog = index(manager);
        var stock = Map.of(key(Items.WHITE_WOOL), 1, key(Items.BLUE_WOOL), 1,
                key(Items.BLUE_DYE), 1, key(Items.INK_SAC), 1);
        var ticket = plan(catalog, stock, Map.of(voucher, 1));
        assert ticket.ready() && ticket.batches().getFirst().choice().recipe().id().toString().equals("pack:ticket");
        assert !plan(catalog, stock, Map.of(key(Items.PAPER), 1)).ready();
        var cycles = plan(catalog, Map.of(), Map.of(key(Items.EMERALD), 1));
        assert !cycles.ready() && cycles.issues().contains(PantryPlanner.Issue.LOOP);
        manager.replaceRecipes(List.of(custom("winner", result, wool, blue, dye, in), route));
        var reloaded = index(manager);
        var winner = manager.getAllRecipesFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING).getFirst();
        var rejected = winner.id().getPath().equals("winner") ? voucher : key(Items.BOOK);
        var overlap = plan(reloaded, stock, Map.of(rejected, 1));
        assert !overlap.ready() && overlap.issues().contains(PantryPlanner.Issue.CONFLICT);
        assert overlap.batches().isEmpty() && overlap.used().isEmpty() && overlap.surplus().isEmpty()
                && overlap.gaps().isEmpty() : "no shopping list for an unverified route";
        var rejectedRecipe = reloaded.routes(rejected).getFirst();
        var refused = PantryView.reference(reloaded, reloaded.lookup(rejectedRecipe.id()).orElseThrow());
        assert refused.issues().contains("conflict") && refused.steps().isEmpty() && refused.rows().isEmpty();
        assert PantryView.plan("", overlap, stock).steps().isEmpty();

        // The first sample is shadowed. A different input of this exact recipe still works.
        var fixed = custom("fixed", result, Ingredient.of(Items.COAL));
        var flexible = custom("flexible", voucher.stack(), Ingredient.of(Items.COAL, Items.CHARCOAL));
        manager.replaceRecipes(List.of(fixed, flexible));
        var alternatives = index(manager);
        var selected = PantryView.reference(alternatives, alternatives.lookup(flexible.id()).orElseThrow());
        assert selected.issues().isEmpty() && selected.steps().getFirst().id().equals("pack:flexible");
        assert selected.steps().getFirst().cells().getFirst().selected().is(Items.CHARCOAL);
        assert selected.rows().getFirst().item().is(Items.CHARCOAL);
        manager.replaceRecipes(List.of());
        assert !plan(index(manager), stock, Map.of(voucher, 1)).ready();
    }

    private static RecipeHolder<?> custom(String path, ItemStack output, Ingredient... ingredients) {
        var slots = NonNullList.<Ingredient>create();
        slots.addAll(List.of(ingredients));
        return new RecipeHolder<>(ResourceLocation.fromNamespaceAndPath("pack", path),
                new ShapelessRecipe("", CraftingBookCategory.MISC, output, slots));
    }

    private static PantryRecipes index(RecipeManager manager) {
        var catalog = new PantryRecipes(manager, registries, null, null, System.nanoTime() + 5_000_000_000L);
        catalog.index();
        return catalog;
    }

    private static PantryPlanner.Plan plan(PantryRecipes catalog, Map<Key, Integer> stock, Map<Key, Integer> goals) {
        return new PantryPlanner(catalog, stock, goals).solve(8_192);
    }

    private static Key key(Item item) { return new Key(new ItemStack(item)); }

    private static JsonObject read(String path) throws IOException {
        try (var stream = PantryRecipeTest.class.getResourceAsStream("/data/" + path + ".json")) {
            if (stream == null) throw new IOException("Missing vanilla data: " + path);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
