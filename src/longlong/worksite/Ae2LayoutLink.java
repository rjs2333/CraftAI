package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.ServerCall;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.BooleanSupplier;
import net.minecraft.core.Direction;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

/** AE2's modelled local edge, not a whole-grid query, a pathfinding simulation, or a placement suggestion. */
public final class Ae2LayoutLink {
    private static final String VERSION="19.2.20";
    private static final String BUS="ae2:cable_bus";
    private static final String BUS_TILE="appeng.blockentity.networking.CableBusBlockEntity";
    private static final int MAX_LOCAL_EDGES=12; // central cable: six exterior neighbors and at most six face parts
    private static final String EDGE_CLASS="appeng.me.GridConnection";
    private static final String API="appeng.api.networking.";
    private static final String PREFIX="appeng.parts.networking.";
    private static final Set<String> ORIGINAL_CABLES=Set.of(PREFIX+"GlassCablePart",PREFIX+"CoveredCablePart",
            PREFIX+"SmartCablePart",PREFIX+"CoveredDenseCablePart",PREFIX+"SmartDenseCablePart");
    private static final Set<String> NODES=Set.of("appeng.me.InWorldGridNode","appeng.me.GridNode");
    private static final long MAX_LUA_INTEGER=9_007_199_254_740_991L;
    private Ae2LayoutLink(){}

    public record LinkRequest(@Doc("Approved AE2 cable bus x.") int x,@Doc("Approved AE2 cable bus y.") int y,
                              @Doc("Approved AE2 cable bus z.") int z,
                              @Doc("One world side: north, south, west, east, down or up.") String side){}
    public record LinkHint(
            @Doc("observed, unknown, unavailable, invalid_target, mod_unavailable or version_unsupported.") String status,
            @Doc("connected, no_native_edge, or unknown; no statement about item/energy transfer.") String connection,
            @Doc("This cable node's own allocation versus its native limit: node_headroom, node_at_limit, uncapped_mode, or unknown.") String node_channel_hint,
            @Doc("Selected world edge's finalized native used-channel count, not the node total; -1 if unavailable.") int edge_channels,
            @Doc("Reason when unsupported, out of scope, sharing ad-hoc capacity, booting, unpowered or inconsistent.") String reason,
            @Doc("Always unknown: this probe cannot certify that adding a new device will work.") String can_add_device,
            @Doc("Logical server tick when an actual authorized native edge was checked; -1 if unverified.") long tick){}

    record EdgeSample(boolean ready,boolean connected,boolean powered,String controller,Integer edgeUsed,Integer localUsed,Integer localMax){}
    enum Face {
        DOWN(0,-1,0), UP(0,1,0), NORTH(0,0,-1), SOUTH(0,0,1), WEST(-1,0,0), EAST(1,0,0);
        final LayoutPlanner.Site delta;
        Face(int x,int y,int z){delta=new LayoutPlanner.Site(x,y,z);}
    }
    static Face side(String input){
        if(input==null || input.length()>5)return null;
        try{return Face.valueOf(input.toUpperCase(Locale.ROOT));}
        catch(IllegalArgumentException ignored){return null;}
    }

