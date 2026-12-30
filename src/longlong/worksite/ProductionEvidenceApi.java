package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import com.dwinovo.numen.entity.NumenPlayer;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Current stock and native machine facts, not a transfer, source attribution, or reservation. */
public final class ProductionEvidenceApi {
    private static final String ENRICHER = "mekanism:enrichment_chamber";
    private static final String MACHINE = "mekanism.common.tile.machine.TileEntityEnrichmentChamber";
    private static final String UNAVAILABLE = "unavailable";
    private static final String UNKNOWN = "unknown";
    private static final long MAX_LUA_INT = (1L << 53) - 1;
    private ProductionEvidenceApi() {}

    public record ProductionTarget(
            @Doc("X of the approved production machine.") int mx,
            @Doc("Y of the approved production machine.") int my,
            @Doc("Z of the approved production machine.") int mz,
            @Doc("X of the approved delivery chest or barrel.") int cx,
            @Doc("Y of the approved delivery chest or barrel.") int cy,
            @Doc("Z of the approved delivery chest or barrel.") int cz,
            @Doc("Exact item ID to count in the delivery container.") String item) {}

    public record ProductionSlot(@Doc("Exact item ID, empty for empty or unavailable.") String item,
                       @Doc("ProductionSlot quantity; 0 observed empty, -1 unknown.") int quantity) {}

    public record ProductionReading(
            @Doc("observed, partial, unavailable or invalid_item.") String status,
            @Doc("Game dimension of the live observation, blank if withheld.") String dimension,
            @Doc("Logical server tick for the stock and machine observations; -1 if withheld.") long tick,
            @Doc("Exact target registry ID if the request is valid.") String item,
            @Doc("observed for exact current local stock, otherwise unavailable.") String delivery_status,
            @Doc("Current exact target count in the delivery container; -1 unknown.") long delivery_quantity,
            @Doc("observed, partial, unavailable, unsupported_machine, mod_unavailable, version_unsupported or adapter_unavailable.")
            String machine_status,
            @Doc("Known actual machine block ID, otherwise empty.") String block,
            @Doc("Observed production input slot, not the energy-item slot.") ProductionSlot input,
            @Doc("Observed production output slot, not the delivery container.") ProductionSlot output,
            @Doc("Native operating ticks retained by the machine or -1 if unavailable.") int progress_ticks,
            @Doc("Native required ticks per operation or -1 if unavailable.") int required_ticks,
            @Doc("progress_recorded, no_progress_recorded, or unknown. Neither is a promise of a future delivery.")
            String batch_state,
            @Doc("Cached native lack-of-output-space warning: reported, not_reported or unknown. False is not proof of capacity.")
            String native_output_warning,
            @Doc("Cached native input-does-not-produce-output warning: reported, not_reported or unknown; not a recipe query.")
            String native_input_warning,
            @Doc("Current native stored energy or -1 if unavailable.") long energy,
            @Doc("Current native energy per processing tick or -1 if unavailable.") long energy_per_tick) {}

    record MachineFacts(String status, String block, ProductionSlot input, ProductionSlot output, int progress,
                        int required, Boolean outputWarning, Boolean inputWarning, long energy, long energyRate) {}

    @Fn("Read a delivery count and one authorized native Mekanism enrichment chamber on the same game tick.")
    @Example("return workshop.production.observe(12,64,-8,13,64,-8,'mekanism:dust_iron')")
    @Note("Counts current local container stock, not historical ledger rows. Explicit zero is different from unknown.")
    @Note("Supports standard Mekanism 10.7.14 and 10.7.19 enrichment chambers. Progress is not reserved output; a warning is not proof that a pipe or delivery box is blocked.")
    @Note("Read-only. A difference between snapshots cannot say who put an item in the delivery container.")
    public static ProductionReading observe(ServerCall call, ProductionTarget target) {
        if (target == null || !Policy.registryId(target.item())) return withheld("invalid_item", "");
        if (call.isReplay()) return withheld(UNAVAILABLE, target.item());
        return observeAuthorized(call.her(), target);
    }

    /** For same-server consumers already holding MineAI's actor, never a synthetic ServerCall. */
    static ProductionReading observeAuthorized(NumenPlayer body, ProductionTarget target) {
        if (target == null || !Policy.registryId(target.item())) return withheld("invalid_item", "");
        if (body == null || !body.serverLevel().getServer().isSameThread()) return withheld(UNAVAILABLE, target.item());
        var settings = Observer.authorized(body, Feature.MACHINES);
        if (settings == null) return withheld(UNAVAILABLE, target.item());
        if (!BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(target.item()))) return withheld("invalid_item", "");
        var tick = body.serverLevel().getGameTime();
        if (tick < 0 || tick > MAX_LUA_INT) return withheld(UNAVAILABLE, target.item());

