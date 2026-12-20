package craftai.wave;

import java.util.List;
import craftai.wave.ae2.Ae2Diagnostics;
import craftai.wave.ae2.Ae2Diagnostics.Code;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import com.dwinovo.numen.entity.NumenPlayer;

/** QA-only safe positioning; preserves the original owner, block placement and game Lua calls. */
final class WorkshopParking {
    private WorkshopParking(){}
    static BlockPos find(ServerLevel level,ServerPlayer owner,NumenPlayer body,BlockPos origin,boolean forMekRead){
        for(var dxz:forMekRead?ParkingProof.READ:ParkingProof.PARK){
            var at=origin.offset(dxz.x(),dxz.y(),dxz.z());
            if(clear(level,owner,body,origin,at,forMekRead))return at;
        }
        throw new Ae2Diagnostics.Failure(Code.PARKING_UNAVAILABLE);
    }

    static void seat(ServerLevel level,ServerPlayer owner,NumenPlayer body,BlockPos origin,BlockPos at,boolean forMekRead){
        if(!clear(level,owner,body,origin,at,forMekRead))throw new Ae2Diagnostics.Failure(Code.PARKING_UNAVAILABLE);
        var next=Vec3.atBottomCenterOf(at);
        body.teleportTo(next.x,next.y,next.z);
        if(!at.equals(body.blockPosition()) || !clear(level,owner,body,origin,at,forMekRead)){
            throw new Ae2Diagnostics.Failure(Code.PARKING_LANDING);
        }
    }

    private static boolean clear(ServerLevel level,ServerPlayer owner,NumenPlayer body,BlockPos origin,BlockPos at,boolean forMekRead){
        if(!level.getServer().isSameThread() || owner.serverLevel()!=level || body.serverLevel()!=level
                || body.resolveOwnerPlayer()!=owner || !owner.blockPosition().equals(origin)
                || !owner.isAlive() || !body.isAlive() || body.isPassenger())return false;
        var offset=new ParkingProof.Offset(at.getX()-origin.getX(),at.getY()-origin.getY(),at.getZ()-origin.getZ());
        if(!ParkingProof.geometry(offset,forMekRead) || level.isOutsideBuildHeight(at.below())
                || level.isOutsideBuildHeight(at.above()) || !level.getWorldBorder().isWithinBounds(at)
                || !level.getWorldBorder().isWithinBounds(at.above()) || !level.getWorldBorder().isWithinBounds(at.below()))return false;

        // Check the small collider collar without calling getChunk()/loading anything new.
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)if(loaded(level,at.offset(x,0,z))==null)return false;
        var chunk=loaded(level,at);
        if(chunk==null)return false;
        var feet=chunk.getBlockState(at);
        var head=chunk.getBlockState(at.above());
        var floor=chunk.getBlockState(at.below());
        boolean sturdy=floor.is(Blocks.GRASS_BLOCK) && floor.isFaceSturdy(level,at.below(),Direction.UP);

        var dest=Vec3.atBottomCenterOf(at);
        AABB next=body.getBoundingBox().move(dest.subtract(body.position()));
        if(!ParkingProof.footprint(next.minX-at.getX(),next.minY-at.getY(),next.minZ-at.getZ(),
                next.maxX-at.getX(),next.maxY-at.getY(),next.maxZ-at.getZ()))return false;
        if(next.intersects(owner.getBoundingBox()))return false;
        if(!feet.isAir() || !head.isAir() || !sturdy)return false;
        return level.getEntities(body,next).stream().noneMatch(e->!e.isRemoved()&&e.blocksBuilding)
                && level.noCollision(body,next);
    }
    private static LevelChunk loaded(ServerLevel level,BlockPos p){
        return level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
    }
}

/** Pure fixture geometry proof. No Minecraft class is loaded to run these edge checks. */
final class ParkingProof {
    record Offset(int x,int y,int z){}
    static final List<Offset> PARK=List.of(new Offset(-2,0,0),new Offset(0,0,-2),new Offset(-2,0,-2));
    static final List<Offset> READ=List.of(new Offset(0,0,1),new Offset(-1,0,1),new Offset(0,0,2),new Offset(-1,0,2));
    private ParkingProof(){}
    static boolean geometry(Offset p,boolean forRead){
        if(p.y()!=0 || (p.x()==0&&p.z()==0) || (p.x()==1&&p.z()==2))return false;
        if(!forRead)return PARK.contains(p);
        return READ.contains(p) && (p.x()-1)*(p.x()-1)+(p.z()-2)*(p.z()-2)<=5;
    }
    // An MA AABB must fit fully into its feet/head columns; no overlap into its neighbour.
    static boolean footprint(double x0,double y0,double z0,double x1,double y1,double z1){
        return Double.isFinite(x0+y0+z0+x1+y1+z1) && x0>=0 && x1<=1 && z0>=0 && z1<=1
                && Math.abs(y0)<1.0e-6 && y1<=2 && x0<x1 && z0<z1 && y0<y1;
    }
    static void expect(boolean okay){if(!okay)throw new IllegalStateException("parking_test_failed");}
    public static void main(String[] args){
        expect(PARK.stream().allMatch(p->geometry(p,false)) && READ.stream().allMatch(p->geometry(p,true)));
        for(boolean read:List.of(false,true)){
            expect(!geometry(new Offset(1,0,2),read)); // actual disputed native placement cell
            expect(!geometry(new Offset(0,0,0),read)); // actual owner column
            expect(!geometry(new Offset(0,6,1),read) && !geometry(new Offset(0,14,1),read));
        }
        expect(!geometry(new Offset(-2,0,0),true)); // long-distance staging cell is not the Mek observation slot
        expect(footprint(.2,0,.2,.8,1.8,.8));
        expect(!footprint(-.01,0,.2,.8,1.8,.8) && !footprint(.2,0,.2,.8,1.8,1.01));
        expect(!footprint(.2,-.2,.2,.8,1.8,.8) && !footprint(.2,0,.2,.8,2.01,.8));
        expect(!footprint(.2,Double.NaN,.2,.8,1.8,.8));
        System.out.println("PASS deterministic parking geometry: original Mek placement, owner, both elevated scenes, far view and overlapping footprint rejected");
    }
}
