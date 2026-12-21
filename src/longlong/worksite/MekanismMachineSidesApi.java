package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import java.util.UUID;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

/** A bounded snapshot of Mekanism's common sided configuration, not a transfer or mutation API. */
public final class MekanismMachineSidesApi {
    private static final String MOD = "mekanism";
    private static final String VERSION = "10.7.19"; // FML metadata of the exact tested 10.7.19.85 release.
    private static final List<String> SIDES = List.of("front", "back", "left", "right", "top", "bottom");
    private static final Set<String> DIRECTIONS = Set.of("north", "south", "east", "west", "up", "down");
    private static final List<String> RESOURCES = List.of("item", "energy", "fluid", "chemical", "heat");
    private static final Set<String> MODES = Set.of("none", "input", "input_1", "input_2", "output", "output_1",
            "output_2", "input_output", "energy", "extra");
    private static final long MAX_LUA_INT = 9_007_199_254_740_991L;

    private MekanismMachineSidesApi() {}

    public record MekanismMachineSidesPosition(
            @Doc("X of exactly one locally approved and visible station.") int x,
            @Doc("Y of the approved station.") int y,
            @Doc("Z of the approved station.") int z) {}

    public record MekanismMachineSideChannel(
            @Doc("item, energy, fluid, chemical or heat.") String resource,
            @Doc("Native DataType such as input_1 or output; empty if not reported.") String mode,
            @Doc("enabled, disabled_by_machine, not_configurable, or unknown. Enabled is not authorization to write.")
            String native_side,
            @Doc("allowed, blocked or unknown under the current native slot configuration; not a trial transfer.")
            String input,
            @Doc("allowed, blocked or unknown under the current native slot configuration; not a trial transfer.")
            String output,
            @Doc("Modes supported for this machine's channel; not a promise that the selected side can change.")
            List<String> supported_modes) {}

    public record MekanismMachineSideSnapshot(
            @Doc("Relative native face: front, back, left, right, top or bottom.") String relative,
            @Doc("Actual adjacent world direction; compare this before connecting a cable or pipe.") String direction,
            @Doc("Five named channel observations; unconfigured is not evidence of no physical capability.")
            List<MekanismMachineSideChannel> channels) {}

    public record MekanismMachineSidesObservation(
            @Doc("observed, partial, unavailable, unsupported_machine, mod_unavailable, version_unsupported or adapter_unavailable.")
            String status,
            @Doc("Observed actual block ID. Empty when unavailable.") String block,
            @Doc("Actual native front direction. Empty when unavailable.") String facing,
            @Doc("Six verified world/relative faces. Empty when unavailable.") List<MekanismMachineSideSnapshot> faces,
            @Doc("This adapter is read_only and does not grant or test write authorization.") String write_policy,
            @Doc("Logical server observation tick, or -1 if unavailable.") long tick) {}

    @Fn("Read the six faces and native resource-channel configuration of a nearby owner-approved Mekanism station.")
    @Example("return workshop.mekanism_machine.sides(12, 64, -8)")
    @Note("Requires the Mekanism 10.7.19 API family (release 10.7.19.85), the exact visible approved station and native access for owner and companion. Not a machine catalogue.")
    @Note("Reads mode and native slot direction, not transport, connected neighbours, energy present, inventory or permission to change settings.")
    public static MekanismMachineSidesObservation sides(ServerCall call, MekanismMachineSidesPosition at) {
        if (call.isReplay() || at == null) return withheld("unavailable");
        var body = call.her();
        if (body == null) return withheld("unavailable");
        var level = body.serverLevel();
        if (!level.getServer().isSameThread()) return withheld("unavailable");
        var settings = Observer.authorized(body, Feature.MACHINES);
        if (settings == null) return withheld("unavailable");
        var cell = new Policy.Cell(at.x, at.y, at.z);
        String expected = null;
        for (var site : settings.scope().approved()) {
            if (site.kind() != Policy.Kind.STATION || !site.at().equals(cell)) continue;
            if (expected != null) return withheld("unavailable");
            expected = site.expectedBlock();
        }
        if (expected == null || !Observer.visibleStation(body, settings, cell, expected)) return withheld("unavailable");
        var mod = ModList.get().getModContainerById(MOD);
        if (mod.isEmpty()) return withheld("mod_unavailable");
        try {
            Object version = IModInfo.class.getMethod("getVersion").invoke(mod.get().getModInfo());
            if (version == null || !VERSION.equals(version.toString())) return withheld("version_unsupported");
            var pos = new BlockPos(at.x, at.y, at.z);
            var tile = level.getBlockEntity(pos);
            if (tile == null || tile.isRemoved() || tile.getLevel() != level || !tile.getBlockPos().equals(pos)) {
                return withheld("unavailable");
            }
            var loader = MekanismMachineSidesApi.class.getClassLoader();
            // Observe only what both the lease owner and the actual in-game companion can access natively.
            var security = load("mekanism.api.security.IBlockSecurityUtils", loader);
            var access = security.getMethod("canAccess", UUID.class, Level.class, BlockPos.class, BlockState.class, BlockEntity.class);
            var nativeSecurity = security.getField("INSTANCE").get(null);
            var state = level.getBlockState(pos);
            var owner = body.resolveOwnerPlayer();
            if (owner == null || !Boolean.TRUE.equals(access.invoke(nativeSecurity, owner.getUUID(), level, pos, state, tile))
                    || !Boolean.TRUE.equals(access.invoke(nativeSecurity, body.getUUID(), level, pos, state, tile))) {
                return withheld("unavailable");
            }
            var contract = load("mekanism.common.tile.interfaces.ISideConfiguration", loader);
            if (!contract.isInstance(tile)) return withheld("unsupported_machine");
            var direction = (Direction) contract.getMethod("getDirection").invoke(tile);
            var component = contract.getMethod("getConfig").invoke(tile);
            if (direction == null || component == null) return withheld("adapter_unavailable");
            return project(expected, new NativeMatrix(loader, component, direction), level.getGameTime());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            if (failure instanceof InvocationTargetException invocation && invocation.getCause() instanceof Error error
                    && !(error instanceof LinkageError)) throw error;
            return withheld("adapter_unavailable");
        }
    }

