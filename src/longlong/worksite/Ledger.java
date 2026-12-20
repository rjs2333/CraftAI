package longlong.worksite;

import java.io.IOException;
import java.util.*;

import longlong.worksite.Observer.Session;
import longlong.worksite.Policy.*;
import longlong.worksite.LedgerStore.Revision;
import longlong.worksite.LedgerApi.*;

/** Bounded per-site observation history, never a live inventory or a transfer log. */
final class Ledger {
    private Ledger() {}
    static final long STALE_TICKS = 1200;

    static String recordSurvey(Session session, Snapshot snapshot) {
        try {
            var store = new LedgerStore(session.context());
            var old = store.read();
            var updated = merge(session, old, snapshot);
            if (updated.equals(old)) return "unchanged";
            store.write(updated);
            return "saved";
        } catch (IOException | RuntimeException ex) {
            // Do not overwrite unreadable history or lose the otherwise usable live survey.
            return "storage_error";
        }
    }

    private static List<Revision> merge(Session session, List<Revision> old, Snapshot snapshot) {
        long now = session.context().tick();
        var result = new ArrayList<Revision>();
        var fresh = new HashMap<Cell,Revision>();
        for (StockRow row : snapshot.stocks()) {
            Cell at = new Cell(row.x(), row.y(), row.z());
            var counts = new TreeMap<String,Long>();
            for (ItemRow item : snapshot.items())
                if (item.slotGroup() == row.slotGroup()) counts.put(item.id(),item.quantity());
            Revision revision = new Revision(new Site(at,Kind.STOCK,row.block()),now,row.truncated(),counts);
            result.add(revision);
            fresh.put(at,revision);
        }

        var allowed = session.settings().scope().approved();
        var depths = new HashMap<Cell,Integer>();
        fresh.keySet().forEach(at -> depths.put(at,1));
        var encountered = new HashSet<Cell>();
        for (Revision previous : old) {
            if (previous.tick() > now || !allowed.contains(previous.site())) continue;
            Cell at = previous.site().at();
            Revision current = fresh.get(at);
            // Withheld sites must not expose old rows. Distant and budget-skipped sites are unmodified.
            if (current == null && snapshot.attemptedStock().contains(at)) continue;
            // Re-observing identical contents advances the timestamp, without consuming history.
            if (encountered.add(at) && current != null && previous.items().equals(current.items())
                    && previous.truncated() == current.truncated()) continue;
            if (depths.merge(at,1,Integer::sum) <= LedgerStore.DEPTH) result.add(previous);
        }
        // Stable sort keeps the newest revision first for multiple changes at the same tick/site.
        result.sort(Comparator.comparingLong(Revision::tick).reversed()
                .thenComparingInt(r -> r.site().at().x())
                .thenComparingInt(r -> r.site().at().y())
                .thenComparingInt(r -> r.site().at().z()));
        return result;
    }

    static LedgerResult search(Session session, Query query, java.util.function.Supplier<Snapshot> current) {
        int limit = query.limit().orElse(8), offset = query.offset().orElse(0);
        if (limit < 1 || limit > 16 || offset < 0 || query.item().length() > 100)
            return LedgerApi.error("invalid_query");
        String key = query.item().strip().toLowerCase(Locale.ROOT);
        boolean all = key.equals("*"), exact = key.contains(":");
        if (!all && !(exact ? Policy.registryId(key) : key.matches("[a-z0-9_./-]+")))
            return LedgerApi.error("invalid_query");

        Cell location = null;
        if (query.at().isPresent()) {
            String coords = query.at().get();
            if (coords.length()>48) return LedgerApi.error("invalid_query");
            String[] parts = coords.split(",",-1);
            if (parts.length!=3) return LedgerApi.error("invalid_query");
            try {
                location = new Cell(Integer.parseInt(parts[0].strip()), Integer.parseInt(parts[1].strip()),
                        Integer.parseInt(parts[2].strip()));
            } catch (NumberFormatException ex) {
                return LedgerApi.error("invalid_query");
            }
        }

        var context = session.context();
        List<Revision> rows;
        try {
            rows = new LedgerStore(context).read();
        } catch (IOException | RuntimeException ex) {
            return LedgerApi.error("storage_error");
        }
        var approved = session.settings().scope().approved();
        int selectedSites = 0;
        for (Site site : approved)
            if (site.kind() == Kind.STOCK && (location == null || location.equals(site.at()))) selectedSites++;
        var candidates = rows.stream().filter(row -> row.tick() <= context.tick()
                && approved.contains(row.site())).toList();
        if (!candidates.isEmpty()) {
            try {
                candidates = longlong.ledger.FlintVisibility.restrict(candidates, Revision::site, current.get());
            } catch (RuntimeException failure) {
                return LedgerApi.error("scope_unavailable");
            }
        }
        var seen = new HashSet<Site>();
        var hits = new ArrayList<LedgerHit>();
        int matched = 0;
        long latestTotal = 0;
        int completeSelected = 0;
        // Stable disk order: newest survey first, then coordinates and lexical item ID.
        for (Revision row : candidates) {
            Site site = row.site();
            Cell at = site.at();
            boolean latest = seen.add(site);
            if (!latest && !query.history().orElse(false)) continue;
            if (location != null && !location.equals(at)) continue;
            if (latest && !row.truncated()) completeSelected++;
            boolean empty = row.items().isEmpty();
            Map<String,Long> items = empty ? Map.of("",0L) : row.items();
            for (var item : items.entrySet()) {
                String id = item.getKey();
                if (!all && !(exact ? id.equals(key) : id.contains(key))) continue;
                if (latest && exact) latestTotal += item.getValue();
                if (matched++ < offset || hits.size() >= limit) continue;
                long age = context.tick()-row.tick();
                hits.add(new LedgerHit(site.expectedBlock(),at.x(),at.y(),at.z(),id,item.getValue(),
                        empty,row.truncated(),latest,row.tick(),age,age >= STALE_TICKS));
            }
        }
        String status = seen.isEmpty() ? "no_history" : matched==0 ? "no_match" : "matches";
        int next = hits.size() < matched-offset ? offset+hits.size() : -1;
        boolean incomplete = selectedSites == 0 || completeSelected != selectedSites;
        long reportedTotal = exact && (latestTotal > 0 || !incomplete) ? latestTotal : -1;
        return new LedgerResult(status,context.dimension(),"workshop.survey.inspect",true,
                incomplete,matched,reportedTotal,next,List.copyOf(hits));
    }
}
