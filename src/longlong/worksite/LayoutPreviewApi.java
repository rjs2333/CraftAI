package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.lang.reflect.InvocationTargetException;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

/** Owner-opted-in pilot. Statics only; no sessions, writes, simulation of mod transfers, or production estimates. */
public final class LayoutPreviewApi {
    private static final String POWAH="powah";
    private static final String ORB="powah:energizing_orb";
    private static final String POWAH_NS="owmii.powah.block.";
    private static final String ENERGY_CELL=POWAH_NS+"energycell.EnergyCellTile";
    private static final String ROD=POWAH_NS+"energizing.EnergizingRodTile";
    private static final String ORB_TILE=POWAH_NS+"energizing.EnergizingOrbTile";
    private static final long MAX_LUA_INTEGER=9_007_199_254_740_991L;

    private LayoutPreviewApi() {}

    public record LayoutAnchor(@Doc("Pilot profile: powah or ars, explicitly approved by the isolated-world owner.") String profile,
                               @Doc("Approved exact anchor X.") int x, @Doc("Approved exact anchor Y.") int y,
                               @Doc("Approved exact anchor Z.") int z) {}

    public record LayoutOption(
            @Doc("Fixed geometry option: surface, trench, shared_hall or closed_room.") String name,
            @Doc("blueprint_only, local_facts_observed, unknown or cannot_place; never a throughput claim.") String status,
            @Doc("Bounded reasons; no hidden block identity, remote coordinates, or inventories.") List<String> reasons,
            @Doc("Human-only layer diagram with x increasing right and z down; empty for blocked or unknown options.") String diagram,
            @Doc("Exclusive plan footprint in XZ block cells.") int area,
            @Doc("Full walking envelope, including any separately approved shared aisle.") int walking_area,
            @Doc("Designed number of same-tier cable blocks, never a measured rate.") int cable_blocks,
            @Doc("Cable exposure proxy looking at the station layer; -1 when withheld.") int exposed_cables,
            @Doc("Sum of shortest single trips from entrance to each service position, -1 when unverified.") int service_walk_sum) {}

    public record LayoutResponse(
            @Doc("preview, invalid_anchor, unavailable, adapter_unavailable, mod_unavailable, version_unsupported or unsupported_rule.") String status,
            @Doc("Selected pilot; empty unless this preview was authorized.") String profile,
            @Doc("Current logical-server game tick or -1; preview does not make a durable claim.") long tick,
            @Doc("Current effective Ars recipe ID when confirmed by the approved lookup; empty otherwise.") String recipe,
            @Doc("Fixed measurement sentinel unmeasured: never infer real throughput from geometry.") String throughput,
            @Doc("At most two bounded diagram options; no action records or executable task.") List<LayoutOption> options) {}

