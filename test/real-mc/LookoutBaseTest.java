package longlong.worksite;

import java.util.Set;
import java.util.UUID;
import longlong.learning.LookoutRhythm.Kind;
import longlong.learning.LookoutRhythm.Notice;
import longlong.worksite.JournalCare.Preferences;
import longlong.worksite.JournalCare.Topic;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Exercise the real base book; its Direction fields require the complete Minecraft runtime. */
public final class LookoutBaseTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var bag = new SimpleContainer(new ItemStack(Items.IRON_INGOT), new ItemStack(Items.APPLE),
                ItemStack.EMPTY, new ItemStack(Items.IRON_INGOT, 5), new ItemStack(Items.COAL));
        assert Lookout.materials(bag).equals(Set.of("coal", "iron_ingot"));
        assert bag.countItem(Items.IRON_INGOT) == 6 && bag.countItem(Items.APPLE) == 1;
        var b = new BaseBook();
        assert Lookout.blockage(null) == null;
        b.open = true;
        b.observed = 40;
        b.reason = "material";
        assert Lookout.blockage(b) == null; // no grant
        b.grant = new UUID(0, 1);
        b.record(1, "made", "minecraft:stick", 4, 0, "");
        var stockOnly = Preferences.DEFAULTS.toggle(Topic.TROUBLE);
        var troubleOnly = Preferences.DEFAULTS.toggle(Topic.SHORTAGE);
        for (String reason : new String[]{"tillfull", "material", "supply", "full", "bench", "nobench",
                "roadblocked", "torchstock", "wood", "annexblocked"}) {
            b.reason = reason;
            var work = Lookout.blockage(b);
            assert work.reason().equals(reason) && work.observed() == 40 && work.receipt() == 1;
            boolean shortage = Set.of("material", "supply", "torchstock", "wood").contains(reason);
            assert (Lookout.blockage(b, stockOnly) != null) == shortage;
            assert (Lookout.blockage(b, troubleOnly) != null) != shortage;
            assert Lookout.blockage(b, Preferences.DEFAULTS.toggle(Topic.WORK)) == null;
        }
        for (String reason : new String[]{"audit", "inspect", "made", "traded", "lit", "waiting", "asleep",
                "paused", "check", "recheck", "unknown"}) {
            b.reason = reason;
            assert Lookout.blockage(b) == null;
        }
        b.reason = "material";
        b.pause();
        assert Lookout.blockage(b) == null;
        b.revoke();
        assert Lookout.blockage(b) == null;
        hintsAndAddress();
    }

    private static void hintsAndAddress() {
        var find = new Notice(Kind.MATERIAL, "diamond");
        var ordinary = Lookout.line(find, Preferences.DEFAULTS, true);
        assert body(ordinary).getKey().equals("craftai.command.lookout.material.diamond");
        assert links(ordinary).equals(Set.of("/craftai pantry plan minecraft:diamond_pickaxe", "/craftai lookout quiet"));
        var muted = Lookout.line(find, Preferences.DEFAULTS.toggle(Topic.RECIPE), true);
        var restricted = Lookout.line(find, Preferences.DEFAULTS, false);
        for (var line : new Component[]{muted, restricted}) {
            assert body(line).getKey().equals("craftai.journal.care.found");
            assert links(line).equals(Set.of("/craftai lookout quiet"));
        }
        var addressed = Lookout.line(new Notice(Kind.WORK, "full"), Preferences.DEFAULTS.named("小船长"), true);
        assert body(addressed).getKey().equals("craftai.journal.care.address");
        var name = (Component)body(addressed).getArgs()[0];
        assert name.getString().equals("小船长") && name.getStyle().getClickEvent() == null;
        assert links(addressed).equals(Set.of("/craftai base status", "/craftai lookout quiet"));
    }

    private static TranslatableContents body(Component line) {
        var speech = (TranslatableContents)line.getContents();
        return (TranslatableContents)((Component)speech.getArgs()[0]).getContents();
    }

    private static Set<String> links(Component line) {
        var values = new java.util.HashSet<String>();
        for (var part : line.getSiblings()) {
            var link = part.getStyle().getClickEvent();
            if (link == null) continue;
            assert link.getAction() == ClickEvent.Action.RUN_COMMAND;
            values.add(link.getValue());
        }
        return values;
    }
}
