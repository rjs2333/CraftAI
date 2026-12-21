package craftai.wave.skillforge;

import com.dwinovo.numen.agent.loop.ToolPort;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.agent.script.ScriptCall;
import com.dwinovo.numen.agent.tool.ScriptTool;
import com.dwinovo.numen.api.NumenPlugins;
import com.dwinovo.numen.core.tools.perception.ScanApi;
import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.sdk.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import longlong.worksite.PowahOrbApi;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.item.crafting.RecipeHolder;
import owmii.powah.block.energizing.EnergizingOrbTile;
import owmii.powah.block.energizing.EnergizingRecipe;
import static craftai.wave.skillforge.ReadProtocol.need;

/** Optional QA-only, inside the existing .268 witness. Does NOT add an installable mod, tool for the model, or writer. */
public final class SkillForgeCases {
    private static final String ORB_BLOCK="powah:energizing_orb", FURNACE="minecraft:furnace";
    private static final String PROBE_ROUTE="craftaiqa.skillforge.probe", ORB_ROUTE="craftaiqa.skillforge.orb";
    private static final String STOCK_RECIPE="powah:energizing/energized_steel", STOCK_ITEM="powah:steel_energized";
    private static final String CONTRACT="forge-live-nf268-sdk0.1.4";
    private static final int TARGET=9;
    private static final long WAIT=600;
    private static final AtomicReference<Ticket> ACTIVE=new AtomicReference<>();
    private static final AtomicBoolean REGISTERED=new AtomicBoolean();

    public enum Case {
        ORB_ID("skillforge_orb_identified","seen_authorized",false,false),
        ORB_RECIPE("skillforge_powah_recipe","generated_live_recipe",false,true),
        FURNACE_LIMIT("skillforge_furnace_unsupported","need_native_capability",false,false),
        REVOKED("skillforge_revoked","withheld",true,true);
        private final String id,status;
        private final boolean denied,recipe;
        Case(String id,String status,boolean denied,boolean recipe){this.id=id;this.status=status;this.denied=denied;this.recipe=recipe;}
        public String id(){return id;}
        public boolean denied(){return denied;}
    }

    public static final class Room {
        final BlockPos pad,orb,furnace;
        final List<Map<String,Object>> sites;
        final EnergizingOrbTile firstOrb;
        final AbstractFurnaceBlockEntity firstFurnace;
        final BlockState orbState,furnaceState;
        final NativeScope scope;
        final MachineSkillForge.Lease orbLease;
        MachineSkillForge.Sight observation;
        String draft;
        private Room(BlockPos pad,BlockPos orb,BlockPos furnace,ServerLevel level,NumenPlayer body,EnergizingOrbTile o,AbstractFurnaceBlockEntity f){
            this.pad=pad;this.orb=orb;this.furnace=furnace;
            sites=List.of(NativeScope.site(ORB_BLOCK,orb),NativeScope.site(FURNACE,furnace));
            firstOrb=o; firstFurnace=f;
            orbState=o.getBlockState();furnaceState=f.getBlockState();
            scope=new NativeScope(level,body,sites);
            orbLease=lease(orb,Set.of(MachineSkillForge.PROBE,MachineSkillForge.ORB));
        }
    }

    private record Truth(RecipeHolder<EnergizingRecipe> holder,String item,int amount,long left){}
    private record Mark(long tick,ReadProtocol.Access<?> access,String api,boolean revokedPolicy){}
    public record Result(String caseId,String status,int luaCalls,int nativeReads,int authChecks,
                         boolean authorizedBefore,boolean authorizedAfter,boolean scopeStable,boolean fixtureUnchanged,
                         boolean generatedCandidate,boolean modelUsed,String nativeApi,long observationTick) {}
    public static final class Ticket {
        final Room room;
        final Case stage;
        final BlockPos position;
        final long armed;
        final String token,source,sdkRoute;
        final LlmToolCall envelope;
        final Truth before;
        final AtomicBoolean issued=new AtomicBoolean(),attached=new AtomicBoolean(),claimed=new AtomicBoolean();
        volatile Mark mark;
        Ticket(Room room,Case stage,BlockPos position,long armed,Truth before,String token,String source) {
            this.room=room;this.stage=stage;this.position=position;this.armed=armed;this.before=before;this.source=source;this.token=token;
            sdkRoute=stage.recipe?ORB_ROUTE:PROBE_ROUTE;
            envelope=new LlmToolCall(stage.id,new ScriptTool().name(),ScriptTool.args(source).toString());
        }
    }
    public static final class Receipt {
        final Ticket ticket;
        final ReadProtocol.Frame frame;
        private Receipt(Ticket ticket,ReadProtocol.Frame frame){this.ticket=ticket;this.frame=frame;}
    }
    private SkillForgeCases(){}