    static LinkHint read(ServerCall call,LinkRequest request){
        if(call==null || call.isReplay())return absent("unavailable","no_live_body");
        var body=call.her();
        if(body==null || !body.serverLevel().getServer().isSameThread())return absent("unavailable","no_live_body");
        var settings=Observer.authorized(body, Feature.MACHINES);
        if(settings==null)return absent("unavailable","scope_unavailable");
        var face=request==null?null:side(request.side);
        if(face==null)return absent("invalid_target","invalid_side");
        var anchor=new LayoutPlanner.Site(request.x,request.y,request.z);
        if(!anchor.validAbsolute())return absent("invalid_target","invalid_anchor");
        var plot=settings.layoutPlots().stream().filter(p->LayoutPlanner.AE2.equals(p.profile()) && p.anchor().equals(anchor)).findFirst().orElse(null);
        if(plot==null || Observer.layoutAnchorOutside(body,settings,anchor))return absent("unavailable","scope_unavailable");
        try {
            var mod=ModList.get().getModContainerById("ae2");
            if(mod.isEmpty())return absent("mod_unavailable","ae2_not_loaded");
            var version=IModInfo.class.getMethod("getVersion").invoke(mod.get().getModInfo());
            if(version==null || !VERSION.equals(version.toString()))return absent("version_unsupported","ae2_version");
            if(!settings.scope().approved().contains(new Policy.Site(anchor.policyCell(),Policy.Kind.STATION,BUS))) {
                return absent("unknown","cable_station_unobserved");
            }
            var view=new Observer.LayoutView(body,settings,plot);
            var neighbor=anchor.shift(face.delta);
            // Explicitly authorize this facing cell, require it loaded/permitted/visible, then read the local cached edge.
            // No query of the neighboring block state at the end of the ray, and never its BE or graph endpoint.
            return withFacingProof(plot.ae2Faces().contains(face.name().toLowerCase(Locale.ROOT)),
                    ()->view.layoutCellVisibleThroughAir(neighbor),()-> {
                var tile=view.approvedCableThroughAir(anchor,neighbor,BUS,BUS_TILE);
                if(tile==null)return absent("unknown","cable_station_unobserved");
                var center=tile.getClass().getMethod("getPart",Direction.class).invoke(tile,new Object[]{null});
                if(center==null || !ORIGINAL_CABLES.contains(center.getClass().getName()))return absent("unknown","unsupported_central_part");
                var node=center.getClass().getMethod("getGridNode").invoke(center);
                if(node==null || !NODES.contains(node.getClass().getName())
                        || node.getClass().getMethod("getLevel").invoke(node)!=body.serverLevel()){
                    return absent("unknown","native_node_unobserved");
                }
                return classify(nativeEdge(node,face),body.serverLevel().getGameTime());
            });
        } catch(ReflectiveOperationException|RuntimeException|LinkageError failure) {
            if(failure instanceof InvocationTargetException wrap && wrap.getCause() instanceof Error error
                    && !(error instanceof LinkageError))throw error;
            return absent("unknown","native_evidence_unavailable");
        }
    }

    @FunctionalInterface
    interface LocalRead { LinkHint read()throws ReflectiveOperationException; }

    static LinkHint withFacingProof(boolean approved,BooleanSupplier observed,LocalRead local)throws ReflectiveOperationException {
        if(!approved || !observed.getAsBoolean())return absent("unknown","facing_cell_unobserved");
        return local.read();
    }

