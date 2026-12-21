package craftai.wave.mekheat;

import com.dwinovo.numen.agent.loop.ToolPort;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.agent.script.ScriptCall;
import com.dwinovo.numen.agent.tool.ScriptTool;
import com.dwinovo.numen.client.agent.ClientNumenLookup;
import com.dwinovo.numen.entity.NumenPlayer;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import mekanism.api.RelativeSide;
import mekanism.api.security.IBlockSecurityUtils;
import mekanism.common.attachments.component.AttachedSideConfig;
import mekanism.common.capabilities.Capabilities;
import mekanism.common.lib.transmitter.TransmissionType;
import mekanism.common.registries.MekanismDataComponents;
import mekanism.common.tile.TileEntityQuantumEntangloporter;
import mekanism.common.tile.component.config.DataType;
import mekanism.common.tile.interfaces.ISideConfiguration;
import mekanism.common.tile.machine.TileEntityResistiveHeater;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Independent read-only witness; this module neither starts a client nor changes any actual machine setting. */
public final class MekHeatCases {
    private static final String API="workshop.mekanism_machine.sides";
    private static final String QUANTUM="mekanism:quantum_entangloporter", HEATER="mekanism:resistive_heater";
    private static final String SCENE="craftai.live.mek_heat_fixture";
    private static final List<RelativeSide> SIDES=List.of(RelativeSide.FRONT,RelativeSide.BACK,RelativeSide.LEFT,
                                  RelativeSide.RIGHT,RelativeSide.TOP,RelativeSide.BOTTOM);
    private static final List<TransmissionType> CHANNELS=List.of(TransmissionType.ITEM,TransmissionType.ENERGY,
                                  TransmissionType.FLUID,TransmissionType.CHEMICAL,TransmissionType.HEAT);
    private MekHeatCases(){}

    public enum Case {
        QUANTUM_UNBOUND("mek_heat_quantum_unbound","observed",true,false),
        HEATER_UNSUPPORTED("mek_heat_heater_unsupported","unsupported_machine",false,false),
        DENIED("mek_heat_scope_denied","unavailable",true,true);
        private final String id,status;
        private final boolean quantum,denied;
        Case(String id,String status,boolean quantum,boolean denied){
            this.id=id;this.status=status;this.quantum=quantum;this.denied=denied;
        }
        public String id(){return id;}
        public boolean denied(){return denied;}
    }
    private record Row(List<Integer> modes,boolean eject) {}
    private record Snapshot(String facing,String table,Map<Integer,Row> config) {}
    private record Site(BlockPos at,BlockEntity entity,String id,Direction direction) {}
    public static final class Room {
        private final ServerLevel level;
        private final ServerPlayer owner;
        private final NumenPlayer body;
        private final Site quantum,heater;
        private final Snapshot initial;
        private final Object epoch;
        private final BlockPos enrich;
        private Room(ServerLevel level,ServerPlayer owner,NumenPlayer body, Site quantum,Site heater,Snapshot initial,BlockPos enrich){
            this.level=level;this.owner=owner;this.body=body;this.quantum=quantum;this.heater=heater;this.initial=initial;
            this.enrich=enrich;epoch=level.getServer().getResourceManager();
        }
    }
    public static final class Ticket {
        private final Room room;private final Case chosen;private final long tick;private final byte[] policy;
        private Ticket(Room room,Case chosen,byte[] policy){
            this.room=room;this.chosen=chosen;this.policy=policy;tick=room.level.getGameTime();
        }
        public UUID companion(){return room.body.getUUID();}
    }
    public static final class Receipt {
        private final Ticket ticket;private final MekHeatWire.Frame frame;
        private Receipt(Ticket ticket,MekHeatWire.Frame frame){this.ticket=ticket;this.frame=frame;}
    }
    public record Result(String caseId,String status,int luaCalls,int faces,int heatRows,int nativeUnbound,
                         int nativeHeaterHasHeat,boolean matricesUnchanged){}

    /** Requires the common fresh-world runner to park the real companion away from both placement cells. */
    public static Room stage(ServerLevel l,ServerPlayer owner,NumenPlayer body,BlockPos quantum,BlockPos heater){
        return stageCombined(l,owner,body,quantum,heater,null);
    }

