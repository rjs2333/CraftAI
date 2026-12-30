package longlong.worksite;

import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import static longlong.worksite.JourneyBook.*;
import static longlong.worksite.JourneyRoute.*;
import static longlong.worksite.WorkshopCommands.message;

/** One foreground activity at a time. No notebook, letter or journal browsing during a puzzle. */
final class JourneyPlay {
    private static final int PER_SHEET = 4;

    private final ServerPlayer player;
    private final JourneyBook book;
    private Draft draft;
    private Hunt hunt;
    private Pos drawn;
    private Theme plan;
    private boolean prepared;
    private JourneyRoute route;
    private Pos sampled;
    private boolean sampledWater;

    JourneyPlay(ServerPlayer player, JourneyBook book) {
        this.player = player;
        this.book = book;
    }

    boolean active() { return draft != null || hunt != null || plan != null || route != null; }
    boolean travelling() { return plan != null || route != null; }

    static String idleSummary(JourneyBook book) {
        if (book != null && !book.readable()) return "旅行手记暂不可读。";
        int pages = book == null ? 0 : book.size();
        String journal = book != null && book.journal() != null ? "还有一篇游记，在「故事与纪念」点「回看游记」就能挑一站留念。" : "";
        return "本维度已确认 " + pages + " 处回忆。" + journal
                + (pages == 0 ? "找个喜欢的地方，在「记忆寻宝」点「在这里留个故事」。想走走？去「异世界旅行社」挑条短线吧。"
                        : "打开「记忆寻宝」，点「出道题」猜旧址，或点「翻手记」挑一页来考我。");
    }

    String summary() {
        if (draft != null) return "这页还没收好。在「记忆寻宝」点「下一步」核对预览，想留下就选「收进手记」，不留就选「结束这趟」。";
        if (hunt != null) return "在「记忆寻宝」点「下一步」重读故事。" + (hunt.hinted() ? "环境线索已经给过啦。" : "没头绪就点「给我线索」。")
                + "回到旧址 3 格内点「我找到了」核对，也可以选「跳过这题」。";
        if (plan != null) return prepared ? "行装清单已看过。准备好了就在「异世界旅行社」点「下一步」，选「出发」。我从你脚下开始记路。"
                : "短途题目已选。在「异世界旅行社」点「下一步」，选「清点行囊」看看要带什么，也可以「换个主题」。";
        if (route != null) return "旅途中已记 " + route.size() + " 站。"
                + (route.returning() ? "正在返程。在「异世界旅行社」点「下一步」找下一枚脚印。回到起点，点「回家合账」写游记。"
                    : (route.match() == 0 ? "还没记到主题见闻。" : "已经记到主题见闻。") + "想回去时，在「异世界旅行社」点「下一步」，选「开始返程」。");
        return idleSummary(book);
    }

    int act(String op, int id, String text) {
        if (op.equals("status")) return status();
        if (draft != null) return op.equals("confirm") ? confirm() : busy();
        if (hunt != null) return playHunt(op);
        if (route != null) return travel(op);
        if (plan != null) {
            return switch (op) {
                case "change" -> choose(plan.next());
                case "plan" -> choose(Theme.valueOf(text.toUpperCase(Locale.ROOT)));
                case "prepare" -> prepare();
                case "go" -> depart();
                default -> busy();
            };
        }
        return switch (op) {
            case "remember", "move", "keep" -> preview(op, id, text);
            case "list" -> list(id);
            case "forget" -> book.forget(id) ? say("forgot", id) : missing();
            case "quiz", "seal", "open" -> pageAction(op, id, text);
            case "hunt" -> {
                drawn = here();
                hunt = book.hunt(drawn);
                if (hunt == null) yield book.size() == 0 ? fail("empty", link("remember ")) : fail("too_close");
                yield story();
            }
            case "plan" -> choose(Theme.valueOf(text.toUpperCase(Locale.ROOT)));
            case "journal" -> journal(id);
            default -> fail("idle", link("status"));
        };
    }

