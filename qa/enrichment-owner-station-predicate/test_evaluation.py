"""Offline instrumented Java doubles run the actual derived predicate method slices, not a Python rewrite."""
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory
import derive

# Ordered side-effect probes throw if a real method asks for data after the expected first refusal.
SKELETON=r'''
import java.util.*;
class Evaluate {
    static final double RANGE=5;
    static int stop, next, expectedCalls;
    static boolean pass(int n) {
        if(next==13 && stop!=14) next=14;  // instanceof has no virtual hook in this harness
        if(n!=++next || n>expectedCalls) throw new AssertionError("predicate_order");
        return n!=stop;
    }
    static class StationProbe {
        enum Code { not_loaded, world_border, owner_interact, companion_interact, owner_range,
        owner_sight, companion_range, companion_sight, no_block_entity, removed_block_entity, other_level,
        wrong_block_entity_position, mekanism_version, wrong_native_type, native_entity_replaced,
        wrong_registry_block, duplicate_identity, owner_native_acl, companion_native_acl }
        static Code reason;
        static boolean no(Code c){if(reason!=null) throw new AssertionError("extra_refusal");reason=c;return false;}
    }
    static final ServerLevel real=new ServerLevel(), other=new ServerLevel();
    static final BlockPos point=new BlockPos(), elsewhere=new BlockPos();
    static final TileEntityEnrichmentChamber exact=new TileEntityEnrichmentChamber();
    static final ServerPlayer human=new ServerPlayer(0); static final NumenPlayer buddy=new NumenPlayer();
    static final UUID uuid1=new UUID(0,1),uuid2=new UUID(0,2);
    static class BlockPos {}
    static class Loaded { boolean present(BlockPos at){return pass(1);} }
    static class ServerPlayer {
        final int index; ServerPlayer(int i){index=i;}
        Vec3 getEyePosition(){return new Vec3(index);}
        UUID getUUID(){return index==0?uuid1:pass(17)?uuid2:uuid1;}
    }
    static class NumenPlayer extends ServerPlayer {NumenPlayer(){super(1);} }
    static class ServerLevel {
        int calls;
        WorldBorder getWorldBorder(){return new WorldBorder();}
        boolean mayInteract(ServerPlayer p,BlockPos at){return pass(3+p.index);}
        BlockEntity getBlockEntity(BlockPos at){
            if(calls++==0) return !pass(9)?null:stop==14?new BlockEntity():exact;
            return pass(15)?exact:new BlockEntity();
        }
        BlockState getBlockState(BlockPos at){return new BlockState();}
    }
    static class WorldBorder {boolean isWithinBounds(BlockPos p){return pass(2);} }
    static class Vec3 {
        final int index; Vec3(int i){index=i;}
        static Vec3 atCenterOf(BlockPos p){return new Vec3(2);}
        double distanceToSqr(Vec3 p){return pass(index==0?5:7)?1:100;}
    }
    static class Sight {
        static List<Vec3> faces(Loaded b,Vec3 eye,BlockPos at){return List.of(eye);}
        static Hit trace(Loaded b,Vec3 eye,Vec3 face,BlockPos at){return new Hit(eye.index);}
    }
    record Hit(int actor) {boolean clear(Object x){return pass(actor==0?6:8);} }
    static class BlockEntity {
        boolean isRemoved(){return !pass(10);}
        ServerLevel getLevel(){return pass(11)?real:other;}
        BlockPos getBlockPos(){return pass(12)?point:elsewhere;}
    }
    static class TileEntityEnrichmentChamber extends BlockEntity {}
    interface StationAccess {boolean allowed(ServerPlayer owner,NumenPlayer body,ServerLevel level,BlockPos point,BlockEntity tile);}
    static class ModList {
        static ModList get(){return new ModList();}
        Optional<ModList> getModContainerById(String id){return Optional.of(this);}
        ModList getModInfo(){return this;}
        String getVersion(){return pass(13)?"10.7.19":"different";}
    }
    static class BlockState { Object getBlock(){return this;} }
    static class BuiltInRegistries {static final BuiltInRegistries BLOCK=new BuiltInRegistries();
        String getKey(Object block){return pass(16)?"mekanism:enrichment_chamber":"other";}
    }
    static class IBlockSecurityUtils {
        static final IBlockSecurityUtils INSTANCE=new IBlockSecurityUtils();
        boolean canAccess(UUID actor,ServerLevel l,BlockPos p,BlockState s,BlockEntity t){
            return pass(actor==uuid1?18:19);
        }
    }
    final StationAccess station=exact();
    /*EXACT*/
    /*VISIBLE*/
    public static void main(String[] args) {
      var all=StationProbe.Code.values();
      for(int i=1;i<=20;i++){
        stop=i;next=0;real.calls=0;StationProbe.reason=null;
        expectedCalls=i==14?13:i==20?19:i;
        var got=new Evaluate().visibleStation(human,buddy,real,point,new Loaded());
        if(i!=14 && next!=expectedCalls || i==14 && next!=13 ||
            i==20 && (got!=exact || StationProbe.reason!=null) ||
            i!=20 && (got!=null || StationProbe.reason!=all[i-1]))
            throw new AssertionError("first_refusal_case_"+i);
      }
      System.out.println("PASS actual derived Java predicate slices: 19 first-refusal controls and one full pass, short-circuit counters");
    }
}
'''

def run():
    with TemporaryDirectory(prefix="station-sequence-local-unit-") as path:
        work=Path(path)
        derive.derive(work/"derived")
        src=(work/"derived/LocatorOwnerInput.java").read_text()
        visible=src[src.index("    private BlockEntity visibleStation("):src.index("    /** Bounded sight")]
        adapter=(work/"derived/MekanismOwnerInputStation.java").read_text()
        exact=adapter[adapter.index("    static LocatorOwnerInput.StationAccess exact()"):adapter.rfind("}")]
        (work/"Evaluate.java").write_text(SKELETON.replace("/*EXACT*/",exact.replace("LocatorOwnerInput.StationAccess","StationAccess"))
                                       .replace("/*VISIBLE*/",visible))
        subprocess.run(["java",str(work/"Evaluate.java")],check=True)

if __name__=="__main__": run()
