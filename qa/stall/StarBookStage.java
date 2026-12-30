package ourscraft.trial;

import java.util.HashSet;
import java.util.Set;
import java.util.List;
import longlong.worksite.StarJournal;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import static ourscraft.trial.Trial.*;

final class StarBookStage extends StarActions {
    private static final Set<String> LATE = Set.of("trip.nether", "trip.ember", "cross.machine", "cross.steel",
            "cross.dragon", "cross.ignite", "cross.loop", "cross.home", "cross.star", "cross.materials");
    private final Set<String> original = new HashSet<>();
    private final Set<String> accessible = new HashSet<>();

    private void starter(StarJournal.View v) {
        for (var row : v.rows()) {
            check(!LATE.contains(row.id()), "premature theme " + row.id());
            accessible.add(row.id());
        }
    }

    @Override protected void setup(ServerPlayer player, BlockPos site) {
        // Enough wood for the boat finale, still no log and no workbench milestone.
        player.getInventory().setItem(5, new ItemStack(Items.OAK_PLANKS, 5));
        journal();
        page("TONIGHT", v -> {
            starter(v);
            for (var r : v.rows()) original.add(r.id());
            return original.size() == 3;
        });
        shot("stars-tonight");
        press("do.draw");
        page("TONIGHT", v -> {
            starter(v);
            check(v.rows().size() == 3 && v.rows().stream().noneMatch(c -> original.contains(c.id())), "new hand");
            return true;
        });
        press("mood.any");
        press("mood.explore");
        press("tab.themes");
        int i = 0;
        for (String topic : List.of("shop","wish","relay","skill","hunt","trip","factory","cross")) {
            if (i++ > 0) press("do.next_theme");
            page("THEMES", v -> {
                if (!v.theme().equals(topic)) return false;
                starter(v);
                log("visible " + topic + ": " + v.rows().stream().map(StarJournal.Row::id).toList());
                return true;
            });
            if (topic.equals("trip")) shot("stars-travel");
        }
        press("card.cross.wood.title");
        shot("stars-wood");
        press("do.ending");
        shot("stars-ending");
        press("ending.boat");
        press("tab.tonight");
        page("TONIGHT", v -> v.rows().getFirst().id().equals("cross.wood"));
        press("do.shelve");
        press("do.resume");
        server("a birch log in the same open journal", p -> {
            p.getInventory().setItem(6, new ItemStack(Items.BIRCH_LOG));
            return true;
        });
        page("TONIGHT", v -> v.rows().getFirst().lines().getFirst().getString()
                .contains(StarJournal.text("goal.boat").getString()));
        shot("stars-step-two");
        server("board a real boat", p -> {
            var boat = new Boat(p.serverLevel(), p.getX(), p.getY(), p.getZ());
            check(p.serverLevel().addFreshEntity(boat) && p.startRiding(boat), "boat");
            return true;
        });
        page("TONIGHT", v -> v.rows().stream().noneMatch(r -> r.id().equals("cross.wood") &&
                r.actions().stream().anyMatch(a -> a.code().equals("shelve"))));
        press("tab.history");
        page("HISTORY", v -> v.rows().stream().anyMatch(r -> r.id().equals("act:1")));
        shot("stars-record");
        server("live history", p -> {
            p.stopRiding();
            p.getInventory().setItem(7, new ItemStack(Items.EMERALD));
            return true;
        });
        page("HISTORY", v -> v.rows().stream().anyMatch(r -> r.id().equals("first:emerald")));
        shot("stars-emerald");
        press("tab.dream");
        page("DREAM", v -> !v.rows().isEmpty());
        shot("stars-dream");
        server("early hands checked", p -> {
            check(accessible.size() >= 12, "early variety " + accessible);
            log("PASS survival, journal stayed open: 8 themes / " + accessible.size() + " distinct starters; "
                    + "no Nether, dragon, industrial or star spoilers; redraw, mood, pause, resume, birch + boat, emerald");
            return true;
        });
    }
}
