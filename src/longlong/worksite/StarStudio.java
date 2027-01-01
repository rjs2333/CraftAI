package longlong.worksite;

import com.dwinovo.numen.adapter.AdapterManager;
import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.script.Modules;
import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.ServerCall;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;

/** Game-native instruments for an open-ended session with the same locally paired companion. */
public final class StarStudio {
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final Set<String> TARGETS = Set.of("visit", "obtain", "hold", "craft", "smelt", "defeat",
            "station", "advancement", "quest", "master");
    private static final Set<String> FREE = Set.of("photo", "dream", "line", "return", "eat", "fish", "boat",
            "sapling", "sleep", "dawn", "sunset", "steel", "materials", "star_forged", "carry_star");
    private StarStudio() {}

    public record Page(@Doc("UTF-8 JSON object") String json) {}
    public record QuestSearch(@Doc("Part of a chapter, title, quest ID or item. Empty lists all available choices.") String query,
                              @Doc("Page number, starting at 1") int page) {}
    public record At(@Doc("X of a loaded station") int x, @Doc("Y") int y, @Doc("Z") int z) {
        BlockPos pos() { return new BlockPos(x, y, z); }
    }
    public record Batch(@Doc("X") int x, @Doc("Y") int y, @Doc("Z") int z,
                        @Doc("Current recipe ID") String recipe) {}
    public record StudioPort(@Doc("Window slot") int index, @Doc("Current item") String item,
                          @Doc("Pieces present") int count, @Doc("Items from your pack accepted here") List<String> accepts) {}
    public record StudioBench(@Doc("Block ID") String block, @Doc("Mod version") String version, @Doc("Menu ID") String menu,
                          @Doc("Has a native cooking counter") boolean counter,
                          @Doc("Live machine slots") List<StudioPort> ports,
                          @Doc("Possible recipes for these items, not proof this machine supports them") List<StudioFormula> recipes,
                          @Doc("Open window's block position as x, y, z; empty without a machine") List<Integer> position,
                          @Doc("Current front of the block, or none") String front,
                          @Doc("Current cook progress in ticks; -1 when unknown") int progress,
                          @Doc("This machine's current cook duration in ticks; -1 when unknown") int duration,
                          @Doc("Remaining fuel ticks, or -1 when unavailable") int burn) {
        static StudioBench empty() {
            return new StudioBench("", "", "", false, List.of(), List.of(), List.of(), "none", -1, -1, -1);
        }
    }
    public record Experiment(@Doc("Live recipe ID to observe") String recipe) {}
    public record StudioFormula(@Doc("Recipe ID") String id, @Doc("Input item") String input,
                          @Doc("Units required") int cost, @Doc("Output item") String output,
                          @Doc("Units made") int quantity, @Doc("Processing ticks") int ticks) {}
    public record StudioReading(@Doc("Station, menu or unavailable") String state, @Doc("Block ID") String block,
                          @Doc("Facing") String front, @Doc("Installed machine version") String version,
                          @Doc("Input item") String input, @Doc("Input count") int units,
                          @Doc("Output item") String output, @Doc("Output count") int made,
                          @Doc("Progress in ticks") int progress, @Doc("Ticks needed") int duration,
                          @Doc("Burn ticks or stored energy") long energy, @Doc("Fuel or infusing material") String supply,
                          @Doc("Applicable live recipes") List<StudioFormula> recipes,
                          @Doc("Native adapter description") String adapter) {}
    private record Pitch(String title, String body, String goal, String target, Integer count) {}
    private record Technique(String name, String description, String content, String method, String module) {}

    @Fn("Read the game's current joint workshop session for this companion.")
    @Example("return workshop.studio.open()")
    public static String open(ServerCall call) {
        var p = DesktopScopeApi.studioOwner(call);
        return p == null ? "" : "OCST1|" + link(p);
    }

