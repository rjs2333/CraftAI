package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import com.google.gson.JsonElement;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.JsonOps;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforgespi.language.IModInfo;

/** Optional read-only EvilCraft adapter for ATM10 8.7's released NeoForge versions. */
public final class EvilCraftBloodApi {
    private static final String MOD = "evilcraft";
    private static final String VERSION = "1.2.103";
    private static final String CORE = "cyclopscore";
    private static final String CORE_VERSION = "1.30.2";
    private static final String INFUSER = MOD + ":blood_infuser";
    private static final String DARK_TANK = MOD + ":dark_tank";
    private static final String INFUSER_CLASS = "org.cyclops.evilcraft.blockentity.BlockEntityBloodInfuser";
    private static final String TANK_CLASS = "org.cyclops.evilcraft.blockentity.BlockEntityDarkTank";
    private static final String RECIPE_CLASS = "org.cyclops.evilcraft.core.recipe.type.RecipeBloodInfuser";
    private static final String TICKER_CLASS = "org.cyclops.evilcraft.core.blockentity.tickaction.TickComponent";
    private static final int MAX_CHOICES = 16;
    private static final long MAX_TICK = 9_007_199_254_740_991L;

    private EvilCraftBloodApi() {}

    public record At(@Doc("Approved machine X.") int x, @Doc("Approved machine Y.") int y,
                     @Doc("Approved machine Z.") int z) {}
    public record Query(@Doc("Exact active Blood Infuser recipe ID, not the output item ID.") String id) {}
    public record Selector(@Doc("item or tag.") String kind,
                           @Doc("An item ID or a tag ID without the # prefix.") String id) {}
    public record Stack(@Doc("Exact item ID; empty if empty or unavailable.") String item,
                        @Doc("Quantity; 0 for observed empty, -1 for unknown.") int count,
                        @Doc("default, modified, empty, or unknown.") String components) {}
    public record Tank(@Doc("Exact fluid ID; empty for observed empty or unknown.") String fluid,
                       @Doc("Amount in mB; 0 for observed empty, -1 for unknown.") int stored_mb,
                       @Doc("Tank capacity in mB; -1 for unknown.") int capacity_mb,
                       @Doc("default, modified, empty, or unknown.") String components) {}
    public record TankView(@Doc("observed, unavailable, mod_unavailable, version_unsupported or adapter_unavailable.") String status,
                           @Doc("Actual Dark Tank contents; a different liquid is not blood.") Tank tank,
                           @Doc("Logical server observation tick, -1 for unknown.") long tick) {}
    public record Infuser(@Doc("observed, unavailable, mod_unavailable, version_unsupported or adapter_unavailable.") String status,
                          @Doc("Actual Infuser internal tank, not the nominal recipe requirement.") Tank tank,
                          @Doc("Native tier; 0 denotes no tier upgrade, -1 for unknown.") int tier,
                          @Doc("Infusion input slot, not the separate blood-container slot.") Stack input,
                          @Doc("Actually held output; no claim about origin or completion.") Stack output,
                          @Doc("Native input-slot ticker position; 0 at rest, -1 for unknown.") int slot_progress_ticks,
                          @Doc("Native target while that ticker is nonzero; -1 when not known.") double slot_target_ticks,
                          @Doc("Logical server observation tick, -1 for unknown.") long tick) {}
    public record BloodRecipe(
            @Doc("effective_exact, invalid_id, missing_recipe, wrong_recipe_type, unsupported_recipe, unavailable, mod_unavailable, version_unsupported or adapter_unavailable.") String status,
            @Doc("Effective recipe ID if confirmed.") String id,
            @Doc("one_of, empty_required, or unknown. one_of consumes one item, not every alternative.") String item_rule,
            @Doc("OR alternatives. An empty list is meaningful only with empty_required.") List<Selector> item_options,
            @Doc("exact_fluid, empty_required, or unknown.") String fluid_rule,
            @Doc("Required fluid ID; empty with empty_required.") String fluid,
            @Doc("Base mB requirement; 0 for empty_required, -1 unknown. Efficiency upgrades are not assumed.") int base_mb,
            @Doc("Minimum tier; 0 means no upgrade required, -1 unknown.") int min_tier,
            @Doc("Unmodified recipe ticks, not machine ETA or measured progress. -1 unknown.") int base_ticks,
            @Doc("Fixed plain output declaration, not inventory.") Stack output,
            @Doc("Logical server observation tick, -1 for unknown.") long tick) {}

