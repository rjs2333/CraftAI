package longlong.learning;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Minimal ephemeral enrichment-station locator, independent of model protocol and game classes.
 * The typed native Bridge is a trust boundary, not a model/tool payload. No command or write API.
 */
public final class EnrichmentLocator {
    public static final String BLOCK = "mekanism:enrichment_chamber";
    public static final String TARGET = "mekanism:dust_iron";
    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final int MAX_SCOPES = 32;
    private static final long REGISTRATION_TICKS = 1200;
    private static final UUID NIL = new UUID(0,0);

    private EnrichmentLocator() {}

    public enum Status {
        READ_CURRENT, LOCATOR_SAVED, LOCATOR_UNCHANGED, NO_LOCATOR, NOT_AVAILABLE,
        NOT_CURRENT, NO_VIABLE_ROUTE
    }

    public record Scope(UUID worldInstance, String dimension, UUID owner, UUID companion) {
        public Scope {
            require(uuid(worldInstance) && id(dimension) && uuid(owner) && uuid(companion)
                    && !owner.equals(companion));
        }
    }
    public record Point(int x, int y, int z) {
        public Point {
            require(x>=-29_999_984 && x<=29_999_984 && z>=-29_999_984 && z<=29_999_984 && y>=-2048 && y<=2047);
        }
    }
    public record Grant(Scope scope, long authorizationEpoch) {
        public Grant { require(scope!=null && authorizationEpoch>=0); }
    }
    public record Placement(Point at, UUID instance, String block) {
        public Placement { require(at!=null && uuid(instance) && BLOCK.equals(block)); }
    }
    public record Site(Placement placement, long tick, long reloadEpoch) {
        public Site { require(placement!=null && tick>=0 && reloadEpoch>=0); }
    }
    public record Route(String recipe, String input, int consume, String output, int yield) {
        public Route { require(id(recipe) && id(input) && consume>0 && TARGET.equals(output) && yield>0); }
    }
    public record NativeRead(Site site, long readSequence, Route route, boolean powered,
                             boolean outputClear, int available) {
        public NativeRead { require(site!=null && readSequence>=0 && route!=null && available>=0); }
    }
    public record Reply(Status status, Route route, UUID observation) {
        private static Reply with(Status status) { return new Reply(status,null,null); }
    }

    public interface Bridge {
        // Check current live owner/body/world/dimension and revoke via monotonic authorizationEpoch.
        Optional<Grant> authorize(Scope scope);
        // On logical server: check site approval/visibility/reach/load before touching machine identity.
        Optional<Site> approvedSite(Grant grant, Point at);
        // Read RecipeManager and live power/output/companion stock. Unique effective route only.
        // Reuse neither an old recipe object nor an old sample ID. No side effects or filesystem writes.
        Optional<NativeRead> readOnce(Grant grant, Site site);
    }

    // A locator retains placement only. Even pending receipts contain no recipe or inventory values.
    private record Pending(UUID ticket, long authority, Site site) {}
    private record Access(Window window, Grant grant) {}
    private static final class Window {
        long epoch=-1, readSequence=-1, tick=-1, reload=-1, revision=0;
        Placement locator;
    }

    /** Construct on logical server thread, once per live server, without a durable backing store. */
    public static final class Store {
        private final Map<Scope,Window> windows = new HashMap<>();
        private final Thread thread = Thread.currentThread();
        public Session session(Scope scope, Bridge bridge) { return new Session(this,scope,bridge,false); }
        /** Trusted local host opt-in, not chosen by a model. A successful direct read remembers only its placement. */
        public Session automaticSession(Scope scope, Bridge bridge) { return new Session(this,scope,bridge,true); }
        private boolean here() { return Thread.currentThread()==thread; }
        private Window window(Scope scope) {
            var known=windows.get(scope);
            if (known!=null || windows.size()>=MAX_SCOPES) return known;
            var created=new Window();
            windows.put(scope,created);
            return created;
        }
    }

    public static final class Session {
        private final Store store;
        private final Scope scope;
        private final Bridge bridge;
        private final boolean automatic;
        private Pending pending;
        private long revision=-1;
        private Session(Store store, Scope scope, Bridge bridge,boolean automatic) {
            this.store=store;
            this.scope=Objects.requireNonNull(scope);
            this.bridge=Objects.requireNonNull(bridge);
            this.automatic=automatic;
        }

        public Reply read(Point at) {
            if (at==null) return Reply.with(Status.NOT_AVAILABLE);
            return search(at);
        }

        /** The cold and warm operations both do one new authorized recipe query if a site is available. */
        public Reply recall() { return search(null); }