    public static void install(){
        need(REGISTERED.compareAndSet(false,true),"forge_duplicate_registration");
        NumenPlugins.register("craftaiqa", api->api.api("skillforge","One-shot native reads for the isolated .268 test only.",NativeReads.class));
    }
    public record Request(@Doc("An opaque once-only ticket from the isolated harness. No coordinate or caller-supplied program.") String ticket){}
    public static final class NativeReads{
        @Fn("QA-only: return the stock flat block snapshot of the independently allowed ticket cell.")
        public static ScanApi.BlockInfo probe(ServerCall call,Request request){
            var t=claim(call,request,false);
            if(t==null)return noBlock();
            var out=read(t,call,MachineSkillForge.PROBE,()->ScanApi.block(call,new ScanApi.Cell(t.position)));
            return out!=null?out:noBlock();
        }
        @Fn("QA-only: return the production Orb adapter result of the independently allowed ticket cell.")
        public static PowahOrbApi.Orb orb(ServerCall call,Request request){
            var t=claim(call,request,true);
            if(t==null)return noOrb();
            var p=t.position;
            var out=read(t,call,MachineSkillForge.ORB,()->PowahOrbApi.orb(call,new PowahOrbApi.At(p.getX(),p.getY(),p.getZ())));
            return out!=null?out:noOrb();
        }
        private static ScanApi.BlockInfo noBlock(){
            return new ScanApi.BlockInfo(new BlockAt("",BlockPos.ZERO),Optional.empty(),false,false,false,
                    -1,false,false,false,Optional.empty(),-1,false);
        }
        private static PowahOrbApi.Orb noOrb(){
            return new PowahOrbApi.Orb("unavailable","unknown","",-1,-1,-1,"",-1,List.of(),-1);
        }
    }
    private static Ticket claim(ServerCall call,Request req,boolean recipe){
        var t=ACTIVE.get();
        if(t==null||req==null||call==null||call.isReplay()||!t.sdkRoute.equals(call.fn())||t.room.scope.body!=call.her()
                ||t.stage.recipe!=recipe||!t.token.equals(req.ticket())||!t.issued.get()
                ||!t.room.scope.actor())return null;
        var now=t.room.scope.level.getGameTime();
        if(now<t.armed||now-t.armed>=WAIT||!t.claimed.compareAndSet(false,true))return null;
        return t;
    }

    private static <T> T read(Ticket t,ServerCall call,String api,Supplier<T> actual) {
        var room=t.room;
        var expected=t.stage==Case.FURNACE_LIMIT?FURNACE:ORB_BLOCK;
        var samples=new ArrayList<ReadProtocol.Check>(2);
        var verdict=ReadProtocol.read(()->{
            boolean live=call.her()==room.scope.body && ACTIVE.get()==t && !call.isReplay();
            var sample=live?room.scope.sample(t.position,expected):new ReadProtocol.Check(false,"wrong_ticket");
            samples.add(sample);
            // No branch on test expectation: only the trusted current scope can allow or refuse the read.
            return sample;
        },actual);
        t.mark=new Mark(room.scope.level.getGameTime(),verdict,api,
                samples.size()==2&&samples.stream().allMatch(s->s.epoch().equals("revoked")));
        return verdict.released()?verdict.value():null;
    }

