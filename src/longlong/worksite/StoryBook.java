package longlong.worksite;

import java.util.UUID;
import longlong.worksite.FactoryChallengeRound.Step;
import longlong.worksite.FactoryChallengeRound.Subject;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

/** One local agreement, never a grant. Only the player's choices advance the three acts. */
final class StoryBook extends SavedData {
    private static final Factory<StoryBook> FACTORY =
            new Factory<>(StoryBook::new, StoryBook::load, DataFixTypes.LEVEL);

    enum Act { INVITATION, DEPART, SHIFT, HOME, DONE, DECLINED, UNREADABLE }
    enum Route { TRADE, STOCK, LIGHTS, CREW, KILN }
    enum Failure { NONE, EMPTY, CANCELLED, GAP, DARK }

    Act act = Act.INVITATION;
    Route route;
    Failure failure = Failure.NONE;
    boolean paused;
    long work, inspection;
    private UUID grant;
    private long after, previousOrder, previousCrew, sealed;
    private long pausedOrder;
    private int pausedDelivery;
    private FactoryChallengeRound kilnRound;
    private int kilnTicks;

    static StoryBook get(ServerPlayer owner, boolean create) {
        var storage = owner.serverLevel().getServer().overworld().getDataStorage();
        String key = "ourscraft_story_" + owner.getUUID();
        return create ? storage.computeIfAbsent(FACTORY, key) : storage.get(FACTORY, key);
    }

    boolean active() {
        return act == Act.DEPART || act == Act.SHIFT || act == Act.HOME;
    }

    boolean sameShop(BaseBook b) {
        return b != null && grant != null && grant.equals(b.grant) && b.serial >= after;
    }

    boolean start(BaseBook b) {
        if (active() || act == Act.UNREADABLE || b == null || b.grant == null || b.till == null) return false;
        grant = b.grant;
        act = Act.DEPART;
        route = null;
        failure = Failure.NONE;
        work = inspection = sealed = 0;
        clearKiln();
        after = b.serial;
        setDirty();
        return true;
    }

    boolean decline() {
        if (act == Act.UNREADABLE || act == Act.DONE || act == Act.DECLINED) return false;
        act = Act.DECLINED;
        paused = false;
        route = null;
        failure = Failure.NONE;
        grant = null;
        work = inspection = sealed = after = previousOrder = previousCrew = 0;
        pausedOrder = pausedDelivery = 0;
        clearKiln();
        setDirty();
        return true;
    }

    boolean choose(BaseBook b, Route choice, CrewBook.Story handoff) {
        if (paused || !sameShop(b) || !b.open || act != Act.DEPART && act != Act.SHIFT || choice == route)
            return false;
        act = Act.SHIFT;
        route = choice;
        clearKiln();
        failure = Failure.NONE;
        sealed = 0;
        after = b.serial;
        previousOrder = b.orderNumber;
        previousCrew = handoff == null ? 0 : handoff.id();
        setDirty();
        return true;
    }

    boolean newOrder(BaseBook b) {
        return b.orderNumber > previousOrder && b.requested >= 4;
    }

    private void clearKiln() {
        kilnRound = null;
        kilnTicks = 0;
    }

    // Bind at the cold-furnace start, not by timestamp: commands can share a game tick.
    // The live round has no station or player reference and is never serialized.
    void beginKiln(FactoryChallengeRound round) {
        if (act == Act.SHIFT && route == Route.KILN && !paused && kilnTicks == 0
                && round.subject == Subject.SPRINT && round.step == Step.LIGHT)
            kilnRound = round;
    }

    boolean watching(FactoryChallengeRound round) {
        return kilnRound != null && kilnRound == round;
    }

    boolean finishKiln(FactoryChallengeRound round, FactoryChallengeBook.Result result) {
        if (!watching(round) || round.step != Step.DONE || round.made != 3
                || result.subject() != Subject.SPRINT || !validTime(result.ticks())) return false;
        kilnRound = null;
        kilnTicks = result.ticks();
        setDirty();
        return true;
    }

