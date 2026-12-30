package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.entity.NumenPlayer;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;
import java.util.Collections;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.LinkOption;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import net.minecraft.world.level.storage.LevelResource;
import com.google.gson.JsonParser;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;

/** Private vanilla/TLM capability only. No target selection, movement, damage or AI-side API. */
@EventBusSubscriber(modid="longlong_worksite_observer")
public final class OwnerGuard {
    private static final String MOD="touhou_little_maid";
    private static final String PACKAGE="com.github.tartaricacid.touhoulittlemaid";
    private static final String ATTACK=MOD+":attack", ALL="ALL";
    private static final String OPT_IN_TAG="craftai_guard_fixture";
    private static final String RECOVERY_KEY="longlong_worksite_guard_restore_v1";
    private static final ResourceLocation MAID=ResourceLocation.fromNamespaceAndPath(MOD,"maid");
    private static final int LEASE_TICKS=200;
    private static final Map<MinecraftServer, Lease> ACTIVE=new WeakHashMap<>();
    private static final Set<MinecraftServer> CLOSING=Collections.newSetFromMap(new WeakHashMap<>());
    private static final Map<MinecraftServer,Map<UUID,TamableAnimal>> RELOAD=new WeakHashMap<>();
    private record Lease(ServerPlayer owner, NumenPlayer body, TamableAnimal maid, ServerLevel level, long expires, GuardRecovery.Snapshot snapshot) {}
    private OwnerGuard() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent e) {
        e.getDispatcher().register(Commands.literal("craftai_fixture_guard")
            .requires(s->s.getEntity() instanceof ServerPlayer p && localOwner(p))
            .then(Commands.literal("start").then(Commands.argument("maid",UuidArgument.uuid())
                .executes(c->start(c.getSource().getPlayerOrException(),UuidArgument.getUuid(c,"maid")))))
            .then(Commands.literal("stop").executes(c->{
                var owner=c.getSource().getPlayerOrException();
                var server=owner.serverLevel().getServer();
                var lease=ACTIVE.get(server);
                return lease!=null&&lease.owner()==owner&&finish(server,lease)?1:0;
            })));
    }

    private static boolean localOwner(ServerPlayer p) {
        var s=p.serverLevel().getServer();
        return !(p instanceof NumenPlayer)&&!s.isDedicatedServer()&&!s.isPublished()&&s.isSingleplayerOwner(p.getGameProfile());
    }
    private static boolean isMaid(TamableAnimal creature) {
        return creature.getClass().getName().equals(PACKAGE+".entity.passive.EntityMaid")&&
            MAID.equals(BuiltInRegistries.ENTITY_TYPE.getKey(creature.getType()));
    }
    private static boolean permitted(Lease l) {
        var m=l.maid();var p=l.owner();var b=l.body();var server=l.level().getServer();
        if(!localOwner(p)||server.getPlayerList().getPlayer(p.getUUID())!=p||
            server.getPlayerList().getPlayer(b.getUUID())!=b||
            !p.isAlive()||!b.isAlive()||!m.isAlive()||p.level()!=l.level()||b.level()!=l.level()||m.level()!=l.level()||
            !m.isTame()||!b.getUUID().equals(m.getOwnerUUID())||!m.getTags().contains(OPT_IN_TAG)||
            m.isOrderedToSit()||m.isPassenger()||m.isVehicle()||b.isPassenger()||
            p.distanceToSqr(b)>64||b.distanceToSqr(m)>64)return false;
        var settings=Observer.authorized(b, Feature.COOPERATION);
        return settings!=null&&settings.roles()&&settings.fixtureGuard()&&b.resolveOwnerPlayer()==p;
    }

    private static int start(ServerPlayer owner, UUID id) {
        var level=owner.serverLevel();var server=level.getServer();
        if(ACTIVE.containsKey(server)||!RELOAD.getOrDefault(server,Map.of()).isEmpty()||!(level.getEntity(id) instanceof TamableAnimal maid)||!isMaid(maid)||
            !(server.getPlayerList().getPlayer(maid.getOwnerUUID()) instanceof NumenPlayer body)||
            owner.distanceToSqr(maid)>16||
            !owner.hasLineOfSight(maid)||body.distanceToSqr(maid)>16||!body.hasLineOfSight(maid))return 0;
        var lease=new Lease(owner,body,maid,level,level.getGameTime()+LEASE_TICKS,null);
        if(!permitted(lease))return 0;
        try {
            var tlm=new Tlm(maid);
            var data=entityData(maid);
            if(data.contains(RECOVERY_KEY))return 0;
            var attack=tlm.findTask(ATTACK);
            if(tlm.taskId().equals(ATTACK)||!tlm.acceptsWeapon(attack)||tlm.homeMode())return 0;
            var key=worldKey(level);
            if(key==null)return 0;
            var prior=new GuardRecovery.Snapshot(key,dimension(level),owner.getUUID(),body.getUUID(),maid.getUUID(),UUID.randomUUID(),tlm.taskId(),tlm.shift());
            var saved=prior.encode();
            GuardRecovery.parse(saved);
            data.put(RECOVERY_KEY,saved);
            lease=new Lease(owner,body,maid,level,lease.expires(),prior);
            ACTIVE.put(server,lease); // exact identity held before the first mutation
            tlm.shift(ALL);
            tlm.task(attack);
            if(!ATTACK.equals(tlm.taskId())||!ALL.equals(tlm.shift()))throw new IllegalStateException("TLM did not accept the preset");
            owner.sendSystemMessage(Component.literal("ourscraft fixture: temporary native melee duty; not proof of protection."));
            return 1;
        } catch (ReflectiveOperationException|RuntimeException|LinkageError failure) {
            if(ACTIVE.get(server)==lease)finish(server,lease);
            owner.sendSystemMessage(Component.literal("ourscraft fixture: guard activation refused; did not authorize a target."));
            return 0;
        }
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post e) {
        var s=e.getServer();
        if(s.getTickCount()%20==0){
            var pending=RELOAD.get(s);
            if(pending!=null){
                pending.entrySet().removeIf(entry->{
                    var m=entry.getValue();
                    if(m.isRemoved())return true; // the persistent record will be checked on the next join
                    if(!restore(m))return false;
                    var current=ACTIVE.get(s);
                    if(current!=null&&current.maid().getUUID().equals(m.getUUID())){ACTIVE.remove(s);CLOSING.remove(s);}
                    return true;
                });
                if(pending.isEmpty())RELOAD.remove(s);
            }
        }
        var l=ACTIVE.get(s);
        if(l==null)return;
        if(CLOSING.contains(s)){
            if(s.getTickCount()%20==0)finish(s,l);
            return;
        }
        if(l.level().getGameTime()>=l.expires()||!permitted(l)){finish(s,l);return;}
        try {
            var tlm=new Tlm(l.maid());
            if(!ATTACK.equals(tlm.taskId())||!ALL.equals(tlm.shift())||tlm.homeMode()||!tlm.acceptsWeapon(tlm.findTask(ATTACK)))finish(s,l);
        } catch (ReflectiveOperationException|RuntimeException|LinkageError failure) {finish(s,l);}
    }
    @SubscribeEvent
    public static void stop(ServerStoppingEvent e) {
        var lease=ACTIVE.get(e.getServer());
        if(lease!=null)finish(e.getServer(),lease);
    }
    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent e) {
        if(e.getLevel() instanceof ServerLevel level && e.getEntity() instanceof TamableAnimal maid){
            var lease=ACTIVE.get(level.getServer());
            if(lease!=null&&lease.maid()==maid)finish(level.getServer(),lease);
        }
    }
    @SubscribeEvent
    public static void recover(EntityJoinLevelEvent e) {
        if(e.getLevel() instanceof ServerLevel && e.getEntity() instanceof TamableAnimal maid && isMaid(maid)) {
            if(!restore(maid)){
                // Admit only shape- and world-validated markers to the bounded wait queue.
                try {
                    var raw=entityData(maid);
                    if(raw.contains(RECOVERY_KEY,Tag.TAG_COMPOUND)){
                        var saved=GuardRecovery.parse(raw.getCompound(RECOVERY_KEY));
                        var level=(ServerLevel)e.getLevel();
                        var key=worldKey(level);
                        if(key!=null&&saved.world().equals(key)&&saved.dimension().equals(dimension(level))&&
                            saved.maid().equals(maid.getUUID())){
                            var pending=RELOAD.computeIfAbsent(level.getServer(),unused->new HashMap<>());
                            if(pending.size()<4)pending.put(maid.getUUID(),maid);
                        }
                    }
                }catch(ReflectiveOperationException|RuntimeException|LinkageError ignored){}
                System.err.println("ourscraft fixture guard: native recovery pending or marker refused");
            }
        }
    }
    private static boolean finish(MinecraftServer s,Lease l) {
        boolean wasClosing=CLOSING.contains(s);
        boolean ok=restoreActive(s,l);
        if(ok){ACTIVE.remove(s);CLOSING.remove(s);}
        else CLOSING.add(s); // retain this lease and block new starts until a checked retry succeeds
        if((ok||!wasClosing)&&s.getPlayerList().getPlayer(l.owner().getUUID())==l.owner())l.owner().sendSystemMessage(Component.literal(ok?"ourscraft fixture: temporary melee duty ended; prior settings restored where unchanged.":
                "ourscraft fixture: restore pending; preserve this copy and do not report completion."));
        return ok;
    }
    private static CompoundTag entityData(TamableAnimal maid) throws ReflectiveOperationException {
        // NeoForge adds getPersistentData to the runtime entity; the locked mapped JAR omits that patch.
        return (CompoundTag)maid.getClass().getMethod("getPersistentData").invoke(maid);
    }
    private static boolean restoreActive(MinecraftServer server,Lease l) {
        // Revocation is compensation, not re-authorization. Deliberately do not ask current
        // owner presence, dimension, maid binding or LAN permission to authorize a new action.
        // Only the originally granted, exact in-memory lease may compensate the same live entity.
        try {
            var maid=l.maid();
            if(ACTIVE.get(server)!=l || l.snapshot()==null || maid.isRemoved() || !isMaid(maid) ||
                l.level().getServer()!=server ||
                !(maid.level() instanceof ServerLevel actual)||actual.getServer()!=server||
                !server.isSingleplayerOwner(l.owner().getGameProfile()))return false;
            var world=worldKey(l.level(),true);
            var data=entityData(maid);
            if(world==null||!data.contains(RECOVERY_KEY,Tag.TAG_COMPOUND)||
                !l.snapshot().matches(world,dimension(l.level()),l.owner().getUUID(),l.body().getUUID(),maid.getUUID())||
                !GuardRecovery.exactActive(l.snapshot(),data.getCompound(RECOVERY_KEY)))return false;
            return applyRestore(maid,data,l.snapshot());
        } catch(ReflectiveOperationException|RuntimeException|LinkageError e){return false;}
    }

    private static boolean restore(TamableAnimal maid) {
        try {
            if(!isMaid(maid))return false;
            var data=entityData(maid);
            if(!data.contains(RECOVERY_KEY))return true;
            if(!data.contains(RECOVERY_KEY,Tag.TAG_COMPOUND))return false;
            var saved=GuardRecovery.parse(data.getCompound(RECOVERY_KEY));
            if(!(maid.level() instanceof ServerLevel level))return false;
            var key=worldKey(level);
            if(key==null||!saved.matches(key,dimension(level),saved.owner(),maid.getOwnerUUID(),maid.getUUID()))return false;
            var server=level.getServer();
            var owner=server.getPlayerList().getPlayer(saved.owner());
            var body=server.getPlayerList().getPlayer(saved.body());
            if(!(body instanceof NumenPlayer n)||owner==null||!localOwner(owner)||
                body.level()!=level||owner.level()!=level||n.resolveOwnerPlayer()!=owner||!maid.isTame())return false;
            return applyRestore(maid,data,saved);
        } catch (ReflectiveOperationException|RuntimeException|LinkageError failure) {return false;}
    }
    private static boolean applyRestore(TamableAnimal maid,CompoundTag data,GuardRecovery.Snapshot saved) {
        boolean done=GuardRecovery.both(()->{
            var tlm=new Tlm(maid);
            if(!GuardRestore.ownChange(tlm.taskId(),ATTACK,saved.task()))return true;
            tlm.task(tlm.findTask(saved.task()));
            return saved.task().equals(tlm.taskId());
        },()->{
            var tlm=new Tlm(maid);
            if(!GuardRestore.ownChange(tlm.shift(),ALL,saved.shift()))return true;
            tlm.shift(saved.shift());
            return saved.shift().equals(tlm.shift());
        });
        if(done)data.remove(RECOVERY_KEY);
        return done;
    }

    private static String dimension(ServerLevel level){return level.dimension().location().toString();}
    private static String worldKey(ServerLevel level){return worldKey(level,false);}
    private static String worldKey(ServerLevel level,boolean activeCompensation){
        var server=level.getServer();
        if(server.isDedicatedServer()||(!activeCompensation&&server.isPublished()))return null;
        try {
            var entry=server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
            if(Files.isSymbolicLink(entry))return null;
            var root=entry.toRealPath();
            var config=root.resolve("serverconfig");
            var manifest=config.resolve("worksite-observer.json");
            var anchor=config.resolve("craftai-guard-sacrificial.v2");
            if(!activeCompensation){
                if(!safeFile(manifest,config,root)||Files.size(manifest)>8192)return null;
                var fixture=JsonParser.parseString(Files.readString(manifest)).getAsJsonObject().get("isolated_fixture");
                if(fixture==null||!fixture.isJsonPrimitive()||!fixture.getAsJsonPrimitive().isBoolean()||!fixture.getAsBoolean())return null;
            }
            // This stamp is pre-provisioned outside Minecraft for one intended sacrificial path.
            // Neither a plain observer manifest nor an entity tag can create it.
            if(!safeFile(anchor,config,root)||Files.size(anchor)>160)return null;
            var lines=Files.readAllLines(anchor,StandardCharsets.UTF_8);
            if(lines.size()!=3||!lines.get(0).equals("craftai-guard-sacrificial-v2")||!lines.get(2).matches("[0-9a-f]{64}"))return null;
            var identity=GuardRecovery.uuid(lines.get(1));
            var bytes=(root.toString()+"\n"+identity).getBytes(StandardCharsets.UTF_8);
            var hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            return hash.equals(lines.get(2))?hash:null;
        }catch(Exception e){return null;}
    }
    private static boolean safeFile(Path path,Path parent,Path root)throws java.io.IOException{
        return !Files.isSymbolicLink(parent)&&parent.toRealPath().getParent().equals(root)&&
            Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS);
    }

    /** Optional adapter restricted to the proven TLM build; cannot select or attack an entity. */
    private static final class Tlm {
        final TamableAnimal maid;
        final Method setTask,getTask,setSchedule,getSchedule,findTask,taskUid,weapon,getHome;
        final Class<?> shiftType;
        Tlm(TamableAnimal maid) throws ReflectiveOperationException {
            this.maid=maid;
            var container=ModList.get().getModContainerById(MOD).orElseThrow();
            var info=container.getModInfo();
            var infoInterface=net.neoforged.fml.ModContainer.class.getMethod("getModInfo").getReturnType();
            var v=infoInterface.getMethod("getVersion").invoke(info).toString();
            if(!(v.equals("1.5.4")||v.equals("1.5.4-neoforge+mc1.21.1")))throw new IllegalStateException("unreviewed TLM build");
            var type=maid.getClass();var cl=type.getClassLoader();
            var taskType=Class.forName(PACKAGE+".api.task.IMaidTask",false,cl);
            var tasks=Class.forName(PACKAGE+".entity.task.TaskManager",false,cl);
            var attackType=Class.forName(PACKAGE+".entity.task.TaskAttack",false,cl);
            shiftType=Class.forName(PACKAGE+".entity.ai.brain.MaidSchedule",false,cl);
            setTask=type.getMethod("setTask",taskType);getTask=type.getMethod("getTask");
            getSchedule=type.getMethod("getSchedule");setSchedule=type.getMethod("setSchedule",shiftType);
            getHome=type.getMethod("isHomeModeEnable");
            findTask=tasks.getMethod("findTask",ResourceLocation.class);
            taskUid=taskType.getMethod("getUid");weapon=attackType.getMethod("isWeapon",type,ItemStack.class);
        }
        Object findTask(String id) throws ReflectiveOperationException {
            return ((Optional<?>)findTask.invoke(null,ResourceLocation.parse(id))).orElseThrow();
        }
        String taskId() throws ReflectiveOperationException{return taskUid.invoke(getTask.invoke(maid)).toString();}
        String shift() throws ReflectiveOperationException{return ((Enum<?>)getSchedule.invoke(maid)).name();}
        void task(Object task) throws ReflectiveOperationException{setTask.invoke(maid,task);}
        void shift(String name) throws ReflectiveOperationException{setSchedule.invoke(maid,shiftType.getField(name).get(null));}
        boolean homeMode() throws ReflectiveOperationException{return (boolean)getHome.invoke(maid);}
        boolean acceptsWeapon(Object attack) throws ReflectiveOperationException{return (boolean)weapon.invoke(attack,maid,maid.getMainHandItem());}
    }
}
