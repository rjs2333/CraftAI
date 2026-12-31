package longlong.worksite;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import static longlong.worksite.StarBook.*;
import static longlong.worksite.StarDeck.*;

/** Server-owned invitations. Screen actions are checked against the visible page and current game facts. */
public final class StarJournal {
    public enum Tab { TONIGHT, THEMES, DREAM, WORK, NOTES, HISTORY }
    public record Option(String code, Component label, boolean confirm) {}
    public record Row(String id, Component title, List<Component> lines, List<Option> actions,
                      List<Option> endings, List<Component> method) {
        public Row(String id, Component title, List<Component> lines, List<Option> actions, List<Option> endings) {
            this(id, title, lines, actions, endings, List.of());
        }
        Row(String id, Component title, List<Component> lines, List<Option> actions) {
            this(id, title, lines, List.copyOf(actions), List.of());
        }
    }
    public record View(Tab tab, String theme, Component heading, List<Row> rows, List<Option> tools, Component notice,
                       long revision, boolean busy, String callMe) {}
    public record Request(Tab tab, String theme, String row, String action, long revision, String input) {}
    private StarJournal() {}

    public static Component text(String key, Object... values) {
        return Component.translatableEscape("ourscraft.star." + key, values);
    }

    static Option option(String code) { return new Option(code, text("do." + code), false); }
    static Option confirm(String code) { return new Option(code, text("do." + code), true); }
    static Option route(String key, String where) { return new Option(where, text("do." + key), false); }
    static Component title(Data d, String id) {
        var custom = d.drafts.get(id);
        return custom != null ? Component.literal(custom.title()) : text("card." + id + ".title");
    }

    static Component item(String id) {
        if (id.equals("#minecraft:logs")) return text("logs");
        var key = ResourceLocation.tryParse(id);
        if (key != null && BuiltInRegistries.ITEM.containsKey(key))
            return BuiltInRegistries.ITEM.get(key).getDescription();
        if (key != null && BuiltInRegistries.BLOCK.containsKey(key))
            return BuiltInRegistries.BLOCK.get(key).getName();
        if (key != null && BuiltInRegistries.ENTITY_TYPE.containsKey(key))
            return BuiltInRegistries.ENTITY_TYPE.get(key).getDescription();
        if (id.equals("minecraft:the_nether") || id.equals("minecraft:the_end") || id.equals("minecraft:overworld"))
            return text("dimension." + key.getPath());
        return Component.literal(id);
    }

    private static Component step(Goal g) {
        String target = g.target();
        Component line;
        if (g.kind().equals("machine") && target.isEmpty()) line = text("goal.machine_any");
        else if (g.kind().equals("quest")) line = text("goal.quest");
        else if (target.contains(":")) line = text("goal." + g.kind(), item(target));
        else line = text("goal." + g.kind() + (target.isEmpty() ? "" : "." + target));
        return g.count() == 1 ? line : text("quantity", line, g.count());
    }

    static int nextAct(ServerPlayer p, Data data) {
        var base = StoryBook.get(p, false);
        return Math.max(data.number, base != null && base.act == StoryBook.Act.DONE ? 3 : 0) + 1;
    }

    private static boolean mentioned(ServerPlayer owner, String theme) {
        var settings = JournalMemory.rules(owner).mentioned();
        return switch (theme) {
            case "shop" -> settings.contains(JournalMemory.Topic.FIRST) && settings.contains(JournalMemory.Topic.STOCK);
            case "wish" -> settings.contains(JournalMemory.Topic.WISH);
            case "relay" -> settings.contains(JournalMemory.Topic.BUILD);
            case "hunt" -> settings.contains(JournalMemory.Topic.NOTE);
            case "trip" -> settings.contains(JournalMemory.Topic.TRIP);
            case "factory", "skill" -> settings.contains(JournalMemory.Topic.FACTORY);
            default -> settings.containsAll(Set.of(JournalMemory.Topic.WISH, JournalMemory.Topic.FIRST,
                    JournalMemory.Topic.BUILD, JournalMemory.Topic.FACTORY, JournalMemory.Topic.TRIP, JournalMemory.Topic.NOTE));
        };
    }

    static boolean mayMentionFirst(ServerPlayer p, String key) {
        return mentioned(p, switch (key) {
            case "emerald" -> "shop";
            case "village", "nether", "end", "dragon" -> "trip";
            default -> "factory";
        });
    }

