package ourscraft.trial;

import java.util.Map;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.ModList;
import static ourscraft.trial.Trial.check;

/** Only the isolated coach fixture. Keep team identities on the logical server, out of screenshots and logs. */
final class CoachGrowth {
    private static final String LOGS = "5CF320E9C4C1B1E1";
    private static final String TABLE = "282CE3A088AE5CFB";
    private static final String STONE = "000000000000CA11";
    private static final String OTHER = "000000000000CA51";
    private static final Set<String> WANTED = Set.of(LOGS, TABLE, STONE, OTHER, "000000000000CA21",
            "000000000000CA31", "000000000000CA41", "000000000000CA61", "000000000000CB11");

    // ATM10's two opening targets, gated here by a separate pair of alternative fixture quests.
    static final String QUESTS = """
            {id: "5CF320E9C4C1B1E1", x: 0.0d, y: -2.0d, icon: {id: "minecraft:oak_log"},
             dependencies: ["000000000000CA11", "000000000000CA51"], dependency_requirement: "one_completed",
             tasks: [{id: "285A53DB9D54595D", type: "item", item: {count: 1, id: "ftbfiltersystem:smart_filter",
              components: {"ftbfiltersystem:filter": "item_tag(minecraft:logs)"}}}]},
            {id: "282CE3A088AE5CFB", x: 2.0d, y: -2.0d, dependencies: ["5CF320E9C4C1B1E1"],
             tasks: [{id: "746C44D800F4E4FB", type: "item", item: {count: 1, id: "minecraft:crafting_table"}}]},
            """;

    private static Object field(Object record, String name) throws Exception {
        var accessor = record.getClass().getDeclaredMethod(name);
        accessor.setAccessible(true);
        return accessor.invoke(record);
    }

    private static Object read(ServerPlayer player) throws Exception {
        var method = Class.forName("longlong.worksite.GrowthQuests")
                .getDeclaredMethod("read", ServerPlayer.class, Set.class);
        method.setAccessible(true);
        return method.invoke(null, player, WANTED);
    }

    static void absent(ServerPlayer player) throws Exception {
        var result = read(player);
        check(field(result, "state").equals("absent") && field(result, "team") == null
                && ((Map<?, ?>) field(result, "entries")).isEmpty(), "no FTB team in vanilla");
    }

    private static Map<?, ?> entries(ServerPlayer player, Object team) throws Exception {
        var result = read(player);
        check(field(result, "state").equals("ready")
                && team.getClass().getMethod("getTeamId").invoke(team).equals(field(result, "team")),
                "quest snapshot belongs to current team");
        return (Map<?, ?>) field(result, "entries");
    }

    static void before(ServerPlayer player, Object team) throws Exception {
        check(ModList.get().isLoaded("ftbfiltersystem") && ModList.get().isLoaded("ftbxmodcompat"),
                "coachftb needs Filter System and XMod Compat");
        var quests = entries(player, team);
        check(quests.keySet().equals(Set.of(STONE, OTHER, "000000000000CA41", "000000000000CA61")),
                "four quests before unlocking either branch; hidden pages omitted");
        var stone = quests.get(STONE);
        check(field(stone, "status").equals("started") && (long) field(stone, "current") == 1
                && (long) field(stone, "total") == 4, "actual player team progress");
    }

    static void unlocked(ServerPlayer player, Object team) throws Exception {
        var quests = entries(player, team);
        check(field(quests.get(STONE), "status").equals("done") && field(quests.get(OTHER), "status").equals("ready")
                && quests.containsKey(LOGS) && !quests.containsKey(TABLE), "one_completed unlocks only the log task");
        var logs = quests.get(LOGS);
        check(field(logs, "item").equals("#minecraft:logs") && field(logs, "status").equals("ready")
                && (long) field(logs, "current") == -1 && (long) field(logs, "total") == -1,
                "actual tag, not oak icon; hidden counts stay hidden");
    }

    static void birch(ServerPlayer player, Object team) throws Exception {
        var file = team.getClass().getMethod("getFile").invoke(team);
        var step = file.getClass().getMethod("getTask", long.class).invoke(file, 0x285A53DB9D54595DL);
        var test = step.getClass().getMethod("test", ItemStack.class);
        var birch = new ItemStack(Items.BIRCH_LOG);
        check((boolean) test.invoke(step, birch) && !(boolean) test.invoke(step, new ItemStack(Items.BIRCH_PLANKS)),
                "live ItemTask accepts birch logs but not planks");
        player.getInventory().setItem(1, birch);
        // Ask FTB itself to evaluate the inventory, independent of the inventory event tick.
        step.getClass().getMethod("submitTask", Class.forName("dev.ftb.mods.ftbquests.quest.TeamData"),
                ServerPlayer.class, ItemStack.class).invoke(step, team, player, ItemStack.EMPTY);
    }

    static void finished(ServerPlayer player, Object team) throws Exception {
        var quests = entries(player, team);
        check(field(quests.get(LOGS), "status").equals("done") && field(quests.get(TABLE), "status").equals("ready")
                && field(quests.get(TABLE), "item").equals("minecraft:crafting_table")
                && player.getInventory().countItem(Items.BIRCH_LOG) == 1, "birch credited; workbench visible");
    }
}
