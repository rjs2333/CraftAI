package craftai.wave.ae2;

import appeng.api.networking.IGridNode;
import appeng.api.networking.pathing.ControllerState;
import appeng.api.parts.IPartItem;
import appeng.api.util.AEColor;
import appeng.blockentity.networking.CableBusBlockEntity;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.parts.networking.SmartCablePart;
import com.dwinovo.numen.agent.loop.ToolPort;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.agent.script.ScriptCall;
import com.dwinovo.numen.agent.tool.ScriptTool;
import com.dwinovo.numen.entity.NumenPlayer;
import java.io.IOException;
import java.nio.file.Files;
import craftai.wave.ae2.Ae2Diagnostics.Code;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;

/** Disposable native fixture only. No storage transfer, crafting, controller scan, config write tool or model. */
public final class Ae2EdgeCases {
    private static final String FN="workshop.layout.ae2_link";
    private static final String BUS="ae2:cable_bus",BLUE="ae2:blue_smart_cable",RED="ae2:red_smart_cable";
    private static final String CONTROLLER="ae2:controller",POWER="ae2:creative_energy_cell",DRIVE="ae2:drive";
    private static final Pattern RECEIPT=Pattern.compile("AE2_QA[|]([a-z_]+)[|]([a-z_]+)[|]([a-z_]+)[|](-?\\d{1,6})[|]([a-z_]+)[|](-?\\d{1,12})[|]END");

    public enum Case {
        LINKED("ae2_linked","observed","connected","node_headroom",1,"local_cable_only"),
        COLOR_CUT("ae2_color_cut","observed","no_native_edge","unknown",-1,"no_native_edge_on_selected_side"),
        AD_HOC("ae2_ad_hoc","observed","connected","unknown",-1,"ad_hoc_budget_shared"),
        PROTECTED("ae2_protected","unknown","unknown","unknown",-1,"facing_cell_unobserved"),
        UNAPPROVED("ae2_unapproved","unknown","unknown","unknown",-1,"facing_cell_unobserved"),
        DENIED("ae2_denied","unavailable","unknown","unknown",-1,"scope_unavailable");

        final String id,status,edge,hint,reason;
        final int channels;
        Case(String id,String status,String edge,String hint,int channels,String reason){
            this.id=id;this.status=status;this.edge=edge;this.hint=hint;this.channels=channels;this.reason=reason;
        }
        public String id(){return id;}
        public boolean denied(){return this==DENIED;}
    }
    public record Room(BlockPos at,List<BlockPos> scene){}
    private record Cell(BlockState block,BlockEntity tile,String cable){}
    public record NativeTruth(String controller,boolean physicalEdge,int edgeChannels,int nodeChannels,String adjacentColor){}
    public record Probe(NativeTruth truth,Code pending){}
    private static Probe pending(Code code){return new Probe(null,code);}
    private static void check(boolean condition,Code code){Ae2Diagnostics.need(condition,code);}
    public record Outcome(String caseId,String status,int luaCalls,boolean inventoryUnchanged,boolean worldUnchanged,
                          String connection,String nodeHint,int channels,String reason,long observationTick,
                          boolean nativeEdge,String nativeController){}
    public record Receipt(Ticket ticket,String status,String edge,String hint,int channels,String reason,long tick){}
    public static final class Ticket {
        final Room room;final Case target;final ServerLevel level;final NumenPlayer body;
        final Map<BlockPos,Cell> before;final NativeTruth truth;final String policy;final long tick;
        final AtomicBoolean issued=new AtomicBoolean(),attached=new AtomicBoolean(),verified=new AtomicBoolean();
        Ticket(Room room,Case target,ServerLevel level,NumenPlayer body,Map<BlockPos,Cell> before,NativeTruth truth,String policy){
            this.room=room;this.target=target;this.level=level;this.body=body;this.before=before;this.truth=truth;
            this.policy=policy;this.tick=level.getGameTime();
        }
    }
    private Ae2EdgeCases(){}
    private static void need(boolean okay,String id){if(!okay)throw new IllegalStateException(id);}

