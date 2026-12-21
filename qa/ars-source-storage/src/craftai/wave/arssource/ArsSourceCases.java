package craftai.wave.arssource;

import com.dwinovo.numen.agent.loop.ToolPort;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.agent.script.ScriptCall;
import com.dwinovo.numen.agent.tool.ScriptTool;
import com.dwinovo.numen.client.agent.ClientNumenLookup;
import com.dwinovo.numen.entity.NumenPlayer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Isolated native fixture only. Stage three stock items; use ordinary creative click to prefill one, never via Lua. */
public final class ArsSourceCases {
    private static final String API="workshop.ars.source_storage";
    private static final String JAR="ars_nouveau:source_jar", CREATIVE="ars_nouveau:creative_source_jar";
    private static final String PKG="com.hollingsworth.arsnouveau.";
    private static final String TILE=PKG+"common.block.tile.SourceJarTile";
    private static final String CS_TILE=PKG+"common.block.tile.CreativeSourceJarTile";
    private static final String MACHINE=PKG+"api.source.AbstractSourceMachine";
    private static final String PREFIX="local case, x, y, z = \"empty\", 12, 65, -8";
    private static final Pattern FRAME=Pattern.compile("ARS_SOURCE_QA[|]([a-z_]+)[|]([a-z_]+)[|](-?\\d{1,7})[|](-?\\d{1,7})[|](-?\\d{1,16})[|]END");
    private ArsSourceCases(){}

