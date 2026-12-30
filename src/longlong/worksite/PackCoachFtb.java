package longlong.worksite;

import java.lang.ref.WeakReference;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;
import static longlong.worksite.PackCoach.Route;
import static longlong.worksite.PackCoach.label;
import static longlong.worksite.WorkshopCommands.message;

/** Public FTB Quests 2101.1.9 / Teams 2101.1.2 methods. No optional classes in our linkage signatures. */
final class PackCoachFtb {
    private static final String FTB = "dev.ftb.mods.ftbquests.";
    private static final String QUEST = FTB + "quest.";
    private static final String TEAMS = "dev.ftb.mods.ftbteams.api.";
    private static final String FILTER = "dev.ftb.mods.ftbfiltersystem.";
    // FTB parses hex with Long.parseLong, and BaseQuestFile.getBase rejects non-positive IDs.
    private static final Pattern QUEST_ID = Pattern.compile("[0-7][0-9A-F]{15}");
    private static final HexFormat HEX = HexFormat.of().withUpperCase();
    private static final int PAGE_SIZE = 12;
    private static final String LOG_TAG = "#minecraft:logs";

    private final Object file;
    private final Object team;
    private final List<ItemStack> bag;
    private final String language;
    private final HolderLookup.Provider registries;
    private final Class<?> quest = type(QUEST + "Quest");
    private final Class<?> object = type(QUEST + "QuestObject");
    private final Class<?> data = type(QUEST + "TeamData");
    private final Class<?> task = type(QUEST + "task.Task");
    private final Class<?> itemTask = type(QUEST + "task.ItemTask");
    private final Class<?> checkmark = type(QUEST + "task.CheckmarkTask");
    private final Method test = itemTask.getMethod("test", ItemStack.class);
    private final Method progress = data.getMethod("getProgress", task);
    private final Method completed = data.getMethod("isCompleted", object);
    private final Method started = data.getMethod("isStarted", object);
    private final Method canStart = data.getMethod("canStartTasks", quest);
    private final Method depsMet = data.getMethod("areDependenciesComplete", quest);
    private final Method searchable = quest.getMethod("isSearchable", data);
    private final Method tasks = quest.getMethod("getTasksAsList");
    private final Method chapterOf = quest.getMethod("getChapter");
    private final Method visible = object.getMethod("isVisible", data);
    private final Method id = object.getMethod("getId");
    private final Method lookup = type(QUEST + "BaseQuestFile").getMethod("getBase", long.class);
    private final Method dependencies = quest.getMethod("streamDependencies");
    private final Class<?> key = type(QUEST + "translation.TranslationKey");
    private final Method translated = type(QUEST + "translation.TranslationManager").getMethod("getStringTranslation",
            type(QUEST + "QuestObjectBase"), String.class, key);
    private final Method parse = type(FTB + "util.TextUtils").getMethod("parseRawText", String.class, HolderLookup.Provider.class);
    private final PackCoachRules.Branches<Object> graph = new PackCoachRules.Branches<>(this::parents);
    private final Map<Object, Boolean> chapters = new IdentityHashMap<>();

    PackCoachFtb(Object file, Object team, List<ItemStack> bag, String language,
                 HolderLookup.Provider registries) throws ReflectiveOperationException {
        this.file = file;
        this.team = team;
        this.bag = bag;
        this.language = language;
        this.registries = registries;
    }

    static boolean supported() throws ReflectiveOperationException {
        return version("ftbquests", "2101.1.9") && version("ftbteams", "2101.1.2");
    }

    private static boolean version(String mod, String expected) throws ReflectiveOperationException {
        var container = ModList.get().getModContainerById(mod);
        return container.isPresent() && expected.equals(String.valueOf(
                IModInfo.class.getMethod("getVersion").invoke(container.get().getModInfo())));
    }

    static List<Route> read(ServerPlayer player) throws ReflectiveOperationException {
        return current(player).routes();
    }

