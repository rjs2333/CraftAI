package longlong.worksite;

import java.util.OptionalLong;
import java.util.function.Supplier;

/** Logical-server-owned in-memory fence; object identities are never cross-save IDs. */
final class LocatorWorldBoundary {
    record Scope(Object server,Object level,Object owner,Object companion) {
        Scope {
            if (server==null || level==null || owner==null || companion==null || owner==companion)
                throw new IllegalArgumentException("locator_boundary_scope");
        }
        boolean same(Scope actual) {
            return actual!=null && server==actual.server && level==actual.level
                    && owner==actual.owner && companion==actual.companion;
        }
    }
    record Published(Object resources,Object recipes) {}
    record Proof(Scope scope,long generation) {
        Proof {
            if (scope==null || generation<=0) throw new IllegalArgumentException("locator_boundary_owner_generation");
        }
    }

    private Object server;
    private long consumed;
    private Lease current;

    void started(Object actual) {
        if (actual==null || actual==server) return;
        retire();
        server=actual;
        consumed=0;
    }

    void stopped(Object actual) {
        if (actual==null || actual!=server) return;
        retire();
        server=null;
        consumed=0;
    }

    void levelLeft(Object actual) {
        if (current!=null && current.proof.scope.level==actual) retire();
    }

    void actorLeft(Object actual) {
        if (current!=null && (current.proof.scope.owner==actual || current.proof.scope.companion==actual)) retire();
    }

    Lease open(Proof proof,Scope exact) {
        if (proof==null || !proof.scope.same(exact) || exact.server!=server
                || proof.generation<=consumed || current!=null) return null;
        consumed=proof.generation;
        current=new Lease(proof);
        return current;
    }

    private void retire() {
        var old=current;
        if (old!=null) old.close();
    }

    final class Lease implements AutoCloseable {
        private final Proof proof;
        private boolean closed;
        private Object resources,recipes;
        private long publication;
        private Lease(Proof proof){ this.proof=proof; }
        @Override public void close() {
            closed=true;
            resources=null;
            recipes=null;
            if (current==this) current=null;
        }
        OptionalLong current(Proof trusted,Scope exact,Supplier<Published> nativePublication) {
            if (closed || current!=this || proof!=trusted || !proof.scope.same(exact)
                    || exact.server!=server) {
                close();
                return OptionalLong.empty();
            }
            Published published;
            try { published=nativePublication.get(); }
            catch (RuntimeException unknown) { published=null; }
            if (published==null || published.resources==null || published.recipes==null) {
                close();
                return OptionalLong.empty();
            }
            if (resources!=null && (resources!=published.resources || recipes!=published.recipes)) {
                if (publication==Long.MAX_VALUE) {
                    close();
                    return OptionalLong.empty();
                }
                publication++;
            }
            resources=published.resources;
            recipes=published.recipes;
            return OptionalLong.of(publication);
        }
    }
}