    @Fn("Read the current companion's visible shore memories, identity and weather as JSON.")
    @Example("return workshop.studio.scroll()")
    public static String scroll(ServerCall call) {
        var p = DesktopScopeApi.studioOwner(call);
        if (p == null || !StarEvents.local(p)) return "";
        var scene = Shore.read(p, call.her().getUUID());
        return scene == null ? "" : JSON.toJson(scene.posters());
    }

    @Fn("Request a candid photo or offer a portrait. Only the player can accept. JSON: mode, framing, request (stable request id). Repeat with the same inputs to read status.")
    @Example("return workshop.studio.camera([[{\"mode\":\"invite\",\"framing\":\"auto\",\"request\":\"example-1\"}]])")
    public static String camera(ServerCall call, Page request) {
        var p = DesktopScopeApi.studioOwner(call);
        if (p == null || !StarEvents.local(p) || request == null) return "";
        return PhotoSession.request(p, call.her().getUUID(), request.json);
    }

    @Fn("Write your own note on a visible memory. JSON: identity and id from scroll, note (1-400 characters). Replaces your note only. Read scroll again to confirm.")
    @Example("return workshop.studio.inscribe([[{\"identity\":\"from_scroll\",\"id\":\"meet\",\"note\":\"初遇那天。\"}]])")
    public static String inscribe(ServerCall call, Page request) {
        var p = DesktopScopeApi.studioOwner(call);
        if (p == null || !StarEvents.local(p) || request == null) return "";
        return Shore.inscribe(p, call.her().getUUID(), request.json);
    }

    @Fn("Read an editable Pixelbolt project with JSON {identity,id}. To replace art add title, story and a v1 recipe object (palette, symbols, frames with layers). Never changes the event.")
    @Example("return workshop.studio.pixelbolt([[{\"identity\":\"from_scroll\",\"id\":\"meet\"}]])")
    public static String pixelbolt(ServerCall call, Page request) {
        var p = DesktopScopeApi.studioOwner(call);
        if (p == null || !StarEvents.local(p) || request == null) return "";
        return Shore.project(p, call.her().getUUID(), request.json);
    }

    @Fn("Illustrate a visible scroll memory. JSON: identity, id, title, story, rows of palette digits or dots and colors (#RRGGBB).")
    @Example("return workshop.studio.paint([[{\"identity\":\"from_scroll\",\"id\":\"first:emerald\",\"title\":\"芽\",\"story\":\"绿宝石发芽了。\",\"rows\":[\"0.0\",\".0.\"],\"colors\":[\"#55cc88\"]}]])")
    public static String paint(ServerCall call, Page request) {
        var p = DesktopScopeApi.studioOwner(call);
        if (p == null || !StarEvents.local(p) || request == null) return "";
        return Shore.paint(p, call.her().getUUID(), request.json);
    }

    private static String link(ServerPlayer p) {
        return DesktopScopeApi.togetherScope(p.serverLevel().getServer(), p.getUUID());
    }

    @Fn("Read the player's preferred address (callMe, if given), the next act, invitations and team progress. JSON.")
    @Example("return workshop.studio.context()")
    public static String context(ServerCall call) {
        var p = DesktopScopeApi.studioOwner(call);
        if (p == null || !StarEvents.local(p)) return "";
        var b = StarBook.get(p, true);
        if (b == null) return "";
        var data = b.data;
        var facts = new StarProgress(p, data);
        var reply = new LinkedHashMap<String, Object>();
        if (!data.callMe.isEmpty()) reply.put("callMe", data.callMe);
        reply.put("act", StarJournal.nextAct(p, data));
        reply.put("tasks", facts.quests.state());
        reply.put("teamProgress", facts.quests.entries().values());
        var serials = new ArrayList<Map<String, Object>>();
        var writer = call.her().getUUID();
        data.serials.forEach((id, edition) -> {
            if (writer.equals(edition.author())) serials.add(Map.of("name", id.substring(id.lastIndexOf('/') + 1),
                    "title", edition.title(), "revision", edition.revision(), "length", edition.scenes().size(),
                    "open", edition.open()));
        });
        reply.put("series", serials);
        if (facts.fact("altar")) reply.put("altar", facts.altar());
        var active = data.trip;
        if (active != null && StarTrail.current(p, data, active, facts)) {
            var goal = StarTrail.steps(data, active).get(active.step);
            reply.put("continuation", Map.of("title", StarJournal.title(data, active.id).getString(), "goal", goal,
                    "progress", active.count, "paused", active.paused));
        }
        long now = p.level().getGameTime();
        reply.put("options", StarTrail.options(data, facts).stream()
                .filter(c -> data.later.getOrDefault(c.id(), 0L) <= now)
                .map(c -> Map.of("title", StarJournal.title(data, c.id()).getString(),
                        "goal", c.goals().getFirst())).toList());
        if (!data.silent && StarDreams.mayMention(p, data.dream)) {
            var dream = data.dream;
            reply.put("dream", Map.of("topic", dream.idea, "state", dream.state, "step", dream.stage));
        }
        reply.put("firsts", StarJournal.shareable(p, data));
        reply.put("history", StarJournal.previous(p, data));
        return JSON.toJson(reply);
    }

