package craftai.wave.mekconfig;

import com.dwinovo.numen.agent.loop.ToolPort;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.agent.script.ScriptCall;
import com.dwinovo.numen.agent.tool.ScriptTool;
import com.dwinovo.numen.client.agent.ClientNumenLookup;
import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.pathing.body.Aim;
import com.dwinovo.numen.pathing.body.Crosshair;
import com.dwinovo.numen.pathing.world.Sight;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import mekanism.api.RelativeSide;
import mekanism.api.security.IBlockSecurityUtils;
import mekanism.common.item.ItemConfigurator;
import mekanism.common.lib.transmitter.TransmissionType;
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
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Test only: observes/caps ordinary MineAI clicks, never generates an interaction or writes machinery. */
public final class ConfiguratorCase {
    private static final String READ="workshop.mekanism_machine.sides", USE="numen.use.block";
    private static final String MARK="MEKCFG|item|right|north|output|input_output|END";
    private static final String STATION="mekanism:enrichment_chamber", TOOL="mekanism:configurator";
    private static final ConfiguratorCase[] ACTIVE={null}; // only the integrated server thread reads/writes this
    private static boolean listenerInstalled;
    private record NativeRow(List<DataType> modes,List<Boolean> enabled,boolean eject) {}
    private record NativeSnapshot(Direction front,Map<TransmissionType,NativeRow> resources) {}
    public record Result(String status,int luaReads,int luaUses,int nativeClicks,boolean actualCompanion,
                         String before,String observedAfter,boolean otherFiveUnchanged,boolean otherChannelsUnchanged) {}
    public record DeniedResult(String status,int luaReads,int luaUses,int nativeClicks,int mainDenied,int emptyOffhandDenied,boolean nativeDenied,boolean unchanged) {}
    public static final class Receipt {
        private final ConfiguratorCase forCase;
        private Receipt(ConfiguratorCase forCase) { this.forCase=forCase; }
    }

    private final ServerLevel level;
    private final NumenPlayer body;
    private final UUID owner;
    private final BlockPos at;
    private final Path authorization;
    private final byte[] scope;
    private final BlockEntity tile;
    private final NativeSnapshot before, after;
    private final long armed;
    private final Object epoch;
    private final ItemStack actorTool;
    private int accepted,deniedMain,deniedOff;
    private boolean unexpectedDenied;
    private boolean rejected,sealed,negativeArmed,negativeVerified;

    /** SafeSpawn is intentionally randomized; give only this fresh QA actor an exact normal floor tile. */
    public static void stageSeparatedCompanion(ServerLevel level,ServerPlayer owner,NumenPlayer body) {
        checkFixture(level,body,owner.blockPosition());
        var ownerCell=owner.blockPosition();
        var assigned=ownerCell.south();
        need(owner.serverLevel()==level && body.resolveOwnerPlayer()==owner
                && emptyFootprint(level,ownerCell)&&emptyFootprint(level,assigned)
                && level.hasChunkAt(ownerCell.south(2))&&level.getBlockState(ownerCell.south(2)).isAir(),
                "cfg_fixture_safe_footprints");
        var point=Vec3.atBottomCenterOf(assigned);
        var offset=point.subtract(body.position());
        var box=body.getBoundingBox().move(offset);
        need(level.noCollision(body,box)&&!box.intersects(owner.getBoundingBox()),"cfg_fixture_body_collision");
        body.teleportTo(point.x,point.y,point.z);
        need(body.blockPosition().equals(assigned)&&body.distanceToSqr(owner)>=0.75
                &&!body.getBoundingBox().intersects(owner.getBoundingBox()),"cfg_fixture_stand_separated");
    }

    private static boolean emptyFootprint(ServerLevel level,BlockPos at) {
        return level.hasChunkAt(at)&&level.hasChunkAt(at.above())&&level.hasChunkAt(at.below())
                &&level.getBlockState(at).isAir()&&level.getBlockState(at.above()).isAir()
                &&level.getBlockState(at.below()).isFaceSturdy(level,at.below(),Direction.UP);
    }