    /** Permit the one exact original workshop Enrichment station in the shared three-cell policy. */
    public static Room stageCombined(ServerLevel l,ServerPlayer owner,NumenPlayer body,
                                      BlockPos quantum,BlockPos heater,BlockPos enrich){
        checkedWorld(l,owner,body);
        need(enrich==null||(!enrich.equals(quantum)&&!enrich.equals(heater)&&l.hasChunkAt(enrich)
             &&"mekanism:enrichment_chamber".equals(BuiltInRegistries.BLOCK.getKey(l.getBlockState(enrich).getBlock()).toString())),
             "mek_heat_fixture_enrich_anchor");
        need(!quantum.equals(heater)&&quantum.distManhattan(heater)>=2
             &&quantum.getY()==owner.getBlockY()&&heater.getY()==owner.getBlockY()
             &&!List.of(quantum,heater).contains(body.blockPosition()),"mek_heat_fixture_cells");
        var primary=place(l,owner,body,quantum,QUANTUM,Direction.WEST);
        var secondary=place(l,owner,body,heater,HEATER,Direction.SOUTH);
        var nativeQuantum=primary.entity;
        var nativeHeater=secondary.entity;
        need(nativeQuantum instanceof TileEntityQuantumEntangloporter
             &&nativeHeater instanceof TileEntityResistiveHeater && !(nativeHeater instanceof ISideConfiguration),
             "mek_heat_native_types");
        var original=snapshot((ISideConfiguration)nativeQuantum);
        need(original.facing.equals("west")&&original.config.size()==5,"mek_heat_native_stock");
        verifyStockHeat((ISideConfiguration)nativeQuantum);
        var room=new Room(l,owner,body,primary,secondary,original,enrich==null?null:enrich.immutable());
        nativeUnchanged(room);
        return room;
    }