    static List<String> shareable(ServerPlayer p, Data data) {
        if (data.silent) return List.of();
        return data.firsts.keySet().stream().filter(key -> mayMentionFirst(p, key)).toList();
    }

    static List<String> previous(ServerPlayer p, Data data) {
        if (data.silent) return List.of();
        return data.history.reversed().stream().filter(row -> {
            var card = StarTrail.card(data, row.id());
            return card != null && mentioned(p, card.theme());
        }).limit(8).map(row -> title(data, row.id()).getString()).toList();
    }

    static String tonight(ServerPlayer p) {
        var b = StarBook.get(p, false);
        if (b == null || b.data.silent) return "";
        var d = b.data;
        if (d.trip != null && !d.trip.paused) {
            var card = StarTrail.card(d, d.trip.id);
            if (card != null && mentioned(p, card.theme()) && StarTrail.current(p, d, d.trip, new StarProgress(p, d)))
                return "第 " + nextAct(p, d) + " 幕 · " + title(d, card.id()).getString() + "。翻开手账「星灯」，我们接着上次的约定。";
        }
        if (StarDreams.mayMention(p, d.dream) && !d.dream.state.equals("done"))
            return "我还有个心愿想和你商量。翻开手账「星灯」，看看「她的梦」？";
        if (!d.hand.isEmpty()) {
            var facts = new StarProgress(p, d);
            for (String id : d.hand) {
                var card = StarTrail.card(d, id);
                if (StarTrail.eligible(d, card, facts) && mentioned(p, card.theme()))
                    return "今晚去试试「" + title(d, id).getString() + "」？手账里的「星灯」还留着这页。";
            }
        }
        return "";
    }

    public static View request(MinecraftServer server, UUID owner, ResourceKey<Level> dimension, Request q) {
        var p = JournalCare.owner(server, owner, dimension);
        var book = p != null && StarEvents.local(p) ? StarBook.get(p, true) : null;
        if (book == null) return new View(q.tab, "", text("title"), List.of(), List.of(),
                text("notice.off"), 0, false, "");
        return new Reader(p, book).answer(q);
    }

    private static final class Reader {
        final ServerPlayer p;
        final StarBook book;
        final Data d;
        final StarProgress facts;
        final List<Row> rows = new ArrayList<>();
        final List<Option> tools = new ArrayList<>();

        Reader(ServerPlayer p, StarBook b) {
            this.p = p;
            this.book = b;
            this.d = b.data;
            this.facts = new StarProgress(p, d);
        }

        View answer(Request q) {
            String feedback = "";
            if (!q.action.isEmpty()) {
                // The quest link is read-only. A new dream or footprint can revise the book
                // between selecting the team row and clicking it; validate the task itself.
                if (q.action.equals("task")) feedback = openTask(q.tab, q.row);
                else if (!q.action.equals("stop") && q.revision != d.revision) feedback = "stale";
                else feedback = act(q);
            }
            String theme = THEMES.contains(q.theme) || q.theme.equals("ink") ? q.theme : "shop";
            var head = switch (q.tab) {
                case TONIGHT -> today(q.action.equals("draw") || q.action.equals("mood"));
                case THEMES -> themes(theme);
                case DREAM -> dream();
                case WORK -> StarWorkPage.populate(p, d, rows);
                case NOTES -> notes();
                case HISTORY -> history();
            };
            return new View(q.tab, theme, head, List.copyOf(rows), List.copyOf(tools),
                    feedback.isBlank() ? Component.empty() : text("notice." + feedback), d.revision,
                    StarLab.session(p).busy(), q.tab == Tab.NOTES ? d.callMe : "");
        }

