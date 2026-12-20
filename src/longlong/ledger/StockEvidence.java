package longlong.ledger;

import longlong.worksite.Policy;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A single read of explicitly approved stock sites. No index, storage engine,
 * world access or guessed quantities. Empty is meaningful only on full coverage.
 */
public record StockEvidence(Map<String, Long> totals) {
    public StockEvidence {
        totals = Map.copyOf(totals);
        totals.forEach((id, count) -> {
            if (!Policy.registryId(id) || count < 1) throw new IllegalArgumentException("invalid stock");
        });
    }

    public long count(String item) {
        return totals.getOrDefault(item, 0L);
    }

    public static Optional<StockEvidence> from(Policy.Scope scope, Policy.Snapshot observation) {
        if (observation.unknown() != 0 || observation.evidenceLimited() != 0
                || observation.stocks().isEmpty()) return Optional.empty();
        Set<Policy.Site> missing = scope.approved().stream()
                .filter(site -> site.kind() == Policy.Kind.STOCK).collect(Collectors.toSet());
        var groups = new HashMap<Integer, Boolean>();
        for (var row : observation.stocks()) {
            var site = new Policy.Site(new Policy.Cell(row.x(), row.y(), row.z()), Policy.Kind.STOCK, row.block());
            if (row.truncated() || !missing.remove(site) || groups.put(row.slotGroup(), row.observedEmpty()) != null)
                return Optional.empty();
        }
        // Policy omits distant sites entirely. Never compare different subsets.
        if (!missing.isEmpty() || observation.visibleStock() != groups.size()) return Optional.empty();
        var totals = new HashMap<String, Long>();
        var present = new java.util.HashSet<Integer>();
        for (var item : observation.items()) {
            if (!Boolean.FALSE.equals(groups.get(item.slotGroup())) || item.quantity() < 1)
                return Optional.empty();
            present.add(item.slotGroup());
            totals.merge(item.id(), item.quantity(), Math::addExact);
        }
        if (present.size() != groups.values().stream().filter(empty -> !empty).count()) return Optional.empty();
        return Optional.of(new StockEvidence(totals));
    }
}
