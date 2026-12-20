package craftai.wave.layout;

import com.dwinovo.numen.agent.loop.ToolPort;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.agent.script.ScriptCall;
import com.dwinovo.numen.agent.tool.ScriptTool;
import com.dwinovo.numen.entity.NumenPlayer;
import java.nio.file.Files;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;

/** Real loaded geometry + one Lua dispatch per case; no production, power source, recipe craft or model. */
public final class LayoutCases {
    private static final String API="workshop.layout.preview";
    private static final String ARS_RECIPE="ars_nouveau:magebloom_crop";
    private static final String ORB="powah:energizing_orb";
    private static final String PEDESTAL="ars_nouveau:arcane_pedestal";
    private static final Pattern RESULT=Pattern.compile("LAYOUT_QA[|]([a-z_]+)[|]([a-z_]{0,40})[|]([a-z_]{0,40})[|](-?\\d{1,12})[|]END");
    private static final String CONTENTS= """
            local function contains(xs,needle)
              for _,v in ipairs(xs) do if v == needle then return true end end
              return false
            end
            assert(r.throughput == "unmeasured" and r.actions == nil and r.measured_output == nil)
            """;

    public enum Case {
        POWAH("layout_powah","powah","preview","blueprint_only","blueprint_only"),
        ARS("layout_ars","ars","preview","blueprint_only","blueprint_only"),
        BLOCKED("layout_blocked","powah","preview","cannot_place","blueprint_only"),
        DENIED("layout_denied","ars","unavailable","","");
        final String id,profile,status,left,right;
        Case(String id,String profile,String status,String left,String right){this.id=id;this.profile=profile;this.status=status;this.left=left;this.right=right;}
        public String id(){return id;}
        public boolean denied(){return this==DENIED;}
    }
    private record Cell(BlockState state, BlockEntity tile){}
    public record Outcome(String caseId,String status,int luaCalls,boolean inventoryUnchanged,boolean worldUnchanged,
                          String left,String right,long observationTick){}
    public record Room(BlockPos powah,BlockPos ars,BlockPos blocker,List<BlockPos> cells,
                       Map<BlockPos,BlockState> initial,Map<BlockPos,BlockEntity> exactTiles){}
    public record Receipt(Ticket ticket,String status,String left,String right,long tick){}
    public static final class Ticket {
        final Case target;
        final Room room;
        final ServerLevel level;
        final NumenPlayer body;
        final long tick;
        final Map<BlockPos,Cell> before;
        final String policy;
        final AtomicBoolean issued=new AtomicBoolean(),attached=new AtomicBoolean(),verified=new AtomicBoolean();
        Ticket(Case target,Room room,ServerLevel level,NumenPlayer body,Map<BlockPos,Cell> before,String policy){
            this.target=target;this.room=room;this.level=level;this.body=body;this.tick=level.getGameTime();
            this.before=before;this.policy=policy;
        }
    }
    private LayoutCases(){}
    private static void need(boolean yes,String stage){if(!yes)throw new IllegalStateException(stage);}

