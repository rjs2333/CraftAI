package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Objects;
import java.util.OptionalLong;

/** Candidate for a future authenticated local owner UI; deliberately not installed by the mod entry. */
final class LocatorServerLifecycle {
    /**
     * Formal owner UI must return the same opaque approval object while the exact approval is live.
     * Replace/withdraw synchronously on the logical server, with a strictly increasing generation.
     * Return null while unknown; never infer owner consent from login, OP, Lua, a fixture file or a clock.
     */
    interface OwnerAuthority {
        LocatorWorldBoundary.Proof current(ServerPlayer owner,NumenPlayer companion,ServerLevel level);
    }

    private final OwnerAuthority authority;
    private final LocatorWorldBoundary fence=new LocatorWorldBoundary();
    private MinecraftServer server;
    private Access live;

    LocatorServerLifecycle(OwnerAuthority authority) {
        this.authority=Objects.requireNonNull(authority);
        NeoForge.EVENT_BUS.addListener(this::started);
        NeoForge.EVENT_BUS.addListener(this::stopping);
        NeoForge.EVENT_BUS.addListener(this::logout);
        NeoForge.EVENT_BUS.addListener(this::changedDimension);
        NeoForge.EVENT_BUS.addListener(this::unloaded);
        NeoForge.EVENT_BUS.addListener(this::tick);
    }

    private void started(ServerStartedEvent event) {
        var next=event.getServer();
        if (!next.isSameThread() || next.isDedicatedServer() || next.isPublished() || next==server) return;
        clear();
        fence.started(next);
        server=next;
    }

    private void stopping(ServerStoppingEvent event) {
        if (event.getServer()!=server || !server.isSameThread()) return;
        clear();
        fence.stopped(server);
        server=null;
    }

    private void logout(PlayerEvent.PlayerLoggedOutEvent event) { left(event.getEntity()); }
    private void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) { left(event.getEntity()); }
    private void left(Object actor) {
        if (server==null || !server.isSameThread()) return;
        fence.actorLeft(actor);
        if (live!=null && (live.owner==actor || live.body==actor)) clear();
    }

    private void unloaded(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.getServer()!=server
                || !server.isSameThread()) return;
        fence.levelLeft(level);
        if (live!=null && live.level==level) clear();
    }

    private void tick(ServerTickEvent.Post event) {
        if (event.getServer()==server && live!=null) live.publication();
    }

    /** Only the future owner-authority host may bind; no symbol is registered as a Lua function. */
    Access open(ServerPlayer owner,NumenPlayer body,ServerLevel level) {
        if (live!=null || !EnrichmentLocatorLua.enabled()) return null;
        var actual=scope(owner,body,level);
        if (actual==null) return null;
        var proof=consent(owner,body,level);
        var grant=fence.open(proof,actual);
        if (grant==null) return null;
        live=new Access(owner,body,level,grant);
        return live.publication().isPresent()?live:null;
    }

    private LocatorWorldBoundary.Scope scope(ServerPlayer owner,NumenPlayer body,ServerLevel level) {
        if (level==null || owner==null || body==null || owner instanceof NumenPlayer) return null;
        var game=level.getServer();
        if (!game.isSameThread() || game!=server || game.isDedicatedServer() || game.isPublished()
                || owner.serverLevel()!=level || body.serverLevel()!=level
                || owner.isRemoved() || body.isRemoved() || !owner.isAlive() || !body.isAlive()
                || !game.isSingleplayerOwner(owner.getGameProfile())
                || body.resolveOwnerPlayer()!=owner || !owner.getUUID().equals(body.getOwnerUuid())
                || game.getPlayerList().getPlayer(owner.getUUID())!=owner
                || game.getPlayerList().getPlayer(body.getUUID())!=body) return null;
        return new LocatorWorldBoundary.Scope(game,level,owner,body);
    }

    private LocatorWorldBoundary.Proof consent(ServerPlayer owner,NumenPlayer body,ServerLevel level) {
        try { return authority.current(owner,body,level); }
        catch (RuntimeException withheld) { return null; }
    }

    private void clear() {
        var old=live;
        live=null;
        if (old!=null) old.lease.close();
    }

    final class Access implements AutoCloseable {
        private final ServerPlayer owner;
        private final NumenPlayer body;
        private final ServerLevel level;
        private final LocatorWorldBoundary.Lease lease;
        // Actual current-resource supplier deliveries, not calls that stop at the lifetime gate.
        private volatile long nativeResourceProbes;

        private Access(ServerPlayer owner,NumenPlayer body,ServerLevel level,LocatorWorldBoundary.Lease lease) {
            this.owner=owner;
            this.body=body;
            this.level=level;
            this.lease=lease;
        }

        /** Check before every native access, not only at the next tick.
         * Native publication is the current server ResourceManager AND actual level RecipeManager identity.
         * No guessed or model-reported "reload" event; no assertion about unobserved transitions.
         */
        OptionalLong publication() {
            if (!level.getServer().isSameThread() || live!=this) return OptionalLong.empty();
            var actual=scope(owner,body,level);
            if (actual==null) {
                clear();
                return OptionalLong.empty();
            }
            var proof=consent(owner,body,level);
            var published=lease.current(proof,actual,()->{
                nativeResourceProbes++;
                return new LocatorWorldBoundary.Published(level.getServer().getResourceManager(),level.getRecipeManager());
            });
            if (published.isEmpty()) clear();
            return published;
        }

        long nativeResourceProbes() { return nativeResourceProbes; }

        @Override public void close() {
            if (!level.getServer().isSameThread()) throw new IllegalStateException("locator_lifecycle_thread");
            if (live==this) clear();
        }
    }
}
