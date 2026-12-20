package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.pathing.world.Sight;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.util.Objects;
import java.util.OptionalLong;
import java.util.function.Function;

/** Only installed by an opt-in local client host and its typed optional Mekanism station verifier. */
final class LocatorOwnerInput implements LocatorServerLifecycle.OwnerAuthority {
    interface StationAccess {
        /** Must verify exact original native type and actual Mekanism dual UUID permissions. Metadata only. */
        boolean allowed(ServerPlayer owner,NumenPlayer companion,ServerLevel level,BlockPos point,BlockEntity station);
    }

    enum ApprovalStep {
        none,client_confirm_opened,client_declined,client_yes,client_context_denied,
        server_owner_missing,server_entered,owner_scope_denied,companion_missing,companion_ambiguous,
        owner_ray_denied,station_denied,lease_denied,attach_denied,server_bound
    }

    private volatile ApprovalStep approvalStep=ApprovalStep.none;
    void observeApproval(ApprovalStep phase){ approvalStep=phase; }
    ApprovalStep approvalStep(){ return approvalStep; }
    private boolean denied(ApprovalStep phase){ observeApproval(phase); return false; }

    private static final double RANGE=5.0;
    private final StationAccess station;
    private final LocatorServerLifecycle lifecycle;
    private final Function<NativePermit,AutoCloseable> attach;
    private AutoCloseable attached;
    private Grant active;
    private long generation,explicitWithdrawals;
    private record Grant(BlockPos point,LocatorWorldBoundary.Scope scope,LocatorOwnerWindow window,
                         LocatorServerLifecycle.Access access) {}

    LocatorOwnerInput(StationAccess station) { this(station,null); }

