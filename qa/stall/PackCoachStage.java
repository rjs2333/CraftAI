package ourscraft.trial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import longlong.worksite.PantryView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.ModList;
import static ourscraft.trial.Trial.*;

/** Only for a new Trial directory. The FTB run starts with a real quest book, no rewards and no existing team. */
final class PackCoachStage implements Stage {
    private static final String FT = "dev.ftb.mods.ftbquests.";
    private static final String ACTIVE = "ftbquests:ca11";
    private static final String FOLLOW = "ftbquests:ca21";
    private static final String LINK = "/craftai coach ";
    private int step, next;
    private Object team, target;
    private volatile long viewed;
    private Screen bookScreen; // Only accessed on the client thread.
    private int bookReadyAt;
    private volatile Throwable screenError;
    private CompletableFuture<Void> sheet;

    /** Called by Trial before the integrated server loads its config; never overwrite a preexisting book. */
    static void prepare() throws IOException {
        String scenario = Files.readString(Path.of("scenario.txt")).strip();
        boolean supply = scenario.equals("coachmix");
        check("local-qa".equals(System.getProperty("ourscraft.fixture"))
                && (scenario.equals("coachftb") || scenario.equals("starsteam") || supply), "only the FTB fixture");
        Path dir = Path.of("config", "ftbquests", "quests");
        check(!Files.exists(dir), "fixture needs a fresh config directory");
        Files.createDirectories(dir.resolve("chapters"));
        Files.createDirectory(dir.resolve("lang"));
        Files.writeString(dir.resolve("data.snbt"), """
                {version: 13, progression_mode: "linear", pause_game: false}
                """, StandardOpenOption.CREATE_NEW);
        Files.writeString(dir.resolve("chapters/coach.snbt"), """
                {
                  id: "000000000000CA01", order_index: 0, quests: [
                    {id: "000000000000CA11", x: 0.0d, y: 0.0d, tasks: [
                      {id: "000000000000CA12", type: "item", item: "minecraft:%s", count: 4L,
                       consume_items: true, task_screen_only: true}
                    ]},
                    %s
                    {id: "000000000000CA21", x: 2.0d, y: 0.0d, dependencies: ["000000000000CA11"],
                     hide_until_deps_complete: true, tasks: [{id: "000000000000CA22", type: "checkmark"}]},
                    {id: "000000000000CA31", x: 4.0d, y: 0.0d, invisible: true,
                     tasks: [{id: "000000000000CA32", type: "checkmark"}]},
                    {id: "000000000000CA41", x: 0.0d, y: 2.0d, require_sequential_tasks: true, tasks: [
                      {id: "000000000000CA42", type: "checkmark"},
                      {id: "000000000000CA43", type: "item", item: "minecraft:diamond", count: 19L}
                    ]},
                    {id: "000000000000CA51", x: 2.0d, y: 2.0d, tasks: [{id: "000000000000CA52", type: "checkmark"}]},
                    {id: "000000000000CA61", x: 4.0d, y: 2.0d, tasks: [{id: "000000000000CA62", type: "checkmark"}]}
                  ]
                }
                """.formatted(supply ? "stone" : "cobblestone", supply ? "" : CoachGrowth.QUESTS),
                StandardOpenOption.CREATE_NEW);
        Files.writeString(dir.resolve("chapters/coach_hidden.snbt"), """
                {id: "000000000000CB01", order_index: 1, always_invisible: true, quests: [
                  {id: "000000000000CB11", tasks: [{id: "000000000000CB12", type: "checkmark"}]}
                ]}
                """, StandardOpenOption.CREATE_NEW);
        String titles = """
                {
                  "chapter.000000000000CA01.title": "开间小店",
                  "quest.000000000000CA11.title": "%s",
                  "quest.000000000000CA21.title": "规划门前小路",
                  "quest.000000000000CA21.quest_desc": [
                    "从店门口往外看，选一条让客人能走到柜台的路。",
                    "想好小路的走向，再回来打个勾。"
                  ],
                  "quest.000000000000CA31.title": "SECRET_QUEST",
                  "quest.000000000000CA41.title": "列张采买清单",
                  "quest.000000000000CA51.title": "挑个摆摊位置",
                  "quest.000000000000CA61.title": "给小店起名",
                  "quest.5CF320E9C4C1B1E1.title": "找一截木头",
                  "quest.282CE3A088AE5CFB.title": "做张工作台",
                  "chapter.000000000000CB01.title": "SECRET_CHAPTER",
                  "quest.000000000000CB11.title": "SECRET_PAGE"
                }
                """.formatted(supply ? "为村路准备四块石头" : "收集四块圆石");
        Files.writeString(dir.resolve("lang/en_us.snbt"), titles, StandardOpenOption.CREATE_NEW);
        Files.writeString(dir.resolve("lang/zh_cn.snbt"), titles, StandardOpenOption.CREATE_NEW);
    }

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) throws Exception {
        check(tick < 400, "coach timeout at step " + step);
        if (tick < next) return false;
        if (step == 0) {
            boolean ftb = Files.readString(Path.of("scenario.txt")).strip().equals("coachftb");
            check(ModList.get().isLoaded("ftbquests") == ftb, "correct optional dependency set");
            player.getInventory().setItem(0, ftb ? new ItemStack(Items.COBBLESTONE, 2) : new ItemStack(Items.OAK_PLANKS, 3));
            if (ftb) {
                startTeam(player);
                CoachGrowth.before(player, team);
            } else CoachGrowth.absent(player);
            freshChat();
        } else if (team == null) {
            return vanilla(player, tick);
        } else {
            return quests(player, tick);
        }
        step++;
        next = tick + 8;
        return false;
    }

    private boolean vanilla(ServerPlayer player, int tick) throws Exception {
        String kit = "ourscraft:kit/crafting_table";
        var bag = player.getInventory();
        if (sheet != null && !sheet.isDone()) return false;
        if (sheet != null) sheet.join();
        int delay = 8;
        switch (step) {
            case 1 -> {
                check(completed(player, "adventure/trade") && !completed(player, "story/root"),
                        "actual prior trade, no table yet");
                check(execute(player, "ourscraft coach") == 3, "starter and both visible trade follow-ups");
            }
            case 2 -> {
                if (suggestion(LINK + kit).isEmpty()
                        || suggestion(LINK + "minecraft:adventure/summon_iron_golem").isEmpty()
                        || suggestion(LINK + "minecraft:adventure/trade_at_world_height").isEmpty()) return false;
                check(heard("没装 FTB 任务书") && heard("随身备料：工作台") && heard("还缺 1 个"),
                        "3 planks, starter gap and visible advancement links");
                check(execute(player, suggestion(LINK + kit)) == 1, "open starter card");
            }
            case 3 -> {
                if (!heard("主背包里有 3 个符合配方，这次需要 4 个")) return false;
                check(heard("minecraft:crafting_table") && heard("2×2") && bag.countItem(Items.OAK_PLANKS) == 3
                        && bag.countItem(Items.CRAFTING_TABLE) == 0, "actual recipe, no crafting by coach");
                delay = 14; // Let the 3/4 tip render before changing the bag.
            }
            case 4 -> {
                photo("coach-vanilla");
                delay = 24;
            }
            case 5 -> {
                var layout = suggestion(LINK + "recipe " + kit);
                check(!layout.isEmpty() && execute(player, layout) == 1, "view starter recipe directly from coach");
                delay = 15;
            }
            case 6 -> {
                if (!heard("本服配方样例")) return false;
                check(bag.countItem(Items.OAK_PLANKS) == 3 && bag.countItem(Items.CRAFTING_TABLE) == 0,
                        "diagram did not use the three planks");
                sheet = inspectSheet("diagram", "coach-layout");
                delay = 22;
            }
            case 7 -> {
                sheet = inspectSheet("diagram", null);
            }
            case 8 -> {
                bag.getItem(0).grow(1);
                player.containerMenu.broadcastChanges();
                check(execute(player, "ourscraft coach") == 3, "ready starter keeps both trade routes");
            }
            case 9 -> {
                if (!heard("背包里的材料够了")) return false;
                check(execute(player, suggestion(LINK + kit)) == 1, "recheck ready starter");
            }
            case 10 -> {
                if (!heard("主背包里有 4 个符合配方，这次需要 4 个")) return false;
                var menu = player.inventoryMenu;
                var grid = menu.getCraftSlots();
                check(menu == player.containerMenu && grid.isEmpty() && bag.countItem(Items.OAK_PLANKS) == 4
                        && bag.countItem(Items.CRAFTING_TABLE) == 0, "coach has not touched the grid or bag");
                // QA player follows the tip with the real 2×2 menu, rather than injecting a finished table.
                for (int i = 0; i < 4; i++) grid.setItem(i, bag.removeItem(0, 1));
                int output = menu.getResultSlotIndex();
                check(menu.getSlot(output).getItem().is(Items.CRAFTING_TABLE), "native grid yields the suggested item");
                menu.clicked(output, 0, ClickType.QUICK_MOVE, player);
                menu.broadcastChanges();
                check(grid.isEmpty() && bag.countItem(Items.CRAFTING_TABLE) == 1 && bag.countItem(Items.OAK_PLANKS) == 0,
                        "one real table from four planks");
            }
            case 11 -> {
                if (!completed(player, "story/root")) return false;
                check(attempt(player, "coach " + kit) == 0, "finished starter link rejected");
                check(execute(player, suggestion(LINK + "recipe " + kit)) == 0, "finished starter recipe link rejected");
                var table = bag.removeItem(bag.findSlotMatchingItem(new ItemStack(Items.CRAFTING_TABLE)), 1);
                bag.setItem(0, new ItemStack(Items.OAK_PLANKS, 4));
                check(!table.isEmpty() && attempt(player, "coach " + kit) == 0, "no repeat after putting table away");
                check(bag.add(table), "restore table");
                player.containerMenu.broadcastChanges();
                check(execute(player, "ourscraft coach") == 3, "story and two trade advancements");
            }
            case 12 -> {
                var move = suggestion(LINK + "minecraft:story/mine_stone");
                if (move.isEmpty()) return false;
                check(execute(player, move) == 1, "open live advancement");
            }
            case 13 -> {
                if (!heard("进度页的上一步已完成")) return false;
                check(heard("原版建议") && !heard("当前队伍可开始"), "sources kept distinct");
                log("coach: trade follow-ups + 3/4, native diagram, 4/4 planks, table craft, stale links, story/mine_stone");
                return true;
            }
            default -> throw new AssertionError("invalid vanilla step");
        }
        step++;
        next = tick + delay;
        return false;
    }

    private static boolean completed(ServerPlayer player, String path) {
        var entry = player.serverLevel().getServer().getAdvancements().get(
                net.minecraft.resources.ResourceLocation.withDefaultNamespace(path));
        return entry != null && player.getAdvancements().getOrStartProgress(entry).isDone();
    }

    private boolean quests(ServerPlayer player, int tick) throws Exception {
        int delay = 8;
        check(!heard("SECRET_") && !heard("钻石") && !heard("0/19"), "no hidden or out-of-order goals");
        switch (step) {
            case 1 -> check(execute(player, "ourscraft coach") == 3, "three FTB routes");
            case 2 -> {
                if (!heard("挑个摆摊位置")) return false;
                check(heard("收集四块圆石") && heard("队伍进度 1/4") && heard("列张采买清单")
                        && !heard("规划门前小路") && !heard("给小店起名"), "actual team, locked step and limit");
                check(execute(player, suggestion(LINK + ACTIVE)) == 1, "open team route");
            }
            case 3 -> {
                if (!heard("主背包匹配 2 个，还缺 1 个") || suggestion(LINK + "book " + ACTIVE).isEmpty()) return false;
                check(progress() == 1 && player.getInventory().countItem(Items.COBBLESTONE) == 2
                        && !heard("规划门前小路"), "capture the unsubmitted, still-locked state");
                delay = 14;
            }
            case 4 -> {
                photo("coach-gap");
                delay = 24; // Keep the rejection checks out of the coach illustration.
            }
            case 5 -> {
                check(attempt(player, "coach " + FOLLOW) == 0, "locked detail rejected");
                check(attempt(player, "coach book ftbquests:ca31") == 0, "invisible book page rejected");
                check(attempt(player, "coach ftbquests:cb11") == 0, "hidden chapter rejected");
                command(player, "coach ftbquests:ca41");
            }
            case 6 -> {
                if (!heard("由你在任务书里勾选")) return false;
                check(heard("主背包匹配 2 个，还缺 1 个") && !heard("规划门前小路"), "material and unlock gates differ");
                check(progress() == 1 && player.getInventory().countItem(Items.COBBLESTONE) == 2, "no submission");
                seed(4); // Test setup only. The production command cannot advance or claim a quest.
            }
            case 7 -> {
                check(attempt(player, "coach " + ACTIVE) == 0, "completed quest no longer suggested");
                check(attempt(player, "coach book " + ACTIVE) == 0, "stale book click rejected");
                command(player, "coach " + FOLLOW);
            }
            case 8 -> {
                String open = suggestion(LINK + "book " + FOLLOW);
                if (open.isEmpty()) return false;
                check(heard("规划门前小路") && heard("已完成的可见前置：收集四块圆石"), "dependency rechecked");
                check(execute(player, open) == 1, "open native FTB page");
            }
            case 9 -> {
                if (screenError != null) throw new AssertionError("checking native quest screen", screenError);
                if (viewed == 0) {
                    Minecraft.getInstance().execute(() -> checkBook(tick));
                    next = tick + 3;
                    return false;
                }
                check(viewed == 0xCA21L && progress() == 4, "right FTB page, progress preserved");
                delay = 24;
            }
            case 10 -> {
                var mc = Minecraft.getInstance();
                mc.execute(() -> {
                    if (mc.screen == bookScreen) mc.setScreen(null);
                });
            }
            case 11 -> {
                CoachGrowth.unlocked(player, team);
                check(execute(player, "ourscraft coach ftbquests:5cf320e9c4c1b1e1") == 1, "open any-log route");
            }
            case 12 -> {
                if (!heard("任意原木")) return false;
                CoachGrowth.birch(player, team);
            }
            case 13 -> {
                CoachGrowth.finished(player, team);
                log("coachftb: current team 1/4, inventory gap 1, hidden/locked filtered, refreshed and opened CA21");
                log("coachftb: team index beyond three cards, one_completed, birch via Filter System, workbench unlocked");
                return true;
            }
            default -> throw new AssertionError("invalid FTB step");
        }
        step++;
        next = tick + delay;
        return false;
    }

    static CompletableFuture<Void> inspectSheet(String kind, String capture) {
        var mc = Minecraft.getInstance();
        return mc.submit(() -> {
            var screen = mc.screen;
            check(screen != null && screen.getClass().getSimpleName().equals("PantryScreen")
                    && screen.getTitle().getString().equals(PantryView.text(kind).getString()), "native " + kind);
            if (capture == null) screen.onClose();
            else photo(capture);
        });
    }

    static int execute(ServerPlayer player, String line) throws Exception {
        var source = player.createCommandSourceStack();
        return source.getServer().getCommands().getDispatcher().execute(line, source);
    }

    void startTeam(ServerPlayer player) throws Exception {
        var file = Class.forName(FT + "quest.ServerQuestFile").getField("INSTANCE").get(null);
        team = ((Optional<?>) file.getClass().getMethod("getTeamData", Player.class).invoke(file, player)).orElseThrow();
        target = file.getClass().getMethod("getTask", long.class).invoke(file, 0xCA12L);
        check(target != null, "real fixture task loaded");
        seed(1);
    }

    void seed(long count) throws Exception {
        team.getClass().getMethod("setProgress", Class.forName(FT + "quest.task.Task"), long.class)
                .invoke(team, target, count);
    }

    long progress() throws Exception {
        return (long) team.getClass().getMethod("getProgress", long.class).invoke(team, 0xCA12L);
    }

    static Long viewedQuest(Screen current) throws ReflectiveOperationException {
        var wrapper = Class.forName("dev.ftb.mods.ftblibrary.ui.ScreenWrapper");
        if (!wrapper.isInstance(current)) return null;
        Object gui = wrapper.getMethod("getGui").invoke(current);
        var screen = Class.forName(FT + "client.gui.quests.QuestScreen");
        if (!screen.isInstance(gui)) return null;
        Object quest = screen.getMethod("getViewedQuest").invoke(gui);
        return quest == null ? null : (Long) quest.getClass().getMethod("getId").invoke(quest);
    }

    private void checkBook(int tick) {
        try {
            var mc = Minecraft.getInstance();
            Long id = viewedQuest(mc.screen);
            if (id == null) return;
            if (id != 0xCA21L) {
                viewed = id; // Preserve the wrong-page failure, without photographing it.
                return;
            }
            if (mc.screen != bookScreen) {
                bookScreen = mc.screen;
                bookReadyAt = tick + 14;
                return;
            }
            if (tick < bookReadyAt || viewed != 0) return;
            photo("coach-book");
            viewed = id;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            screenError = failure;
        }
    }
}