    private static final Stack UNKNOWN_STACK = new Stack("", -1, "unknown");
    private static final Stack EMPTY_STACK = new Stack("", 0, "empty");
    private static final Tank UNKNOWN_TANK = new Tank("", -1, -1, "unknown");

    @Fn("Read the exact effective EvilCraft Blood Infuser recipe on the current logical server.")
    @Example("return workshop.evilcraft.blood_recipe('evilcraft:blood_infuser/base/dark_power_gem')")
    @Note("Requires EvilCraft 1.2.103 and Cyclops Core 1.30.2. It reads the present RecipeManager on every call.")
    @Note("Base duration and mB do not include machine upgrades; fixed plain output is expected, not produced.")
    public static BloodRecipe blood_recipe(ServerCall call, Query query) {
        var scope = scope(call, Feature.RECIPES);
        if (scope == null) return recipeUnavailable("unavailable");
        if (!Policy.registryId(query.id())) return recipeUnavailable("invalid_id");
        try {
            var status = modStatus();
            if (!status.isEmpty()) return recipeUnavailable(status);
            var level = scope.level;
            var holder = level.getRecipeManager().byKey(ResourceLocation.parse(query.id())).orElse(null);
            if (holder == null) return recipeUnavailable("missing_recipe");
            return describe(holder.value(), holder.id().toString(), level.registryAccess(), level.getGameTime());
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failed) {
            rethrowFatal(failed);
            return recipeUnavailable("adapter_unavailable");
        }
    }

    @Fn("Read the tank, tier, real slots and raw input-slot ticker of an approved Blood Infuser.")
    @Example("return workshop.evilcraft.blood_infuser(0, 64, 0)")
    @Note("A nonzero ticker can also reflect filling an item with fluid. It does not identify the recipe or prove completion, nor does 0 prove a stall.")
    public static Infuser blood_infuser(ServerCall call, At at) {
        try {
            var site = site(call, at, INFUSER, INFUSER_CLASS);
            if (site.tile == null) return infuserUnavailable(site.status);
            var tile = site.tile;
            var api = tile.getClass();
            var metadata = api.getMethod("getTileWorkingMetadata").invoke(tile);
            if (metadata == null || !(api.getMethod("getInventory").invoke(tile) instanceof Container inventory)) {
                return infuserUnavailable("adapter_unavailable");
            }
            var m = metadata.getClass();
            int tier = (Integer)m.getMethod("getTier", Container.class).invoke(metadata, inventory);
            int in = (Integer)m.getMethod("getConsumeSlot").invoke(metadata);
            int out = (Integer)m.getMethod("getProduceSlot").invoke(metadata);
            if (in < 0 || out < 0 || in == out || in >= inventory.getContainerSize() || out >= inventory.getContainerSize()
                    || tier < 0 || !validTick(site.tick)) return infuserUnavailable("adapter_unavailable");
            var tank = readTank(tile);
            if (tank == null) return infuserUnavailable("adapter_unavailable");
            var ticker = readTicker(api.getMethod("getTickers").invoke(tile), in);
            return new Infuser("observed", tank, tier, stack(inventory.getItem(in)), stack(inventory.getItem(out)),
                    ticker.progress, ticker.target, site.tick);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failed) {
            rethrowFatal(failed);
            return infuserUnavailable("adapter_unavailable");
        }
    }

    @Fn("Read the actual fluid and capacity of an approved local EvilCraft Dark Tank.")
    @Example("return workshop.evilcraft.dark_tank(0, 64, 0)")
    @Note("The tank can contain something other than blood. A snapshot does not prove a pipe or Auto Forge is receiving it.")
    public static TankView dark_tank(ServerCall call, At at) {
        try {
            var site = site(call, at, DARK_TANK, TANK_CLASS);
            if (site.tile == null) return new TankView(site.status, UNKNOWN_TANK, -1);
            var tank = readTank(site.tile);
            return tank != null && validTick(site.tick) ? new TankView("observed", tank, site.tick)
                    : new TankView("adapter_unavailable", UNKNOWN_TANK, -1);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failed) {
            rethrowFatal(failed);
            return new TankView("adapter_unavailable", UNKNOWN_TANK, -1);
        }
    }

