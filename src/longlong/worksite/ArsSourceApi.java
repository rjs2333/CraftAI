package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.ServerCall;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.lang.reflect.Method;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

/** A single bounded Ars Source read; no block-capability callback, network, or initialize-on-read. */
public final class ArsSourceApi {
    private static final String MOD="ars_nouveau", VERSION="5.14.0", JAR="ars_nouveau:source_jar";
    private static final String PKG="com.hollingsworth.arsnouveau.";
    private static final String MACHINE=PKG+"api.source.AbstractSourceMachine";
    private static final String TILE=PKG+"common.block.tile.SourceJarTile";
    private static final String STORE=PKG+"common.capability.SourceStorage";
    private static final String CAP=PKG+"api.source.ISourceCap";
    private static final long MAX_LUA_TICK=9_007_199_254_740_991L;
    private ArsSourceApi(){}

    public record ArsSourceTarget(@Doc("Approved Ars station block X.") int x,@Doc("Approved Ars station block Y.") int y,
                         @Doc("Approved Ars station block Z.") int z) {}
    public record ArsSourceReading(
            @Doc("observed, unknown, unavailable, unsupported_container, invalid_target, mod_unavailable, or version_unsupported.") String status,
            @Doc("Fixed reason; never names obstructing or unapproved blocks.") String reason,
            @Doc("Exact authorized and identified block, or empty.") String block,
            @Doc("finite_source_jar if identified; otherwise unknown.") String role,
            @Doc("shared_native_source_storage when proven; no face-by-face or link claim.") String port_model,
            @Doc("Native Source amount, 0 only when observed; -1 is unknown.") int stored_source,
            @Doc("Native local capacity, -1 if unknown.") int capacity_source,
            @Doc("Structural input capability: supported, unsupported, or unknown; not free room or transfer.") String receive,
            @Doc("Structural output capability: supported, unsupported, or unknown; not current available stock or transfer.") String provide,
            @Doc("Always unknown: this query does not inspect a relay, cable, peer, or transfer range.") String connection,
            @Doc("Tick of a trusted storage reading; -1 without one.") long tick) {}

    enum Access { SEEN, DENIED, UNLOADED }
    record NativeStock(int stored,int capacity,boolean receive,boolean provide){}
    record Sample(NativeStock stock,String reason) {
        static Sample absent(String reason){return new Sample(null,reason);}
    }

    interface View {
        Access access(Policy.Cell cell);
        boolean clearToCenter(Policy.Cell cell);
        String block(Policy.Cell cell);
        Sample storage(Policy.Cell cell) throws ReflectiveOperationException;
    }

    static ArsSourceReading read(ServerCall call,ArsSourceTarget request){
        if(call==null||call.isReplay())return withheld("unavailable","scope_unavailable","");
        var body=call.her();
        if(body==null||!body.serverLevel().getServer().isSameThread())return withheld("unavailable","scope_unavailable","");
        var cfg=Observer.authorized(body, Feature.MACHINES);
        if(cfg==null)return withheld("unavailable","scope_unavailable","");
        var absolute=target(request);
        if(absolute==null)return withheld("invalid_target","invalid_position","");
        var origin=cell(body.blockPosition());
        var approved=approval(cfg.scope(),origin,absolute);
        if(approved==null)return withheld("unavailable","scope_unavailable","");
        try{
            var mod=ModList.get().getModContainerById(MOD);
            if(mod.isEmpty())return withheld("mod_unavailable","ars_not_loaded","");
            var version=IModInfo.class.getMethod("getVersion").invoke(mod.get().getModInfo());
            if(version==null||!VERSION.equals(version.toString()))return withheld("version_unsupported","ars_version","");
            return inspect(approved,new Live(body,cfg.scope(),origin),body.serverLevel().getGameTime());
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){
            if(e instanceof InvocationTargetException wrapped && wrapped.getCause() instanceof Error fatal
                    && !(fatal instanceof LinkageError))throw fatal;
            return withheld("unknown","native_evidence_unavailable","");
        }
    }

    static Policy.Cell target(ArsSourceTarget q){
        if(q==null)return null;
        var s=new LayoutPlanner.Site(q.x,q.y,q.z);
        return s.validAbsolute()?s.policyCell():null;
    }
    static Policy.Site approval(Policy.Scope scope,Policy.Cell origin,Policy.Cell target){
        if(target==null||origin.distance2(target)>(long)scope.radius()*scope.radius())return null;
        return scope.approved().stream().filter(s->s.kind()==Policy.Kind.STATION&&s.at().equals(target)
                &&s.expectedBlock().startsWith("ars_nouveau:")).findFirst().orElse(null);
    }

