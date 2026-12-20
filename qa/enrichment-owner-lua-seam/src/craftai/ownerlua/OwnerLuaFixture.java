package craftai.ownerlua;

import com.dwinovo.numen.agent.loop.ToolPort;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.agent.script.ScriptCall;
import com.dwinovo.numen.agent.tool.ScriptTool;
import com.dwinovo.numen.client.agent.ClientNumenLookup;
import com.dwinovo.numen.client.agent.ToolDispatcher;
import com.dwinovo.numen.entity.Companions;
import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.pathing.world.Sight;
import com.google.gson.Gson;
import longlong.worksite.OwnerLuaInspection;
import mekanism.api.security.IBlockSecurityUtils;
import mekanism.common.registries.MekanismBlocks;
import mekanism.common.tile.machine.TileEntityEnrichmentChamber;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

/** One new world. The fixture cannot approve, enable a lease, or call the confirm callback. */
@Mod("craftai_locator_owner_lua_acceptance")
public final class OwnerLuaFixture {
    private static final Gson JSON=new Gson();
    private static final String BODY="LocOwnerQA", API="workshop.enrichment_locator.";
    private static final Pattern REPLY=Pattern.compile("LOCATOR[|](current_recipe|unavailable)[|]END");
    private record Ticket(String id,boolean direct,boolean expected,boolean wrongSite,long tick,long queued) {}
    private record Receipt(Ticket ticket,boolean current) {}

    private final String run=System.getProperty("craftai.live.run","");
    private final String world="locator-owner-lua-"+run;
    private final Path game=Path.of(System.getProperty("craftai.live.game","")).normalize();
    private final Path control=game.resolve("owner-lua-control");
    private final OwnerLuaInspection host;

    private volatile IntegratedServer server;
    private volatile BlockPos station;
    private volatile UUID body,owner;
    private NumenPlayer stagedBody;
    private TileEntityEnrichmentChamber stagedOther;
    private Pose pose;
    private Vec3 confirmedFeet,confirmedEye;
    private int stablePoseTicks;
    private volatile boolean poseLocked;
    private volatile boolean opened,staged,ack,cancelledUI,wantApprove,wantWithdraw,canClose,closing,stopping,stopped,finished,failed;
    private volatile Ticket pending;
    private volatile Receipt receipt;
    private int ui,sequence,step;
    private String priorBinding="none",priorApproval="none";
    private ConfirmScreen approvalScreen;
    private AbstractWidget approvalButton;
    private volatile boolean confirmationKeyObserved;
    private long start, priorTick;
    private Ticket dispatched;
    private ToolDispatcher dispatcher;
    private boolean aim;

    public OwnerLuaFixture() {
        need(run.matches("[a-f0-9]{16}") && game.isAbsolute()
             && "enrichment_owner_lua_seam".equals(System.getProperty("craftai.live.mode"))
             && Boolean.getBoolean("craftai.live.owner_lua_seam.explicit")
             && Boolean.getBoolean("craftai.live.owner_lua_pose.explicit"));
        host=new OwnerLuaInspection();
        mark("game","mod_ready");
        NeoForge.EVENT_BUS.addListener(this::client);
        NeoForge.EVENT_BUS.addListener(this::confirmKey);
        NeoForge.EVENT_BUS.addListener(this::confirmPointer);
        NeoForge.EVENT_BUS.addListener(this::server);
        NeoForge.EVENT_BUS.addListener(this::stopping);
        NeoForge.EVENT_BUS.addListener(this::stopped);
    }

    private Path save(){ return game.resolve("saves").resolve(world); }