    private static MachineSkillForge.Pos pt(BlockPos p){return new MachineSkillForge.Pos(p.getX(),p.getY(),p.getZ());}
    private static MachineSkillForge.Lease lease(BlockPos p,Set<String> grants){
        var registered=ApiRegistry.functions().stream().map(ApiFunction::fullName).collect(Collectors.toUnmodifiableSet());
        return new MachineSkillForge.Lease(CONTRACT,pt(p),true,true,true,grants,registered);
    }
    private static BlockState block(String id){return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)).orElseThrow().defaultBlockState();}
    private static BlockState state(ServerLevel level,BlockPos p){
        var c=NativeScope.loaded(level,p);
        need(c!=null,"forge_cell_not_loaded");return c.getBlockState(p);
    }
    private static void put(ServerLevel level,BlockPos p,BlockState s){
        need(state(level,p).isAir()&&level.setBlockAndUpdate(p,s),"forge_fixture_collision");
    }
    public static Room stage(ServerLevel level,ServerPlayer owner,NumenPlayer body,BlockPos origin){
        need(level.getServer().isSameThread()&&body.resolveOwnerPlayer()==owner&&owner.blockPosition().equals(origin),"forge_stage_actor");
        int ux=(origin.getX()>>4)<<4,uz=(origin.getZ()>>4)<<4;
        var pad=new BlockPos(ux+9,origin.getY()+30,uz+8);
        var orb=pad.offset(0,0,-2);var furnace=pad.offset(2,0,0);
        for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++){
            need(state(level,pad.offset(x,0,z)).isAir()&&state(level,pad.offset(x,1,z)).isAir(),"forge_stage_obstructed");
            put(level,pad.offset(x,-1,z),Blocks.STONE.defaultBlockState());
        }
        put(level,orb,block(ORB_BLOCK));put(level,furnace,Blocks.FURNACE.defaultBlockState());
        var orbTile=level.getBlockEntity(orb);
        var furnaceTile=level.getBlockEntity(furnace);
        need(orbTile instanceof EnergizingOrbTile && furnaceTile instanceof AbstractFurnaceBlockEntity,"forge_native_tiles_missing");
        var typed=(EnergizingOrbTile)orbTile;
        var inv=typed.getInventory();
        need(inv.getSlots()==7&&inv.isEmpty()&&typed.getBuffer().getStored()==0,"forge_seed_unexpected");
        need(inv.insertItem(1,new ItemStack(Items.IRON_INGOT),false).isEmpty()
                &&inv.insertItem(2,new ItemStack(Items.GOLD_INGOT),false).isEmpty(),"forge_seed_refused");
        typed.setChanged();
        return new Room(pad,orb,furnace,level,body,typed,(AbstractFurnaceBlockEntity)furnaceTile);
    }
    public static List<Map<String,Object>> policySites(Room room){return room.sites;}

    /** Oracle from Powah native holder and stock inventory, never from product probe or generated output. */
    private static Truth independent(Room r){
        var level=r.scope.level;
        need(state(level,r.orb)==r.orbState&&state(level,r.furnace)==r.furnaceState,"forge_scene_blocks_changed");
        var orb=level.getBlockEntity(r.orb);var furnace=level.getBlockEntity(r.furnace);
        need(orb==r.firstOrb&&furnace==r.firstFurnace&&!orb.isRemoved()&&!furnace.isRemoved()&&r.firstFurnace.isEmpty(),"forge_scene_tiles_changed");
        var inv=r.firstOrb.getInventory();var buffer=r.firstOrb.getBuffer();
        need(inv.getSlots()==7&&buffer.getStored()==0&&r.firstOrb.containRecipe(),"forge_orb_not_stable");
        for(int i=0;i<7;i++){
            var item=inv.getStackInSlot(i);
            need(i==1?item.is(Items.IRON_INGOT)&&item.getCount()==1:
                    i==2?item.is(Items.GOLD_INGOT)&&item.getCount()==1:item.isEmpty(),"forge_orb_slots_changed");
        }
        var nativeHolder=r.firstOrb.currRecipe();
        need(nativeHolder!=null && STOCK_RECIPE.equals(nativeHolder.id().toString()),"forge_native_stock_not_matched");
        var now=level.getRecipeManager().byKey(nativeHolder.id()).orElseThrow();
        need(now.value()==nativeHolder.value(),"forge_native_holder_changed");
        var recipe=nativeHolder.value();var output=recipe.getResultItem(level.registryAccess());
        String item=BuiltInRegistries.ITEM.getKey(output.getItem()).toString();
        long needFE=recipe.getScaledEnergy();
        need(!output.isEmpty()&&item.equals(STOCK_ITEM)&&output.getCount()==2 && needFE>0
                &&needFE<=9_007_199_254_740_991L&&buffer.getCapacity()==needFE,"forge_native_stock_unexpected");
        return new Truth(nativeHolder,item,output.getCount(),needFE-buffer.getStored());
    }

    private static void seat(Room room){
        var l=room.scope.level;var b=room.scope.body;var p=room.pad;
        need(state(l,p).isAir()&&state(l,p.above()).isAir()&&state(l,p.below()).is(Blocks.STONE),"forge_pad_unavailable");
        b.teleportTo(p.getX()+.5,p.getY(),p.getZ()+.5);
        need(p.equals(b.blockPosition()),"forge_bad_landing");
    }
    private static String original(BlockPos p,boolean recipe) {
        return recipe?"workshop.powah.orb("+p.getX()+","+p.getY()+","+p.getZ()+")":
            "numen.scan.block({x="+p.getX()+",y="+p.getY()+",z="+p.getZ()+"})";
    }

    static String framed(String generated,boolean recipe,boolean denied,BlockPos p,String token){
        String fixedOriginal=original(p,recipe);
        String route=recipe?ORB_ROUTE:PROBE_ROUTE;
        if(denied) return ReadProtocol.guardedSource("""
                local r=%s
                assert(r.status=='unavailable' and r.state=='unknown' and r.recipe=='' and r.expected_item==''
                    and r.expected_count==-1 and r.required_fe==-1 and r.stored_fe==-1 and r.remaining_fe==-1
                    and r.tick==-1 and #r.slots==0)
                return 'FORGEQA|withheld|END'
                """.formatted(fixedOriginal),fixedOriginal,route,token);
        String converted=ReadProtocol.guardedSource(generated,fixedOriginal,route,token);
        String verifier=recipe?"""
                assert(r.status=='observed' and r.basis=='matched_station')
                return 'FORGEQA|observed|'..r.basis..'|'..r.recipe..'|'..r.item..'|'..r.amount..'|'..r.batches..'|'..r.energy_left..'|'..r.tick..'|END'
                """:"""
                assert(r.status=='seen')
                return 'FORGEQA|seen|'..r.block..'|'..r.x..'|'..r.y..'|'..r.z..'|END'
                """;
        return "local function candidate()\n"+converted+"\nend\nlocal r=candidate()\n"+verifier;
    }

    public static Ticket prepare(Room room,Case c,ServerLevel level,NumenPlayer body){
        need(room!=null&&room.scope.level==level&&room.scope.body==body&&room.scope.actor()&&ACTIVE.get()==null,"forge_prepare_actor");
        seat(room);
        var pos=c==Case.FURNACE_LIMIT?room.furnace:room.orb;
        long tick=level.getGameTime();
        String token=UUID.randomUUID().toString().replace("-","");
        String generated;
        Truth truth=null;
        if(c==Case.ORB_RECIPE){
            var goal=new MachineSkillForge.Goal(EnumSet.of(MachineSkillForge.Want.RECIPE,MachineSkillForge.Want.ITEM,
                MachineSkillForge.Want.AMOUNT,MachineSkillForge.Want.BATCHES,MachineSkillForge.Want.ENERGY_LEFT));
            var draft=MachineSkillForge.author(goal,room.observation,room.orbLease,tick);
            generated=MachineSkillForge.bind(draft,room.observation,room.orbLease,tick,TARGET,null);
            room.draft=draft.digest;
            truth=independent(room);
        } else if(c.denied) {
            // One explicitly denied test transaction, never execute a past grant. The inner authority
            // must observe disabled policy before and after; there is no attempt to bypass it.
            need(room.draft!=null,"forge_no_prior_positive");
            generated="";
        } else {
            var l=c==Case.ORB_ID?room.orbLease:lease(pos,Set.of(MachineSkillForge.PROBE));
            generated=MachineSkillForge.probeLua(l);
        }
        var t=new Ticket(room,c,pos,tick,truth,token,framed(generated,c.recipe,c.denied,pos,token));
        need(ACTIVE.compareAndSet(null,t),"forge_concurrent_dispatch");
        return t;
    }

    public static LlmToolCall call(Ticket t) {
        need(ACTIVE.get()==t&&t.issued.compareAndSet(false,true),"forge_already_issued");
        return t.envelope;
    }

    public static ToolPort.Sink sink(Ticket t,Consumer<Receipt> received){
        need(t.attached.compareAndSet(false,true),"forge_sink_duplicate");
        return new ToolPort.Sink(){
            final ReadProtocol.Sequence seq=new ReadProtocol.Sequence();
            ScriptCall.Called traced;
            ReadProtocol.Frame frame;
            private void e(LlmToolCall got,ReadProtocol.Point p){
                need(got.equals(t.envelope),"forge_wrong_envelope");
                seq.accept(p);
            }
            @Override public void started(LlmToolCall got){e(got,ReadProtocol.Point.STARTED);}
            @Override public void ended(LlmToolCall got,ScriptCall.Ending end,List<ScriptCall.Called> calls){
                e(got,ReadProtocol.Point.ENDED);
                need(end!=null&&end.status()==ScriptCall.Status.OK&&calls.size()==1&&t.sdkRoute.equals(calls.getFirst().function()),"forge_trace");
                traced=calls.getFirst();
            }
            @Override public void finished(LlmToolCall got,String reply){
                e(got,ReadProtocol.Point.FINISHED);
                frame=ReadProtocol.frame(t.stage.denied?ReadProtocol.WITHHELD:t.stage.recipe?ReadProtocol.ORB:ReadProtocol.SIGHT,reply);
            }
            @Override public void called(LlmToolCall got,ScriptCall.Called f){
                e(got,ReadProtocol.Point.CALLED);need(f.equals(traced),"forge_callback_trace_mismatch");
            }
            @Override public void settled(){
                seq.accept(ReadProtocol.Point.SETTLED);need(seq.complete()&&frame!=null&&t.mark!=null,"forge_unsettled");
                received.accept(new Receipt(t,frame));
            }
        };
    }

    public static Result verify(Ticket t,ServerLevel level,NumenPlayer body,Receipt receipt){
        try {
            var room=t.room;
            need(ACTIVE.get()==t && t.claimed.get() && receipt.ticket==t && room.scope.actor()
                 && room.scope.level==level && room.scope.body==body,"forge_verify_context");
            var now=level.getGameTime();var m=t.mark;var f=receipt.frame;
            need(m!=null&&t.armed<=m.tick&&m.tick<=now&&now-t.armed<WAIT&&m.access.scopeStable(),"forge_native_evidence");
            boolean denied=t.stage.denied;
            need(m.access.allowedBefore()==!denied&&m.access.allowedAfter()==!denied&&m.access.nativeReads()==(denied?0:1)
                 &&m.access.released()==!denied,"forge_native_authorization");
            if(denied){
                need(m.revokedPolicy&&f.status().equals("withheld")&&m.api.equals(MachineSkillForge.ORB),"forge_denial_mismatch");
            } else if(t.stage.recipe) {
                var truth=independent(room);
                need(truth.equals(t.before) && m.api.equals(MachineSkillForge.ORB) && f.tick()==m.tick
                     && f.recipe().equals(truth.holder.id().toString())&&f.item().equals(truth.item)&&f.amount()==truth.amount
                     && f.batches()==Math.ceilDiv(TARGET,truth.amount)&&f.left()==truth.left,"forge_native_recipe_mismatch");
            } else {
                var block=t.stage==Case.FURNACE_LIMIT?FURNACE:ORB_BLOCK;
                need(f.status().equals("seen")&&block.equals(f.block())&&m.api.equals(MachineSkillForge.PROBE)
                     &&(new BlockPos(f.x(),f.y(),f.z())).equals(t.position),"forge_probe_wrong_cell");
                var l=t.stage==Case.ORB_ID?room.orbLease:lease(t.position,Set.of(MachineSkillForge.PROBE));
                var seen=MachineSkillForge.parseSight(l,Map.of("status",f.status(),"block",f.block(),"x",f.x(),"y",f.y(),"z",f.z()),m.tick);
                if(t.stage==Case.ORB_ID){room.observation=seen;}
                else {
                    try {
                        MachineSkillForge.author(new MachineSkillForge.Goal(Set.of(MachineSkillForge.Want.LIVE_BAR)),seen,l,now);
                        throw new IllegalStateException("forge_furnace_invented_pressure");
                    } catch(MachineSkillForge.Stop stopped){need("need_native_capability".equals(stopped.getMessage()),"forge_wrong_capability_gap");}
                }
            }
            // The trusted QA witness checks its own staged objects independently. This is not from the
            // Lua callback, its author or the (withheld) revoked endpoint, and does not leave the runner.
            independent(room);
            return new Result(t.stage.id,t.stage.status,1,m.access.nativeReads(),2,
                     !denied,!denied,true,true,t.stage==Case.ORB_RECIPE,false,m.api,denied?-1:m.tick);
        } finally {need(ACTIVE.compareAndSet(t,null),"forge_receipt_race");}
    }

    public static Object save(Room room,ServerLevel level){
        need(ACTIVE.get()==null&&room.scope.actor()&&room.scope.level==level,"forge_save_context");
        var t=independent(room);
        need(room.draft!=null&&room.observation!=null,"forge_save_no_positive");
        return Map.of("orb",List.of(room.orb.getX(),room.orb.getY(),room.orb.getZ()),
                "furnace",List.of(room.furnace.getX(),room.furnace.getY(),room.furnace.getZ()),"held",2,"stillUnpowered",t.left>0);
    }
}