    private int status() {
        if (draft != null) return showDraft();
        if (hunt != null) return story();
        if (route != null) {
            if (route.returning()) return guide();
            return say("walking", theme(route.theme), route.size(), LIMIT, link("mark"), link("back"));
        }
        if (plan != null) return say("plan", theme(plan), key("goal." + name(plan)), link("change"),
                prepared ? key("ready", link("go")) : key("pack", link("prepare")));
        say("menu", book.size(), link("remember "), link("hunt"), link("list"));
        return say("menu_trip", link("plan"), link("journal"), link("cancel"));
    }

    private int preview(String op, int id, String story) {
        int move = 0, stop = 0;
        if (op.equals("move")) {
            var page = book.page(id);
            if (page == null) return missing();
            story = page.story();
            move = id;
        } else if (!validText(story)) return fail("text");
        Scene scene;
        if (op.equals("keep")) {
            stop = id;
            scene = book.journal() == null ? null : book.journal().stop(id);
            if (scene == null) return fail("bad_stop", link("journal"));
        } else {
            scene = Journey.observe(player);
            if (scene == null) return fail("stand");
        }
        var candidate = new Draft(story, scene, move, stop);
        var issue = book.check(candidate, here());
        if (issue != null) return fail("error." + name(issue));
        draft = candidate;
        return showDraft();
    }

    private int showDraft() {
        if (draft.move() != 0) say("moving", draft.move());
        if (draft.stop() != 0) say("keeping", draft.stop());
        return say("draft", draft.story(), scene(draft.site()), link("confirm"), link("cancel"));
    }

    private int confirm() {
        var pos = here();
        var previous = book.page(draft.move());
        int id = book.confirm(draft, pos);
        if (id == 0) return fail("error." + name(book.check(draft, pos)));
        var saved = draft;
        draft = null;
        if (previous != null) {
            if (book.page(id).moved() && previous.site().pos().distance2(saved.site().pos()) >= 8 * 8)
                StarEvents.emit(player, "hunt", "move", 1);
        } else if (saved.stop() != 0) {
            StarEvents.emit(player, "hunt", "keep", 1);
        } else {
            StarEvents.emit(player, "note", saved.site().inWater() ? "water" : "", 1);
            if (StarVoyages.loft(book, saved.site().pos())) StarEvents.emit(player, "hunt", "loft", 1);
        }
        return say("saved", id, link("list"), link("hunt"));
    }

    private int list(int sheet) {
        var pages = book.pages();
        if (pages.isEmpty()) return fail("empty", link("remember "));
        int first = (sheet - 1) * PER_SHEET;
        if (first >= pages.size()) return fail("sheet", link("list"));
        say("pages", sheet, (pages.size() + PER_SHEET - 1) / PER_SHEET);
        for (int i = first; i < Math.min(first + PER_SHEET, pages.size()); i++) {
            var page = pages.get(i);
            int id = page.id();
            say("page", id, page.story(), link("move " + id), link("quiz " + id + " "),
                    page.letter() == null ? link("seal " + id + " ") : link("open " + id));
        }
        if (first + PER_SHEET < pages.size()) say("next", link("list " + (sheet + 1)));
        return say("page_help", link("hunt"));
    }

    private int pageAction(String op, int id, String text) {
        var page = book.page(id);
        if (page == null) return missing();
        if (op.equals("quiz")) {
            if (!validText(text) || text.codePointCount(0, text.length()) < 2) return fail("clue");
            var answer = book.quiz(id, text);
            if (answer == Answer.RIGHT) StarEvents.emit(player, "hunt", "quiz", 1);
            return say(name(answer));
        }
        if (!page.at(here())) return fail("letter_far");
        long now = player.serverLevel().getGameTime();
        if (op.equals("seal")) {
            if (!validText(text)) return fail("text");
            if (!book.seal(id, text, here(), now)) return fail("already_sealed", link("open " + id));
            StarEvents.emit(player, "hunt", "seal", 1);
            return say("sealed", id, WAIT, link("open " + id));
        }
        if (page.letter() == null) return fail("no_letter", link("seal " + id + " "));
        String letter = page.open(here(), now);
        if (letter == null) return fail("wait", page.letter().due() - now);
        StarEvents.emit(player, "hunt", "open", 1);
        return say("letter", id, letter);
    }