    private void client(ClientTickEvent.Post ignored) {
        var mc=Minecraft.getInstance();
        try {
            if (finished || failed) { mc.stop(); return; }
            if (!opened && mc.screen instanceof TitleScreen) {
                need(game.equals(game.toRealPath()) && game.equals(mc.gameDirectory.toPath().toRealPath()));
                var saves=game.resolve("saves");
                need(!Files.isSymbolicLink(saves));
                if (Files.exists(saves)) try (var s=Files.list(saves)){ need(s.findAny().isEmpty()); }
                Files.createDirectory(control);
                row("launch",Map.of("world",world,"models",0));
                opened=true;
                start=System.nanoTime();
                var cfg=new LevelSettings(world,GameType.CREATIVE,false,Difficulty.PEACEFUL,false,
                        new GameRules(),WorldDataConfiguration.DEFAULT);
                mark("game","world_requested");
                mc.createWorldOpenFlows().createFreshLevel(world,cfg,new WorldOptions(291217L,false,false),
                        a->a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                .value().createWorldDimensions(),mc.screen);
                return;
            }
            if (!opened || closing) return;
            observeApproval();
            if (System.nanoTime()-start>=125_000_000_000L) { fail("client_initial_deadline"); return; }
            if (canClose) { closeLocal(mc); return; }
            if (!staged || mc.player==null || mc.level==null || body==null || ClientNumenLookup.resolve(body)==null) return;
            if (!ack) mark("ui","body_client_ack");
            ack=true;
            if ((ui==0 || (ui==3 && wantApprove)) && mc.screen==null) {
                if (!aim) {
                    Vec3 d=Vec3.atCenterOf(station).subtract(mc.player.getEyePosition());
                    mc.player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));
                    mc.player.setXRot((float)Math.toDegrees(Math.atan2(-d.y,Math.hypot(d.x,d.z))));
                    aim=true;
                    return;
                }
                if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType()!=HitResult.Type.BLOCK
                        || !station.equals(hit.getBlockPos())) return;
                input("key");
                ui++;
                return;
            }
            if ((ui==1 || ui==4) && mc.screen instanceof ConfirmScreen confirm) {
                need(confirm.getTitle().equals(Component.literal("只读授权这台富集室？")));
                if (ui==1) {
                    mark("ui","cancel_dialog_seen");
                    input("escape");
                    ui=2;
                } else {
                    mark("ui","confirm_dialog_seen");
                    approvalScreen=confirm;
                    approvalButton=confirm.children().stream().filter(AbstractWidget.class::isInstance)
                            .map(AbstractWidget.class::cast).filter(x->x.getMessage().equals(CommonComponents.GUI_YES))
                            .findFirst().orElseThrow();
                    ui=5;
                    if (isFocusedYes(confirm)) queueApprovalKey();
                    else { input("tab"); mark("ui","focus_input_requested"); }
                }
                return;
            }
            if (ui==5) {
                if (mc.screen!=approvalScreen) { fail("confirmation_focus_lost"); return; }
                if (isFocusedYes(approvalScreen)) queueApprovalKey();
                return;
            }
            if (ui==2 && mc.screen==null) { mark("ui","cancelled_gui"); cancelledUI=true; ui=3; }
            if (ui==6 && wantWithdraw && mc.screen==null) { input("withdraw"); mark("ui","withdrawal_input_requested"); ui=7; }

            var next=pending;
            if (next==null || receipt!=null || mc.screen!=null) return;
            if (System.nanoTime()-next.queued>=15_000_000_000L) { fail("client_request_deadline"); return; }
            if (dispatched!=next) {
                dispatched=next;
                if (dispatcher==null)
                    dispatcher=new ToolDispatcher(body,()->ClientNumenLookup.resolve(body),(name,why)->fail("dispatcher"));
                var call=envelope(next);
                dispatcher.run(List.of(call),sink(next,call));
            }
            if (receipt==null && !failed) dispatcher.tick();
        } catch (Exception ex) { fail("client"); }
    }

    private void observeApproval() {
        var approval=host.approvalPhase();
        if (!approval.equals(priorApproval)) { priorApproval=approval; mark("approval",approval); }
    }

    private boolean isFocusedYes(ConfirmScreen confirm) {
        return confirm!=null && confirm==approvalScreen && approvalButton!=null && approvalButton.active
                && approvalButton.visible && approvalButton.getMessage().equals(CommonComponents.GUI_YES)
                && confirm.getFocused()==approvalButton;
    }

    private void queueApprovalKey() throws Exception {
        if (!Minecraft.getInstance().isWindowActive()) { fail("confirmation_focus_lost"); return; }
        mark("ui","yes_focus_verified");
        input("accept");
        mark("ui","approve_input_requested");
        ui=6;
    }

    // QA-only: match production LocatorOwnerInput.Loaded exactly; there is no new production API.
    private record FixtureLoaded(ServerLevel level) implements BlockGetter {
        boolean present(BlockPos p) {
            return !level.isOutsideBuildHeight(p) && level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4)!=null;
        }
        @Override public BlockEntity getBlockEntity(BlockPos p){ return null; }
        @Override public BlockState getBlockState(BlockPos p){ return present(p)?level.getBlockState(p):Blocks.BARRIER.defaultBlockState(); }
        @Override public FluidState getFluidState(BlockPos p){ return present(p)?level.getFluidState(p):Fluids.EMPTY.defaultFluidState(); }
        @Override public int getHeight(){ return level.getHeight(); }
        @Override public int getMinBuildHeight(){ return level.getMinBuildHeight(); }
    }

    private static boolean testFixtureVisible(FixtureLoaded view,Vec3 eye,BlockPos point) {
        for (var face:Sight.faces(view,eye,point))
            if (Sight.trace(view,eye,face,point).clear(null)) return true;
        return false;
    }

    private boolean otherReady(ServerLevel level,net.minecraft.server.level.ServerPlayer human,NumenPlayer friend,BlockPos other) {
        var view=new FixtureLoaded(level);
        if (!view.present(other) || !level.getWorldBorder().isWithinBounds(other)
                || !level.mayInteract(human,other) || !level.mayInteract(friend,other)) return false;
        Vec3 ownerEye=human.getEyePosition(),companionEye=friend.getEyePosition();
        if (!Pose.otherInRange(ownerEye,companionEye,other) || !testFixtureVisible(view,ownerEye,other)
                || !testFixtureVisible(view,companionEye,other)) return false;
        var tile=level.getBlockEntity(other);
        if (tile!=stagedOther || tile==null || tile.isRemoved() || tile.getLevel()!=level
                || !other.equals(tile.getBlockPos()) || tile.getClass()!=TileEntityEnrichmentChamber.class) return false;
        var state=level.getBlockState(other);
        if (state.getBlock()!=MekanismBlocks.ENRICHMENT_CHAMBER.get()
                || !IBlockSecurityUtils.INSTANCE.canAccess(owner,level,other,state,stagedOther)
                || !IBlockSecurityUtils.INSTANCE.canAccess(body,level,other,state,stagedOther)) return false;
        return stagedOther.getEnergyContainer().getEnergy()>0;
    }

    static final class Pose {
        static final int STABLE_TICKS=4;
        static final double RANGE=5.0, STAGING_MARGIN=3.75, MOVE_LIMIT=0.0625;
        final Vec3 center,farControl,stand;
        Pose(BlockPos tile,Vec3 stand) {
            this.center=Vec3.atCenterOf(tile);
            this.farControl=Vec3.atCenterOf(tile.offset(0,0,8)); // Geometry control, not a real machine or a permit.
            this.stand=stand;
        }
        static BlockPos standAt(BlockPos tile){ return tile.offset(1,0,-2); }
        static boolean otherInRange(Vec3 ownerEye,Vec3 companionEye,BlockPos other) {
            var center=Vec3.atCenterOf(other);
            return ownerEye.distanceToSqr(center)<=4.5*4.5 && companionEye.distanceToSqr(center)<=4.5*4.5;
        }
        static boolean matches(Vec3 before,Vec3 now) {
            return before.distanceToSqr(now)<=MOVE_LIMIT*MOVE_LIMIT;
        }
        boolean inStand(Vec3 ownerEye,Vec3 feet,Vec3 eye) {
            return matches(stand,feet) && ownerEye.distanceToSqr(center)<=4.5*4.5
                    && eye.distanceToSqr(center)<=STAGING_MARGIN*STAGING_MARGIN
                    && eye.distanceToSqr(farControl)>RANGE*RANGE;
        }
        boolean matchesLive(Vec3 ownerEye,Vec3 feet,Vec3 eye,Vec3 initialFeet,Vec3 initialEye) {
            return inStand(ownerEye,feet,eye) && matches(initialFeet,feet) && matches(initialEye,eye);
        }
    }

    static final class ConfirmKeys {
        static boolean secondConfirm(int phase){ return phase>=4 && phase<=6; }
        static boolean intercepted(int phase,int key) {
            // The exact locked .267 CommonInputs.selected includes all three.
            return secondConfirm(phase) && (key==32 || key==257 || key==335);
        }
        static boolean allowed(int phase,int key,boolean activeWindow,boolean exactScreen,
                               boolean exactYes,boolean alreadyAccepted) {
            return phase==6 && key==257 && activeWindow && exactScreen && exactYes && !alreadyAccepted;
        }
    }

    private void confirmKey(ScreenEvent.KeyPressed.Pre e) {
        int key=e.getKeyCode();
        if (!ConfirmKeys.intercepted(ui,key)) return;
        var mc=Minecraft.getInstance();
        boolean same=poseLocked && mc.screen==approvalScreen && e.getScreen()==approvalScreen;
        // These are test-only guards. Never invoke setFocused, onPress, or the callback.
        if (!ConfirmKeys.allowed(ui,key,mc.isWindowActive(),same,isFocusedYes(approvalScreen),confirmationKeyObserved)) {
            e.setCanceled(true);
            if (!confirmationKeyObserved)
                fail(ui!=6 || key!=257?"confirmation_key_unexpected":"confirmation_focus_lost");
            return;
        }
        mark("ui","approve_key_received");
        confirmationKeyObserved=true;
    }

    private void confirmPointer(ScreenEvent.MouseButtonPressed.Pre e) {
        if (!ConfirmKeys.secondConfirm(ui)) return;
        e.setCanceled(true);
        if (!confirmationKeyObserved) fail("confirmation_pointer_unexpected");
    }

    private void server(ServerTickEvent.Post event) {
        if (!opened || closing || failed || !(event.getServer() instanceof IntegratedServer s)) return;
        try {
            need(!s.isPublished() && !s.getWorldData().isAllowCommands() && save().equals(s.getWorldPath(LevelResource.ROOT).normalize()));
            if (server==null) { server=s; mark("game","integrated_seen"); }
            need(server==s);
            var level=s.overworld();
            var humans=s.getPlayerList().getPlayers().stream().filter(x->!(x instanceof NumenPlayer)).toList();
            if (humans.isEmpty() || canClose) return;
            need(humans.size()==1);
            var human=humans.getFirst();
            need(human.serverLevel()==level && s.isSingleplayerOwner(human.getGameProfile())
                    && human.gameMode.getGameModeForPlayer()==GameType.CREATIVE);
            if (!staged) {
                owner=human.getUUID();
                var friend=Companions.summon(s,owner,BODY,level,Vec3.atBottomCenterOf(human.blockPosition()));
                need(friend!=null);
                body=friend.getUUID();
                station=human.blockPosition().offset(1,0,3);
                need(level.hasChunkAt(station) && level.getBlockState(station).isAir()
                        && level.setBlockAndUpdate(station,MekanismBlocks.ENRICHMENT_CHAMBER.get().defaultBlockState())
                        && level.getBlockEntity(station) instanceof TileEntityEnrichmentChamber);
                var other=station.east();
                need(level.getBlockState(other).isAir()
                        && level.setBlockAndUpdate(other,MekanismBlocks.ENRICHMENT_CHAMBER.get().defaultBlockState()));
                for (var point:List.of(station,other)) {
                    need(level.getBlockEntity(point) instanceof TileEntityEnrichmentChamber);
                    var tile=(TileEntityEnrichmentChamber)level.getBlockEntity(point);
                    tile.getEnergyContainer().setEnergy(tile.getEnergyContainer().getMaxEnergy());
                }
                stagedOther=(TileEntityEnrichmentChamber)level.getBlockEntity(other);
                // Native setup only: Companions.summon uses SafeSpawn random offsets, not the requested point.
                // Physical positioning happens once before staged/ack, any input, any Lua or any grant.
                var stand=Pose.standAt(station);
                need(s.getPlayerList().getPlayer(body)==friend && friend.serverLevel()==level
                        && human.blockPosition().distSqr(stand)>1 && level.hasChunkAt(stand)
                        && level.getBlockState(stand).isAir() && level.getBlockState(stand.above()).isAir()
                        && level.getBlockState(stand.below()).isFaceSturdy(level,stand.below(),Direction.UP)
                        && !host.bound() && host.reads()==0);
                var feet=Vec3.atBottomCenterOf(stand);
                friend.teleportTo(feet.x,feet.y,feet.z);
                need(Pose.matches(feet,friend.position()));
                stagedBody=friend;
                pose=new Pose(station,feet);
                friend.getInventory().setItem(0,new ItemStack(Items.IRON_ORE));
                row("staged",Map.of("owner",owner,"body",body));
                mark("game","body_staged");
                staged=true;
                return;
            }
            if (!ack) return;
            need(s.getPlayerList().getPlayer(body)==stagedBody && stagedBody.isAlive() && !stagedBody.isRemoved());
            var friend=stagedBody;
            need(owner.equals(human.getUUID()) && friend.resolveOwnerPlayer()==human && friend.serverLevel()==level);
            long tick=level.getGameTime();
            if (tick<=priorTick) return;
            priorTick=tick;
            if (poseLocked && step<=4 &&
                    !pose.matchesLive(human.getEyePosition(),friend.position(),friend.getEyePosition(),confirmedFeet,confirmedEye)) {
                fail("fixture_pose_moved");
                return;
            }
            var binding=host.bindingPhase();
            if (!binding.equals(priorBinding)) { priorBinding=binding; mark("binding",binding); }
            var next=pending;
            if (next!=null) {
                if (receipt==null) {
                    if (System.nanoTime()-next.queued>=15_000_000_000L) fail("server_request_deadline");
                    return;
                }
                need(receipt.ticket==next && receipt.current==next.expected && tick>next.tick);
                long expected=step==0?0:step==1?1:2;
                boolean authorized=step>=1 && step<=3;
                if (host.bound()!=authorized || host.reads()!=expected || host.withdrawals()!=(step==4?1:0)) {
                    fail("native_counters");
                    return;
                }
                row(next.id,Map.of("tick",tick,"current",receipt.current,"native",expected,"bound",authorized,"withdrawals",host.withdrawals()));
                mark("callback","validated");
                pending=null; receipt=null; step++;
                return;
            }
            switch (step) {
                case 0 -> { if (cancelledUI) { need(!host.bound() && host.reads()==0); send("cancelled",false,false,false,tick); } }
                case 1 -> {
                    if (!poseLocked) {
                        // Step 1 can start only after the genuine cancelled Lua returned and was counted with zero reads.
                        Vec3 feet=friend.position(), eye=friend.getEyePosition(), ownerEye=human.getEyePosition();
                        if (!pose.inStand(ownerEye,feet,eye)) { fail("fixture_pose_out_of_range"); return; }
                        if (confirmedFeet==null || !Pose.matches(confirmedFeet,feet) || !Pose.matches(confirmedEye,eye)) {
                            confirmedFeet=feet;
                            confirmedEye=eye;
                            stablePoseTicks=1;
                            return;
                        }
                        if (++stablePoseTicks<Pose.STABLE_TICKS) return;
                        row("fixture_pose_ready",Map.of("same_body",true,"near",true,"far_control_rejected",true,
                                "no_movement",true,"stable_ticks",Pose.STABLE_TICKS));
                        poseLocked=true;
                    }
                    wantApprove=true;
                    if (host.bound()) {
                        need(confirmationKeyObserved && host.reads()==0);
                        row("fixture_pose_at_approval",Map.of("same_body",true,"near",true,"no_movement",true));
                        send("owner_read",true,true,false,tick);
                    }
                }
                case 2 -> send("owner_recall",false,true,false,tick);
                case 3 -> {
                    // B is an otherwise valid machine. No grant or RecipeManager read for B.
                    var other=station.east();
                    need(host.bound() && host.reads()==2);
                    if (!otherReady(level,human,friend,other)) { fail("fixture_other_site_invalid"); return; }
                    row("fixture_other_site_ready",Map.of("same_native_alternative",true,"near_and_visible",true,
                            "powered_and_dual_acl",true));
                    send("wrong_site",true,false,true,tick);
                }
                case 4 -> { wantWithdraw=true; if (!host.bound() && host.withdrawals()==1) { mark("ui","native_withdrawal_seen"); need(host.reads()==2); send("withdrawn",false,false,false,tick); } }
                case 5 -> {
                    need(!host.bound() && host.reads()==2 && host.withdrawals()==1 && s.saveEverything(true,true,true));
                    row("saved",Map.of("tick",tick,"body",body));
                    canClose=true;
                }
                default -> throw new IllegalStateException("seam_stage");
            }
        } catch (Exception ex) { fail("server"); }
    }

    private void send(String id,boolean direct,boolean positive,boolean wrong,long tick) {
        mark("case",id);
        mark("callback","queued");
        pending=new Ticket(id,direct,positive,wrong,tick,System.nanoTime());
    }

    private String function(Ticket t){ return API+(t.direct?"read":"recall"); }
    private LlmToolCall envelope(Ticket t) {
        var point=t.wrongSite?station.east():station;
        String args=t.direct?"("+point.getX()+","+point.getY()+","+point.getZ()+")":"()";
        String script="local r="+function(t)+args+" assert(r.observation==nil and r.x==nil)"
                +" if r.status=='current_recipe' then"
                +" assert(r.recipe=='mekanism:processing/iron/dust/from_ore' and r.input=='minecraft:iron_ore'"
                +" and r.consume==1 and r.output=='mekanism:dust_iron' and r.yield==2)"
                +" else assert(r.recipe=='' and r.input=='' and r.consume==-1 and r.output=='' and r.yield==-1) end"
                +" return 'LOCATOR|'..r.status..'|END'";
        return new LlmToolCall(t.id,new ScriptTool().name(),ScriptTool.args(script).toString());
    }

    private ToolPort.Sink sink(Ticket t,LlmToolCall exact) {
        return new ToolPort.Sink() {
            int starts,calls,ends,finished,settled;
            Boolean result;
            void matches(LlmToolCall actual){ need(pending==t && exact.equals(actual)); }
            @Override public void started(LlmToolCall actual){ matches(actual); need(++starts==1 && "lua".equals(actual.name())); mark("callback","started"); }
            @Override public void called(LlmToolCall actual,ScriptCall.Called call){
                matches(actual); need(++calls==1 && function(t).equals(call.function())); mark("callback","called");
            }
            @Override public void ended(LlmToolCall actual,ScriptCall.Ending ending,List<ScriptCall.Called> trace){
                matches(actual); mark("callback","ending_observed");
                if (ending==null || ending.status()!=ScriptCall.Status.OK) fail("callback_status");
                need(++ends==1 && ending!=null && ending.status()==ScriptCall.Status.OK && trace.size()==1 && function(t).equals(trace.getFirst().function()));
                mark("callback","ended_ok");
            }
            @Override public void finished(LlmToolCall actual,String raw){
                matches(actual); mark("callback","finish_observed");
                need(++finished==1 && raw!=null && raw.length()<512);
                var frame=REPLY.matcher(raw);
                need(frame.find());
                result=frame.group(1).equals("current_recipe");
                need(!frame.find());
                mark("callback","finished");
            }
            @Override public void settled(){
                mark("callback","settle_observed");
                need(pending==t && ++settled==1 && starts==1 && calls==1 && ends==1 && finished==1
                        && result!=null && receipt==null);
                mark("callback","settled");
                receipt=new Receipt(t,result);
            }
        };
    }

    private void closeLocal(Minecraft mc) throws Exception {
        var exact=server; var local=mc.level; var listener=mc.getConnection();
        need(exact!=null && mc.getSingleplayerServer()==exact && !exact.isPublished() && mc.isLocalServer()
             && local!=null && listener!=null && mc.player!=null && mc.player.level()==local && mc.player.connection==listener);
        closing=true;
        row("close_started",Map.of());
        mark("game","close_started");
        local.disconnect();
        mc.disconnect(new GenericMessageScreen(Component.translatable("menu.savingLevel")));
        need(exact.isShutdown() && stopping && stopped && mc.getSingleplayerServer()==null && mc.level==null && mc.player==null);
        mc.setScreen(new TitleScreen());
        row("close_returned",Map.of());
        mark("game","close_returned");
        finished=true;
    }
    private void stopping(ServerStoppingEvent e) {
        if (e.getServer()!=server || failed) return;
        try { need(closing && !host.bound() && host.reads()==2); row("native_stopping",Map.of()); mark("game","native_stopping"); stopping=true; }
        catch(Exception ex) { fail("stopping"); }
    }
    private void stopped(ServerStoppedEvent e) {
        if (e.getServer()!=server || failed) return;
        try { need(stopping && !host.bound() && host.reads()==2); row("native_stopped",Map.of()); mark("game","native_stopped"); stopped=true; }
        catch(Exception ex) { fail("stopped"); }
    }
    private synchronized void row(String key,Map<String,?> data) throws Exception {
        Files.writeString(control.resolve("private.jsonl"),JSON.toJson(Map.of("event",key,"data",data))+"\n",
                StandardOpenOption.CREATE,StandardOpenOption.APPEND,LinkOption.NOFOLLOW_LINKS);
    }
    private void input(String which) throws Exception {
        var tmp=control.resolve("key.tmp");
        Files.writeString(tmp,(++sequence)+" "+which+"\n",StandardOpenOption.CREATE_NEW);
        Files.move(tmp,control.resolve("key.request"),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
    }
    private synchronized void mark(String kind,String phase){
        // Fixed literals and controlled ticket names only. This is never a receipt or a source of authority.
        try {
            Files.writeString(game.resolve("owner-lua-phase.private"),kind+" "+phase+"\n",
                    StandardOpenOption.CREATE,StandardOpenOption.APPEND,LinkOption.NOFOLLOW_LINKS);
        } catch (Exception ignored) { }
    }
    private synchronized void fail(String where){
        if (!failed) { mark("fixture",where); failed=true; System.err.println("OWNER_LUA_SEAM_FAILED "+where); }
    }
    private static void need(boolean okay){ if (!okay) throw new IllegalStateException("owner_lua_seam_gate"); }
}
