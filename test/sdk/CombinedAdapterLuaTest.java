package longlong.worksite;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;

public final class CombinedAdapterLuaTest {
    private record Expect(String fn, Object arg, Object reply) {}
    public static void main(String[] args) {
        new Observer();
        assert ApiTester.lint().isEmpty();
        var rows = new Expect[]{
            new Expect("workshop.mekanism.crystallizing", new MekanismRecipeApi.Query("mekanism:test_case"),
                    MekanismRecipeApi.unavailable("missing_recipe")),
            new Expect("workshop.runic.altar", new RunicAltarApi.At(1, 64, 2),
                    RunicAltarApi.unavailable("version_unsupported")),
            new Expect("workshop.atm.awakened_alloy", null,
                    AtmAlloyApi.observed(new AtmAlloyApi.Counts(4, 2, 1), 33)),
            new Expect("workshop.powah.orb", new PowahOrbApi.At(3, 64, 4),
                    PowahOrbApi.unavailable("adapter_unavailable")),
            new Expect("workshop.pneumatic.pressure_recipe", new PneumaticPressureApi.Query("pneumaticcraft:test"),
                    PneumaticPressureApi.unavailable("wrong_recipe_type")),
            new Expect("workshop.ars.apparatus_recipe", new ArsApparatusApi.ArsApparatusQuery("ars_nouveau:test_case"),
                    ArsApparatusApi.unavailable("unsupported_recipe")),
            new Expect("workshop.bees.hive_recipe", new ProductiveBeesHiveApi.BeesHiveQuery("productivebees:withered"),
                    ProductiveBeesHiveApi.unavailable("missing_recipe")),
            new Expect("workshop.industrial.fluid_laser_recipe", new IndustrialFluidLaserApi.IndustrialFluidLaserQuery("industrialforegoing:test_case"),
                    IndustrialFluidLaserApi.withheld("wrong_recipe_type")),
            new Expect("workshop.occultism.ritual_recipe", new OccultismRitualApi.OccultismRecipeQuery("occultism:test_case"),
                    OccultismRitualApi.unavailable("mod_unavailable")),
            new Expect("workshop.mekanism_machine.sides", new MekanismMachineSidesApi.MekanismMachineSidesPosition(3, 64, 1),
                    MekanismMachineSidesApi.withheld("unavailable")),
            new Expect("workshop.bag.gap", new OwnBagApi.GapRequest("minecraft:iron_ingot", 8),
                    OwnBagApi.gapFrom(new OwnBagApi.BagResult("observed", 3, 37), 8)),
        };
        var lua = """
            local m = workshop.mekanism.crystallizing('mekanism:test_case')
            assert(m.status == 'missing_recipe' and m.amount == -1)
            local r = workshop.runic.altar(1,64,2)
            assert(r.status == 'version_unsupported' and r.shape == 'unknown')
            local a = workshop.atm.awakened_alloy()
            assert(a.ordinary == 4 and a.awakened == 2 and a.other == 1 and a.tick == 33)
            local w = workshop.powah.orb(3,64,4)
            assert(w.status == 'adapter_unavailable' and w.remaining_fe == -1 and #w.slots == 0)
            local p = workshop.pneumatic.pressure_recipe('pneumaticcraft:test')
            assert(p.status == 'wrong_recipe_type' and p.required_bar == -1)
            assert(workshop.ars.apparatus_recipe('ars_nouveau:test_case').status == 'unsupported_recipe')
            assert(workshop.bees.hive_recipe('productivebees:withered').status == 'missing_recipe')
            assert(workshop.industrial.fluid_laser_recipe('industrialforegoing:test_case').status == 'wrong_recipe_type')
            assert(workshop.occultism.ritual_recipe('occultism:test_case').status == 'mod_unavailable')
            local mk = workshop.mekanism_machine.sides(3,64,1)
            assert(mk.status == 'unavailable' and #mk.faces == 0 and mk.write_policy == 'read_only')
            local b = workshop.bag.gap('minecraft:iron_ingot',8)
            assert(b.status == 'observed' and b.shortfall == 5)
            return 'combined'
            """;
        var script = ScriptEngine.IN_USE.start("combined-adapter-fixture", lua,
                ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE), line -> {});
        try {
            var step = script.start();
            for (var x : rows) {
                assert step instanceof ScriptRun.Call : step;
                var call = (ScriptRun.Call) step;
                assert call.function().equals(x.fn()) : call;
                var fn = ApiRegistry.function(x.fn());
                var named = fn.named(call.args(), call.options());
                if (x.arg() != null) assert x.arg().equals(fn.decode(named)) : named;
                else assert named.isEmpty() : named;
                step = script.resume(ScriptRun.Result.ok(fn.returns().encode(x.reply())));
            }
            assert step instanceof ScriptRun.Done done && done.ok() && "combined".equals(done.value()) : step;
        } finally {
            script.close();
        }
        System.out.println("PASS one native Lua VM/catalog dispatched ten adapters and legacy bag without cross-talk; fixtures only");
    }
}