    static ArsSourceReading inspect(Policy.Site site,View v,long tick) throws ReflectiveOperationException{
        if(site==null||site.kind()!=Policy.Kind.STATION||!site.expectedBlock().startsWith("ars_nouveau:"))
            return withheld("unavailable","scope_unavailable","");
        var pos=site.at();
        var access=v.access(pos);
        if(access==Access.UNLOADED)return withheld("unknown","station_unloaded","");
        if(access!=Access.SEEN)return withheld("unavailable","station_unavailable","");
        if(!v.clearToCenter(pos))return withheld("unknown","station_sight_unverified","");
        var block=v.block(pos);
        if(!site.expectedBlock().equals(block))return withheld("unavailable","station_unavailable","");
        if(!JAR.equals(block))return withheld("unsupported_container","native_shape_not_supported",block);
        return classify(v.storage(pos),tick);
    }

    static ArsSourceReading classify(Sample sample,long tick){
        if(sample==null||sample.stock==null){
            return withheld("unknown",sample==null?"native_evidence_unavailable":sample.reason,JAR);
        }
        var st=sample.stock;
        if(tick<0||tick>MAX_LUA_TICK||st.capacity<=0||st.capacity==Integer.MAX_VALUE||
                st.stored<0||st.stored>st.capacity)return withheld("unknown","inconsistent_storage",JAR);
        return new ArsSourceReading("observed","local_storage_only",JAR,"finite_source_jar","shared_native_source_storage",
                st.stored,st.capacity,hint(st.receive),hint(st.provide),"unknown",tick);
    }

    private static String hint(boolean flag){return flag?"supported":"unsupported";}
    private static ArsSourceReading withheld(String status,String reason,String block){
        return new ArsSourceReading(status,reason,block,JAR.equals(block)?"finite_source_jar":"unknown","unknown",
                -1,-1,"unknown","unknown","unknown",-1);
    }
    private static Policy.Cell cell(BlockPos p){return new Policy.Cell(p.getX(),p.getY(),p.getZ());}
    private static BlockPos pos(Policy.Cell c){return new BlockPos(c.x(),c.y(),c.z());}

    static boolean clearAirRay(Vec3 eye,BlockPos target,int radius,Predicate<BlockPos> approvedAir){
        var center=Vec3.atCenterOf(target);
        var max=radius+2.0;
        if(!(eye.distanceToSqr(center)<=max*max))return false;
        int[] count={0};
        return BlockGetter.traverseBlocks(eye,center,target,(dest,pass)->{
            if(pass.equals(dest))return Boolean.TRUE; // separate target read; no block or outline here
            return ++count[0]<=24&&approvedAir.test(pass)?null:Boolean.FALSE;
        }, ignored->Boolean.FALSE);
    }

    /** A visible holder must still be FULL and already have a successful FULL result. Never wait. */
    static <T> T completedFull(boolean full,CompletableFuture<ChunkResult<T>> future){
        if(!full||future==null)return null;
        try{
            var result=future.getNow(null);
            return result==null?null:result.orElse(null);
        }catch(CompletionException|CancellationException failure){
            return null;
        }
    }

    private static final class VisibleHolder {
        private static final Method FIND=find();
        private static Method find(){
            // The pinned SRG compile stub is protected; NeoForge .268 exposes a public accessor.
            try{return ChunkMap.class.getMethod("getVisibleChunkIfPresent",long.class);}
            catch(ReflectiveOperationException|RuntimeException|LinkageError unsupported){return null;}
        }
        private static ChunkHolder get(ChunkMap map,long key){
            if(FIND==null)return null;
            try{return FIND.invoke(map,key) instanceof ChunkHolder h?h:null;}
            catch(InvocationTargetException failure){
                if(failure.getCause() instanceof Error fatal && !(fatal instanceof LinkageError))throw fatal;
                return null;
            }catch(ReflectiveOperationException|RuntimeException|LinkageError unsupported){return null;}
        }
    }

    private static final class Live implements View {
        private final NumenPlayer body;
        private final ServerLevel level;
        private final Policy.Scope scope;
        private final Policy.Cell origin;
        Live(NumenPlayer body,Policy.Scope scope,Policy.Cell origin){
            this.body=body;this.level=body.serverLevel();this.scope=scope;this.origin=origin;
        }

