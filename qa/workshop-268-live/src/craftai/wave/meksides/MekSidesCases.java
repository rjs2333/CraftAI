package craftai.wave.meksides;

import com.dwinovo.numen.agent.loop.ToolPort;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.agent.script.ScriptCall;
import com.dwinovo.numen.agent.tool.ScriptTool;
import com.dwinovo.numen.client.agent.ClientNumenLookup;
import com.dwinovo.numen.entity.NumenPlayer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import mekanism.api.RelativeSide;
import mekanism.api.security.IBlockSecurityUtils;
import mekanism.common.attachments.component.AttachedSideConfig;
import mekanism.common.lib.transmitter.TransmissionType;
import mekanism.common.registries.MekanismDataComponents;
import mekanism.common.tile.TileEntityFluidTank;
import mekanism.common.tile.component.config.DataType;
import mekanism.common.tile.interfaces.ISideConfiguration;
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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Actual game fixture entered by SharedFixture; no client startup, role writes or fake packets here. */
public final class MekSidesCases {
    private static final String API="workshop.mekanism_machine.sides";
    private static final RelativeSide[] SIDES = {RelativeSide.FRONT,RelativeSide.BACK,RelativeSide.LEFT,
            RelativeSide.RIGHT,RelativeSide.TOP,RelativeSide.BOTTOM};
    private static final TransmissionType[] RESOURCES = {TransmissionType.ITEM,TransmissionType.ENERGY,
            TransmissionType.FLUID,TransmissionType.CHEMICAL,TransmissionType.HEAT};
    private static final Pattern WIRE = Pattern.compile("MEKSIDES[|](observed|partial|unsupported_machine|unavailable)"
            +"[|]([a-z0-9_:/.-]{0,100})[|]([a-z]{0,5})[|](-?[0-9]{1,16})[|]([a-z0-9_,;=~/-]{0,7000})[|]END");

    private MekSidesCases() {}
    enum Station {
        ENRICH("mekanism:enrichment_chamber",Direction.EAST,1,2),
        SEPARATOR("mekanism:electrolytic_separator",Direction.SOUTH,-2,1),
        SOLAR("mekanism:solar_neutron_activator",Direction.WEST,-1,-2),
        TANK("mekanism:basic_fluid_tank",null,2,-1);

        final String id; final Direction facing; final int dx,dz;
        Station(String id,Direction facing,int dx,int dz) { this.id=id;this.facing=facing;this.dx=dx;this.dz=dz; }
    }
    public enum Case {
        ENRICH(Station.ENRICH,"observed"), SEPARATOR(Station.SEPARATOR,"observed"),
        DISABLED_TOP(Station.SOLAR,"observed"), TANK(Station.TANK,"unsupported_machine"),
        DENIED(Station.ENRICH,"unavailable");
        final Station station; final String status;
        Case(Station station,String status) { this.station=station;this.status=status; }
        public String id() { return "mek_sides_"+lower(this); }
        public boolean denied() { return this==DENIED; }
    }

    private record Persisted(List<Integer> modes, boolean eject) {}
    private record Snapshot(String facing,String table,Map<String,Persisted> config) {}
    private record Site(BlockPos pos,BlockEntity entity,Snapshot original) {}
    public static final class Room {
        private final ServerLevel level; private final NumenPlayer body;
        private final UUID owner; private final Map<Station,Site> sites;
        private Room(ServerLevel level,ServerPlayer owner,NumenPlayer body,Map<Station,Site> sites) {
            this.level=level;this.owner=owner.getUUID();this.body=body;this.sites=Map.copyOf(sites);
        }
    }

    public static final class Ticket {
        private final Room room; private final Case example; private final long tick;
        private final Object epoch; private final Snapshot before; private final byte[] policy;
        private Ticket(Room room,Case example,Snapshot before,byte[] policy) {
            this.room=room;this.example=example;this.before=before;this.policy=policy;
            tick=room.level.getGameTime();epoch=room.level.getServer().getResourceManager();
        }
        public UUID companion() { return room.body.getUUID(); }
    }