    static MekanismMachineSidesObservation withheld(String status) {
        return new MekanismMachineSidesObservation(status, "", "", List.of(), "read_only", -1);
    }

    /** Raw native fields, not inferred from the enum's user-facing name. */
    record ReadFace(boolean sideEnabled, String mode, Boolean input, Boolean output) {}
    interface Matrix {
        String facing();
        String worldFace(String relative) throws ReflectiveOperationException;
        boolean configurable(String resource) throws ReflectiveOperationException;
        Set<String> modes(String resource) throws ReflectiveOperationException;
        ReadFace read(String resource, String relative, String worldFace) throws ReflectiveOperationException;
    }

    static MekanismMachineSidesObservation project(String block, Matrix source, long tick) throws ReflectiveOperationException {
        if (!Policy.registryId(block) || tick < 0 || tick > MAX_LUA_INT || source == null || source.facing() == null || !DIRECTIONS.contains(source.facing())) {
            return withheld("adapter_unavailable");
        }
        var map = new LinkedHashMap<String, String>();
        var worldDirections = new HashSet<String>();
        for (String side : SIDES) {
            var world = source.worldFace(side);
            if (world == null || !DIRECTIONS.contains(world) || !worldDirections.add(world)) return withheld("adapter_unavailable");
            map.put(side,world);
        }
        if (!map.get("front").equals(source.facing())) return withheld("adapter_unavailable");

        Map<String, List<String>> modes = new LinkedHashMap<>();
        var unavailable = new ArrayList<String>();
        for (var resource : RESOURCES) {
            if (!source.configurable(resource)) {
                unavailable.add(resource);
                continue;
            }
            var row = source.modes(resource);
            if (row != null && !row.isEmpty() && row.size() <= MODES.size() && row.contains("none")
                    && row.stream().allMatch(s -> s != null && MODES.contains(s))) {
                modes.put(resource, row.stream().sorted().toList());
            }
        }
        if (unavailable.size() == RESOURCES.size()) return withheld("unsupported_machine");
        var faces = new ArrayList<MekanismMachineSideSnapshot>();
        boolean partial = false;
        for (var entry : map.entrySet()) {
            var channels = new ArrayList<MekanismMachineSideChannel>();
            for (var resource : RESOURCES) {
                MekanismMachineSideChannel channel;
                if (unavailable.contains(resource)) {
                    channel = channel(resource, "", "not_configurable", "unknown", "unknown", List.of());
                } else if (!modes.containsKey(resource)) {
                    channel = channel(resource, "", "unknown", "unknown", "unknown", List.of());
                } else {
                    channel = summarize(resource, modes.get(resource), source.read(resource, entry.getKey(), entry.getValue()));
                }
                partial |= "unknown".equals(channel.native_side) || (!"not_configurable".equals(channel.native_side)
                        && ("unknown".equals(channel.input) || "unknown".equals(channel.output)));
                channels.add(channel);
            }
            faces.add(new MekanismMachineSideSnapshot(entry.getKey(), entry.getValue(), List.copyOf(channels)));
        }
        return new MekanismMachineSidesObservation(partial ? "partial" : "observed", block,
                source.facing(), List.copyOf(faces), "read_only", tick);
    }

