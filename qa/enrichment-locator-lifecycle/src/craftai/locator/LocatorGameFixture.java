package craftai.locator;

import com.dwinovo.numen.agent.loop.ToolPort;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.agent.script.ScriptCall;
import com.dwinovo.numen.agent.tool.ScriptTool;
import com.dwinovo.numen.client.agent.ClientNumenLookup;
import com.dwinovo.numen.client.agent.ToolDispatcher;
import com.dwinovo.numen.entity.Companions;
import com.dwinovo.numen.entity.NumenPlayer;
import com.google.gson.Gson;
import longlong.worksite.LocatorNativeLifecycle;
import static longlong.worksite.LocatorNativeLifecycle.Status.*;
import mekanism.common.registries.MekanismBlocks;
import mekanism.common.tile.machine.TileEntityEnrichmentChamber;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

/** Independent keyless one-world fixture. All controller actions are scripted, no Lua/model. */
@Mod("craftai_locator_lua_lifecycle_acceptance")
public final class LocatorGameFixture {
    private static final Gson JSON=new Gson();
    private static final String BODY="LocatorLuaQA", API="workshop.enrichment_locator.";
    private static final Pattern FRAME=Pattern.compile("LOCATOR[|](current_recipe|unavailable)[|]([a-z0-9_:/.-]{0,100})[|]END");
    private record Ticket(String id,boolean direct,boolean positive,long samples,long tick,long queued) {}
    private record Receipt(Ticket ticket,String status,String input) {}
    private final String run=System.getProperty("craftai.live.run","");
    private final String world="locator-lua-"+run;
    private volatile boolean entered,closed,ack;
    private boolean stopped;
    private volatile UUID wanted;
    private String phase="world";
    private ServerLevel level;
    private UUID owner;
    private NumenPlayer companion;
    private Path game, trace, policy, permit;
    private final LocatorNativeLifecycle host;
    private BlockPos station;
    private long started, priorTick, disabledAt;
    private int step;
    private volatile Ticket task;
    private volatile Receipt completion;
    private Ticket dispatched;
    private ToolDispatcher dispatcher;

    public LocatorGameFixture() {
        need(run.matches("[a-f0-9]{16}") && "enrichment_locator_lifecycle".equals(System.getProperty("craftai.live.mode"))
                && Boolean.getBoolean("craftai.live.locator.explicit"));
        host=new LocatorNativeLifecycle(Path.of(System.getProperty("craftai.live.game","")),world);
        NeoForge.EVENT_BUS.addListener(this::client);
        NeoForge.EVENT_BUS.addListener(this::server);
    }

    private void client(ClientTickEvent.Post unused) {
        var mc=Minecraft.getInstance();
        try {
            if (closed) {
                if (!stopped) { stopped=true; mc.stop(); }
                return;
            }
            if (!entered && mc.screen instanceof TitleScreen) {
                game=Path.of(System.getProperty("craftai.live.game",""));
                need(game.isAbsolute() && game.equals(game.toRealPath()) && game.equals(mc.gameDirectory.toPath().toRealPath()));
                need("21.1.267".equals(FMLLoader.versionInfo().neoForgeVersion()) && ModList.get().isLoaded("mekanism"));
                var saves=game.resolve("saves");
                need(!Files.isSymbolicLink(saves));
                if (Files.exists(saves)) try (var entries=Files.list(saves)) { need(entries.findAny().isEmpty()); }
                trace=Files.createFile(game.resolve("locator-native-private.jsonl"));
                row("launch",Map.of("run",run,"world",world,"neo","21.1.267","models",0));
                var cfg=new LevelSettings(world,GameType.CREATIVE,false,Difficulty.PEACEFUL,false,
                        new GameRules(),WorldDataConfiguration.DEFAULT);
                started=System.nanoTime();
                entered=true;
                mc.createWorldOpenFlows().createFreshLevel(world,cfg,new WorldOptions(291217L,false,false),
                        a->a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                .value().createWorldDimensions(),mc.screen);
            }
            if (entered && !ack) {
                need(System.nanoTime()-started<120_000_000_000L);
                var id=wanted;
                if (id!=null && ClientNumenLookup.resolve(id)!=null) ack=true;
            }
            var next=task;
            if (next==null || !ack || completion!=null || closed) return;
            need(wanted!=null && ClientNumenLookup.resolve(wanted)!=null && System.nanoTime()-next.queued<15_000_000_000L);
            if (dispatched!=next) {
                dispatched=next;
                if (dispatcher==null)
                    dispatcher=new ToolDispatcher(wanted,()->ClientNumenLookup.resolve(wanted),(name,why)->fail("dispatcher"));
                var call=envelope(next);
                dispatcher.run(List.of(call),sink(next,call));
            }
            if (completion==null && !closed) dispatcher.tick();
        } catch (Throwable failure) { fail("client"); }
    }

