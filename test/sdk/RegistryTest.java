package longlong.worksite;

import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import com.dwinovo.numen.plugins.tlm.MaidApi;
import longlong.learning.TrialMemory;
import java.util.List;
import net.neoforged.fml.common.Mod;

public final class RegistryTest {
    public static void main(String[] args) {
        assert Observer.class.getAnnotation(Mod.class).value().equals("longlong_worksite_observer");
        new Observer();
        var names = ApiRegistry.functions().stream().map(f -> f.fullName()).toList();
        assert names.equals(List.of("workshop.bag.lookup", "workshop.bag.verify", "workshop.cooperation.roles", "workshop.learning.advice",
                "workshop.learning.begin", "workshop.learning.check", "workshop.learning.forget",
                "workshop.ledger.search", "workshop.survey.inspect")) : names;
        var search = ApiRegistry.function("workshop.ledger.search");
        var query = new LedgerApi.Query("test:item", java.util.Optional.empty(), java.util.Optional.of(true),
                java.util.Optional.of(2), java.util.Optional.of(1));
        assert search.decode(search.encode(query)).equals(query);
        var begin = ApiRegistry.function("workshop.learning.begin");
        var prediction = new ReviewApi.Hypothesis("demo:raw", 1, "demo:result", 2, TrialMemory.Focus.ACCESS);
        assert begin.decode(begin.encode(prediction)).equals(prediction);
        assert begin.params().size() == 5;
        var issues = ApiTester.lint();
        assert issues.isEmpty() : issues;
        assert !CooperationApi.hasHouseholdApi();
        System.out.println("PASS MineAI 0.1.4 SDK registry, argument round-trip, lint=0, TLM absent: " + names);
        // Exercise capability detection with MineAI's own optional adapter, without booting Minecraft.
        ApiRegistry.register("tlm", "maid", "Household", MaidApi.class);
        assert CooperationApi.hasHouseholdApi();
        System.out.println("PASS optional MineAI MaidApi registration detected (no live entities)");
    }
}