    @Fn("Browse the current team's visible, unlocked FTB quests beyond the selected milestones. JSON: up to 12 entries, more, state. Use an unfinished quest id as the target of a quest goal.")
    @Example("return workshop.studio.quests('', 1)")
    public static String quests(ServerCall call, QuestSearch search) {
        var p = DesktopScopeApi.studioOwner(call);
        if (p == null || !StarEvents.local(p) || search == null || search.query == null) return "";
        return JSON.toJson(GrowthQuests.browse(p, search.query, search.page));
    }

    @Fn("Read each active star altar material list separately, checked against the owner's current pack. JSON: total and missing per ingredient. Item names are examples when alternatives are allowed.")
    @Example("return workshop.studio.materials()")
    public static String materials(ServerCall call) {
        var p = DesktopScopeApi.studioOwner(call);
        if (p == null || !StarLab.enabled(p)) return "";
        return JSON.toJson(StarAltar.inventory(p));
    }

    @Fn("Offer a new act. JSON: title, body, goal, optional target and count. Use dream for a free-form agreement.")
    @Example("return workshop.studio.story([[{\"title\":\"A blue roof\",\"body\":\"Let's choose the site.\",\"goal\":\"dream\"}]])")
    public static String story(ServerCall call, Page request) {
        var p = DesktopScopeApi.studioOwner(call);
        if (p == null || !StarEvents.local(p) || request == null) return "";
        try {
            var src = JSON.fromJson(request.json, Pitch.class);
            if (src == null || !valid(src.title) || !valid(src.body) || !valid(src.goal)) return "missing_text";
            String goal = src.goal;
            String target = target(goal, src.target);
            int count = src.count == null ? 1 : src.count;
            if (!validGoal(goal, target, count)) return "choose_goal";
            var g = new StarDeck.Goal(goal, target, count);
            var b = StarBook.get(p, true);
            if (b == null) return "missing_book";
            var progress = new StarProgress(p, b.data);
            if (goal.equals("quest")) {
                if (!target.matches("[A-F0-9]{16}")) return "quest_id";
                var entry = StarProgress.ATM.contains(target) ? progress.quests.entries().get(target)
                        : GrowthQuests.read(p, Set.of(target)).entries().get(target);
                if (!StarProgress.matches(target, entry)) return "other_route";
                if (entry.status().equals("done")) return "already_done";
            } else if (!progress.supports(g)) return "other_route";
            if (goal.equals("advancement") && StarProgress.done(p, target)) return "already_done";
            var author = call.her().getUUID();
            for (var existing : b.data.drafts.values())
                if (existing.author().equals(author) && existing.title().equals(src.title)
                        && existing.body().equals(src.body) && existing.goal().equals(g)) return "on_page";
            String id = "ink." + UUID.randomUUID();
            b.data.drafts.put(id, new StarBook.Draft(id, src.title, src.body, g, author));
            b.changed();
            return "offered";
        } catch (JsonParseException invalid) { return "check_json"; }
    }

