package ourscraft.trial;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import static ourscraft.trial.StarAltarQaMaterials.call;
import static ourscraft.trial.StarAltarQaMaterials.item;
import static ourscraft.trial.Trial.check;
import static ourscraft.trial.Trial.log;

/** The sole fixture boundary for team progress. Never submits a task or claims a reward. */
final class StarGraduateFtb {
    static final String STAR = "05850541675B2493", AUTO = "5436157FDFC9633E";
    private static final String TASK = "0226FAD5260F37E1", AUTO_TASK = "0A47948D921AFC10";
    private static final Set<String> DIRECT = Set.of("70CCE558E03227AB", "1CE7B24E7E62C25B",
            "6CAD67D21E1EA861", "17542D7633FBF098", "217DF3B66A07A8DE", "39B4F361EF611927",
            "36DF0D83EBC2B6A9", "2188C52C1F384DE4", "4E82E843737045D9", "0C7D96DB3573EF9C",
            "54B1A876E9F6707A", "23AE395433AED3C0", "62DDE5B1287BEB36");
    private static final String QUEST = "dev.ftb.mods.ftbquests.quest.";
    private static final String TEAMS = "dev.ftb.mods.ftbteams.api.";
    private final Class<?> quest = Class.forName(QUEST + "Quest");
    private final Class<?> object = Class.forName(QUEST + "QuestObject");
    private final Class<?> data = Class.forName(QUEST + "TeamData");
    private final Class<?> reward = Class.forName(QUEST + "reward.Reward");
    private final Method test = Class.forName(QUEST + "task.ItemTask").getMethod("test", ItemStack.class);
    private final Method progress = data.getMethod("getProgress", long.class);
    private final Method complete = data.getMethod("isCompleted", object);
    private final Object team, target, automatic, starTask, autoTask;
    private final ServerPlayer player;
    private final Item star;
    private final UUID owner;
    private final List<Object> rewards = new ArrayList<>();
    private final LinkedHashMap<String, Object> parents = new LinkedHashMap<>();
    private boolean preset, produced;
    private int lastEmptyTick = -1;
    final UUID teamId;

    StarGraduateFtb(ServerPlayer p) throws Exception {
        check("local-qa".equals(System.getProperty("ourscraft.fixture"))
                && java.util.Set.of("starsgraduate", "shoreatm").contains(Files.readString(Path.of("scenario.txt")).strip())
                && !p.serverLevel().getServer().isPublished()
                && p.serverLevel().getServer().getPlayerCount() == 1, "requires private starsgraduate fixture");
        player = p;
        owner = p.getUUID();
        var file = Class.forName(QUEST + "ServerQuestFile").getField("INSTANCE").get(null);
        var api = Class.forName(TEAMS + "FTBTeamsAPI").getMethod("api").invoke(null);
        var manager = Class.forName(TEAMS + "FTBTeamsAPI$API").getMethod("getManager").invoke(api);
        var party = ((Optional<?>) Class.forName(TEAMS + "TeamManager").getMethod("getTeamForPlayerID", UUID.class)
                .invoke(manager, owner)).orElseThrow();
        teamId = (UUID) Class.forName(TEAMS + "Team").getMethod("getTeamId").invoke(party);
        team = file.getClass().getMethod("getNullableTeamData", UUID.class).invoke(file, teamId);
        check(team != null && !(boolean) call(team, "isLocked") && !(boolean) call(file, "isDisableGui"),
                "missing or locked team / disabled FTB book");
        var lookup = file.getClass().getMethod("getQuest", long.class);
        target = lookup.invoke(file, key(STAR));
        automatic = lookup.invoke(file, key(AUTO));
        check(target != null && automatic != null, "missing original ATM star quests");
        starTask = task(target, TASK);
        autoTask = task(automatic, AUTO_TASK);
        star = ((ItemStack) call(starTask, "getItemStack")).getItem();
        var submit = (List<?>) call(file, "getSubmitTasks");
        var facade = Class.forName("aztech.modern_industrialization.compat.ftbquests.FTBQuestsFacade")
                .getField("INSTANCE").get(null).getClass().getName();
        log("starsgraduate MI bridge=" + facade + " submit=" + submit.contains(starTask) + "/" + submit.contains(autoTask));
        check(facade.endsWith(".FTBQuestsFacadeImpl") && submit.contains(starTask) && submit.contains(autoTask),
                "expected native MI → FTB item reporting in the full pack");

        // Validate the complete live edge set and every object BEFORE the first write.
        try (var dependencies = (Stream<?>) call(target, "streamDependencies")) {
            for (var parent : dependencies.toList()) {
                var name = id(parent);
                check(quest.isInstance(parent) && lookup.invoke(file, key(name)) == parent
                        && parents.put(name, parent) == null, "not a unique live prerequisite: " + name);
            }
        }
        log("starsgraduate FTB original=" + STAR + " task=" + TASK + " direct=" + parents.keySet());
        check(parents.keySet().equals(DIRECT), "ATM direct prerequisites changed; nothing preset");
        for (var parent : parents.values()) {
            check(!completed(parent), "not a fresh team: already completed " + id(parent));
            rewards.addAll((Collection<?>) call(parent, "getRewards"));
        }
        rewards.addAll((Collection<?>) call(target, "getRewards"));
        rewards.addAll((Collection<?>) call(automatic, "getRewards"));
        sample("fresh-before-recipe-query", 0, false);
    }