    @Fn("Compare two fixed layout diagrams at an exact locally approved plot; no placement, transfer, or world writes.")
    @Example("return workshop.layout.preview('powah', 0, 65, 0)")
    @Note("Pilot for Powah 6.2.10 (same-tier FE wire, rod-to-orb binding) and Ars Nouveau 5.14.0 (fixed four-pedestal zero-Source recipe).")
    @Note("Footprints, cable visibility and service access are not measured throughput. A blocked or unknown option never returns a diagram.")
    public static LayoutResponse preview(ServerCall call, LayoutAnchor input) {
        if (call==null || call.isReplay()) return unavailable("unavailable");
        var body=call.her();
        if (body==null || !body.serverLevel().getServer().isSameThread()) return unavailable("unavailable");
        var settings=Observer.authorized(body, Feature.MACHINES);
        if (settings==null) return unavailable("unavailable");
        if (input==null || !LayoutPlanner.supported(input.profile)) return unavailable("unsupported_rule");
        var anchor=new LayoutPlanner.Site(input.x,input.y,input.z);
        if (!anchor.validAbsolute()) return unavailable("invalid_anchor");
        var plot=settings.layoutPlots().stream().filter(p->p.profile().equals(input.profile) && p.anchor().equals(anchor)).findFirst().orElse(null);
        if (plot==null || Observer.layoutAnchorOutside(body,settings,anchor)) return unavailable("unavailable");
        try {
            String arsRecipe="";
            if (POWAH.equals(input.profile)) {
                var mod=ModList.get().getModContainerById(POWAH);
                if (mod.isEmpty()) return unavailable("mod_unavailable");
                if (!"6.2.10".equals(IModInfo.class.getMethod("getVersion").invoke(mod.get().getModInfo()).toString())) {
                    return unavailable("version_unsupported");
                }
            } else {
                var recipe=ArsApparatusApi.apparatus_recipe(call,new ArsApparatusApi.ArsApparatusQuery(LayoutPlanner.ARS_RECIPE));
                if (Set.of("mod_unavailable","version_unsupported","unavailable","adapter_unavailable").contains(recipe.status())) {
                    return unavailable(recipe.status());
                }
                if (!"effective_exact".equals(recipe.status()) || recipe.pedestals().size()!=4 || recipe.source_cost()!=0) {
                    return unavailable("unsupported_rule");
                }
                arsRecipe=recipe.id();
            }
            return format(plot,new Live(body,settings,plot),body.serverLevel().getGameTime(),arsRecipe);
        } catch (ReflectiveOperationException|RuntimeException|LinkageError e) {
            propagateFatal(e);
            return unavailable("adapter_unavailable");
        }
    }

    @Fn("Read one approved AE2 cable face and this local segment's bounded channel hint; never scans the network.")
    @Example("return workshop.layout.ae2_link(0, 65, 0, 'east')")
    @Note("AE2 19.2.20, original central cable. An observed local connection or capacity margin does not prove a new device can join.")
    public static Ae2LayoutLink.LinkHint ae2_link(ServerCall call, Ae2LayoutLink.LinkRequest request){
        return Ae2LayoutLink.read(call,request);
    }

    static LayoutResponse format(LayoutPlanner.Plot plot, LayoutPlanner.World world, long tick, String recipe) {
        if (tick<0 || tick>MAX_LUA_INTEGER) return unavailable("adapter_unavailable");
        var options=LayoutPlanner.run(plot,world).stream().map(c->new LayoutOption(c.name(),c.status(),c.reasons(),
                c.diagram(),c.area(),c.walkingArea(),c.cableCount(),c.exposed(),c.serviceWalkSum())).toList();
        return new LayoutResponse("preview",plot.profile(),tick,recipe,"unmeasured",options);
    }
    static LayoutResponse unavailable(String status) {
        return new LayoutResponse(status,"",-1,"","unmeasured",List.of());
    }

