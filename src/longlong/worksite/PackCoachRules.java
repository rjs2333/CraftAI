package longlong.worksite;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import longlong.ledger.BagTarget;

/** Rules for just the current query. No cached discoveries between teams, worlds or reloads. */
final class PackCoachRules {
    private PackCoachRules() {}

    // Holding tasks record a high-water mark. Only a consuming task takes earlier deliveries off the target.
    static long gap(long target, long progress, long bag, boolean consumes) {
        if (progress < 0 || progress >= target) return -1;
        long needed = consumes ? target - progress : target;
        return needed <= Integer.MAX_VALUE ? BagTarget.shortfall(bag, (int) needed) : -1;
    }

    @FunctionalInterface
    interface Parents<T> {
        List<T> read(T quest) throws ReflectiveOperationException;
    }

    /** FTB visibility and exclusion can recurse; check the actual objects before calling either. */
    static final class Branches<T> {
        private static final int MAX_DEPTH = 64;
        private final Parents<T> parents;
        private final Map<T, Integer> heights = new IdentityHashMap<>();

        Branches(Parents<T> parents) { this.parents = parents; }

        boolean verified(T quest) throws ReflectiveOperationException {
            return height(quest, MAX_DEPTH) > 0;
        }

        private int height(T quest, int remaining) throws ReflectiveOperationException {
            if (quest == null || remaining == 0) return 0;
            var known = heights.get(quest);
            if (known != null) return known <= remaining ? known : 0;
            heights.put(quest, 0); // Visiting it twice on this path is a cycle.
            List<T> dependencies = parents.read(quest);
            if (dependencies == null) return 0;
            int height = 1;
            for (var parent : dependencies) {
                int child = height(parent, remaining - 1);
                if (child == 0) {
                    heights.remove(quest); // A shorter path to this object may still fit the depth bound.
                    return 0;
                }
                height = Math.max(height, 1 + child);
            }
            heights.put(quest, height);
            return height;
        }
    }
}