    private record Scope(com.dwinovo.numen.entity.NumenPlayer body, ServerLevel level, Observer.Settings settings) {}
    private static Scope scope(ServerCall call, Feature feature) {
        if (call == null || call.isReplay()) return null;
        var body = call.her();
        if (body == null) return null;
        var level = body.serverLevel();
        if (!level.getServer().isSameThread()) return null;
        var settings = Observer.authorized(body, feature);
        return settings == null ? null : new Scope(body, level, settings);
    }
    private record Site(String status, BlockEntity tile, long tick) {}
    private static Site site(ServerCall call, At at, String block, String expected) throws ReflectiveOperationException {
        var scope = scope(call, Feature.MACHINES);
        if (scope == null) return new Site("unavailable", null, -1);
        var mod = modStatus();
        if (!mod.isEmpty()) return new Site(mod, null, -1);
        if (!Observer.visibleStation(scope.body, scope.settings, new Policy.Cell(at.x, at.y, at.z), block)) {
            return new Site("unavailable", null, -1);
        }
        var tile = scope.level.getBlockEntity(new BlockPos(at.x, at.y, at.z));
        if (tile == null || tile.isRemoved() || !expected.equals(tile.getClass().getName())) {
            return new Site("adapter_unavailable", null, -1);
        }
        return new Site("observed", tile, scope.level.getGameTime());
    }
    private static String modStatus() throws ReflectiveOperationException {
        var evil = ModList.get().getModContainerById(MOD);
        var core = ModList.get().getModContainerById(CORE);
        if (evil.isEmpty() || core.isEmpty()) return "mod_unavailable";
        var version = IModInfo.class.getMethod("getVersion");
        return VERSION.equals(String.valueOf(version.invoke(evil.get().getModInfo())))
                && CORE_VERSION.equals(String.valueOf(version.invoke(core.get().getModInfo()))) ? "" : "version_unsupported";
    }

