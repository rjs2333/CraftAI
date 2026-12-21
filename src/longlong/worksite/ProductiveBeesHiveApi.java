package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

/** Describes a currently matched hive recipe without making or inspecting a hive, bee, or ItemStack. */
public final class ProductiveBeesHiveApi {
    private static final String MOD = "productivebees";
    private static final String MOD_VERSION = "1.21.1-13.14.0";
    private static final String LIB = "productivelib";
    private static final String LIB_VERSION = "1.21.1-0.2.0";
    private static final String HIVE_TYPE = "productivebees:advanced_beehive";
    private static final String MOD_CLASS = "cy.jdkdigital.productivebees.";
    private static final String HIVE_CLASS = MOD_CLASS + "common.recipe.AdvancedBeehiveRecipe";
    private static final String HIVE_INPUT = MOD_CLASS + "util.BeeHelper$IdentifierInventory";
    private static final String COMPONENT_CLASS = MOD_CLASS + "common.crafting.ingredient.ComponentIngredient";
    private static final String OUTPUT_CLASS = "cy.jdkdigital.productivelib.common.recipe.TagOutputRecipe$ChancedOutput";
    private static final String COMB = "productivebees:configurable_honeycomb";
    private static final String COMB_BLOCK = "productivebees:configurable_comb";
    private static final String BEE_TYPE = "productivebees:bee_type";
    private static final int MAX_RECIPES = 4096;
    private static final int MAX_ROWS = 16;
    private static final int MAX_COUNT = 1_000_000;
    private static final long MAX_LUA_INTEGER = 9_007_199_254_740_991L;

    private ProductiveBeesHiveApi() {}

    public record BeesHiveQuery(@Doc("Exact namespaced bee type ID, not a recipe or item ID.") String bee) {}

    public record BeesHiveDeclaration(
            @Doc("item or tag. A tag does not resolve to an item here.") String kind,
            @Doc("Declared registry item or tag ID, without #.") String selector,
            @Doc("Declared productivebees:bee_type component; empty for rows without a supported bee component.") String bee_type,
            @Doc("Declared minimum count of one successful roll, not observed stock.") int min_count,
            @Doc("Declared maximum count of one successful roll, not observed stock.") int max_count,
            @Doc("Native per-roll chance value from 0 to 1, not observed yield or guaranteed production.") double declared_chance) {}

    public record BeesHiveResult(
            @Doc("effective_declared, invalid_bee, missing_recipe, unsupported_recipe, scope_limit, unavailable, mod_unavailable, version_unsupported or adapter_unavailable.") String status,
            @Doc("Currently matched recipe ID. Empty unless verified.") String recipe_id,
            @Doc("Matched bee ID. Empty unless verified.") String bee,
            @Doc("Raw recipe output declarations, not production, output slots, or a receipt.") List<BeesHiveDeclaration> declarations,
            @Doc("Logical server tick. -1 means unverified.") long tick) {}

    @Fn("Read the current Productive Bees advanced beehive output declarations for one exact bee ID.")
    @Example("return workshop.bees.hive_recipe('productivebees:withered')")
    @Note("Uses the live logical server's advanced-beehive recipe order; requires an authorized companion and Productive Bees 13.14.0.")
    @Note("Reads declarations only. It does not read hives, flowers, bees, upgrades or stock, resolve output tags, or roll production.")
    public static BeesHiveResult hive_recipe(ServerCall call, BeesHiveQuery query) {
        if (call.isReplay()) return unavailable("unavailable");
        var body = call.her();
        if (body == null || !body.serverLevel().getServer().isSameThread() || Observer.authorized(body, Feature.RECIPES) == null) {
            return unavailable("unavailable");
        }
        if (query == null || !Policy.registryId(query.bee())) return unavailable("invalid_bee");
        try {
            var mods = ModList.get();
            var bees = mods.getModContainerById(MOD);
            var lib = mods.getModContainerById(LIB);
            if (bees.isEmpty() || lib.isEmpty()) return unavailable("mod_unavailable");
            // IModInfo's public signature references Maven Version, not part of the add-on's offline SDK.
            var version = IModInfo.class.getMethod("getVersion");
            if (!MOD_VERSION.equals(String.valueOf(version.invoke(bees.get().getModInfo())))
                    || !LIB_VERSION.equals(String.valueOf(version.invoke(lib.get().getModInfo())))) {
                return unavailable("version_unsupported");
            }
            return readCurrent(body.serverLevel(), query.bee());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (e instanceof InvocationTargetException wrapped && wrapped.getCause() instanceof Error error
                    && !(error instanceof LinkageError)) throw error;
            return unavailable("adapter_unavailable");
        }
    }