        private String act(Request q) {
            String id = q.row;
            String action = q.action;
            if (q.tab == Tab.DREAM) return StarDreams.act(p, book, action, q.input.strip());
            if (q.tab == Tab.WORK) return StarWorkPage.act(p, id, action);
            if (q.tab == Tab.NOTES) return edit(id, action, q.input.strip());
            if (q.tab == Tab.HISTORY) {
                if (action.equals("delete")) return forget(id);
                if (!action.equals("silence") && !action.equals("speak")) return "stale";
                d.silent = action.equals("silence");
                book.changed();
                return action;
            }
            long now = p.level().getGameTime();
            switch (action) {
                case "draw" -> { return ""; }
                case "mood" -> d.mood = Mood.values()[(d.mood.ordinal() + 1) % Mood.values().length];
                case "favourite" -> d.favourite = d.favourite.equals(q.theme) ? "" : q.theme;
                case "later" -> {
                    d.later.put(id, now + 24000);
                    d.hand = List.of();
                }
                case "decline" -> {
                    d.declined.add(id);
                    d.hand = List.of();
                }
                case "bring_back" -> d.declined.clear();
                case "shelve" -> {
                    if (d.trip == null || !d.trip.id.equals(id)) return "stale";
                    d.trip.paused = true;
                    d.resting.put(id, d.trip);
                    d.trip = null;
                }
                case "resume" -> {
                    var trip = d.resting.get(id);
                    if (trip == null || d.trip != null || !StarTrail.current(p, d, trip, facts)) return "stale";
                    d.resting.remove(id);
                    trip.paused = false;
                    d.trip = trip;
                }
                case "leave" -> {
                    if (d.trip != null && d.trip.id.equals(id)) d.trip = null;
                    else if (d.resting.remove(id) == null) return "stale";
                    d.declined.add(id);
                }
                case "agreed" -> {
                    if (d.trip == null || !d.trip.id.equals(id)
                            || !StarTrail.steps(d, d.trip).get(d.trip.step).kind().equals("dream")) return "stale";
                    StarTrail.event(p, book, "dream", "", 1);
                    return "agreed";
                }
                default -> {
                    if (!action.equals("begin") && !action.startsWith("end:")) return "stale";
                    String ending = action.equals("begin") ? "" : action.substring(4);
                    if (!StarTrail.accept(p, book, id, ending, facts)) return "stale";
                    return "begin";
                }
            }
            book.changed();
            return action.equals("mood") ? "" : action;
        }

        // A selected quest may not be one of the coach's three suggestions. Re-read the actual team page.
        private String openTask(Tab tab, String id) {
            String key;
            if (tab == Tab.HISTORY && id.startsWith("quest:")) {
                key = id.substring(6);
                if (!StarProgress.ATM.contains(key)) return "stale";
            } else if (tab == Tab.TONIGHT && d.trip != null && d.trip.id.equals(id)
                    && StarTrail.current(p, d, d.trip, facts)) {
                var goal = StarTrail.steps(d, d.trip).get(d.trip.step);
                if (!goal.kind().equals("quest")) return "stale";
                key = goal.target();
            } else return "stale";
            var quest = facts.quests.entries().get(key);
            if (quest == null || tab == Tab.HISTORY && quest.item().isBlank()) return "stale";
            try {
                PackCoachFtb.open(p, ResourceLocation.fromNamespaceAndPath("ftbquests", key.toLowerCase(Locale.ROOT)));
                return "";
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                Checkup.propagate(failure);
                org.slf4j.LoggerFactory.getLogger("ourscraft/StarJournal")
                        .warn("FTB quest page unavailable", failure);
                return "quest_book";
            }
        }

        private Component today(boolean refresh) {
            tools.add(new Option("mood", text("mood." + d.mood.name().toLowerCase(Locale.ROOT)), false));
            tools.add(option("draw"));
            if (d.trip != null) ongoing(d.trip);
            for (var trip : d.resting.values()) ongoing(trip);
            var choices = StarTrail.options(d, facts);
            var hand = StarTrail.draw(p, book, choices, refresh);
            for (var choice : choices)
                if (choice.theme().equals("ink") && !hand.contains(choice.id())
                        && d.later.getOrDefault(choice.id(), 0L) <= p.level().getGameTime()) offer(choice);
            for (String id : hand) offer(StarTrail.card(d, id));
            return text("number", nextAct(p, d));
        }

        private Component themes(String theme) {
            tools.add(route("back_theme", "#prev"));
            tools.add(route("next_theme", "#next"));
            if (!theme.equals("ink")) tools.add(new Option("favourite",
                    text("do." + (theme.equals(d.favourite) ? "unlike" : "favourite")), false));
            if (!d.declined.isEmpty()) tools.add(option("bring_back"));
            for (var card : StarTrail.options(d, facts)) if (card.theme().equals(theme)) offer(card);
            return text("theme." + theme);
        }

