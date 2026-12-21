package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import com.google.gson.JsonElement;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.fml.ModList;

/** Current pinned Occultism ritual declarations; never inspect or run a ritual in the world. */
public final class OccultismRitualApi {
    private static final String MOD = "occultism";
    private static final String VERSION = "1.228.0";
    private static final String TYPE = "occultism:ritual";
    private static final String NATIVE = "com.klikli_dev.occultism.crafting.recipe.RitualRecipe";
    private static final String CRAFT = "occultism:craft";
    private static final String TAME = "occultism:summon_tamed";
    private static final int MAX_ROWS = 32;
    private static final int MAX_COUNT = 1_000_000;
    private static final long MAX_LUA_INTEGER = 9_007_199_254_740_991L;
    private static final OccultismSelector NONE = new OccultismSelector("", "");

    private OccultismRitualApi() {}

    public record OccultismRecipeQuery(@Doc("Exact effective ritual recipe ID, not an item or entity ID.") String id) {}

    public record OccultismSelector(@Doc("item or tag; empty when absent or unavailable.") String kind,
                           @Doc("Registry ID; tags are not expanded and omit the # prefix.") String selector) {}

    public record OccultismOutcome(@Doc("item or entity; empty when unavailable.") String kind,
                          @Doc("Declared primary item or summoned entity; not present inventory or a receipt.") String id,
                          @Doc("Declared primary count; -1 when unavailable.") int count) {}

    public record OccultismRecipeResult(
            @Doc("effective_definition, unavailable, invalid_id, mod_unavailable, version_unsupported, missing_recipe, wrong_recipe_type, unsupported_recipe, or adapter_unavailable.") String status,
            @Doc("Exact effective recipe ID; empty when unavailable.") String id,
            @Doc("Native ritual behavior ID, not the recipe type.") String ritual_type,
            @Doc("Declared pentacle ID, not proof of a valid structure.") String pentacle,
            @Doc("Declared activation selector; separate from ingredient bowls.") OccultismSelector activation,
            @Doc("One selector per declared ingredient; repeated rows each require a separate item.") List<OccultismSelector> ingredients,
            @Doc("Declared entity tag for sacrifice, or empty if none reported.") String sacrifice_tag,
            @Doc("Separate declared item-use requirement; empty if none reported.") OccultismSelector item_use,
            @Doc("True if a separate runtime start condition is declared. It was not evaluated.") boolean extra_condition,
            @Doc("Primary declared output; does not describe ritual byproducts.") OccultismOutcome outcome,
            @Doc("not_checked; no claim about preparation, success or physical state.") String readiness,
            @Doc("Logical-server observation tick; -1 when unavailable.") long tick) {}

