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
        assert names.equals(List.of("workshop.ae2.processing_routes", "workshop.ars.apparatus_recipe", "workshop.ars.source_storage", "workshop.atm.awakened_alloy", "workshop.bag.gap",
                "workshop.bag.lookup", "workshop.bag.verify", "workshop.bees.hive_recipe",
                "workshop.cooperation.roles", "workshop.delivery.advance", "workshop.delivery.feed", "workshop.delivery.status", "workshop.delivery.submit", "workshop.delivery.take", "workshop.desktop.bag_gap", "workshop.desktop.follow", "workshop.desktop.follow_allowed", "workshop.desktop.scope", "workshop.desktop.stop", "workshop.desktop_delivery.cancel", "workshop.desktop_delivery.pause", "workshop.desktop_delivery.put", "workshop.desktop_delivery.resume", "workshop.desktop_delivery.status", "workshop.desktop_delivery.submit", "workshop.desktop_delivery.submit_at", "workshop.evilcraft.blood_infuser", "workshop.evilcraft.blood_recipe", "workshop.evilcraft.dark_tank", "workshop.forbidden_forge.inspect", "workshop.hnn.fabricator", "workshop.hnn.simulation", "workshop.industrial.fluid_laser_recipe", "workshop.industrial.fluid_laser_site", "workshop.layout.ae2_link", "workshop.layout.preview", "workshop.learning.advice",
                "workshop.learning.begin", "workshop.learning.check", "workshop.learning.forget",
                "workshop.ledger.search", "workshop.mekanism.crystallizing",
                "workshop.mekanism_configurator.preflight_item", "workshop.mekanism_machine.sides",
                "workshop.mekanism_multiblock.sps_port",
                "workshop.mekanism_sidecheck.preflight_side", "workshop.mystical.awakening_plan", "workshop.mystical.awakening_recipe",
                "workshop.occultism.ritual_recipe",
                "workshop.play.snapshot", "workshop.pneumatic.pressure_recipe", "workshop.powah.orb", "workshop.production.diagnose", "workshop.production.observe", "workshop.runic.altar",
                "workshop.survey.inspect")) : names;
        var gap = ApiRegistry.function("workshop.bag.gap");
        var target = new OwnBagApi.GapRequest("minecraft:iron_ingot", 32);
        assert gap.decode(gap.encode(target)).equals(target) && gap.params().size() == 2;
        assert OwnBagApi.gapFrom(new OwnBagApi.BagResult("observed", 20, 11), 32)
                .equals(new OwnBagApi.GapResult("observed", 20, 32, 12, 11));
        assert OwnBagApi.gapFrom(new OwnBagApi.BagResult("observed", 0, 11), 32).shortfall() == 32;
        assert OwnBagApi.gapFrom(new OwnBagApi.BagResult("historical", 20, 11), 32)
                .equals(new OwnBagApi.GapResult("unknown", -1, 32, -1, -1));
        assert OwnBagApi.gapFrom(new OwnBagApi.BagResult("unavailable", -1, -1), 32).shortfall() == -1;
        assert OwnBagApi.gapFrom(new OwnBagApi.BagResult("observed", 20, 11), 0).status().equals("invalid_target");
        System.out.println("PASS bag target SDK registration and fresh-only result mapping");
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