    void prepare(ItemStack recipeResult) throws ReflectiveOperationException {
        check(!preset && recipeResult.getItem() == star && matches(recipeResult),
                "FTB tasks do not match the actual MI result");
        sample("recipe-query-and-test", 0, false);
        var date = new Date();
        var start = data.getMethod("setStarted", long.class, Date.class);
        var finish = data.getMethod("setCompleted", long.class, Date.class);
        for (var e : parents.entrySet()) {
            long parent = key(e.getKey());
            boolean started = (boolean) data.getMethod("isStarted", object).invoke(team, e.getValue());
            if (!started) check((boolean) start.invoke(team, parent, date), "FTB start " + e.getKey());
            check((boolean) finish.invoke(team, parent, date) && completed(e.getValue()), "FTB preset " + e.getKey());
            log("starsgraduate FTB PRESET prerequisite=" + e.getKey() + " alreadyStarted=" + started + " completed=true");
        }
        preset = true;
        sample("preset", 0, false);
    }

    private static long key(String id) { return Long.parseUnsignedLong(id, 16); }
    private static String id(Object row) throws ReflectiveOperationException {
        return "%016X".formatted((long) call(row, "getId"));
    }

    private Object task(Object row, String expected) throws ReflectiveOperationException {
        var tasks = (Collection<?>) call(row, "getTasks");
        check(tasks.size() == 1, "FTB " + id(row) + " task count " + tasks.size());
        var task = tasks.iterator().next();
        check(id(task).equals(expected) && test.getDeclaringClass().isInstance(task)
                && item((ItemStack) call(task, "getItemStack")).equals(StarAltarQaMaterials.STAR)
                && !(boolean) call(task, "consumesResources") && (long) call(task, "getMaxProgress") == 1,
                "expected one non-consuming ATM star task: " + id(task));
        return task;
    }

    private boolean completed(Object row) throws ReflectiveOperationException {
        return (boolean) complete.invoke(team, row);
    }

    private boolean matches(ItemStack stack) throws ReflectiveOperationException {
        if (stack.isEmpty()) return false;
        boolean main = (boolean) test.invoke(starTask, stack);
        boolean auto = (boolean) test.invoke(autoTask, stack);
        check(main == auto && main == (stack.getItem() == star), "FTB matcher " + item(stack) + " main=" + main + " auto=" + auto);
        return main;
    }

    void fixture(String phase, List<ItemStack> stacks) throws ReflectiveOperationException {
        log("starsgraduate FIXTURE " + phase + " " + stacks.stream().map(s -> s.getCount() + "x" + item(s)).toList());
        for (var stack : stacks) check(!matches(stack), "star or matching substitute in " + phase + ": " + item(stack));
        sample(phase, 0, false);
    }

