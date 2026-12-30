package longlong.worksite;

import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;

/** Selection and route contracts against real 1.21.1 recipe resources; no game client or world. */
public final class JournalPickerTest {
    public static void main(String[] args) throws IOException {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var commands = new CommandDispatcher<CommandSourceStack>();
        WorkshopCommands.actions().build().getChildren().forEach(commands.getRoot()::addChild);
        assert JournalPickerDraft.matches("橡木告示牌", "橡牌");
        assert !JournalPickerDraft.matches("橡木告示牌", "牌橡");
        assert JournalPickerDraft.normalize(" Oak_Sign ").equals("oaksign");

        var paper = ResourceLocation.parse("paper");
        var bag = new JournalPickerDraft("bag");
        assert bag.route(null) == null;
        bag.select(paper);
        bag.number("00027");
        route(commands, bag.route(null), "bag minecraft:paper 27");
        bag.number("36000000");
        assert "bag minecraft:paper 36000000".equals(bag.route(null));
        for (var value : List.of("", "0", "36000001", "999999999999", "2 pantry ideas")) {
            bag.number(value);
            assert bag.route(null) == null : value;
        }

        var quote = new JournalPickerDraft("quote");
        quote.select(ResourceLocation.parse("stone"));
        quote.number("4097");
        assert quote.route(null) == null;
        quote.number("4096");
        quote.adjust(64);
        route(commands, quote.route(null), "checkup quote minecraft:stone 4096");

        var stall = new JournalPickerDraft("stall");
        assert stall.route(null) == null;
        assert !stall.select(ResourceLocation.parse("air"));
        assert !stall.select(ResourceLocation.parse("missing:goods"));
        assert stall.select(ResourceLocation.parse("amethyst_shard"));
        stall.number("99");
        route(commands, stall.route(null), "shop open minecraft:amethyst_shard 3");
        assert JournalAction.aim(stall.route(null)) == JournalAction.Aim.BLOCK;
        assert !JournalAction.immediate(stall.route(null));
        stall.clear();
        assert stall.route(null) == null;

        var bagPlan = new JournalPickerDraft("plan");
        bagPlan.select(ResourceLocation.parse("torch"));
        bagPlan.adjust(-1);
        assert bagPlan.amount(bagPlan.selected()) == 1;
        bagPlan.number("12");
        route(commands, bagPlan.route(null), "pantry plan minecraft:torch 12");
        bagPlan.number("257");
        route(commands, bagPlan.route(null), "pantry plan minecraft:torch 256 minecraft:torch 1");
        assert bagPlan.rows() == 2;
        bagPlan.number("1024");
        route(commands, bagPlan.route(null), "pantry plan" + " minecraft:torch 256".repeat(4));
        assert bagPlan.rows() == 4 && !bagPlan.select(paper);
        bagPlan.number("1025");
        assert bagPlan.route(null) == null;
        bagPlan.number("769");
        assert !bagPlan.select(paper);
        bagPlan.adjust(-1);
        assert bagPlan.select(paper);
        assert bagPlan.capacity() == 256;
        bagPlan.number("256");
        bagPlan.adjust(64);
        route(commands, bagPlan.route(null), "pantry plan" + " minecraft:torch 256".repeat(3) + " minecraft:paper 256");
        bagPlan.number("257");
        assert bagPlan.rows() == 5 && bagPlan.invalid() && bagPlan.route(null) == null;
        bagPlan.remove();
        assert bagPlan.capacity() == 1024 && bagPlan.rows() == 3;

        var plan = new JournalPickerDraft("chest");
        var sign = ResourceLocation.parse("oak_sign");
        var fence = ResourceLocation.parse("oak_fence");
        plan.select(sign);
        plan.number("3");
        plan.select(fence);
        plan.number("3");
        plan.select(sign);
        route(commands, plan.route(null), "pantry chest plan minecraft:oak_sign 3 minecraft:oak_fence 3");
        plan.number("257");
        plan.select(fence);
        route(commands, plan.route(null), "pantry chest plan minecraft:oak_sign 256 minecraft:oak_sign 1 minecraft:oak_fence 3");
        assert plan.capacity() == 512;
        plan.number("512");
        route(commands, plan.route(null), "pantry chest plan minecraft:oak_sign 256 minecraft:oak_sign 1"
                + " minecraft:oak_fence 256 minecraft:oak_fence 256");
        plan.number("513");
        assert plan.route(null) == null;
        plan.number("3");
        plan.select(sign);
        plan.number("256");
        plan.select(paper);
        plan.select(ResourceLocation.parse("bucket"));
        assert !plan.select(ResourceLocation.parse("apple"));
        assert plan.items().size() == 4;
        plan.remove();
        assert plan.selected().equals(paper);
        route(commands, plan.route(null), "pantry chest plan minecraft:oak_sign 256 minecraft:oak_fence 3 minecraft:paper 1");
        plan.clear();
        assert plan.items().isEmpty() && plan.route(null) == null;

        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var manager = new RecipeManager(registries);
        var holders = new ArrayList<RecipeHolder<?>>();
        for (String name : List.of("iron_ingot_from_smelting_iron_ore", "iron_ingot_from_blasting_iron_ore",
                "netherite_sword_smithing", "armor_dye")) {
            try (var stream = JournalPickerTest.class.getResourceAsStream("/data/minecraft/recipe/" + name + ".json")) {
                if (stream == null) throw new IOException("Missing recipe " + name);
                var json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                var value = Recipe.CODEC.parse(registries.createSerializationContext(JsonOps.INSTANCE), json).getOrThrow();
                holders.add(new RecipeHolder<>(ResourceLocation.withDefaultNamespace(name), value));
            }
        }
        manager.replaceRecipes(holders);
        var product = ResourceLocation.parse("iron_ingot");
        var form = new JournalPickerDraft("recipe");
        form.select(product);
        assert form.route(null) == null && form.summary(null) == null;
        var found = JournalPicker.recipes(book(manager, registries), product);
        assert found.state() == JournalPicker.State.READY && found.rows().size() == 2 : found;
        for (var option : found.rows()) {
            assert !option.recipe().equals(product) && manager.byKey(option.recipe()).isPresent();
            route(commands, form.route(option), "pantry recipe " + option.recipe());
            route(commands, form.summary(option), "recipe " + option.recipe());
        }
        form.select(paper);
        assert form.route(found.rows().getFirst()) == null && form.summary(found.rows().getFirst()) == null;
        assert JournalPicker.recipes(book(manager, registries), paper).rows().isEmpty();

        var path = "minecraft:netherite_sword_smithing";
        for (var input : List.of("", ":", "minecraft:", "stone", ":stone", "Minecraft:stone", "/craftai recipe " + path,
                "recipe " + path, path + " ", path + " shop close", path + "\n", path + ";stop", path + ":extra",
                "mod:" + "x".repeat(JournalPickerDraft.MAX_RECIPE_ID))) {
            assert JournalPickerDraft.recipeId(input) == null : input;
        }
        assert JournalPickerDraft.recipeId("pack:machines/press_1").toString().equals("pack:machines/press_1");
        var id = JournalPickerDraft.recipeId(path);
        var sword = ResourceLocation.parse("netherite_sword");
        assert JournalPicker.recipes(book(manager, registries), sword).rows().isEmpty();
        var exact = JournalPicker.lookup(book(manager, registries), id);
        assert exact.rows().size() == 1 && exact.rows().getFirst().product().equals(sword) : exact;
        var chosen = exact.rows().getFirst();
        form.select(chosen.product());
        route(commands, form.route(chosen), "pantry recipe " + path);
        route(commands, form.summary(chosen), "recipe " + path);
        assert JournalPicker.lookup(book(manager, registries), sword).rows().isEmpty();
        assert JournalPicker.lookup(book(manager, registries), ResourceLocation.parse("armor_dye")).rows().isEmpty();
        manager.replaceRecipes(List.of());
        assert JournalPicker.recipes(book(manager, registries), product).rows().isEmpty();
        assert JournalPicker.lookup(book(manager, registries), id).rows().isEmpty();
        System.out.println("PASS picker: verified IDs, summary, diagram, shared row budget, stock, ME and stall");
    }

    private static PantryRecipes book(RecipeManager manager, RegistryAccess registries) {
        return new PantryRecipes(manager, registries, null, null, System.nanoTime() + 5_000_000_000L);
    }

    private static void route(CommandDispatcher<CommandSourceStack> commands, String actual, String expected) {
        assert expected.equals(actual) : actual;
        var parsed = commands.parse(actual, (CommandSourceStack) null);
        assert !parsed.getReader().canRead() && parsed.getContext().getCommand() != null : actual;
    }
}