        private void offer(Card c) {
            var lines = new ArrayList<Component>();
            var custom = d.drafts.get(c.id());
            var edition = d.serials.get(StarSerial.collection(c.id()));
            if (edition != null) lines.add(Component.literal(edition.title()));
            lines.add(custom == null ? text("card." + c.id() + ".body") : Component.literal(custom.body()));
            for (int i = 0; i < c.goals().size(); i++) {
                var goal = c.goals().get(i);
                if (goal.kind().equals("return") && i + 1 < c.goals().size()
                        && c.goals().get(i + 1).kind().equals("carry_star")) continue;
                lines.add(text("trail", step(goal)));
            }
            if (c.goals().stream().anyMatch(g -> g.kind().equals("materials"))) ingredients(lines);
            var options = new ArrayList<Option>();
            var endings = new ArrayList<Option>();
            if (d.trip == null) {
                options.add(option("begin"));
                for (var id : StarTrail.ENDINGS.keySet()) if (StarTrail.ending(c, id, facts))
                    endings.add(new Option("end:" + id, text("ending." + id), false));
                if (!endings.isEmpty()) options.add(route("ending", "#ending"));
            } else options.add(route("current", "#today"));
            options.add(option("later"));
            options.add(confirm("decline"));
            rows.add(new Row(c.id(), title(d, c.id()), List.copyOf(lines), List.copyOf(options), List.copyOf(endings)));
        }

        private Component label(StarAltar.Portion part) {
            return part.nameHint().isEmpty() ? item(part.item()) : Component.literal(part.nameHint());
        }

        private void ingredients(List<Component> lines) {
            var materials = facts.materials();
            var altar = materials.summary();
            if (!altar.known()) return;
            if (altar.ready()) lines.add(text("materials_ready"));
            else {
                var missing = materials.recipes().getFirst().items().stream()
                        .filter(part -> part.missing() > 0).findFirst().orElseThrow();
                lines.add(text("materials_need", altar.missingKinds(), label(missing)));
            }
            lines.add(text("altar_lists"));
            for (var recipe : materials.recipes()) {
                lines.add(text("altar_route", recipe.units(), recipe.missingKinds()));
                for (var part : recipe.items()) {
                    var material = label(part);
                    lines.add(part.missing() == 0 ? text("altar_have", material, part.total())
                            : text("altar_missing", material, part.total() - part.missing(), part.total(), part.missing()));
                }
            }
        }

        private void ongoing(Trip trip) {
            boolean valid = StarTrail.current(p, d, trip, facts);
            var card = StarTrail.card(d, trip.id);
            var details = new ArrayList<Component>();
            var actions = new ArrayList<Option>();
            if (valid) {
                var path = StarTrail.steps(d, trip);
                var current = path.get(trip.step);
                var instruction = step(current);
                boolean carryingHome = current.kind().equals("return") && trip.step + 1 < path.size()
                        && path.get(trip.step + 1).kind().equals("carry_star");
                if (carryingHome) instruction = text("goal.carry_star");
                if (current.kind().equals("carry_star") && trip.step > 0) instruction = text("goal.home_star");
                details.add(path.size() == 1 && current.count() == 1 ? instruction
                        : text("progress", trip.step + 1, path.size(), instruction, trip.count, current.count()));
                if (current.kind().equals("materials")) ingredients(details);
                details.add(d.drafts.containsKey(card.id()) ? Component.literal(d.drafts.get(card.id()).body())
                        : text("card." + card.id() + ".body"));
                if (current.kind().equals("return") || current.kind().equals("carry_star")) details.add(where(trip.start));
                if (!trip.ending.isEmpty()) details.add(text("extra", text("ending." + trip.ending)));
                if (trip.paused) {
                    if (d.trip == null) actions.add(option("resume"));
                } else {
                    if (current.kind().equals("dream")) actions.add(confirm("agreed"));
                    if (current.kind().equals("quest")) actions.add(option("task"));
                    var destination = destination(card.theme(), current);
                    if (!destination.isEmpty()) actions.add(route("go", destination));
                    actions.add(option("shelve"));
                }
            } else {
                details.add(text("changed"));
                if (!trip.paused) actions.add(option("shelve"));
            }
            actions.add(confirm("leave"));
            rows.add(new Row(trip.id, valid ? text(trip.paused ? "waiting" : "current", title(d, trip.id))
                    : text("suspended"), List.copyOf(details), actions));
        }

