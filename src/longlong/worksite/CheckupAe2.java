package longlong.worksite;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Future;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

/** AE2 19.2.11 public API only. No AE2 class is required to load this mod. */
final class CheckupAe2 {
    private CheckupAe2() {}
    static final String VERSION = "19.2.11";
    private static final String PROVIDER = "appeng.blockentity.crafting.PatternProviderBlockEntity";
    private static final String NETWORK = "networking.";
    private static final String CRAFT = NETWORK + "crafting.";
    private static final String SECURITY = NETWORK + "security.";
    private static final String SERVICE = CRAFT + "ICraftingService";
    private static final String NODE = NETWORK + "IGridNode";
    private static final String KEY = "stacks.AEKey";

    private static Class<?> api(String name) throws ClassNotFoundException {
        return Class.forName("appeng.api." + name, false, CheckupAe2.class.getClassLoader());
    }

    private static Object read(String type, Object receiver, String method) throws ReflectiveOperationException {
        return api(type).getMethod(method).invoke(receiver);
    }

    static boolean supported() throws ReflectiveOperationException {
        var mod = ModList.get().getModContainerById("ae2").orElseThrow();
        return VERSION.equals(String.valueOf(IModInfo.class.getMethod("getVersion").invoke(mod.getModInfo())));
    }

    record Network(Object node, Object grid, Object service) {
        boolean same(Network other) {
            return other != null && node == other.node && grid == other.grid && service == other.service;
        }

        List<?> patterns(Object key) throws ReflectiveOperationException {
            return List.copyOf((Collection<?>)api(SERVICE).getMethod("getCraftingFor", api(KEY)).invoke(service, key));
        }

        List<Cpu> cpus() throws ReflectiveOperationException {
            var cpus = new ArrayList<Cpu>();
            for (var cpu : (Collection<?>)read(SERVICE, service, "getCpus")) {
                var type = CRAFT + "ICraftingCPU";
                var mode = ((Enum<?>)read(type, cpu, "getSelectionMode")).name();
                var storage = (long)read(type, cpu, "getAvailableStorage");
                var busy = (boolean)read(type, cpu, "isBusy");
                cpus.add(new Cpu(mode, storage, busy));
            }
            return cpus;
        }
    }

    static final class Refusal extends Exception {
        final String key;
        Refusal(String key) { this.key = key; }
    }

    // An unknown node owner is NOT an invitation to use an anonymous source or another network.
    static Network bind(ServerPlayer owner, Checkup.Site site) throws ReflectiveOperationException, Refusal {
        var tile = site.tile();
        if (!site.block().equals("ae2:pattern_provider") || !tile.getClass().getName().equals(PROVIDER))
            throw new Refusal("target");
        var node = read(SECURITY + "IActionHost", tile, "getActionableNode");
        if (node == null) throw new Refusal("offline");
        if (read(NODE, node, "getOwner") != tile || read(NODE, node, "getLevel") != site.level()
                || !owner.getUUID().equals(read(NODE, node, "getOwningPlayerProfileId"))) throw new Refusal("denied");
        if (!(boolean)read(NODE, node, "isActive")) throw new Refusal("offline");
        var grid = read(NODE, node, "getGrid");
        var service = read(NETWORK + "IGrid", grid, "getCraftingService");
        return new Network(node, grid, service);
    }

    static Object item(ItemStack stack) throws ReflectiveOperationException {
        var type = api("stacks.AEItemKey");
        var key = type.getMethod("of", ItemStack.class).invoke(null, stack);
        if (!type.isInstance(key)) throw new IllegalStateException("missing AE2 key");
        return key;
    }

    static Future<?> calculate(ServerPlayer owner, Checkup.Site site, Network network, Object key, long count)
            throws ReflectiveOperationException, Refusal {
        var sourceType = api(SECURITY + "IActionSource");
        var source = sourceType.getMethod("ofPlayer", Player.class, api(SECURITY + "IActionHost"))
                .invoke(null, owner, site.tile());
        if (((Optional<?>)sourceType.getMethod("player").invoke(source)).orElse(null) != owner)
            throw new Refusal("denied");
        var requesterType = api(CRAFT + "ICraftingSimulationRequester");
        var requester = Proxy.newProxyInstance(requesterType.getClassLoader(), new Class<?>[]{requesterType},
                (self, method, args) -> switch (method.getName()) {
                    case "getActionSource" -> source;
                    case "getGridNode" -> network.node();
                    case "equals" -> self == args[0];
                    case "hashCode" -> System.identityHashCode(self);
                    case "toString" -> "ourscraft checkup";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        var strategy = api(CRAFT + "CalculationStrategy");
        var reportMissing = strategy.getField("REPORT_MISSING_ITEMS").get(null);
        var method = api(SERVICE).getMethod("beginCraftingCalculation", Level.class, requesterType,
                api(KEY), long.class, strategy);
        if (method.invoke(network.service(), site.level(), requester, key, count, reportMissing) instanceof Future<?> job)
            return job;
        throw new IllegalStateException("missing AE2 calculation");
    }

    record Cpu(String mode, long bytes, boolean busy) {}
    record Material(String id, boolean components, String unit, long count) {}
    record Materials(List<Material> rows, boolean truncated) {}
    record Plan(long bytes, boolean simulation, boolean emitted, Materials missing, Materials used) {}

    private static Materials materials(Object counter) throws ReflectiveOperationException {
        var rows = new ArrayList<Material>();
        for (var entry : (Iterable<?>)counter) {
            var pair = (Map.Entry<?, ?>)entry;
            long amount = (long)pair.getValue();
            if (amount == 0) continue;
            if (amount < 0) throw new IllegalStateException("invalid AE2 quantity");
            if (rows.size() == 5) return new Materials(List.copyOf(rows), true);
            var key = pair.getKey();
            String unit = api("stacks.AEItemKey").isInstance(key) ? "item"
                    : api("stacks.AEFluidKey").isInstance(key) ? "fluid" : "raw";
            rows.add(new Material(read(KEY, key, "getId").toString(),
                    !key.equals(read(KEY, key, "dropSecondary")), unit, amount));
        }
        return new Materials(List.copyOf(rows), false);
    }

    static Plan plan(Object nativePlan, Object expected, long count) throws ReflectiveOperationException {
        var type = CRAFT + "ICraftingPlan";
        var stack = read(type, nativePlan, "finalOutput");
        long bytes = (long)read(type, nativePlan, "bytes");
        if (bytes < 0 || !expected.equals(read("stacks.GenericStack", stack, "what"))
                || count != (long)read("stacks.GenericStack", stack, "amount"))
            throw new IllegalStateException("unexpected AE2 plan");
        boolean simulation = (boolean)read(type, nativePlan, "simulation");
        boolean emitted = !(boolean)read("stacks.KeyCounter", read(type, nativePlan, "emittedItems"), "isEmpty");
        return new Plan(bytes, simulation, emitted, materials(read(type, nativePlan, "missingItems")),
                materials(read(type, nativePlan, "usedItems")));
    }
}
