package longlong.ledger;

import longlong.worksite.Policy;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Apply to Flint's unpaged rows for the current world/dimension/owner/companion,
 * before search, pagination, hints, totals or raw replies. A missing current
 * observation grants no access. No separate storage or fallback chest index.
 */
public final class FlintVisibility {
    private FlintVisibility() {}

    public static <T> List<T> restrict(List<T> scopedRows, Function<T, Policy.Site> identity,
                                       Policy.Snapshot current) {
        if (current == null || current.stocks().isEmpty()) return List.of();
        Set<Policy.Site> readable = new HashSet<>();
        for (var row : current.stocks()) {
            if (!row.truncated()) {
                readable.add(new Policy.Site(new Policy.Cell(row.x(), row.y(), row.z()),
                        Policy.Kind.STOCK, row.block()));
            }
        }
        return scopedRows.stream().filter(hit -> readable.contains(identity.apply(hit))).toList();
    }
}