    public enum Case {
        EMPTY("ars_source_empty","empty","observed",0,10000),
        PARTIAL("ars_source_partial","partial","observed",3000,10000),
        OBSCURED("ars_source_obscured","obscured","unknown",-1,-1),
        CREATIVE("ars_source_creative","unsupported","unsupported_container",-1,-1),
        REVOKED("ars_source_revoked","revoked","unavailable",-1,-1);
        final String id, tag, status;
        final int amount,capacity;
        Case(String id,String tag,String status,int amount,int capacity){
            this.id=id;this.tag=tag;this.status=status;this.amount=amount;this.capacity=capacity;
        }
        public String id(){return id;}
        public boolean denied(){return this==REVOKED;}
    }
    private record Cell(BlockState state,BlockEntity live){}
    private record Native(Object storage,int amount,int capacity){}
    private record Truth(Map<BlockPos,Cell> blocks, Native empty,Native partial){}
    public record Outcome(String caseId,String status,int luaCalls,int storedSource,int capacitySource,long observationTick,
                          boolean worldUnchanged,boolean inventoryUnchanged){}
    public static final class Room{
        private final BlockPos origin,empty,partial,creative;
        private final BlockEntity emptyTile,partialTile,creativeTile;
        private final List<BlockPos> scene;
        private final Map<BlockPos,Cell> initial;
        private final long placed;
        private int clicks;
        private long settling=-1,filled=-1;
        private Truth baseline;
        Room(BlockPos origin,List<BlockPos> scene,Map<BlockPos,Cell> initial,long placed){
            this.origin=origin;this.scene=scene;this.initial=initial;this.placed=placed;
            empty=origin.offset(-3,0,0);partial=origin;creative=origin.offset(3,0,0);
            emptyTile=initial.get(empty).live;partialTile=initial.get(partial).live;creativeTile=initial.get(creative).live;
        }
        private BlockPos target(Case c){return c==Case.EMPTY?empty:c==Case.CREATIVE?creative:partial;}
        private BlockPos seat(Case c){return target(c).offset(0,0,c==Case.OBSCURED?4:2);}
    }
    public static final class Ticket{
        private final Case chosen;
        private final Room room;
        private final ServerLevel level;
        private final NumenPlayer body;
        private final ServerPlayer owner;
        private final long tick;
        private final byte[] policy;
        private final Truth before;
        private final List<ItemStack> ownerInv,bodyInv;
        private final LlmToolCall command;
        private final AtomicBoolean issued=new AtomicBoolean(),attached=new AtomicBoolean(),verified=new AtomicBoolean();
        Ticket(Case chosen,Room room,ServerLevel level,NumenPlayer body,ServerPlayer owner,Truth before,byte[] policy){
            this.chosen=chosen;this.room=room;this.level=level;this.body=body;this.owner=owner;this.before=before;this.policy=policy;
            tick=level.getGameTime();ownerInv=inventory(owner);bodyInv=inventory(body);
            command=new LlmToolCall(chosen.id,new ScriptTool().name(),ScriptTool.args(lua(chosen,room.target(chosen))).toString());
        }
    }
    public static final class Receipt{
        final Ticket t;final String tag,status;final int amount,capacity;final long tick;
        Receipt(Ticket t,String tag,String status,int amount,int capacity,long tick){
            this.t=t;this.tag=tag;this.status=status;this.amount=amount;this.capacity=capacity;this.tick=tick;
        }
    }
    private static void need(boolean ok,String reason){if(!ok)throw new IllegalStateException(reason);}
    private static void context(ServerLevel level,ServerPlayer owner,NumenPlayer body){
        var nonce=System.getProperty("craftai.live.run","");
        need(Boolean.getBoolean("craftai.live.ars_source_fixture") && nonce.matches("[a-f0-9]{16}")
                &&level.getServer() instanceof IntegratedServer s && s.isSameThread() && !s.isPublished()
                &&!s.getWorldData().isAllowCommands()&&s.getWorldData().getLevelName().equals("craftai-wave-shared-"+nonce)
                &&owner.isCreative()&&owner.isAlive()&&body.isAlive()&&!(owner instanceof NumenPlayer)
                &&owner.serverLevel()==level&&body.serverLevel()==level&&body.resolveOwnerPlayer()==owner,
                "ars_fixture_context");
    }
    private static LevelChunk readyChunk(ServerLevel level,BlockPos p){
        need(!level.isOutsideBuildHeight(p)&&level.getWorldBorder().isWithinBounds(p),"ars_fixture_bounds");
        long key=ChunkPos.asLong(p.getX()>>4,p.getZ()>>4);
        try{
            var candidate=ChunkMap.class.getMethod("getVisibleChunkIfPresent",long.class).invoke(level.getChunkSource().chunkMap,key);
            var holder=candidate instanceof ChunkHolder h?h:null;
            var value=holder==null||!holder.getFullStatus().isOrAfter(FullChunkStatus.FULL)?null:holder.getFullChunkFuture().getNow(null);
            var chunk=value==null?null:value.orElse(null);
            need(chunk!=null&&chunk.getPos().toLong()==key&&chunk.getLevel()==level,"ars_fixture_full_chunk");
            return chunk;
        }catch(ReflectiveOperationException e){throw new IllegalStateException("ars_fixture_full_chunk");}
    }
    static List<BlockPos> cells(BlockPos anchor){
        var all=new ArrayList<BlockPos>(189);
        for(int y=-1;y<=1;y++)for(int z=-1;z<=5;z++)for(int x=-4;x<=4;x++)all.add(anchor.offset(x,y,z));
        return List.copyOf(all);
    }
    private static Map<BlockPos,Cell> readScene(ServerLevel level,List<BlockPos> positions){
        var chunk=readyChunk(level,positions.getFirst());
        var cells=new LinkedHashMap<BlockPos,Cell>();
        for(var p:positions){
            need(ChunkPos.asLong(p.getX()>>4,p.getZ()>>4)==chunk.getPos().toLong(),"ars_fixture_scene_chunk");
            cells.put(p,new Cell(chunk.getBlockState(p),chunk.getBlockEntities().get(p)));
        }
        return Map.copyOf(cells);
    }
    private static boolean state(Map<BlockPos,Cell> values,BlockPos p,String id,String type) {
        var c=values.get(p);
        return c!=null && id.equals(BuiltInRegistries.BLOCK.getKey(c.state.getBlock()).toString())
                && (type.isEmpty()?c.live==null:c.live!=null&&!c.live.isRemoved()&&type.equals(c.live.getClass().getName()));
    }
    private static List<ItemStack> inventory(Player p){
        var rows=new ArrayList<ItemStack>();
        for(int i=0;i<p.getInventory().getContainerSize();i++)rows.add(p.getInventory().getItem(i).copy());
        return List.copyOf(rows);
    }
    private static boolean same(Player p,List<ItemStack> before){
        if(p.getInventory().getContainerSize()!=before.size())return false;
        for(int i=0;i<before.size();i++)if(!ItemStack.matches(before.get(i),p.getInventory().getItem(i)))return false;
        return true;
    }
    private static void stand(ServerPlayer actor,BlockPos p){
        actor.teleportTo(p.getX()+.5,p.getY(),p.getZ()+.5);
        need(actor.blockPosition().equals(p)&&actor.serverLevel().noCollision(actor,actor.getBoundingBox()),"ars_fixture_stance");
    }
    private static void placeJar(ServerLevel level,ServerPlayer owner,BlockPos at,String id){
        var block=BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)).orElseThrow();
        var stack=new ItemStack(block.asItem());
        need(stack.getItem() instanceof BlockItem bi && bi.getBlock()==block,"ars_stock_block_item");
        stand(owner,at.south(2));
        var floor=at.below();
        var ray=level.clip(new ClipContext(owner.getEyePosition(),Vec3.atCenterOf(floor).add(0,.4,-.2),ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,owner));
        need(ray.getType()==HitResult.Type.BLOCK&&ray.getBlockPos().equals(floor)&&ray.getDirection()==Direction.UP
                &&owner.canInteractWithBlock(floor,0.0)&&level.mayInteract(owner,at),"ars_stock_placement_hit");
        var ctx=new BlockPlaceContext(owner,InteractionHand.MAIN_HAND,stack,ray);
        need(ctx.getClickedPos().equals(at) && ((BlockItem)stack.getItem()).place(ctx).consumesAction(),"ars_stock_placement");
        var chunk=readyChunk(level,at);
        need(chunk.getBlockState(at).getBlock()==block&&chunk.getBlockEntities().get(at)!=null,"ars_stock_original_present");
    }
    public static Room stage(ServerLevel level,ServerPlayer owner,NumenPlayer body,BlockPos originalGround){
        context(level,owner,body);
        var base=new BlockPos((originalGround.getX()&~15)+7,originalGround.getY()+22,(originalGround.getZ()&~15)+7);
        var positions=cells(base);
        need(readScene(level,positions).values().stream().allMatch(c->c.state.isAir()&&c.live==null),"ars_fixture_occupied");
        // Test-platform floor and fixed LOS wall only; devices enter through the original ItemBlock path.
        for(var p:positions)if(p.getY()==base.getY()-1||p.equals(base.south(3))||p.equals(base.south(3).above()))
            need(level.setBlockAndUpdate(p,Blocks.STONE.defaultBlockState()),"ars_fixture_support");
        var prior=owner.position();var inv=inventory(owner);var bodyInv=inventory(body);
        try{
            placeJar(level,owner,base.offset(-3,0,0),JAR);
            placeJar(level,owner,base,JAR);
            placeJar(level,owner,base.offset(3,0,0),CREATIVE);
        }finally{owner.teleportTo(prior.x,prior.y,prior.z);}
        need(same(owner,inv)&&same(body,bodyInv),"ars_stage_inventory");
        var initial=readScene(level,positions);
        need(state(initial,base.offset(-3,0,0),JAR,TILE)&&state(initial,base,JAR,TILE)
                &&state(initial,base.offset(3,0,0),CREATIVE,CS_TILE),"ars_fixture_stock_tiles");
        return new Room(base,positions,initial,level.getGameTime());
    }
    private static Native stock(BlockEntity tile){
        try{
            need(tile!=null&&!tile.isRemoved()&&TILE.equals(tile.getClass().getName()),"ars_native_identity");
            var machine=Class.forName(MACHINE,false,tile.getClass().getClassLoader());
            var storage=machine.getField("sourceStorage").get(tile); // never invokes the initializing accessor
            if(storage==null)return null;
            var cls=storage.getClass();
            need(cls.getName().equals(TILE+"$1"),"ars_native_storage_type");
            var stockType=machine.getField("sourceStorage").getType();
            var a=(int)stockType.getMethod("getSource").invoke(storage);
            var c=(int)stockType.getMethod("getSourceCapacity").invoke(storage);
            return new Native(storage,a,c);
        }catch(ReflectiveOperationException e){throw new IllegalStateException("ars_native_storage_getter");}
    }
    private static Truth truth(Room r,ServerLevel level){
        var actual=readScene(level,r.scene);
        need(actual.get(r.empty).live==r.emptyTile&&actual.get(r.partial).live==r.partialTile
                &&actual.get(r.creative).live==r.creativeTile,"ars_native_tiles_replaced");
        return new Truth(actual,stock(r.emptyTile),stock(r.partialTile));
    }
    private static void nativeOneClick(Room r,ServerLevel level,ServerPlayer owner){
        need(owner.isCreative()&&owner.getMainHandItem().isEmpty()&&owner.getOffhandItem().isEmpty()
                &&!owner.isCrouching()&&!owner.isUsingItem(),"ars_standard_creative_empty_hand");
        var old=stock(r.partialTile);
        var at=r.partial;
        var hit=level.clip(new ClipContext(owner.getEyePosition(),Vec3.atCenterOf(at),ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,owner));
        need(hit.getType()==HitResult.Type.BLOCK&&hit.getBlockPos().equals(at)
                &&owner.canInteractWithBlock(at,0.0)&&level.mayInteract(owner,at),"ars_normal_jar_hit");
        // The stock Creative useWithoutItem adds 1000 and may return PASS. Inspect its actual resulting scalar.
        owner.gameMode.useItemOn(owner,level,ItemStack.EMPTY,InteractionHand.MAIN_HAND,hit);
        var then=stock(r.partialTile);
        need(old!=null&&then!=null&&old.storage==then.storage&&old.capacity==10000&&then.capacity==10000
                &&then.amount==old.amount+1000,"ars_standard_native_click_delta");
    }
    public static boolean settle(Room r,ServerLevel level,ServerPlayer owner,NumenPlayer body){
        context(level,owner,body);
        if(r.baseline!=null)return true;
        long now=level.getGameTime();
        if(r.settling<0)r.settling=now;
        need(now-r.settling<240,"ars_native_initialization_timeout");
        var t=truth(r,level);
        if(t.empty==null||t.partial==null||now-r.placed<2)return false;
        need(t.empty.amount==0&&t.empty.capacity==10000&&t.partial.capacity==10000,"ars_original_empty_control");
        if(r.filled<0){
            need(t.partial.amount==0&&r.clicks==0,"ars_unexpected_prefill");
            var ownerPos=owner.position();var ownerInv=inventory(owner);var bodyInv=inventory(body);
            var nativeInv=owner.getInventory();int priorSlot=nativeInv.selected;
            // Ars may put the stock WORN_NOTEBOOK in the initially selected cell.
            // Use the game's selection index only, never pickSlot/swap/move a stack or spoof a packet.
            ArsFixtureHotbar.withEmpty(Inventory.getSelectionSize(),()->nativeInv.selected,
                    slot->nativeInv.selected=slot,slot->nativeInv.getItem(slot).isEmpty(),
                    owner.isCreative(),owner.getOffhandItem().isEmpty(),owner.isCrouching(),owner.isUsingItem(),()->{
                try{
                    stand(owner,r.seat(Case.PARTIAL));
                    for(int i=0;i<3;i++){nativeOneClick(r,level,owner);r.clicks++;}
                }finally{owner.teleportTo(ownerPos.x,ownerPos.y,ownerPos.z);}
            });
            need(nativeInv.selected==priorSlot&&same(owner,ownerInv)&&same(body,bodyInv),"ars_prefill_inventory");
            r.filled=now;return false;
        }
        if(now<=r.filled)return false;
        need(r.clicks==3&&t.partial.amount==3000,"ars_native_prefill_control");
        // No block type/BE outside the original three changes as a result of creative fixture interaction.
        for(var p:r.scene){
            var current=t.blocks.get(p);var before=r.initial.get(p);
            boolean device=p.equals(r.empty)||p.equals(r.partial)||p.equals(r.creative);
            need(current.live==before.live&&(device||current.state==before.state),"ars_prefill_scene_changed");
            if(device)need(current.state.getBlock()==before.state.getBlock(),"ars_prefill_type_changed");
        }
        r.baseline=t;return true;
    }
    private static Map<String,Object> station(BlockPos p,String id){
        return Map.of("kind","station","block",id,"x",p.getX(),"y",p.getY(),"z",p.getZ());
    }
    public static List<Map<String,Object>> sites(Room r){
        return List.of(station(r.empty,JAR),station(r.partial,JAR),station(r.creative,CREATIVE));
    }
    private static byte[] policy(ServerLevel level){
        var path=level.getServer().getWorldPath(LevelResource.ROOT).resolve("serverconfig/worksite-observer.json");
        try(var in=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)){
            var bytes=in.readNBytes(8193);
            need(bytes.length>1&&bytes.length<=8192,"ars_policy_bounds");
            return bytes;
        }catch(IOException e){throw new IllegalStateException("ars_policy_missing");}
    }
    public static Ticket prepare(Room r,Case c,ServerLevel level,NumenPlayer body){
        var owner=body.resolveOwnerPlayer();need(owner!=null,"ars_fixture_owner");
        context(level,owner,body);
        need(r.baseline!=null&&r.baseline.equals(truth(r,level)),"ars_scene_before_query");
        stand(body,r.seat(c));
        return new Ticket(c,r,level,body,owner,r.baseline,policy(level));
    }
    static String lua(Case c,BlockPos at){
        try(var source=ArsSourceCases.class.getResourceAsStream("/craftai/wave/ars_source_one_world.lua")){
            need(source!=null,"ars_fixture_script_missing");
            var bytes=source.readNBytes(8193);
            need(bytes.length<8193,"ars_fixture_script_size");
            var s=new String(bytes,StandardCharsets.UTF_8);
            int atHeader=s.indexOf(PREFIX);
            need(atHeader>=0&&s.indexOf(PREFIX,atHeader+1)==-1,"ars_fixture_script_header");
            return s.replace(PREFIX,"local case, x, y, z = \""+c.tag+"\", "+at.getX()+", "+at.getY()+", "+at.getZ());
        }catch(IOException e){throw new IllegalStateException("ars_fixture_script_read");}
    }
    public static LlmToolCall call(Ticket t){
        need(t.issued.compareAndSet(false,true)&&ClientNumenLookup.resolve(t.body.getUUID())!=null,"ars_duplicate_or_wrong_call");
        return t.command;
    }
    public static ToolPort.Sink sink(Ticket t,Consumer<Receipt> send){
        need(t.attached.compareAndSet(false,true),"ars_duplicate_sink");
        return new ToolPort.Sink(){
            int start,calls,ends,finished,settled;Receipt received;
            private void exact(LlmToolCall c){need(t.command.equals(c),"ars_wrong_envelope");}
            @Override public void started(LlmToolCall c){exact(c);need(t.issued.get()&&++start==1,"ars_duplicate_start");}
            @Override public void called(LlmToolCall c,ScriptCall.Called d){exact(c);need(++calls==1&&API.equals(d.function()),"ars_wrong_lua");}
            @Override public void ended(LlmToolCall c,ScriptCall.Ending d,List<ScriptCall.Called> trace){
                exact(c);need(++ends==1&&d!=null&&d.status()==ScriptCall.Status.OK
                        &&trace.size()==1&&API.equals(trace.getFirst().function()),"ars_wrong_trace");
            }
            @Override public void finished(LlmToolCall c,String text){
                exact(c);need(++finished==1&&text!=null&&text.length()<2048,"ars_output_length");
                var m=FRAME.matcher(text);need(m.find(),"ars_no_receipt");
                received=new Receipt(t,m.group(1),m.group(2),Integer.parseInt(m.group(3)),Integer.parseInt(m.group(4)),Long.parseLong(m.group(5)));
                need(!m.find(),"ars_duplicate_receipt");
            }
            @Override public void settled(){
                need(++settled==1&&start==1&&calls==1&&ends==1&&finished==1&&received!=null,"ars_incomplete");
                send.accept(received);
            }
        };
    }
    public static Outcome verify(Ticket t,ServerLevel level,NumenPlayer body,Receipt receipt){
        need(level==t.level&&body==t.body&&receipt!=null&&receipt.t==t&&t.verified.compareAndSet(false,true),"ars_stale_receipt");
        context(level,t.owner,body);
        var c=t.chosen;var now=level.getGameTime();
        need(receipt.tag.equals(c.tag)&&receipt.status.equals(c.status)&&receipt.amount==c.amount&&receipt.capacity==c.capacity,
                "ars_native_lua_mismatch");
        need(c.amount<0?receipt.tick==-1:receipt.tick>=t.tick&&receipt.tick<=now&&now-t.tick<600,"ars_receipt_tick");
        need(t.before.equals(truth(t.room,level))&&Arrays.equals(t.policy,policy(level))
                &&same(t.owner,t.ownerInv)&&same(body,t.bodyInv),"ars_query_mutated_scene_or_scope");
        return new Outcome(c.id,c.status,1,c.amount,c.capacity,receipt.tick,true,true);
    }
    public static Map<String,Object> save(Room r,ServerLevel level){
        need(r.clicks==3&&r.baseline!=null&&r.baseline.equals(truth(r,level)),"ars_scene_before_save");
        return Map.of("anchor",List.of(r.origin.getX(),r.origin.getY(),r.origin.getZ()),"scene_count",r.scene.size(),
                "native_empty",r.baseline.empty.amount,"native_partial",r.baseline.partial.amount,"native_clicks",r.clicks);
    }
}
