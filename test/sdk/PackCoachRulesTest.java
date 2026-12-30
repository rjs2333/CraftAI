package longlong.worksite;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public final class PackCoachRulesTest {
    public static void main(String[] args) throws Exception {
        // Three already credited can be the same three still in the bag, not six units.
        assert PackCoachRules.gap(8, 3, 3, false) == 5;
        assert PackCoachRules.gap(8, 3, 3, true) == 2;
        assert PackCoachRules.gap(8, 3, 5, true) == 0;
        assert PackCoachRules.gap(8, 8, 0, true) == -1;
        assert PackCoachRules.gap(8, -1, 3, false) == -1;
        assert PackCoachRules.gap(8, 0, -1, true) == -1;
        assert PackCoachRules.gap(Long.MAX_VALUE, 1, 1, false) == -1;

        Object root = new Object(), left = new Object(), right = new Object(), end = new Object();
        Object cycle = new Object(), loop = new Object(), broken = new Object();
        Map<Object, List<Object>> edges = new IdentityHashMap<>();
        edges.put(root, List.of());
        edges.put(left, List.of(root));
        edges.put(right, List.of(root));
        edges.put(end, List.of(left, right));
        edges.put(cycle, List.of(root, loop));
        edges.put(loop, List.of(cycle));
        edges.put(broken, List.of(new Object()));
        var paths = new PackCoachRules.Branches<>(edges::get);
        assert paths.verified(end);
        assert !paths.verified(cycle);
        assert !paths.verified(loop);
        assert !paths.verified(broken);
        assert paths.verified(right);

        var chain = new ArrayList<>();
        for (int i = 0; i < 65; i++) {
            chain.add(new Object());
            edges.put(chain.get(i), i == 0 ? List.of() : List.of(chain.get(i - 1)));
        }
        assert !paths.verified(chain.getLast());
        assert paths.verified(chain.get(1)) : "a deep branch must not poison a shallow one";
        var reloaded = new PackCoachRules.Branches<>(edges::get);
        assert reloaded.verified(chain.get(63));
        assert !reloaded.verified(chain.getLast());
        edges.put(root, List.of(end));
        assert !new PackCoachRules.Branches<>(edges::get).verified(end);
    }
}