    private static BeesHiveResult readCurrent(ServerLevel level, String bee) throws ReflectiveOperationException {
        var registered = BuiltInRegistries.RECIPE_TYPE.get(ResourceLocation.parse(HIVE_TYPE));
        if (registered == null) return unavailable("adapter_unavailable");
        // The cast is checked below against the concrete native recipe class before any matches() call.
        @SuppressWarnings("unchecked")
        var type = (RecipeType<Recipe<RecipeInput>>) registered;
        var recipes = level.getRecipeManager().getAllRecipesFor(type);
        if (recipes.size() > MAX_RECIPES) return unavailable("scope_limit");
        if (recipes.isEmpty()) return unavailable("missing_recipe");
        if (recipes.stream().anyMatch(r -> !HIVE_CLASS.equals(r.value().getClass().getName()))) {
            // A different implementation could change which recipe wins, even if another one matches.
            return unavailable("unsupported_recipe");
        }
        var recipeClass = recipes.getFirst().value().getClass();
        var inputType = Class.forName(HIVE_INPUT, false, recipeClass.getClassLoader());
        var input = (RecipeInput) inputType.getConstructor(String.class).newInstance(bee);
        // BeeHelper.getBeeProduce keeps the LAST matching holder. Do not call it; it rolls world RNG.
        var matched = lastMatch(recipes, holder -> holder.value().matches(input, level));
        if (matched == null) return unavailable("missing_recipe");

        // Published ProductiveLib rows are public declarations. Do not call getRecipeOutputs():
        // it resolves tags, populates a cache and Productive Bees can set components on its stacks.
        if (!(recipeClass.getField("itemOutput").get(matched.value()) instanceof List<?> rawRows)
                || rawRows.isEmpty() || rawRows.size() > MAX_ROWS) return unavailable("unsupported_recipe");
        var rowClass = rawRows.getFirst() == null ? null : rawRows.getFirst().getClass();
        if (rowClass == null || !OUTPUT_CLASS.equals(rowClass.getName())) return unavailable("unsupported_recipe");
        var ingredientOf = rowClass.getMethod("ingredient");
        var minOf = rowClass.getMethod("min");
        var maxOf = rowClass.getMethod("max");
        var chanceOf = rowClass.getMethod("chance");
        var customOf = Ingredient.class.getMethod("getCustomIngredient");
        var ops = level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var rows = new ArrayList<BeesHiveDeclaration>(rawRows.size());
        for (Object raw : rawRows) {
            if (raw == null || raw.getClass() != rowClass
                    || !(ingredientOf.invoke(raw) instanceof Ingredient ingredient)
                    || !(minOf.invoke(raw) instanceof Integer min)
                    || !(maxOf.invoke(raw) instanceof Integer max)
                    || !(chanceOf.invoke(raw) instanceof Float chance)) return unavailable("unsupported_recipe");
            var custom = customOf.invoke(ingredient);
            if (custom != null && !COMPONENT_CLASS.equals(custom.getClass().getName())) {
                return unavailable("unsupported_recipe");
            }
            var selector = Ingredient.CODEC_NONEMPTY.encodeStart(ops, ingredient).result().orElse(null);
            var row = declaration(bee, selector, min, max, chance);
            if (row == null) return unavailable("unsupported_recipe");
            rows.add(row);
        }
        return observed(matched.id().toString(), bee, rows, level.getGameTime());
    }

    static <T> T lastMatch(List<T> recipeOrder, Predicate<T> matches) {
        T last = null;
        for (T recipe : recipeOrder) if (matches.test(recipe)) last = recipe;
        return last;
    }

    static BeesHiveDeclaration declaration(String bee, JsonElement encoded, int min, int max, double chance) {
        if (!(encoded instanceof JsonObject selector) || !Policy.registryId(bee)
                || min < 0 || max < min || max > MAX_COUNT || !Double.isFinite(chance) || chance < 0 || chance > 1) {
            return null;
        }
        if (selector.size() == 1 && selector.has("tag")) {
            var tag = string(selector.get("tag"));
            return Policy.registryId(tag) ? new BeesHiveDeclaration("tag", tag, "", min, max, chance) : null;
        }
        if (selector.size() == 1 && selector.has("item")) {
            var item = string(selector.get("item"));
            return Policy.registryId(item) && !"minecraft:air".equals(item) && !COMB.equals(item) && !COMB_BLOCK.equals(item)
                    ? new BeesHiveDeclaration("item", item, "", min, max, chance) : null;
        }
        if (selector.size() != 3 || !"productivebees:component".equals(string(selector.get("type")))
                || !(selector.get("components") instanceof JsonObject components) || components.size() != 1
                || !bee.equals(string(components.get(BEE_TYPE)))) return null;
        var items = selector.get("items");
        if (items instanceof JsonArray array && array.size() == 1) items = array.get(0);
        var item = string(items);
        if (!COMB.equals(item) && !COMB_BLOCK.equals(item)) return null;
        // For a comb, reject conflicting/missing components instead of predicting native stack rewriting.
        return new BeesHiveDeclaration("item", item, bee, min, max, chance);
    }

    private static String string(JsonElement element) {
        return element instanceof JsonPrimitive p && p.isString() ? p.getAsString() : null;
    }

    static BeesHiveResult observed(String id, String bee, List<BeesHiveDeclaration> rows, long tick) {
        if (!Policy.registryId(id) || !Policy.registryId(bee) || rows.isEmpty() || rows.size() > MAX_ROWS
                || tick < 0 || tick > MAX_LUA_INTEGER) return unavailable("unsupported_recipe");
        return new BeesHiveResult("effective_declared", id, bee, List.copyOf(rows), tick);
    }

    static BeesHiveResult unavailable(String status) {
        return new BeesHiveResult(status, "", "", List.of(), -1);
    }
}