    private int story() {
        return say("story", hunt.current().story(), link("hint"), link("arrive"), link("skip"));
    }

    private int playHunt(String op) {
        var page = hunt.current();
        return switch (op) {
            case "hint" -> {
                var site = hunt.hint();
                var pos = here();
                yield say("hint", scene(site), bearing(pos, site.pos()), pos.distance(site.pos()),
                        link("arrive"), link("coords"));
            }
            case "coords" -> {
                var pos = hunt.coordinates();
                if (pos == null) yield fail("hint_first", link("hint"));
                yield say("coords", pos.x(), pos.y(), pos.z(), link("arrive"));
            }
            case "arrive" -> {
                var pos = here();
                if (!page.at(pos)) yield fail("not_here", ARRIVAL, link("hint"), link("skip"));
                var finds = StarVoyages.finds(hunt, drawn, pos, Journey.observe(player), book.journal());
                hunt = null;
                for (String target : finds) StarEvents.emit(player, "hunt", target, 1);
                say("found", page.id(), page.story(), scene(page.original()));
                if (page.moved()) say("new_site", scene(page.site()));
                yield page.letter() == null ? say("offer_letter", link("seal " + page.id() + " "))
                        : say("offer_open", link("open " + page.id()));
            }
            case "skip" -> {
                drawn = here();
                if (hunt.skip(drawn)) yield story();
                hunt = null;
                yield say("skipped", link("hunt"));
            }
            default -> busy();
        };
    }

    private int choose(Theme theme) {
        plan = theme;
        prepared = false;
        return status();
    }

    private int prepare() {
        if (WorkshopConfig.enabled(WorkshopFeatures.Feature.INVENTORY)) {
            long bread = WorkshopCommands.count(player, ResourceLocation.parse("minecraft:bread"));
            long torch = WorkshopCommands.count(player, ResourceLocation.parse("minecraft:torch"));
            say("supplies", bread, torch);
        } else say("manual");
        prepared = true;
        return say("prepare", key("gear." + name(plan)), LIMIT, link("go"), link("change"));
    }

    private int depart() {
        if (!prepared) return fail("prepare_first", link("prepare"));
        var start = Journey.observe(player);
        if (start == null) return fail("stand");
        route = new JourneyRoute(plan, start);
        sampled = start.pos();
        sampledWater = start.inWater();
        plan = null;
        say("start", scene(start), key("goal." + name(route.theme)));
        return status();
    }

    private int travel(String op) {
        if (op.equals("home")) {
            if (!route.returning()) return fail("back_first", link("back"));
            var home = Journey.observe(player);
            if (home == null) return fail("stand");
            var previous = book.journal();
            if (!book.complete(route, home)) { guide(); return 0; }
            route = null;
            for (String target : StarVoyages.home(book, previous)) StarEvents.emit(player, "trip", target, 1);
            return journal(1);
        }
        if (route.returning()) return busy();
        if (!op.equals("mark") && !op.equals("back")) return busy();
        var scene = Journey.observe(player);
        if (scene == null) return fail("stand");
        var step = record(scene, true);
        if (step == Step.GAP) return 0;
        if (route.returning()) return 1;
        if (op.equals("mark")) return step == Step.NONE ? fail("walk_more") : 1;
        if (!route.turn(scene.pos())) return fail("walk_more");
        return guide();
    }

    /** Called twice a second only for an active session. A gap ends sampling rather than inventing a route. */
    boolean tick() {
        if (route == null) return true;
        var pos = here();
        if (route.returning()) {
            if (route.advance(pos)) guide();
        } else if (!pos.equals(sampled) || player.isInWater() != sampledWater) {
            var scene = Journey.observe(player);
            if (scene != null && record(scene, false) == Step.GAP) return false;
        }
        return true;
    }