    public static final class Receipt {
        private final Ticket owner;
        private final String status,block,facing,table;
        private final long tick;
        private Receipt(Ticket owner,String status,String block,String facing,long tick,String table) {
            this.owner=owner;this.status=status;this.block=block;this.facing=facing;this.tick=tick;this.table=table;
        }
    }

    public record CaseResult(String caseId,String status,int luaCalls,int faces,int channels,
                             boolean originalUnchanged,boolean inventoryUnchanged) {}

    /** Fresh disposable layout only, using unmodified original block items and the native place path. */
    public static Room stage(ServerLevel level,ServerPlayer owner,NumenPlayer body) {
        checkWorld(level,owner,body);
        var fixtureRoot=Path.of(System.getProperty("craftai.live.game","")).toAbsolutePath().normalize();
        var nonce=System.getProperty("craftai.live.run","");
        need(nonce.matches("[a-f0-9]{16}")&&"workshop_268_readonly".equals(System.getProperty("craftai.live.mode"))
                &&owner.isCreative()&&level.getServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize()
                      .equals(fixtureRoot.resolve("saves/craftai-wave-shared-"+nonce)),"mek_not_disposable_placement");
        var sites=new EnumMap<Station,Site>(Station.class);
        var origin=owner.blockPosition();
        for (var station:List.of(Station.ENRICH)) {
            var p=origin.offset(station.dx,0,station.dz);
            var block=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(station.id));
            need(BuiltInRegistries.BLOCK.getKey(block).toString().equals(station.id)
                    && level.hasChunkAt(p) && level.getBlockState(p).isAir()
                    && level.getBlockState(p.below()).isFaceSturdy(level,p.below(),Direction.UP),"mek_fixture_space");
            var attached=placeOriginal(level,owner,p,block,station);
            var state=level.getBlockState(p);
            need(state.is(block),"mek_fixture_placed_wrong_block");
            var te=level.getBlockEntity(p);
            need(te!=null && !te.isRemoved() && te.getLevel()==level,"mek_fixture_native_entity");
            need(IBlockSecurityUtils.INSTANCE.canAccess(owner.getUUID(),level,p,state,te)
                    && IBlockSecurityUtils.INSTANCE.canAccess(body.getUUID(),level,p,state,te),"mek_fixture_native_security");
            var snapshot=snapshot(station,te);
            verifyStockPlacement(attached,snapshot);
            verifyOriginal(station,te,snapshot);
            sites.put(station,new Site(p,te,snapshot));
        }
        return new Room(level,owner,body,sites);
    }

    private static AttachedSideConfig placeOriginal(ServerLevel level,ServerPlayer owner,BlockPos at,Block block,Station station) {
        var stack=block.asItem().getDefaultInstance();
        need(stack.getItem() instanceof BlockItem&&((BlockItem)stack.getItem()).getBlock()==block,
                "mek_fixture_missing_original_item");
        var attached=stack.get(MekanismDataComponents.SIDE_CONFIG);
        need(station==Station.TANK?attached==null:attached!=null&&!attached.configInfo().isEmpty(),
                "mek_fixture_missing_original_components");
        var support=at.below();
        var target=Vec3.atBottomCenterOf(at).add(0,-0.01,0);
        var ray=level.clip(new ClipContext(owner.getEyePosition(),target,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,owner));
        need(ray.getType()==HitResult.Type.BLOCK&&ray.getBlockPos().equals(support)&&ray.getDirection()==Direction.UP
                &&owner.canInteractWithBlock(support,0)&&level.mayInteract(owner,support)
                &&owner.mayUseItemAt(at,Direction.UP,stack),"mek_fixture_placement_not_visible");
        float yaw=owner.getYRot(),pitch=owner.getXRot();
        try {
            if (station.facing!=null) {
                // Locked Mek AttributeStateFacing PLAYER_LOCATION is opposite to the player's horizontal yaw.
                owner.setYRot(station.facing.getOpposite().toYRot());
                owner.setXRot(0);
            }
            var placement=new BlockPlaceContext(owner,InteractionHand.MAIN_HAND,stack,ray);
            need(placement.getClickedPos().equals(at)&&placement.canPlace()
                    &&((BlockItem)stack.getItem()).place(placement).consumesAction(),"mek_fixture_placement");
        } finally {
            owner.setYRot(yaw);
            owner.setXRot(pitch);
        }
        return attached;
    }

    private static void verifyStockPlacement(AttachedSideConfig attached,Snapshot observed) {
        if (attached==null) {
            need(observed.config.isEmpty(),"mek_no_stock_config_expected");
            return;
        }
        var source=new LinkedHashMap<String,Persisted>();
        for (var entry:attached.configInfo().entrySet()) {
            var row=entry.getValue();
            source.put(Integer.toString(entry.getKey().ordinal()),new Persisted(
                    Arrays.stream(RelativeSide.values()).map(side->row.getDataType(side).ordinal()).toList(),row.isEjecting()));
        }
        need(!source.isEmpty()&&source.equals(observed.config),"mek_default_item_not_applied_to_entity");
    }

    public static List<Map<String,Object>> policySites(Room room) {
        return java.util.stream.Stream.of(Station.ENRICH).map(station->{
            var p=room.sites.get(station).pos;
            return Map.<String,Object>of("x",p.getX(),"y",p.getY(),"z",p.getZ(),"block",station.id,"kind","station");
        }).toList();
    }

    public static Ticket prepare(Room r,Case example,ServerLevel level,NumenPlayer body) {
        same(r,level,body);
        var site=r.sites.get(example.station);
        var actual=snapshot(example.station,existing(r,example.station));
        need(actual.equals(site.original),"mek_changed_before_read");
        return new Ticket(r,example,actual,policy(level));
    }

    public static LlmToolCall call(Ticket t) {
        need(ClientNumenLookup.resolve(t.companion())!=null,"mek_unbound_client");
        return envelope(t);
    }

    private static LlmToolCall envelope(Ticket t) {
        var pos=t.room.sites.get(t.example.station).pos;
        return new LlmToolCall(t.example.id(),new ScriptTool().name(),ScriptTool.args(luaSource(pos.getX(),pos.getY(),pos.getZ())).toString());
    }

    static String luaSource(int x,int y,int z) {
        return """
          local r=workshop.mekanism_machine.sides(%d,%d,%d)
          assert(r.write_policy=='read_only' and r.contents==nil and r.production==nil and #r.faces<=6)
          local faces={}
          for _,f in ipairs(r.faces) do
            assert(#f.channels==5)
            local channels={}
            for _,c in ipairs(f.channels) do
              channels[#channels+1]=c.resource..','..c.mode..','..c.native_side..','..c.input..','..c.output..','..table.concat(c.supported_modes,'~')
            end
            faces[#faces+1]=f.relative..'='..f.direction..'='..table.concat(channels,'/')
          end
          return 'MEKSIDES|'..r.status..'|'..r.block..'|'..r.facing..'|'..r.tick..'|'..table.concat(faces,';')..'|END'
          """.formatted(x,y,z);
    }

    public static ToolPort.Sink sink(Ticket t,Consumer<Receipt> receiver) {
        var expected=envelope(t);
        return new ToolPort.Sink() {
            int start,calls,end,finish,settled;
            Receipt receipt;
            void exact(LlmToolCall actual) { need(expected.equals(actual),"mek_wrong_call"); }
            @Override public void started(LlmToolCall c) { exact(c);need(++start==1&&"lua".equals(c.name()),"mek_wrong_start"); }
            @Override public void called(LlmToolCall c,ScriptCall.Called target) { exact(c);need(++calls==1&&API.equals(target.function()),"mek_wrong_function"); }
            @Override public void ended(LlmToolCall c,ScriptCall.Ending ending,List<ScriptCall.Called> trace) {
                exact(c);need(++end==1&&ending!=null&&trace.size()==1&&API.equals(trace.getFirst().function()),"mek_wrong_trace");
            }
            @Override public void finished(LlmToolCall c,String output) {
                exact(c);need(++finish==1&&output!=null&&output.length()<8192,"mek_wrong_frame");
                var m=WIRE.matcher(output);need(m.find(),"mek_wrong_frame");
                receipt=new Receipt(t,m.group(1),m.group(2),m.group(3),Long.parseLong(m.group(4)),m.group(5));
                need(!m.find(),"mek_duplicate_frame");
            }
            @Override public void settled() {
                need(++settled==1&&start==1&&calls==1&&end==1&&finish==1&&receipt!=null,"mek_receipt_not_settled");
                receiver.accept(receipt);
            }
        };
    }

    public static CaseResult verify(Ticket t,ServerLevel l,NumenPlayer b,Receipt got) {
        same(t.room,l,b);
        long now=l.getGameTime();
        need(got!=null&&got.owner==t&&t.tick<now&&now-t.tick<600
                && t.epoch==l.getServer().getResourceManager()&&Arrays.equals(t.policy,policy(l)),"mek_wrong_ticket");
        var station=t.example.station;
        var current=snapshot(station,existing(t.room,station));
        need(current.equals(t.before)&&current.equals(t.room.sites.get(station).original),"mek_read_mutated_machine");
        need(t.example.status.equals(got.status),"mek_wrong_status");
        if ("observed".equals(t.example.status)) {
            need(got.tick>=t.tick&&got.tick<=now&&station.id.equals(got.block)
                    && current.facing.equals(got.facing)&&current.table.equals(got.table),"mek_native_receipt_mismatch");
            return new CaseResult(t.example.id(),got.status,1,6,5,true,true);
        }
        need(got.tick==-1&&got.block.isEmpty()&&got.facing.isEmpty()&&got.table.isEmpty(),"mek_denial_leaked");
        return new CaseResult(t.example.id(),got.status,1,0,0,true,true);
    }

    /** Private expected coordinates and typed values for closed-chunk verification, never public output. */
    public static List<Map<String,Object>> saveRows(Room r,ServerLevel l,NumenPlayer b) {
        same(r,l,b);
        return java.util.stream.Stream.of(Station.ENRICH).map(station->{
            var site=r.sites.get(station);var actual=snapshot(station,existing(r,station));
            need(actual.equals(site.original),"mek_saved_machine_changed");
            Map<String,Object> state = new LinkedHashMap<>();
            for (var row:actual.config.entrySet()) {
                state.put("config"+row.getKey(),row.getValue().modes);
                state.put("eject"+row.getKey(),row.getValue().eject?1:0);
            }
            return Map.<String,Object>of("station",lower(station),"block",station.id,
                    "pos",List.of(site.pos.getX(),site.pos.getY(),site.pos.getZ()),"native_config",state);
        }).toList();
    }

    private static BlockEntity existing(Room room,Station station) {
        var site=room.sites.get(station);
        var current=room.level.getBlockEntity(site.pos);
        need(room.level.hasChunkAt(site.pos)&&current==site.entity&&!current.isRemoved()
                && BuiltInRegistries.BLOCK.getKey(current.getBlockState().getBlock()).toString().equals(station.id),
                "mek_fixture_identity_changed");
        return current;
    }

    private static Snapshot snapshot(Station station,BlockEntity tile) {
        if (station==Station.TANK) {
            need(tile instanceof TileEntityFluidTank tank&&tank.canHandleFluid()&&!(tile instanceof ISideConfiguration),
                    "mek_not_original_tank");
            return new Snapshot("","",Map.of());
        }
        need(tile instanceof ISideConfiguration,"mek_has_no_native_config");
        var target=(ISideConfiguration)tile;
        var front=target.getDirection();var config=target.getConfig();
        need(front==station.facing,"mek_wrong_native_facing");
        var faces=new java.util.ArrayList<String>();var persisted=new LinkedHashMap<String,Persisted>();
        for (var transmission:config.getTransmissions()) {
            var item=config.getConfig(transmission);
            persisted.put(Integer.toString(transmission.ordinal()),
                    new Persisted(Arrays.stream(RelativeSide.values()).map(s->item.getDataType(s).ordinal()).toList(),item.isEjecting()));
        }
        for (var rf:SIDES) {
            var fields=new java.util.ArrayList<String>();
            for (var type:RESOURCES) {
                var c=config.getConfig(type);String resource=lower(type);
                if (c==null) { fields.add(resource+",,not_configurable,unknown,unknown,");continue; }
                var actual=c.getDataType(rf);
                var nativeSlot=c.getSlotInfo(actual);
                boolean enabled=c.isSideEnabled(rf);
                String in="blocked",out="blocked";
                if (enabled&&actual!=DataType.NONE) {
                    in=nativeSlot==null?"unknown":nativeSlot.canInput()?"allowed":"blocked";
                    out=nativeSlot==null?"unknown":nativeSlot.canOutput()?"allowed":"blocked";
                }
                var modes=String.join("~",c.getSupportedDataTypes().stream().map(MekSidesCases::lower).sorted().toList());
                fields.add(String.join(",",resource,lower(actual),enabled?"enabled":"disabled_by_machine",in,out,modes));
            }
            faces.add(lower(rf)+"="+rf.getDirection(front).getSerializedName()+"="+String.join("/",fields));
        }
        return new Snapshot(front.getSerializedName(),String.join(";",faces),Map.copyOf(persisted));
    }

    private static void verifyOriginal(Station station,BlockEntity tile,Snapshot s) {
        if (station==Station.TANK) return;
        var c=((ISideConfiguration)tile).getConfig();
        switch (station) {
            case ENRICH -> need(s.facing.equals("east")
                    && c.getConfig(TransmissionType.ITEM).getDataType(RelativeSide.LEFT)==DataType.INPUT
                    && c.getConfig(TransmissionType.ITEM).getDataType(RelativeSide.RIGHT)==DataType.OUTPUT
                    && c.getConfig(TransmissionType.ENERGY).getSlotInfo(RelativeSide.LEFT).canInput(),"mek_original_enrich");
            case SEPARATOR -> need(s.facing.equals("south")
                    && c.getConfig(TransmissionType.CHEMICAL).getDataType(RelativeSide.LEFT)==DataType.OUTPUT_1
                    && c.getConfig(TransmissionType.CHEMICAL).getDataType(RelativeSide.RIGHT)==DataType.OUTPUT_2
                    && c.getConfig(TransmissionType.FLUID).getDataType(RelativeSide.FRONT)==DataType.INPUT,"mek_original_separator");
            case SOLAR -> need(!c.getConfig(TransmissionType.CHEMICAL).isSideEnabled(RelativeSide.TOP)
                    && c.getConfig(TransmissionType.CHEMICAL).getDataType(RelativeSide.TOP)==DataType.NONE,"mek_original_disabled_top");
            default -> throw new IllegalStateException("mek_wrong_station");
        }
    }

    private static void checkWorld(ServerLevel l,ServerPlayer owner,NumenPlayer body) {
        need(l.getServer() instanceof IntegratedServer s && s.isSameThread() && !s.isPublished()
                && !s.getWorldData().isAllowCommands() && l.dimension().equals(ServerLevel.OVERWORLD)
                && owner!=null&&body!=null&&owner.serverLevel()==l&&body.serverLevel()==l
                && body.resolveOwnerPlayer()==owner&&body.isAlive(), "mek_wrong_world");
    }

    private static void same(Room room,ServerLevel l,NumenPlayer body) {
        var owner=body.resolveOwnerPlayer();checkWorld(l,owner,body);
        need(room.level==l&&room.body==body&&room.owner.equals(owner.getUUID()),"mek_wrong_principal");
    }
    private static byte[] policy(ServerLevel l) {
        Path file=l.getServer().getWorldPath(LevelResource.ROOT).resolve("serverconfig/worksite-observer.json");
        try(var in=Files.newInputStream(file,java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            var data=in.readNBytes(8193);need(data.length>0&&data.length<8193,"mek_wrong_policy");return data;
        } catch (IOException e) { throw new IllegalStateException("mek_wrong_policy"); }
    }
    private static String lower(Enum<?> e) { return e.name().toLowerCase(java.util.Locale.ROOT); }
    private static void need(boolean okay,String why) { if(!okay)throw new IllegalStateException(why); }
}