        private String destination(String theme, Goal goal) {
            return switch (goal.kind()) {
                case "shop_order" -> "@more/commission";
                case "shop" -> goal.target().equals("managed") ? "@business" : "@more/shop";
                case "machine", "master", "line", "blocked", "steel", "star_forged" -> "#work";
                case "factory" -> "@more/factory";
                case "photo" -> "album";
                case "quest" -> "";
                case "dream" -> "";
                default -> switch (theme) {
                    case "shop", "wish", "skill", "hunt", "trip", "relay", "factory" -> "@more/" + theme;
                    default -> "";
                };
            };
        }

        private Component where(Site site) {
            var pos = site.block();
            return text("where", item(site.world()), pos.getX(), pos.getY(), pos.getZ());
        }

        private Component dream() {
            var dream = d.dream;
            var lines = new ArrayList<Component>();
            var acts = new ArrayList<Option>();
            if (dream.hidden) {
                lines.add(text("dream.hidden"));
                acts.add(option("show"));
            } else if (dream.idea.isEmpty()) {
                lines.add(text("dream." + dream.state));
                acts.add(option("offer"));
            } else {
                String voice = dream.state.equals("done") ? "home" : dream.site != null ? "here" : "line";
                lines.add(text("dream." + voice + "." + dream.idea));
                if (dream.site != null) lines.add(where(dream.site));
                if (dream.state.equals("done")) {
                    lines.add(text("dream.done", dream.fulfilled, dream.name));
                    if (StarDreams.saved(p, dream)) acts.add(route("album", "album"));
                    else acts.add(option("keep"));
                    acts.add(option("name"));
                } else if (dream.state.equals("active")) {
                    lines.add(text("dream.step." + dream.stage));
                    acts.add(option(List.of("site", "check", "name").get(dream.stage)));
                    if (dream.stage > 0) acts.add(confirm("move"));
                    acts.add(option("later"));
                } else {
                    lines.add(text(dream.state.equals("later") && dream.site != null ? "dream.deferred" : "dream.ask"));
                    acts.add(option("yes"));
                    if (!dream.state.equals("later")) acts.add(option("later"));
                    acts.add(dream.stage > 0 ? confirm("change") : option("change"));
                    acts.add(confirm("decline"));
                }
                tools.add(option("hide"));
            }
            if (!dream.idea.isEmpty()) tools.add(confirm("forget"));
            rows.add(new Row("dream", dream.hidden || dream.idea.isEmpty() ? text("tab.dream")
                    : text("dream." + dream.idea), List.copyOf(lines), acts));
            return text("tab.dream");
        }

        private Component notes() {
            var server = p.serverLevel().getServer();
            boolean paired = DesktopScopeApi.togetherScope(server, p.getUUID()) != null;
            boolean active = paired && DesktopScopeApi.studio(p);
            var actions = new ArrayList<Option>();
            if (paired) actions.add(active ? option("close") : confirm("open"));
            actions.add(route("connection", "@connect"));
            actions.add(route("talk", "@chat"));
            actions.add(confirm("address"));
            var intro = new ArrayList<Component>();
            intro.add(text(active ? "together_on" : paired ? "together_off" : "together_link"));
            intro.add(text("together_note"));
            if (!d.callMe.isEmpty()) intro.add(text("address", d.callMe));
            rows.add(new Row("together", text("together"), List.copyOf(intro), actions));
            for (var row : d.lessons.values().stream().toList().reversed()) {
                String id = "lesson:" + StarLab.key(row.block(), row.recipe());
                rows.add(new Row(id, text("lesson", item(row.output())), List.of(
                        text("learned", item(row.block()), item(row.input()), row.yield(), item(row.output())),
                        StarLab.valid(p, row) ? text(row.rotated() ? "rotated" : "observed", row.batches()) : text("new_recipe"),
                        text("source", text("actor." + row.actor()), row.day()),
                        text("lesson_time", row.ticks() % 20 == 0 ? Integer.toString(row.ticks() / 20)
                                : String.format(Locale.ROOT, "%.2f", row.ticks() / 20.0)), where(row.first())),
                        List.of(route("practice", "#work"), confirm("delete"))));
            }
            for (var entry : d.skills.entrySet()) {
                var note = entry.getValue();
                var method = new ArrayList<Component>();
                if (!note.method().isBlank()) method.add(Component.literal(note.method()));
                if (!note.module().isEmpty()) method.add(text("module",
                        note.module().replaceFirst("^oc[a-f0-9]{16}\\.", "")));
                var buttons = new ArrayList<Option>();
                if (!method.isEmpty()) buttons.add(route("method", "#method"));
                buttons.add(route("talk", "@chat"));
                buttons.add(confirm("delete"));
                rows.add(new Row("note:" + entry.getKey(), Component.literal(note.description()),
                        List.of(Component.literal(note.content()), text("draft_note", note.day())),
                        List.copyOf(buttons), List.of(), List.copyOf(method)));
            }
            return text("tab.notes");
        }