    private static Site place(ServerLevel l,ServerPlayer owner,NumenPlayer body,BlockPos p,String id,Direction heading){
        var block=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));var below=p.below();
        need(id.equals(BuiltInRegistries.BLOCK.getKey(block).toString())&&l.hasChunkAt(p)&&l.hasChunkAt(below)
             &&l.getBlockState(p).isAir()&&l.getBlockState(below).isFaceSturdy(l,below,Direction.UP),
             "mek_heat_fixture_empty");
        var original=block.asItem().getDefaultInstance();
        need(original.getItem() instanceof BlockItem&&((BlockItem)original.getItem()).getBlock()==block,"mek_heat_original_item");
        var source=original.get(MekanismDataComponents.SIDE_CONFIG);
        need(id.equals(QUANTUM)?source!=null&&source.configInfo().size()==5:source==null,"mek_heat_item_components");
        var target=Vec3.atBottomCenterOf(p).add(0,-0.01,0);
        var ray=l.clip(new ClipContext(owner.getEyePosition(),target,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,owner));
        need(ray.getType()==HitResult.Type.BLOCK&&ray.getBlockPos().equals(below)&&ray.getDirection()==Direction.UP
             &&owner.canInteractWithBlock(below,0)&&l.mayInteract(owner,below)&&owner.mayUseItemAt(p,Direction.UP,original),
             "mek_heat_fixture_place_visibility");
        var yaw=owner.getYRot();var pitch=owner.getXRot();
        try {
            owner.setYRot(heading.getOpposite().toYRot());owner.setXRot(0);
            var context=new BlockPlaceContext(owner,InteractionHand.MAIN_HAND,original,ray);
            need(context.getClickedPos().equals(p)&&context.canPlace()&&((BlockItem)original.getItem()).place(context).consumesAction(),
                 "mek_heat_fixture_native_place");
        } finally {owner.setYRot(yaw);owner.setXRot(pitch);}
        var tile=l.getBlockEntity(p);
        need(l.getBlockState(p).is(block)&&tile!=null&&!tile.isRemoved()&&tile.getLevel()==l,"mek_heat_placement_identity");
        var site=new Site(p.immutable(),tile,id,heading);
        present(l,owner,body,site);
        if (source!=null) need(tile instanceof ISideConfiguration
             &&fromOriginal(source).equals(snapshot((ISideConfiguration)tile).config),"mek_heat_stock_item_not_applied");
        return site;
    }

    private static Map<Integer,Row> fromOriginal(AttachedSideConfig source){
        var out=new LinkedHashMap<Integer,Row>();
        for(var e:source.configInfo().entrySet()){
            out.put(e.getKey().ordinal(),new Row(Arrays.stream(RelativeSide.values()).map(s->e.getValue().getDataType(s).ordinal()).toList(),
                                  e.getValue().isEjecting()));
        }
        return Map.copyOf(out);
    }
    private static void verifyStockHeat(ISideConfiguration quantum){
        var cfg=quantum.getConfig().getConfig(TransmissionType.HEAT);
        need(cfg!=null && cfg.getSupportedDataTypes().equals(EnumSet.of(DataType.NONE,DataType.INPUT_OUTPUT))
             &&!cfg.isEjecting(),"mek_heat_stock_resource");
        for (var s:RelativeSide.values()){
            var slot=cfg.getSlotInfo(cfg.getDataType(s));
            // HeatProxy's native slot declares input=true/output=false even though mode is named INPUT_OUTPUT.
            need(cfg.isSideEnabled(s)&&cfg.getDataType(s)==DataType.INPUT_OUTPUT&&slot!=null&&slot.canInput()&&!slot.canOutput(),
                 "mek_heat_stock_real_slot");
        }
    }

    public static List<Map<String,Object>> policySites(Room r){
        return List.of(policyRow(r.quantum),policyRow(r.heater));
    }
    private static Map<String,Object> policyRow(Site s){
        return Map.of("x",s.at.getX(),"y",s.at.getY(),"z",s.at.getZ(),"kind","station","block",s.id);
    }
    public static Ticket prepare(Room room,Case chosen,ServerLevel level,NumenPlayer body){
        same(room,level,body);nativeUnchanged(room);
        var captured=readPolicy(level);
        verifyPolicy(room,chosen,captured);
        return new Ticket(room,chosen,captured);
    }

    public static LlmToolCall call(Ticket t){
        need(ClientNumenLookup.resolve(t.companion())!=null,"mek_heat_client_unbound");
        return envelope(t);
    }
    private static LlmToolCall envelope(Ticket t){
        var p=(t.chosen.quantum?t.room.quantum:t.room.heater).at;
        var program="""
            local r=workshop.mekanism_machine.sides(%d,%d,%d)
            assert(r.write_policy=='read_only' and r.frequency==nil and r.channel==nil and r.heat_flow==nil
              and r.temperature==nil and r.inventory==nil and r.connected==nil and #r.faces<=6)
            local faces={}
            for _,f in ipairs(r.faces) do
              assert(#f.channels==5)
              local ch={}
              for _,c in ipairs(f.channels) do
                ch[#ch+1]=c.resource..','..c.mode..','..c.native_side..','..c.input..','..c.output..','..table.concat(c.supported_modes,'~')
              end
              faces[#faces+1]=f.relative..'='..f.direction..'='..table.concat(ch,'/')
            end
            return 'MEKHEAT|'..r.status..'|'..r.block..'|'..r.facing..'|'..r.tick..'|'..table.concat(faces,';')..'|END'
            """.formatted(p.getX(),p.getY(),p.getZ());
        return new LlmToolCall(t.chosen.id,new ScriptTool().name(),ScriptTool.args(program).toString());
    }
    public static ToolPort.Sink sink(Ticket t,Consumer<Receipt> received){
        var exact=envelope(t);
        return new ToolPort.Sink(){
            int start,calls,end,finish,settled;
            MekHeatWire.Frame readback;
            void expect(LlmToolCall c){need(exact.equals(c),"mek_heat_wrong_envelope");}
            @Override public void started(LlmToolCall c){expect(c);need(++start==1&&"lua".equals(c.name()),"mek_heat_start");}
            @Override public void called(LlmToolCall c,ScriptCall.Called item){
                expect(c);need(++calls==1&&API.equals(item.function()),"mek_heat_host_callback");
            }
            @Override public void ended(LlmToolCall c,ScriptCall.Ending marker,List<ScriptCall.Called> trace){
                expect(c);need(++end==1&&marker!=null&&marker.status()==ScriptCall.Status.OK
                  &&trace.size()==1&&API.equals(trace.getFirst().function()),"mek_heat_trace");
            }
            @Override public void finished(LlmToolCall c,String receipt){
                expect(c);need(++finish==1,"mek_heat_finish");readback=MekHeatWire.parse(receipt);
            }
            @Override public void settled(){
                need(++settled==1&&start==1&&calls==1&&end==1&&finish==1&&readback!=null,"mek_heat_settlement");
                received.accept(new Receipt(t,readback));
            }
        };
    }
    public static Result verify(Ticket t,ServerLevel level,NumenPlayer body,Receipt r){
        same(t.room,level,body);nativeUnchanged(t.room);
        need(r!=null&&r.ticket==t&&Arrays.equals(t.policy,readPolicy(level)),"mek_heat_stale_policy_or_receipt");
        var f=r.frame;var now=level.getGameTime();var example=t.chosen;
        need(now>t.tick&&now-t.tick<600&&f.status().equals(example.status),"mek_heat_wrong_state");
        if (example==Case.QUANTUM_UNBOUND) {
            var seen=snapshot((ISideConfiguration)t.room.quantum.entity);
            need(f.tick()>=t.tick&&f.tick()<=now&&f.block().equals(QUANTUM)&&f.facing().equals(seen.facing)&&f.table().equals(seen.table),
                 "mek_heat_native_lua_mismatch");
            return new Result(example.id,example.status,1,6,6,1,0,true);
        }
        need(f.tick()==-1&&f.block().isEmpty()&&f.facing().isEmpty()&&f.table().isEmpty(),"mek_heat_negative_leaked");
        return new Result(example.id,example.status,1,0,0,0,example==Case.HEATER_UNSUPPORTED?1:0,true);
    }

    /** Save only private coordinates and original matrices; no frequency identities or temperatures. */
    public static List<Map<String,Object>> saveRows(Room r,ServerLevel level,NumenPlayer body){
        same(r,level,body);nativeUnchanged(r);
        var all=new LinkedHashMap<String,Object>();
        for(var e:r.initial.config.entrySet()){
            all.put("config"+e.getKey(),e.getValue().modes);
            all.put("eject"+e.getKey(),e.getValue().eject?1:0);
        }
        return List.of(saved(r.quantum,all),saved(r.heater,Map.of()));
    }
    private static Map<String,Object> saved(Site s, Map<String,Object> config){
        return Map.of("block",s.id,"pos",List.of(s.at.getX(),s.at.getY(),s.at.getZ()),
                  "native_config",config);
    }

    private static void nativeUnchanged(Room r){
        present(r.level,r.owner,r.body,r.quantum);present(r.level,r.owner,r.body,r.heater);
        var q=(TileEntityQuantumEntangloporter)r.quantum.entity;
        need(!q.hasFrequency()&&snapshot(q).equals(r.initial),"mek_heat_frequency_or_matrix_changed");
        verifyStockHeat(q);
        // Real fixed-side HEAT capability on the heater is a distinct concept from ISideConfiguration.
        // Merely test availability, don't call getTemperature, transfer or mutate provider.
        need(Arrays.stream(Direction.values()).anyMatch(d->r.level.getCapability(Capabilities.HEAT,r.heater.at,d)!=null),
             "mek_heat_negative_not_native_heat");
    }
    private static void present(ServerLevel l,ServerPlayer owner,NumenPlayer body,Site s){
        need(l.hasChunkAt(s.at)&&l.getBlockEntity(s.at)==s.entity&&!s.entity.isRemoved()
             &&BuiltInRegistries.BLOCK.getKey(l.getBlockState(s.at).getBlock()).toString().equals(s.id)
             &&IBlockSecurityUtils.INSTANCE.canAccess(owner.getUUID(),l,s.at,s.entity.getBlockState(),s.entity)
             &&IBlockSecurityUtils.INSTANCE.canAccess(body.getUUID(),l,s.at,s.entity.getBlockState(),s.entity),
             "mek_heat_fixture_identity_or_native_rights");
    }
    private static Snapshot snapshot(ISideConfiguration tile){
        var cfg=tile.getConfig();var front=tile.getDirection();var out=new ArrayList<String>();
        var persist=new LinkedHashMap<Integer,Row>();
        for (var transmission:cfg.getTransmissions()){
            var row=cfg.getConfig(transmission);
            persist.put(transmission.ordinal(),new Row(Arrays.stream(RelativeSide.values()).map(s->row.getDataType(s).ordinal()).toList(),row.isEjecting()));
        }
        for(var side:SIDES){
            var values=new ArrayList<String>();
            for(var type:CHANNELS){
                var conf=cfg.getConfig(type);var resource=key(type);
                need(conf!=null,"mek_heat_native_channel_missing");
                var mode=conf.getDataType(side);var enabled=conf.isSideEnabled(side);var slot=conf.getSlotInfo(mode);
                String input="blocked",output="blocked";
                if(enabled&&mode!=DataType.NONE){
                    input=slot==null?"unknown":slot.canInput()?"allowed":"blocked";
                    output=slot==null?"unknown":slot.canOutput()?"allowed":"blocked";
                }
                var modes=String.join("~",conf.getSupportedDataTypes().stream().map(MekHeatCases::key).sorted().toList());
                values.add(String.join(",",resource,key(mode),enabled?"enabled":"disabled_by_machine",input,output,modes));
            }
            out.add(key(side)+"="+side.getDirection(front).getSerializedName()+"="+String.join("/",values));
        }
        return new Snapshot(front.getSerializedName(),String.join(";",out),Map.copyOf(persist));
    }
    private static void checkedWorld(ServerLevel l,ServerPlayer owner,NumenPlayer body){
        var server=l.getServer();var tag=System.getProperty("craftai.live.run","");
        var path=java.nio.file.Path.of(System.getProperty("craftai.live.game","")).toAbsolutePath().normalize();
        need(Boolean.getBoolean(SCENE)&&tag.matches("[a-f0-9]{16}")&&server instanceof IntegratedServer s&&s.isSameThread()
             && !s.isPublished()&&!s.getWorldData().isAllowCommands()&&s.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize()
                    .equals(path.resolve("saves/craftai-wave-shared-"+tag))
             &&l.dimension().equals(ServerLevel.OVERWORLD)&&owner!=null&&owner.isCreative()
             &&owner.serverLevel()==l&&body.serverLevel()==l&&body.resolveOwnerPlayer()==owner&&body.isAlive(),
             "mek_heat_wrong_disposable_world");
    }
    private static void same(Room r,ServerLevel l,NumenPlayer body){
        checkedWorld(l,r.owner,body);
        need(r.level==l&&r.body==body&&r.epoch==l.getServer().getResourceManager(),"mek_heat_wrong_world_or_reload");
    }
    private static byte[] readPolicy(ServerLevel l){
        var p=l.getServer().getWorldPath(LevelResource.ROOT).resolve("serverconfig/worksite-observer.json");
        try(var in=Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)){
            var bytes=in.readNBytes(8193);need(bytes.length>0&&bytes.length<8193,"mek_heat_policy_size");return bytes;
        } catch(IOException denied){throw new IllegalStateException("mek_heat_policy_missing");}
    }
    private static void verifyPolicy(Room room,Case chosen,byte[] captured){
        var scope=JsonParser.parseString(new String(captured,StandardCharsets.UTF_8)).getAsJsonObject();
        var enabled=scope.getAsJsonPrimitive("enabled");
        var fixture=scope.getAsJsonPrimitive("isolated_fixture");
        var companions=scope.getAsJsonArray("companions");
        var sites=scope.getAsJsonArray("sites");
        need(enabled.isBoolean()&&enabled.getAsBoolean()!=chosen.denied&&fixture.isBoolean()&&fixture.getAsBoolean()
             &&"minecraft:overworld".equals(scope.get("dimension").getAsString())&&room.owner.getUUID().toString().equals(scope.get("owner").getAsString())
             &&companions.size()==1&&room.body.getUUID().toString().equals(companions.get(0).getAsString())&&sites.size()==(room.enrich==null?2:3),
             "mek_heat_policy_principal_or_toggle");
        for (var site:List.of(room.quantum,room.heater)) verifySite(sites,site.at,site.id);
        if(room.enrich!=null)verifySite(sites,room.enrich,"mekanism:enrichment_chamber");
    }
    private static void verifySite(com.google.gson.JsonArray sites,BlockPos at,String block){
        int matched=0;
        for (var raw:sites){
            var item=raw.getAsJsonObject();
            if("station".equals(item.get("kind").getAsString())&&block.equals(item.get("block").getAsString())
               &&item.get("x").getAsInt()==at.getX()&&item.get("y").getAsInt()==at.getY()&&item.get("z").getAsInt()==at.getZ())matched++;
        }
        need(matched==1,"mek_heat_policy_station");
    }
    private static String key(Enum<?> e){return e.name().toLowerCase(Locale.ROOT);}
    private static void need(boolean yes,String fixed){if(!yes)throw new IllegalStateException(fixed);}
}
