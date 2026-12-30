package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Optional MI read-only adapter. No binding to MI's private active matcher. */
public final class RunicAltarApi {
    private static final String MOD = "modern_industrialization";
    static final String ALTAR = MOD + ":star_altar";
    private static final String CLASSES = "aztech.modern_industrialization.machines.multiblocks.";
    // MI stores noHatch flags too: the stock altar spans a 15 × 8 × 15 box.
    private static final int MAX_TEMPLATE_CELLS = 2_048;
    private static final int MAX_PORT_CELLS = 256;
    private static final Set<String> PORTS = Set.of("item_input", "item_output", "energy_input");

    private RunicAltarApi() {}

    enum Version { MI_235, MI_2514, MISSING, UNSUPPORTED }

    static Version version() throws ReflectiveOperationException {
        var mi = ModList.get().getModContainerById(MOD);
        if (mi.isEmpty()) return Version.MISSING;
        // The loader's version object need not be a compile-time dependency of ourscraft.
        var version = IModInfo.class.getMethod("getVersion").invoke(mi.get().getModInfo());
        return switch (String.valueOf(version)) {
            case "2.3.5" -> Version.MI_235;
            case "2.5.14" -> Version.MI_2514;
            default -> Version.UNSUPPORTED;
        };
    }

    public record At(@Doc("Approved controller X") int x, @Doc("Approved controller Y") int y,
                     @Doc("Approved controller Z") int z) {}

    public record Role(@Doc("Template permits this port role") String role,
                       @Doc("Eligible template cells; a cell can contribute to several roles") int cells) {}

    public record Altar(
            @Doc("observed, unavailable, mod_unavailable, version_unsupported, or adapter_unavailable")
            String status,
            @Doc("Exact Runic Star Altar controller ID for an observed station") String block,
            @Doc("Controller-reported formed or unformed; unknown means no evidence") String shape,
            @Doc("template_only, unavailable; installed or linked ports are never inferred") String ports,
            @Doc("Union count of slots permitting the reported roles; -1 means unknown") int eligibleCells,
            @Doc("Allowed hatch role counts from this controller's active template, not live links") List<Role> allowed,
            @Doc("Logical server game tick, or -1 if unavailable") long tick) {}

    @Fn("Read a local approved Modern Industrialization Runic Star Altar controller.")
    @Example("return workshop.runic.altar(0, 64, 0)")
    @Note("Reports the controller's current shape flag and allowed roles in its active template, not placed hatches, their contents, recipe progress or power.")
    @Note("Requires MI 2.3.5 or 2.5.14 and an authorized visible local station; never builds or rematches the structure.")
    public static Altar altar(ServerCall call, At at) {
        if (call.isReplay()) return unavailable("unavailable");
        var body = call.her();
        if (body == null) return unavailable("unavailable");
        var level = body.serverLevel();
        if (!level.getServer().isSameThread()) return unavailable("unavailable");
        var settings = Observer.authorized(body, Feature.MACHINES);
        if (settings == null) return unavailable("unavailable");
        try {
            var version = version();
            if (version == Version.MISSING) return unavailable("mod_unavailable");
            if (version == Version.UNSUPPORTED) return unavailable("version_unsupported");
            if (!Observer.visibleStation(body, settings, new Policy.Cell(at.x, at.y, at.z), ALTAR)) {
                return unavailable("unavailable");
            }
            var controller = level.getBlockEntity(new BlockPos(at.x, at.y, at.z));
            if (controller == null || controller.isRemoved()) return unavailable("adapter_unavailable");
            var loader = controller.getClass().getClassLoader();
            var multiblock = Class.forName(CLASSES + "MultiblockMachineBlockEntity", false, loader);
            var template = Class.forName(CLASSES + "ShapeTemplate", false, loader);
            if (!multiblock.isInstance(controller)) return unavailable("adapter_unavailable");
            boolean formed = (Boolean) multiblock.getMethod("isShapeValid").invoke(controller);
            long tick = level.getGameTime();
            var active = multiblock.getMethod("getActiveShape").invoke(controller);
            if (!template.isInstance(active)) return observed(formed, null, tick);
            var entries = template.getField("hatchFlags").get(active);
            return observed(formed, entries instanceof Map<?, ?> map ? cells(version, loader, map) : null, tick);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (e instanceof InvocationTargetException wrapped && wrapped.getCause() instanceof Error error
                    && !(error instanceof LinkageError)) throw error;
            return unavailable("adapter_unavailable");
        }
    }

    static List<List<String>> cells(Version version, ClassLoader loader, Map<?, ?> map)
            throws ReflectiveOperationException {
        if (map.size() > MAX_TEMPLATE_CELLS) return null;
        var flags = Class.forName(CLASSES + "HatchFlags", false, loader);
        var hatch = Class.forName(CLASSES + "HatchType", false, loader);
        var cells = new ArrayList<List<String>>();
        if (version == Version.MI_235) {
            // 2.3.5 uses a bit mask with an enum, not a set of registry-backed hatch types.
            var allows = flags.getMethod("allows", hatch);
            var roles = hatch.getEnumConstants();
            if (roles == null) return null;
            for (var e : map.entrySet()) {
                if (!(e.getKey() instanceof BlockPos) || !flags.isInstance(e.getValue())) return null;
                var ids = new ArrayList<String>();
                for (Object role : roles) {
                    if ((Boolean) allows.invoke(e.getValue(), role)) {
                        ids.add(((Enum<?>) role).name().toLowerCase(Locale.ROOT));
                    }
                }
                if (!ids.isEmpty()) cells.add(ids);
            }
        } else if (version == Version.MI_2514) {
            var values = flags.getMethod("values");
            var id = hatch.getMethod("id");
            for (var e : map.entrySet()) {
                if (!(e.getKey() instanceof BlockPos) || !flags.isInstance(e.getValue())
                        || !(values.invoke(e.getValue()) instanceof Set<?> roles)
                        || roles.size() > PORTS.size()) return null;
                var ids = new ArrayList<String>();
                for (Object role : roles) {
                    if (!hatch.isInstance(role) || !(id.invoke(role) instanceof ResourceLocation key)
                            || !MOD.equals(key.getNamespace())) return null;
                    ids.add(key.getPath());
                }
                if (!ids.isEmpty()) cells.add(ids);
            }
        } else return null;
        return cells;
    }

    static Altar unavailable(String status) {
        return new Altar(status, "", "unknown", "unavailable", -1, List.of(), -1);
    }

    static Altar observed(boolean formed, List<List<String>> cells, long tick) {
        String shape = formed ? "formed_reported" : "unformed_reported";
        var missing = new Altar("observed", ALTAR, shape, "unavailable", -1, List.of(), tick);
        if (cells == null || cells.size() > MAX_TEMPLATE_CELLS) return missing;
        int eligibleCells = 0;
        var counts = new TreeMap<String, Integer>();
        for (var roles : cells) {
            if (roles == null || roles.size() > PORTS.size()) return missing;
            if (roles.isEmpty()) continue;
            var seen = new java.util.HashSet<String>();
            for (String role : roles) {
                if (role == null || !PORTS.contains(role) || !seen.add(role)) return missing;
                counts.merge(role, 1, Integer::sum);
            }
            if (++eligibleCells > MAX_PORT_CELLS) return missing;
        }
        if (eligibleCells == 0) return missing;
        var allowed = counts.entrySet().stream().map(e -> new Role(e.getKey(), e.getValue())).toList();
        return new Altar("observed", ALTAR, shape, "template_only", eligibleCells, allowed, tick);
    }
}
