package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

/** Observe one currently loaded, fixed Ars apparatus recipe without inspecting a station. */
public final class ArsApparatusApi {
    private static final String MOD = "ars_nouveau";
    private static final String VERSION = "5.14.0";
    private static final String TYPE = "ars_nouveau:enchanting_apparatus";
    private static final String FIXED = "com.hollingsworth.arsnouveau.common.crafting.recipes.EnchantingApparatusRecipe";
    private static final int MAX_PEDESTALS = 16;
    private static final long MAX_LUA_INTEGER = 9_007_199_254_740_991L;

    private ArsApparatusApi() {}

    public record ArsApparatusQuery(@Doc("Exact current recipe ID, not an item or recipe type ID.") String id) {}

    public record ArsApparatusSelector(@Doc("One item, one item tag, or empty if unverified.") String kind,
                           @Doc("Registry ID without a tag # prefix.") String id,
                           @Doc("One item for this requirement; -1 when unverified.") int count) {}

    public record ArsApparatusOutput(@Doc("Declared fixed result item, not held stock or proof of production.") String item,
                         @Doc("Declared quantity; -1 when unverified.") int count) {}

    public record ArsApparatusRecipeObservation(
            @Doc("effective_exact, invalid_id, missing_recipe, wrong_recipe_type, unsupported_recipe, unavailable, mod_unavailable, version_unsupported or adapter_unavailable.") String status,
            @Doc("Exact recipe ID; empty when unverified.") String id,
            @Doc("Center reagent placed in the apparatus, not on an auxiliary pedestal.") ArsApparatusSelector reagent,
            @Doc("One entry per pedestal requirement. Repeated rows are intentional; no placement order is implied.") List<ArsApparatusSelector> pedestals,
            @Doc("Fixed plain output declared by the current recipe.") ArsApparatusOutput result,
            @Doc("Declared Source cost, not available Source. -1 when unverified.") int source_cost,
            @Doc("Logical server observation tick; -1 when unverified.") long tick) {}