    private static EdgeSample nativeEdge(Object node,Face side) throws ReflectiveOperationException {
        var api=node.getClass();
        if(!Boolean.TRUE.equals(api.getMethod("hasGridBooted").invoke(node)))return new EdgeSample(false,false,false,"",null,null,null);
        // getConnections() copies this one node's incident links. Never get other endpoints or grid.getNodes().
        var snapshot=api.getMethod("getConnections").invoke(node);
        if(!(snapshot instanceof List<?> local))throw new IllegalStateException("wrong local edges");
        var nodeApi=Class.forName(API+"IGridNode",false,api.getClassLoader());
        var edge=select(local,side,e->EDGE_CLASS.equals(e.getClass().getName()),e->{
            var nativeApi=e.getClass();
            if(!Boolean.TRUE.equals(nativeApi.getMethod("isInWorld").invoke(e)))return null;
            var result=nativeApi.getMethod("getDirection",nodeApi).invoke(e,node);
            if(!(result instanceof Direction dir))throw new IllegalStateException("edge direction unobserved");
            return Face.valueOf(dir.name());
        });
        if(edge==null)return new EdgeSample(true,false,false,"",null,null,null);
        var edgeApi=edge.getClass();
        boolean powered=Boolean.TRUE.equals(api.getMethod("isPowered").invoke(node));
        if(!powered)return new EdgeSample(true,true,false,"",null,null,null);
        var grid=api.getMethod("getGrid").invoke(node);
        if(grid==null || !"appeng.me.Grid".equals(grid.getClass().getName()))throw new IllegalStateException("unsupported grid");
        var loader=api.getClassLoader();
        var gridApi=Class.forName(API+"IGrid",false,loader);
        var pathApi=Class.forName(API+"pathing.IPathingService",false,loader);
        var service=gridApi.getMethod("getPathingService").invoke(grid);
        if(service==null || !"appeng.me.service.PathingService".equals(service.getClass().getName()))throw new IllegalStateException("unsupported pathing service");
        var state=pathApi.getMethod("getControllerState").invoke(service);
        if(!(state instanceof Enum<?> controller)
                || !(API+"pathing.ControllerState").equals(controller.getDeclaringClass().getName()))throw new IllegalStateException("unknown pathing state");
        if(!"CONTROLLER_ONLINE".equals(controller.name()))return new EdgeSample(true,true,true,controller.name(),null,null,null);
        return new EdgeSample(true,true,true,controller.name(),
                integer(edgeApi.getMethod("getUsedChannels").invoke(edge)),integer(api.getMethod("getUsedChannels").invoke(node)),
                integer(api.getMethod("getMaxChannels").invoke(node)));
    }

    @FunctionalInterface
    interface EdgeDirection { Face read(Object edge)throws ReflectiveOperationException; }

    static Object select(List<?> edges,Face side,Predicate<Object> trusted,EdgeDirection direction)throws ReflectiveOperationException {
        if(edges.size()>MAX_LOCAL_EDGES)throw new IllegalStateException("too many local edges");
        Object selected=null;
        for(var edge:edges){
            if(edge==null || !trusted.test(edge))throw new IllegalStateException("unverified native edge");
            if(direction.read(edge)==side){
                if(selected!=null)throw new IllegalStateException("inconsistent selected face");
                selected=edge;
            }
        }
        return selected;
    }

    static LinkHint classify(EdgeSample s,long tick){
        if(tick<0 || tick>MAX_LUA_INTEGER || s==null)return absent("unknown","native_evidence_unavailable");
        if(!s.ready)return absent("unknown","network_booting");
        if(!s.connected)return observed("no_native_edge","unknown",-1,"no_native_edge_on_selected_side",tick);
        if(!s.powered)return observed("connected","unknown",-1,"network_unpowered",tick);
        if("NO_CONTROLLER".equals(s.controller))return observed("connected","unknown",-1,"ad_hoc_budget_shared",tick);
        if(!"CONTROLLER_ONLINE".equals(s.controller))return observed("connected","unknown",-1,"controller_state_unverified",tick);
        if(s.localMax!=null && s.localMax==Integer.MAX_VALUE)return observed("connected","uncapped_mode",-1,"no_local_cable_cap",tick);
        if(s.edgeUsed==null || s.localUsed==null || s.localMax==null || s.edgeUsed<0 || s.localUsed<s.edgeUsed
                || s.localMax<=0 || s.localUsed>s.localMax)return observed("connected","unknown",-1,"channel_values_unverified",tick);
        return observed("connected",s.localUsed.equals(s.localMax)?"node_at_limit":"node_headroom",s.edgeUsed,"local_cable_only",tick);
    }

    private static Integer integer(Object o){return o instanceof Integer n?n:null;}
    private static LinkHint observed(String edge,String hint,int count,String reason,long tick){
        return new LinkHint("observed",edge,hint,count,reason,"unknown",tick);
    }
    private static LinkHint absent(String status,String reason){
        return new LinkHint(status,"unknown","unknown",-1,reason,"unknown",-1);
    }
}
