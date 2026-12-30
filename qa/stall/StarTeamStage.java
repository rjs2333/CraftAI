package ourscraft.trial;

import java.util.Optional;
import java.util.UUID;
import longlong.worksite.StarJournal.Row;
import longlong.worksite.StarJournal.View;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import static longlong.worksite.StarJournal.text;
import static ourscraft.trial.Trial.check;
import static ourscraft.trial.Trial.log;

/** A personal invitation must survive, but not advance in, a party with the same unlocked quest. */
final class StarTeamStage extends StarActions {
    private static final String QUESTS = "dev.ftb.mods.ftbquests.quest.";
    private static final String TEAMS = "dev.ftb.mods.ftbteams.api.";
    private static final String LOGS = "quest:5CF320E9C4C1B1E1", TABLE = "quest:282CE3A088AE5CFB";
    private static final String WOOD = "cross.wood";
    private Object file, manager, party;
    private UUID personal;
    private Screen open; // Client thread only.

    @Override protected void setup(ServerPlayer player, BlockPos site) throws Exception {
        file = Class.forName(QUESTS + "ServerQuestFile").getField("INSTANCE").get(null);
        var api = Class.forName(TEAMS + "FTBTeamsAPI").getMethod("api").invoke(null);
        manager = Class.forName(TEAMS + "FTBTeamsAPI$API").getMethod("getManager").invoke(api);
        personal = id(team(player));
        noTableCraft(player);

        journal();
        doNext("remember open journal", mc -> open = mc.screen);
        press("tab.history");
        history(null, null, false);
        press("tab.themes");
        press("do.back_theme"); // shop -> ink -> cross
        press("do.back_theme");
        page("THEMES", v -> v.theme().equals("cross") && row(v, WOOD) == null && row(v, "cross.table") == null);
        ftb("personal: submit the alternative CA51 checkmark", p -> submit(p, 0xCA52L));
        page("THEMES", v -> v.theme().equals("cross") && row(v, WOOD) != null && row(v, "cross.table") == null);
        press("card.cross.wood.title");
        press("do.begin");
        press("tab.tonight");
        trip("current", true, false);
        shot("starsteam-personal");

        ftb("create a real party; preserve the unlocked prerequisite", p -> {
            var color = Class.forName("dev.ftb.mods.ftblibrary.icon.Color4I");
            party = manager.getClass().getMethod("createPartyTeam", ServerPlayer.class, String.class,
                    String.class, color).invoke(manager, p, "StarTeam", "", color.getField("BLUE").get(null));
            check(!id(party).equals(personal) && id(team(p)).equals(id(party)), "distinct active party");
        });
        trip("suspended", true, false);
        shot("starsteam-suspended");
        press("tab.history");
        history("ready", null, false);
        ftb("party: hold birch while the old invitation is active", p -> CoachGrowth.birch(p, team(p)));
        history("done", "ready", false);
        press("tab.themes");
        page("THEMES", v -> v.theme().equals("cross") && row(v, "cross.table") != null);
        shot("starsteam-workbench");
        press("tab.history");
        ftb("party: show an existing table, not a craft", p -> {
            CoachGrowth.finished(p, team(p));
            p.getInventory().setItem(2, new ItemStack(Items.CRAFTING_TABLE));
            submit(p, 0x746C44D800F4E4FBL);
        });
        history("done", "done", false);
        shot("starsteam-party");
        press("tab.tonight");
        trip("suspended", true, false);
        press("do.shelve");
        trip("suspended", false, false);

        ftb("leave the party empty-handed; return to the original team", p -> {
            noTableCraft(p);
            var bag = p.getInventory();
            check(bag.getItem(1).is(Items.BIRCH_LOG) && bag.getItem(2).is(Items.CRAFTING_TABLE),
                    "both party samples still held");
            bag.removeItem(1, 1);
            bag.removeItem(2, 1);
            party.getClass().getMethod("leave", UUID.class).invoke(party, p.getUUID());
            check(personal.equals(id(team(p))), "same personal team after leaving");
        });
        trip("waiting", false, true);
        shot("starsteam-restored");
        press("do.resume");
        trip("current", true, false);
        press("tab.history");
        history("ready", null, false);
        ftb("personal: a fresh birch log after resuming", p -> CoachGrowth.birch(p, team(p)));
        history("done", "ready", true);
        doNext("same journal throughout", mc -> check(mc.screen == open, "journal was replaced"));
        shot("starsteam-finished");
        ftb("personal: check the actual quest and crafting statistic", p -> {
            CoachGrowth.finished(p, team(p));
            noTableCraft(p);
            log("PASS starsteam: personal -> party -> personal; locked, accepted, suspended, resumed; "
                    + "one wood story, no personal table craft; journal stayed open");
        });
        client("pick the newly unlocked workbench", mc -> {
            if (!ready(mc.screen)) return false;
            BookControls.click(mc.screen, row(view(mc.screen), TABLE).title());
            return true;
        });
        press("do.task");
        int[] polls = {0};
        client("the original FTB page for exactly this task", mc -> {
            try {
                var displayed = PackCoachStage.viewedQuest(mc.screen);
                if (displayed == null) {
                    if (++polls[0] == 6) {
                        var clientBook = Class.forName("dev.ftb.mods.ftbquests.client.ClientQuestFile");
                        var file = clientBook.getField("INSTANCE").get(null);
                        var state = view(mc.screen);
                        log("FTB client: ready=" + clientBook.getMethod("exists").invoke(null)
                                + ", page=" + (file != null && clientBook.getMethod("get", long.class)
                                        .invoke(file, 0x282CE3A088AE5CFBL) != null)
                                + ", screen=" + (mc.screen == null ? "none" : mc.screen.getClass().getSimpleName())
                                + ", response=" + (state == null ? "left" : state.notice().getString()));
                        ourscraft.trial.Trial.photo("starsteam-opening");
                    }
                    return false;
                }
                check(displayed == 0x282CE3A088AE5CFBL, "wrong team quest on screen");
                log("PASS starsteam: history opened the actual FTB crafting table quest");
                return true;
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        shot("starsteam-live-quest");
    }

    private static void noTableCraft(ServerPlayer p) {
        check(p.getStats().getValue(Stats.ITEM_CRAFTED, Items.CRAFTING_TABLE) == 0, "no personal table craft");
    }

    private static Row row(View v, String id) {
        return v.rows().stream().filter(r -> r.id().equals(id)).findFirst().orElse(null);
    }

    private void trip(String state, boolean shelve, boolean resume) {
        page("TONIGHT", v -> {
            var r = row(v, WOOD);
            var title = state.equals("suspended") ? text(state) : text(state, text("card.cross.wood.title"));
            if (r == null || !r.title().equals(title)
                    || r.actions().stream().anyMatch(a -> a.code().equals("shelve")) != shelve
                    || r.actions().stream().anyMatch(a -> a.code().equals("resume")) != resume) return false;
            log("starsteam wood: " + state + ", shelve=" + shelve + ", resume=" + resume);
            return true;
        });
    }

    private static boolean status(Row r, String expected) {
        return expected == null ? r == null : r != null && r.lines().getFirst().equals(text("quest." + expected));
    }

    private void history(String logs, String table, boolean finished) {
        page("HISTORY", v -> {
            check(row(v, "first:table") == null, "team possession is not a personal craft");
            var acts = v.rows().stream().filter(r -> r.id().startsWith("act:")).toList();
            check(acts.size() <= (finished ? 1 : 0), "no early or duplicate story credit");
            if (finished && (acts.isEmpty() || !acts.getFirst().id().equals("act:1")
                    || !acts.getFirst().title().equals(text("act", 1, text("card.cross.wood.title"))))) return false;
            if (row(v, "team") != null || !status(row(v, LOGS), logs) || !status(row(v, TABLE), table)) return false;
            log("starsteam history: logs=" + (logs == null ? "hidden" : logs)
                    + ", table=" + (table == null ? "hidden" : table) + ", acts=" + acts.size() + ", first:table absent");
            return true;
        });
    }

    private static UUID id(Object team) throws ReflectiveOperationException {
        return (UUID) team.getClass().getMethod("getTeamId").invoke(team);
    }

    private Object team(ServerPlayer p) throws ReflectiveOperationException {
        var current = ((Optional<?>) manager.getClass().getMethod("getTeamForPlayer", ServerPlayer.class)
                .invoke(manager, p)).orElseThrow();
        var data = ((Optional<?>) file.getClass().getMethod("getTeamData", Player.class).invoke(file, p)).orElseThrow();
        check(id(current).equals(id(data)), "FTB Teams and Quests agree on the active team");
        return data;
    }

    private void submit(ServerPlayer p, long taskId) throws ReflectiveOperationException {
        var task = file.getClass().getMethod("getTask", long.class).invoke(file, taskId);
        task.getClass().getMethod("submitTask", Class.forName(QUESTS + "TeamData"), ServerPlayer.class)
                .invoke(task, team(p), p);
    }

    @FunctionalInterface private interface Action { void run(ServerPlayer p) throws Exception; }

    private void ftb(String name, Action action) {
        server(name, p -> {
            try {
                action.run(p);
                return true;
            } catch (Exception e) { throw new AssertionError(name, e); }
        });
    }
}
