package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

/** Read the exact pinned Powah orb through public methods, with no hard dependency on the mod. */
public final class PowahOrbApi {
    private static final String MOD = "powah";
    private static final String VERSION = "6.2.10";
    private static final String BLOCK = "powah:energizing_orb";
    private static final String RECIPE_TYPE = "powah:energizing";
    private static final String TILE_CLASS = "owmii.powah.block.energizing.EnergizingOrbTile";
    private static final String RECIPE_CLASS = "owmii.powah.block.energizing.EnergizingRecipe";
    private static final int SLOT_COUNT = 7;
    private static final long MAX_EXACT_LUA_NUMBER = 9_007_199_254_740_991L;

    private PowahOrbApi() {}

    public record At(@Doc("Approved orb X.") int x, @Doc("Approved orb Y.") int y,
                     @Doc("Approved orb Z.") int z) {}

    public record Slot(@Doc("Native logical slot; 0 is output and 1–6 are inputs.") int index,
                       @Doc("Exact held item ID in that slot. Does not assert provenance.") String item,
                       @Doc("Actual current count in that slot.") int count) {}

    public record Orb(
            @Doc("observed, unavailable, mod_unavailable, version_unsupported or adapter_unavailable.")
            String status,
            @Doc("matching_recipe, idle, unconfirmed_recipe or unknown. No state asserts that production finished.")
            String state,
            @Doc("Effective recipe ID if independently confirmed; empty otherwise.") String recipe,
            @Doc("Current stored FE for a confirmed recipe; -1 otherwise.") long stored_fe,
            @Doc("Live scaled FE threshold for a confirmed recipe; -1 otherwise.") long required_fe,
            @Doc("Threshold minus stored FE for a confirmed recipe; -1 otherwise.") long remaining_fe,
            @Doc("Expected recipe output item ID, not inventory or evidence of completion.") String expected_item,
            @Doc("Expected recipe output count; -1 if not confirmed.") int expected_count,
            @Doc("Actual nonempty slots; no claim about how output slot stock got there.") List<Slot> slots,
            @Doc("Logical server observation tick; -1 if unavailable.") long tick) {}

    @Fn("Read a local approved Powah Energizing Orb: confirmed recipe, current FE and real held items.")
    @Example("return workshop.powah.orb(0, 64, 0)")
    @Note("Requires Powah 6.2.10. Expected recipe output and actual slot 0 stock are separate; neither proves a production cycle.")
    @Note("Only reads the exact approved visible orb. Does not insert, extract, send energy, rematch or write the world.")
    public static Orb orb(ServerCall call, At at) {
        if (call.isReplay()) return unavailable("unavailable");
        var body = call.her();
        if (body == null) return unavailable("unavailable");
        var level = body.serverLevel();
        if (!level.getServer().isSameThread()) return unavailable("unavailable");
        var settings = Observer.authorized(body, Feature.MACHINES);
        if (settings == null) return unavailable("unavailable");
        var mod = ModList.get().getModContainerById(MOD);
        if (mod.isEmpty()) return unavailable("mod_unavailable");
        try {
            var version = IModInfo.class.getMethod("getVersion").invoke(mod.get().getModInfo());
            if (version == null || !VERSION.equals(version.toString())) return unavailable("version_unsupported");
            var cell = new Policy.Cell(at.x, at.y, at.z);
            if (!Observer.visibleStation(body, settings, cell, BLOCK)) return unavailable("unavailable");
            var tile = level.getBlockEntity(new BlockPos(at.x, at.y, at.z));
            if (tile == null || tile.isRemoved() || !TILE_CLASS.equals(tile.getClass().getName())) {
                return unavailable("adapter_unavailable");
            }
            var api = tile.getClass();
            var inventory = api.getMethod("getInventory").invoke(tile);
            if (inventory == null) return unavailable("adapter_unavailable");
            var inv = inventory.getClass();
            if (!Integer.valueOf(SLOT_COUNT).equals(inv.getMethod("getSlots").invoke(inventory))) {
                return unavailable("adapter_unavailable");
            }
            var getSlot = inv.getMethod("getStackInSlot", int.class);
            var contents = new ArrayList<ItemStack>(SLOT_COUNT);
            var rows = new ArrayList<Slot>(SLOT_COUNT);
            for (int i = 0; i < SLOT_COUNT; ++i) {
                if (!(getSlot.invoke(inventory, i) instanceof ItemStack stack)) return unavailable("adapter_unavailable");
                // Copy real slots before asking the read-only recipe matcher. No live stack is passed to it.
                contents.add(stack.copy());
                if (!stack.isEmpty()) rows.add(new Slot(i, id(stack), stack.getCount()));
            }
            var tick = level.getGameTime();
            var buffer = api.getMethod("getBuffer").invoke(tile);
            if (buffer == null) return readback(null, rows, tick);
            var bufferApi = buffer.getClass();
            var stored = (Long) bufferApi.getMethod("getStored").invoke(buffer);
            var capacity = (Long) bufferApi.getMethod("getCapacity").invoke(buffer);
            boolean believesRecipe = Boolean.TRUE.equals(api.getMethod("containRecipe").invoke(tile));
            if (!believesRecipe) {
                return readback(new Evidence(false, false, false, stored, capacity, -1,
                        "", "", -1), rows, tick);
            }
            var current = api.getMethod("currRecipe").invoke(tile);
            if (!(current instanceof RecipeHolder<?> holder) || !RECIPE_CLASS.equals(holder.value().getClass().getName())) {
                return readback(null, rows, tick);
            }
            var type = BuiltInRegistries.RECIPE_TYPE.getKey(holder.value().getType());
            if (type == null || !RECIPE_TYPE.equals(type.toString())) return readback(null, rows, tick);
            var active = level.getRecipeManager().byKey(holder.id()).orElse(null);
            if (active == null || active.value() != holder.value()) return readback(null, rows, tick);
            // Powah OrbInput wraps these same seven slots and returns copies; the public matcher reads slots 1–6.
            // Slot 0 is output. Do not attest an active operation when an output is still present.
            var recipe = holder.value();
            boolean matched = contents.getFirst().isEmpty() && matches(recipe, new OrbInput(contents), level);
            if (!matched) return readback(null, rows, tick);
            var scaled = (Long) recipe.getClass().getMethod("getScaledEnergy").invoke(recipe);
            var result = recipe.getResultItem(level.registryAccess());
            if (result.isEmpty()) return readback(null, rows, tick);
            return readback(new Evidence(true, true, true, stored, capacity, scaled,
                    holder.id().toString(), id(result), result.getCount()), rows, tick);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (e instanceof InvocationTargetException wrapped && wrapped.getCause() instanceof Error error
                    && !(error instanceof LinkageError)) throw error;
            return unavailable("adapter_unavailable");
        }
    }