    private static void checkFixture(ServerLevel level,NumenPlayer body,BlockPos target) {
        var server=level.getServer();var nonce=System.getProperty("craftai.live.run","");
        var root=Path.of(System.getProperty("craftai.live.game","")).toAbsolutePath().normalize();
        need(Boolean.getBoolean("craftai.live.configurator")&&nonce.matches("[a-f0-9]{16}")
                &&server instanceof IntegratedServer s&&s.isSameThread()&&!s.isPublished()
                &&level.dimension().equals(ServerLevel.OVERWORLD)&&!s.getWorldData().isAllowCommands()
                &&s.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().equals(root.resolve("saves/craftai-wave-shared-"+nonce))
                &&body.serverLevel()==level&&level.hasChunkAt(target)&&level.hasChunkAt(target.above()),"cfg_wrong_fixture_mode");
    }

    // Intended after stock placement and writing fresh fixture scope, before taking the inventory baseline.
    // This is the original registered ITEM mode. No component, mode, NBT or machine state is set.
    public static void stageFixtureToolAndRoof(ServerLevel level,NumenPlayer body,BlockPos at) {
        checkFixture(level,body,at);
        need(body.blockPosition().equals(at.north())&&body.resolveOwnerPlayer().blockPosition().equals(at.north(2)),
                "cfg_fixture_stand_separated");
        need(BuiltInRegistries.BLOCK.getKey(level.getBlockState(at).getBlock()).toString().equals(STATION)
                &&level.getBlockState(at.above()).isAir()
                &&level.getBlockState(at.below()).isFaceSturdy(level,at.below(),Direction.UP),"cfg_fixture_geometry_invalid");
        // One inert vanilla cube in the disposable world closes UP before NORTH in Aim.use's native order.
        // No change to machine state, no synthetic hit, no player repositioning or selection override.
        need(level.setBlockAndUpdate(at.above(),Blocks.STONE.defaultBlockState()),"cfg_fixture_roof");
        var item=BuiltInRegistries.ITEM.get(ResourceLocation.parse(TOOL));
        need(item instanceof ItemConfigurator,"cfg_original_tool_missing");
        var stack=item.getDefaultInstance();
        need(itemMode(stack)&&body.getInventory().items.stream().noneMatch(v->v.is(item))
                &&body.getOffhandItem().isEmpty()&&body.getInventory().add(stack),"cfg_default_item_setup");
    }

