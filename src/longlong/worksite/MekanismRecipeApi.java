package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;

/** Reads one exact, effective server recipe; no client recipe index or machine action. */
public final class MekanismRecipeApi {
    private static final String CRYSTALLIZING = "mekanism:crystallizing";
    // Lua/Numen numeric transport must be able to represent this value exactly.
    private static final long MAX_LUA_INTEGER = (1L << 53) - 1;

    private MekanismRecipeApi() {}

    public record Query(@Doc("Exact namespaced recipe ID in this world, not an item ID") String id) {}

    public record Entry(
            @Doc("effective_exact, invalid_id, unavailable, mod_unavailable, missing_recipe, wrong_type, unsupported_recipe")
            String status,
            @Doc("Exact recipe ID on success, otherwise empty") String id,
            @Doc("Exact input chemical ID on success, otherwise empty") String chemical,
            @Doc("Chemical amount per operation in Mekanism chemical units; -1 when unknown") long amount,
            @Doc("Exact output item ID on success, otherwise empty") String item,
            @Doc("Items produced per operation; -1 when unknown") int count,
            @Doc("Logical server game tick of this live observation; -1 when unavailable") long tick) {}

    @Fn("Read one effective Mekanism chemical crystallizing recipe from the current world.")
    @Example("return workshop.mekanism.crystallizing('mekanism:processing/lategame/antimatter_pellet/from_gas')")
    @Note("Requires an authorized local workshop companion. Exact chemical inputs only; unknown is not zero.")
    @Note("A recipe is not machine progress or proof of output. Re-read after recipe reload. No movement, consumption or tuning.")
    public static Entry crystallizing(ServerCall call, Query query) {
        if (!Policy.registryId(query.id())) return unavailable("invalid_id");
        if (call.isReplay()) return unavailable("unavailable");
        var body = call.her();
        if (body == null) return unavailable("unavailable");
        var level = body.serverLevel();
        if (!level.getServer().isSameThread() || Observer.authorized(body, Feature.RECIPES) == null) {
            return unavailable("unavailable");
        }
        var type = ResourceLocation.parse(CRYSTALLIZING);
        if (!BuiltInRegistries.RECIPE_TYPE.containsKey(type)) {
            return unavailable("mod_unavailable");
        }
        var id = ResourceLocation.tryParse(query.id());
        if (id == null) return unavailable("invalid_id");
        var entry = level.getRecipeManager().byKey(id);
        if (entry.isEmpty()) return unavailable("missing_recipe");
        var recipe = entry.get().value();
        if (!type.equals(BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType()))) {
            return unavailable("wrong_type");
        }
        // The live serializer is the boundary: no dependency on optional Mekanism classes.
        // Only the known exact-single-chemical, plain item-stack representation is understood.
        try {
            var ops = RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
            return Recipe.CODEC.encodeStart(ops, recipe).result()
                    .map(json -> exact(query.id(), json, level.getGameTime()))
                    .orElseGet(() -> unavailable("unsupported_recipe"));
        } catch (RuntimeException e) {
            return unavailable("unsupported_recipe");
        }
    }

    static Entry unavailable(String status) {
        return new Entry(status, "", "", -1, "", -1, -1);
    }

    static Entry exact(String id, JsonElement encoded, long tick) {
        if (encoded == null || !encoded.isJsonObject()) return unavailable("unsupported_recipe");
        var root = encoded.getAsJsonObject();
        var input = object(root, "input");
        var output = object(root, "output");
        if (!CRYSTALLIZING.equals(string(root, "type"))
                || input == null || input.size() != 2 || output == null
                || output.keySet().stream().anyMatch(key -> !key.equals("id") && !key.equals("count"))) {
            return unavailable("unsupported_recipe");
        }
        String chemical = string(input, "chemical");
        String item = string(output, "id");
        long amount = integer(input, "amount");
        long count = output.has("count") ? integer(output, "count") : 1;
        if (!Policy.registryId(chemical) || !Policy.registryId(item) || amount < 1
                || amount > MAX_LUA_INTEGER || count < 1 || count > Integer.MAX_VALUE) {
            return unavailable("unsupported_recipe");
        }
        return new Entry("effective_exact", id, chemical, amount, item, (int) count, tick);
    }

    private static JsonObject object(JsonObject value, String name) {
        var child = value.get(name);
        return child != null && child.isJsonObject() ? child.getAsJsonObject() : null;
    }

    private static String string(JsonObject value, String name) {
        var field = value.get(name);
        return field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isString()
                ? field.getAsString() : "";
    }

    private static long integer(JsonObject value, String name) {
        var field = value.get(name);
        if (field == null || !field.isJsonPrimitive() || !field.getAsJsonPrimitive().isNumber()) return -1;
        try { return field.getAsBigDecimal().longValueExact(); }
        catch (NumberFormatException | ArithmeticException e) { return -1; }
    }
}