    static PackCoachFtb current(ServerPlayer player) throws ReflectiveOperationException {
        var server = player.serverLevel().getServer();
        if (!server.isSameThread() || server.getPlayerList().getPlayer(player.getUUID()) != player)
            throw new IllegalStateException("not the current server player");
        Object api = type(FTB + "api.FTBQuestsAPI").getMethod("api").invoke(null);
        Object file = type(FTB + "api.FTBQuestsAPI$API").getMethod("getQuestFile", boolean.class).invoke(api, false);
        if (file == null || type(QUEST + "ServerQuestFile").getField("server").get(file) != server
                || !(boolean) read(file, "isServerSide")) throw new IllegalStateException("quest file not ready");
        // BaseQuestFile.getTeamData(Player) can create a record. Resolve the real party first, then only look it up.
        Object teams = type(TEAMS + "FTBTeamsAPI").getMethod("api").invoke(null);
        Class<?> teamsApi = type(TEAMS + "FTBTeamsAPI$API");
        if (!(boolean) teamsApi.getMethod("isManagerLoaded").invoke(teams)) throw new IllegalStateException("no team manager");
        Object manager = teamsApi.getMethod("getManager").invoke(teams);
        Class<?> managerType = type(TEAMS + "TeamManager");
        if (managerType.getMethod("getServer").invoke(manager) != server) throw new IllegalStateException("wrong server");
        Object party = ((Optional<?>) managerType.getMethod("getTeamForPlayerID", UUID.class)
                .invoke(manager, player.getUUID())).orElseThrow();
        Class<?> partyType = type(TEAMS + "Team");
        if (!(boolean) partyType.getMethod("isValid").invoke(party)) throw new IllegalStateException("invalid team");
        var partyId = (UUID) partyType.getMethod("getTeamId").invoke(party);
        Object team = file.getClass().getMethod("getNullableTeamData", UUID.class).invoke(file, partyId);
        if (team == null || read(team, "getFile") != file || !partyId.equals(read(team, "getTeamId"))
                || !(boolean) file.getClass().getMethod("isPlayerOnTeam", Player.class, type(QUEST + "TeamData"))
                .invoke(file, player, team)) throw new IllegalStateException("no current team progress");
        return new PackCoachFtb(file, team, player.getInventory().items,
                player.clientInformation().language(), server.registryAccess());
    }

    private boolean locked() throws ReflectiveOperationException {
        return (boolean) read(file, "isDisableGui") || (boolean) read(team, "isLocked");
    }

    private boolean eligible(Object chapter, Object q) throws ReflectiveOperationException {
        // FTB applies one_completed, minimum counts and exclusions. Flexible progress alone is not an unlock.
        return graph.verified(q) && (boolean) depsMet.invoke(team, q)
                && (boolean) searchable.invoke(q, team) && (boolean) canStart.invoke(team, q)
                && visibleChapter(chapter) && chapterOf.invoke(q) == chapter;
    }

    GrowthQuests.Snapshot snapshot(Set<String> wanted) throws ReflectiveOperationException {
        if (locked()) return new GrowthQuests.Snapshot("unavailable", Map.of(), null);
        var entries = new HashMap<String, GrowthQuests.Entry>();
        var all = (List<?>) read(file, "getAllChapters");
        for (String key : wanted) {
            if (!QUEST_ID.matcher(key).matches()) continue;
            Object q = lookup.invoke(file, Long.parseLong(key, 16));
            if (!quest.isInstance(q)) continue;
            Object chapter = chapterOf.invoke(q);
            if (!all.contains(chapter) || !((List<?>) read(chapter, "getQuests")).contains(q)
                    || !eligible(chapter, q)) continue;
            boolean done = (boolean) completed.invoke(team, q);
            // A finished multi-step quest has no single item or progress counter.
            if (done && ((List<?>) tasks.invoke(q)).size() != 1) {
                entries.put(key, new GrowthQuests.Entry(key, "", "done", -1, -1));
                continue;
            }
            Objective goal = objective(q, done);
            if (goal != null) entries.put(key, entry(key, q, done, goal));
        }
        return new GrowthQuests.Snapshot("ready", Map.copyOf(entries), (UUID) read(team, "getTeamId"));
    }

    private GrowthQuests.Entry entry(String key, Object q, boolean done, Objective goal)
            throws ReflectiveOperationException {
        String item = goal.candidate();
        if (!item.isEmpty() && !goal.logs() && !plain(goal.step(), goal.stack())) item = "";
        String status = done ? "done" : (boolean) started.invoke(team, q) ? "started" : "ready";
        return new GrowthQuests.Entry(key, item, status,
                goal.hide() ? -1 : goal.current(), goal.hide() ? -1 : goal.total());
    }