    private static boolean validTime(int ticks) {
        return ticks >= 600 && ticks <= Subject.SPRINT.limit;
    }

    String kilnSeconds() {
        return FactoryChallenge.seconds(kilnTicks);
    }

    // A batch can also be made automatically for a customer. Require an actual new, filled order.
    private boolean qualifies(BaseBook b, BaseBook.Receipt r) {
        if (r.number() <= after || r.number() > b.serial || r.day() < 1 || r.quantity() < 1) return false;
        if (act == Act.HOME) return b.inspected && r.action().equals("inspect")
                && r.item().equals("minecraft:torch") && r.quantity() == 3;
        return switch (route) {
            case TRADE -> r.action().equals("trade") && r.item().equals(b.product)
                    && r.earned() > 0 && Policy.registryId(r.witness());
            case STOCK -> newOrder(b) && !b.cancelled && b.delivered >= b.requested
                    && r.action().equals("made") && r.item().equals(b.product);
            case LIGHTS -> r.action().equals("lamp") && r.item().equals("minecraft:torch") && r.quantity() == 1;
            case CREW, KILN -> false; // These routes have their own evidence, not a shop receipt.
        };
    }

    long evidence(BaseBook b, CrewBook.Story handoff) {
        if (!sameShop(b) || act != Act.SHIFT && act != Act.HOME) return 0;
        if (act == Act.SHIFT && route == Route.KILN) return kilnTicks;
        if (paused || act == Act.SHIFT && sealed != 0) return sealed;
        if (act == Act.SHIFT && route == Route.CREW) {
            return handoff != null && handoff.id() > previousCrew && handoff.end() == CrewRound.End.COMPLETE
                    && handoff.paid() > 0 && handoff.collected() ? handoff.id() : 0;
        }
        for (var r : b.memories()) {
            if (r.number() <= after) break;
            if (qualifies(b, r)) return r.number();
        }
        // A re-marked path clears the inspection flag. Prefer the new inspection if the path changed.
        return act == Act.HOME && b.inspected ? sealed : 0;
    }

    private boolean gap(BaseBook b) {
        return b.serial > after && (b.receipts.isEmpty() || b.receipts.getFirst().number() > after + 1);
    }

    // A failed check leaves the same attempt open for repair. Choosing another route starts a new one.
    boolean check(BaseBook b, CrewBook.Story handoff, boolean roadReady) {
        if (paused || failure != Failure.NONE || !sameShop(b) || act != Act.SHIFT && act != Act.HOME)
            return false;
        long proof = evidence(b, handoff);
        if (proof == 0 && (act == Act.HOME || route != Route.CREW && route != Route.KILN) && gap(b)) {
            failure = Failure.GAP;
        } else if (act == Act.HOME) {
            if (proof == 0 || !b.inspected || !roadReady) {
                failure = Failure.DARK;
            } else {
                inspection = proof;
                act = Act.DONE;
                grant = null;
            }
        } else if (proof == 0) {
            failure = route == Route.STOCK && newOrder(b) && b.cancelled ? Failure.CANCELLED : Failure.EMPTY;
        } else {
            if (route != Route.KILN) work = proof;
            act = Act.HOME;
            after = b.serial;
        }
        if (failure == Failure.NONE) sealed = 0;
        setDirty();
        return failure == Failure.NONE;
    }

    boolean retry() {
        if (paused || failure == Failure.NONE) return false;
        failure = Failure.NONE;
        setDirty();
        return true;
    }

    boolean pause(BaseBook b, CrewBook.Story handoff) {
        if (!active() || paused || !sameShop(b)) return false;
        kilnRound = null;
        sealed = act == Act.SHIFT && route == Route.KILN ? 0 : evidence(b, handoff);
        if (act == Act.SHIFT && route == Route.STOCK && newOrder(b) && b.pending()) {
            pausedOrder = b.orderNumber;
            pausedDelivery = b.delivered;
        }
        after = b.serial;
        paused = true;
        setDirty();
        return true;
    }