    public static Room stage(ServerLevel level,ServerPlayer owner,NumenPlayer body){
        need(level.getServer().isSameThread() && owner.serverLevel()==level && body.serverLevel()==level
                && owner==body.resolveOwnerPlayer(),"layout_stage_context");
        var origin=owner.blockPosition();
        // Both platforms are in the owner's single already-present chunk, well above natural terrain.
        var powah=new BlockPos(((origin.getX()>>4)<<4)+3,origin.getY()+6,((origin.getZ()>>4)<<4)+3);
        var ars=powah.offset(8,0,0);
        var blocker=powah.offset(1,0,0);
        var cells=new ArrayList<BlockPos>(100);
        collect(cells,powah,0,4,-2,1,0,1);
        collect(cells,ars,-2,2,-1,1,-1,2);
        need(cells.size()==100 && new HashSet<>(cells).size()==100,"layout_fixture_volume");
        var air=read(level,cells);
        need(air.values().stream().allMatch(c->c.state.isAir() && c.tile==null),"layout_fixture_not_air");
        var solid=Blocks.STONE.defaultBlockState();
        var stones=new LinkedHashMap<BlockPos,BlockState>();
        for (int x=0;x<=4;x++)stones.put(powah.offset(x,-1,1),solid); // service lane support
        for(int x:new int[]{1,2,4})stones.put(powah.offset(x,-1,0),solid); // roof, and orb support
        for (int x=-2;x<=2;x++)for(int z=-1;z<=2;z++)if(x!=0||z!=0)stones.put(ars.offset(x,-1,z),solid);
        var devices=Map.of(powah.offset(4,0,0),block(ORB).defaultBlockState(),
                ars.offset(-1,0,1),block(PEDESTAL).defaultBlockState(),
                ars.offset(1,0,1),block(PEDESTAL).defaultBlockState());
        stones.forEach((p,s)->put(level,p,s));
        devices.forEach((p,s)->put(level,p,s));
        var baseline=read(level,cells);
        var expected=new LinkedHashMap<BlockPos,BlockState>();
        var entities=new LinkedHashMap<BlockPos,BlockEntity>();
        for(var p:cells){
            var expectedState=stones.getOrDefault(p,devices.getOrDefault(p,Blocks.AIR.defaultBlockState()));
            var at=baseline.get(p);
            need(at.state==expectedState,"layout_fixture_state");
            expected.put(p,expectedState);
            if(devices.containsKey(p)) {
                need(at.tile!=null && !at.tile.isRemoved(),"layout_fixture_native_tile");
                need(idleNative(at.tile),"layout_fixture_nonempty_machine");
                entities.put(p,at.tile);
            } else need(at.tile==null,"layout_fixture_extra_tile");
        }
        return new Room(powah,ars,blocker,List.copyOf(cells),Map.copyOf(expected),Map.copyOf(entities));
    }

    private static void collect(List<BlockPos> result,BlockPos start,int minX,int maxX,int minY,int maxY,int minZ,int maxZ){
        for(int y=minY;y<=maxY;y++)for(int z=minZ;z<=maxZ;z++)for(int x=minX;x<=maxX;x++)result.add(start.offset(x,y,z));
    }