    static BloodRecipe describe(Recipe<?> recipe, String id, HolderLookup.Provider registries, long tick)
            throws ReflectiveOperationException {
        var key = BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType());
        if (key == null || !INFUSER.equals(key.toString())) return recipeUnavailable("wrong_recipe_type");
        var api = recipe.getClass();
        if (!RECIPE_CLASS.equals(api.getName())) return recipeUnavailable("unsupported_recipe");
        var item = (Optional<?>)api.getMethod("getInputIngredient").invoke(recipe);
        var fluid = (Optional<?>)api.getMethod("getInputFluid").invoke(recipe);
        var tier = (Optional<?>)api.getMethod("getInputTier").invoke(recipe);
        var output = (Either<?,?>)api.getMethod("getOutputItem").invoke(recipe);
        int baseTicks = (Integer)api.getMethod("getDuration").invoke(recipe);
        List<Selector> choices = List.of();
        if (item.isPresent()) {
            if (!(item.get() instanceof Ingredient ingredient)
                    || !Boolean.FALSE.equals(Ingredient.class.getMethod("isCustom").invoke(ingredient))) {
                return recipeUnavailable("unsupported_recipe");
            }
            var ops = registries.createSerializationContext(JsonOps.INSTANCE);
            choices = selectors(Ingredient.CODEC_NONEMPTY.encodeStart(ops, ingredient).result().orElse(null));
            if (choices == null) return recipeUnavailable("unsupported_recipe");
        }
        String fluidId = "";
        int baseMb = 0;
        if (fluid.isPresent()) {
            if (!(fluid.get() instanceof FluidStack fs) || fs.isEmpty() || !fs.getComponentsPatch().isEmpty()) {
                return recipeUnavailable("unsupported_recipe");
            }
            fluidId = fluidId(fs);
            if (fluidId.isEmpty()) return recipeUnavailable("unsupported_recipe");
            baseMb = fs.getAmount();
        }
        // Do not turn tag-derived dynamic outputs into a guaranteed first choice.
        if (!(output.left().orElse(null) instanceof ItemStack result) || result.isEmpty()
                || !result.getComponentsPatch().isEmpty()) return recipeUnavailable("unsupported_recipe");
        return exact(id, choices, fluidId, baseMb, tier.map(Integer.class::cast).orElse(0), baseTicks, stack(result), tick);
    }

    static List<Selector> selectors(JsonElement encoded) {
        if (encoded == null) return null;
        List<JsonElement> choices = encoded.isJsonArray() ? encoded.getAsJsonArray().asList() : List.of(encoded);
        if (choices.isEmpty() || choices.size() > MAX_CHOICES) return null;
        var out = new ArrayList<Selector>(choices.size());
        for (var choice : choices) {
            if (!choice.isJsonObject() || choice.getAsJsonObject().size() != 1) return null;
            var kv = choice.getAsJsonObject().entrySet().iterator().next();
            var value = kv.getValue();
            if (!("item".equals(kv.getKey()) || "tag".equals(kv.getKey())) || !value.isJsonPrimitive()
                    || !value.getAsJsonPrimitive().isString() || !Policy.registryId(value.getAsString())) return null;
            var selector = new Selector(kv.getKey(), value.getAsString());
            if (!out.contains(selector)) out.add(selector);
        }
        return List.copyOf(out);
    }

    static BloodRecipe exact(String id, List<Selector> choices, String fluidId, int mb, int tier, int ticks,
                             Stack output, long tick) {
        if (!Policy.registryId(id) || !validTick(tick) || choices == null || choices.size() > MAX_CHOICES || fluidId == null
                || (fluidId.isEmpty() ? mb != 0 : !Policy.registryId(fluidId) || mb <= 0)
                || choices.isEmpty() && fluidId.isEmpty() || tier < 0 || ticks <= 0
                || output == null || !Policy.registryId(output.item) || output.count <= 0 || !"default".equals(output.components)) {
            return recipeUnavailable("unsupported_recipe");
        }
        for (var c : choices) {
            if (c == null || !("item".equals(c.kind) || "tag".equals(c.kind)) || !Policy.registryId(c.id)) {
                return recipeUnavailable("unsupported_recipe");
            }
        }
        return new BloodRecipe("effective_exact", id, choices.isEmpty() ? "empty_required" : "one_of", List.copyOf(choices),
                fluidId.isEmpty() ? "empty_required" : "exact_fluid", fluidId, mb, tier, ticks, output, tick);
    }

    private static Stack stack(ItemStack stack) {
        if (stack.isEmpty()) return EMPTY_STACK;
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key == null ? UNKNOWN_STACK : new Stack(key.toString(), stack.getCount(),
                stack.getComponentsPatch().isEmpty() ? "default" : "modified");
    }
    private static String fluidId(FluidStack stack) {
        var key = BuiltInRegistries.FLUID.getKey(stack.getFluid());
        return key == null || key.toString().equals("minecraft:empty") ? "" : key.toString();
    }
    private static Tank readTank(BlockEntity tile) throws ReflectiveOperationException {
        if (!(tile.getClass().getMethod("getTank").invoke(tile) instanceof IFluidHandler tank) || tank.getTanks() != 1) return null;
        var fluid = tank.getFluidInTank(0);
        if (fluid == null) return null;
        return tank(fluid.isEmpty() ? "" : fluidId(fluid), fluid.isEmpty() ? 0 : fluid.getAmount(),
                tank.getTankCapacity(0), !fluid.getComponentsPatch().isEmpty());
    }
    static Tank tank(String fluid, int amount, int capacity, boolean modified) {
        if (capacity <= 0 || amount < 0 || amount > capacity || fluid == null || (amount == 0 ? !fluid.isEmpty() : !Policy.registryId(fluid))) {
            return null;
        }
        return new Tank(fluid, amount, capacity, amount == 0 ? "empty" : modified ? "modified" : "default");
    }

    record Ticker(int progress, double target) {}
    private static Ticker readTicker(Object raw, int slot) throws ReflectiveOperationException {
        if (!(raw instanceof List<?> list) || list.size() > 8) return ticker(-1, -1);
        Object found = null;
        for (var value : list) {
            if (value == null || !TICKER_CLASS.equals(value.getClass().getName())) return ticker(-1, -1);
            if ((Integer)value.getClass().getMethod("getSlot").invoke(value) == slot) {
                if (found != null) return ticker(-1, -1);
                found = value;
            }
        }
        if (found == null) return ticker(-1, -1);
        var api = found.getClass();
        return ticker((Integer)api.getMethod("getTick").invoke(found), (Float)api.getMethod("getRequiredTicks").invoke(found));
    }
    static Ticker ticker(int progress, double target) {
        // EvilCraft may retain a last target when progress resets. It is not a current target then.
        if (progress == 0) return new Ticker(0, -1);
        if (progress < 0 || !Double.isFinite(target) || target <= progress) return new Ticker(-1, -1);
        return new Ticker(progress, target);
    }

    private static boolean validTick(long tick) { return tick >= 0 && tick <= MAX_TICK; }
    static BloodRecipe recipeUnavailable(String status) {
        return new BloodRecipe(status, "", "unknown", List.of(), "unknown", "", -1, -1, -1, UNKNOWN_STACK, -1);
    }
    private static Infuser infuserUnavailable(String status) {
        return new Infuser(status, UNKNOWN_TANK, -1, UNKNOWN_STACK, UNKNOWN_STACK, -1, -1, -1);
    }
    private static void rethrowFatal(Throwable failed) {
        if (failed instanceof InvocationTargetException wrapped && wrapped.getCause() instanceof Error error
                && !(error instanceof LinkageError)) throw error;
    }
}
