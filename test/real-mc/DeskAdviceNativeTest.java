package longlong.worksite;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.serialization.JsonOps;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.AdvancementTree;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.stats.RecipeBook;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import static longlong.worksite.DeskAdvicePantry.Query;
import static longlong.worksite.PantryRecipes.Key;

/** Uses the locked recipe assets, client language, slots and actual command parsers; never starts a world. */
public final class DeskAdviceNativeTest {
    private static final CommandDispatcher<CommandSourceStack> COMMANDS = new CommandDispatcher<>();
    private static RegistryAccess registries;

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        COMMANDS.register(Commands.literal("ourscraft").then(Pantry.command()).then(Checkup.command()).then(PackCoach.command()));
        names(args);
        recipes();
        otherRoutes();
        System.out.println("PASS DeskAdvice native: exact names, live recipes, bag, shortage, safe links, machine and coach");
    }

    private static void names(String[] args) throws Exception {
        assert DeskAdvicePantry.resolve(Query.parse("recipe:minecraft:torch")).item() == Items.TORCH;
        for (var bad : List.of("minecraft:air", "pack:missing")) {
            var refusal = DeskAdvicePantry.resolve(Query.parse("recipe:" + bad));
            assert refusal.item() == null && !refusal.refusal().contains(bad);
        }
        var original = Language.getInstance();
        var constructor = ClientLanguage.class.getDeclaredConstructor(Map.class, boolean.class);
        constructor.setAccessible(true);
        var translations = new HashMap<String, String>();
        if (args.length > 0) {
            try (var stream = Files.newInputStream(Path.of(args[0]))) {
                Language.loadFromJson(stream, translations::put);
            }
        } else {
            translations.put(Items.TORCH.getDescriptionId(), "火把");
            translations.put(Items.SEA_LANTERN.getDescriptionId(), "海晶灯");
        }
        var ask = Query.parse("plan-name:12:火把");
        try {
            Language.inject(constructor.newInstance(Map.copyOf(translations), false));
            var torch = DeskAdvicePantry.resolve(ask);
            assert torch.item() == Items.TORCH : torch.refusal();
            assert DeskAdvicePantry.resolve(Query.parse("recipe-name:海晶灯")).item() == Items.SEA_LANTERN;
            assert DeskAdvicePantry.resolve(Query.parse("recipe-name:海晶")).item() == null;
            translations.put(Items.SOUL_TORCH.getDescriptionId(), "火把");
            Language.inject(constructor.newInstance(Map.copyOf(translations), false));
            var duplicate = DeskAdvicePantry.resolve(ask);
            assert duplicate.item() == null && duplicate.refusal().contains("完整物品 ID");
            System.out.println("ClientLanguage: " + translations.size() + " keys; registry: " + BuiltInRegistries.ITEM.size());
        } finally {
            Language.inject(original);
        }
        assert DeskAdvicePantry.resolve(ask).item() == null;
    }

    private static JsonObject data(String path) throws Exception {
        try (var stream = DeskAdviceNativeTest.class.getResourceAsStream("/data/" + path + ".json")) {
            if (stream == null) throw new AssertionError("Missing fixture asset: " + path);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static void recipes() throws Exception {
        var tags = new HashMap<TagKey<Item>, List<Holder<Item>>>();
        for (var name : List.of("c:rods/wooden", "minecraft:stone_tool_materials", "minecraft:planks")) {
            var id = ResourceLocation.parse(name);
            var items = new ArrayList<Holder<Item>>();
            for (var value : data(id.getNamespace() + "/tags/item/" + id.getPath()).getAsJsonArray("values")) {
                if (value.isJsonObject() && !value.getAsJsonObject().get("required").getAsBoolean()) continue;
                items.add(BuiltInRegistries.ITEM.getHolder(ResourceLocation.parse(value.getAsString())).orElseThrow());
            }
            tags.put(TagKey.create(Registries.ITEM, id), items);
        }
        BuiltInRegistries.ITEM.bindTags(tags);
        var manager = new RecipeManager(registries);
        var recipes = new ArrayList<RecipeHolder<?>>();
        for (var name : List.of("crafting_table", "torch", "sea_lantern", "stick", "oak_slab", "coal", "coal_block",
                "iron_ingot_from_smelting_iron_ore", "stone_brick_slab_from_stone_stonecutting")) {
            var json = data("minecraft/recipe/" + name);
            var value = Recipe.CODEC.parse(registries.createSerializationContext(JsonOps.INSTANCE), json).getOrThrow();
            recipes.add(new RecipeHolder<>(ResourceLocation.withDefaultNamespace(name), value));
        }
        manager.replaceRecipes(recipes);
        afterTrade(manager);
        var book = index(manager, null);
        var torch = key(Items.TORCH);
        var sea = key(Items.SEA_LANTERN);
        String one = link(DeskAdvicePantry.recipe(book, torch));
        assert one.contains("minecraft:coal×1") && one.contains("minecraft:stick×1")
                && one.contains("minecraft:torch×4") && one.endsWith("recipe minecraft:torch") : one;
        String lamp = link(DeskAdvicePantry.recipe(book, sea));
        assert lamp.contains("minecraft:prismarine_crystals×5") && lamp.contains("minecraft:prismarine_shard×4") : lamp;
        assert link(DeskAdvicePantry.recipe(book, key(Items.IRON_INGOT))).contains("热源另备");
        assert link(DeskAdvicePantry.recipe(book, key(Items.STONE_BRICK_SLAB))).contains("切石机");

        var named = new ItemStack(Items.STICK, 3);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("私密|/op user\n123, 45, 678"));
        var bag = PantryStock.count(List.of(new ItemStack(Items.COAL, 3), named, new ItemStack(Items.TORCH, 64),
                new ItemStack(Items.DIAMOND, 64)), null, 0, item -> 0).available();
        String ready = link(DeskAdvicePantry.plan(book, bag, torch, 12));
        assert ready.contains("够料") && ready.contains("3 批") && ready.contains("minecraft:coal×3")
                && ready.endsWith("plan minecraft:torch 12") && !ready.contains("diamond") : ready;
        assert named.getCount() == 3 && named.has(DataComponents.CUSTOM_NAME);
        String maximum = link(DeskAdvicePantry.plan(book, Map.of(key(Items.COAL), 64, key(Items.STICK), 64), torch, 256));
        assert maximum.contains("64 批") && maximum.endsWith("plan minecraft:torch 256") : maximum;
        String nested = link(DeskAdvicePantry.plan(book, Map.of(key(Items.CHARCOAL), 3, key(Items.OAK_PLANKS), 2), torch, 12));
        assert nested.contains("够料") && nested.contains("minecraft:oak_planks×2") : nested;
        var stock = Map.of(key(Items.PRISMARINE_CRYSTALS), 4, key(Items.PRISMARINE_SHARD), 4, sea, 1);
        String gap = link(DeskAdvicePantry.plan(book, stock, sea, 1));
        assert gap.contains("还缺") && gap.contains("minecraft:prismarine_crystals×1") : gap;
        assert link(DeskAdvicePantry.plan(book, Map.of(key(Items.OAK_PLANKS), 6), key(Items.OAK_SLAB), 7))
                .contains("多出 5 个");
        String leftover = link(DeskAdvicePantry.leftovers(book, Map.of(key(Items.OAK_PLANKS), 3)));
        assert leftover.contains("minecraft:oak_slab×6") && leftover.contains("minecraft:oak_planks×3") : leftover;
        assert link(DeskAdvicePantry.leftovers(book, Map.of())).contains("没有余料");
        assert !link(DeskAdvicePantry.leftovers(book, Map.of(key(Items.OAK_PLANKS), 2))).contains("余料够做");
        var locked = index(manager, new RecipeBook());
        assert DeskAdvicePantry.recipe(locked, torch).contains("没有能确认");
        assert link(DeskAdvicePantry.plan(locked, bag, torch, 12)).contains("未解锁");
        var timeout = new PantryRecipes(manager, registries, null, null, System.nanoTime() - 1);
        timeout.index();
        assert DeskAdvicePantry.recipe(timeout, torch).contains("没查全");
        assert link(DeskAdvicePantry.plan(timeout, bag, torch, 12)).contains("不能确定");
        System.out.println(lamp);
        System.out.println(ready);
        String missing = link(DeskAdvicePantry.plan(book, Map.of(key(Items.COAL), 2, key(Items.STICK), 3), torch, 12));
        assert missing.contains("循环") && missing.contains("直接做还缺：minecraft:coal×1") : missing;
        System.out.println(missing);

        var ingredients = NonNullList.of(Ingredient.EMPTY, Ingredient.of(Items.DIAMOND));
        var recipe = new ShapelessRecipe("", CraftingBookCategory.MISC, new ItemStack(Items.TORCH, 7), ingredients);
        var id = ResourceLocation.parse("my_pack:lights/special");
        manager.replaceRecipes(List.of(new RecipeHolder<>(id, recipe)));
        var changed = link(DeskAdvicePantry.recipe(index(manager, null), torch));
        assert changed.contains("minecraft:diamond×1") && changed.contains("minecraft:torch×7")
                && changed.endsWith("recipe my_pack:lights/special") : changed;
        manager.replaceRecipes(List.of());
        assert DeskAdvicePantry.recipe(index(manager, null), torch).contains("没有能确认");
    }

    // The shared stall fixture has already completed a real trade before /coach is called.
    private static void afterTrade(RecipeManager manager) throws Exception {
        var tree = new AdvancementTree();
        var progress = new HashMap<AdvancementHolder, AdvancementProgress>();
        for (String path : List.of("adventure/root", "adventure/trade", "adventure/summon_iron_golem",
                "adventure/trade_at_world_height", "story/root", "story/mine_stone")) {
            var json = data("minecraft/advancement/" + path);
            var value = Advancement.CODEC.parse(registries.createSerializationContext(JsonOps.INSTANCE), json).getOrThrow();
            var state = new AdvancementProgress();
            state.update(value.requirements());
            if (path.equals("adventure/trade")) state.grantProgress("traded");
            progress.put(new AdvancementHolder(ResourceLocation.withDefaultNamespace(path), value), state);
        }
        tree.addAll(progress.keySet());
        var visible = PackCoachVanilla.advancements(tree, progress::get);
        assert visible.stream().map(r -> r.id().getPath()).toList().equals(
                List.of("adventure/summon_iron_golem", "adventure/trade_at_world_height"));
        var id = ResourceLocation.parse("minecraft:crafting_table");
        var recipe = (ShapedRecipe)manager.byKey(id).orElseThrow().value();
        for (int n : List.of(3, 4)) {
            var bag = List.of(new ItemStack(Items.OAK_PLANKS, n - 1), new ItemStack(Items.BIRCH_PLANKS));
            var kit = PackCoachVanilla.kit(id, recipe, registries, bag);
            assert kit != null && kit.gap() == 4 - n;
            var grid = PackCoachVanilla.sample(recipe, bag);
            assert recipe.matches(grid, null) && recipe.assemble(grid, registries).is(Items.CRAFTING_TABLE);
            assert grid.getItem(n - 1).is(Items.BIRCH_PLANKS) && bag.getFirst().getCount() == n - 1;
            var choices = PackCoachVanilla.withStarter(kit, visible);
            assert choices.size() == 3 && choices.subList(1, 3).equals(visible);
            String summary = link(DeskAdvice.route(false, choices));
            assert summary.contains("minecraft:crafting_table") && summary.contains(n == 3 ? "还缺 1 件" : "材料够了");
            System.out.println(summary);
        }
        progress.forEach((holder, state) -> {
            if (holder.id().getPath().equals("story/root")) state.grantProgress("crafting_table");
        });
        var next = PackCoachVanilla.advancements(tree, progress::get);
        assert next.size() == 3 && next.getFirst().id().getPath().equals("story/mine_stone");
        assert DeskAdvice.route(false, next).endsWith("minecraft:story/mine_stone");
    }

    private static void otherRoutes() throws Exception {
        var furnace = new FurnaceBlockEntity(new BlockPos(123, 45, 678), Blocks.FURNACE.defaultBlockState());
        var sample = CheckupMachine.furnace(furnace, null, registries);
        assert link(DeskAdvice.diagnosis("minecraft:furnace", sample)).contains("进料槽是空的");
        var unsafe = Component.literal("私密|/op user\n123, 45, 678");
        var route = new PackCoach.Route(ResourceLocation.parse("ftbquests:ca21"), unsafe, unsafe, unsafe, unsafe, unsafe, 1);
        String brief = link(DeskAdvice.route(true, List.of(route)));
        assert brief.contains("还缺 1 件") && brief.endsWith("coach ftbquests:ca21") : brief;
        var hidden = new PackCoach.Route(route.id(), unsafe, unsafe, unsafe, unsafe, unsafe, -1);
        assert !link(DeskAdvice.route(true, List.of(hidden))).contains("背包");
        var advancement = new PackCoach.Route(ResourceLocation.parse("minecraft:story/mine_stone"),
                unsafe, unsafe, unsafe, unsafe, unsafe, -1);
        assert link(DeskAdvice.route(false, List.of(advancement))).endsWith("coach minecraft:story/mine_stone");
        assert link(DeskAdvice.route(true, List.of(advancement))).endsWith("coach");
        assert link(DeskAdvice.route(true, null)).contains("不支持");
        assert link(DeskAdvice.route(false, List.of())).contains("没找到");
    }

    private static PantryRecipes index(RecipeManager manager, RecipeBook unlocks) {
        var book = new PantryRecipes(manager, registries, null, unlocks, System.nanoTime() + 5_000_000_000L);
        book.index();
        return book;
    }

    private static Key key(Item item) { return new Key(new ItemStack(item)); }

    private static String link(String text) {
        assert !text.isBlank() && text.length() <= 230 && !text.matches("(?s).*[\\p{C}|].*") : text;
        assert !text.contains("私密") && !text.contains("/op") && !text.contains("123, 45, 678") : text;
        int start = text.indexOf("/ourscraft ");
        assert start >= 0 : text;
        var parse = COMMANDS.parse(text.substring(start + 1), (CommandSourceStack)null);
        assert !parse.getReader().canRead() && parse.getContext().getLastChild().getCommand() != null : text;
        return text;
    }
}