    private void server(ServerTickEvent.Post event) {
        if (!entered || closed || !(event.getServer() instanceof IntegratedServer srv)) return;
        try {
            var save=srv.getWorldPath(LevelResource.ROOT).normalize();
            need(save.equals(game.resolve("saves").resolve(world)) && !srv.isPublished() && !srv.getWorldData().isAllowCommands());
            var players=srv.getPlayerList().getPlayers().stream().filter(x->!(x instanceof NumenPlayer)).toList();
            if (players.isEmpty() && companion==null) return;
            need(players.size()==1);
            var human=players.getFirst();
            var current=srv.overworld();
            need(human.gameMode.getGameModeForPlayer()==GameType.CREATIVE && human.serverLevel()==current);
            if (companion==null) {
                phase="summon";
                owner=human.getUUID(); level=current;
                companion=Companions.summon(srv,owner,BODY,level,Vec3.atBottomCenterOf(human.blockPosition()));
                need(companion!=null);
                wanted=companion.getUUID();
                row("summoned",Map.of("owner",owner,"companion",wanted));
                return;
            }
            need(level==current && human.getUUID().equals(owner) && wanted.equals(companion.getUUID())
                    && companion.isAlive() && companion.serverLevel()==level);
            if (!ack) return;
            long tick=level.getGameTime();
            if (tick<=priorTick) return;
            priorTick=tick;
            if (task!=null) {
                var ready=completion;
                if (ready==null) { need(System.nanoTime()-task.queued<15_000_000_000L); return; }
                var sent=task;
                need(ready.ticket==sent && tick>sent.tick);
                need((sent.positive && ready.status.equals("current_recipe") && ready.input.equals("minecraft:iron_ore"))
                        || (!sent.positive && ready.status.equals("unavailable") && ready.input.isEmpty()));
                var live=host.probe();
                need(live.nativeSamples()==sent.samples+(sent.positive?1:0));
                row(sent.id,Map.of("tick",tick,"lua_calls",1,"positive",sent.positive,"samples",live.nativeSamples(),
                        "lease",live.state().name(),"generation",live.generation()));
                task=null; completion=null; step++;
                return;
            }
            switch(step) {
                case 0 -> {
                    phase="stage";
                    station=human.blockPosition().offset(1,0,2);
                    need(level.hasChunkAt(station) && level.getBlockState(station).isAir());
                    need(level.setBlockAndUpdate(station,MekanismBlocks.ENRICHMENT_CHAMBER.get().defaultBlockState()));
                    need(level.getBlockEntity(station) instanceof TileEntityEnrichmentChamber);
                    var machine=(TileEntityEnrichmentChamber)level.getBlockEntity(station);
                    machine.getEnergyContainer().setEnergy(machine.getEnergyContainer().getMaxEnergy());
                    companion.getInventory().setItem(0,new ItemStack(Items.IRON_ORE));
                    policy=save.resolve("serverconfig/worksite-observer.json");
                    permit=policy.resolveSibling("enrichment-locator-host-v1");
                    Files.createDirectories(policy.getParent()); policy();
                    // This is the isolated owner's host-level opt-in. No Java direct enableLua call.
                    permit(world,wanted,1,18);
                    row("staged",Map.of("tick",tick));
                    step++;
                }
                case 1 -> {
                    if (host.probe().state()!=ACTIVE) return;
                    need(host.probe().generation()==1 && host.probe().nativeSamples()==0);
                    send("lua_read",true,true,tick);
                }
                case 2 -> send("lua_recall",false,true,tick);
                case 3 -> {
                    phase="withdraw";
                    Files.delete(permit);
                    disabledAt=tick;
                    step++;
                }
                case 4 -> {
                    if (host.probe().state()!=WITHDRAWN) return;
                    need(tick>disabledAt && host.probe().generation()==1 && host.probe().nativeSamples()==2);
                    send("lua_withdrawn",false,false,tick);
                }
                case 5 -> {
                    phase="stale";
                    permit(world,wanted,1,18); // this consumed generation must not silently renew
                    disabledAt=tick;
                    step++;
                }
                case 6 -> {
                    if (tick-disabledAt<2) return;
                    need(host.probe().state()==WITHDRAWN && host.probe().generation()==1);
                    send("lua_stale_grant",true,false,tick);
                }
                case 7 -> {
                    phase="rebind";
                    Files.delete(permit);
                    permit(world,wanted,2,8);
                    step++;
                }
                case 8 -> {
                    if (host.probe().state()!=ACTIVE) return;
                    need(host.probe().generation()==2);
                    send("lua_fresh_no_note",false,false,tick);
                }
                case 9 -> send("lua_fresh_read",true,true,tick);
                case 10 -> {
                    if (host.probe().state()!=EXPIRED) return;
                    need(host.probe().generation()==2 && host.probe().nativeSamples()==3 && Files.isRegularFile(permit));
                    send("lua_expired",false,false,tick);
                }
                case 11 -> {
                    phase="wrong_world";
                    Files.delete(permit);
                    permit(world.endsWith("0000000000000000")?"locator-lua-ffffffffffffffff":"locator-lua-0000000000000000",
                            wanted,3,18);
                    disabledAt=tick;
                    step++;
                }
                case 12 -> {
                    if (tick-disabledAt<2) return;
                    need(host.probe().state()==EXPIRED && host.probe().generation()==2);
                    send("lua_wrong_world_permit",true,false,tick);
                }
                case 13 -> {
                    phase="wrong_companion";
                    Files.delete(permit);
                    UUID stranger=new UUID(wanted.getMostSignificantBits()^1,wanted.getLeastSignificantBits());
                    permit(world,stranger,3,18);
                    disabledAt=tick;
                    step++;
                }
                case 14 -> {
                    if (tick-disabledAt<2) return;
                    need(host.probe().state()==EXPIRED && host.probe().generation()==2);
                    send("lua_wrong_body_permit",false,false,tick);
                }
                case 15 -> {
                    phase="save";
                    Files.delete(permit);
                    srv.saveEverything(true,true,true);
                    row("saved",Map.of("tick",tick,"owner",owner,"companion",wanted,"world",world,"models",0));
                    closed=true;
                }
                default -> throw new IllegalStateException("locator_stage");
            }
        } catch (Throwable failure) { fail("server"); }
    }