        public Reply remember(UUID ticket) {
            if (automatic || !store.here()) return Reply.with(Status.NOT_AVAILABLE);
            try {
                var liveAccess=authorized();
                if (liveAccess==null) return Reply.with(Status.NOT_AVAILABLE);
                var w=liveAccess.window;
                var grant=liveAccess.grant;
                var prior=pending;
                pending=null; // the session-owned registration ticket is single use
                if (prior==null || !prior.ticket.equals(ticket) || prior.authority!=grant.authorizationEpoch)
                    return Reply.with(Status.NOT_CURRENT);
                var live=bridge.approvedSite(grant,prior.site.placement.at).orElse(null);
                if (!same(live,prior.site.placement) || live.reloadEpoch!=prior.site.reloadEpoch
                        || live.tick<prior.site.tick || live.tick-prior.site.tick>REGISTRATION_TICKS
                        || !clock(w,live))
                    return Reply.with(Status.NOT_CURRENT);
                boolean same=live.placement.equals(w.locator);
                w.locator=live.placement;
                return Reply.with(same?Status.LOCATOR_UNCHANGED:Status.LOCATOR_SAVED);
            } catch (RuntimeException absent) {
                pending=null;
                return Reply.with(Status.NOT_AVAILABLE);
            }
        }

        private Reply search(Point explicit) {
            if (!store.here()) return Reply.with(Status.NOT_AVAILABLE);
            pending=null;
            try {
                var liveAccess=authorized();
                if (liveAccess==null) return Reply.with(Status.NOT_AVAILABLE);
                var w=liveAccess.window;
                var grant=liveAccess.grant;
                var note=explicit==null?w.locator:null;
                if (explicit==null && note==null) return Reply.with(Status.NO_LOCATOR);
                var at=explicit!=null?explicit:note.at;
                var site=bridge.approvedSite(grant,at).orElse(null);
                if (site==null || !site.placement.at.equals(at) || (note!=null && !same(site,note))) {
                    if (note!=null) w.locator=null;
                    return Reply.with(Status.NO_LOCATOR);
                }
                if (!clock(w,site)) return Reply.with(Status.NOT_CURRENT);
                var current=bridge.readOnce(grant,site).orElse(null);
                if (current==null) return Reply.with(Status.NO_VIABLE_ROUTE);
                if (!current.site.equals(site) || current.readSequence<=w.readSequence)
                    return Reply.with(Status.NOT_CURRENT);
                w.readSequence=current.readSequence;
                if (!current.powered || !current.outputClear || current.available<current.route.consume)
                    return Reply.with(Status.NO_VIABLE_ROUTE);
                var ticket=UUID.randomUUID();
                if (automatic) {
                    // Reuse this operation's freshly authorized read. No second tool or native callback.
                    // A recalled or failed read does not replace the locator; never retain the returned route.
                    if (explicit!=null) w.locator=site.placement;
                } else {
                    pending=new Pending(ticket,w.epoch,site);
                }
                return new Reply(Status.READ_CURRENT,current.route,ticket);
            } catch (RuntimeException absent) {
                return Reply.with(Status.NOT_AVAILABLE);
            }
        }

        private Access authorized() {
            var w=store.windows.get(scope);
            final Grant result;
            try {
                result=bridge.authorize(scope).orElse(null);
            } catch (RuntimeException failed) {
                if (w!=null) invalidate(w);
                throw failed;
            }
            if (result==null || !scope.equals(result.scope) || (w!=null && result.authorizationEpoch<w.epoch)) {
                if (w!=null) invalidate(w);
                return null;
            }
            if (w==null) w=store.window(scope);
            if (w==null) return null;
            if (w.epoch!=result.authorizationEpoch) {
                invalidate(w);
                w.epoch=result.authorizationEpoch;
            }
            if (revision!=w.revision) {
                pending=null;
                revision=w.revision;
            }
            return new Access(w,result);
        }

        private void invalidate(Window w) {
            pending=null;
            w.locator=null;
            w.revision++;
        }

        private boolean clock(Window w,Site site) {
            if (site.tick<w.tick || site.reloadEpoch<w.reload) {
                invalidate(w);
                return false;
            }
            w.tick=site.tick;
            w.reload=site.reloadEpoch;
            return true;
        }
    }

    private static boolean same(Site site, Placement placement) {
        return site!=null && site.placement.equals(placement);
    }
    private static boolean uuid(UUID value) { return value!=null && !NIL.equals(value); }
    private static boolean id(String value) { return value!=null && value.length()<=128 && ID.matcher(value).matches(); }
    private static void require(boolean ok) { if (!ok) throw new IllegalArgumentException("invalid native locator shape"); }
}
