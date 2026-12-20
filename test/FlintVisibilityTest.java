import longlong.ledger.FlintVisibility;
import longlong.worksite.Policy;
import java.util.List;
import static longlong.worksite.Policy.*;

public final class FlintVisibilityTest {
    record Hit(Site site, String id, int count) {}

    public static void main(String[] args) {
        var a = PolicyTest.stock(1);
        var b = PolicyTest.stock(2);
        var scope = new Scope(6, List.of(a, b));
        var view = new PolicyTest.View();
        view.add(a, List.of(new Policy.Stack("dummy:common", 3), new Policy.Stack("dummy:unique", 53)));
        view.add(b, List.of(new Policy.Stack("dummy:common", 5)));
        var hits = List.of(new Hit(a, "dummy:unique", 53), new Hit(a, "dummy:common", 3),
                new Hit(b, "dummy:common", 5));
        var allowed = observe(PolicyTest.ORIGIN, scope, view);
        assert FlintVisibility.restrict(hits, Hit::site, allowed).equals(hits);
        assert FlintVisibility.restrict(hits, Hit::site, null).isEmpty();
        var stillOpen = hits.subList(2, 3);
        for (String reason : List.of("locked", "revoked", "removed", "unloaded", "occluded", "replaced")) {
            var now = new PolicyTest.View();
            now.add(a, List.of(new Policy.Stack("dummy:common", 41)));
            now.add(b, List.of(new Policy.Stack("dummy:common", 5)));
            var liveScope = scope;
            switch (reason) {
                case "locked" -> now.stocks.remove(a.at());
                case "revoked" -> now.permit.remove(a.at());
                case "removed" -> liveScope = new Scope(6,List.of(b));
                case "unloaded" -> now.loaded.remove(a.at());
                case "occluded" -> now.visible.remove(a.at());
                case "replaced" -> now.blocks.put(a.at(), "minecraft:barrel");
            }
            var output = FlintVisibility.restrict(hits, Hit::site, observe(PolicyTest.ORIGIN, liveScope, now));
            assert output.equals(stillOpen) : reason;
            assert output.stream().mapToInt(Hit::count).sum() == 5;
        }
        System.out.println("PASS Flint history filter drops protected source before totals while preserving other box");
    }
}