        private String edit(String id, String action, String input) {
            if (action.equals("address") && id.equals("together")) {
                if (!JournalCare.validName(input)) return "address_invalid";
                d.callMe = input;
                book.changed();
                return input.isEmpty() ? "address_clear" : "address";
            }
            if (action.equals("open") || action.equals("close"))
                return DesktopScopeApi.setStudio(p, action.equals("open")) ? action : "link";
            if (!action.equals("delete")) return "stale";
            var skill = id.startsWith("note:") ? d.skills.remove(id.substring(5)) : null;
            var lesson = id.startsWith("lesson:") ? d.lessons.remove(id.substring(7)) : null;
            boolean removed = skill != null || lesson != null;
            if (skill != null) Shore.forget(book, ShoreFacts.revision("skill", skill));
            if (lesson != null) Shore.forget(book, ShoreFacts.revision("batch",
                    List.of(lesson.block(), lesson.recipe(), lesson.signature(), lesson.first())));
            if (removed) book.changed();
            return removed ? "delete" : "stale";
        }

        private Component history() {
            tools.add(d.silent ? option("speak") : option("silence"));
            for (var row : d.history.reversed()) {
                var lines = new ArrayList<Component>();
                lines.add(text("on_day", row.day()));
                if (row.place() != null) lines.add(where(row.place()));
                if (!row.ending().isEmpty()) lines.add(text("extra", text("ending." + row.ending())));
                var draft = d.drafts.get(row.id());
                if (draft != null) lines.add(Component.literal(draft.body()));
                rows.add(new Row("act:" + row.number(), text("act", row.number(), title(d, row.id())), List.copyOf(lines),
                        List.of(route("continue", "#today"), confirm("delete"))));
            }
            for (var row : d.firsts.values().stream().toList().reversed())
                rows.add(new Row("first:" + row.key(), text("first." + row.key()), List.of(
                        text("seen_day", row.day())), List.of(confirm("delete"))));
            if (facts.quests.state().equals("ready")) {
                for (String key : StarProgress.ATM) {
                    var quest = facts.quests.entries().get(key);
                    if (quest == null || quest.item().isBlank()) continue;
                    var kind = switch (quest.id()) {
                        case StarProgress.STEEL -> "mek";
                        case StarProgress.STEAM -> "steam";
                        case StarProgress.IE -> "ie";
                        case StarProgress.STAR -> "stars";
                        case StarProgress.AUTOMATION -> "auto";
                        default -> "team";
                    };
                    var label = text("team." + kind, item(quest.item()));
                    var info = new ArrayList<Component>();
                    info.add(text("quest." + quest.status()));
                    if (quest.current() >= 0 && quest.total() >= 0)
                        info.add(text("team_count", quest.current(), quest.total()));
                    if ((quest.id().equals(StarProgress.STAR) || quest.id().equals(StarProgress.AUTOMATION))
                            && facts.fact("altar")) ingredients(info);
                    rows.add(new Row("quest:" + quest.id(), label, List.copyOf(info),
                            List.of(option("task"), route("coach", "coach"))));
                }
            } else if (facts.quests.state().equals("unavailable")) {
                rows.add(new Row("team", text("team.wait"), List.of(text("team.offline")), List.of()));
            }
            return text("tab.history");
        }

        private String forget(String id) {
            boolean removed = false;
            if (id.startsWith("first:")) {
                String key = id.substring(6);
                removed = d.firsts.remove(key) != null;
                if (removed) d.retired.add(key);
            }
            if (id.startsWith("act:")) {
                var row = d.history.stream().filter(r -> id.equals("act:" + r.number())).findFirst().orElse(null);
                if (row != null) {
                    d.history.remove(row);
                    d.drafts.remove(row.id());
                    removed = true;
                }
            }
            if (removed) Shore.forget(book, id);
            if (removed) book.changed();
            return removed ? "delete" : "stale";
        }
    }
}