    static List<LayoutPlanner.Plot> parsePlots(JsonObject manifest) {
        if (!manifest.has("layout_preview_plots")) return List.of();
        var rows=manifest.getAsJsonArray("layout_preview_plots");
        if (rows.size()>2) throw new IllegalArgumentException("layout plot count");
        var plots=new ArrayList<LayoutPlanner.Plot>();
        var anchors=new HashSet<LayoutPlanner.Site>();
        for (var row:rows) {
            var o=row.getAsJsonObject();
            var profile=o.getAsJsonPrimitive("profile");
            if (profile==null || !profile.isString() || profile.getAsString().length()>8) throw new IllegalArgumentException("layout profile");
            var anchor=new LayoutPlanner.Site(integer(o,"x"),integer(o,"y"),integer(o,"z"));
            if (!anchors.add(anchor)) throw new IllegalArgumentException("duplicate layout anchor");
            boolean shared=false;
            if(o.has("shared_walkway")) {
                if (!(o.get("shared_walkway") instanceof JsonPrimitive yes) || !yes.isBoolean()) throw new IllegalArgumentException("layout shared_walkway");
                shared=yes.getAsBoolean();
            }
            var keepOut=new HashSet<LayoutPlanner.Site>();
            if (o.has("keep_out")) {
                var xs=o.getAsJsonArray("keep_out");
                if (xs.size()>LayoutPlanner.MAX_KEEP_OUT) throw new IllegalArgumentException("layout keep_out");
                for (var relative:xs) {
                    var pos=relative.getAsJsonObject();
                    if (!keepOut.add(new LayoutPlanner.Site(integer(pos,"dx"),integer(pos,"dy"),integer(pos,"dz")))) {
                        throw new IllegalArgumentException("duplicate layout keep_out");
                    }
                }
            }
            // Conservative fixed enclosing box (-2..4, -2..1, -1..2). Forbid overlap so another
            // opted-in anchor cannot read or use a protected cell from this plot.
            if(plots.stream().anyMatch(p->Math.abs(p.anchor().x()-anchor.x())<=6
                    && Math.abs(p.anchor().y()-anchor.y())<=3 && Math.abs(p.anchor().z()-anchor.z())
                    <= (LayoutPlanner.AE2.equals(p.profile()) || LayoutPlanner.AE2.equals(profile.getAsString()) ? 4 : 3))) {
                throw new IllegalArgumentException("overlapping layout plots");
            }
            var ae2Faces=new HashSet<String>();
            if(o.has("ae2_faces")){
                var faces=o.getAsJsonArray("ae2_faces");
                if (faces.size()>6 || !LayoutPlanner.AE2.equals(profile.getAsString()))throw new IllegalArgumentException("layout ae2 faces");
                for(var face:faces){
                    if(!(face instanceof JsonPrimitive s) || !s.isString() || !ae2Faces.add(s.getAsString())){
                        throw new IllegalArgumentException("layout ae2 face");
                    }
                }
            }
            plots.add(new LayoutPlanner.Plot(profile.getAsString(),anchor,shared,keepOut,ae2Faces));
        }
        return List.copyOf(plots);
    }
    private static int integer(JsonObject o, String name) {
        JsonElement raw=o.get(name);
        if (!(raw instanceof JsonPrimitive n) || !n.isNumber()) throw new IllegalArgumentException("layout coordinate");
        return n.getAsBigDecimal().intValueExact();
    }

    private static BlockPos pos(LayoutPlanner.Site s) { return new BlockPos(s.x(),s.y(),s.z()); }

    private static void propagateFatal(Throwable e) {
        if (e instanceof InvocationTargetException wrapped && wrapped.getCause() instanceof Error error
                && !(error instanceof LinkageError)) throw error;
    }

    @FunctionalInterface
    interface LocalModeRead { Object get() throws ReflectiveOperationException; }

    static LayoutPlanner.Fact localPort(String redstoneMode, LocalModeRead localSide) throws ReflectiveOperationException {
        // Redstone-dependent live state is deliberately unsupported. There is no path to a neighbor-signal scan.
        if ("ON".equals(redstoneMode) || "OFF".equals(redstoneMode)) return LayoutPlanner.Fact.SIGNAL_DEPENDENT;
        if (!"IGNORE".equals(redstoneMode)) return LayoutPlanner.Fact.UNKNOWN;
        var observed=localSide.get();
        if (!(observed instanceof Boolean yes)) return LayoutPlanner.Fact.UNKNOWN;
        return yes?LayoutPlanner.Fact.EXPECTED:LayoutPlanner.Fact.WRONG;
    }

    private static final class Live implements LayoutPlanner.World {
        private final Observer.LayoutView view;
        Live(NumenPlayer body, Observer.Settings settings, LayoutPlanner.Plot plot) {
            this.view=new Observer.LayoutView(body,settings,plot);
        }
        @Override public LayoutPlanner.Sample geometry(LayoutPlanner.Site absolute) { return view.geometry(absolute); }

