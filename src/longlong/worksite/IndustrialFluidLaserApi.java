package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

/** Optional, exact current-world Industrial Foregoing fluid laser recipe inspection. */
public final class IndustrialFluidLaserApi {
    private static final String MOD = "industrialforegoing";
    private static final String VERSION = "1.21-3.6.40";
    private static final String TYPE = MOD + ":laser_drill_fluid";
    private static final String NATIVE = "com.buuz135.industrial.recipe.LaserDrillFluidRecipe";
    private static final int MAX_ROWS = 16, MAX_FILTER = 32, MAX_MB = 1_000_000;
    private static final long MAX_LUA_INTEGER = 9_007_199_254_740_991L;

    private IndustrialFluidLaserApi() {}

    public record IndustrialFluidLaserQuery(@Doc("Exact current fluid laser recipe ID, not a fluid ID.") String id) {}

    public record IndustrialFluidLaserCondition(@Doc("Declared inclusive drill depth lower bound.") int depth_min,
                            @Doc("Declared inclusive drill depth upper bound.") int depth_max,
                            @Doc("Declared relative lottery weight, not a probability.") int weight,
                            @Doc("Biome tag allowlist; IDs without #.") List<String> biome_tags_allow,
                            @Doc("Biome tag denylist; IDs without #.") List<String> biome_tags_deny,
                            @Doc("Dimension TYPE allowlist, not world keys.") List<String> dimension_types_allow,
                            @Doc("Dimension TYPE denylist, not world keys.") List<String> dimension_types_deny) {}

    public record IndustrialFluidLaserResult(
            @Doc("effective_exact, unavailable, invalid_id, mod_unavailable, version_unsupported, missing_recipe, wrong_recipe_type, unsupported_recipe, or adapter_unavailable.") String status,
            @Doc("Verified recipe ID, or empty when not verified.") String id,
            @Doc("Declared exact fluid registry ID.") String fluid,
            @Doc("Declared recipe yield in mB, not a production receipt. -1 means unknown.") int amount_mb,
            @Doc("Lens selector kind: item or tag.") String lens_kind,
            @Doc("Lens item ID or tag ID without #.") String lens,
            @Doc("Entity selector kind: none, type, or tag.") String entity_kind,
            @Doc("Entity type ID or tag ID without #; empty for none.") String entity,
            @Doc("Declared ordered depth and rarity rules; not a machine eligibility result.") List<IndustrialFluidLaserCondition> conditions,
            @Doc("Logical server observation tick, or -1 when withheld.") long tick) {}

    @Fn("Read one approved Industrial Foregoing fluid laser base/head pair and its actual output tank.")
    @Example("return workshop.industrial.fluid_laser_site(0,64,2,2,64,2)")
    @Note("The native head's cached target is not a promise of activity; a recipe or progress bar is not evidence of fluid production.")
    @Note("No searches, chunk loads, target refresh, entity probing, side changes, filling or draining.")
    public static IndustrialFluidLaserSiteApi.FluidLaserSite fluid_laser_site(
            ServerCall call,IndustrialFluidLaserSiteApi.FluidLaserPair pair) {
        return IndustrialFluidLaserSiteApi.inspect(call,pair);
    }

