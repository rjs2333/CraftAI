package ourscraft.trial;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import longlong.worksite.StarJournal;
import longlong.worksite.StarJournal.Request;
import longlong.worksite.StarJournal.Row;
import longlong.worksite.StarJournal.Tab;
import longlong.worksite.StarJournal.View;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import static ourscraft.trial.Trial.log;

/** Exercise the journal's real request and revision checks. Only its watch action is submitted. */
final class StarAltarQaJournal {
    private static final String QUEST = "dev.ftb.mods.ftbquests.quest.";
    private static final String TEAMS = "dev.ftb.mods.ftbteams.api.";
    private static final List<String> STAR_QUESTS = List.of("05850541675B2493", "5436157FDFC9633E");
    private static final Set<String> LATE = Set.of("cross.materials", "cross.star", "cross.ignite", "cross.loop", "cross.home");
    private final ServerPlayer player;
    private long revision;
    private boolean ok = true;

    StarAltarQaJournal(ServerPlayer player) {
        this.player = player;
    }

    private void expect(boolean condition, String description) {
        if (condition) return;
        ok = false;
        log("starsaltar JOURNAL MISMATCH " + description);
    }

    private View request(Request q) {
        var level = player.serverLevel();
        var view = StarJournal.request(level.getServer(), player.getUUID(), level.dimension(), q);
        expect(view.tab() == q.tab() && !message(view.notice(), "notice.off"), "journal unavailable: " + q.tab());
        return view;
    }

    private View refresh(Tab tab) {
        return request(new Request(tab, "cross", "", "", 0, ""));
    }

    private static boolean message(Component line, String key) {
        return line.getContents() instanceof TranslatableContents text && text.getKey().equals("ourscraft.star." + key);
    }

    /** Resolve the existing team without getTeamData(Player), which may create new FTB data. */
    private void lockedQuests(String phase) throws ReflectiveOperationException {
        var file = Class.forName(QUEST + "ServerQuestFile").getField("INSTANCE").get(null);
        var api = Class.forName(TEAMS + "FTBTeamsAPI").getMethod("api").invoke(null);
        var manager = Class.forName(TEAMS + "FTBTeamsAPI$API").getMethod("getManager").invoke(api);
        var party = ((Optional<?>) Class.forName(TEAMS + "TeamManager").getMethod("getTeamForPlayerID", UUID.class)
                .invoke(manager, player.getUUID())).orElseThrow();
        var id = Class.forName(TEAMS + "Team").getMethod("getTeamId").invoke(party);
        var team = file.getClass().getMethod("getNullableTeamData", UUID.class).invoke(file, id);
        var quest = Class.forName(QUEST + "Quest");
        var data = Class.forName(QUEST + "TeamData");
        for (var key : STAR_QUESTS) {
            var row = file.getClass().getMethod("getQuest", long.class).invoke(file, Long.parseUnsignedLong(key, 16));
            if (row == null || team == null) {
                expect(false, "missing original FTB quest or active team: " + key);
                continue;
            }
            long count;
            try (var dependencies = (Stream<?>) quest.getMethod("streamDependencies").invoke(row)) {
                count = dependencies.count();
            }
            boolean unlocked = (boolean) data.getMethod("areDependenciesComplete", quest).invoke(team, row);
            boolean complete = (boolean) data.getMethod("isCompleted", Class.forName(QUEST + "QuestObject")).invoke(team, row);
            log("starsaltar FTB " + phase + " id=" + key + " prerequisites=" + count
                    + " depsMet=" + unlocked + " complete=" + complete);
            expect(count > 0 && !unlocked && !complete, "star prerequisites already met: " + key);
        }
    }

    void hidden(String phase) {
        try {
            lockedQuests(phase);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            expect(false, "cannot verify native FTB locks: " + error);
        }
        var history = refresh(Tab.HISTORY).rows().stream().map(Row::id).toList();
        var themes = refresh(Tab.THEMES);
        var offers = themes.rows().stream().map(Row::id).toList();
        log("starsaltar visibility " + phase + " cross=" + offers);
        expect(history.stream().anyMatch(id -> id.startsWith("quest:"))
                && STAR_QUESTS.stream().noneMatch(key -> history.contains("quest:" + key)),
                "FTB history unavailable or locked star quests shown");
        expect(themes.theme().equals("cross") && offers.stream().noneMatch(LATE::contains),
                "locked advanced star options: " + offers);
    }

    void firsts(String phase, boolean received, boolean witnessed, boolean changed) {
        var view = refresh(Tab.HISTORY);
        var keys = view.rows().stream().map(Row::id).filter(id -> id.startsWith("first:star")).toList();
        log("starsaltar firsts " + phase + " revision=" + view.revision() + " " + keys);
        expect(keys.contains("first:star") == received && keys.contains("first:star_altar") == witnessed
                && !keys.contains("first:star_craft") && keys.size() == (received ? 1 : 0) + (witnessed ? 1 : 0),
                "wrong acquisition, altar witness or personal crafting credit at " + phase);
        if (changed) expect(view.revision() > revision, "no journal revision for " + phase);
        var again = refresh(Tab.HISTORY);
        expect(again.revision() == view.revision() && keys.equals(again.rows().stream().map(Row::id)
                .filter(id -> id.startsWith("first:star")).toList()), "unstable history after refresh");
        revision = view.revision();
    }

    private static String target(BlockPos pos) {
        return "view:" + pos.asLong() + "/" + StarAltarQaMaterials.ALTAR;
    }

    void begin(BlockPos pos) {
        var work = refresh(Tab.WORK);
        var row = work.rows().stream().filter(r -> r.id().equals(target(pos))).findFirst();
        if (work.busy() || row.isEmpty() || row.get().actions().stream().noneMatch(a -> a.code().equals("watch"))) {
            expect(false, "no watch action for aimed controller: " + work.rows().stream().map(Row::id).toList());
            return;
        }
        var reply = request(new Request(Tab.WORK, work.theme(), row.get().id(), "watch", work.revision(), ""));
        log("starsaltar watch request revision=" + work.revision() + " busy=" + reply.busy()
                + " notice=" + reply.notice().getString());
        expect(reply.busy() && message(reply.notice(), "notice.watching"), "watch request refused");
        state(pos, "watching", true);
    }

    void state(BlockPos pos, String expected, boolean busy) {
        var view = refresh(Tab.WORK);
        var row = view.rows().stream().filter(r -> r.id().equals(target(pos))).findFirst();
        var lines = row.map(Row::lines).orElse(List.of());
        log("starsaltar work expected=" + expected + " busy=" + view.busy() + " status="
                + (lines.isEmpty() ? "missing" : lines.getFirst().getString()));
        expect(view.busy() == busy && lines.stream().anyMatch(line -> message(line, "lab." + expected))
                && row.orElseThrow().actions().stream().anyMatch(action -> action.code().equals(busy ? "stop" : "watch")),
                "work refresh failed for " + expected);
    }

    boolean passed() { return ok; }
}