    private static boolean valid(String value) { return value != null && !value.isBlank(); }

    /** Goal receipts always use fully qualified registry keys, even for vanilla content. */
    static String target(String goal, String raw) {
        if (FREE.contains(goal) || raw == null || raw.isBlank()) return "";
        String value = raw.strip();
        if (goal.equals("quest")) return value.toUpperCase(Locale.ROOT);
        var key = net.minecraft.resources.ResourceLocation.tryParse(value);
        return key == null ? value : key.toString();
    }

    static boolean validGoal(String goal, String target, int count) {
        if (count < 1 || !TARGETS.contains(goal) && !FREE.contains(goal) && !goal.equals("machine")) return false;
        if (Set.of("quest", "advancement", "dream", "sleep", "sunset", "dawn", "boat", "materials",
                "carry_star").contains(goal) && count != 1) return false;
        if (goal.equals("quest")) return target.matches("[0-9A-Fa-f]{16}");
        if (FREE.contains(goal) || goal.equals("machine") && target.isEmpty()) return true;
        return !target.isEmpty() && net.minecraft.resources.ResourceLocation.tryParse(target) != null;
    }

    @Fn("Create or revise a playable theme. JSON: name, title, scenes (story fields and optional next, one-based). Use append:true for just the new acts. Optional revision from context protects a newer draft.")
    @Example("return workshop.studio.theme([[{\"name\":\"tide\",\"title\":\"Tide\",\"scenes\":[{\"title\":\"Home\",\"body\":\"Together?\",\"goal\":\"dream\"}]}]])")
    public static String theme(ServerCall call, Page request) {
        var p = DesktopScopeApi.studioOwner(call);
        if (p == null || !StarEvents.local(p) || request == null) return "";
        var b = StarBook.get(p, true);
        return b == null ? "missing_book" : StarSerial.publish(b, call.her().getUUID(), request.json);
    }

    @Fn("Your stable module prefix for this world and companion. Use it before a dot and a name you choose when saving Lua in MineAI.")
    @Example("return workshop.studio.shelf() .. '.kiln'")
    public static String shelf(ServerCall call) {
        var p = DesktopScopeApi.studioOwner(call);
        if (p == null || !StarEvents.local(p)) return "";
        var book = StarBook.get(p, true);
        return book == null ? "" : book.shelf(call.her().getUUID());
    }

    @Fn("Write a Skill in this save. JSON: name, description (short title), content (for the player), optional method (technical notes) and module.")
    @Example("return workshop.studio.skill([[{\"name\":\"meal\",\"description\":\"Dinner\",\"content\":\"Check the smoker.\"}]])")
    public static String skill(ServerCall call, Page request) {
        var p = DesktopScopeApi.studioOwner(call);
        if (p == null || !StarEvents.local(p) || request == null) return "";
        try {
            var src = JSON.fromJson(request.json, Technique.class);
            if (src == null || !valid(src.name) || !src.name.matches("[a-z][a-z0-9_-]{0,39}")
                    || !valid(src.description) || !valid(src.content)) return "check_note";
            var b = StarBook.get(p, true);
            if (b == null) return "missing_book";
            UUID author = call.her().getUUID();
            String module = src.module == null ? "" : src.module.strip();
            if (!module.isEmpty() && Modules.of(author).get(module) == null) return "save_module_first";
            var page = new StarBook.Skill(src.name, src.description, src.content, src.method, module, author, StarBook.day(p));
            boolean updated = b.data.skills.put(author + "/" + src.name, page) != null;
            b.changed();
            return updated ? "updated" : "saved";
        } catch (JsonParseException invalid) { return "check_json"; }
    }