    private void permit(String permittedWorld,UUID body,long generation,int seconds) throws Exception {
        Files.writeString(permit,permittedWorld+" "+owner+" "+body+" "+generation+" "+seconds+"\n",StandardOpenOption.CREATE_NEW);
    }
    private void policy() throws Exception {
        var data=Map.of("isolated_fixture",true,"enabled",true,"owner",owner,"dimension","minecraft:overworld",
                "companions",List.of(wanted),"sites",List.of(Map.of("x",station.getX(),"y",station.getY(),"z",station.getZ(),
                        "kind","station","block","mekanism:enrichment_chamber")),"radius",6,"bag_ledger_enabled",true);
        Files.writeString(policy,JSON.toJson(data),StandardOpenOption.CREATE_NEW);
    }
    private void send(String id,boolean direct,boolean positive,long tick) {
        phase=id;
        task=new Ticket(id,direct,positive,host.probe().nativeSamples(),tick,System.nanoTime());
    }

    private String nativeApi(Ticket next) { return API+(next.direct?"read":"recall"); }

    private LlmToolCall envelope(Ticket next) {
        String args=next.direct?"("+station.getX()+","+station.getY()+","+station.getZ()+")":"()";
        String script="local r="+nativeApi(next)+args
                +" assert(r.observation==nil and r.x==nil)"
                +" if r.status=='current_recipe' then"
                +" assert(r.recipe=='mekanism:processing/iron/dust/from_ore' and r.consume==1 and r.output=='mekanism:dust_iron' and r.yield==2)"
                +" else assert(r.recipe=='' and r.input=='' and r.consume==-1 and r.output=='' and r.yield==-1) end"
                +" return 'LOCATOR|'..r.status..'|'..r.input..'|END'";
        // This is a literal SDK Lua envelope, not a provider call.
        return new LlmToolCall(next.id,new ScriptTool().name(),ScriptTool.args(script).toString());
    }

    private ToolPort.Sink sink(Ticket next,LlmToolCall expected) {
        return new ToolPort.Sink() {
            int starts,calls,ends,finishes,settles;
            Receipt got;
            void exact(LlmToolCall actual) { need(task==next && expected.equals(actual)); }
            @Override public void started(LlmToolCall actual) { exact(actual); need(++starts==1&&"lua".equals(actual.name())); }
            @Override public void called(LlmToolCall actual,ScriptCall.Called callee) {
                exact(actual); need(++calls==1 && nativeApi(next).equals(callee.function()));
            }
            @Override public void ended(LlmToolCall actual,ScriptCall.Ending ending,List<ScriptCall.Called> trace) {
                exact(actual); need(++ends==1 && ending!=null && trace.size()==1 && nativeApi(next).equals(trace.getFirst().function()));
            }
            @Override public void finished(LlmToolCall actual,String raw) {
                exact(actual); need(++finishes==1 && raw!=null && raw.length()<512);
                var frame=FRAME.matcher(raw);
                need(frame.find());
                got=new Receipt(next,frame.group(1),frame.group(2));
                need(!frame.find());
            }
            @Override public void settled() {
                need(task==next && ++settles==1 && starts==1 && calls==1 && ends==1 && finishes==1 && got!=null && completion==null);
                completion=got;
            }
        };
    }
    private synchronized void row(String event,Map<String,?> data) throws Exception {
        Files.writeString(trace,JSON.toJson(Map.of("event",event,"data",data))+"\n",
                StandardOpenOption.APPEND,LinkOption.NOFOLLOW_LINKS);
    }
    private synchronized void fail(String surface) {
        if (closed) return;
        try { if (trace!=null) row("failed",Map.of("surface",surface,"phase",phase)); } catch (Exception ignored) { }
        System.err.println("LOCATOR_FIXTURE_FAILED " + surface + " " + phase);
        closed=true;
    }
    private static void need(boolean ok) { if (!ok) throw new IllegalStateException("locator_native_gate"); }
}
