package longlong.worksite;

import net.minecraft.server.level.ServerPlayer;
import static longlong.worksite.WorkshopCommands.message;

/** The current next step, derived from the actual shop, season and village agreement. */
public record LanternWalk(Step step, boolean invited, boolean accepted, boolean inProgress, boolean canSwitchToKiln) {
    public enum Step {
        GOODS, TILL, ROAD, INVITE, OFFER, READY, WALK, WAIT, BUYER, ALTERNATE, STOCK, MAKING, MAIL, RETURN, CHECK, SIGN,
        DELIVER, PRINT, OTHER, REPAIR, BACK, BLOCKED, RESUME, CHOOSE, KILN, FIRING, OTHER_ROUND
    }

    static boolean canDepart(ServerPlayer player, BaseBook b) {
        if (player == null || b.road == null || b.lampMask != 0 || b.inspected || b.pending()
                || !b.dimension.equals(BaseOperations.dimension(player))) return false;
        var story = StoryBook.get(player, false);
        return story != null && story.act == StoryBook.Act.DEPART && !story.paused && story.sameShop(b);
    }

    /** The inspection belongs to the last act. A finished path alone isn't an invitation home. */
    static boolean needsLetter(ServerPlayer owner, BaseBook b) {
        var story = StoryBook.get(owner, false);
        return story != null && story.sameShop(b) && !story.paused
                && (story.act == StoryBook.Act.DEPART || story.act == StoryBook.Act.SHIFT);
    }

    /** A single explicit choice. Anchor the story BEFORE the first eligible trade or placement. */
    static boolean depart(ServerPlayer player, BaseBook b) {
        if (canDepart(player, b)) {
            if (b.goods.closerToCenterThan(player.position(), 12)) return false;
            var story = StoryBook.get(player, false);
            var choice = b.departure;
            if (choice != null && story.choose(b, choice, null)) {
                b.departure = null;
                b.setDirty();
                String notice = choice == StoryBook.Route.TRADE ? "base.left_trade" : "base.left";
                player.sendSystemMessage(message(notice, StoryPage.journalHint()));
                return true;
            }
        }
        b.pause();
        player.sendSystemMessage(message("base.cancel_depart"));
        return false;
    }

    static LanternWalk read(ServerPlayer p, BaseBook b) {
        if (b.grant == null) return new LanternWalk(Step.GOODS, false, false, false, false);
        if (b.till == null) return new LanternWalk(Step.TILL, false, false, false, false);
        var story = StoryBook.get(p, false);
        var book = CommissionBook.get(p, false);
        var order = book == null ? null : book.current();
        boolean live = order != null && order.road().matches(b)
                && order.left(p.serverLevel().getServer().overworld().getGameTime()) > 0;
        boolean accepted = live && order.accepted();
        var next = next(p, b, story, live, accepted);
        boolean ongoing = b.departure != null || live || story != null && story.active() && !story.paused
                && story.route != StoryBook.Route.CREW;
        boolean kiln = (next == Step.BUYER || next == Step.ALTERNATE || next == Step.CHOOSE)
                && !b.pending() && FactoryChallengeStation.enabled(FactoryChallengeRound.Subject.SPRINT);
        return new LanternWalk(next, live, accepted, ongoing, kiln);
    }

    private static Step next(ServerPlayer p, BaseBook b, StoryBook story, boolean live, boolean accepted) {
        if (!b.dimension.equals(BaseOperations.dimension(p))) return Step.BACK;
        if (b.departure != null) return Step.WALK;
        if (live && !accepted) return Step.OFFER;
        if (story != null && story.active()) {
            if (!story.sameShop(b) || story.paused || story.failure != StoryBook.Failure.NONE) return Step.REPAIR;
            if (story.act == StoryBook.Act.SHIFT) {
                if (story.route == StoryBook.Route.CREW) return Step.OTHER;
                if (story.evidence(b, null) > 0) return Step.MAIL;
                if (story.route == StoryBook.Route.KILN) {
                    var round = FactoryChallenge.activeRound(p);
                    if (round == null) return Step.KILN;
                    return story.watching(round) ? Step.FIRING : Step.OTHER_ROUND;
                }
                if (story.route == StoryBook.Route.TRADE) {
                    if (!b.open) return Step.RESUME;
                    return b.lampMask == 7 && !b.pending() && b.bench != null && BaseWorkshop.supported(b.item())
                            ? Step.ALTERNATE : Step.BUYER;
                }
                if (story.route == StoryBook.Route.STOCK) {
                    if (!b.open) return Step.RESUME;
                    if (b.pending()) return story.newOrder(b) ? Step.MAKING : Step.OTHER;
                    return Step.STOCK;
                }
                if (b.road == null || b.inspected || b.lampMask == 7) return Step.ROAD;
                return b.open ? Step.WAIT : Step.RESUME;
            }
            if (story.act == StoryBook.Act.HOME) {
                if (b.road == null || b.inspected && story.evidence(b, null) == 0) return Step.ROAD;
                if (!b.tile(3).closerToCenterThan(p.position(), 9)) return Step.RETURN;
                if (b.inspected) return Step.SIGN;
                if (b.lampMask < 7) return b.open ? Step.WAIT : Step.RESUME;
                return Step.CHECK;
            }
            if (b.open) return Step.CHOOSE;
            if (b.pending()) return Step.BLOCKED;
            if (b.road == null || b.inspected || b.lampMask != 0) return Step.ROAD;
            return Step.READY;
        }
        if (b.inspected) return accepted ? Step.DELIVER : Step.PRINT;
        if (b.road == null) return Step.ROAD;
        if (b.lampMask == 7) return Step.CHECK;
        if (b.open || b.lampMask > 0) return b.open ? Step.WAIT : Step.RESUME;
        return Step.INVITE;
    }
}