        private boolean permitted(BlockPos p){
            if(origin.distance2(cell(p))>(long)scope.radius()*scope.radius()
                    ||level.isOutsideBuildHeight(p)||!level.getWorldBorder().isWithinBounds(p))return false;
            var owner=body.resolveOwnerPlayer();
            return owner!=null&&owner.serverLevel()==level&&level.mayInteract(owner,p)&&level.mayInteract(body,p);
        }
        private LevelChunk loaded(BlockPos p){
            var key=ChunkPos.asLong(p.getX()>>4,p.getZ()>>4);
            // On this NeoForge version getChunkNow may return currentlyLoading. Do not use that cache.
            var holder=VisibleHolder.get(level.getChunkSource().chunkMap,key);
            if(holder==null||!holder.getFullStatus().isOrAfter(FullChunkStatus.FULL))return null;
            var full=completedFull(true,holder.getFullChunkFuture());
            return full!=null&&full.getLevel()==level&&full.getPos().toLong()==key?full:null;
        }
        private LevelChunk permittedLoaded(BlockPos p){return permitted(p)?loaded(p):null;}
        @Override public Access access(Policy.Cell c){
            var p=pos(c);
            if(!permitted(p))return Access.DENIED;
            return loaded(p)==null?Access.UNLOADED:Access.SEEN;
        }
        @Override public boolean clearToCenter(Policy.Cell c){
            var p=pos(c);
            if(permittedLoaded(p)==null)return false;
            return clearAirRay(body.getEyePosition(),p,scope.radius(),pass->{
                var chunk=permittedLoaded(pass);
                return chunk!=null&&chunk.getBlockState(pass).isAir();
            });
        }
        @Override public String block(Policy.Cell c){
            var p=pos(c);
            var chunk=permittedLoaded(p);
            if(chunk==null)return "";
            var id=BuiltInRegistries.BLOCK.getKey(chunk.getBlockState(p).getBlock());
            return id==null?"":id.toString();
        }
        @Override public Sample storage(Policy.Cell c) throws ReflectiveOperationException{
            var p=pos(c);
            var chunk=permittedLoaded(p);
            if(chunk==null)return Sample.absent("tile_unobserved");
            // Only the already materialized target tile. Level.getBlockEntity may unpack a pending one.
            var tile=chunk.getBlockEntities().get(p);
            if(tile==null||tile.isRemoved()||tile.getLevel()!=level||!p.equals(tile.getBlockPos())
                    ||!TILE.equals(tile.getClass().getName()))return Sample.absent("tile_unobserved");
            return snapshot(tile);
        }
    }

    static Sample snapshot(Object tile) throws ReflectiveOperationException{
        if(tile==null||!TILE.equals(tile.getClass().getName()))return Sample.absent("tile_unobserved");
        var loader=tile.getClass().getClassLoader();
        var machine=Class.forName(MACHINE,false,loader);
        var field=machine.getField("sourceStorage");
        // Native SOURCE_CAPABILITY delegates to getSourceStorage(), which lazily constructs and invalidates.
        // Its existing backing field is public in this lock. Never run that initializing getter or a generic provider.
        if(field.getDeclaringClass()!=machine||Modifier.isStatic(field.getModifiers())||
                !STORE.equals(field.getType().getName())||!machine.isInstance(tile))return Sample.absent("unverified_storage");
        var store=field.get(tile);
        if(store==null)return Sample.absent("storage_not_initialized");
        if(!(TILE+"$1").equals(store.getClass().getName()))return Sample.absent("unverified_storage");
        return fromCapability(store,Class.forName(CAP,false,loader),field.getType());
    }

    static Sample fromCapability(Object storage,Class<?> api,Class<?> owner) throws ReflectiveOperationException{
        if(storage==null||!api.isInstance(storage)||!owner.isInstance(storage))return Sample.absent("unverified_storage");
        for(var name:new String[]{"getSource","getSourceCapacity","canReceive","canExtract"}){
            if(storage.getClass().getMethod(name).getDeclaringClass()!=owner)return Sample.absent("unverified_storage");
        }
        if(!(api.getMethod("getSource").invoke(storage) instanceof Integer amount)||
           !(api.getMethod("getSourceCapacity").invoke(storage) instanceof Integer capacity)||
           !(api.getMethod("canReceive").invoke(storage) instanceof Boolean in)||
           !(api.getMethod("canExtract").invoke(storage) instanceof Boolean out))return Sample.absent("unverified_storage");
        return new Sample(new NativeStock(amount,capacity,in,out),"");
    }
}