        var stockAt = new Policy.Cell(target.cx(), target.cy(), target.cz());
        long stock = count(Observer.exactStock(body, settings, stockAt), target.item());
        var station = new Policy.Cell(target.mx(), target.my(), target.mz());
        return project(settings.dimension(), tick, target.item(), stock, machine(body, settings, station));
    }

    @Fn("Diagnose an authorized powered enrichment chamber by reading one useful fact at a time.")
    @Example("return workshop.production.diagnose(12,64,-8,'mekanism:processing/iron/dust/from_ore','held_if_empty','diagnose')")
    @Note("If a native observation window is still pending, wait for newer game ticks. This never changes game state.")
    @Note("Recovery confirms progress, not a completed item. Puzzle recovery/result can witness one exact fresh native output batch, never a transfer.")
    public static ProductionDiagnosisApi.ProductionDiagnosisReading diagnose(
            ServerCall call, ProductionDiagnosisApi.ProductionDiagnosisTarget target) {
        return ProductionDiagnosisApi.diagnose(call, target);
    }

    static long count(List<Policy.Stack> stacks, String item) {
        if (stacks == null || stacks.size() > 54 || !Policy.registryId(item)) return -1;
        long total = 0;
        for (var stack : stacks) {
            if (stack == null) return -1;
            if (item.equals(stack.id())) total += stack.count();
        }
        return total;
    }

    static ProductionReading project(String dimension, long tick, String item, long stock, MachineFacts facts) {
        boolean seen = "observed".equals(facts.status()) || "partial".equals(facts.status());
        if (stock < 0 && !seen) {
            return new ProductionReading(UNAVAILABLE, "", -1, item, UNAVAILABLE, -1, facts.status(),
                    "", new ProductionSlot("", -1), new ProductionSlot("", -1), -1, -1, UNKNOWN, UNKNOWN, UNKNOWN, -1, -1);
        }
        int required = facts.required() > 0 ? facts.required() : -1;
        int progress = required > 0 && facts.progress() >= 0 && facts.progress() < required ? facts.progress() : -1;
        String batch = progress < 0 ? UNKNOWN : progress == 0 ? "no_progress_recorded" : "progress_recorded";
        long energy = luaQuantity(facts.energy()), rate = luaQuantity(facts.energyRate());
        boolean completeMachine = "observed".equals(facts.status()) && progress >= 0
                && facts.input().quantity() >= 0 && facts.output().quantity() >= 0 && energy >= 0 && rate >= 0
                && facts.outputWarning() != null && facts.inputWarning() != null;
        return new ProductionReading(stock >= 0 && completeMachine ? "observed" : "partial", dimension, tick,
                item, stock < 0 ? UNAVAILABLE : "observed", stock < 0 ? -1 : stock,
                seen && !completeMachine ? "partial" : facts.status(),
                facts.block(), facts.input(), facts.output(), progress, required, batch,
                warning(facts.outputWarning()), warning(facts.inputWarning()), energy, rate);
    }

    private static ProductionReading withheld(String status, String item) {
        return new ProductionReading(status, "", -1, item, UNAVAILABLE, -1, UNAVAILABLE, "",
                new ProductionSlot("", -1), new ProductionSlot("", -1), -1, -1, UNKNOWN, UNKNOWN, UNKNOWN, -1, -1);
    }

    private static MachineFacts hidden(String status) {
        return new MachineFacts(status, "", new ProductionSlot("", -1), new ProductionSlot("", -1), -1, -1, null, null, -1, -1);
    }

    private static long luaQuantity(long n) { return n >= 0 && n <= MAX_LUA_INT ? n : -1; }

    private static String warning(Boolean value) {
        return value == null ? UNKNOWN : value ? "reported" : "not_reported";
    }

    record NativeTarget(String status, BlockEntity tile) {}

    private static MachineFacts machine(NumenPlayer body, Observer.Settings settings, Policy.Cell at) {
        var approved = approvedNative(body, settings, at);
        if (approved.tile() == null) return hidden(approved.status());
        var tile = approved.tile();
        try {
            return nativeFacts(tile.getClass(), ProductionEvidenceApi.class.getClassLoader(), tile);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            propagateActualFailure(e);
            return hidden("adapter_unavailable");
        }
    }

    private static void propagateActualFailure(Throwable e) {
        if (e instanceof InvocationTargetException invoked && invoked.getCause() instanceof Error error
                && !(error instanceof LinkageError)) throw error;
    }

    /** Reusable within the adapter: owner-visible exact loaded station and native access for owner and companion. */
    static NativeTarget approvedNative(NumenPlayer body, Observer.Settings settings, Policy.Cell at) {
        // Preserve the authority of the existing station path, including same dimension, owner and line of sight.
        if (!Observer.visibleStation(body, settings, at, ENRICHER)) {
            return new NativeTarget(UNAVAILABLE, null);
        }
        return nativeChamber(body, at);
    }

    /** Check an already selected instance, without issuing a production target or a policy grant. */
    static boolean canSeeAndAccess(NumenPlayer body, BlockEntity selected, int radius) {
        var pos = selected.getBlockPos();
        var at = new Policy.Cell(pos.getX(), pos.getY(), pos.getZ());
        return Observer.stationInSight(body, at, ENRICHER, radius) && nativeChamber(body, at).tile() == selected;
    }

    private static NativeTarget nativeChamber(NumenPlayer body, Policy.Cell at) {
        var version = MekanismVersion.current();
        if (!version.supported()) return new NativeTarget(version.error, null);
        try {
            var level = body.serverLevel();
            var pos = new BlockPos(at.x(), at.y(), at.z());
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            var tile = chunk == null ? null : chunk.getBlockEntities().get(pos);
            if (tile == null || tile.isRemoved() || tile.getLevel() != level || !tile.getBlockPos().equals(pos))
                return new NativeTarget(UNAVAILABLE, null);
            var loader = ProductionEvidenceApi.class.getClassLoader();
            var security = load("mekanism.api.security.IBlockSecurityUtils", loader);
            var can = security.getMethod("canAccess", UUID.class, Level.class, BlockPos.class, BlockState.class, BlockEntity.class);
            var instance = security.getField("INSTANCE").get(null);
            var state = level.getBlockState(pos);
            var owner = body.resolveOwnerPlayer();
            if (owner == null || !Boolean.TRUE.equals(can.invoke(instance, owner.getUUID(), level, pos, state, tile))
                    || !Boolean.TRUE.equals(can.invoke(instance, body.getUUID(), level, pos, state, tile))) return new NativeTarget(UNAVAILABLE, null);

            var exact = load(MACHINE, loader);
            if (tile.getClass() != exact) return new NativeTarget("unsupported_machine", null);
            return new NativeTarget("observed", tile);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            propagateActualFailure(e);
            return new NativeTarget("adapter_unavailable", null);
        }
    }

    private static Class<?> load(String name, ClassLoader loader) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    static MachineFacts nativeFacts(Class<?> exact, ClassLoader loader, Object tile) throws ReflectiveOperationException {
        var slot = load("mekanism.api.inventory.IInventorySlot", loader);
        var inputType = load("mekanism.common.inventory.slot.InputInventorySlot", loader);
        var outputType = load("mekanism.common.inventory.slot.OutputInventorySlot", loader);
        var getStack = slot.getMethod("getStack");
        var slots = (List<?>) exact.getMethod("getInventorySlots", Direction.class).invoke(tile, (Object) null);
        if (slots == null || slots.size() != 3) return hidden("adapter_unavailable");
        ProductionSlot input = null, output = null;
        for (Object element : slots) {
            if (inputType.isInstance(element)) {
                if (input != null) return hidden("adapter_unavailable");
                input = stack(getStack.invoke(element));
            } else if (outputType.isInstance(element)) {
                if (output != null) return hidden("adapter_unavailable");
                output = stack(getStack.invoke(element));
            }
        }
        if (input == null || output == null) return hidden("adapter_unavailable");
        var errorType = load("mekanism.api.recipes.cache.CachedRecipe$OperationTracker$RecipeError", loader);
        var warning = exact.getMethod("getWarningCheck", errorType);
        Boolean noOutputSpace = warning.invoke(tile, errorType.getField("NOT_ENOUGH_OUTPUT_SPACE").get(null))
                instanceof BooleanSupplier test ? test.getAsBoolean() : null;
        Boolean badInput = warning.invoke(tile, errorType.getField("INPUT_DOESNT_PRODUCE_OUTPUT").get(null))
                instanceof BooleanSupplier test ? test.getAsBoolean() : null;
        var network = exact.getMethod("getEnergyContainer").invoke(tile);
        var energyInterface = load("mekanism.api.energy.IEnergyContainer", loader);
        var energyMachine = load("mekanism.common.capabilities.energy.MachineEnergyContainer", loader);
        long energy = energyInterface.isInstance(network) ? (long) energyInterface.getMethod("getEnergy").invoke(network) : -1;
        long rate = energyMachine.isInstance(network) ? (long) energyMachine.getMethod("getEnergyPerTick").invoke(network) : -1;
        return new MachineFacts("observed", ENRICHER, input, output,
                (int) exact.getMethod("getOperatingTicks").invoke(tile),
                (int) exact.getMethod("getTicksRequired").invoke(tile), noOutputSpace, badInput, energy, rate);
    }

    private static ProductionSlot stack(Object raw) {
        if (!(raw instanceof ItemStack s)) return new ProductionSlot("", -1);
        if (s.isEmpty()) return new ProductionSlot("", 0);
        var id = BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
        return Policy.registryId(id) && s.getCount() > 0 ? new ProductionSlot(id, s.getCount()) : new ProductionSlot("", -1);
    }
}
