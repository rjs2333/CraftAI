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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

/** Read cached native declarations from a single original AE2 Pattern Provider block. */
public final class Ae2ProcessingApi {
    private static final String VERSION = "19.2.20";
    private static final String BLOCK = "ae2:pattern_provider";
    private static final String TILE = "appeng.blockentity.crafting.PatternProviderBlockEntity";
    private static final String LOGIC = "appeng.helpers.patternprovider.PatternProviderLogic";
    private static final String PATTERN = "appeng.crafting.pattern.AEProcessingPattern";
    private static final String STACK = "appeng.api.stacks.GenericStack";
    private static final String ITEM = "appeng.api.stacks.AEItemKey";
    private static final String FLUID = "appeng.api.stacks.AEFluidKey";
    private static final String NODE = "appeng.api.networking.IManagedGridNode";
    private static final long MAX_LUA_INT = (1L << 53) - 1;
    private static final int MAX_PATTERNS = 9, MAX_INPUTS = 81, MAX_OUTPUTS = 27;
    private Ae2ProcessingApi() {}

    public record Target(@Doc("Approved Pattern Provider block x.") int x,
                         @Doc("Approved Pattern Provider block y.") int y,
                         @Doc("Approved Pattern Provider block z.") int z,
                         @Doc("Exact target item ID as an unmodified default item stack.") String item) {}
    public record Material(@Doc("item or fluid.") String kind,
                           @Doc("Exact registry ID.") String id,
                           @Doc("Items or millibuckets declared for one pattern execution.") long amount,
                           @Doc("True when the key carries components; this view does not reveal those components.") boolean customized) {}
    public record Route(@Doc("primary or byproduct for the exact default target key.") String role,
                        @Doc("Total exact target output declared for one execution.") long target_amount,
                        @Doc("Encoded inputs in native slot order, excluding empty slots.") List<Material> inputs,
                        @Doc("Native condensed outputs, with primary first.") List<Material> outputs) {}
    public record Reading(@Doc("observed, partial, unavailable, invalid_item, mod_unavailable, version_unsupported or unknown.") String status,
                          @Doc("active, inactive, booting or unknown for this provider only.") String provider,
                          @Doc("matches, variant_only, none or unknown for this provider's decoded native processing patterns.") String target_status,
                          @Doc("Logical server tick when read; -1 if not observed.") long tick,
                          @Doc("Local matching declarations only, never a usable production guarantee.") List<Route> routes) {}

    record Output(Material material, boolean exact, boolean variant) {}
    record Pattern(List<Material> inputs, List<Output> outputs) {}

