package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import longlong.learning.EnrichmentLocator;
import net.minecraft.server.level.ServerLevel;

import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Local opt-in Lua entry for the verified enrichment locator. No recipe/coordinates/identity persist. */
public final class EnrichmentLocatorLua {
    static final String PROPERTY="craftai.learning.enrichment.lua";
    private static final boolean ENABLED=Boolean.getBoolean(PROPERTY);
    private static final int LIMIT=32;
    private static final Map<UUID,WeakReference<Lease>> leases=new HashMap<>();

    private EnrichmentLocatorLua() {}
    static boolean enabled(){ return ENABLED; }

    public record EnrichmentLocatorPoint(@Doc("Exact approved station x") double x,
                           @Doc("Exact approved station y") double y,
                           @Doc("Exact approved station z") double z) {}

    public record EnrichmentLocatorReply(@Doc("current_recipe, unavailable, no_current_route or invalid_position") String status,
                         @Doc("Current effective recipe ID; otherwise empty") String recipe,
                         @Doc("Current input item ID; otherwise empty") String input,
                         @Doc("Items per operation; -1 when unknown") int consume,
                         @Doc("Declared output item ID; otherwise empty") String output,
                         @Doc("Declared units per operation; -1 when unknown") int yield) {}

    /** Pure identity/lifetime gate. Wall time is monotonic; game tick rollback also invalidates. */
    static final class Fence {
        private final Object body,level,policy;
        private final long installed,ttl;
        private long lastTick;
        private volatile boolean invalidated;
        Fence(Object body,Object level,Object policy,long mono,long tick,Duration lifetime) {
            if (body==null || level==null || policy==null || tick<0 || lifetime==null
                    || lifetime.compareTo(Duration.ofSeconds(1))<0 || lifetime.compareTo(Duration.ofMinutes(30))>0)
                throw new IllegalArgumentException("locator_lease_lifetime_or_scope");
            this.body=body; this.level=level; this.policy=policy;
            installed=mono; ttl=lifetime.toNanos(); lastTick=tick;
        }
        boolean expired(long mono) {
            long elapsed=mono-installed;
            return elapsed<0 || elapsed>=ttl;
        }
        void invalidate(){ invalidated=true; }
        boolean allows(Object currentBody,Object currentLevel,Object currentPolicy,long mono,long tick) {
            if (invalidated || expired(mono) || currentBody!=body || currentLevel!=level
                    || !policy.equals(currentPolicy) || tick<lastTick) {
                invalidate();
                return false;
            }
            lastTick=tick;
            return true;
        }
    }

    /** Hold this lease on the trusted logical server and close it on task-host shutdown. */
    static final class Lease implements AutoCloseable {
        private final NumenPlayer body;
        private final ServerLevel level;
        private final Fence fence;
        private final BooleanSupplier authorizationUnchanged;
        private final Supplier<?> currentPolicy;
        private final Supplier<EnrichmentLocator.Session> fresh;
        private Lease(NumenPlayer body,ServerLevel level,Object policy,Duration life,
                      Supplier<?> currentPolicy,BooleanSupplier authorizationUnchanged,Supplier<EnrichmentLocator.Session> fresh) {
            this.body=body; this.level=level; this.fresh=fresh;
            this.authorizationUnchanged=authorizationUnchanged; this.currentPolicy=currentPolicy;
            this.fence=new Fence(body,level,policy,System.nanoTime(),level.getGameTime(),life);
        }
        @Override public void close() {
            if (!level.getServer().isSameThread()) throw new IllegalStateException("locator_host_thread");
            remove(this);
        }
    }

    /** Only the companion-bound native host adapter in this package can install a route. */
    static Lease install(NumenPlayer body,Duration lifetime,BooleanSupplier authorizationUnchanged,
                         Supplier<EnrichmentLocator.Session> fresh) {
        if (!ENABLED || body==null || fresh==null || authorizationUnchanged==null)
            throw new IllegalStateException("locator_host_disabled");
        var level=body.serverLevel();
        if (!live(body,level)) throw new IllegalStateException("locator_host_unavailable");
        var policy=Observer.authorized(body);
        if (policy==null || !policy.bag() || !authorizationUnchanged.getAsBoolean())
            throw new IllegalStateException("locator_host_unavailable");
        return bind(new Lease(body,level,policy,lifetime,()->Observer.authorized(body),authorizationUnchanged,fresh));
    }

    /** Only the exact opaque owner scope can open this non-fixture path; no policy files are consulted. */
    static Lease installOwner(LocatorOwnerInput.NativePermit grant,Duration lifetime,
                              Supplier<EnrichmentLocator.Session> fresh) {
        if (!ENABLED || grant==null || fresh==null) throw new IllegalStateException("locator_host_disabled");
        var body=grant.body();
        var level=body.serverLevel();
        if (!live(body,level) || grant.authority().isEmpty()) throw new IllegalStateException("locator_host_unavailable");
        return bind(new Lease(body,level,grant,lifetime,()->grant.authority().isPresent()?grant:null,
                ()->grant.authority().isPresent(),fresh));
    }

