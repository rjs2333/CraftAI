package ourscraft.trial;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import static ourscraft.trial.Trial.check;
import static ourscraft.trial.Trial.log;

/** Runs against the installed pack's unmodified quest chapters, not the coach fixture. */
final class StarAtmStage implements Stage {
    private static final String LOG = "5CF320E9C4C1B1E1", TABLE = "282CE3A088AE5CFB", PICK = "7975C7145572C438",
            RAW = "58B125BD4876054C", INGOT = "6F62B5510FA881CD", MACHINE = "162CE44400A63575",
            STEEL = "1B6DDF50D00CBB31", STAR = "05850541675B2493", AUTO = "5436157FDFC9633E";
    private static final String Q = "dev.ftb.mods.ftbquests.quest.";
    private static final String AE2_START = "68B0B3DAF1145191", CHARGER_TASK = "29C4195E8366DBDD",
            METEORITE = "51236544BFEF487B";
    private Object file, team;
    private int step;

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) throws Exception {
        if (tick % 15 != 0) return false;
        if (team == null) {
            file = Class.forName(Q + "ServerQuestFile").getField("INSTANCE").get(null);
            team = ((Optional<?>) file.getClass().getMethod("getTeamData", Player.class).invoke(file, player)).orElseThrow();
        }
        Map<?, ?> entries = read(player, Set.of(LOG, TABLE, PICK, RAW, INGOT, MACHINE, STEEL, STAR, AUTO));
        log("ATM10 " + step + " visible: " + entries.values());
        check(!entries.containsKey(STAR) && !entries.containsKey(AUTO), "no endgame invitation here");
        switch (step++) {
            case 0 -> {
                expect(entries, LOG, "ready", "#minecraft:logs");
                expect(entries, RAW, "ready", "alltheores:raw_osmium");
                check(!entries.containsKey(TABLE) && !entries.containsKey(PICK) && !entries.containsKey(INGOT)
                        && !entries.containsKey(MACHINE) && !entries.containsKey(STEEL), "locked paths");
                check(!browse(player, "").isEmpty(), "opening page");
                check(browse(player, "#minecraft:logs").contains(LOG), "log filter is discoverable");
                var stars = browse(player, "allthetweaks:atm_star");
                check(!stars.contains(STAR) && !stars.contains(AUTO), "neither locked star quest is offered");
                check(!browse(player, TABLE).contains(TABLE), "table not yet available");
                var task = task("285A53DB9D54595D");
                var test = task.getClass().getMethod("test", ItemStack.class);
                check((boolean)test.invoke(task, new ItemStack(Items.BIRCH_LOG))
                        && !(boolean)test.invoke(task, new ItemStack(Items.BIRCH_PLANKS)), "actual filter on ATM10");
                show(player, "285A53DB9D54595D", "minecraft:birch_log");
            }
            case 1 -> {
                expect(entries, LOG, "done", "#minecraft:logs");
                expect(entries, TABLE, "ready", "minecraft:crafting_table");
                check(!browse(player, LOG).contains(LOG) && browse(player, TABLE).contains(TABLE),
                        "birch retires the log invitation and opens the table");
                check(!entries.containsKey(PICK), "pick needs the table");
                show(player, "746C44D800F4E4FB", "minecraft:crafting_table");
            }
            case 2 -> {
                expect(entries, TABLE, "done", "minecraft:crafting_table");
                expect(entries, PICK, "ready", "minecraft:wooden_pickaxe");
                check(browse(player, "Wooden_Pick").contains(PICK), "book goal outside the ten milestones");
                log("PASS ATM10 browse: live unlocks, no completed log or locked star goals, wooden pick " + PICK);
                show(player, "10CE7D11B912F418", "alltheores:raw_osmium");
            }
            case 3 -> {
                expect(entries, RAW, "done", "alltheores:raw_osmium");
                expect(entries, INGOT, "ready", "alltheores:osmium_ingot");
                check(!entries.containsKey(STEEL), "steel still locked");
                show(player, "52967F83338A3AC3", "alltheores:osmium_ingot");
            }
            case 4 -> {
                expect(entries, INGOT, "done", "alltheores:osmium_ingot");
                expect(entries, MACHINE, "ready", "mekanism:metallurgic_infuser");
                check(!entries.containsKey(STEEL), "infuser before steel");
                show(player, "28277BA9F319240D", "mekanism:metallurgic_infuser");
            }
            case 5 -> {
                expect(entries, MACHINE, "done", "mekanism:metallurgic_infuser");
                expect(entries, STEEL, "ready", "alltheores:steel_ingot");
                show(player, "1B9B1874D39C8B77", "alltheores:steel_ingot");
            }
            case 6 -> {
                expect(entries, STEEL, "done", "alltheores:steel_ingot");
                log("PASS ATM10 unmodified starter and Mekanism quests: birch -> table, raw -> ingot -> infuser -> steel; "
                        + "inventory supplied by trial, native tasks detected it, no claim of personal crafting");
                // The two-chapter profile also has the AE2 mod, but only full has the AE2 chapter.
                if (((List<?>) file.getClass().getMethod("getAllChapters").invoke(file)).size() == 2) return true;
                var chapter = file.getClass().getMethod("getChapter", long.class).invoke(file, 0x07210DDF872160BAL);
                check(chapter != null && ((List<?>) chapter.getClass().getMethod("getQuests").invoke(chapter)).size() == 72,
                        "full AE2 chapter");
                check(!read(player, Set.of(AE2_START)).containsKey(AE2_START), "charger needs a chest first");
                show(player, "408C5263C4664195", "minecraft:chest");
            }
            case 7 -> {
                expect(read(player, Set.of(AE2_START)), AE2_START, "ready", "ae2:charger");
                check(browse(player, "ae2:charger").contains(AE2_START), "AE2 chapter with task dependencies is searchable");
                show(player, CHARGER_TASK, "ae2:charger");
            }
            case 8 -> {
                var next = read(player, Set.of(AE2_START, CHARGER_TASK, METEORITE));
                expect(next, AE2_START, "started", "ae2:inscriber");
                check(!next.containsKey(CHARGER_TASK) && !next.containsKey(METEORITE),
                        "the charger task is neither a quest nor the whole parent");
                check(browse(player, "ae2:inscriber").contains(AE2_START), "next step has the same quest ID");
                log("PASS ATM10 AE2: 72 quests, chest unlocked charger, charger alone left " + AE2_START
                        + " started at inscriber; no child ID or premature meteorite quest");
                return true;
            }
        }
        return false;
    }

    private static Object field(Object record, String name) throws Exception {
        var accessor = record.getClass().getDeclaredMethod(name);
        accessor.setAccessible(true);
        return accessor.invoke(record);
    }

    private Map<?, ?> read(ServerPlayer player, Set<String> ids) throws Exception {
        var method = Class.forName("longlong.worksite.GrowthQuests")
                .getDeclaredMethod("read", ServerPlayer.class, Set.class);
        method.setAccessible(true);
        var result = method.invoke(null, player, ids);
        check(field(result, "state").equals("ready")
                && field(result, "team").equals(team.getClass().getMethod("getTeamId").invoke(team)), "active team");
        return (Map<?, ?>)field(result, "entries");
    }

    // Inspect the opening page or all hits for a specific search, including routes from other chapters.
    private Set<String> browse(ServerPlayer player, String query) throws Exception {
        var method = Class.forName("longlong.worksite.GrowthQuests")
                .getDeclaredMethod("browse", ServerPlayer.class, String.class, int.class);
        method.setAccessible(true);
        var ids = new HashSet<String>();
        for (int page = 1; ; page++) {
            long start = System.nanoTime();
            var result = method.invoke(null, player, query, page);
            long micros = (System.nanoTime() - start) / 1000;
            var rows = (List<?>) field(result, "entries");
            boolean more = (boolean) field(result, "more");
            check(field(result, "state").equals("ready") && field(result, "page").equals(page)
                    && rows.size() <= 12 && (!more || rows.size() == 12), "browse page");
            for (var row : rows) check(ids.add((String) field(row, "id")), "duplicate quest");
            var snapshot = read(player, ids);
            for (var row : rows) {
                var id = (String) field(row, "id");
                var current = snapshot.get(id);
                check(current != null && !field(row, "status").equals("done"), "available quest");
                if (id.equals(LOG) || id.equals(TABLE) || id.equals(PICK))
                    check(!((String) field(row, "chapter")).isBlank() && !((String) field(row, "title")).isBlank(),
                            "starter chapter and quest titles");
                for (String name : List.of("item", "status", "current", "total"))
                    check(field(row, name).equals(field(current, name)), "browse/snapshot " + name);
            }
            log("ATM10 browse '" + query + "' page=" + page + " size=" + rows.size()
                    + " more=" + more + " us=" + micros);
            if (!more || query.isEmpty()) return ids;
        }
    }

    private Object task(String hex) throws Exception {
        return file.getClass().getMethod("getTask", long.class).invoke(file, Long.parseLong(hex, 16));
    }

    private void show(ServerPlayer player, String id, String name) throws Exception {
        var item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(name)).orElseThrow();
        var action = task(id);
        ItemStack stack = new ItemStack(item);
        check((boolean)action.getClass().getMethod("test", ItemStack.class).invoke(action, stack), "expected item " + name);
        player.getInventory().setItem(7 + step, stack);
        action.getClass().getMethod("submitTask", Class.forName(Q + "TeamData"), ServerPlayer.class, ItemStack.class)
                .invoke(action, team, player, ItemStack.EMPTY);
    }

    private static void expect(Map<?, ?> entries, String id, String status, String item) throws Exception {
        var entry = entries.get(id);
        check(entry != null && field(entry, "status").equals(status) && field(entry, "item").equals(item),
                "missing or stale " + id + " " + status + " " + item);
    }
}