    private static MekanismMachineSideChannel summarize(String resource, List<String> modes, ReadFace r) {
        if (r == null || r.mode == null || !modes.contains(r.mode)) {
            return channel(resource, "", "unknown", "unknown", "unknown", modes);
        }
        if (!r.sideEnabled) {
            return channel(resource, r.mode, "disabled_by_machine", "blocked", "blocked", modes);
        }
        if ("none".equals(r.mode)) {
            return channel(resource, r.mode, "enabled", "blocked", "blocked", modes);
        }
        if (r.input == null || r.output == null) {
            return channel(resource, r.mode, "enabled", "unknown", "unknown", modes);
        }
        return channel(resource, r.mode, "enabled",
                r.input ? "allowed" : "blocked", r.output ? "allowed" : "blocked", modes);
    }

    private static MekanismMachineSideChannel channel(String resource, String mode, String side,
                                                       String input, String output, List<String> modes) {
        return new MekanismMachineSideChannel(resource, mode, side, input, output, modes);
    }

    private static Class<?> load(String name, ClassLoader loader) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    private static String enumName(Object value) {
        return value instanceof Enum<?> e ? e.name().toLowerCase(Locale.ROOT) : null;
    }

    static ReadFace nativePort(boolean enabled, String mode, Class<?> slotType, Object slot) throws ReflectiveOperationException {
        if (!slotType.isInstance(slot)) return new ReadFace(enabled,mode,null,null);
        // ISlotInfo.isEmpty() would read current inventory; it does not tell whether an empty input accepts items.
        return new ReadFace(enabled,mode,(Boolean)slotType.getMethod("canInput").invoke(slot),
                (Boolean)slotType.getMethod("canOutput").invoke(slot));
    }

    /** Only public, version-locked Mekanism methods; no private data, simulation or side effects. */
    static final class NativeMatrix implements Matrix {
        private final Direction front;
        private final Class<?> componentType, channelType, relType, configType, slotType;
        private final Object component;
        private final Map<String,Object> nativeChannels = new LinkedHashMap<>();
        private final Map<String,Object> nativeSides = new LinkedHashMap<>();
        private final Map<String,Object> config = new LinkedHashMap<>();

        NativeMatrix(ClassLoader loader, Object component, Direction front) throws ReflectiveOperationException {
            this.front = front;
            this.component = component;
            componentType = load("mekanism.common.tile.component.TileComponentConfig",loader);
            channelType = load("mekanism.common.lib.transmitter.TransmissionType",loader);
            relType = load("mekanism.api.RelativeSide",loader);
            configType = load("mekanism.common.tile.component.config.ConfigInfo",loader);
            slotType = load("mekanism.common.tile.component.config.slot.ISlotInfo",loader);
            if (!componentType.isInstance(component)) throw new IllegalArgumentException("native_config_identity");
            for (var side : relType.getEnumConstants()) nativeSides.put(enumName(side),side);
            var transmissions = (List<?>) componentType.getMethod("getTransmissions").invoke(component);
            if (transmissions == null || transmissions.size() > RESOURCES.size()) {
                throw new IllegalArgumentException("native_channels_shape");
            }
            for (var resource : transmissions) {
                String id = enumName(resource);
                if (!channelType.isInstance(resource) || !RESOURCES.contains(id) || nativeChannels.put(id,resource) != null) {
                    throw new IllegalArgumentException("native_channel_identity");
                }
                Object nativeConfig = componentType.getMethod("getConfig",channelType).invoke(component,resource);
                if (configType.isInstance(nativeConfig)) config.put(id,nativeConfig);
            }
        }

        @Override public String facing() { return front.getSerializedName(); }

        @Override public String worldFace(String relative) throws ReflectiveOperationException {
            var direction = (Direction) relType.getMethod("getDirection",Direction.class).invoke(nativeSides.get(relative),front);
            return direction == null ? null : direction.getSerializedName();
        }

        @Override public boolean configurable(String resource) { return nativeChannels.containsKey(resource); }

        @Override public Set<String> modes(String resource) throws ReflectiveOperationException {
            if (!config.containsKey(resource)) return null;
            var raw = (Set<?>) configType.getMethod("getSupportedDataTypes").invoke(config.get(resource));
            if (raw == null || raw.size() > MODES.size()) return null;
            var out = new java.util.HashSet<String>();
            for (var item : raw) {
                String value = enumName(item);
                if (value == null || !out.add(value)) return null;
            }
            return out;
        }

        @Override public ReadFace read(String resource, String relative, String world) throws ReflectiveOperationException {
            var nativeConfig = config.get(resource);
            if (nativeConfig == null) return null;
            Object side = nativeSides.get(relative);
            var type = enumName(configType.getMethod("getDataType",relType).invoke(nativeConfig,side));
            var enabled = (Boolean) configType.getMethod("isSideEnabled",relType).invoke(nativeConfig,side);
            if (enabled == null) return null;
            var slot = componentType.getMethod("getSlotInfo",channelType,Direction.class)
                    .invoke(component,nativeChannels.get(resource),Direction.byName(world));
            return nativePort(enabled,type,slotType,slot);
        }
    }
}
