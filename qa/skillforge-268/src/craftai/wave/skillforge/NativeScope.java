package craftai.wave.skillforge;

import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.pathing.world.Sight;
import com.google.gson.Gson;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.LevelResource;

/** Trusted side only. No Lua data can choose a file, scope, entity or cell. */
final class NativeScope {
    private static final Gson JSON=new Gson();
    final ServerLevel level;
    final NumenPlayer body;
    final UUID ownerId;
    final Path policy;
    final Object resources;
    final List<Map<String,Object>> sites;

    NativeScope(ServerLevel level,NumenPlayer body,List<Map<String,Object>> sites){
        this.level=level;this.body=body;
        this.ownerId=body.getOwnerUuid();
        this.resources=level.getServer().getResourceManager();
        Path world=level.getServer().getWorldPath(LevelResource.ROOT).normalize();
        this.policy=world.resolve("serverconfig/worksite-observer.json");
        this.sites=List.copyOf(sites);
    }

    boolean actor(){
        var owner=body.resolveOwnerPlayer();
        return level.getServer() instanceof IntegratedServer s && s.isSameThread() && !s.isPublished()
                && !s.getWorldData().isAllowCommands() && s.overworld()==level
                && ownerId!=null && owner!=null && !(owner instanceof NumenPlayer) && ownerId.equals(owner.getUUID())
                && ownerId.equals(body.getOwnerUuid())&&body.serverLevel()==level&&owner.serverLevel()==level
                && body.isAlive()&&owner.isAlive()&&s.getResourceManager()==resources;
    }

    /** When revoked we do not touch the block, the tile, or any machine state. */
    ReadProtocol.Check sample(BlockPos cell,String want){
        if(!actor() || !sites.contains(site(want,cell)))return new ReadProtocol.Check(false,"actor_or_site_changed");
        String state=policyState();
        if(!state.equals("enabled"))return new ReadProtocol.Check(false,state);
        return new ReadProtocol.Check(visible(cell,want),state);
    }

    private String policyState(){
        try {
            if(Files.isSymbolicLink(policy.getParent())||!Files.isRegularFile(policy,LinkOption.NOFOLLOW_LINKS))
                return "policy_unavailable";
            if(!policy.toAbsolutePath().normalize().equals(policy.toRealPath()))return "policy_unavailable";
            try(var stream=Files.newInputStream(policy,LinkOption.NOFOLLOW_LINKS)){
                byte[] bytes=stream.readNBytes(8193);
                if(bytes.length==0||bytes.length>8192)return "policy_unavailable";
                var parsed=JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8));
                if(parsed.equals(expected(true)))return "enabled";
                if(parsed.equals(expected(false)))return "revoked";
                return "policy_changed";
            }
        } catch(IOException|RuntimeException failure){return "policy_unavailable";}
    }

    private com.google.gson.JsonElement expected(boolean enabled){
        return JSON.toJsonTree(Map.of("isolated_fixture",true,"enabled",enabled,"owner",ownerId.toString(),
                "dimension","minecraft:overworld","companions",List.of(body.getUUID().toString()),
                "sites",sites,"radius",10,"layout_preview_plots",List.of()));
    }

    private boolean visible(BlockPos at,String name){
        var owner=body.resolveOwnerPlayer();
        var view=new LoadedRay(level);
        if(!view.present(at)||!level.getWorldBorder().isWithinBounds(at)||!level.mayInteract(owner,at)||!level.mayInteract(body,at)
                ||!body.canInteractWithBlock(at,0.0)||body.blockPosition().distSqr(at)>100
                ||!name.equals(BuiltInRegistries.BLOCK.getKey(view.getBlockState(at).getBlock()).toString())
                ||view.getBlockState(at).getShape(view,at).isEmpty())return false;
        var eye=body.getEyePosition();
        for(var point:Sight.faces(view,eye,at))if(Sight.trace(view,eye,point,at).clear(null))return true;
        return false;
    }

    static Map<String,Object> site(String id,BlockPos p){
        return Map.of("kind","station","block",id,"x",p.getX(),"y",p.getY(),"z",p.getZ());
    }

    static LevelChunk loaded(ServerLevel level,BlockPos p){
        if(level.isOutsideBuildHeight(p)||!level.getWorldBorder().isWithinBounds(p))return null;
        return level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
    }
    private record LoadedRay(ServerLevel level) implements BlockGetter{
        boolean present(BlockPos p){return loaded(level,p)!=null;}
        @Override public BlockEntity getBlockEntity(BlockPos p){return null;}
        @Override public BlockState getBlockState(BlockPos p){
            var c=loaded(level,p);return c!=null?c.getBlockState(p):Blocks.BARRIER.defaultBlockState();
        }
        @Override public FluidState getFluidState(BlockPos p){
            var c=loaded(level,p);return c!=null?c.getBlockState(p).getFluidState():Fluids.EMPTY.defaultFluidState();
        }
        @Override public int getHeight(){return level.getHeight();}
        @Override public int getMinBuildHeight(){return level.getMinBuildHeight();}
    }
}