    public ConfiguratorCase(ServerLevel level, ServerPlayer owner, NumenPlayer body,BlockPos at,Path authorization) {
        this.level=level;this.body=body;this.owner=owner.getUUID();this.at=at.immutable();
        this.authorization=authorization; scope=read(authorization);
        var loaded=level.hasChunkAt(at)?level.getBlockEntity(at):null;
        need(loaded instanceof ISideConfiguration,"cfg_no_common_config");
        tile=loaded;
        var allowed=JsonParser.parseString(new String(scope,StandardCharsets.UTF_8)).getAsJsonObject();
        var companions=allowed.getAsJsonArray("companions");
        var sites=allowed.getAsJsonArray("sites");
        need(allowed.get("enabled").getAsBoolean()&&allowed.get("isolated_fixture").getAsBoolean()
                &&allowed.get("owner").getAsString().equals(this.owner.toString())
                &&"minecraft:overworld".equals(allowed.get("dimension").getAsString())
                &&companions.size()==1&&companions.get(0).getAsString().equals(body.getUUID().toString())
                &&sites.size()==1,"cfg_scope_wrong_principal");
        var site=sites.get(0).getAsJsonObject();
        need("station".equals(site.get("kind").getAsString())&&STATION.equals(site.get("block").getAsString())
                &&site.get("x").getAsInt()==at.getX()&&site.get("y").getAsInt()==at.getY()
                &&site.get("z").getAsInt()==at.getZ(),"cfg_scope_wrong_station");
        sameAuthority();
        before=readNative();
        need(before.front==Direction.EAST&&RelativeSide.RIGHT.getDirection(before.front)==Direction.NORTH,
             "cfg_wrong_direction");
        var channels=((ISideConfiguration)tile).getConfig();var channel=channels.getConfig(TransmissionType.ITEM);
        need(channel!=null&&channel.isSideEnabled(RelativeSide.RIGHT)
                &&channel.getDataType(RelativeSide.RIGHT)==DataType.OUTPUT,"cfg_wrong_initial_mode");
        var next=Arrays.stream(DataType.values()).filter(t->t.ordinal()>DataType.OUTPUT.ordinal())
                .filter(channel.getSupportedDataTypes()::contains).findFirst().orElse(DataType.NONE);
        need(next==DataType.INPUT_OUTPUT,"cfg_not_one_native_step");
        after=onlyTarget(before);
        actorTool=body.getInventory().items.stream().filter(ConfiguratorCase::itemMode).findFirst().orElseThrow().copy();
        need(body.getInventory().items.stream().filter(ConfiguratorCase::itemMode).count()==1
                &&body.getOffhandItem().isEmpty()&&northVisible(),"cfg_target_or_item_not_ready");
        armed=level.getGameTime();
        epoch=level.getServer().getResourceManager();
        need(ACTIVE[0]==null,"cfg_already_active");
        if (!listenerInstalled) {
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, ConfiguratorCase::nativeClick);
            listenerInstalled=true;
        }
        ACTIVE[0]=this;
    }

    public LlmToolCall call() {
        need(ClientNumenLookup.resolve(body.getUUID())!=null,"cfg_client_companion_unbound");
        return wire();
    }

    private LlmToolCall wire() {
        var code="""
            local before=workshop.mekanism_machine.sides(%1$d,%2$d,%3$d)
            local function side(r,m)
              assert(r.status=='observed' and r.block=='mekanism:enrichment_chamber' and r.facing=='east')
              for _,f in ipairs(r.faces) do
                if f.relative=='right' then
                  assert(f.direction=='north')
                  for _,c in ipairs(f.channels) do
                    if c.resource=='item' then assert(c.mode==m and c.native_side=='enabled'); return end
                  end
                end
              end
              error('missing_exact_configurator_target')
            end
            side(before,'output')
            numen.use.block({x=%1$d,y=%2$d,z=%3$d},{item='mekanism:configurator',sneak=true})
            local after=workshop.mekanism_machine.sides(%1$d,%2$d,%3$d)
            side(after,'input_output')
            assert(after.tick>=before.tick)
            return '%4$s'
            """.formatted(at.getX(),at.getY(),at.getZ(),MARK);
        return new LlmToolCall("mek_configurator_companion",new ScriptTool().name(),ScriptTool.args(code).toString());
    }

    public ToolPort.Sink sink(Consumer<Receipt> receiver) {
        return capture(wire(),MARK,receiver);
    }

    private ToolPort.Sink capture(LlmToolCall exact,String marker,Consumer<Receipt> receiver) {
        var order=List.of(READ,USE,READ);
        return new ToolPort.Sink() {
            int start, count, end, finish, settled;
            private void matches(LlmToolCall total) { need(exact.equals(total),"cfg_wrong_lua_task"); }
            @Override public void started(LlmToolCall call) { matches(call);need(++start==1,"cfg_wrong_lua_start"); }
            @Override public void called(LlmToolCall call,ScriptCall.Called part) {
                matches(call);need(count<3&&order.get(count++).equals(part.function()),"cfg_wrong_lua_call_order");
            }
            @Override public void ended(LlmToolCall call,ScriptCall.Ending mark,List<ScriptCall.Called> trace) {
                matches(call);need(++end==1&&mark!=null&&trace.stream().map(ScriptCall.Called::function).toList().equals(order),
                     "cfg_wrong_lua_trace");
            }
            @Override public void finished(LlmToolCall call,String result) {
                matches(call);need(++finish==1&&result!=null&&result.length()<4096&&result.indexOf(marker)>=0
                        &&result.indexOf(marker)==result.lastIndexOf(marker),"cfg_wrong_lua_result");
            }
            @Override public void settled() {
                need(++settled==1&&start==1&&count==3&&end==1&&finish==1,"cfg_unsettled_lua");
                receiver.accept(new Receipt(ConfiguratorCase.this));
            }
        };
    }

    public Result verify(ServerLevel level,NumenPlayer body,Receipt receipt) {
        need(ACTIVE[0]==this&&this.level==level&&this.body==body&&receipt.forCase==this,"cfg_bad_ticket");
        // Seal before validating output. Later same-body click events remain denied until fixture exit.
        sealed=true;
        sameAuthority();
        need(accepted==1&&!rejected&&level.getGameTime()>armed&&level.getGameTime()-armed<600
                &&level.getServer().getResourceManager()==epoch&&readNative().equals(after),"cfg_native_did_not_change_only_target");
        var held=body.getMainHandItem();
        need(itemMode(held)&&ItemStack.matches(held,actorTool)&&body.getOffhandItem().isEmpty(),"cfg_tool_not_preserved");
        return new Result("companion_configurator_one_native_face",2,1,1,true,"output","input_output",true,true);
    }

    public void armDenied(ServerLevel level,NumenPlayer body) {
        need(ACTIVE[0]==this&&this.level==level&&this.body==body&&sealed&&accepted==1&&!rejected
                &&!negativeArmed&&readNative().equals(after)&&Arrays.equals(revokedScope(),read(authorization)),
                "cfg_revoked_guard_not_armed");
        negativeArmed=true;
    }

    private byte[] revokedScope() {
        // Compare parsed objects below; order of keys is not an authorization signal.
        var old=JsonParser.parseString(new String(scope,StandardCharsets.UTF_8)).getAsJsonObject();
        old.addProperty("enabled",false);
        var current=read(authorization);
        return old.equals(JsonParser.parseString(new String(current,StandardCharsets.UTF_8))) ? current : new byte[0];
    }

    private LlmToolCall deniedWire() {
        var code="""
            local before=workshop.mekanism_machine.sides(%1$d,%2$d,%3$d)
            assert(before.status=='unavailable' and before.tick==-1 and #before.faces==0)
            local ok,result=pcall(function()
              return numen.use.block({x=%1$d,y=%2$d,z=%3$d},{item='mekanism:configurator',sneak=true})
            end)
            local after=workshop.mekanism_machine.sides(%1$d,%2$d,%3$d)
            assert(after.status=='unavailable' and after.tick==-1 and #after.faces==0)
            return 'MEKCFG|revoked_use_refused|END'
            """.formatted(at.getX(),at.getY(),at.getZ());
        return new LlmToolCall("mek_configurator_revoked",new ScriptTool().name(),ScriptTool.args(code).toString());
    }

    public LlmToolCall callDenied() {
        need(ClientNumenLookup.resolve(body.getUUID())!=null,"cfg_client_companion_unbound");
        return deniedWire();
    }

    public ToolPort.Sink sinkDenied(Consumer<Receipt> receiver) {
        return capture(deniedWire(),"MEKCFG|revoked_use_refused|END",receiver);
    }

    public DeniedResult verifyDenied(ServerLevel level,NumenPlayer body,Receipt receipt) {
        need(ACTIVE[0]==this&&this.level==level&&this.body==body&&receipt.forCase==this&&negativeArmed
                &&deniedMain==1&&deniedOff==1&&!unexpectedDenied&&accepted==1
                &&Arrays.equals(revokedScope(),read(authorization))
                &&readNative().equals(after),"cfg_revoked_attempt_not_proved");
        negativeVerified=true;
        return new DeniedResult("revoked_no_change",2,1,0,1,1,true,true);
    }

    public List<Map<String,Object>> savedRows(ServerLevel level,NumenPlayer body) {
        need(this.level==level&&this.body==body&&negativeVerified&&readNative().equals(after),"cfg_changed_before_save");
        var combined=new java.util.LinkedHashMap<String,Object>();
        for (var pair:readNative().resources.entrySet()) {
            var n=pair.getKey().ordinal();
            combined.put("config"+n,pair.getValue().modes.stream().map(DataType::ordinal).toList());
            combined.put("eject"+n,pair.getValue().eject?1:0);
        }
        return List.of(Map.of("station","enrich","block",STATION,"pos",List.of(at.getX(),at.getY(),at.getZ()),
                                "native_config",combined));
    }

    private static void nativeClick(PlayerInteractEvent.RightClickBlock e) {
        var witness=ACTIVE[0];
        if (witness==null || e.getLevel().isClientSide() || e.getEntity()!=witness.body) return;
        if (witness.sealed) {
            e.setCancellationResult(InteractionResult.FAIL);
            e.setCanceled(true);
            try {
                if (witness.negativeArmed&&!witness.negativeVerified) {
                    boolean exact=witness.at.equals(e.getPos())&&Direction.NORTH==e.getFace()
                            &&witness.body.isShiftKeyDown()&&witness.northVisible()&&witness.nativeCrosshairNorth()
                            &&Arrays.equals(witness.revokedScope(),read(witness.authorization))
                            &&witness.level.getServer().getResourceManager()==witness.epoch
                            &&witness.readNative().equals(witness.after);
                    boolean authenticTool=itemMode(witness.body.getMainHandItem())
                            &&ItemStack.matches(witness.body.getMainHandItem(),witness.actorTool);
                    boolean main=e.getHand()==InteractionHand.MAIN_HAND
                            &&authenticTool&&ItemStack.matches(e.getItemStack(),witness.actorTool);
                    boolean emptyOff=e.getHand()==InteractionHand.OFF_HAND&&authenticTool
                            &&e.getItemStack().isEmpty()&&witness.body.getOffhandItem().isEmpty();
                    var step=denialStep(witness.deniedMain,witness.deniedOff,witness.unexpectedDenied,
                            exact,main,emptyOff);
                    if (step==1) witness.deniedMain++;
                    else if (step==2) witness.deniedOff++;
                    else witness.unexpectedDenied=true;
                }
            } catch (RuntimeException invalid) { witness.unexpectedDenied=true; }
            return;
        }
        boolean exact=false;
        try {
            witness.sameAuthority();
            exact=eligible(witness.accepted,witness.rejected||witness.sealed,witness.at.equals(e.getPos()),
                    Direction.NORTH==e.getFace(),e.getHand()==InteractionHand.MAIN_HAND,
                    witness.body.isShiftKeyDown(),itemMode(e.getItemStack())
                        &&ItemStack.matches(e.getItemStack(),witness.actorTool)&&witness.body.getOffhandItem().isEmpty(),
                    witness.northVisible()&&witness.nativeCrosshairNorth(),witness.before.equals(witness.readNative()),
                    witness.level.getServer().getResourceManager()==witness.epoch);
        } catch (RuntimeException denied) { /* leave the action denied without exposing its context */ }
        if (!exact) {
            witness.rejected=true;
            e.setCancellationResult(InteractionResult.FAIL);
            e.setCanceled(true);
            return;
        }
        witness.accepted++;
        // Do not set any event result. Normal MineAI, vanilla, NeoForge and Mekanism still decide.
    }

    /** Match the normal MineAI FAIL fallback, without allowing a second hand to mutate anything. */
    static int denialStep(int main,int off,boolean unexpected,boolean exact,boolean properMain,boolean emptyOff) {
        if (unexpected||!exact||properMain==emptyOff) return 0;
        if (main==0&&off==0&&properMain) return 1;
        if (main==1&&off==0&&emptyOff) return 2;
        return 0;
    }

    static boolean eligible(int accepted,boolean rejected,boolean target,boolean side,boolean main,boolean sneak,
                            boolean tool,boolean visible,boolean state,boolean version) {
        return accepted==0&&!rejected&&target&&side&&main&&sneak&&tool&&visible&&state&&version;
    }

    private void sameAuthority() {
        var player=body.resolveOwnerPlayer();
        var server=level.getServer();
        var savedRoot=Path.of(System.getProperty("craftai.live.game","")).toAbsolutePath().normalize();
        var nonce=System.getProperty("craftai.live.run","");
        need(server instanceof IntegratedServer integrated&&server.isSameThread()&&!integrated.isPublished()
                &&nonce.matches("[a-f0-9]{16}")&&Boolean.getBoolean("craftai.live.configurator")
                &&level.dimension().equals(ServerLevel.OVERWORLD)&&!server.getWorldData().isAllowCommands()
                &&server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().equals(savedRoot.resolve("saves/craftai-wave-shared-"+nonce))
                &&player!=null&&player.getUUID().equals(owner)&&player.serverLevel()==level&&body.serverLevel()==level
                &&player!=body&&!(player instanceof NumenPlayer)&&body.isAlive()&&!body.hasPermissions(2)
                &&player.blockPosition().equals(at.north(2))&&body.blockPosition().equals(at.north())
                &&!player.getBoundingBox().intersects(body.getBoundingBox())
                &&player.canInteractWithBlock(at,0)&&ownerBlockSight(player)
                &&level.hasChunkAt(at)&&level.getBlockEntity(at)==tile&&tile.getLevel()==level&&!tile.isRemoved()
                &&BuiltInRegistries.BLOCK.getKey(tile.getBlockState().getBlock()).toString().equals(STATION)
                &&authorization.equals(server.getWorldPath(LevelResource.ROOT).normalize().resolve("serverconfig/worksite-observer.json"))
                &&Arrays.equals(scope,read(authorization))&&level.mayInteract(player,at)&&level.mayInteract(body,at)
                &&IBlockSecurityUtils.INSTANCE.canAccess(owner,level,at,tile.getBlockState(),tile)
                &&IBlockSecurityUtils.INSTANCE.canAccess(body.getUUID(),level,at,tile.getBlockState(),tile),"cfg_scope_unavailable");
    }

    private boolean ownerBlockSight(ServerPlayer player) {
        var sight=Aim.use(player,at);
        return sight!=null&&sight.face()==Direction.NORTH&&sight.clear(Direction.NORTH);
    }

    private boolean nativeCrosshairNorth() {
        // Observes the untouched camera AFTER MineAI has aimed; this object is never used to trigger a click.
        var hit=Crosshair.on(body,at);
        return hit!=null&&hit.getDirection()==Direction.NORTH;
    }

    private boolean northVisible() {
        if (!body.canInteractWithBlock(at,0)
            || !level.getBlockState(at.above()).is(Blocks.STONE)
            || !level.getBlockState(at.below()).isFaceSturdy(level,at.below(),Direction.UP)) return false;
        var choice=Aim.use(body,at);
        if (choice==null||choice.face()!=Direction.NORTH||!choice.clear(Direction.NORTH)) return false;
        for (Direction other:Direction.values()) {
            if (other!=Direction.NORTH&&Sight.use(level,body.getEyePosition(),
                    body.blockInteractionRange(),at,other)!=null) return false;
        }
        var eye=body.getEyePosition();
        var delta=choice.point().subtract(eye);
        // Same pickable-entity predicate/limited corridor as Crosshair.pick; this only rules out a blocker
        // before native input has chosen its own camera. No look change and no replacement of its hit.
        return ProjectileUtil.getEntityHitResult(body,eye,choice.point(),
                body.getBoundingBox().expandTowards(delta).inflate(1),
                entity->!entity.isSpectator()&&entity.isPickable(),delta.lengthSqr())==null;
    }

    private static boolean itemMode(ItemStack stack) {
        return stack.getCount()==1&&stack.getItem() instanceof ItemConfigurator item
                &&BuiltInRegistries.ITEM.getKey(item).toString().equals(TOOL)
                &&item.getMode(stack)==ItemConfigurator.ConfiguratorMode.CONFIGURATE_ITEMS;
    }

    private NativeSnapshot readNative() {
        var nativeConfig=(ISideConfiguration)tile;
        var out=new EnumMap<TransmissionType,NativeRow>(TransmissionType.class);
        for (var transmission:nativeConfig.getConfig().getTransmissions()) {
            var c=nativeConfig.getConfig().getConfig(transmission);
            out.put(transmission,new NativeRow(Arrays.stream(RelativeSide.values()).map(c::getDataType).toList(),
                        Arrays.stream(RelativeSide.values()).map(c::isSideEnabled).toList(),c.isEjecting()));
        }
        return new NativeSnapshot(nativeConfig.getDirection(),Map.copyOf(out));
    }

    private static NativeSnapshot onlyTarget(NativeSnapshot original) {
        var result=new EnumMap<TransmissionType,NativeRow>(TransmissionType.class);
        result.putAll(original.resources);
        var item=result.get(TransmissionType.ITEM);
        var modes=new ArrayList<>(item.modes);
        modes.set(RelativeSide.RIGHT.ordinal(),DataType.INPUT_OUTPUT);
        result.put(TransmissionType.ITEM,new NativeRow(List.copyOf(modes),item.enabled,item.eject));
        return new NativeSnapshot(original.front,Map.copyOf(result));
    }

    private static byte[] read(Path file) {
        try (var in=Files.newInputStream(file)) {
            need(!Files.isSymbolicLink(file),"cfg_scope_link");
            var bytes=in.readNBytes(8193);
            need(bytes.length>0&&bytes.length<8193,"cfg_scope_size");
            return bytes;
        } catch (IOException failure) {throw new IllegalStateException("cfg_scope_missing");}
    }
    private static void need(boolean yes,String fixed) {if (!yes) throw new IllegalStateException(fixed);}
}
