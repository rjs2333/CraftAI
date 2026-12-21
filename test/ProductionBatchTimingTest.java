import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import longlong.worksite.Policy;
import static longlong.learning.ProductionBatchTiming.*;
import static longlong.learning.MachineTrialEvidence.*;

public final class ProductionBatchTimingTest {
    public static void main(String[] ignored) throws Exception {
        var p=new Properties();
        try(var source=Files.newBufferedReader(Path.of("test/evidence/p0-fresh-batch-50762488582.properties"))) {
            p.load(source);
        }
        assert "50762488582".equals(p.getProperty("run")) && "17421565703".equals(p.getProperty("artifact"));
        assert "66d89e180190509134a49bddfa26247ea0d678f465091a8d6114c31cfe07a65b".equals(p.getProperty("archiveSha256"));
        assert "accept".equals(p.getProperty("score")) && "true".equals(p.getProperty("sameWorld"));
        assert "fed".equals(p.getProperty("feed.state")) && "taken".equals(p.getProperty("take.state"))
                && "completed".equals(p.getProperty("deposit.state"));
        assert Long.parseLong(p.getProperty("deposit.quantity"))==integer(p,"target");
        var actual=new ConfirmedActions(integer(p,"feed.tick"),integer(p,"take.tick"),integer(p,"deposit.tick"),
                integer(p,"feed.quantity"),integer(p,"take.quantity"),
                integer(p,"deposit.quantity")-integer(p,"lastBoxBeforeFresh"));
        var result=fromConfirmedActions(actual).orElseThrow();
        assert result.producedAndDeposited()==integer(p,"confirmedFreshProductionAndDelivery");
        assert result.feedToConfirmedTakeTicks()==202 && result.feedToDepositTicks()==204;
        assert result.observedTakeRate().equals(new Rate(2,202)) && result.observedDeliveryRate().equals(new Rate(2,204));
        assert result.nativeMachineRate().isEmpty();
        assert integer(p,"inherited.ready")-integer(p,"inherited.inFlight")==199; // Not a fresh-batch duration.
        assert fromConfirmedActions(new ConfirmedActions(233,435,437,1,2,8)).isEmpty(); // Total != box delta.
        assert fromConfirmedActions(new ConfirmedActions(233,435,434,1,2,2)).isEmpty(); // Bad timeline.

        // Separate synthetic control only: native edges/hash-bound same scoped recipe explicitly retained.
        var trial=syntheticTrial();
        var recipe=trial.recipe().definition();
        var scope=trial.recipe().stamp().scope();
        var exact=new NativeCycle(scope,5,recipe,240,425,185,2);
        var timed=fromTrial(trial,437,exact).orElseThrow();
        assert timed.feedToConfirmedTakeTicks()==202 && timed.feedToDepositTicks()==204;
        assert timed.nativeMachineRate().orElseThrow().equals(new Rate(2,185));
        assert fromTrial(trial,437,null).orElseThrow().nativeMachineRate().isEmpty();
        assert fromTrial(trial,437,new NativeCycle(scope,6,recipe,240,425,185,2))
                .orElseThrow().nativeMachineRate().isEmpty();
        assert fromTrial(trial,437,new NativeCycle(scope,5,recipe,240,425,184,2))
                .orElseThrow().nativeMachineRate().isEmpty(); // Paused/partial interval isn't native full speed.
        assert fromTrial(trial,437,new NativeCycle(scope,5,recipe,230,425,195,2))
                .orElseThrow().nativeMachineRate().isEmpty();
        assert fromTrial(trial,434,exact).isEmpty();
        System.out.println("PASS verified P0 artifact replay: fresh FEED 233 -> TAKE 435 (202 ticks) -> BOX 437 (204 ticks), 2 pieces; no native rate in artifact");
    }

    private static int integer(Properties p,String key){return Integer.parseInt(p.getProperty(key));}

    private static Trial syntheticTrial() {
        var s=new Scope("test-launch","test-world","minecraft:overworld","test-trial",new Policy.Cell(1,64,2),
                "mekanism:enrichment_chamber","test-instance","test-recipient");
        var recipe=new Definition("mekanism:processing/iron/dust/from_ore","mekanism:enriching","minecraft:iron_ore",1,
                "mekanism:dust_iron",2);
        var blank=new Slot(null,0);
        var feed=new Slot(recipe.input(),recipe.consume());
        var made=new Slot(recipe.output(),recipe.produce());
        return new Trial(new Recipe(new Stamp(s,5,230),RecipeSource.EFFECTIVE_EXACT,recipe),
                new Before(new Stamp(s,5,231),blank,blank,Power.ON,Access.EXCLUSIVE),
                new Insert(new Stamp(s,5,233),feed,Access.EXCLUSIVE,true),
                new After(new Stamp(s,5,430),blank,made,Power.ON,Access.EXCLUSIVE,Cycle.NATIVE_COMPLETION,recipe.id(),0),
                new Delivery(new Stamp(s,5,435),blank,made,Access.EXCLUSIVE,true,2));
    }
}