    private static Block block(String id){
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)).orElseThrow();
    }

    private static LevelChunk chunk(ServerLevel level,BlockPos p){
        need(!level.isOutsideBuildHeight(p) && level.getWorldBorder().isWithinBounds(p),"layout_fixture_build_bounds");
        var chunk=level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
        need(chunk!=null,"layout_fixture_chunk_not_present");
        return chunk;
    }

    private static void put(ServerLevel level,BlockPos p,BlockState state) {
        var old=chunk(level,p).getBlockState(p);
        need(old.isAir() && level.setBlockAndUpdate(p,state),"layout_fixture_stage_failed");
    }

    private static Map<BlockPos,Cell> read(ServerLevel level,List<BlockPos> cells){
        var map=new LinkedHashMap<BlockPos,Cell>();
        for(var p:cells){
            var chunk=chunk(level,p);
            map.put(p,new Cell(chunk.getBlockState(p),chunk.getBlockEntities().get(p)));
        }
        return Map.copyOf(map);
    }

    private static boolean expected(Room room,Map<BlockPos,Cell> actual,boolean blocked){
        return actual.size()==100 && room.cells.stream().allMatch(p->{
            var got=actual.get(p);
            var state=blocked && p.equals(room.blocker)?Blocks.OBSIDIAN.defaultBlockState():room.initial.get(p);
            return got!=null && got.state==state && got.tile==room.exactTiles.get(p)
                    && (got.tile==null || (!got.tile.isRemoved() && idleNative(got.tile)));
        });
    }

    private static boolean idleNative(BlockEntity tile) {
        // These are the three explicitly staged and approved fixture objects, never arbitrary blocks/containers.
        // No transfer or native save serialization is used here.
        try {
            var cls=tile.getClass();
            if ("com.hollingsworth.arsnouveau.common.block.tile.ArcanePedestalTile".equals(cls.getName())) {
                return cls.getMethod("getStack").invoke(tile) instanceof ItemStack stack && stack.isEmpty();
            }
            if (!"owmii.powah.block.energizing.EnergizingOrbTile".equals(cls.getName()))return false;
            var inv=cls.getMethod("getInventory").invoke(tile);
            if(inv==null || !Integer.valueOf(7).equals(inv.getClass().getMethod("getSlots").invoke(inv)))return false;
            var get=inv.getClass().getMethod("getStackInSlot",int.class);
            for(int i=0;i<7;i++)if(!(get.invoke(inv,i) instanceof ItemStack stack) || !stack.isEmpty())return false;
            var buffer=cls.getMethod("getBuffer").invoke(tile);
            return buffer!=null && Long.valueOf(0L).equals(buffer.getClass().getMethod("getStored").invoke(buffer));
        } catch(ReflectiveOperationException|RuntimeException|LinkageError failure){return false;}
    }

    public static List<Map<String,Object>> plots(Room room){
        return List.of(plot("powah",room.powah,false),plot("ars",room.ars,true));
    }
    private static Map<String,Object> plot(String profile,BlockPos p,boolean shared){
        return Map.of("profile",profile,"x",p.getX(),"y",p.getY(),"z",p.getZ(),"shared_walkway",shared);
    }
    public static List<Map<String,Object>> sites(Room room){
        return List.of(station(ORB,room.powah.offset(4,0,0)),
                station(PEDESTAL,room.ars.offset(-1,0,1)),station(PEDESTAL,room.ars.offset(1,0,1)));
    }
    private static Map<String,Object> station(String type,BlockPos p){
        return Map.of("kind","station","block",type,"x",p.getX(),"y",p.getY(),"z",p.getZ());
    }

    public static Ticket prepare(Room room,Case c,ServerLevel level,NumenPlayer body) {
        need(room!=null && level.getServer().isSameThread() && body.serverLevel()==level,"layout_prepare_context");
        // This independent negative is staged BETWEEN tasks, never inside the preview.
        if(c==Case.BLOCKED)put(level,room.blocker,Blocks.OBSIDIAN.defaultBlockState());
        var anchor=c.profile.equals("powah")?room.powah:room.ars;
        var entry=anchor.offset(0,0,c.profile.equals("powah")?1:2);
        body.teleportTo(entry.getX()+.5,entry.getY(),entry.getZ()+.5);
        need(body.blockPosition().equals(entry),"layout_anchor_reach");
        var before=read(level,room.cells);
        need(expected(room,before,c==Case.BLOCKED || c.denied()),"layout_before_state");
        return new Ticket(c,room,level,body,before,policy(level));
    }

    private static String policy(ServerLevel level){
        try {
            var p=level.getServer().getWorldPath(LevelResource.ROOT).resolve("serverconfig/worksite-observer.json");
            need(Files.isRegularFile(p) && !Files.isSymbolicLink(p) && Files.size(p)<=8192,"layout_policy_missing");
            return Files.readString(p);
        } catch(IOException e){throw new IllegalStateException("layout_policy_read");}
    }

    static String lua(Ticket t){
        var c=t.target;
        var at=c.profile.equals("powah")?t.room.powah:t.room.ars;
        return lua(c,at);
    }

    static String lua(Case c,BlockPos at){
        String script="local r = "+API+"('"+c.profile+"',"+at.getX()+","+at.getY()+","+at.getZ()+")\n"+CONTENTS;
        if(c.denied())return script+"""
            assert(r.status == 'unavailable' and #r.options == 0 and r.tick == -1 and r.profile == '' and r.recipe == '')
            return "LAYOUT_QA|" .. r.status .. "|||" .. r.tick .. "|END"
            """;
        script+=("""
            assert(r.status == "preview" and r.profile == "%s" and r.tick >= 0 and #r.options == 2)
            local a,b = r.options[1],r.options[2]
            assert(a.status == "%s" and b.status == "%s")
            assert(contains(b.reasons, "some_planned_blocks_not_built"))
            """).formatted(c.profile,c.left,c.right);
        if(c==Case.ARS)script+=("""
            assert(r.recipe == "%s" and a.name == "shared_hall" and b.name == "closed_room")
            assert(a.area == 9 and b.area == 15 and a.walking_area == 20 and b.walking_area == 15)
            assert(a.cable_blocks == 0 and b.cable_blocks == 0 and a.service_walk_sum == 11 and b.service_walk_sum == 9)
            assert(string.find(a.diagram, "PAP",1,true) and string.find(b.diagram,"P.A.P",1,true))
            """).formatted(ARS_RECIPE);
        else {
            script+="""
            assert(r.recipe == '' and a.name == 'surface' and b.name == 'trench')
            assert(a.area == 10 and b.area == 10 and a.walking_area == 10 and b.walking_area == 10)
            assert(a.cable_blocks == 2 and b.cable_blocks == 6 and b.exposed_cables == 0 and b.service_walk_sum == 7)
            assert(string.find(b.diagram, '====.',1,true) and string.find(b.diagram,'#',1,true))
            """;
            script+=c==Case.BLOCKED?"""
                assert(a.diagram == '' and a.exposed_cables == -1 and a.service_walk_sum == -1)
                assert(contains(a.reasons,'cable_slot_occupied_or_wrong_tier'))
                """:"""
                assert(a.exposed_cables == 2 and a.service_walk_sum == 7 and string.find(a.diagram,'E==RO',1,true))
                """;
        }
        return script+"""
            return "LAYOUT_QA|" .. r.status .. "|" .. a.status .. "|" .. b.status .. "|" .. r.tick .. "|END"
            """;
    }

    private static LlmToolCall envelope(Ticket t){
        return new LlmToolCall(t.target.id,new ScriptTool().name(),ScriptTool.args(lua(t)).toString());
    }
    public static LlmToolCall call(Ticket t){
        need(t.issued.compareAndSet(false,true),"layout_duplicate_issue");return envelope(t);
    }
    public static ToolPort.Sink sink(Ticket t,Consumer<Receipt> receiver){
        need(t.attached.compareAndSet(false,true),"layout_duplicate_attachment");
        var expected=envelope(t);
        return new ToolPort.Sink(){
            int starts,calls,ends,finishes,settles;Receipt parsed;
            void exact(LlmToolCall got){need(expected.equals(got),"layout_changed_envelope");}
            @Override public void started(LlmToolCall got){exact(got);need(t.issued.get()&&++starts==1,"layout_duplicate_start");}
            @Override public void called(LlmToolCall got,ScriptCall.Called d){exact(got);need(++calls==1&&API.equals(d.function()),"layout_wrong_call");}
            @Override public void ended(LlmToolCall got,ScriptCall.Ending end,List<ScriptCall.Called> trace){
                exact(got);need(++ends==1&&end!=null&&trace.size()==1&&API.equals(trace.getFirst().function()),"layout_wrong_trace");
            }
            @Override public void finished(LlmToolCall got,String output){
                exact(got);need(++finishes==1&&output!=null&&output.length()<=4096,"layout_output");
                var m=RESULT.matcher(output);need(m.find(),"layout_missing_receipt");
                parsed=new Receipt(t,m.group(1),m.group(2),m.group(3),Long.parseLong(m.group(4)));
                need(!m.find(),"layout_duplicate_receipt");
            }
            @Override public void settled(){
                need(++settles==1&&starts==1&&calls==1&&ends==1&&finishes==1&&parsed!=null,"layout_incomplete");
                receiver.accept(parsed);
            }
        };
    }
    public static Outcome verify(Ticket t,ServerLevel level,NumenPlayer body,Receipt got){
        need(level.getServer().isSameThread() && t.level==level && t.body==body && got!=null && got.ticket==t
                && t.verified.compareAndSet(false,true),"layout_stale_response");
        var c=t.target;long tick=level.getGameTime();
        need(got.status.equals(c.status)&&got.left.equals(c.left)&&got.right.equals(c.right),"layout_wrong_outcome");
        need(c.denied()?got.tick==-1:got.tick>=t.tick&&got.tick<=tick&&got.tick<t.tick+600,"layout_observation_stamp");
        var after=read(level,t.room.cells);
        need(after.equals(t.before)&&expected(t.room,after,c==Case.BLOCKED||c.denied()),"layout_changed_scene");
        need(policy(level).equals(t.policy),"layout_changed_policy");
        return new Outcome(c.id,c.status,1,true,true,c.left,c.right,got.tick);
    }

    public static Map<String,Object> save(Room room,ServerLevel level) {
        need(expected(room,read(level,room.cells),false),"layout_changed_at_save");
        return Map.of("anchor",List.of(room.powah.getX(),room.powah.getY(),room.powah.getZ()),"scene_count",room.cells.size());
    }
}
