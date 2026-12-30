package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.entity.NumenPlayer;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Map;
import java.util.WeakHashMap;

/** Optional fixture-only owner gesture, not a tool available to MineAI or replay. No TLM classes linked. */
@EventBusSubscriber(modid="longlong_worksite_observer")
public final class OwnerLift {
    private static final String MARKER="craftai_lift_fixture";
    private static final ResourceLocation TLM_MAID=ResourceLocation.fromNamespaceAndPath("touhou_little_maid","maid");
    private static final int HOLD_TICKS=10;
    private static final Map<MinecraftServer,Lift> ACTIVE=new WeakHashMap<>();

    private record Lift(ServerPlayer owner, NumenPlayer rider, TamableAnimal maid, ServerLevel level, Vec3 pad, long deadline) {}
    private OwnerLift() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("craftai_fixture_lift")
            .requires(s->s.getEntity() instanceof ServerPlayer p && !(p instanceof NumenPlayer) &&
                         s.getServer().isSingleplayerOwner(p.getGameProfile()) && !s.getServer().isDedicatedServer() && !s.getServer().isPublished())
            .then(Commands.literal("pick").then(Commands.argument("maid",UuidArgument.uuid())
                .executes(c->pick(c.getSource().getPlayerOrException(), UuidArgument.getUuid(c,"maid")))))
            .then(Commands.literal("drop").executes(c->{
                var owner=c.getSource().getPlayerOrException();
                var server=owner.serverLevel().getServer();
                var lift=ACTIVE.get(server);
                if(lift==null||lift.owner()!=owner)return 0;
                return finish(server,lift)?1:0;
            })));
    }

    private static int pick(ServerPlayer owner, java.util.UUID maidId) {
        var level=owner.serverLevel();
        var server=level.getServer();
        var entity=level.getEntity(maidId);
        if (!(entity instanceof TamableAnimal maid) || !TLM_MAID.equals(BuiltInRegistries.ENTITY_TYPE.getKey(maid.getType())) ||
            !maid.getTags().contains(MARKER) || !maid.isAlive() || !maid.isTame() || maid.getOwnerUUID()==null ||
            !maid.isOrderedToSit() || maid.isVehicle() || maid.isPassenger() || maid.isOnFire() ||
            owner.distanceToSqr(maid)>16 || !owner.hasLineOfSight(maid) || ACTIVE.containsKey(server) ||
            !(server.getPlayerList().getPlayer(maid.getOwnerUUID()) instanceof NumenPlayer rider)) return 0;
        if(!allowed(owner,rider) || level!=rider.level() || rider.isPassenger() || rider.isVehicle() ||
            rider.isOnFire() || rider.isFreezing() || rider.getAirSupply()<=0 ||
            rider.getHealth()<=rider.getMaxHealth()/4 || rider.distanceToSqr(maid)>=4 ||
            !rider.hasLineOfSight(maid) || !safe(level,rider,rider.position()))return 0;
        var lift=new Lift(owner,rider,maid,level,rider.position(),level.getGameTime()+HOLD_TICKS);
        if(!rider.startRiding(maid))return 0;
        ACTIVE.put(server,lift);
        owner.sendSystemMessage(Component.literal("ourscraft fixture: MA is a passenger; release scheduled. No protection claim."));
        return 1;
    }

    private static boolean allowed(ServerPlayer owner,NumenPlayer rider) {
        var settings=Observer.authorized(rider, Feature.COOPERATION);
        return !owner.serverLevel().getServer().isPublished() && settings!=null && settings.fixtureLift() && settings.roles() && rider.resolveOwnerPlayer()==owner;
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        var server=event.getServer();
        var l=ACTIVE.get(server);
        if(l==null)return;
        if(l.rider().getVehicle()!=l.maid()){ACTIVE.remove(server);return;} // honor manual detach, never teleport it back
        if(l.level().getGameTime()>=l.deadline() || l.rider().level()!=l.level() ||
            l.maid().level()!=l.level() || !l.maid().isAlive() || !l.maid().isOrderedToSit() ||
            l.maid().isOnFire() || !l.maid().getTags().contains(MARKER) ||
            !l.rider().getUUID().equals(l.maid().getOwnerUUID()) ||
            l.rider().isOnFire() || l.rider().isFreezing() || l.rider().getAirSupply()<=0 ||
            l.owner()!=server.getPlayerList().getPlayer(l.owner().getUUID()) || !allowed(l.owner(),l.rider())) finish(server,l);
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        var l=ACTIVE.get(event.getServer());
        if(l!=null)finish(event.getServer(),l);
    }

    private static boolean finish(MinecraftServer server,Lift l) {
        ACTIVE.remove(server);
        var rider=l.rider();
        if(rider.getVehicle()!=l.maid())return false;
        // The vanilla collision query can ignore an entity in the same vehicle graph.
        // Detach first, then recompute current rider shape/position, recheck the pad and
        // independently reject living or collidable occupants (including the former maid).
        boolean nearbyBeforeDetach=rider.level()==l.level() && rider.distanceToSqr(l.pad())<9;
        boolean returnToPad=LiftRelease.detachThen(rider::stopRiding,
            ()->nearbyBeforeDetach && !rider.isPassenger() && rider.level()==l.level() &&
                rider.isAlive() && rider.distanceToSqr(l.pad())<9 && safe(l.level(),rider,l.pad()),
            ()->{
                rider.teleportTo(l.pad().x,l.pad().y,l.pad().z);
                rider.resetFallDistance();
            });
        l.owner().sendSystemMessage(Component.literal(returnToPad?
            "ourscraft fixture: released at the checked starting pad.":
            "ourscraft fixture: detached; safe pad unavailable, no relocation performed."));
        return returnToPad;
    }

    private static boolean safe(ServerLevel level,NumenPlayer rider,Vec3 p) {
        var cell=BlockPos.containing(p); var below=cell.below();
        if(!level.hasChunk(cell.getX()>>4,cell.getZ()>>4))return false;
        var floor=level.getBlockState(below);
        var landing=rider.getBoundingBox().move(p.subtract(rider.position()));
        return (floor.is(Blocks.STONE)||floor.is(Blocks.SMOOTH_STONE)||floor.is(Blocks.POLISHED_ANDESITE)) &&
            floor.isFaceSturdy(level,below,Direction.UP) &&
            level.getBlockState(cell).isAir() && level.getBlockState(cell.above()).isAir() &&
            level.getFluidState(cell).isEmpty()&&level.getFluidState(cell.above()).isEmpty()&&
            level.noCollision(rider,landing) &&
            level.getEntities(rider,landing,e->e.isAlive()&&!e.isSpectator()&&
                (e instanceof LivingEntity||e.canBeCollidedWith())).isEmpty();
    }
}