    boolean resume(BaseBook b, CrewBook.Story handoff) {
        if (!paused || !sameShop(b)) return false;
        // No credit for deliveries or inspections made while the story was on hold.
        if (act == Act.SHIFT && route == Route.STOCK
                && (b.orderNumber != pausedOrder || b.delivered != pausedDelivery))
            previousOrder = b.orderNumber;
        pausedOrder = pausedDelivery = 0;
        if (act == Act.SHIFT && route == Route.CREW && handoff != null) previousCrew = handoff.id();
        if (act == Act.HOME && (!b.inspected || gap(b)
                || b.receipts.stream().anyMatch(r -> r.number() > after && r.action().equals("inspect"))))
            sealed = 0;
        after = b.serial;
        paused = false;
        setDirty();
        return true;
    }

    private boolean validWork() {
        // Kiln time never shares a field or a sequence with receipts, even before the letter is sent.
        if (route == Route.KILN) {
            if (work != 0 || act == Act.SHIFT && sealed != 0) return false;
            return kilnTicks == 0 ? act == Act.SHIFT : validTime(kilnTicks);
        }
        if (kilnTicks != 0) return false;
        if (act != Act.HOME && act != Act.DONE) return true;
        return work > 0 && (route == Route.CREW || work <= after);
    }

    static StoryBook load(CompoundTag n, HolderLookup.Provider provider) {
        var s = new StoryBook();
        try {
            s.act = Act.valueOf(n.getString("act"));
            s.failure = Failure.valueOf(n.getString("failure"));
            if (n.contains("route")) s.route = Route.valueOf(n.getString("route"));
        } catch (IllegalArgumentException unknown) {
            s.act = Act.UNREADABLE;
            return s;
        }
        if (n.hasUUID("grant")) s.grant = n.getUUID("grant");
        s.paused = n.getBoolean("paused");
        s.after = n.getLong("after");
        s.previousOrder = n.getLong("order");
        s.previousCrew = n.getLong("crew");
        s.pausedOrder = n.getLong("pausedOrder");
        s.pausedDelivery = n.getInt("pausedDelivery");
        s.work = n.getLong("work");
        s.inspection = n.getLong("inspection");
        s.sealed = n.getLong("sealed");
        s.kilnTicks = n.getInt("kilnTicks");
        boolean chosen = s.act == Act.SHIFT || s.act == Act.HOME || s.act == Act.DONE;
        boolean crewShift = s.route == Route.CREW && s.act == Act.SHIFT;
        if (n.getInt("version") != 1 || chosen != (s.route != null) || s.active() != (s.grant != null)
                || s.after < 0 || s.previousOrder < 0 || s.previousCrew < 0 || s.sealed < 0
                || !crewShift && s.sealed > s.after || !s.validWork()
                || s.act == Act.DONE && (s.inspection < 1 || s.route != Route.CREW && s.inspection <= s.work))
            s.act = Act.UNREADABLE;
        return s;
    }

    @Override public CompoundTag save(CompoundTag n, HolderLookup.Provider provider) {
        n.putInt("version", 1);
        n.putString("act", act.name());
        n.putString("failure", failure.name());
        if (route != null) n.putString("route", route.name());
        if (grant != null) n.putUUID("grant", grant);
        n.putBoolean("paused", paused);
        n.putLong("after", after);
        n.putLong("order", previousOrder);
        n.putLong("crew", previousCrew);
        n.putLong("pausedOrder", pausedOrder);
        n.putInt("pausedDelivery", pausedDelivery);
        n.putLong("work", work);
        n.putLong("inspection", inspection);
        n.putLong("sealed", sealed);
        if (kilnTicks > 0) n.putInt("kilnTicks", kilnTicks);
        return n;
    }
}