    @Fn("Read your Skill pages and the separate ledger of real batches and rotated repeats. JSON.")
    @Example("return workshop.studio.notes()")
    public static String notes(ServerCall call) {
        var p = DesktopScopeApi.studioOwner(call);
        if (p == null || !StarEvents.local(p)) return "";
        var b = StarBook.get(p, false);
        if (b == null) return "{}";
        var pages = b.data.skills.values().stream().filter(page -> page.author().equals(call.her().getUUID()))
                .map(s -> Map.of("name", s.name(), "description", s.description(), "content", s.content(),
                        "method", s.method(), "module", s.module(), "moduleReady", !s.module().isEmpty()
                                && Modules.of(s.author()).get(s.module()) != null, "day", s.day())).toList();
        var actual = b.data.lessons.values().stream().filter(row -> StarLab.valid(p, row)).map(row ->
                new Observation(row.block(), row.version(), row.recipe(), row.input(), row.output(), row.yield(),
                        row.batches(), row.rotated(), row.actor(), row.day(), row.ticks(), row.front())).toList();
        return JSON.toJson(Map.of("skills", pages, "observed", actual));
    }

    private record Observation(String station, String version, String recipe, String input, String output,
                               int amount, int batches, boolean rotated, String source, long day,
                               int ticks, String firstFacing) {}

    public record GuideTarget(@Doc("Exact output item ID, or empty for the machine itself") String output) {}

    @Fn("Read the aimed block, live recipe candidates and verified batches in this save. Stale IDs require a new trial. JSON.")
    @Example("return workshop.studio.guide('mekanism:enriched_iron')")
    public static String guide(ServerCall call, GuideTarget target) {
        var p = DesktopScopeApi.studioOwner(call);
        if (p == null || target == null || !StarLab.enabled(p)) return "";
        return StarGuide.read(p, call.her(), OrdinaryDeliveryApi.aimed(p), target.output());
    }

    @Fn("Read what the owner is pointing at, and inspect your current real menu and station. JSON.")
    @Example("return workshop.studio.survey()")
    public static String survey(ServerCall call) {
        var p = DesktopScopeApi.studioOwner(call);
        if (p == null || !StarLab.enabled(p)) return "";
        var her = call.her();
        var map = new LinkedHashMap<String, Object>();
        var pos = OrdinaryDeliveryApi.aimed(p);
        if (pos != null) {
            map.put("position", List.of(pos.getX(), pos.getY(), pos.getZ()));
            var station = read(p, her, pos);
            map.put("station", station);
            if (station.block().equals(RunicAltarApi.ALTAR)) map.put("altar", StarAltarMachine.aimed(p));
        }
        var menu = her.containerMenu;
        if (menu != her.inventoryMenu) {
            String type = String.valueOf(BuiltInRegistries.MENU.getKey(menu.getType()));
            map.put("menu", type);
            AdapterManager.registry().machineForMenu(type).ifPresent(spec -> map.put("adapter", spec));
            var slots = new ArrayList<Object>();
            for (var slot : menu.slots) if (StarField.port(slot, her)) {
                var stack = slot.getItem();
                slots.add(Map.of("slot", slot.index, "item", StarEvents.item(stack), "count", stack.getCount()));
            }
            map.put("slots", slots);
        }
        map.put("stage", StarLab.status(p));
        return JSON.toJson(map);
    }

    @Fn("Inspect a loaded machine, live recipes and output, or read its installed MineAI adapter.")
    @Example("return workshop.studio.look(0,64,0).recipes")
    public static StudioReading look(ServerCall call, At at) {
        var p = DesktopScopeApi.studioOwner(call);
        return p == null || at == null || !StarLab.enabled(p) ? empty("", "") : read(p, call.her(), at.pos());
    }

    @Fn("Inspect the block window you opened. Try each item in your pack against the live slot filters without moving anything. Includes possible cooking recipes where measurable.")
    @Example("local b = workshop.studio.bench(); for _,s in ipairs(b.ports) do print(s.index, s.item, s.accepts) end")
    public static StudioBench bench(ServerCall call) {
        var p = DesktopScopeApi.studioOwner(call);
        return p == null ? StudioBench.empty() : StarField.bench(p, call.her());
    }