    LocatorOwnerInput(StationAccess station,Function<NativePermit,AutoCloseable> attach) {
        this.station=Objects.requireNonNull(station);
        this.attach=attach;
        this.lifecycle=new LocatorServerLifecycle(this);
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e)->{
            if (active!=null && active.scope.server()==e.getServer() && e.getServer().isSameThread()) invalidate();
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e)->actorLeft(e.getEntity()));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent e)->actorLeft(e.getEntity()));
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload e)->{
            if (e.getLevel() instanceof ServerLevel level && level.getServer().isSameThread()
                    && active!=null && active.scope.level()==level) invalidate();
        });
    }

    /** Not a command, packet handler or Lua method. Called only after integrated local input confirmation. */
    boolean approve(ServerPlayer owner,BlockPos at) {
        observeApproval(ApprovalStep.server_entered);
        if (owner==null || at==null || generation==Long.MAX_VALUE) return denied(ApprovalStep.owner_scope_denied);
        var level=owner.serverLevel();
        var game=level.getServer();
        if (!local(owner,level)) return denied(ApprovalStep.owner_scope_denied);
        revokeFromOwner(owner);
        NumenPlayer body=null;
        for (var player:game.getPlayerList().getPlayers()) {
            if (player instanceof NumenPlayer candidate && connected(owner,candidate,level)) {
                if (body!=null) return denied(ApprovalStep.companion_ambiguous); // require one actual body
                body=candidate;
            }
        }
        if (body==null) return denied(ApprovalStep.companion_missing);
        at=at.immutable();
        var boundary=new Loaded(level);
        if (!onOwnerRay(owner,at,boundary)) return denied(ApprovalStep.owner_ray_denied);
        var tile=visibleStation(owner,body,level,at,boundary);
        if (tile==null) return denied(ApprovalStep.station_denied);
        var scope=new LocatorWorldBoundary.Scope(game,level,owner,body);
        var proof=new LocatorWorldBoundary.Proof(scope,++generation);
        var window=new LocatorOwnerWindow(proof,tile,System.nanoTime());
        active=new Grant(at,scope,window,null);
        var access=lifecycle.open(owner,body,level);
        if (access==null) {
            invalidate();
            return denied(ApprovalStep.lease_denied);
        }
        var bound=new Grant(at,scope,window,access);
        active=bound;
        if (attach!=null) {
            try {
                var route=Objects.requireNonNull(attach.apply(new NativePermit(bound)));
                if (active!=bound) { route.close(); return denied(ApprovalStep.attach_denied); }
                attached=route;
            } catch (Exception refused) {
                invalidate();
                return denied(ApprovalStep.attach_denied);
            }
        }
        observeApproval(ApprovalStep.server_bound);
        return true;
    }

    /** Opaque package-local handle minted only after the real owner approval. It cannot renew itself. */
    final class NativePermit {
        private final Grant bound;
        private NativePermit(Grant bound) { this.bound=bound; }
        NumenPlayer body(){ return (NumenPlayer)bound.scope.companion(); }
        OptionalLong authority() {
            var level=(ServerLevel)bound.scope.level();
            if (!level.getServer().isSameThread() || active!=bound) return OptionalLong.empty();
            var proof=current((ServerPlayer)bound.scope.owner(),body(),level);
            return proof==null || active!=bound ? OptionalLong.empty():OptionalLong.of(proof.generation());
        }
        OptionalLong publication() {
            return authority().isEmpty()?OptionalLong.empty():bound.access.publication();
        }
        boolean approved(BlockPos at) { return bound.point.equals(at) && authority().isPresent(); }
    }

    private void revokeFromOwner(ServerPlayer owner) {
        if (owner!=null && local(owner,owner.serverLevel())) invalidate();
    }

    /** A trusted local keyboard action, not expiry/logout or a failed replacement. */
    void withdrawFromOwner(ServerPlayer owner) {
        var grant=active;
        if (owner==null || grant==null || grant.scope.owner()!=owner || !local(owner,owner.serverLevel())) return;
        var proof=current(owner,(NumenPlayer)grant.scope.companion(),owner.serverLevel());
        if (proof==null || active!=grant || explicitWithdrawals==Long.MAX_VALUE) return;
        invalidate();
        explicitWithdrawals++;
    }

    long withdrawals(){ return explicitWithdrawals; }

    @Override public LocatorWorldBoundary.Proof current(ServerPlayer owner,NumenPlayer body,ServerLevel level) {
        var grant=active;
        if (grant==null || !connected(owner,body,level)) return null;
        var current=new LocatorWorldBoundary.Scope(level.getServer(),level,owner,body);
        if (!grant.scope.same(current)) return null;
        var proof=grant.window.current(current,System.nanoTime(),()->grant.window.owns(
                visibleStation(owner,body,level,grant.point,new Loaded(level))));
        if (proof==null) invalidate();
        return proof;
    }

    // Package-private seal for host shutdown auditing; no outputs or coordinates.
    boolean holdsBinding() { return active!=null && active.access!=null; }

    // QA retains this observer across server stops; it cannot renew, mutate, or read game data.
    java.util.function.BooleanSupplier currentBindingProbe() {
        var grant=active;
        if (grant==null || grant.access==null) return ()->false;
        var captured=grant.access;
        return ()->{
            long before=captured.nativeResourceProbes();
            boolean current=captured.publication().isPresent();
            if (!current && before!=captured.nativeResourceProbes())
                throw new IllegalStateException("locator_retired_native_resource_read");
            return current;
        };
    }

    /** The next integration may use this only after current() and the lease publication guard. */
    BlockPos exactStation(ServerPlayer owner,NumenPlayer body,ServerLevel level) {
        var grant=active;
        if (grant==null || grant.access==null || current(owner,body,level)==null
                || grant.access.publication().isEmpty()) return null;
        return grant.point;
    }

    private void actorLeft(Object actor) {
        if (!(actor instanceof ServerPlayer player) || !player.serverLevel().getServer().isSameThread()) return;
        if (active!=null && (active.scope.owner()==actor || active.scope.companion()==actor)) invalidate();
    }

    private void invalidate() {
        var previous=active;
        active=null;
        var route=attached;
        attached=null;
        if (previous!=null) {
            previous.window.revoke();
            if (previous.access!=null) previous.access.close();
        }
        if (route!=null) try { route.close(); } catch (Exception withheld) { /* opaque authority is already burned */ }
    }

    private static boolean local(ServerPlayer owner,ServerLevel level) {
        var game=level.getServer();
        return game.isSameThread() && !game.isDedicatedServer() && !game.isPublished()
                && !(owner instanceof NumenPlayer) && owner.isAlive() && !owner.isRemoved()
                && level==owner.serverLevel() && game.isSingleplayerOwner(owner.getGameProfile())
                && game.getPlayerList().getPlayer(owner.getUUID())==owner;
    }
    private static boolean connected(ServerPlayer owner,NumenPlayer body,ServerLevel level) {
        return owner!=null && body!=null && level!=null && local(owner,level) && body.serverLevel()==level
                && body.isAlive() && !body.isRemoved() && body.resolveOwnerPlayer()==owner
                && owner.getUUID().equals(body.getOwnerUuid())
                && level.getServer().getPlayerList().getPlayer(body.getUUID())==body;
    }

    private static boolean onOwnerRay(ServerPlayer owner,BlockPos target,Loaded boundary) {
        if (!boundary.present(target)) return false;
        Vec3 eye=owner.getEyePosition();
        Vec3 end=eye.add(owner.getViewVector(1.0F).scale(RANGE));
        BlockHitResult hit=boundary.clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE,owner));
        return hit.getType()==HitResult.Type.BLOCK && target.equals(hit.getBlockPos());
    }

    private BlockEntity visibleStation(ServerPlayer owner,NumenPlayer body,ServerLevel level,BlockPos at,Loaded boundary) {
        if (!boundary.present(at) || !level.getWorldBorder().isWithinBounds(at)
                || !level.mayInteract(owner,at) || !level.mayInteract(body,at)
                || !visible(owner,at,boundary) || !visible(body,at,boundary)) return null;
        var tile=level.getBlockEntity(at);
        return tile!=null && !tile.isRemoved() && tile.getLevel()==level && at.equals(tile.getBlockPos())
                && station.allowed(owner,body,level,at,tile) ? tile:null;
    }
    private static boolean visible(ServerPlayer actor,BlockPos at,Loaded boundary) {
        Vec3 eye=actor.getEyePosition();
        if (eye.distanceToSqr(Vec3.atCenterOf(at))>RANGE*RANGE) return false;
        for (Vec3 face:Sight.faces(boundary,eye,at))
            if (Sight.trace(boundary,eye,face,at).clear(null)) return true;
        return false;
    }

    /** Bounded sight cannot load chunks or access block-entity payload along the ray. */
    private record Loaded(ServerLevel level) implements BlockGetter {
        boolean present(BlockPos p) {
            return !level.isOutsideBuildHeight(p) && level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4)!=null;
        }
        @Override public BlockEntity getBlockEntity(BlockPos p){ return null; }
        @Override public BlockState getBlockState(BlockPos p){ return present(p)?level.getBlockState(p):Blocks.BARRIER.defaultBlockState(); }
        @Override public FluidState getFluidState(BlockPos p){ return present(p)?level.getFluidState(p):Fluids.EMPTY.defaultFluidState(); }
        @Override public int getHeight(){ return level.getHeight(); }
        @Override public int getMinBuildHeight(){ return level.getMinBuildHeight(); }
    }
}