    @Fn("Read a supported Occultism ritual declaration by its effective logical-server recipe ID.")
    @Example("return workshop.occultism.ritual_recipe('occultism:ritual/craft_stable_wormhole')")
    @Note("Occultism 1.228.0 only. Reads the current recipe manager; cannot check or perform ritual readiness, resource availability, capture or completion.")
    @Note("Plain item crafting and fixed tame summon with an egg display entry are supported. An egg displayed for a summon is not a crafting output.")
    public static OccultismRecipeResult ritual_recipe(ServerCall call, OccultismRecipeQuery query) {
        if (call.isReplay()) return unavailable("unavailable");
        var body = call.her();
        if (body == null) return unavailable("unavailable");
        var level = body.serverLevel();
        if (level == null || !level.getServer().isSameThread() || Observer.authorized(body, Feature.RECIPES) == null) {
            return unavailable("unavailable");
        }
        if (query == null || !Policy.registryId(query.id())) return unavailable("invalid_id");
        try {
            var mod = ModList.get().getModContainerById(MOD);
            if (mod.isEmpty()) return unavailable("mod_unavailable");
            // Same approach as the other version-pinned optional adapters: compile without mod jars.
            var version = net.neoforged.neoforgespi.language.IModInfo.class.getMethod("getVersion")
                    .invoke(mod.get().getModInfo());
            if (version == null || !VERSION.equals(version.toString())) return unavailable("version_unsupported");
            var holder = level.getRecipeManager().byKey(ResourceLocation.parse(query.id())).orElse(null);
            if (holder == null) return unavailable("missing_recipe");
            var recipe = holder.value();
            if (!TYPE.equals(id(BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType())))) {
                return unavailable("wrong_recipe_type");
            }
            var api = recipe.getClass();
            if (!NATIVE.equals(api.getName())) return unavailable("unsupported_recipe");
            var ritualType = id(api.getMethod("getRitualType").invoke(recipe));
            if (!CRAFT.equals(ritualType) && !TAME.equals(ritualType)) return unavailable("unsupported_recipe");
            var command = api.getMethod("getCommand").invoke(recipe);
            if (command != null && !"".equals(command)) return unavailable("unsupported_recipe");

            var registry = level.registryAccess();
            var ops = registry.createSerializationContext(JsonOps.INSTANCE);
            // The public NeoForge method is missing from the project's SRG compile fallback.
            var isCustom = Ingredient.class.getMethod("isCustom");
            var activation = selector(api.getMethod("getActivationItem").invoke(recipe), ops, isCustom);
            var raw = recipe.getIngredients();
            if (activation == null || raw.isEmpty() || raw.size() > MAX_ROWS) {
                return unavailable("unsupported_recipe");
            }
            var ingredients = new ArrayList<OccultismSelector>(raw.size());
            for (var ingredient : raw) {
                var row = selector(ingredient, ops, isCustom);
                if (row == null) return unavailable("unsupported_recipe");
                ingredients.add(row);
            }
            var sacrifice = "";
            if (Boolean.TRUE.equals(api.getMethod("requiresSacrifice").invoke(recipe))) {
                var tag = api.getMethod("getEntityToSacrifice").invoke(recipe);
                if (!(tag instanceof TagKey<?> key) || !key.isFor(Registries.ENTITY_TYPE)) {
                    return unavailable("unsupported_recipe");
                }
                sacrifice = key.location().toString();
            }
            var itemUse = NONE;
            if (Boolean.TRUE.equals(api.getMethod("requiresItemUse").invoke(recipe))) {
                itemUse = selector(api.getMethod("getItemToUse").invoke(recipe), ops, isCustom);
                if (itemUse == null) return unavailable("unsupported_recipe");
            }
            // Read the declared result, not the ritual dummy and not a call to assemble/matches.
            var result = recipe.getResultItem(registry);
            if (result == null || result.isEmpty()) return unavailable("unsupported_recipe");
            OccultismOutcome outcome;
            if (CRAFT.equals(ritualType)) {
                if (!result.getComponentsPatch().isEmpty()) return unavailable("unsupported_recipe");
                outcome = new OccultismOutcome("item", id(BuiltInRegistries.ITEM.getKey(result.getItem())), result.getCount());
            } else {
                var entity = api.getMethod("getEntityToSummon").invoke(recipe);
                if (!(result.getItem() instanceof SpawnEggItem)
                        || !(entity instanceof EntityType<?> type)
                        || api.getMethod("getEntityTagToSummon").invoke(recipe) != null
                        || api.getMethod("getEntityNbt").invoke(recipe) != null
                        || api.getMethod("getSpiritJobType").invoke(recipe) != null
                        || !Integer.valueOf(1).equals(api.getMethod("getSummonNumber").invoke(recipe))) {
                    return unavailable("unsupported_recipe");
                }
                // In the pinned SummonRitual, normal spawn eggs are presentation, not delivered items.
                outcome = new OccultismOutcome("entity", id(BuiltInRegistries.ENTITY_TYPE.getKey(type)), 1);
            }
            return definition(holder.id().toString(), ritualType, id(api.getMethod("getPentacleId").invoke(recipe)),
                    activation, ingredients, sacrifice, itemUse, api.getMethod("getCondition").invoke(recipe) != null,
                    outcome, level.getGameTime());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (e instanceof InvocationTargetException wrapped && wrapped.getCause() instanceof Error error
                    && !(error instanceof LinkageError)) throw error;
            return unavailable("adapter_unavailable");
        }
    }

    private static String id(Object value) {
        return value instanceof ResourceLocation location ? location.toString() : "";
    }

    private static OccultismSelector selector(Object value, DynamicOps<JsonElement> ops, Method isCustom)
            throws ReflectiveOperationException {
        if (!(value instanceof Ingredient ingredient) || !Boolean.FALSE.equals(isCustom.invoke(ingredient))) {
            return null;
        }
        return selector(Ingredient.CODEC_NONEMPTY.encodeStart(ops, ingredient).result().orElse(null));
    }

    static OccultismSelector selector(JsonElement encoded) {
        if (encoded == null || !encoded.isJsonObject()) return null;
        var object = encoded.getAsJsonObject();
        if (object.size() != 1) return null;
        for (var kind : List.of("item", "tag")) {
            var value = object.get(kind);
            if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                    && Policy.registryId(value.getAsString())) return new OccultismSelector(kind, value.getAsString());
        }
        return null;
    }

    private static boolean validSelector(OccultismSelector value) {
        return value != null && ("item".equals(value.kind) || "tag".equals(value.kind))
                && Policy.registryId(value.selector);
    }

    static OccultismRecipeResult definition(String id, String type, String pentacle, OccultismSelector activation, List<OccultismSelector> ingredients,
                             String sacrifice, OccultismSelector itemUse, boolean condition, OccultismOutcome outcome, long tick) {
        if (!Policy.registryId(id) || !Policy.registryId(pentacle) || !validSelector(activation)
                || ingredients == null || ingredients.isEmpty() || ingredients.size() > MAX_ROWS
                || ingredients.stream().anyMatch(row -> !validSelector(row))
                || sacrifice == null || (!sacrifice.isEmpty() && !Policy.registryId(sacrifice))
                || !(NONE.equals(itemUse) || validSelector(itemUse)) || outcome == null
                || !Policy.registryId(outcome.id) || outcome.count < 1 || outcome.count > MAX_COUNT
                || !((CRAFT.equals(type) && "item".equals(outcome.kind))
                    || (TAME.equals(type) && "entity".equals(outcome.kind) && outcome.count == 1))
                || tick < 0 || tick > MAX_LUA_INTEGER) return unavailable("unsupported_recipe");
        return new OccultismRecipeResult("effective_definition", id, type, pentacle, activation, List.copyOf(ingredients), sacrifice,
                itemUse, condition, outcome, "not_checked", tick);
    }

    static OccultismRecipeResult unavailable(String status) {
        return new OccultismRecipeResult(status, "", "", "", NONE, List.of(), "", NONE, false, new OccultismOutcome("", "", -1),
                "not_checked", -1);
    }
}
