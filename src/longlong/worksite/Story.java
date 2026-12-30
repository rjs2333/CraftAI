package longlong.worksite;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.List;
import java.util.Locale;
import longlong.worksite.StoryBook.Act;
import longlong.worksite.StoryBook.Failure;
import longlong.worksite.StoryBook.Route;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

import static longlong.worksite.WorkshopCommands.message;

/** A player-paced season. No ticking, station writes, grants or rewards. */
final class Story {
    private Story() {}

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        var root = Commands.literal("story").executes(c -> run(c.getSource(), "status", null));
        for (String verb : List.of("status", "start", "check", "retry", "pause", "resume", "decline"))
            root.then(Commands.literal(verb).executes(c -> run(c.getSource(), verb, null)));
        for (var route : Route.values())
            root.then(Commands.literal(route.name().toLowerCase(Locale.ROOT))
                    .executes(c -> run(c.getSource(), "choose", route)));
        return root;
    }

    private static boolean enabled(ServerPlayer player) {
        return player != null && BaseOperations.allowed(player)
                && WorkshopConfig.enabled(WorkshopFeatures.Feature.MACHINES);
    }

    /** Only an already chosen, live route may hear a sprint start or finish. */
    static StoryBook kiln(ServerPlayer owner) {
        if (!enabled(owner)) return null;
        var s = StoryBook.get(owner, false);
        if (s == null || s.act != Act.SHIFT || s.route != Route.KILN || s.paused) return null;
        var b = BaseBook.find(owner);
        return s.sameShop(b) && b.dimension.equals(BaseOperations.dimension(owner)) ? s : null;
    }

    /** Compact local camp text, independent of names, locations, item IDs and private journal entries. */
    static String summary(ServerPlayer player) {
        if (!enabled(player)) return "归途的三盏灯 · 请在本地单人档开启同伴功能。";
        var s = StoryBook.get(player, false);
        var b = s != null && s.active() ? BaseBook.find(player) : null;
        if (s != null && s.route == Route.KILN && s.act == Act.SHIFT && s.sameShop(b)
                && !s.paused && s.failure == Failure.NONE && s.evidence(b, null) == 0) {
            var round = FactoryChallenge.activeRound(player);
            if (s.watching(round)) return "第二幕 · 这一炉已核实 " + round.made + " / 3 块石头，先别取货。";
            if (round != null) return "第二幕 · 这局质检不算这封信，等它结束后再开一局石头冲刺。";
        }
        return describe(s, b);
    }

    static String describe(StoryBook s, BaseBook b) {
        if (s == null) return "归途的三盏灯 · 你去远行，我来守店，回来一起验路。";
        if (s.act == Act.UNREADABLE) return "这份约定暂时读不出来。";
        if (s.active() && !s.sameShop(b)) return "原来的柜台已变，先放下旧约，再约一次。";
        if (s.paused) return "故事已暂停，店铺另管。回来后可从这一幕继续。";
        if (s.act == Act.DEPART && b.departure != null)
            return "第一幕 · 等你离货箱十二格再开门。" + (b.departure == Route.TRADE ? "有了新成交再寄回信。" : "点起第一盏灯再寄回信。");
        if (s.failure != Failure.NONE) return s.act == Act.HOME
                ? "第三幕 · 验路没通过。上一幕的回执留好了，修好路再试。"
                : "第二幕 · 这回没交上。可以继续等，也可以改走另一条路。";
        if (s.act == Act.SHIFT && s.route != Route.CREW && s.evidence(b, null) > 0)
            return s.route == Route.KILN
                    ? "第二幕 · 新烧出 3 块石头，用时 " + s.kilnSeconds() + " 秒。到货箱十二格外寄回信。"
                    : "第二幕 · 店里有了新回执。在货箱十二格外回信，就能约好回家验路。";
        if (s.act == Act.HOME && s.evidence(b, null) > 0)
            return "第三幕 · 验收单到了。站回灯下，确认村路还是亮的就能合账。";
        return switch (s.act) {
            case DEPART -> "第一幕 · 开好店，离货箱至少十二格，再捎信选路。";
            case SHIFT -> switch (s.route) {
                case TRADE -> "第二幕 · 守价等客，等一笔新的村民成交。";
                case STOCK -> s.newOrder(b) && b.pending()
                        ? "第二幕 · 新单已交 " + b.delivered + " / " + b.requested + "，还没交齐。"
                        : "第二幕 · 先备货，交齐一张至少四件的新订单。";
                case LIGHTS -> "第二幕 · 不等买家，先让店里点起一盏新灯。";
                case CREW -> "第二幕 · 在外找小队，新交接一笔村民货款。";
                case KILN -> "第二幕 · 新开一次石头冲刺，烧齐三块再寄信。";
            };
            case HOME -> s.route == Route.KILN
                    ? "第三幕 · 信上写着：3 块石头，" + s.kilnSeconds() + " 秒。回村一起验路吧。"
                    : "第三幕 · 守店的回信到了。回到灯下，验过七格村路再合上账本。";
            case DONE -> s.route == Route.KILN
                    ? "归途的三盏灯 · 炉火。新烧 3 块石头，用时 " + s.kilnSeconds() + " 秒，村路已一起验过。"
                    : "归途的三盏灯 · 已一起验过村路。可以翻流水、给这一刻起名。";
            case DECLINED -> "约定已放下，不会催你。";
            default -> "归途的三盏灯 · 你去远行，我来守店，回来一起验路。";
        };
    }

    private static int fail(CommandSourceStack source, String key, Object... args) {
        source.sendFailure(message("story." + key, args));
        return 0;
    }

    private static int run(CommandSourceStack source, String action, Route choice) {
        if (!WorkshopCommands.localOwner(source)) return 0;
        var owner = source.getPlayer();
        if (!enabled(owner)) return fail(source, "disabled");
        var s = StoryBook.get(owner, action.equals("start") || action.equals("decline"));
        if (s != null && s.act == Act.UNREADABLE) return fail(source, "unreadable");
        if (s == null && !action.equals("status")) return fail(source, "first", StoryPage.story("start"));

        var b = BaseBook.find(owner);
        if (action.equals("decline")) {
            if (!s.decline()) return fail(source, "wrong", StoryPage.story("status"));
            if (b != null && b.departure != null) b.pause();
        } else if (action.equals("start")) {
            if (b == null || b.grant == null || b.till == null)
                return fail(source, "setup", StoryPage.link("base", "base"));
            if (!b.dimension.equals(BaseOperations.dimension(owner)) || !b.goods.closerToCenterThan(owner.position(), 12))
                return fail(source, "counter");
            if (!s.start(b)) return fail(source, "wrong", StoryPage.story("status"));
        } else if (s != null && s.active() && !s.sameShop(b)) {
            return fail(source, "changed", StoryPage.story("decline"));
        }

        // The last *closed* handoff belongs to a different ledger, never compare its ID with a base receipt.
        var handoff = choice == Route.CREW || s != null && s.act == Act.SHIFT && s.route == Route.CREW
                ? CrewBook.of(owner).find(0) : null;
        var page = new StoryPage(source, s, b, handoff);
        if (action.equals("status") || action.equals("decline") || action.equals("start")) return page.show();
        if (!s.active()) return fail(source, "wrong", StoryPage.story("status"));
        if (b.departure != null && choice != null) return fail(source, "departing");
        if (s.paused && !action.equals("resume")) return fail(source, "hold", StoryPage.story("resume"));

        boolean changed;
        switch (action) {
            case "pause" -> changed = s.pause(b, handoff);
            case "resume" -> changed = s.resume(b, handoff);
            case "retry" -> changed = s.retry();
            case "choose", "check" -> {
                if (!b.dimension.equals(BaseOperations.dimension(owner))) return fail(source, "dimension");
                if (s.act == Act.HOME) {
                    if (choice != null || s.failure != Failure.NONE) return fail(source, "wrong", StoryPage.story("status"));
                    if (b.road != null && !b.tile(3).closerToCenterThan(owner.position(), 9))
                        return fail(source, "return");
                    boolean ready = b.inspected && VillageRoad.ready(owner.serverLevel(), b);
                    return finish(page, s.check(b, null, ready));
                }
                if (b.goods.closerToCenterThan(owner.position(), 12)) return fail(source, "away");
                if (choice == null) {
                    if (s.act != Act.SHIFT || s.failure != Failure.NONE)
                        return fail(source, "wrong", StoryPage.story("status"));
                    return finish(page, s.check(b, handoff, false));
                }
                if (!b.open) return fail(source, "closed", StoryPage.link("base", "base"));
                if (choice == Route.KILN && !FactoryChallengeStation.enabled(FactoryChallengeRound.Subject.SPRINT))
                    return fail(source, "kiln.disabled", StoryPage.story("status"));
                if (choice == Route.STOCK && (b.bench == null || !BaseWorkshop.supported(b.item())))
                    return fail(source, "bench", StoryPage.story("lights"), StoryPage.story("crew"));
                changed = s.choose(b, choice, handoff);
            }
            default -> throw new IllegalStateException(action);
        }
        if (changed && b.departure != null && s.paused) b.pause();
        return changed ? page.show() : fail(source, "wrong", StoryPage.story("status"));
    }

    private static int finish(StoryPage page, boolean passed) {
        page.show();
        return passed ? 1 : 0;
    }
}
