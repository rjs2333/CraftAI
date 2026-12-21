package longlong.worksite;

import com.dwinovo.numen.agent.script.ApiReply;
import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiFunction;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import com.dwinovo.numen.sdk.Dispatcher;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import longlong.worksite.ProductionEvidenceApi.MachineFacts;
import longlong.worksite.ProductionEvidenceApi.ProductionReading;
import longlong.worksite.ProductionEvidenceApi.ProductionSlot;

public final class ProductionEvidenceLuaTest {
    private static final String FN = "workshop.production.observe";
    private static final String TARGET = "mekanism:dust_iron";
    private static final String OVERWORLD = "minecraft:overworld";
    private static final String CHAMBER = "mekanism:enrichment_chamber";
    private static final ProductionSlot EMPTY = new ProductionSlot("", 0), UNKNOWN = new ProductionSlot("", -1);
    private static final List<Object> ARGS = List.of(1, 64, 2, 3, 64, 2, TARGET);

    public static void main(String[] args) throws Exception {
        new Observer();
        assert ApiTester.lint().isEmpty() : ApiTester.lint();
        var fn = ApiRegistry.function(FN);
        assert fn.positionals().size() == 7;
        for (var bad : List.<List<Object>>of(List.of(1, 64), List.of(1, 64, 2, 3, 64, 2, true))) {
            try { fn.decode(fn.named(bad, Map.of())); throw new AssertionError("invalid Lua schema"); }
            catch (ApiFunction.BadArgument expected) { /* Native schema rejects the call. */ }
        }
        long current = ProductionEvidenceApi.count(List.of(new Policy.Stack(TARGET, 2),
                new Policy.Stack("minecraft:coal", 3), new Policy.Stack(TARGET, 4)), TARGET);
        assert current == 6;
        assert ProductionEvidenceApi.count(List.of(), TARGET) == 0;
        assert ProductionEvidenceApi.count(List.of(new Policy.Stack("minecraft:coal", 9)), TARGET) == 0;
        assert ProductionEvidenceApi.count(null, TARGET) == -1;
        assert ProductionEvidenceApi.count(java.util.Collections.nCopies(55, new Policy.Stack(TARGET, 1)), TARGET) == -1;

        var active = ProductionEvidenceApi.project(OVERWORLD, 123, TARGET, current,
                new MachineFacts("observed", CHAMBER, new ProductionSlot("minecraft:raw_iron", 2), new ProductionSlot(TARGET, 3),
                        8, 100, false, false, 1000, 20));
        lua(active, """
                assert(r.status=='observed' and r.delivery_status=='observed' and r.delivery_quantity==6)
                assert(r.dimension=='minecraft:overworld' and r.tick==123 and r.item=='mekanism:dust_iron')
                assert(r.input.item=='minecraft:raw_iron' and r.input.quantity==2 and r.output.quantity==3)
                assert(r.progress_ticks==8 and r.required_ticks==100 and r.batch_state=='progress_recorded')
                assert(r.native_output_warning=='not_reported' and r.native_input_warning=='not_reported')
                assert(r.energy==1000 and r.energy_per_tick==20 and r.actor==nil)
                """);

        var blocked = ProductionEvidenceApi.project(OVERWORLD, 124, TARGET, 0,
                new MachineFacts("observed", CHAMBER, new ProductionSlot("minecraft:raw_iron", 1), new ProductionSlot(TARGET, 64),
                        0, 100, true, false, 1000, 20));
        lua(blocked, """
                assert(r.delivery_quantity==0 and r.native_output_warning=='reported')
                assert(r.batch_state=='no_progress_recorded' and r.output.item=='mekanism:dust_iron')
                """);

        var unknownStock = ProductionEvidenceApi.project(OVERWORLD, 125, TARGET, -1,
                new MachineFacts("observed", CHAMBER, new ProductionSlot("minecraft:cobblestone", 1), EMPTY,
                        0, 100, false, true, 1000, 20));
        lua(unknownStock, """
                assert(r.status=='partial' and r.delivery_status=='unavailable' and r.delivery_quantity==-1)
                assert(r.output.quantity==0 and r.native_input_warning=='reported' and r.machine_status=='observed')
                """);

        var unknownMachine = new MachineFacts("unavailable", "", UNKNOWN, UNKNOWN, -1, -1, null, null, -1, -1);
        lua(ProductionEvidenceApi.project(OVERWORLD, 126, TARGET, 0, unknownMachine), """
                assert(r.status=='partial' and r.delivery_quantity==0 and r.input.quantity==-1 and r.output.quantity==-1)
                assert(r.machine_status=='unavailable' and r.batch_state=='unknown' and r.native_output_warning=='unknown')
                """);
        lua(ProductionEvidenceApi.project(OVERWORLD, 127, TARGET, -1, unknownMachine), """
                assert(r.status=='unavailable' and r.dimension=='' and r.tick==-1 and r.delivery_quantity==-1)
                """);

        lua(ProductionEvidenceApi.project(OVERWORLD, 128, TARGET, 7,
                        new MachineFacts("observed", CHAMBER, EMPTY, EMPTY, 101, 100, null, false, Long.MAX_VALUE, 20)), """
                assert(r.status=='partial' and r.machine_status=='partial' and r.progress_ticks==-1)
                assert(r.required_ticks==100 and r.batch_state=='unknown' and r.energy==-1)
                assert(r.native_output_warning=='unknown' and r.energy_per_tick==20)
                """);
        lua(null, """
                assert(r.status=='unavailable' and r.delivery_quantity==-1 and r.input.quantity==-1 and r.tick==-1)
                """);
        System.out.println("PASS production Lua SDK: exact live-stock projection, raw progress/warnings, no inferred delivery ownership");
    }

    private static void lua(ProductionReading outcome, String assertions) {
        var source = "local r = workshop.production.observe(1,64,2,3,64,2,'mekanism:dust_iron')\n"
                + assertions + "\nreturn r.status\n";
        var fn = ApiRegistry.function(FN);
        var run = ScriptEngine.IN_USE.start("fixture_production", source, ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),
                line -> {});
        try {
            var start = run.start();
            assert start instanceof ScriptRun.Call : start;
            var c = (ScriptRun.Call) start;
            assert FN.equals(c.function()) && fn.decode(fn.named(c.args(), c.options()))
                    .equals(fn.decode(fn.named(ARGS, Map.of())));
            var invocation = Dispatcher.invocation(c);
            assert Dispatcher.runsOnServer(invocation);
            Object response;
            if (outcome == null) {
                var messages = new ArrayList<String>();
                Dispatcher.serve(invocation.function(), invocation.args(), null, "production-no-body", messages::add);
                assert messages.size() == 1;
                var responseFrame = ApiReply.parse(messages.getFirst());
                assert responseFrame.ok();
                response = responseFrame.value();
            } else {
                response = fn.returns().encode(outcome);
            }
            var ended = run.resume(ScriptRun.Result.ok(response));
            assert ended instanceof ScriptRun.Done d && d.ok()
                    && (outcome == null ? "unavailable" : outcome.status()).equals(d.value()) : ended;
        } finally {
            run.close();
        }
    }
}
