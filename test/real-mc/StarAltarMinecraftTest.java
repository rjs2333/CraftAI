package longlong.worksite;

import java.util.List;
import longlong.worksite.StarAltar.Assessment;
import longlong.worksite.StarAltar.Need;
import longlong.worksite.StarAltar.Route;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponentPredicate;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;

/** Native stacks and predicates; no mod loader, live recipes or server required. */
public final class StarAltarMinecraftTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        assert StarAltar.read(null).equals(new Assessment(false, false, "", -1, ""));
        assert !StarAltar.assess(List.of(), List.of()).known();
        assert !StarAltar.assess(List.of(new Route("qa:empty", List.of())), List.of()).known();
        assert !StarAltar.isStar(new ItemStack(Items.NETHER_STAR));

        var name = Component.empty().append(Component.literal("Infused Patrick Star")
                .withStyle(style -> style.withItalic(false).withClickEvent(
                        new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/not-part-of-the-label"))));
        var component = DataComponentPredicate.builder().expect(DataComponents.CUSTOM_NAME, name).build();
        var shard = new ItemStack(Items.PRISMARINE_SHARD);
        var infused = shard.copy();
        infused.set(DataComponents.CUSTOM_NAME, name);
        infused.set(DataComponents.REPAIR_COST, 8);
        var plain = Need.from(shard, 1, Ingredient.of(Items.PRISMARINE_SHARD)::test);
        var special = Need.from(infused, 1, s -> s.is(Items.PRISMARINE_SHARD) && component.test(s));
        var metal = Need.from(new ItemStack(Items.IRON_INGOT), 28, Ingredient.of(Items.IRON_INGOT)::test);
        var dust = Need.from(new ItemStack(Items.GLOWSTONE_DUST), 1, Ingredient.of(Items.GLOWSTONE_DUST)::test);
        assert plain.nameHint().isEmpty() && special.nameHint().equals("Infused Patrick Star");
        assert plain.item().equals(special.item()) && infused.get(DataComponents.CUSTOM_NAME).equals(name);
        for (int n : List.of(4, 2, 5, 1, 3)) {
            var hint = StarAltar.displayHint("kubejs:atm_star_shard_" + n, shard);
            assert hint.equals(shard.getHoverName().getString() + " #" + n) : hint;
        }
        assert StarAltar.displayHint("other:atm_star_shard_2", shard).isEmpty();
        assert StarAltar.displayHint("kubejs:atm_star_shard_2_dust", shard).isEmpty();
        var renamed = shard.copy();
        renamed.set(DataComponents.CUSTOM_NAME, Component.literal("§aAwakened\nAlloy"));
        assert StarAltar.displayHint(plain.item(), renamed).equals("Awakened Alloy");
        var a = new Route("qa:alloy", List.of(metal, plain));
        var b = new Route("qa:fragments", List.of(dust, special));
        var routes = List.of(b, a);
        var glow = new ItemStack(Items.GLOWSTONE_DUST);
        var iron = new ItemStack(Items.IRON_INGOT, 27);
        var mixed = List.of(iron, glow, shard);
        var partial = List.of(b, new Route("qa:unreadable", List.of()));
        assert !StarAltar.assess(partial, mixed).known();
        assert StarAltar.assess(partial, List.of(glow, infused)).ready();
        assert StarAltar.assess(routes, mixed).equals(new Assessment(true, false, a.id(), 1, metal.item()));
        var manifests = StarAltar.manifest(routes, mixed).recipes();
        assert manifests.size() == 2 && manifests.getFirst().route().equals(a.id()) && manifests.getFirst().units() == 29;
        assert manifests.getFirst().items().getFirst().equals(new StarAltar.Portion(metal.item(), 28, 1, ""));
        assert manifests.getLast().items().getLast().equals(new StarAltar.Portion(special.item(), 1, 1, "Infused Patrick Star"));
        var sameLabel = shard.copy();
        sameLabel.set(DataComponents.CUSTOM_NAME, Component.literal("Infused Patrick Star"));
        var unmet = StarAltar.manifest(List.of(b), List.of(glow, sameLabel)).recipes().getFirst().items().getLast();
        assert unmet.missing() == 1 && unmet.nameHint().equals("Infused Patrick Star");
        var covered = StarAltar.manifest(List.of(b), List.of(glow, infused)).recipes().getFirst().items().getLast();
        assert covered.missing() == 0 && covered.nameHint().equals(unmet.nameHint());
        assert StarAltar.assess(List.of(b), mixed).equals(new Assessment(true, false, b.id(), 1, plain.item()));
        assert StarAltar.assess(routes, List.of(glow, infused)).equals(new Assessment(true, true, b.id(), 0, ""));
        assert StarAltar.assess(routes, List.of(iron, new ItemStack(Items.IRON_INGOT), shard))
                .equals(new Assessment(true, true, a.id(), 0, ""));
        assert iron.getCount() == 27 && infused.get(DataComponents.REPAIR_COST) == 8;
        // The same recipe ID may be replaced on reload. Do not reuse a previous success.
        var changed = new Route(b.id(), List.of(metal, special, plain));
        assert StarAltar.assess(List.of(changed), List.of(iron, infused))
                .equals(new Assessment(true, false, b.id(), 2, metal.item()));

        var overlap = List.of(new Route("qa:overlap", List.of(plain, special)));
        assert !StarAltar.assess(overlap, List.of(infused)).ready();
        assert !StarAltar.assess(overlap, List.of(shard.copyWithCount(2))).ready();
        assert StarAltar.assess(overlap, List.of(infused, shard)).ready();
        assert StarAltar.assess(overlap, List.of(shard, infused)).ready();
        var repeated = List.of(new Route("qa:repeat", List.of(metal, metal)));
        assert StarAltar.assess(repeated, List.of(iron)).missingKinds() == 1;
        assert !StarAltar.assess(repeated, List.of(iron.copyWithCount(55))).ready();
        var split = StarAltar.manifest(repeated, List.of(iron.copyWithCount(55))).recipes().getFirst();
        assert split.units() == 56 && split.items().getFirst().missing() == 0 && split.items().getLast().missing() == 1;
        assert StarAltar.assess(repeated, List.of(iron.copyWithCount(56))).ready();

        assert !StarAltarMachine.aimed(null).known();
        var batch = StarAltarMachine.progress(a.id(), 2048, 409600, 409600, 0);
        assert batch.known() && batch.inProgress() && batch.route().equals(a.id()) && batch.outputStars() == 0;
        var oldOutput = StarAltarMachine.progress(a.id(), 0, 409600, 409600, 2);
        assert oldOutput.known() && !oldOutput.inProgress() && oldOutput.route().isEmpty() && oldOutput.outputStars() == 2;
        assert !StarAltarMachine.progress(a.id(), 2048, 409600, 819200, 0).known();
        assert !StarAltarMachine.progress(a.id(), 409600, 409600, 409600, 1).known();
        System.out.println("PASS native stacks: plain sample names, numbered fragments, independent routes, components, split/overlapping stock, reload and progress");
    }
}
