package longlong.worksite;

import com.dwinovo.numen.agent.script.ApiReply;
import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiFunction;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import com.dwinovo.numen.sdk.Dispatcher;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import longlong.worksite.ProductiveBeesHiveApi.BeesHiveDeclaration;
import longlong.worksite.ProductiveBeesHiveApi.BeesHiveQuery;
import longlong.worksite.ProductiveBeesHiveApi.BeesHiveResult;

public final class ProductiveBeesHiveLuaTest {
    private static final String FN = "workshop.bees.hive_recipe";
    private static final String BEE = "productivebees:withered";
    private static final String ID = "productivebees:bee_produce/withered_bee";
    private static final String COMB = """
            {"type":"productivebees:component","items":"productivebees:configurable_honeycomb",
             "components":{"productivebees:bee_type":"productivebees:withered"}}
            """;

    public static void main(String[] args) {
        new Observer();
        // The integrator applies the standalone registration diff. Keep pre-integration full checks useful.
        if (ApiRegistry.function(FN) == null) {
            ApiRegistry.register("workshop", "bees", "Read current native advanced beehive recipe declarations.", ProductiveBeesHiveApi.class);
        }
        var fn = ApiRegistry.function(FN);
        assert fn.positionals().size() == 1 && fn.params().getFirst().name().equals("bee");
        assert ApiTester.lint().isEmpty();
        reject(fn, List.of());
        reject(fn, List.of(true));
        reject(fn, List.of(BEE, false));

        var original = row(COMB, 1, 1, 1.0);
        var pollen = row("{\"tag\":\"c:pollens\"}", 1, 1, 0.05f);
        assert original.equals(new BeesHiveDeclaration("item", "productivebees:configurable_honeycomb", BEE, 1, 1, 1.0));
        assert pollen.equals(new BeesHiveDeclaration("tag", "c:pollens", "", 1, 1, 0.05f));
        assert row(COMB.replace("\"items\":\"productivebees:configurable_honeycomb\"",
                "\"items\":[\"productivebees:configurable_honeycomb\"]"), 1, 1, 1.0).equals(original);
        var rows = new ArrayList<>(List.of(original, pollen));
        var before = ProductiveBeesHiveApi.observed(ID, BEE, rows, 42);
        rows.clear();
        run(before, """
                assert(r.tick == 42 and #r.declarations == 2)
                assert(a.kind == 'item' and a.selector == 'productivebees:configurable_honeycomb')
                assert(a.bee_type == r.bee and a.min_count == 1 and a.max_count == 1 and a.declared_chance == 1)
                local b = r.declarations[2]
                assert(b.kind == 'tag' and b.selector == 'c:pollens' and b.bee_type == '')
                assert(b.min_count == 1 and b.max_count == 1 and math.abs(b.declared_chance - 0.05) < 0.000001)
                """);
        // Separate fixtures for the same recipe ID, not a simulated claim about a native reload.
        run(ProductiveBeesHiveApi.observed(ID, BEE, List.of(row(COMB, 2, 3, 0.25)), 57), """
                assert(r.tick == 57 and #r.declarations == 1)
                assert(a.bee_type == r.bee and a.min_count == 2 and a.max_count == 3 and a.declared_chance == 0.25)
                """);
        assert row("{\"item\":\"minecraft:glowstone_dust\"}", 0, 2, 0.0)
                .equals(new BeesHiveDeclaration("item", "minecraft:glowstone_dust", "", 0, 2, 0.0));
        assert ProductiveBeesHiveApi.lastMatch(List.of("old", "other", "new"), s -> !s.equals("other")).equals("new");
        assert ProductiveBeesHiveApi.lastMatch(List.of("old"), s -> false) == null;

        for (String unsupported : List.of("null", "[]", "{\"tag\":42}", "{\"tag\":\"#c:pollens\"}",
                "{\"item\":\"minecraft:air\"}", "{\"item\":\"productivebees:configurable_honeycomb\"}",
                "{\"item\":\"productivebees:configurable_comb\"}", "{\"type\":\"neoforge:compound\"}",
                COMB.replace("productivebees:withered", "productivebees:iron"),
                COMB.replace("\"productivebees:bee_type\"", "\"minecraft:custom_name\""),
                COMB.replace("\"items\":\"productivebees:configurable_honeycomb\"",
                        "\"items\":[\"productivebees:configurable_honeycomb\",\"minecraft:diamond\"]"),
                COMB.replace("\"items\":\"productivebees:configurable_honeycomb\"",
                        "\"items\":\"#c:honeycomb\""),
                COMB.replace("\"productivebees:withered\"", "\"productivebees:withered\",\"minecraft:custom_name\":\"different\""))) {
            assert row(unsupported, 1, 1, 1.0) == null : unsupported;
        }
        for (double invalid : new double[] {Double.NaN, Double.POSITIVE_INFINITY, -0.1, 1.01}) {
            assert row(COMB, 1, 1, invalid) == null;
        }
        assert row(COMB, -1, 1, 1.0) == null && row(COMB, 2, 1, 1.0) == null && row(COMB, 1, 1_000_001, 1.0) == null;
        assert ProductiveBeesHiveApi.declaration("Bad:bee", json(COMB), 1, 1, 1.0) == null;
        assert ProductiveBeesHiveApi.observed("invalid", BEE, List.of(original), 42).status().equals("unsupported_recipe");
        assert ProductiveBeesHiveApi.observed(ID, BEE, List.of(), 42).status().equals("unsupported_recipe");
        assert ProductiveBeesHiveApi.observed(ID, BEE, List.of(original), -1).status().equals("unsupported_recipe");

        for (String status : List.of("invalid_bee", "missing_recipe", "unsupported_recipe", "scope_limit",
                "mod_unavailable", "version_unsupported", "adapter_unavailable")) {
            run(ProductiveBeesHiveApi.unavailable(status), "");
        }
        run(null, ""); // Real SDK server dispatcher call into the actual API; no companion is attached.
        System.out.println("PASS Productive Bees native SDK Lua VM declarations, last-match order, bounds and actual no-body denial; successful world replies are fixtures");
    }