    @Fn("Read installed native AE2 processing routes for a target item from one approved Pattern Provider block.")
    @Example("return workshop.ae2.processing_routes(12,64,-8,'mekanism:dust_iron')")
    @Note("An active provider and an installed pattern are not proof of available ingredients, a free crafting CPU, or machine output.")
    @Note("Only exact default item keys are matched. An item with the same ID and different components is not interchangeable.")
    @Note("Original AE2 block and processing patterns only. This does not traverse the network, submit a job or touch any inventory.")
    public static Reading processing_routes(ServerCall call, Target target) {
        if (target == null || !Policy.registryId(target.item())) return withheld("invalid_item");
        if (call == null || call.isReplay()) return withheld("unavailable");
        var body = call.her();
        if (body == null || !body.serverLevel().getServer().isSameThread()) return withheld("unavailable");
        var settings = Observer.authorized(body, Feature.MACHINES);
        if (settings == null) return withheld("unavailable");
        var level = body.serverLevel();
        var pos = new BlockPos(target.x(), target.y(), target.z());
        if (!level.isInWorldBounds(pos)) return withheld("unavailable");
        if (!settings.scope().approved().contains(
                new Policy.Site(new Policy.Cell(target.x(), target.y(), target.z()), Policy.Kind.STATION, BLOCK))) {
            return withheld("unavailable");
        }
        if (!BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(target.item()))) return withheld("invalid_item");
        var item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(target.item()));
        var targetStack = new ItemStack(item);
        if (targetStack.isEmpty()) return withheld("invalid_item");
        try {
            var mod = ModList.get().getModContainerById("ae2");
            if (mod.isEmpty()) return withheld("mod_unavailable");
            var version = IModInfo.class.getMethod("getVersion").invoke(mod.get().getModInfo());
            if (version == null || !VERSION.equals(version.toString())) return withheld("version_unsupported");
            if (!Observer.visibleStation(body, settings, new Policy.Cell(target.x(), target.y(), target.z()), BLOCK)) {
                return withheld("unavailable");
            }
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            var tile = chunk == null ? null : chunk.getBlockEntities().get(pos);
            if (tile == null || tile.isRemoved() || tile.getLevel() != level || !tile.getBlockPos().equals(pos)
                    || !TILE.equals(tile.getClass().getName())) return withheld("unavailable");
            return readNative(tile, target.item(), targetStack, level.getGameTime());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            propagateActualFailure(failure);
            return withheld("unknown");
        }
    }

    private static Reading readNative(Object tile, String itemId, ItemStack target, long tick) throws ReflectiveOperationException {
        var loader = tile.getClass().getClassLoader();
        var logic = tile.getClass().getMethod("getLogic").invoke(tile);
        if (logic == null || !LOGIC.equals(logic.getClass().getName())) return withheld("unknown");
        var node = tile.getClass().getMethod("getMainNode").invoke(tile);
        var nodeApi = Class.forName(NODE, false, loader);
        if (!nodeApi.isInstance(node)) return withheld("unknown");
        boolean booted = flag(nodeApi.getMethod("hasGridBooted").invoke(node));
        String provider = !booted ? "booting" : flag(nodeApi.getMethod("isActive").invoke(node)) ? "active" : "inactive";
        var nativeList = list(logic.getClass().getMethod("getAvailablePatterns").invoke(logic), MAX_PATTERNS);
        var itemApi = Class.forName(ITEM, false, loader);
        Object exactTarget = itemApi.getMethod("of", ItemStack.class).invoke(null, target);
        if (!itemApi.isInstance(exactTarget)) return withheld("unknown");
        var nativeStackApi = Class.forName(STACK, false, loader);
        var key = nativeStackApi.getMethod("what");
        var amount = nativeStackApi.getMethod("amount");
        var candidates = new ArrayList<Pattern>(nativeList.size());
        boolean unsupportedNativeProcessing = false;
        for (Object nativePattern : nativeList) {
            if (nativePattern == null) return withheld("unknown");
            if (!PATTERN.equals(nativePattern.getClass().getName())) continue; // other pattern families are out of scope
            try {
                var outputs = new ArrayList<Output>();
                for (var nativeOutput : list(nativePattern.getClass().getMethod("getOutputs").invoke(nativePattern), MAX_OUTPUTS)) {
                    var nativeKey = key.invoke(nativeOutput);
                    var material = material(nativeKey, amount.invoke(nativeOutput));
                    boolean exact = exactTarget.equals(nativeKey);
                    boolean variant = !exact && "item".equals(material.kind()) && itemId.equals(material.id());
                    outputs.add(new Output(material, exact, variant));
                }
                var inputs = new ArrayList<Material>();
                // Sparse input slots preserve native order; null entries are explicitly empty.
                if (outputs.stream().anyMatch(Output::exact)) {
                    for (var nativeInput : list(nativePattern.getClass().getMethod("getSparseInputs").invoke(nativePattern), MAX_INPUTS)) {
                        if (nativeInput != null) inputs.add(material(key.invoke(nativeInput), amount.invoke(nativeInput)));
                    }
                }
                candidates.add(new Pattern(List.copyOf(inputs), List.copyOf(outputs)));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                propagateActualFailure(failure);
                unsupportedNativeProcessing = true;
            }
        }
        return project(tick, provider, candidates, unsupportedNativeProcessing);
    }

    private static Material material(Object key, Object amount) throws ReflectiveOperationException {
        String kind = key == null ? "" : switch (key.getClass().getName()) {
            case ITEM -> "item";
            case FLUID -> "fluid";
            default -> "";
        };
        if (kind.isEmpty() || !(amount instanceof Long count) || count < 1 || count > MAX_LUA_INT)
            throw new IllegalStateException("unsupported material");
        var nativeId = key.getClass().getMethod("getId").invoke(key);
        if (!(nativeId instanceof ResourceLocation id) || !Policy.registryId(id.toString()))
            throw new IllegalStateException("unsupported material id");
        return new Material(kind, id.toString(), count, flag(key.getClass().getMethod("hasComponents").invoke(key)));
    }

    private static List<?> list(Object raw, int max) {
        if (!(raw instanceof List<?> entries) || entries.size() > max)
            throw new IllegalStateException("unsupported native list");
        return entries;
    }

    private static boolean flag(Object nativeValue) {
        if (nativeValue instanceof Boolean answer) return answer;
        throw new IllegalStateException("unsupported native boolean");
    }

    static Reading project(long tick, String provider, List<Pattern> patterns, boolean partial) {
        if (tick < 0 || tick > MAX_LUA_INT) return withheld("unknown");
        var routes = new ArrayList<Route>();
        boolean variant = false;
        for (var pattern : patterns) {
            if (pattern.outputs().isEmpty()) { partial = true; continue; }
            long amount = 0;
            for (var output : pattern.outputs()) {
                variant |= output.variant();
                if (output.exact()) amount += output.material().amount();
            }
            if (amount == 0) continue;
            if (amount > MAX_LUA_INT || pattern.inputs().isEmpty()) { partial = true; continue; }
            routes.add(new Route(pattern.outputs().getFirst().exact() ? "primary" : "byproduct",
                    amount, pattern.inputs(), pattern.outputs().stream().map(Output::material).toList()));
        }
        return new Reading(partial ? "partial" : "observed", provider, !routes.isEmpty() ? "matches"
                : partial ? "unknown" : variant ? "variant_only" : "none", tick, List.copyOf(routes));
    }

    private static Reading withheld(String status) {
        return new Reading(status, "unknown", "unknown", -1, List.of());
    }

    private static void propagateActualFailure(Throwable failure) {
        if (failure instanceof InvocationTargetException reflection
                && reflection.getCause() instanceof Error actual && !(actual instanceof LinkageError)) throw actual;
    }
}