    @Fn("Read the current exact Industrial Foregoing fluid laser drill recipe and declared conditions.")
    @Example("return workshop.industrial.fluid_laser_recipe('allthemods:industrialforegoing/laser_drill_fluid/ether_gas')")
    @Note("Reads current server recipe only. No drill, entity proximity, tank, FE, or production is tested. Filters are biome tags and dimension types. The native evaluator tries rows in order and uses a nonempty allowlist instead of the denylist.")
    @Note("Requires Industrial Foregoing 3.6.40. Unrecognized formats (including custom catalysts, composite fluid outputs and entity data predicates) are withheld.")
    public static IndustrialFluidLaserResult fluid_laser_recipe(ServerCall call, IndustrialFluidLaserQuery query) {
        if (call.isReplay()) return withheld("unavailable");
        var body = call.her();
        if (body == null) return withheld("unavailable");
        var level = body.serverLevel();
        if (!level.getServer().isSameThread() || Observer.authorized(body, Feature.RECIPES) == null) return withheld("unavailable");
        if (query == null || !Policy.registryId(query.id())) return withheld("invalid_id");
        var mod = ModList.get().getModContainerById(MOD);
        if (mod.isEmpty()) return withheld("mod_unavailable");
        try {
            var version = IModInfo.class.getMethod("getVersion").invoke(mod.get().getModInfo());
            if (version == null || !VERSION.equals(version.toString())) return withheld("version_unsupported");
            var holder = level.getRecipeManager().byKey(ResourceLocation.parse(query.id())).orElse(null);
            if (holder == null) return withheld("missing_recipe");
            var recipe = holder.value();
            var type = BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType());
            if (type == null || !TYPE.equals(type.toString())) return withheld("wrong_recipe_type");
            return readNative(holder.id().toString(), recipe, level.registryAccess().createSerializationContext(JsonOps.INSTANCE),
                    level.getGameTime());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return withheld("adapter_unavailable");
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    static IndustrialFluidLaserResult readNative(String id, Object recipe, DynamicOps<JsonElement> ops, long tick)
            throws ReflectiveOperationException {
        var api = recipe.getClass();
        if (!NATIVE.equals(api.getName()) || !(api.getField("rarity").get(recipe) instanceof List<?> rows)
                || rows.isEmpty() || rows.size() > MAX_ROWS
                || !(api.getField("catalyst").get(recipe) instanceof Ingredient lens)
                || !Boolean.FALSE.equals(Ingredient.class.getMethod("isCustom").invoke(lens))) {
            return withheld("unsupported_recipe");
        }
        if (!(api.getField("CODEC").get(null) instanceof MapCodec codec)) return withheld("adapter_unavailable");
        // Re-encode the already loaded native object; never read static data files or fetch JEI/wikis.
        var encoded = (JsonElement) codec.codec().encodeStart(ops, recipe).result().orElse(null);
        return project(id, encoded, tick);
    }

    static IndustrialFluidLaserResult project(String id, JsonElement encoded, long tick) {
        if (tick < 0 || tick > MAX_LUA_INTEGER || !Policy.registryId(id) || encoded == null || !encoded.isJsonObject()) {
            return withheld("unsupported_recipe");
        }
        var root = encoded.getAsJsonObject();
        var hasEntity = root.has("entity_data");
        if (!root.keySet().equals(hasEntity ? Set.of("output", "catalyst", "rarity", "entity_data")
                : Set.of("output", "catalyst", "rarity"))) return withheld("unsupported_recipe");
        var out = obj(root.get("output"));
        var lens = selector(root.get("catalyst"), "item");
        if (!shape(out, "fluid", "amount") || lens == null) return withheld("unsupported_recipe");
        var fluid = registry(out.get("fluid"));
        var amount = integer(out.get("amount"));
        if (fluid == null || "minecraft:empty".equals(fluid) || amount == null || amount < 1 || amount > MAX_MB) {
            return withheld("unsupported_recipe");
        }
        var entity = new Selector("none", "");
        if (hasEntity) {
            var e = obj(root.get("entity_data"));
            if (!shape(e, "entity", "data", "display") || !shape(obj(e.get("data")))
                    || (entity = selector(e.get("entity"), "type")) == null
                    || (entity.kind.equals("tag") && entity.id.equals("minecraft:any"))) {
                return withheld("unsupported_recipe");
            }
        }
        var rows = root.get("rarity");
        if (!rows.isJsonArray() || rows.getAsJsonArray().isEmpty() || rows.getAsJsonArray().size() > MAX_ROWS) {
            return withheld("unsupported_recipe");
        }
        var rules = new ArrayList<IndustrialFluidLaserCondition>();
        for (var row : rows.getAsJsonArray()) {
            var o = obj(row);
            if (!shape(o, "depth_min", "depth_max", "weight", "biome_filter", "dimension_filter")) {
                return withheld("unsupported_recipe");
            }
            var min = integer(o.get("depth_min"));
            var max = integer(o.get("depth_max"));
            var weight = integer(o.get("weight"));
            var biome = filter(o.get("biome_filter"));
            var dim = filter(o.get("dimension_filter"));
            if (min == null || max == null || min > max || weight == null || weight < 1 || biome == null || dim == null) {
                return withheld("unsupported_recipe");
            }
            rules.add(new IndustrialFluidLaserCondition(min, max, weight, biome.allow, biome.deny, dim.allow, dim.deny));
        }
        return new IndustrialFluidLaserResult("effective_exact", id, fluid, amount, lens.kind, lens.id, entity.kind, entity.id,
                List.copyOf(rules), tick);
    }

    private record Selector(String kind, String id) {}
    private record Filter(List<String> allow, List<String> deny) {}

    private static Selector selector(JsonElement value, String literalKind) {
        var o = obj(value);
        if (o == null || o.size() != 1) return null;
        var key = o.entrySet().iterator().next().getKey();
        var id = registry(o.get(key));
        return id != null && (key.equals(literalKind) || key.equals("tag")) ? new Selector(key, id) : null;
    }

    private static Filter filter(JsonElement value) {
        var o = obj(value);
        if (!shape(o, "whitelist", "blacklist")) return null;
        var a = ids(o.get("whitelist"));
        var b = ids(o.get("blacklist"));
        return a == null || b == null ? null : new Filter(a, b);
    }

    private static List<String> ids(JsonElement value) {
        if (value == null || !value.isJsonArray() || value.getAsJsonArray().size() > MAX_FILTER) return null;
        var list = new ArrayList<String>();
        for (var row : value.getAsJsonArray()) {
            var id = registry(row);
            if (id == null) return null;
            list.add(id);
        }
        return List.copyOf(list);
    }

    private static String registry(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) return null;
        var string = value.getAsString();
        return Policy.registryId(string) ? string : null;
    }

    private static Integer integer(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return null;
        try { return Integer.valueOf(value.getAsString()); }
        catch (NumberFormatException malformed) { return null; }
    }

    private static JsonObject obj(JsonElement value) {
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : null;
    }

    private static boolean shape(JsonObject object, String... fields) {
        return object != null && object.keySet().equals(Set.of(fields));
    }

    static IndustrialFluidLaserResult withheld(String status) {
        return new IndustrialFluidLaserResult(status, "", "", -1, "", "", "", "", List.of(), -1);
    }
}