    private static JsonElement json(String text) {
        return JsonParser.parseString(text);
    }

    private static BeesHiveDeclaration row(String text, int min, int max, double chance) {
        return ProductiveBeesHiveApi.declaration(BEE, json(text), min, max, chance);
    }

    private static void reject(ApiFunction fn, List<Object> args) {
        try {
            fn.decode(fn.named(args, Map.of()));
            throw new AssertionError("incorrect SDK arguments accepted");
        } catch (ApiFunction.BadArgument expected) {
            // Rejected without reaching world access.
        }
    }

    private static void run(BeesHiveResult reply, String moreAssertions) {
        String status = reply == null ? "unavailable" : reply.status();
        String lua = """
                local r = workshop.bees.hive_recipe('%s')
                assert(r.status == '%s')
                assert(r.produced == nil and r.stock == nil and r.actual_yield == nil)
                if r.status == 'effective_declared' then
                  assert(r.recipe_id == '%s' and r.bee == '%s')
                  local a = r.declarations[1]
                  %s
                else
                  assert(r.recipe_id == '' and r.bee == '' and #r.declarations == 0 and r.tick == -1)
                end
                return r.status
                """.formatted(BEE, status, ID, BEE, moreAssertions);
        var fn = ApiRegistry.function(FN);
        var script = ScriptEngine.IN_USE.start("bees-hive-offline", lua,
                ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE), line -> {});
        try {
            var start = script.start();
            assert start instanceof ScriptRun.Call : start;
            var call = (ScriptRun.Call) start;
            assert call.function().equals(FN) : call;
            assert fn.decode(fn.named(call.args(), call.options())).equals(new BeesHiveQuery(BEE));
            var invocation = Dispatcher.invocation(call);
            assert Dispatcher.runsOnServer(invocation);
            Object value;
            if (reply == null) {
                var replies = new ArrayList<String>(1);
                Dispatcher.serve(invocation.function(), invocation.args(), null, "bees-no-body-offline", replies::add);
                assert replies.size() == 1 : replies;
                var parsed = ApiReply.parse(replies.getFirst());
                assert parsed.ok() : parsed;
                value = parsed.value();
            } else {
                value = fn.returns().encode(reply);
            }
            var end = script.resume(ScriptRun.Result.ok(value));
            assert end instanceof ScriptRun.Done done && done.ok() && status.equals(done.value()) : end;
        } finally {
            script.close();
        }
    }
}
