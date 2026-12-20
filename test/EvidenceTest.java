import longlong.ledger.StockEvidence;
import longlong.worksite.Policy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import static longlong.worksite.Policy.*;

public final class EvidenceTest {
    static Optional<StockEvidence> read(Scope scope, PolicyTest.View view) {
        return StockEvidence.from(scope, observe(PolicyTest.ORIGIN, scope, view));
    }

    public static void main(String[] args) {
        var left = PolicyTest.stock(1);
        var right = PolicyTest.stock(2);
        var sites = new Scope(8, List.of(left, right));
        var view = new PolicyTest.View();
        view.add(left, List.of(new Policy.Stack("test:object", 2)));
        view.add(right, List.of(new Policy.Stack("test:object", 3)));
        var stock = read(sites, view).orElseThrow();
        assert stock.count("test:object") == 5;
        view.stocks.put(left.at(), List.of());
        view.stocks.put(right.at(), List.of(new Policy.Stack("test:object", 5)));
        assert stock.equals(read(sites, view).orElseThrow());
        view.stocks.put(right.at(), List.of());
        assert read(sites, view).orElseThrow().totals().isEmpty();
        assert stock.count("test:object") == 5;
        try {
            stock.totals().clear();
            throw new AssertionError("mutable snapshot");
        } catch (UnsupportedOperationException expected) {}
        System.out.println("PASS approved-site totals, internal transfer, real empty and immutable evidence");

        view.visible.remove(right.at());
        assert read(sites, view).isEmpty();
        view.visible.add(right.at());
        var many = new ArrayList<Policy.Stack>();
        for (int i = 0; i <= MAX_ITEM_TYPES; i++) many.add(new Policy.Stack("test:t" + i, 1));
        view.stocks.put(right.at(), many);
        assert read(sites, view).isEmpty();
        view.stocks.put(right.at(), List.of());
        assert read(new Scope(1, sites.approved()), view).isEmpty();
        assert read(new Scope(8, List.of()), view).isEmpty();
        var all = List.of(left, right, PolicyTest.stock(3), PolicyTest.stock(4));
        for (var site : all) view.add(site, List.of());
        assert read(new Scope(8, all), view).isEmpty();
        System.out.println("PASS occluded, truncated, out-of-radius, zero-coverage and capped reads abstain");

        var snapshot = observe(PolicyTest.ORIGIN, sites, view);
        assert StockEvidence.from(new Scope(8, List.of(left, PolicyTest.stock(3))), snapshot).isEmpty();
        var bad = new Snapshot(2, 0, 0, 0, "", snapshot.stocks(),
                List.of(new ItemRow(7, "test:ghost", 1)), List.of(), List.of(), snapshot.attemptedStock());
        assert StockEvidence.from(sites, bad).isEmpty();
        try {
            new StockEvidence(Map.of("test:item", -1L));
            throw new AssertionError("negative stock");
        } catch (IllegalArgumentException expected) {}
        System.out.println("PASS changed site set, missing slot groups and impossible negative counts rejected");
    }
}