    private Step record(Scene scene, boolean manual) {
        sampled = scene.pos();
        sampledWater = scene.inWater();
        var step = route.record(scene, manual);
        if (step == Step.GAP) {
            route = null;
            fail("gap");
        } else if (step != Step.NONE) {
            if (step == Step.FIRST_MATCH) say("match", route.size(), theme(route.theme),
                    sighting(route.theme, route.start, scene), link("back"));
            else if (step == Step.BORDER) say("border", route.size(), scene(scene));
            else if (manual || route.size() == 1) say("mark", route.size(), scene(scene), link("back"));
            if (route.returning()) { say("full", LIMIT); guide(); }
        }
        return step;
    }

    private int guide() {
        var pos = here();
        if (pos.near(route.start.pos())) return say("at_home", link("home"));
        var landmark = route.landmark();
        var target = landmark.pos();
        var destination = route.next() == 0 ? key("origin") : key("stop", route.next());
        return say("guide", destination, bearing(pos, target), pos.distance(target), target.y() - pos.y(),
                landmark.inWater() ? key("trail_wet") : key("trail_dry", block(landmark)), link("status"), link("home"));
    }

    private int journal(int sheet) {
        var trip = book.journal();
        if (trip == null) return fail("no_journal", link("plan"));
        int first = (sheet - 1) * PER_SHEET;
        int count = trip.stops().size();
        if (first >= count) return fail("sheet", link("journal"));
        int hit = trip.firstMatch();
        say("title", theme(trip.theme()), scene(trip.start()), count, trip.farthest(),
                hit == 0 ? key("miss") : key("hit", hit, sighting(trip.theme(), trip.start(), trip.stop(hit))));
        for (int i = first + 1; i <= Math.min(count, first + PER_SHEET); i++) {
            var stop = trip.stop(i);
            say("line", i, scene(stop), stop.pos().y() - trip.start().pos().y(), link("keep " + i + " "));
        }
        if (first + PER_SHEET < count) say("next", link("journal " + (sheet + 1)));
        return say("ending", scene(trip.home()));
    }

    private Pos here() { return Journey.position(player); }
    private int busy() { return fail("busy", link("status"), link("cancel")); }
    private int missing() { return fail("missing", link("list")); }

    private int say(String label, Object... args) {
        JournalReply.tell(player, key(label, args));
        return 1;
    }

    private int fail(String label, Object... args) {
        JournalReply.tell(player, key(label, args).copy().withStyle(ChatFormatting.RED));
        return 0;
    }

    private static Component key(String label, Object... args) { return message("journey." + label, args); }
    private static String name(Enum<?> value) { return value.name().toLowerCase(Locale.ROOT); }
    private static Component theme(Theme value) { return key("theme." + name(value)); }
    private static Component bearing(Pos from, Pos to) { return key("dir." + from.bearing(to)); }

    static Component link(String command) {
        return key("link", command.strip()).copy().withStyle(ChatFormatting.AQUA)
                .withStyle(style -> style.withClickEvent(JournalReply.link(ClickEvent.Action.SUGGEST_COMMAND,
                        "/craftai journey " + command)));
    }

    static Component sighting(Theme theme, Scene start, Scene stop) {
        return switch (theme) {
            case HIGH -> key("saw_high", block(stop), stop.pos().y() - start.pos().y());
            case WATER -> key("saw_water", biome(stop));
            case EDGE -> key("saw_edge", biome(start), biome(stop));
        };
    }

    private static Component biome(Scene scene) {
        var biome = ResourceLocation.parse(scene.biome());
        return Component.translatableWithFallback(biome.toLanguageKey("biome"), scene.biome());
    }

    private static Component block(Scene scene) {
        var block = ResourceLocation.parse(scene.block());
        return Component.translatableWithFallback(block.toLanguageKey("block"), scene.block());
    }

    static Component scene(Scene scene) {
        return key(scene.inWater() ? "wet" : "dry", key("light." + name(scene.light())), biome(scene), block(scene));
    }
}