    private record OrbInput(List<ItemStack> slots) implements RecipeInput {
        @Override public ItemStack getItem(int index) { return slots.get(index).copy(); }
        @Override public int size() { return slots.size(); }
    }

    @SuppressWarnings("unchecked")
    private static boolean matches(Recipe<?> recipe, RecipeInput input, net.minecraft.world.level.Level level) {
        // Call only the exact pinned Powah class. Its bridge takes RecipeInput, not the orb's private record.
        return ((Recipe<RecipeInput>) recipe).matches(input, level);
    }

    private static String id(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    record Evidence(boolean nativeActive, boolean managerCurrent, boolean inputMatches,
                    long stored, long capacity, long scaled, String recipe, String expected, int count) {}

    static Orb unavailable(String status) {
        return new Orb(status, "unknown", "", -1, -1, -1, "", -1, List.of(), -1);
    }

    static Orb readback(Evidence e, List<Slot> rows, long tick) {
        if (tick < 0 || tick > MAX_EXACT_LUA_NUMBER || rows == null || rows.size() > SLOT_COUNT) {
            return unavailable("adapter_unavailable");
        }
        var seen = new boolean[SLOT_COUNT];
        for (var slot : rows) {
            if (slot == null || slot.index < 0 || slot.index >= SLOT_COUNT || seen[slot.index]
                    || !Policy.registryId(slot.item) || slot.count < 1 || slot.count > 99) {
                return unavailable("adapter_unavailable");
            }
            seen[slot.index] = true;
        }
        var slots = List.copyOf(rows);
        if (e != null && e.nativeActive && e.managerCurrent && e.inputMatches && !seen[0]
                && e.scaled > 0 && e.scaled <= MAX_EXACT_LUA_NUMBER && e.capacity == e.scaled
                && e.stored >= 0 && e.stored < e.scaled
                && Policy.registryId(e.recipe) && Policy.registryId(e.expected) && e.count >= 1 && e.count <= 99) {
            return new Orb("observed", "matching_recipe", e.recipe, e.stored, e.scaled, e.scaled - e.stored,
                    e.expected, e.count, slots, tick);
        }
        // A leftover recipe, nonzero inconsistent buffer or a full-but-not-yet-observed output is not a cycle.
        boolean idle = e != null && !e.nativeActive && e.stored == 0 && e.capacity == 0;
        return new Orb("observed", idle ? "idle" : "unconfirmed_recipe", "", -1, -1, -1, "", -1, slots, tick);
    }
}
