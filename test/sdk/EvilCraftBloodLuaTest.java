package longlong.worksite;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiFunction;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class EvilCraftBloodLuaTest {
    private static final String ID = "evilcraft:blood_infuser/base/dark_power_gem";
    private static final String RECIPE = "workshop.evilcraft.blood_recipe";
    private static final String INFUSER = "workshop.evilcraft.blood_infuser";
    private static final String TANK = "workshop.evilcraft.dark_tank";
    private static final String BLOOD = "evilcraft:blood";
    private static final EvilCraftBloodApi.Selector GEM = new EvilCraftBloodApi.Selector("item", "evilcraft:dark_gem");
    private static final EvilCraftBloodApi.Selector TAG = new EvilCraftBloodApi.Selector("tag", "c:gems");
    private static final EvilCraftBloodApi.Stack PRODUCT = new EvilCraftBloodApi.Stack("evilcraft:dark_power_gem", 1, "default");
    private static final EvilCraftBloodApi.Stack EMPTY = new EvilCraftBloodApi.Stack("", 0, "empty");

    public static void main(String[] args) {
        new Observer();
        assert ApiTester.lint().isEmpty();
        assert ApiRegistry.function(RECIPE).positionals().size() == 1;
        assert ApiRegistry.function(INFUSER).positionals().size() == 3;
        assert ApiRegistry.function(TANK).positionals().size() == 3;
        reject(RECIPE, List.of(true));
        reject(INFUSER, List.of(1, "x", 3));
        reject(TANK, List.of(1, 2, 3, 4));
        assert selector("{\"item\":\"evilcraft:dark_gem\"}").equals(List.of(GEM));
        assert selector("[{\"item\":\"evilcraft:dark_gem\"},{\"tag\":\"c:gems\"},{\"item\":\"evilcraft:dark_gem\"}]")
                .equals(List.of(GEM,TAG));
        for (var json : List.of("[]", "null", "42","{\"item\":2}", "{\"tag\":\"#c:gems\"}",
                "{\"item\":\"evilcraft:dark_gem\",\"components\":{}}","{\"type\":\"neoforge:intersection\"}",
                "[[{\"item\":\"evilcraft:dark_gem\"}]]")) assert selector(json) == null : json;

        recipe(EvilCraftBloodApi.exact(ID, List.of(GEM), BLOOD, 250, 0, 200, PRODUCT, 11),
                """
                assert(r.status == 'effective_exact' and r.id == '%s' and r.base_mb == 250 and r.base_ticks == 200)
                assert(r.min_tier == 0 and r.tick == 11 and r.fluid == 'evilcraft:blood' and r.fluid_rule == 'exact_fluid')
                assert(r.item_rule == 'one_of' and #r.item_options == 1)
                assert(r.item_options[1].kind == 'item' and r.item_options[1].id == 'evilcraft:dark_gem')
                assert(r.output.item == 'evilcraft:dark_power_gem' and r.output.count == 1)
                assert(r.stored_mb == nil and r.produced == nil)
                """.formatted(ID));
        var altered = new ArrayList<>(List.of(GEM,TAG));
        var revised = EvilCraftBloodApi.exact(ID, altered, BLOOD, 700, 2, 360,
                new EvilCraftBloodApi.Stack(PRODUCT.item(),2,"default"), 42);
        altered.clear();
        recipe(revised, """
                assert(r.status == 'effective_exact' and r.base_mb == 700 and r.base_ticks == 360 and r.min_tier == 2)
                assert(r.tick == 42 and #r.item_options == 2 and r.item_options[2].kind == 'tag' and r.output.count == 2)
                """);
        recipe(EvilCraftBloodApi.exact(ID, List.of(GEM), "", 0, 0, 100, PRODUCT, 50), """
                assert(r.status == 'effective_exact' and r.fluid_rule == 'empty_required')
                assert(r.fluid == '' and r.base_mb == 0)
                """);
        recipe(EvilCraftBloodApi.exact(ID, List.of(), BLOOD, 250, 0, 100, PRODUCT, 51), """
                assert(r.status == 'effective_exact' and r.item_rule == 'empty_required' and #r.item_options == 0)
                """);
        for (var fixture : List.of(
                EvilCraftBloodApi.exact("unqualified",List.of(GEM),BLOOD,250,0,200,PRODUCT,11),
                EvilCraftBloodApi.exact(ID,List.of(GEM),BLOOD,0,0,200,PRODUCT,11),
                EvilCraftBloodApi.exact(ID,List.of(GEM),"",5,0,200,PRODUCT,11),
                EvilCraftBloodApi.exact(ID,List.of(),"",0,0,200,PRODUCT,11),
                EvilCraftBloodApi.exact(ID,List.of(GEM),BLOOD,250,-1,200,PRODUCT,11),
                EvilCraftBloodApi.exact(ID,List.of(GEM),BLOOD,250,0,0,PRODUCT,11),
                EvilCraftBloodApi.exact(ID,List.of(GEM),BLOOD,250,0,200,
                        new EvilCraftBloodApi.Stack(PRODUCT.item(),1,"modified"),11),
                EvilCraftBloodApi.exact(ID,List.of(GEM),BLOOD,250,0,200,PRODUCT,-1))) {
            absent(fixture,"unsupported_recipe");
        }
        for (var status : List.of("invalid_id","missing_recipe","wrong_recipe_type","mod_unavailable","version_unsupported","adapter_unavailable")) {
            absent(EvilCraftBloodApi.recipeUnavailable(status),status);
        }
        absent(EvilCraftBloodApi.blood_recipe(null,new EvilCraftBloodApi.Query(ID)),"unavailable");

        var empty = EvilCraftBloodApi.tank("",0,10_000,false);
        var busy = EvilCraftBloodApi.tank(BLOOD,1_000,10_000,false);
        var water = EvilCraftBloodApi.tank("minecraft:water",1_000,16_000,false);
        assert EvilCraftBloodApi.tank(BLOOD,0,10_000,false) == null;
        assert EvilCraftBloodApi.tank("",1,10_000,false) == null;
        assert EvilCraftBloodApi.tank(BLOOD,10_001,10_000,false) == null;
        assert EvilCraftBloodApi.tank(BLOOD,-1,10_000,false) == null;
        assert EvilCraftBloodApi.ticker(0,200).equals(new EvilCraftBloodApi.Ticker(0,-1));
        assert EvilCraftBloodApi.ticker(200,200).equals(new EvilCraftBloodApi.Ticker(-1,-1));
        assert EvilCraftBloodApi.ticker(20,0).equals(new EvilCraftBloodApi.Ticker(-1,-1));
        assert EvilCraftBloodApi.ticker(20,Float.NaN).equals(new EvilCraftBloodApi.Ticker(-1,-1));
        assert EvilCraftBloodApi.ticker(20,200).equals(new EvilCraftBloodApi.Ticker(20,200));

        run(INFUSER, new EvilCraftBloodApi.At(10,64,12),
                new EvilCraftBloodApi.Infuser("observed",empty,0,EMPTY,EMPTY,0,-1,11), "10,64,12", """
                assert(r.status == 'observed' and r.tank.fluid == '' and r.tank.stored_mb == 0 and r.tank.capacity_mb == 10000)
                assert(r.tier == 0 and r.input.count == 0 and r.output.count == 0 and r.slot_progress_ticks == 0)
                assert(r.slot_target_ticks == -1 and r.active_recipe == nil)
                """);
        run(INFUSER, new EvilCraftBloodApi.At(10,64,12), new EvilCraftBloodApi.Infuser("observed",busy,0,
                new EvilCraftBloodApi.Stack(GEM.id(),1,"default"),EMPTY,20,200,12), "10,64,12", """
                assert(r.status == 'observed' and r.tank.fluid == 'evilcraft:blood' and r.tank.stored_mb == 1000)
                assert(r.input.item == 'evilcraft:dark_gem' and r.output.count == 0 and r.slot_progress_ticks == 20)
                assert(r.slot_target_ticks == 200 and r.produced == nil)
                """);
        run(TANK,new EvilCraftBloodApi.At(10,64,14),new EvilCraftBloodApi.TankView("observed",water,13),"10,64,14", """
                assert(r.status == 'observed' and r.tank.fluid == 'minecraft:water' and r.tank.stored_mb == 1000)
                assert(r.tank.capacity_mb == 16000 and r.tank.components == 'default')
                """);
        run(TANK,new EvilCraftBloodApi.At(10,64,14),EvilCraftBloodApi.dark_tank(null,new EvilCraftBloodApi.At(10,64,14)),
                "10,64,14","assert(r.status == 'unavailable' and r.tank.stored_mb == -1 and r.tank.capacity_mb == -1)");
        assert EvilCraftBloodApi.blood_infuser(null,new EvilCraftBloodApi.At(10,64,12)).input().count() == -1;
        System.out.println("PASS EvilCraft read-only SDK arguments, real Lua VM, exact recipe/revision, stock/ticker and unknown sentinels; responses are offline fixtures");
    }

    private static List<EvilCraftBloodApi.Selector> selector(String json) {
        return EvilCraftBloodApi.selectors(JsonParser.parseString(json));
    }
    private static void reject(String name, List<Object> args) {
        try {
            var spec = ApiRegistry.function(name);
            spec.decode(spec.named(args,Map.of()));
            throw new AssertionError("invalid invocation accepted");
        } catch (ApiFunction.BadArgument expected) {
            // Rejected before touching the game.
        }
    }
    private static void recipe(EvilCraftBloodApi.BloodRecipe reply, String assertions) {
        run(RECIPE,new EvilCraftBloodApi.Query(ID),reply,"'"+ID+"'",assertions);
    }
    private static void absent(EvilCraftBloodApi.BloodRecipe reply, String status) {
        recipe(reply,("""
                assert(r.status == '%s' and r.id == '' and r.base_mb == -1 and r.min_tier == -1 and r.base_ticks == -1)
                assert(r.item_rule == 'unknown' and r.fluid_rule == 'unknown' and #r.item_options == 0 and r.output.count == -1)
                """).formatted(status));
    }
    private static void run(String name, Object expected, Object reply, String input, String assertions) {
        var spec = ApiRegistry.function(name);
        var vm = ScriptEngine.IN_USE.start("evilcraft-blood-fixture","local r = "+name+"("+input+")\n"+assertions+"\nreturn 'ok'",
                ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE),line->{});
        try {
            var start=vm.start();
            assert start instanceof ScriptRun.Call : start;
            var call=(ScriptRun.Call)start;
            assert call.function().equals(name);
            assert spec.decode(spec.named(call.args(),call.options())).equals(expected);
            var finish=vm.resume(ScriptRun.Result.ok(spec.returns().encode(reply)));
            assert finish instanceof ScriptRun.Done done && done.ok() && "ok".equals(done.value()) : finish;
        } finally {
            vm.close();
        }
    }
}
