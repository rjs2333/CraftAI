package craftai.locatorowner;

import longlong.worksite.OwnerApprovalInspection;

import com.dwinovo.numen.client.agent.ClientNumenLookup;
import com.dwinovo.numen.entity.Companions;
import com.dwinovo.numen.entity.NumenPlayer;
import mekanism.common.registries.MekanismBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.nio.file.*;
import java.nio.channels.FileChannel;
import java.util.function.BooleanSupplier;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.UUID;

/** Real input only: this witness never calls approve() or invoke a confirmation callback. */
@Mod("craftai_locator_owner_physical_acceptance")
public final class OwnerPhysicalFixture {
    private static final String BODY="LocOwnerQA";
    private final Path game=Path.of(System.getProperty("craftai.live.game","")).normalize();
    private final String run=System.getProperty("craftai.live.run","");
    private final Path rt=game.resolve("owner-physical-control");
    private final OwnerApprovalInspection host;
    // These are holders of the real immutable Access objects returned while live.
    // They are never overwritten by subsequent world authorization.
    private volatile BooleanSupplier firstAccess,middleAccess,lastAccess;
    private final java.util.Set<String> phaseSeen=new java.util.HashSet<>();
    private final java.util.Set<IntegratedServer> seen=Collections.newSetFromMap(new IdentityHashMap<>());
    private volatile int index;
    private volatile IntegratedServer server;
    private volatile BlockPos station;
    private volatile UUID owner,body;
    private volatile boolean opening,viewReady,canQuit,closing,stoppingSeen,stoppedSeen,failed,finished;
    private boolean closeReturned;
    private volatile int outcome;
    private long time;
    private int sequence,act;
    private boolean aim;

    public OwnerPhysicalFixture() {
        require(run.matches("[a-f0-9]{16}") && game.isAbsolute()
                && "enrichment_owner_physical".equals(System.getProperty("craftai.live.mode"))
                && Boolean.getBoolean("craftai.live.owner_physical.explicit"));
        host=new OwnerApprovalInspection();
        System.out.println("CRAFTAI_OWNER_R2_MOD_READY_STDOUT");
        System.out.flush();
        System.err.println("CRAFTAI_OWNER_R2_MOD_READY_STDERR");
        System.err.flush();
        mark("mod_ready");
        NeoForge.EVENT_BUS.addListener(this::client);
        NeoForge.EVENT_BUS.addListener(this::server);
        NeoForge.EVENT_BUS.addListener(this::stop);
        NeoForge.EVENT_BUS.addListener(this::stopped);
    }

    private String world() { return "locator-owner-"+(index==1?"b":"a")+"-"+run; }
    private Path save() { return game.resolve("saves").resolve(world()); }