    public static Room stage(ServerLevel level,ServerPlayer owner,NumenPlayer body){
        need(level.getServer().isSameThread() && body.serverLevel()==level && owner==body.resolveOwnerPlayer(),"ae2_stage_context");
        var origin=owner.blockPosition();
        var at=new BlockPos(((origin.getX()>>4)<<4)+5,origin.getY()+14,((origin.getZ()>>4)<<4)+5);
        var list=new ArrayList<BlockPos>();
        for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)for(int y=-1;y<=1;y++)list.add(at.offset(x,y,z));
        var room=new Room(at,List.copyOf(list));
        need(room.scene.size()==75 && read(level,room).values().stream().allMatch(c->c.block.isAir()&&c.tile==null),"ae2_stage_volume_in_use");
        for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)put(level,at.offset(x,-1,z),"minecraft:stone",true);
        put(level,at.west(2),POWER,true);
        put(level,at.west(),CONTROLLER,true);
        put(level,at.east(2),DRIVE,true);
        placeCable(level,at,owner,BLUE);
        placeCable(level,at.east(),owner,BLUE);
        return room;
    }

    public static void select(Room room,Case selected,ServerLevel level,ServerPlayer owner,NumenPlayer body){
        need(room!=null&&level.getServer().isSameThread() && owner==body.resolveOwnerPlayer(),"ae2_select_context");
        // The real paint operation preserves the original cable and its managed node.
        if(selected==Case.COLOR_CUT)recolourCable(level,room.at.east(),owner,AEColor.BLUE,AEColor.RED,RED);
        if(selected==Case.AD_HOC){
            recolourCable(level,room.at.east(),owner,AEColor.RED,AEColor.BLUE,BLUE);
            need(blockId(chunk(level,room.at.west()).getBlockState(room.at.west())).equals(CONTROLLER),"ae2_controller_missing_before_change");
            need(level.setBlockAndUpdate(room.at.west(),Blocks.AIR.defaultBlockState()),"ae2_controller_remove");
            placeCable(level,room.at.west(),owner,BLUE); // keep the same creative cell connected in the ad-hoc phase
        }
        var step=room.at.south();
        body.teleportTo(step.getX()+0.75,step.getY(),step.getZ()+0.5); // expose center AND east neighbor to separate air rays
        need(body.blockPosition().equals(step),"ae2_fixture_viewpoint");
    }

    private static LevelChunk chunk(ServerLevel level,BlockPos p){
        need(level.getWorldBorder().isWithinBounds(p)&&!level.isOutsideBuildHeight(p),"ae2_fixture_bounds");
        var c=level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
        need(c!=null,"ae2_fixture_chunk_missing");
        return c;
    }
    private static String blockId(BlockState s){return BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString();}
    private static void put(ServerLevel level,BlockPos p,String id,boolean airOnly){
        if(airOnly)need(chunk(level,p).getBlockState(p).isAir(),"ae2_fixture_not_air");
        var block=BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)).orElseThrow();
        need(level.setBlockAndUpdate(p,block.defaultBlockState()),"ae2_fixture_set");
    }
    private static CableBusBlockEntity bus(ServerLevel level,BlockPos p){
        var c=chunk(level,p);
        need(blockId(c.getBlockState(p)).equals(BUS),"ae2_fixture_not_cable_bus");
        var tile=c.getBlockEntities().get(p);
        need(tile instanceof CableBusBlockEntity && !tile.isRemoved(),"ae2_fixture_not_native_bus");
        return (CableBusBlockEntity)tile;
    }
    @SuppressWarnings("unchecked")
    private static IPartItem<SmartCablePart> cableItem(String id){
        var it=BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id)).orElseThrow();
        need(it instanceof IPartItem<?>,"ae2_fixture_not_native_part");
        return (IPartItem<SmartCablePart>)it;
    }
    private static void placeCable(ServerLevel level,BlockPos pos,ServerPlayer owner,String color){
        put(level,pos,BUS,true);
        var actual=bus(level,pos).addPart(cableItem(color),null,owner);
        need(actual instanceof SmartCablePart && id(actual).equals(color),"ae2_fixture_part_placement");
    }
    private static void recolourCable(ServerLevel level,BlockPos pos,ServerPlayer owner,AEColor before,AEColor after,String expectedItem){
        var tile=bus(level,pos);
        var cable=part(level,pos);
        var node=cable.getGridNode();
        check(node!=null && cable.getCableColor()==before && node.getGridColor()==before,Code.COLOR_PRECONDITION);
        check(tile.recolourBlock(Direction.SOUTH,after,owner),Code.COLOR_NATIVE_REFUSED);
        check(tile.getPart(null)==cable && cable.getGridNode()==node && cable.getCableColor()==after
                && node.getGridColor()==after && id(cable).equals(expectedItem),Code.COLOR_NOT_APPLIED);
    }
    private static String id(SmartCablePart p){return IPartItem.getId(p.getPartItem()).toString();}
    private static SmartCablePart part(ServerLevel level,BlockPos p){
        var part=bus(level,p).getPart(null);
        need(part instanceof SmartCablePart,"ae2_original_smart_cable");
        return (SmartCablePart)part;
    }
    private static Map<BlockPos,Cell> read(ServerLevel level,Room room){
        var result=new LinkedHashMap<BlockPos,Cell>();
        for(var p:room.scene){
            var ch=chunk(level,p);var tile=ch.getBlockEntities().get(p);String color="";
            if(tile instanceof CableBusBlockEntity b){
                need(b.getPart(null) instanceof SmartCablePart,"ae2_fixture_multipart");
                color=id((SmartCablePart)b.getPart(null));
                for(Direction d:Direction.values())need(b.getPart(d)==null,"ae2_fixture_extra_part");
            } else if(tile instanceof DriveBlockEntity drive){
                var inv=drive.getInternalInventory();
                need(inv.size()==10,"ae2_fixture_drive_slots");
                for(var stack:inv)need(stack.isEmpty(),"ae2_fixture_drive_not_empty");
            }
            result.put(p,new Cell(ch.getBlockState(p),tile,color));
        }
        return Map.copyOf(result);
    }

    public static Probe probe(Room room,ServerLevel level,Case selected){
        var left=part(level,room.at);var right=part(level,room.at.east());
        boolean cut=selected==Case.COLOR_CUT;
        var color=cut?RED:BLUE;
        var expectedColor=cut?AEColor.RED:AEColor.BLUE;
        check(id(left).equals(BLUE)&&id(right).equals(color),Code.COLOR_NOT_APPLIED);
        IGridNode a=left.getGridNode(),b=right.getGridNode();
        if(a==null||b==null)return pending(Code.NODE_PENDING);
        check(a.getGridColor()==AEColor.BLUE && b.getGridColor()==expectedColor,Code.COLOR_NOT_APPLIED);
        if(!a.hasGridBooted()||!b.hasGridBooted())return pending(Code.BOOT_PENDING);
        if(!a.isPowered())return pending(Code.ANCHOR_POWER_PENDING);
        var forward=a.getInWorldConnections().get(Direction.EAST);
        var reverse=b.getInWorldConnections().get(Direction.WEST);
        var leftGrid=a.getGrid();
        var rightGrid=b.getGrid();
        boolean online=selected==Case.LINKED||cut;
        var state=leftGrid.getPathingService().getControllerState();
        if(state!=(online?ControllerState.CONTROLLER_ONLINE:ControllerState.NO_CONTROLLER))return pending(Code.CONTROLLER_PENDING);
        if(cut){
            if(forward!=null||reverse!=null)return pending(Code.LINK_STILL_PRESENT);
            if(leftGrid==rightGrid)return pending(Code.GRID_NOT_SPLIT);
        }else{
            if(forward==null||reverse==null)return pending(Code.LINK_NOT_PRESENT);
            if(forward!=reverse||!forward.isInWorld()||forward.getDirection(a)!=Direction.EAST
                    ||reverse.getDirection(b)!=Direction.WEST)return pending(Code.LINK_ASYMMETRIC);
            if(leftGrid!=rightGrid)return pending(Code.NETWORK_NOT_JOINED);
            if(!b.isPowered())return pending(Code.NEIGHBOR_POWER_PENDING);
        }
        var drive=chunk(level,room.at.east(2)).getBlockEntities().get(room.at.east(2));
        check(drive instanceof DriveBlockEntity,Code.NONLOCAL_PART);
        var driveNode=((DriveBlockEntity)drive).getMainNode().getNode();
        if(driveNode==null||!driveNode.hasGridBooted())return pending(Code.DRIVE_PENDING);
        if(cut){
            if(driveNode.isActive()||b.isPowered())return pending(Code.DRIVE_STILL_ACTIVE);
            if(driveNode.getGrid()!=rightGrid)return pending(Code.NETWORK_NOT_JOINED);
            // On this fixture the only channel-using device is on the detached side.
            if(a.getUsedChannels()!=0)return pending(Code.CHANNEL_PENDING);
        }else{
            if(!driveNode.isActive()||driveNode.getGrid()!=leftGrid)return pending(Code.DRIVE_PENDING);
            if(selected==Case.LINKED&&(forward.getUsedChannels()!=1||a.getMaxChannels()<=a.getUsedChannels()))
                return pending(Code.CHANNEL_PENDING);
        }
        return new Probe(new NativeTruth(state.name(),forward!=null,forward==null?-1:forward.getUsedChannels(),
                a.getUsedChannels(),color),null);
    }

    public static List<Map<String,Object>> sites(Room r){
        var p=r.at;
        return List.of(Map.of("kind","station","block",BUS,"x",p.getX(),"y",p.getY(),"z",p.getZ()));
    }
    public static List<Map<String,Object>> plots(Room r,Case c){
        var config=new LinkedHashMap<String,Object>();var p=r.at;
        config.put("profile","ae2");config.put("x",p.getX());config.put("y",p.getY());config.put("z",p.getZ());
        config.put("ae2_faces",c==Case.UNAPPROVED||c==Case.DENIED?List.of():List.of("east"));
        if(c==Case.PROTECTED)config.put("keep_out",List.of(Map.of("dx",1,"dy",0,"dz",0)));
        return List.of(config);
    }

    public static Ticket prepare(Room room,Case c,ServerLevel level,NumenPlayer body,NativeTruth settled){
        var n=probe(room,level,c).truth();
        check(n!=null&&n.equals(settled),Code.SETTLE_DRIFT);
        return new Ticket(room,c,level,body,read(level,room),n,policy(level));
    }
    private static String policy(ServerLevel level){
        try {
            var file=level.getServer().getWorldPath(LevelResource.ROOT).resolve("serverconfig/worksite-observer.json");
            need(Files.isRegularFile(file)&&!Files.isSymbolicLink(file)&&Files.size(file)<=8192,"ae2_fixture_policy");
            return Files.readString(file);
        } catch(IOException e){throw new IllegalStateException("ae2_fixture_policy_io");}
    }
    private static LlmToolCall envelope(Ticket t){
        var c=t.target;var p=t.room.at;
        var lua=("""
                local r=workshop.layout.ae2_link(%d,%d,%d,"east")
                assert(type(r.status)=="string" and type(r.connection)=="string" and type(r.node_channel_hint)=="string")
                assert(type(r.edge_channels)=="number" and type(r.reason)=="string" and r.can_add_device=="unknown")
                assert(r.devices==nil and r.nodes==nil and r.actions==nil)
                return "AE2_QA|"..r.status.."|"..r.connection.."|"..r.node_channel_hint.."|"..r.edge_channels.."|"..r.reason.."|"..r.tick.."|END"
                """).formatted(p.getX(),p.getY(),p.getZ());
        return new LlmToolCall(c.id,new ScriptTool().name(),ScriptTool.args(lua).toString());
    }
    public static LlmToolCall call(Ticket t){need(t.issued.compareAndSet(false,true),"ae2_duplicate_call");return envelope(t);}
    public static ToolPort.Sink sink(Ticket t,Consumer<Receipt> receiver){
        need(t.attached.compareAndSet(false,true),"ae2_duplicate_sink");var expected=envelope(t);
        return new ToolPort.Sink(){
            int starts,calls,ends,finishes,settles;Receipt parsed;
            void exact(LlmToolCall actual){need(expected.equals(actual),"ae2_wrong_envelope");}
            @Override public void started(LlmToolCall a){exact(a);need(t.issued.get()&&++starts==1,"ae2_wrong_start");}
            @Override public void called(LlmToolCall a,ScriptCall.Called d){exact(a);need(++calls==1&&FN.equals(d.function()),"ae2_wrong_call");}
            @Override public void ended(LlmToolCall a,ScriptCall.Ending end,List<ScriptCall.Called> trace){
                exact(a);need(++ends==1&&end!=null&&trace.size()==1&&FN.equals(trace.getFirst().function()),"ae2_wrong_trace");
            }
            @Override public void finished(LlmToolCall a,String output){
                exact(a);need(++finishes==1&&output!=null&&output.length()<=3000,"ae2_bad_output");
                var m=RECEIPT.matcher(output);check(m.find(),Code.LUA_NO_RECEIPT);
                parsed=new Receipt(t,m.group(1),m.group(2),m.group(3),Integer.parseInt(m.group(4)),m.group(5),Long.parseLong(m.group(6)));
                need(!m.find(),"ae2_duplicate_receipt");
            }
            @Override public void settled(){
                need(++settles==1&&starts==1&&calls==1&&ends==1&&finishes==1&&parsed!=null,"ae2_incomplete_receipt");
                receiver.accept(parsed);
            }
        };
    }
    public static Outcome verify(Ticket t,ServerLevel level,NumenPlayer body,Receipt r){
        var c=t.target;var n=t.truth;
        need(level.getServer().isSameThread()&&t.level==level&&t.body==body&&r!=null&&r.ticket==t
                &&t.verified.compareAndSet(false,true),"ae2_stale_receipt");
        // Reason classes are fixed fixture labels; no unexpected response string is published.
        if(!r.status.equals(c.status))throw new Ae2Diagnostics.Failure(switch(r.reason){
            case "facing_cell_unobserved" -> Code.LUA_FACING_UNOBSERVED;
            case "cable_station_unobserved","scope_unavailable" -> Code.LUA_ANCHOR_UNOBSERVED;
            case "native_node_unobserved","native_evidence_unavailable","network_booting" -> Code.LUA_NATIVE_UNOBSERVED;
            default -> Code.LUA_STATUS_MISMATCH;
        });
        check(r.edge.equals(c.edge),Code.LUA_EDGE_MISMATCH);
        check(r.hint.equals(c.hint)&&r.channels==c.channels,Code.LUA_CHANNEL_MISMATCH);
        check(r.reason.equals(c.reason),Code.LUA_REASON_MISMATCH);
        long tick=level.getGameTime();
        check("observed".equals(r.status)?r.tick>=t.tick&&r.tick<=tick&&r.tick<t.tick+600:r.tick==-1,Code.LUA_TICK);
        check(read(level,t.room).equals(t.before),Code.BLOCK_DRIFT);
        check(n.equals(probe(t.room,level,c).truth()),Code.NATIVE_DRIFT);
        check(policy(level).equals(t.policy),Code.POLICY_DRIFT);
        return new Outcome(c.id,c.status,1,true,true,c.edge,c.hint,c.channels,c.reason,r.tick,n.physicalEdge,n.controller);
    }
    public static Map<String,Object> save(Room room,ServerLevel level) {
        need(probe(room,level,Case.LINKED).truth()!=null && read(level,room).size()==75,"ae2_scene_not_ready_at_save");
        var p=room.at;
        return Map.of("anchor",List.of(p.getX(),p.getY(),p.getZ()),"scene_count",room.scene.size());
    }
}