    GrowthQuests.Page browse(String query, int page) throws ReflectiveOperationException {
        if (locked()) return new GrowthQuests.Page("unavailable", page, false, List.of());
        String term = query.strip().toLowerCase(Locale.ROOT);
        long skip = (page - 1L) * PAGE_SIZE;
        var entries = new ArrayList<GrowthQuests.Choice>(PAGE_SIZE);
        // Use one live graph for this call, in book order. Stop at the next real match, not the next raw quest.
        for (Object chapter : (List<?>) read(file, "getAllChapters")) {
            String section;
            List<?> quests;
            try {
                if (!visibleChapter(chapter)) continue;
                section = title(chapter).getString(96);
                quests = (List<?>) read(chapter, "getQuests");
            } catch (InvocationTargetException | RuntimeException | LinkageError failure) {
                Checkup.propagate(failure);
                continue; // A broken chapter cannot authorize its quests or hide other chapters.
            }
            boolean wholeChapter = term.isEmpty() || section.toLowerCase(Locale.ROOT).contains(term);
            for (Object q : quests) {
                try {
                    if ((boolean) completed.invoke(team, q) || !eligible(chapter, q)) continue;
                    Objective goal = objective(q, false);
                    if (goal == null) continue;
                    String key = HEX.toHexDigits((long) id.invoke(q));
                    String name = title(q).getString(96);
                    boolean byItem = !wholeChapter && !key.toLowerCase(Locale.ROOT).contains(term)
                            && !name.toLowerCase(Locale.ROOT).contains(term);
                    // Avoid serializing unrelated items. Only the validated item ID can produce a match.
                    if (byItem && !goal.candidate().contains(term)) continue;
                    var row = entry(key, q, false, goal);
                    if (byItem && row.item().isEmpty()) continue;
                    if (skip > 0) {
                        skip--;
                        continue;
                    }
                    if (entries.size() == PAGE_SIZE)
                        return new GrowthQuests.Page("ready", page, true, List.copyOf(entries));
                    entries.add(new GrowthQuests.Choice(key, section, name, row.item(), row.status(),
                            row.current(), row.total()));
                } catch (InvocationTargetException | RuntimeException | LinkageError failure) {
                    Checkup.propagate(failure); // Isolate an unreadable objective or title from its siblings.
                }
            }
        }
        return new GrowthQuests.Page("ready", page, false, List.copyOf(entries));
    }

    List<Route> routes() throws ReflectiveOperationException {
        if (locked()) return List.of();
        var underway = new ArrayList<Route>();
        var fresh = new ArrayList<Route>();
        for (Object chapter : (List<?>) read(file, "getAllChapters")) {
            if ((boolean) read(chapter, "isAlwaysInvisible")) continue;
            for (Object q : (List<?>) read(chapter, "getQuests")) {
                if ((boolean) completed.invoke(team, q)) continue;
                var bucket = (boolean) started.invoke(team, q) ? underway : fresh;
                if (bucket.size() == PackCoach.LIMIT) continue;
                if (!eligible(chapter, q)) continue;
                Route route = route(chapter, q);
                if (route != null) bucket.add(route);
                if (underway.size() == PackCoach.LIMIT) return underway;
            }
        }
        underway.addAll(fresh.subList(0, Math.min(fresh.size(), PackCoach.LIMIT - underway.size())));
        return underway;
    }

    private boolean live(Object entry) throws ReflectiveOperationException {
        return lookup.invoke(file, id.invoke(entry)) == entry;
    }

    // FTB recurses through quests only. A task is a leaf with its own started/completed ID, not its owner's.
    private List<Object> parents(Object node) throws ReflectiveOperationException {
        if (task.isInstance(node)) {
            Object owner = read(node, "getQuest");
            return live(node) && quest.isInstance(owner) && live(owner)
                    && ((List<?>) tasks.invoke(owner)).contains(node) ? List.of() : null;
        }
        if (!quest.isInstance(node) || !live(node)) return null;
        try (var stream = (Stream<?>) dependencies.invoke(node)) {
            return stream.map(Object.class::cast).toList();
        }
    }

    private boolean visibleChapter(Object chapter) throws ReflectiveOperationException {
        Boolean known = chapters.get(chapter);
        if (known != null) return known;
        chapters.put(chapter, false);
        if (!live(chapter) || (boolean) read(chapter, "isAlwaysInvisible")) return false;
        // Chapter.isVisible consults both siblings and links, even for a single requested quest.
        for (Object q : (List<?>) read(chapter, "getQuests")) if (!graph.verified(q)) return false;
        for (Object link : (List<?>) read(chapter, "getQuestLinks")) {
            var target = (Optional<?>) read(link, "getQuest");
            if (target.isEmpty() || !graph.verified(target.get())) return false;
        }
        boolean shown = (boolean) visible.invoke(chapter, team);
        chapters.put(chapter, shown);
        return shown;
    }

