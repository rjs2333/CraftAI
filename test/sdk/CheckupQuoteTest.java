package longlong.worksite;

import java.util.List;
import static longlong.worksite.CheckupAe2.*;
import static longlong.worksite.CheckupQuote.*;

/** Pure quote policy, not a simulated AE2 network. */
public final class CheckupQuoteTest {
    public static void main(String[] args) {
        assert !expired(500, 699) && expired(500, 700) && expired(500, 499);
        var node = new Object();
        var grid = new Object();
        var service = new Object();
        var binding = new Network(node, grid, service);
        assert binding.same(new Network(node, grid, service));
        assert !binding.same(new Network(new Object(), grid, service));
        assert !binding.same(new Network(node, new Object(), service));
        assert !binding.same(new Network(node, grid, new Object()));

        var small = new Cpu("ANY", 63, false);
        var busy = new Cpu("PLAYER_ONLY", 64, true);
        var free = new Cpu("ANY", 64, false);
        var machine = new Cpu("MACHINE_ONLY", 1024, false);
        assert cpu(List.of(), 64).equals("none");
        assert cpu(List.of(machine), 64).equals("restricted");
        assert cpu(List.of(machine, small), 64).equals("small");
        assert cpu(List.of(small, busy), 64).equals("busy");
        assert cpu(List.of(machine, small, free), 64).equals("ready");
        assert cpu(List.of(new Cpu("OTHER", 64, false)), 64).equals("unknown");
        var empty = new Materials(List.of(), false);
        var missing = new Materials(List.of(new Material("minecraft:cobblestone",
                false, "item", 2)), false);
        assert result(new Plan(64, true, false, missing, empty), "ready").equals("missing");
        assert result(new Plan(64, true, false, empty, empty), "ready").equals("uncertain");
        assert result(new Plan(64, false, true, empty, empty), "ready").equals("uncertain");
        var plan = new Plan(64, false, false, empty, empty);
        assert result(plan, "none").equals("no_cpu");
        assert result(plan, "unknown").equals("uncertain");
        assert result(plan, "ready").equals("ready");
        System.out.println("PASS checkup: quote identity, expiry, shortages and CPU eligibility");
    }
}
