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
                "workshop.cooperation.roles", "workshop.delivery.advance", "workshop.delivery.feed", "workshop.delivery.status", "workshop.delivery.submit", "workshop.delivery.take", "workshop.desktop.activity", "workshop.desktop.bag_gap", "workshop.desktop.base", "workshop.desktop.base_stop", "workshop.desktop.follow", "workshop.desktop.follow_allowed", "workshop.desktop.idea", "workshop.desktop.scope", "workshop.desktop.shop", "workshop.desktop.stop", "workshop.desktop_delivery.cancel", "workshop.desktop_delivery.pause", "workshop.desktop_delivery.put", "workshop.desktop_delivery.resume", "workshop.desktop_delivery.status", "workshop.desktop_delivery.submit", "workshop.desktop_delivery.submit_at", "workshop.evilcraft.blood_infuser", "workshop.evilcraft.blood_recipe", "workshop.evilcraft.dark_tank", "workshop.forbidden_forge.inspect", "workshop.hnn.fabricator", "workshop.hnn.simulation", "workshop.industrial.fluid_laser_recipe", "workshop.industrial.fluid_laser_site", "workshop.layout.ae2_link", "workshop.layout.preview", "workshop.learning.advice",
                "workshop.learning.begin", "workshop.learning.check", "workshop.learning.forget",
                "workshop.ledger.search", "workshop.mekanism.crystallizing",
                "workshop.mekanism_configurator.preflight_item", "workshop.mekanism_machine.sides",
                "workshop.mekanism_multiblock.sps_port",
                "workshop.mekanism_sidecheck.preflight_side", "workshop.mystical.awakening_plan", "workshop.mystical.awakening_recipe",
                "workshop.occultism.ritual_recipe",
                "workshop.play.snapshot", "workshop.pneumatic.pressure_recipe", "workshop.powah.orb", "workshop.production.diagnose", "workshop.production.observe", "workshop.runic.altar",
                "workshop.studio.batch", "workshop.studio.bench", "workshop.studio.camera", "workshop.studio.check",
                "workshop.studio.context", "workshop.studio.guide", "workshop.studio.inscribe", "workshop.studio.look", "workshop.studio.materials", "workshop.studio.measure",
                "workshop.studio.notes", "workshop.studio.open", "workshop.studio.paint",
                "workshop.studio.pixelbolt", "workshop.studio.quests",
                "workshop.studio.scroll", "workshop.studio.shelf",
                "workshop.studio.skill", "workshop.studio.stop",
                "workshop.studio.story", "workshop.studio.survey", "workshop.studio.theme", "workshop.studio.watch",
                "workshop.survey.inspect")) : names;
        var page = new StarStudio.Page("{\"body\":\"等灯亮起来\"}");
        var story = ApiRegistry.function("workshop.studio.story");
        var paint = ApiRegistry.function("workshop.studio.paint");
        assert StarStudio.camera(null, page).isEmpty();
        assert StarStudio.inscribe(null, page).isEmpty();
        assert StarStudio.pixelbolt(null, page).isEmpty();
        assert paint.params().size() == 1 && paint.decode(paint.encode(page)).equals(page);
        assert StarStudio.scroll(null).isEmpty() && StarStudio.paint(null, page).isEmpty();
        assert Shore.validPixels(List.of(".0", "10"), List.of("#ffffff", "#fFcC00"));
        assert !Shore.validPixels(List.of(".1"), List.of("#FFFFFF"));
        assert !Shore.validPixels(List.of(".."), List.of("#FFFFFF"));
        assert !Shore.validPixels(List.of("0", ".."), List.of("#FFFFFF"));
        assert !Shore.validPixels(List.of("0".repeat(33)), List.of("#FFFFFF"));
        assert story.params().size() == 1 && story.decode(story.encode(page)).equals(page);
        var secondPage = new StarStudio.QuestSearch("工作台", 2);
        var quests = ApiRegistry.function("workshop.studio.quests");
        assert quests.params().size() == 2 && quests.decode(quests.encode(secondPage)).equals(secondPage);
        assert StarStudio.quests(null, secondPage).isEmpty() && StarStudio.materials(null).isEmpty();
        var guide = ApiRegistry.function("workshop.studio.guide");
        for (String output : List.of("", "mekanism:enriched_iron")) {
            var target = new StarStudio.GuideTarget(output);
            assert guide.params().size() == 1 && guide.decode(guide.encode(target)).equals(target);
            assert StarStudio.guide(null, target).isEmpty();
        }
        var trial = new StarStudio.Experiment("minecraft:stone");
        var measure = ApiRegistry.function("workshop.studio.measure");
        assert measure.params().size() == 1 && measure.decode(measure.encode(trial)).equals(trial);
        assert StarStudio.bench(null).ports().isEmpty() && StarStudio.measure(null, trial).isEmpty();
        assert StarStudio.open(null).isEmpty() && StarStudio.skill(null, page).isEmpty() && StarStudio.shelf(null).isEmpty();
        var activity = ApiRegistry.function("workshop.desktop.activity");
        var ask = new DesktopScopeApi.Activity("world", "owner", "minecraft:overworld", "wish");
        assert activity.params().size() == 4 && activity.decode(activity.encode(ask)).equals(ask);
        assert DesktopScopeApi.activity(null, ask).isEmpty();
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