    private record Objective(Object step, ItemStack stack, String candidate, long current, long total, boolean hide) {
        boolean logs() { return LOG_TAG.equals(candidate); }
    }

    private Objective objective(Object q, boolean done) throws ReflectiveOperationException {
        // Stop on the first unfinished step. This also avoids reading later targets of sequential quests.
        for (Object step : (List<?>) tasks.invoke(q)) {
            if (!live(step) || read(step, "getQuest") != q) return null;
            if (!done && (boolean) completed.invoke(team, step)) continue;
            long max = (long) read(step, "getMaxProgress");
            long current = (long) progress.invoke(team, step);
            if (max <= 0 || current < 0 || current > max || (!done && current == max)) return null;
            boolean hide = (boolean) read(step, "hideProgressNumbers");
            if (step.getClass() != itemTask)
                return new Objective(step, ItemStack.EMPTY, "", current, max, hide);
            var stack = (ItemStack) read(step, "getItemStack");
            if (stack.isEmpty() || type(FTB + "item.MissingItem").isInstance(stack.getItem())) return null;
            var matching = type(FTB + "integration.item_filtering.ItemMatchingSystem");
            boolean filter = (boolean) matching.getMethod("isItemFilter", ItemStack.class)
                    .invoke(matching.getField("INSTANCE").get(null), stack);
            String item = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            boolean smart = item.equals("ftbfiltersystem:smart_filter");
            // A smart filter without XMod's matcher must never become an ordinary procurement target.
            if (smart != filter || (smart && !logs(step, stack))) return null;
            return new Objective(step, stack, smart ? LOG_TAG : item, current, max, hide);
        }
        return null;
    }

    private boolean logs(Object step, ItemStack stack) throws ReflectiveOperationException {
        if (!version("ftbfiltersystem", "21.1.0") || !version("ftbxmodcompat", "21.1.3")) return false;
        Object api = type(FILTER + "api.FTBFilterSystemAPI").getMethod("api").invoke(null);
        Object parsed;
        try {
            parsed = type(FILTER + "api.FTBFilterSystemAPI$API").getMethod("parseFilter", ItemStack.class)
                    .invoke(api, stack);
        } catch (InvocationTargetException failure) {
            if (type(FILTER + "api.FilterException").isInstance(failure.getCause())) return false;
            throw failure;
        }
        if (!logTag(parsed)) return false;
        // Confirm that the live ItemTask adapter actually accepts a member of this world's tag.
        var members = BuiltInRegistries.ITEM.getTag(ItemTags.LOGS);
        return members.isPresent() && members.get().size() > 0
                && (boolean) test.invoke(step, members.get().get(0).value().getDefaultInstance());
    }

    static boolean logTag(Object parsed) throws ReflectiveOperationException {
        // Filter System 21.1.0 wraps even a single predicate in a root. Compound expressions are not "any log".
        if (parsed == null || parsed.getClass() != type(FILTER + "filter.compound.RootFilter")) return false;
        var children = (List<?>) read(parsed, "getChildren");
        return children.size() == 1 && children.getFirst().getClass() == type(FILTER + "filter.ItemTagFilter")
                && ItemTags.LOGS.equals(read(children.getFirst(), "getTagKey"));
    }

