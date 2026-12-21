package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

/** One native SPS valve; no whole-structure scan, inventory query, simulation or write. */
public final class MekanismSpsPortApi {
    private static final String PORT = "mekanism:sps_port";
    private static final String BASE = "mekanism.";
    private static final Set<String> DIRECTIONS = Set.of("north","east","south","west","up","down");
    private static final long LUA_MAX_EXACT = 9_007_199_254_740_991L;
    private MekanismSpsPortApi() {}

    public record Position(
            @Doc("X of one owner-approved visible SPS port.") int x,
            @Doc("Y of the port.") int y,
            @Doc("Z of the port.") int z) {}
    public record Port(
            @Doc("observed, unformed, partial, unavailable, mod_unavailable, version_unsupported, adapter_unavailable.")
            String status,
            @Doc("Exact SPS port block registry ID, or empty if withheld.") String block,
            @Doc("formed, unformed, or unknown. No claim of production.") String formation,
            @Doc("World direction of the exact native valve. Empty means unknown; not a single-block relative face.")
            String outside_face,
            @Doc("input_mode, output_mode, or unknown; this is the raw configured mode, not an exclusive access claim.")
            String chemical_mode,
            @Doc("enabled, disabled, or unknown; controls native automatic export, not successful transfer.")
            String chemical_auto_eject,
            @Doc("The formed SPS accepts this chemical as feedstock. Empty means not observed; not a tank reading.")
            String declared_feedstock,
            @Doc("The formed SPS declares this product. Empty means not observed; not a tank reading.")
            String declared_product,
            @Doc("linked, not_linked, or unknown; only a coil registered for this exact valve; not power delivery.")
            String coil_state,
            @Doc("Access method: read_only.") String write_policy,
            @Doc("Logical server observation tick, or -1 if withheld.") long tick) {}

    @Fn("Read one exact owner-approved Mekanism SPS port, its formed valve outside and configured chemical role.")
    @Example("return workshop.mekanism_multiblock.sps_port(12, 64, -8)")
    @Note("Mekanism API family 10.7.19. Uses the SPS formation registry, not a guess from player facing or block shape.")
    @Note("Does not check stock, transfer permission, neighbor connection, power flow or recipe execution.")
    public static Port spsPort(ServerCall call, Position at) {
        if (call.isReplay() || at == null) return withheld("unavailable");
        var body = call.her();
        if (body == null) return withheld("unavailable");
        var level = body.serverLevel();
        if (!level.getServer().isSameThread()) return withheld("unavailable");
        var settings = Observer.authorized(body, Feature.MACHINES);
        if (settings == null) return withheld("unavailable");
        var mod = ModList.get().getModContainerById("mekanism");
        if (mod.isEmpty()) return withheld("mod_unavailable");
        if (!Observer.visibleStation(body, settings, new Policy.Cell(at.x(), at.y(), at.z()), PORT))
            return withheld("unavailable");

        try {
            // FML mod metadata omits the distribution build number (.85).
            Object version = IModInfo.class.getMethod("getVersion").invoke(mod.get().getModInfo());
            if (version == null || !"10.7.19".equals(version.toString())) return withheld("version_unsupported");
            var pos = new BlockPos(at.x(), at.y(), at.z());
            var tile = level.getBlockEntity(pos);
            var owner = body.resolveOwnerPlayer();
            if (tile == null || owner == null || tile.isRemoved() || tile.getLevel() != level ||
                    !pos.equals(tile.getBlockPos()) || !hasNativeAccess(level, pos, tile, owner.getUUID(), body.getUUID()))
                return withheld("unavailable");
            return observeNative(tile, level.getGameTime());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            if (error instanceof InvocationTargetException failure && failure.getCause() instanceof Error fatal
                    && !(fatal instanceof LinkageError)) throw fatal;
            return withheld("adapter_unavailable");
        }
    }

    private static Class<?> nativeClass(String tail) throws ClassNotFoundException {
        return Class.forName(BASE + tail, false, MekanismSpsPortApi.class.getClassLoader());
    }

    private static boolean hasNativeAccess(Level level, BlockPos pos, BlockEntity tile, UUID owner, UUID body)
            throws ReflectiveOperationException {
        Class<?> security = nativeClass("api.security.IBlockSecurityUtils");
        var check = security.getMethod("canAccess", UUID.class, Level.class, BlockPos.class, BlockState.class,
                BlockEntity.class);
        var nativeSecurity = security.getField("INSTANCE").get(null);
        var state = level.getBlockState(pos);
        return Boolean.TRUE.equals(check.invoke(nativeSecurity, owner, level, pos, state, tile))
            && Boolean.TRUE.equals(check.invoke(nativeSecurity, body, level, pos, state, tile));
    }

    static Port observeNative(BlockEntity tile, long tick) throws ReflectiveOperationException {
        Class<?> port = nativeClass("common.tile.multiblock.TileEntitySPSPort");
        Class<?> sps = nativeClass("common.content.sps.SPSMultiblockData");
        if (tile == null || !port.isInstance(tile)) return withheld("unavailable");
        var data = port.getMethod("getMultiblock").invoke(tile);
        if (!sps.isInstance(data)) return withheld("adapter_unavailable");
        if (!Boolean.TRUE.equals(sps.getMethod("isFormed").invoke(data)))
            return project(false, null, null, null, tick);

        var valves = sps.getField("valves").get(data);
        if (!(valves instanceof Collection<?> registered)) return withheld("adapter_unavailable");
        var valveType = nativeClass("common.lib.multiblock.IValveHandler$ValveData");
        var location = valveType.getField("location");
        var side = valveType.getField("side");
        var faces = new ArrayList<String>(1);
        var pos = tile.getBlockPos();
        for (var valve : registered) {
            if (!valveType.isInstance(valve)) return withheld("adapter_unavailable");
            if (pos.equals(location.get(valve))) {
                var face = side.get(valve);
                faces.add(face instanceof Direction outward ? outward.getName() : null);
            }
        }
        // Read the native coil registry, not speculative energy capability or data from other valves.
        var coils = sps.getField("coilData").get(data);
        var map = nativeClass("common.content.sps.SPSMultiblockData$SyncableCoilData").getField("coilMap").get(coils);
        var linked = map instanceof Map<?,?> rows ? rows.containsKey(pos) : null;
        var autoExport = (Boolean)port.getMethod("getActive").invoke(tile);
        return project(true, faces, autoExport, linked, tick);
    }

    // Shared projection feeds the real SDK test while keeping counterpart discovery on the logical server.
    static Port project(boolean formed, Collection<String> exactValveFaces, Boolean autoOutput,
                        Boolean linked, long tick) {
        if (tick < 0 || tick > LUA_MAX_EXACT) return withheld("adapter_unavailable");
        if (!formed) return new Port("unformed",PORT,"unformed","","unknown","unknown","","","unknown","read_only",tick);
        var outward = exactValveFaces == null || exactValveFaces.size() != 1 ? null : exactValveFaces.iterator().next();
        if (outward == null || !DIRECTIONS.contains(outward) || autoOutput == null || linked == null)
            return new Port("partial",PORT,"formed","","unknown","unknown","","","unknown","read_only",tick);
        return new Port("observed",PORT,"formed",outward,autoOutput ? "output_mode" : "input_mode",
            autoOutput ? "enabled" : "disabled","mekanism:polonium","mekanism:antimatter",
            linked ? "linked" : "not_linked","read_only",tick);
    }

    static Port withheld(String status) {
        return new Port(status,"","unknown","","unknown","unknown","","","unknown","read_only",-1);
    }
}
