package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforgespi.language.IModInfo;

/** Read effective, fixed-pressure recipes without touching a machine or depending on PneumaticCraft at load time. */
public final class PneumaticPressureApi {
    private static final String MOD = "pneumaticcraft";
    private static final String VERSION = "8.2.24";
    private static final String TYPE = "pneumaticcraft:pressure_chamber";
    private static final String FIXED = "me.desht.pneumaticcraft.common.recipes.machine.PressureChamberRecipeImpl";
    private static final int MAX_ROWS = 16;
    private static final int MAX_COUNT = 1_000_000;
    private static final long MAX_LUA_INTEGER = 9_007_199_254_740_991L;

    private PneumaticPressureApi() {}

    public record Query(@Doc("Exact currently loaded recipe registry ID, not an item ID.") String id) {}

    public record Input(@Doc("item or tag.") String kind,
                        @Doc("Registry item ID or tag ID without the # prefix.") String selector,
                        @Doc("Required quantity in this ingredient row.") int count) {}

    public record Output(@Doc("Registry ID of the declared plain output item.") String item,
                         @Doc("Declared output count, not present inventory.") int count) {}

    public record PressureRecipeResult(
            @Doc("effective_exact, invalid_id, missing_recipe, wrong_recipe_type, unsupported_recipe, unavailable, mod_unavailable, version_unsupported or adapter_unavailable.") String status,
            @Doc("Observed effective recipe ID; empty when not verified.") String id,
            @Doc("Declared fixed minimum pressure in bar, not measured chamber pressure. -1 means unknown.") double required_bar,
            @Doc("Declared inputs; no claim of available ingredients or tag members.") List<Input> inputs,
            @Doc("Declared outputs, not a production receipt or inventory.") List<Output> outputs,
            @Doc("Logical server observation tick. -1 means unavailable.") long tick) {}

    @Fn("Read the effective, exact-ID PneumaticCraft pressure chamber recipe on the current logical server.")
    @Example("return workshop.pneumatic.pressure_recipe('pneumaticcraft:pressure_chamber/compressed_iron_ingot')")
    @Note("Requires PneumaticCraft 8.2.24. Each call checks the current recipe manager. Reads recipe requirements only; not actual pressure, machine formation, stock, or production.")
    @Note("Supports fixed pressure, plain outputs and single item or tag selectors. Unknown or complex recipes are withheld.")
    public static PressureRecipeResult pressure_recipe(ServerCall call, Query query) {
        if (call.isReplay()) return unavailable("unavailable");
        var body = call.her();
        if (body == null || !body.serverLevel().getServer().isSameThread() || Observer.authorized(body, Feature.RECIPES) == null) {
            return unavailable("unavailable");
        }
        var id = query.id();
        if (!Policy.registryId(id)) return unavailable("invalid_id");
        var mod = ModList.get().getModContainerById(MOD);
        if (mod.isEmpty()) return unavailable("mod_unavailable");
        try {
            var version = IModInfo.class.getMethod("getVersion").invoke(mod.get().getModInfo());
            if (version == null || !VERSION.equals(version.toString())) return unavailable("version_unsupported");
            var level = body.serverLevel();
            var holder = level.getRecipeManager().byKey(ResourceLocation.parse(id)).orElse(null);
            if (holder == null) return unavailable("missing_recipe");
            var recipe = holder.value();
            var type = BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType());
            if (type == null || !TYPE.equals(type.toString())) return unavailable("wrong_recipe_type");
            // Exclude special/variable-pressure classes even if they expose the same recipe type.
            var api = recipe.getClass();
            if (!FIXED.equals(api.getName())) return unavailable("unsupported_recipe");
            var rawPressure = api.getMethod("getPressure").invoke(recipe);
            if (!(rawPressure instanceof Float pressure)
                    || !(api.getMethod("getInputs").invoke(recipe) instanceof List<?> nativeInputs)
                    || !(api.getMethod("getOutputs").invoke(recipe) instanceof List<?> nativeOutputs)
                    || nativeInputs.size() > MAX_ROWS || nativeOutputs.size() > MAX_ROWS) {
                return unavailable("unsupported_recipe");
            }
            var inputs = new ArrayList<Input>(nativeInputs.size());
            var ops = level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
            // Guard the NeoForge custom-ingredient path before invoking the codec; only vanilla selectors
            // are in scope. This public method exists on the pinned live class, not the SRG compile copy.
            var isCustom = Ingredient.class.getMethod("isCustom");
            for (var raw : nativeInputs) {
                if (!(raw instanceof SizedIngredient sized)) return unavailable("unsupported_recipe");
                var ingredient = sized.ingredient();
                if (!Boolean.FALSE.equals(isCustom.invoke(ingredient))) return unavailable("unsupported_recipe");
                var encoded = Ingredient.CODEC_NONEMPTY.encodeStart(ops, ingredient).result().orElse(null);
                var row = selector(encoded, sized.count());
                if (row == null) return unavailable("unsupported_recipe");
                inputs.add(row);
            }
            var outputs = new ArrayList<Output>(nativeOutputs.size());
            for (var raw : nativeOutputs) {
                if (!(raw instanceof ItemStack stack) || stack.isEmpty() || !stack.getComponentsPatch().isEmpty()) {
                    return unavailable("unsupported_recipe");
                }
                outputs.add(new Output(itemId(stack), stack.getCount()));
            }
            return exact(holder.id().toString(), pressure.doubleValue(), inputs, outputs, level.getGameTime());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (e instanceof InvocationTargetException wrapped && wrapped.getCause() instanceof Error error
                    && !(error instanceof LinkageError)) throw error;
            return unavailable("adapter_unavailable");
        }
    }

    private static String itemId(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    static Input selector(JsonElement encoded, int count) {
        if (encoded == null || !encoded.isJsonObject()) return null;
        var object = encoded.getAsJsonObject();
        if (object.size() != 1) return null;
        for (var entry : object.entrySet()) {
            var kind = entry.getKey();
            var value = entry.getValue();
            if (!("tag".equals(kind) || "item".equals(kind)) || !value.isJsonPrimitive()
                    || !value.getAsJsonPrimitive().isString() || !Policy.registryId(value.getAsString())) return null;
            return new Input(kind, value.getAsString(), count);
        }
        return null;
    }

    static PressureRecipeResult unavailable(String status) {
        return new PressureRecipeResult(status, "", -1, List.of(), List.of(), -1);
    }

    static PressureRecipeResult exact(String id, double pressure, List<Input> in, List<Output> out, long tick) {
        if (!Policy.registryId(id) || !Double.isFinite(pressure) || pressure <= 0 || pressure > 10_000
                || tick < 0 || tick > MAX_LUA_INTEGER || in == null || in.isEmpty() || in.size() > MAX_ROWS
                || out == null || out.isEmpty() || out.size() > MAX_ROWS) return unavailable("unsupported_recipe");
        for (var a : in) {
            if (a == null || !("tag".equals(a.kind) || "item".equals(a.kind)) || !Policy.registryId(a.selector)
                    || a.count <= 0 || a.count > MAX_COUNT) return unavailable("unsupported_recipe");
        }
        for (var a : out) {
            if (a == null || !Policy.registryId(a.item) || a.count <= 0 || a.count > MAX_COUNT) {
                return unavailable("unsupported_recipe");
            }
        }
        return new PressureRecipeResult("effective_exact", id, pressure, List.copyOf(in), List.copyOf(out), tick);
    }
}