    @Fn("Start measuring an actual cook in your open menu after inserting input. Keep it open for the machine's native completion, then check your notes.")
    @Example("return workshop.studio.measure('minecraft:stone')")
    public static String measure(ServerCall call, Experiment wanted) {
        var p = DesktopScopeApi.studioOwner(call);
        return p == null || wanted == null ? "" : StarField.measure(p, call.her(), wanted.recipe, link(p));
    }

    private static StudioReading empty(String block, String adapter) {
        return new StudioReading(block.isEmpty() ? "unavailable" : "menu", block, "", "", "", 0, "", 0, 0, 0, 0,
                "", List.of(), adapter);
    }

    private static StudioReading read(ServerPlayer p, NumenPlayer actor, BlockPos pos) {
        if (!StarLab.reachable(p, pos)) return empty("", "");
        String block = BuiltInRegistries.BLOCK.getKey(p.serverLevel().getBlockState(pos).getBlock()).toString();
        String adapter = AdapterManager.registry().machineForBlock(block).map(JSON::toJson).orElse("");
        var s = StarLab.read(p, pos, actor);
        if (s == null) return empty(block, adapter);
        var recipes = StarLab.recipes(p, pos, actor).stream().map(plan -> new StudioFormula(plan.id(),
                StarEvents.item(plan.input()), plan.input().getCount(), StarEvents.item(plan.output()),
                plan.output().getCount(), plan.ticks())).toList();
        return new StudioReading("station", block, s.front(), s.version(), StarEvents.item(s.input()), s.input().getCount(),
                StarEvents.item(s.output()), s.output().getCount(), s.progress(), s.duration(), s.energy(), s.supply(),
                recipes, adapter);
    }

    @Fn("Follow a real machine batch as it runs. You can supply ingredients with the game's own controls.")
    @Example("return workshop.studio.watch(0,64,0)")
    public static String watch(ServerCall call, At at) {
        var p = DesktopScopeApi.studioOwner(call);
        return p == null || at == null ? "" : StarLab.watch(p, call.her(), at.pos(), "watch", link(p));
    }

    @Fn("Run one cooking recipe with your own input and coal if needed. Output stays in the station.")
    @Example("return workshop.studio.batch(0,64,0,'minecraft:stone')")
    public static String batch(ServerCall call, Batch at) {
        var p = DesktopScopeApi.studioOwner(call);
        if (p == null || at == null) return "";
        var pos = new BlockPos(at.x, at.y, at.z);
        var her = call.her();
        if (!her.canInteractWithBlock(pos, 0) || !her.mayInteract(her.serverLevel(), pos)) return "move_closer";
        return StarLab.run(p, her, pos, at.recipe, link(p));
    }

    @Fn("Read the current workshop run: status, recipe and measured input and output. JSON.")
    @Example("return workshop.studio.check()")
    public static String check(ServerCall call) {
        var p = DesktopScopeApi.studioOwner(call);
        if (p == null || !StarLab.enabled(p)) return "";
        var s = StarLab.session(p);
        var map = new LinkedHashMap<String, Object>();
        map.put("stage", s.state);
        if (s.proof != null) {
            var sample = s.proof.last();
            if (sample != null) map.put("meter", Map.of("block", sample.block(), "progress", sample.progress(),
                    "duration", sample.duration(), "input", sample.input().getCount(), "output", sample.output().getCount()));
            map.put("station", read(p, call.her(), s.proof.pos));
        }
        if (s.altar != null) map.put("altar", s.altar.latest());
        if (s.line != null) map.put("delivered", s.line.delivered());
        return JSON.toJson(map);
    }

    @Fn("Stop watching your current run. Already supplied items stay in the machine.")
    @Example("return workshop.studio.stop()")
    public static String stop(ServerCall call) {
        var p = DesktopScopeApi.studioOwner(call);
        if (p == null) return "";
        var s = StarLab.session(p);
        if (s.link == null) return "idle";
        s.stop();
        return "stopped";
    }
}
