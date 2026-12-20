package longlong.worksite;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiFunction;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import com.google.gson.JsonParser;
import java.util.List;
import java.util.Map;

public final class IndustrialFluidLaserLuaTest {
    private static final String FN = "workshop.industrial.fluid_laser_recipe";
    private static final String ID = "allthemods:industrialforegoing/laser_drill_fluid/ether_gas";
    static final String SHINY = """
        {"output":{"fluid":"industrialforegoing:ether_gas","amount":40},
         "catalyst":{"item":"industrialforegoing:purple_laser_lens"},
         "entity_data":{"entity":{"type":"shiny:shiny_wither"},"data":{},"display":""},
         "rarity":[{"depth_min":-64,"depth_max":256,"weight":3,
                    "biome_filter":{"whitelist":[],"blacklist":[]},
                    "dimension_filter":{"whitelist":[],"blacklist":[]}}]}
        """;

    public static void main(String[] args) {
        // Registration intentionally independent of the shared Observer integration commit.
        ApiRegistry.register("workshop", "industrial", "Optional fluid laser recipes", IndustrialFluidLaserApi.class);
        var fn = ApiRegistry.function(FN);
        assert fn.positionals().size() == 1 && ApiTester.lint().isEmpty();
        for (List<Object> wrong : List.<List<Object>>of(List.of(25), List.of(ID, true))) {
            try { fn.decode(fn.named(wrong, Map.of())); throw new AssertionError("bad Lua parameter accepted"); }
            catch (ApiFunction.BadArgument expected) { /* checked */ }
        }
        var original = from(SHINY);
        assert original.conditions().equals(List.of(new IndustrialFluidLaserApi.IndustrialFluidLaserCondition(-64, 256, 3,
                List.of(), List.of(), List.of(), List.of())));
        lua(original, "effective_exact", 40, "type", "shiny:shiny_wither", "");
        var changed = from(SHINY.replace("40}", "52}").replace("shiny:shiny_wither", "minecraft:wither")
                .replace("\"whitelist\":[]", "\"whitelist\":[\"minecraft:the_nether\"]"));
        lua(changed, "effective_exact", 52, "type", "minecraft:wither", "minecraft:the_nether");
        var noEntity = from(SHINY.replace("\"entity_data\":{\"entity\":{\"type\":\"shiny:shiny_wither\"},\"data\":{},\"display\":\"\"},", ""));
        lua(noEntity, "effective_exact", 40, "none", "", "");
        var tag = from(SHINY.replace("\"type\":\"shiny:shiny_wither\"", "\"tag\":\"demo:wither_family\""));
        lua(tag, "effective_exact", 40, "tag", "demo:wither_family", "");
        for (String unsupported : List.of(
                SHINY.replace("\"type\":\"shiny:shiny_wither\"", "\"tag\":\"minecraft:any\""),
                SHINY.replace("\"data\":{}", "\"data\":{\"foo\":1}"),
                SHINY.replace("\"amount\":40", "\"amount\":40,\"components\":{}"),
                SHINY.replace("\"amount\":40", "\"amount\":40.5"),
                SHINY.replace("\"amount\":40", "\"amount\":0"),
                SHINY.replace("\"fluid\":", "\"tag\":"),
                SHINY.replace("industrialforegoing:ether_gas", "minecraft:empty"),
                SHINY.replace("\"item\":", "\"type\":"),
                SHINY.replace("\"weight\":3", "\"weight\":-3"),
                SHINY.replace("\"depth_max\":256", "\"depth_max\":-80"),
                SHINY.replace("\"whitelist\":[]", "\"whitelist\":[true]"),
                SHINY.replace("\"whitelist\":[]", "\"whitelist\":[" + "\"demo:tag\",".repeat(32) + "\"demo:last\"]"))) {
            lua(from(unsupported), "unsupported_recipe", -1, "", "", "");
        }
        for (String status : List.of("invalid_id", "missing_recipe", "wrong_recipe_type", "unavailable",
                "mod_unavailable", "version_unsupported", "adapter_unavailable")) {
            lua(IndustrialFluidLaserApi.withheld(status), status, -1, "", "", "");
        }
        System.out.println("PASS MineAI 0.1.4 Lua VM: exact-ID contract and 23 positive/withheld fixture receipts (no game world)");
    }

    static IndustrialFluidLaserApi.IndustrialFluidLaserResult from(String json) {
        return IndustrialFluidLaserApi.project(ID, JsonParser.parseString(json), 42);
    }

    private static void lua(IndustrialFluidLaserApi.IndustrialFluidLaserResult reply, String status, int amount, String kind, String entity, String dimension) {
        var source = """
                local r=workshop.industrial.fluid_laser_recipe('%s')
                assert(r.status=='%s' and r.amount_mb==%d and r.entity_kind=='%s' and r.entity=='%s')
                assert(r.produced==nil and r.machine_ready==nil and r.probability==nil)
                if r.status=='effective_exact' then
                  assert(r.id=='%s' and r.fluid=='industrialforegoing:ether_gas' and r.tick==42)
                  assert(r.lens_kind=='item' and r.lens=='industrialforegoing:purple_laser_lens')
                  assert(#r.conditions==1 and r.conditions[1].depth_min==-64 and r.conditions[1].depth_max==256)
                  assert(r.conditions[1].weight==3 and (r.conditions[1].dimension_types_allow[1] or '')=='%s')
                else
                  assert(r.id=='' and r.fluid=='' and r.lens=='' and r.tick==-1 and #r.conditions==0)
                end
                return r.status
                """.formatted(ID, status, amount, kind, entity, ID, dimension);
        var fn = ApiRegistry.function(FN);
        var lua = ScriptEngine.IN_USE.start("industrial-laser-fixture", source, ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE), line -> {});
        try {
            var initial = lua.start();
            assert initial instanceof ScriptRun.Call : initial;
            var call = (ScriptRun.Call) initial;
            assert call.function().equals(FN);
            assert fn.decode(fn.named(call.args(), call.options())).equals(new IndustrialFluidLaserApi.IndustrialFluidLaserQuery(ID));
            var end = lua.resume(ScriptRun.Result.ok(fn.returns().encode(reply)));
            assert end instanceof ScriptRun.Done d && d.ok() && status.equals(d.value()) : end;
        } finally { lua.close(); }
    }
}