    private void client(ClientTickEvent.Post ignored) {
        var mc=Minecraft.getInstance();
        try {
            if (failed || finished) { mc.stop(); return; }
            mark("client_tick");
            if (!opening && mc.screen instanceof TitleScreen) {
                require(game.equals(game.toRealPath()) && game.equals(mc.gameDirectory.toPath().toRealPath()));
                mark("title_ready");
                if (index==0) {
                    var saves=game.resolve("saves");
                    require(!Files.isSymbolicLink(saves));
                    if (Files.exists(saves)) try (var rows=Files.list(saves)) { require(rows.findAny().isEmpty()); }
                    Files.createDirectory(rt);
                    event("start a1");
                    var cfg=new LevelSettings(world(),GameType.CREATIVE,false,Difficulty.PEACEFUL,false,
                            new GameRules(),WorldDataConfiguration.DEFAULT);
                    opening=true;
                    time=System.nanoTime();
                    mark("world_requested");
                    mc.createWorldOpenFlows().createFreshLevel(world(),cfg,new WorldOptions(291217L,false,false),
                            a->a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                    .value().createWorldDimensions(),mc.screen);
                } else {
                    require(Files.isRegularFile(save().resolve("level.dat"),LinkOption.NOFOLLOW_LINKS));
                    opening=true;
                    time=System.nanoTime();
                    mark("world_requested");
                    mc.createWorldOpenFlows().openWorld(world(),()->fail("world_open"));
                }
                return;
            }
            if (!opening) return;
            require(System.nanoTime()-time<90_000_000_000L);
            if (closeReturned && stoppedSeen && mc.getSingleplayerServer()==null && mc.player==null
                    && mc.level==null && mc.screen instanceof TitleScreen) {
                if (index==0) cloneA();
                if (++index==3) { event("done"); finished=true; return; }
                opening=closing=stoppingSeen=stoppedSeen=closeReturned=canQuit=viewReady=aim=false;
                server=null;act=outcome=0;
                return;
            }
            if (closing) return; // Minecraft.disconnect renders/ticks with the saving screen.
            if (canQuit && mc.getSingleplayerServer()==server) {
                closeLocal(mc);
                return;
            }
            if (!viewReady || mc.player==null || body==null || mc.level==null
                    || ClientNumenLookup.resolve(body)==null) return;
            mark("client_body_online");
            if (act==0 || act==3 || act==6) {
                if (mc.screen!=null) return;
                if (!aim) {
                    Vec3 d=Vec3.atCenterOf(station).subtract(mc.player.getEyePosition());
                    mc.player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));
                    mc.player.setXRot((float)Math.toDegrees(Math.atan2(-d.y,Math.hypot(d.x,d.z))));
                    aim=true;
                    mark("aim_seeded");
                    return;
                }
                if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType()!=HitResult.Type.BLOCK
                        || !station.equals(hit.getBlockPos())) return;
                mark("target_in_crosshair");
                eventInput("key");
                act++;
                return;
            }
            if (act==1 || act==4 || act==7) {
                if (!(mc.screen instanceof ConfirmScreen screen)) return;
                require(screen.getTitle().equals(Component.literal("只读授权这台富集室？")));
                mark("dialog_visible");
                if (act==1 && index==0) eventInput("escape");
                else {
                    boolean no=act==4 && index==0;
                    var expected=no?CommonComponents.GUI_NO:CommonComponents.GUI_YES;
                    var button=screen.children().stream().filter(AbstractWidget.class::isInstance)
                            .map(AbstractWidget.class::cast).filter(w->w.getMessage().equals(expected)).findFirst().orElseThrow();
                    int x=(int)((button.getX()+button.getWidth()/2.0)*mc.getWindow().getGuiScale());
                    int y=(int)((button.getY()+button.getHeight()/2.0)*mc.getWindow().getGuiScale());
                    eventInput("click "+x+" "+y);
                }
                if (index!=0) act=8;
                else act++;
                return;
            }
            if (mc.screen!=null) return;
            if ((act==2 || act==5) && index==0 && outcome==0)
                outcome=(act==2?1:2); // server independently verifies no binding before the next input
            if (act==2 && outcome==10) { act=3; outcome=0; }
            if (act==5 && outcome==20) { act=6; outcome=0; }
            if (act==8 && outcome==0) outcome=3;
        } catch (Exception bad) { fail("client_gate"); }
    }

    private void server(ServerTickEvent.Post e) {
        if (!opening || stoppingSeen || failed || !(e.getServer() instanceof IntegratedServer s)) return;
        try {
            require(!s.isPublished() && !s.getWorldData().isAllowCommands()
                    && save().equals(s.getWorldPath(LevelResource.ROOT).normalize()));
            if (server==null) {
                require(seen.add(s));
                require(!host.holdsBinding() && (lastAccess==null || !lastAccess.getAsBoolean()));
                server=s;
                mark("server_online");
            }
            require(server==s);
            var level=s.overworld();
            var humans=s.getPlayerList().getPlayers().stream().filter(p->!(p instanceof NumenPlayer)).toList();
            if (humans.isEmpty() || canQuit) return;
            require(humans.size()==1);
            ServerPlayer human=humans.getFirst();
            require(human.serverLevel()==level && s.isSingleplayerOwner(human.getGameProfile()));
            mark("human_online");
            if (owner==null) owner=human.getUUID();
            require(owner.equals(human.getUUID()));
            if (body==null) {
                require(index==0 && station==null);
                var n=Companions.summon(s,owner,BODY,level,Vec3.atBottomCenterOf(human.blockPosition()));
                require(n!=null);
                body=n.getUUID();
                station=human.blockPosition().offset(1,0,3);
                require(level.hasChunkAt(station) && level.getBlockState(station).isAir());
                require(level.setBlockAndUpdate(station,MekanismBlocks.ENRICHMENT_CHAMBER.get().defaultBlockState()));
                var other=station.east();
                require(level.getBlockState(other).isAir() && level.setBlockAndUpdate(other,
                            MekanismBlocks.ENRICHMENT_CHAMBER.get().defaultBlockState()));
                mark("station_staged");
                return;
            }
            // No stand-in: B and A2 must load the saved body with the exact same UUID.
            if (!(s.getPlayerList().getPlayer(body) instanceof NumenPlayer companion)) return;
            require(companion.resolveOwnerPlayer()==human && companion.serverLevel()==level && companion.isAlive());
            mark("native_body_online");
            if (!viewReady) {
                require(host.exactStation(human,companion,level)==null && !host.holdsBinding());
                event("without_owner "+index);
                mark("no_scope_verified");
                if (index==2) {
                    deniedEarlierAccess();
                    event("a2_two_prior_leases_closed");
                }
                viewReady=true;
            }
            if (outcome==1 || outcome==2) {
                require(host.exactStation(human,companion,level)==null && !host.holdsBinding());
                event(outcome==1?"closed_no_scope":"cancel_no_scope");
                outcome*=10;
            } else if (outcome==3) {
                var granted=host.exactStation(human,companion,level);
                if (granted==null) return;
                require(granted.equals(station) && !granted.equals(station.east()) && host.holdsBinding());
                lastAccess=host.capture();
                require(lastAccess.getAsBoolean());
                if (index==0) {
                    require(firstAccess==null && middleAccess==null);
                    firstAccess=lastAccess;
                } else if (index==1) {
                    require(firstAccess!=null && middleAccess==null && firstAccess!=lastAccess
                            && !firstAccess.getAsBoolean());
                    middleAccess=lastAccess;
                } else {
                    require(lastAccess!=firstAccess && lastAccess!=middleAccess);
                    deniedEarlierAccess();
                    event("a2_prior_leases_still_closed");
                }
                require(s.saveEverything(true,true,true));
                event("explicit_live "+index);
                mark("fresh_scope_verified");
                canQuit=true;
            }
        } catch (Exception bad) { fail("server_gate"); }
    }

    private void deniedEarlierAccess() {
        require(firstAccess!=null && middleAccess!=null && firstAccess!=middleAccess);
        // Evaluate both before requiring a success boolean (no short-circuit that might avoid B).
        boolean reachableA1=firstAccess.getAsBoolean();
        boolean reachableB=middleAccess.getAsBoolean();
        require(!reachableA1 && !reachableB);
    }

    private void closeLocal(Minecraft mc) throws Exception {
        var exact=server;
        var local=mc.level;
        var listener=mc.getConnection();
        require(exact!=null && mc.getSingleplayerServer()==exact && !exact.isPublished() && mc.isLocalServer()
                && local!=null && listener!=null && mc.player!=null && mc.player.level()==local
                && mc.player.connection==listener);
        closing=true;
        event("client_close_started "+index);
        mark("client_close_started");
        // The pinned vanilla PauseScreen order matters: close the local transport to trigger owner
        // logout/halt before Minecraft.disconnect waits for the integrated server thread to exit.
        local.disconnect();
        mark("local_disconnect_returned");
        mc.disconnect(new GenericMessageScreen(Component.translatable("menu.savingLevel")));
        require(exact.isShutdown() && stoppingSeen && stoppedSeen && mc.getSingleplayerServer()==null
                && mc.level==null && mc.player==null);
        mc.setScreen(new TitleScreen());
        event("client_close_returned "+index);
        mark("client_close_returned");
        closeReturned=true;
    }

    private void stop(ServerStoppingEvent e) {
        if (e.getServer()!=server || failed) return;
        try {
            require(canQuit && closing && !stoppingSeen && !host.holdsBinding()
                    && lastAccess!=null && !lastAccess.getAsBoolean() && seen.size()==index+1);
            event("native_stop_closed "+index);
            mark("scope_closed");
            stoppingSeen=true;
        } catch (Exception bad) { fail("stop_gate"); }
    }

    private void stopped(ServerStoppedEvent e) {
        if (e.getServer()!=server || failed) return;
        try {
            require(closing && stoppingSeen && !stoppedSeen && !host.holdsBinding()
                    && lastAccess!=null && !lastAccess.getAsBoolean());
            event("native_server_stopped "+index);
            mark("server_stopped");
            stoppedSeen=true;
        } catch (Exception bad) { fail("stopped_gate"); }
    }

    private void cloneA() throws Exception {
        var origin=save();
        var target=game.resolve("saves").resolve("locator-owner-b-"+run);
        require(!Files.exists(target,LinkOption.NOFOLLOW_LINKS));
        try (var channel=FileChannel.open(origin.resolve("session.lock"),StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
                var lock=channel.tryLock(); var stream=Files.walk(origin)) {
            require(lock!=null);
            mark("a1_lock_acquired");
            for (var path:stream.toList()) {
                require(!Files.isSymbolicLink(path));
                var next=target.resolve(origin.relativize(path));
                if (Files.isDirectory(path)) Files.createDirectory(next);
                else if (!"session.lock".equals(path.getFileName().toString())) {
                    require(Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS));
                    Files.copy(path,next);
                }
            }
        }
        event("b_clone_after_a1_lock");
        mark("b_clone_ready");
    }
    /** Best-effort diagnosis, never an admission or success authority. All callers use fixed labels. */
    private synchronized void mark(String phase) {
        String row=index+" "+phase;
        if (!phaseSeen.add(row)) return;
        try {
            Files.writeString(game.resolve("owner-physical-phase.private"),row+"\n",
                    StandardOpenOption.CREATE,StandardOpenOption.APPEND,LinkOption.NOFOLLOW_LINKS);
        } catch (Exception ignored) { }
    }
    private synchronized void event(String msg) throws Exception {
        Files.writeString(rt.resolve("evidence.txt"),msg+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND,LinkOption.NOFOLLOW_LINKS);
    }
    private void eventInput(String action) throws Exception {
        String request=(++sequence)+" "+action+"\n";
        var tmp=rt.resolve("key.tmp");
        Files.writeString(tmp,request,StandardOpenOption.CREATE_NEW);
        Files.move(tmp,rt.resolve("key.request"),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
    }
    private synchronized void fail(String code) {
        if (!failed) { failed=true; System.err.println("OWNER_PHYSICAL_FAILED "+code); }
    }
    private static void require(boolean ok) { if (!ok) throw new IllegalStateException("owner_physical_gate"); }
}