    private static Lease bind(Lease value) {
        var body=value.body;
        synchronized(leases) {
            long now=System.nanoTime();
            leases.values().removeIf(ref->{var old=ref.get(); return old==null || old.fence.expired(now);});
            if (leases.containsKey(body.getUUID()) || leases.size()>=LIMIT)
                throw new IllegalStateException("locator_host_scope_already_bound_or_full");
            leases.put(body.getUUID(),new WeakReference<>(value));
        }
        return value;
    }

    private static void remove(Lease lease) {
        synchronized(leases) {
            lease.fence.invalidate();
            var current=leases.get(lease.body.getUUID());
            if (current!=null && current.get()==lease) leases.remove(lease.body.getUUID());
        }
    }

    @Fn("Read the current effective iron-dust route at exactly this approved Mekanism enrichment chamber.")
    @Example("return workshop.enrichment_locator.read(10, 64, 12)")
    @Note("Available only when the trusted local host enables this tool and binds this exact companion.")
    @Note("A successful read may remember only this machine's location in memory. No items, power or settings are changed.")
    public static EnrichmentLocatorReply read(ServerCall call,EnrichmentLocatorPoint at) {
        if (!ENABLED || call==null || call.isReplay()) return withheld("unavailable");
        final EnrichmentLocator.Point point;
        try { point=point(at); } catch (IllegalArgumentException bad) { return withheld("invalid_position"); }
        return dispatch(call.her(),point);
    }

    @Fn("Re-check the current recipe at the remembered approved enrichment chamber, if it is still the same machine.")
    @Example("return workshop.enrichment_locator.recall()")
    @Note("Rechecks access, original machine instance, current recipe, power and inventory. Never returns a stored recipe.")
    public static EnrichmentLocatorReply recall(ServerCall call) {
        if (!ENABLED || call==null || call.isReplay()) return withheld("unavailable");
        return dispatch(call.her(),null);
    }

    private static EnrichmentLocatorReply dispatch(NumenPlayer body,EnrichmentLocator.Point point) {
        if (body==null) return withheld("unavailable");
        var level=body.serverLevel();
        if (!live(body,level)) return withheld("unavailable");
        final Lease lease;
        synchronized(leases) {
            var ref=leases.get(body.getUUID());
            lease=ref==null?null:ref.get();
        }
        if (lease==null) return withheld("unavailable");
        long now=System.nanoTime();
        if (lease.body!=body || lease.level!=level || lease.fence.expired(now)) {
            remove(lease);
            return withheld("unavailable");
        }
        // Revalidate UUID indirectly by lookup and body/level directly by identity. No old policy survives
        // observed change/revocation. Only the native adapter can attest the current authority epoch.
        try {
            if (!ready(lease.fence,body,level,lease.currentPolicy.get(),System.nanoTime(),level.getGameTime(),
                    lease.authorizationUnchanged)) {
                remove(lease);
                return withheld("unavailable");
            }
            return execute(lease.fresh.get(),point);
        } catch (RuntimeException unavailable) {
            remove(lease);
            return withheld("unavailable");
        }
    }

    static boolean ready(Fence fence,Object body,Object level,Object policy,long mono,long tick,
                         BooleanSupplier authorizationUnchanged) {
        if (!fence.allows(body,level,policy,mono,tick)) return false;
        if (authorizationUnchanged.getAsBoolean()) return true;
        fence.invalidate();
        return false;
    }

    /** Shared by the server API and the offline VM test with a substitute native port. */
    static EnrichmentLocatorReply execute(EnrichmentLocator.Session session,EnrichmentLocator.Point exact) {
        if (session==null) return withheld("unavailable");
        // Never fall back to a remembered machine after an explicit request.
        var r=exact!=null?session.read(exact):session.recall();
        if (r.status()!=EnrichmentLocator.Status.READ_CURRENT || r.route()==null)
            return withheld(r.status()==EnrichmentLocator.Status.NO_VIABLE_ROUTE?"no_current_route":"unavailable");
        var v=r.route();
        return new EnrichmentLocatorReply("current_recipe",v.recipe(),v.input(),v.consume(),v.output(),v.yield());
    }

    static EnrichmentLocator.Point point(EnrichmentLocatorPoint at) {
        if (at==null) throw new IllegalArgumentException("locator_position");
        return new EnrichmentLocator.Point(integer(at.x()),integer(at.y()),integer(at.z()));
    }
    private static int integer(double v) {
        if (!Double.isFinite(v) || v!=Math.rint(v) || v<Integer.MIN_VALUE || v>Integer.MAX_VALUE)
            throw new IllegalArgumentException("locator_position");
        return (int)v;
    }
    private static boolean live(NumenPlayer body,ServerLevel level) {
        return level!=null && level.getServer().isSameThread() && !level.getServer().isDedicatedServer()
                && body.serverLevel()==level && !body.isRemoved() && body.isAlive()
                && level.getServer().getPlayerList().getPlayer(body.getUUID())==body;
    }
    private static EnrichmentLocatorReply withheld(String s) { return new EnrichmentLocatorReply(s,"","",-1,"",-1); }
}