        @Override public LayoutPlanner.Fact face(LayoutPlanner.Site absolute, LayoutPlanner.Role role, String id, LayoutPlanner.Side side) {
            if (!view.visibleStation(absolute,id)) return LayoutPlanner.Fact.UNKNOWN;
            var p=pos(absolute);
            var face=switch(side) { case E -> Direction.EAST;case W -> Direction.WEST;case D -> Direction.DOWN;case U -> Direction.UP; };
            if (role==LayoutPlanner.Role.CORE || role==LayoutPlanner.Role.APPARATUS || role==LayoutPlanner.Role.ROD) {
                // This block state is now an exact, visible, permitted approved station in a currently loaded chunk.
                var state=view.getBlockState(p);
                if (!state.hasProperty(BlockStateProperties.FACING)) return LayoutPlanner.Fact.UNKNOWN;
                var observed=state.getValue(BlockStateProperties.FACING);
                if (role==LayoutPlanner.Role.CORE) return observed.getAxis()==face.getAxis()?LayoutPlanner.Fact.EXPECTED:LayoutPlanner.Fact.WRONG;
                if (observed!=face) return LayoutPlanner.Fact.WRONG;
                if (role==LayoutPlanner.Role.APPARATUS) return LayoutPlanner.Fact.EXPECTED;
            }
            var tile=view.approvedLiveTile(absolute,id,role==LayoutPlanner.Role.CELL?ENERGY_CELL:ROD);
            if(tile==null) return LayoutPlanner.Fact.UNKNOWN;
            try {
                // Native EnergyCellTile.canExtractEnergy can read neighbor signals via Level.
                // Use only stored mode and the per-face array on this one approved tile, for rods and cells.
                var clazz=tile.getClass();
                var mode=clazz.getMethod("getRedstoneMode").invoke(tile);
                if (!(mode instanceof Enum<?> rs) || !rs.getDeclaringClass().getName().equals("owmii.powah.lib.logistics.Redstone")) {
                    return LayoutPlanner.Fact.UNKNOWN;
                }
                return localPort(rs.name(),()-> {
                    var cfg=clazz.getMethod("getSideConfig").invoke(tile);
                    if(cfg==null || !cfg.getClass().getName().equals("owmii.powah.lib.logistics.energy.SideConfig"))return null;
                    var transfer=cfg.getClass().getMethod("getType",Direction.class).invoke(cfg,face);
                    if(transfer==null || !transfer.getClass().getName().equals("owmii.powah.lib.logistics.Transfer"))return null;
                    return transfer.getClass().getField(role==LayoutPlanner.Role.CELL?"canExtract":"canReceive").get(transfer);
                });
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                propagateFatal(e); return LayoutPlanner.Fact.UNKNOWN;
            }
        }
        @Override public LayoutPlanner.Fact binding(LayoutPlanner.Site rod, String id, LayoutPlanner.Site orb) {
            var source=view.approvedLiveTile(rod,id,ROD);
            if (source==null || view.approvedLiveTile(orb,ORB,ORB_TILE)==null) return LayoutPlanner.Fact.UNKNOWN;
            try {
                // Do not call getOrbTile() or read the foreign target. Compare only to this exact approved orb.
                if (!(source.getClass().getMethod("getOrbPos").invoke(source) instanceof BlockPos target)) return LayoutPlanner.Fact.UNKNOWN;
                if (BlockPos.ZERO.equals(target)) return LayoutPlanner.Fact.UNKNOWN;
                if (!pos(orb).equals(target)) return LayoutPlanner.Fact.WRONG;
                var api=Class.forName("owmii.powah.Powah",false,source.getClass().getClassLoader());
                var config=api.getMethod("config").invoke(null);
                var general=config.getClass().getField("general").get(config);
                var value=general.getClass().getField("energizing_range").get(general);
                if (!(value instanceof Integer d) || d<0) return LayoutPlanner.Fact.UNKNOWN;
                int delta=Math.max(Math.abs(rod.x()-orb.x()),Math.max(Math.abs(rod.y()-orb.y()),Math.abs(rod.z()-orb.z())));
                return delta<=d?LayoutPlanner.Fact.EXPECTED:LayoutPlanner.Fact.WRONG;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                propagateFatal(e); return LayoutPlanner.Fact.UNKNOWN;
            }
        }

    }
}