    private int matchingItems() throws ReflectiveOperationException {
        int count = 0;
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            var stack = inventory.getItem(i);
            if (matches(stack)) count += stack.getCount();
        }
        check(!matches(player.containerMenu.getCarried()), "star on cursor");
        for (int i = 0; i < 5; i++) check(!matches(player.inventoryMenu.getSlot(i).getItem()), "star in crafting slot " + i);
        return count;
    }

    /** Sample every server tick and inside same-tick fixture operations. Only the hatch authorizes the 0 → 1 edge. */
    boolean sample(String phase, int hatch, boolean pickedUp) throws ReflectiveOperationException {
        int tick = player.serverLevel().getServer().getTickCount();
        int inventory = matchingItems();
        int crafted = player.getStats().getValue(Stats.ITEM_CRAFTED, star);
        long amount = (long) progress.invoke(team, key(TASK));
        long autoAmount = (long) progress.invoke(team, key(AUTO_TASK));
        boolean edge = !produced && hatch == 1;
        int expected = produced || edge ? 1 : 0;
        boolean consistent = inventory == (pickedUp ? 1 : 0) && hatch + inventory == expected
                && (!pickedUp || produced) && (!edge || lastEmptyTick == tick - 1)
                && crafted == expected && amount == expected && autoAmount == expected
                && completed(starTask) == (expected == 1) && completed(target) == (expected == 1)
                && !completed(autoTask) && !completed(automatic);
        if (phase != null || edge || !consistent) {
            String label = edge ? "native-output" : phase == null ? "unexpected-change" : phase;
            log("starsgraduate FLOW " + label + " tick=" + tick + " lastEmpty=" + lastEmptyTick
                    + " hatch=" + hatch + " inventoryMatches=" + inventory + " ITEM_CRAFTED=" + crafted
                    + " tasks=" + amount + "/" + autoAmount + " taskDone=" + completed(starTask) + "/" + completed(autoTask));
            audit(label, amount, autoAmount);
        }
        check(consistent, "MI output / FTB / player custody mismatch at tick " + tick);
        produced |= edge;
        if (!produced) lastEmptyTick = tick;
        return edge;
    }

    private void audit(String phase, long amount, long autoAmount) throws ReflectiveOperationException {
        var deps = data.getMethod("areDependenciesComplete", quest);
        boolean ready = (boolean) deps.invoke(team, target);
        boolean canStart = (boolean) data.getMethod("canStartTasks", quest).invoke(team, target);
        boolean autoCanStart = (boolean) data.getMethod("canStartTasks", quest).invoke(team, automatic);
        boolean searchable = (boolean) quest.getMethod("isSearchable", data).invoke(target, team);
        boolean chapter = (boolean) object.getMethod("isVisible", data).invoke(call(target, "getChapter"), team);
        boolean done = completed(target);
        boolean autoReady = (boolean) deps.invoke(team, automatic);
        boolean autoDone = completed(automatic);
        var claimed = new ArrayList<String>();
        var isClaimed = data.getMethod("isRewardClaimed", UUID.class, reward);
        for (var r : rewards) if ((boolean) isClaimed.invoke(team, owner, r)) claimed.add(id(r));
        log("starsgraduate FTB " + phase + " id=" + STAR + " deps=" + ready + " canStart=" + canStart
                + " searchable=" + searchable + " chapter=" + chapter + " completed=" + done
                + " task=" + TASK + ":" + amount + " automationDeps=" + autoReady + " automationCanStart=" + autoCanStart
                + " automationDone=" + autoDone
                + " task=" + AUTO_TASK + ":" + autoAmount
                + " rewardsChecked=" + rewards.size() + " claimed=" + claimed);
        check(ready == preset && (!preset || canStart && searchable && chapter), "FTB visibility " + phase);
        check(!autoReady && autoCanStart && !autoDone, "expected flexible, locked automation branch " + phase);
        check(claimed.isEmpty(), "unexpected FTB reward claim " + phase);
    }
}