    private Route route(Object chapter, Object q) throws ReflectiveOperationException {
        Objective goal = objective(q, false);
        if (goal == null) return null;
        Object step = goal.step();
        Component status = goal.hide() ? message("coach.pending") : message("coach.progress", goal.current(), goal.total());
        Component next, supply = null;
        long visibleGap = -1;
        PackCoachGap.Target target = null;
        if (step.getClass() == itemTask) {
            var stack = goal.stack();
            boolean consumes = (boolean) read(step, "consumesResources");
            boolean craft = (boolean) read(step, "isOnlyFromCrafting");
            boolean inBook = (boolean) read(step, "isTaskScreenOnly");
            if (craft && (consumes || inBook)) return null;
            String action = craft ? "craft" : consumes ? "consume" : inBook ? "manual" : "hold";
            if (goal.logs() && action.equals("hold")) next = Component.translatable("ourscraft.star.starsftb.hold");
            else next = message("coach." + action, goal.logs() ? Component.translatable("ourscraft.star.starsftb.logs")
                    : label(stack.getHoverName()));
            long count = 0;
            for (var s : bag) {
                if (!s.isEmpty() && (boolean) test.invoke(step, s)) count += s.getCount();
            }
            long gap = PackCoachRules.gap(goal.total(), goal.current(), count, consumes);
            if (craft) supply = message("coach.craft_bag", count);
            else if (goal.hide() || gap < 0) supply = message("coach.match", count);
            else {
                visibleGap = gap;
                supply = gap == 0 ? message("coach.ready", count) : message("coach.material", count, gap);
                if (!goal.logs() && plain(step, stack)) {
                    target = new PackCoachGap.Target((UUID) read(team, "getTeamId"), new WeakReference<>(step),
                            BuiltInRegistries.ITEM.getKey(stack.getItem()), goal.total(), consumes, inBook);
                }
            }
        } else if (step.getClass() == checkmark) {
            next = message("coach.check");
        } else return null;
        var key = ResourceLocation.fromNamespaceAndPath("ftbquests", Long.toHexString((long) id.invoke(q)));
        return new Route(key, message("coach.title", title(chapter), title(q)), next, status,
                prerequisite(q), supply, visibleGap, target);
    }

    private boolean plain(Object step, ItemStack stack) throws ReflectiveOperationException {
        var base = stack.getItem().getDefaultInstance();
        if (!stack.getComponentsPatch().isEmpty() || base.isEmpty() || !base.getComponentsPatch().isEmpty()
                || !ItemStack.isSameItemSameComponents(stack, base) || !(boolean) test.invoke(step, base)) return false;
        // FTB exposes no match-mode getter. Its public serializer writes this key only for component-sensitive tasks.
        var settings = new CompoundTag();
        itemTask.getMethod("writeData", CompoundTag.class, HolderLookup.Provider.class).invoke(step, settings, registries);
        return !settings.contains("match_components");
    }

    private Component prerequisite(Object q) throws ReflectiveOperationException {
        if (!(boolean) read(q, "hasDependencies")) return message("coach.start");
        if (!(boolean) read(q, "shouldHideDependencyLines")) {
            var names = Component.empty();
            int shown = 0;
            for (Object parent : parents(q)) {
                // A completed task neither names nor completes its owning quest.
                if (!quest.isInstance(parent)) continue;
                if ((boolean) completed.invoke(team, parent) && !(boolean) read(parent, "shouldHideDependentLines")
                        && (boolean) searchable.invoke(parent, team) && visibleChapter(read(parent, "getChapter"))
                        && (!(boolean) read(parent, "hideDetailsUntilStartable") || (boolean) canStart.invoke(team, parent))) {
                    if (shown > 0) names.append(" / ");
                    names.append(title(parent));
                    if (++shown == 3) break;
                }
            }
            if (shown > 0) return message("coach.dep", names);
        }
        return message("coach.met");
    }

    private Component title(Object entry) throws ReflectiveOperationException {
        // ServerQuestFile.getLocale() is always en_us. Ask the book for the owner's language first.
        var raw = (Optional<?>) translated.invoke(read(file, "getTranslationManager"), entry, language,
                key.getField("TITLE").get(null));
        if (raw.isPresent() && !raw.get().equals("")) {
            return label((Component) parse.invoke(null, raw.get(), registries));
        }
        return label((Component) read(entry, "getTitle"));
    }

    /** The same one-way open-screen packet as FTB's open_book, after a fresh authorization and visibility check. */
    static void open(ServerPlayer player, ResourceLocation route) throws ReflectiveOperationException {
        long id = Long.parseLong(route.getPath(), 16);
        var packet = type(FTB + "net.OpenQuestBookMessage").getConstructor(long.class).newInstance(id);
        type("dev.architectury.networking.NetworkManager")
                .getMethod("sendToPlayer", ServerPlayer.class, CustomPacketPayload.class)
                .invoke(null, player, packet);
    }

    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, false, PackCoachFtb.class.getClassLoader());
    }

    private static Object read(Object target, String method) throws ReflectiveOperationException {
        return target.getClass().getMethod(method).invoke(target);
    }
}
