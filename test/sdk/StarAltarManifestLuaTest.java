package longlong.worksite;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import java.util.List;
import longlong.worksite.StarAltar.Need;
import longlong.worksite.StarAltar.Route;

/** Check the studio's JSON return through the real MineAI call boundary, without a world or a paired owner. */
public final class StarAltarManifestLuaTest {
    public static void main(String[] args) {
        new Observer();
        var fragment = new Need("kubejs:atm_star_shard_4", 1, stack -> false, "ATM Star Fragment #4");
        var plain = new Need("allthetweaks:patrick_star", 1, stack -> false, "");
        var infused = new Need(plain.item(), 1, stack -> false, "Infused Patrick Star");
        var alloy = new Need("allthemodium:unobtainium_vibranium_alloy_block", 2, stack -> false,
                "Awakened Unobtainium-Vibranium Alloy Block");
        var manifest = StarAltar.manifest(List.of(new Route("qa:shards", List.of(fragment, infused)),
                new Route("qa:alloy", List.of(alloy, plain))), List.of());
        var json = new GsonBuilder().disableHtmlEscaping().create().toJson(manifest);
        var fn = ApiRegistry.function("workshop.studio.materials");
        var run = ScriptEngine.IN_USE.start("altar-names", "return workshop.studio.materials()",
                ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE), ignored -> {});
        try {
            var call = (ScriptRun.Call) run.start();
            assert call.function().equals("workshop.studio.materials") && call.args().isEmpty();
            var result = run.resume(ScriptRun.Result.ok(fn.returns().encode(json)));
            assert result instanceof ScriptRun.Done done && done.ok() && json.equals(done.value()) : result;
            var wire = JsonParser.parseString(json).getAsJsonObject();
            assert wire.getAsJsonObject("summary").get("nextItem").getAsString().equals(alloy.item());
            var routes = wire.getAsJsonArray("recipes");
            var expected = List.of(alloy, plain, fragment, infused);
            for (int i = 0; i < expected.size(); i++) {
                var item = routes.get(i / 2).getAsJsonObject().getAsJsonArray("items").get(i % 2).getAsJsonObject();
                var need = expected.get(i);
                assert item.get("item").getAsString().equals(need.item());
                assert item.get("total").getAsInt() == need.amount() && item.get("missing").getAsInt() == need.amount();
                assert item.get("nameHint").getAsString().equals(need.nameHint());
            }
        } finally {
            run.close();
        }
        System.out.println("PASS studio.materials JSON through MineAI Lua: plain, named and numbered portions");
    }
}