    @Fn("Read a fixed Ars Nouveau Enchanting Apparatus recipe by exact ID from this world's current recipe manager.")
    @Example("return workshop.ars.apparatus_recipe('kubejs:enchanting_apparatus/unobtainium_allthemodium_alloy_block')")
    @Note("Requires Ars Nouveau 5.14.0. Does not measure Source, inspect pedestals, start a craft, or verify production.")
    @Note("Single item/tag selectors and a fixed plain result only. Recipes that copy reagent components are withheld.")
    public static ArsApparatusRecipeObservation apparatus_recipe(ServerCall call, ArsApparatusQuery query) {
        if (call.isReplay()) return unavailable("unavailable");
        var body = call.her();
        if (body == null || !body.serverLevel().getServer().isSameThread() || Observer.authorized(body, Feature.RECIPES) == null) {
            return unavailable("unavailable");
        }
        if (query == null || !Policy.registryId(query.id())) return unavailable("invalid_id");
        var mod = ModList.get().getModContainerById(MOD);
        if (mod.isEmpty()) return unavailable("mod_unavailable");
        try {
            var version = IModInfo.class.getMethod("getVersion").invoke(mod.get().getModInfo());
            if (version == null || !VERSION.equals(version.toString())) return unavailable("version_unsupported");
            var level = body.serverLevel();
            var holder = level.getRecipeManager().byKey(ResourceLocation.parse(query.id())).orElse(null);
            if (holder == null) return unavailable("missing_recipe");
            var recipe = holder.value();
            var type = BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType());
            if (type == null || !TYPE.equals(type.toString())) return unavailable("wrong_recipe_type");
            return describe(holder.id().toString(), recipe, level.registryAccess(), level.getGameTime());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (e instanceof InvocationTargetException wrapped && wrapped.getCause() instanceof Error error
                    && !(error instanceof LinkageError)) throw error;
            return unavailable("adapter_unavailable");
        }
    }

    static ArsApparatusRecipeObservation describe(String id, Recipe<?> recipe, HolderLookup.Provider registries, long tick)
            throws ReflectiveOperationException {
        var api = recipe.getClass();
        // Do not run the matcher/assemble for subclasses, conditions, or reagent-dependent results.
        if (!FIXED.equals(api.getName()) || !Boolean.FALSE.equals(api.getMethod("keepNbtOfReagent").invoke(recipe))
                || !(api.getMethod("reagent").invoke(recipe) instanceof Ingredient reagent)
                || !(api.getMethod("pedestalItems").invoke(recipe) instanceof List<?> rows)
                || rows.size() > MAX_PEDESTALS
                || !(api.getMethod("sourceCost").invoke(recipe) instanceof Integer source) || source < 0) {
            return unavailable("unsupported_recipe");
        }
        // getValues/isCustom are NeoForge 21.1 additions; do not expand tag members or encode arbitrary alternatives.
        var isCustom = Ingredient.class.getMethod("isCustom");
        var values = Ingredient.class.getMethod("getValues");
        var center = selector(reagent, isCustom, values);
        if (center == null) return unavailable("unsupported_recipe");
        var pedestals = new ArrayList<ArsApparatusSelector>(rows.size());
        for (var row : rows) {
            if (!(row instanceof Ingredient ingredient)) return unavailable("unsupported_recipe");
            var material = selector(ingredient, isCustom, values);
            if (material == null) return unavailable("unsupported_recipe");
            pedestals.add(material);
        }
        var result = recipe.getResultItem(registries); // Native getter returns a copy of the fixed output.
        if (result == null || result.isEmpty() || !result.getComponentsPatch().isEmpty()) {
            return unavailable("unsupported_recipe");
        }
        return exact(id, center, pedestals, new ArsApparatusOutput(itemId(result), result.getCount()), source, tick);
    }

    @Fn("Read the native shared Source storage of one nearby approved Ars Nouveau station.")
    @Example("return workshop.ars.source_storage(12, 65, -8)")
    @Note("Ars Nouveau 5.14.0. Original finite Source Jar only. Zero is a measured empty jar, -1 is unknown.")
    @Note("Shared storage is not a face connection: no relay/range inference, transfer, initialization, or placement.")
    public static ArsSourceApi.ArsSourceReading source_storage(ServerCall call, ArsSourceApi.ArsSourceTarget query) {
        return ArsSourceApi.read(call,query);
    }

    private static ArsApparatusSelector selector(Ingredient ingredient, Method isCustom, Method values)
            throws ReflectiveOperationException {
        if (!Boolean.FALSE.equals(isCustom.invoke(ingredient))
                || !(values.invoke(ingredient) instanceof Object[] xs) || xs.length != 1) return null;
        if (xs[0] == null) return null;
        var value = xs[0].getClass();
        // The patched runtime exposes these public value records; the SRG compile JAR does not.
        if ("net.minecraft.world.item.crafting.Ingredient$TagValue".equals(value.getName())
                && value.getMethod("tag").invoke(xs[0]) instanceof TagKey<?> tag) {
            return new ArsApparatusSelector("tag", tag.location().toString(), 1);
        }
        if ("net.minecraft.world.item.crafting.Ingredient$ItemValue".equals(value.getName())
                && value.getMethod("item").invoke(xs[0]) instanceof ItemStack stack && !stack.isEmpty()
                && stack.getCount() == 1 && stack.getComponentsPatch().isEmpty()) {
            return new ArsApparatusSelector("item", itemId(stack), 1);
        }
        return null;
    }

    private static String itemId(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    static ArsApparatusRecipeObservation unavailable(String status) {
        return new ArsApparatusRecipeObservation(status, "", new ArsApparatusSelector("", "", -1), List.of(), new ArsApparatusOutput("", -1), -1, -1);
    }

    static ArsApparatusRecipeObservation exact(String id, ArsApparatusSelector reagent, List<ArsApparatusSelector> pedestals, ArsApparatusOutput result, int source, long tick) {
        if (!Policy.registryId(id) || !valid(reagent) || pedestals == null || pedestals.size() > MAX_PEDESTALS
                || result == null || !Policy.registryId(result.item) || result.count <= 0
                || source < 0 || tick < 0 || tick > MAX_LUA_INTEGER) return unavailable("unsupported_recipe");
        for (var row : pedestals) if (!valid(row)) return unavailable("unsupported_recipe");
        return new ArsApparatusRecipeObservation("effective_exact", id, reagent, List.copyOf(pedestals), result, source, tick);
    }

    private static boolean valid(ArsApparatusSelector material) {
        return material != null && ("tag".equals(material.kind) || "item".equals(material.kind))
                && Policy.registryId(material.id) && material.count == 1;
    }
}
