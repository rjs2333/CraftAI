package longlong.worksite;

import java.util.UUID;
import longlong.worksite.FactoryChallengeRound.Furnace;
import longlong.worksite.FactoryChallengeRound.Step;
import longlong.worksite.FactoryChallengeRound.Subject;
import longlong.worksite.StoryBook.Act;
import longlong.worksite.StoryBook.Failure;
import longlong.worksite.StoryBook.Route;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.Bootstrap;

/** Real journal and state transitions, without a game world. Physical route checks live in StoryStage. */
public final class StoryNativeTest {
    private static final String STICK = "minecraft:stick";
    private static final String TORCH = "minecraft:torch";

    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        saleAndHome();
        freshOrder();
        resumePartial();
        lampsAndPause();
        crew();
        kiln();
        kilnBoundaries();
        var root = Story.command().build();
        assert root.getCommand() != null && root.getLiteral().equals("story");
        for (String verb : new String[]{"start", "trade", "stock", "lights", "crew", "kiln", "check", "retry",
                "status", "pause", "resume", "decline"}) {
            var click = StoryPage.story(verb).getStyle().getClickEvent();
            assert root.getChild(verb).getCommand() != null && click != null
                    && click.getAction() == ClickEvent.Action.SUGGEST_COMMAND
                    && click.getValue().equals("/ourscraft story " + verb);
        }
        System.out.println("PASS story: 5 routes; sprint best 620, letter 640; retry, pause, reroute, save/load, clickable choice");
    }

    private static BaseBook shop() {
        var b = new BaseBook();
        b.grant = UUID.randomUUID();
        b.goods = BlockPos.ZERO;
        b.till = b.goods.east();
        b.product = STICK;
        b.open = true;
        return b;
    }

    private static StoryBook reload(StoryBook s) {
        return StoryBook.load(s.save(new CompoundTag(), null), null);
    }

    private static void inspect(BaseBook b) {
        b.inspected = true;
        b.record(2, "inspect", TORCH, 3, 0, "");
    }

    private static void saleAndHome() {
        var b = shop();
        var s = new StoryBook();
        assert s.decline() && reload(s).act == Act.DECLINED;
        assert !s.choose(b, Route.TRADE, null) && s.start(b) && !s.start(b);
        b.record(1, "trade", STICK, 32, 1, "minecraft:fletcher");
        assert s.choose(b, Route.TRADE, null);
        b.record(1, "trade", STICK, 32, 0, "minecraft:fletcher");
        b.record(1, "trade", "minecraft:paper", 32, 1, "minecraft:librarian");
        assert !s.check(b, null, false) && s.failure == Failure.EMPTY;
        s = reload(s);
        b.record(1, "trade", STICK, 32, 1, "minecraft:fletcher");
        inspect(b); // A real but premature inspection cannot satisfy the next act.
        assert !s.check(b, null, false) && s.retry() && s.check(b, null, false);
        assert s.act == Act.HOME && s.work == 4 && !s.choose(b, Route.LIGHTS, null);
        assert !s.check(b, null, true) && s.failure == Failure.DARK;
        inspect(b);
        assert s.retry() && !s.check(b, null, false);
        s = reload(s);
        assert s.work == 4 && s.retry() && s.check(b, null, true);
        assert s.inspection == 6 && reload(s).act == Act.DONE && !s.check(b, null, true);
        assert s.start(b) && s.choose(b, Route.TRADE, null) && !s.check(b, null, true);
        b.revoke();
        assert !s.sameShop(b) && !s.sameShop(shop()) && s.decline();
        assert !s.start(b) && s.act == Act.DECLINED;
        var bad = s.save(new CompoundTag(), null);
        bad.putInt("version", 2);
        var unreadable = StoryBook.load(bad, null);
        assert unreadable.act == Act.UNREADABLE && !unreadable.start(shop()) && !unreadable.decline();
    }

    private static void batch(BaseBook b) {
        b.delivered += 4;
        b.record(1, "made", STICK, 4, 0, "minecraft:stick");
    }

    private static void freshOrder() {
        var b = shop();
        var s = new StoryBook();
        b.orderNumber = 1;
        b.requested = 4;
        assert s.start(b) && s.choose(b, Route.TRADE, null);
        batch(b);
        assert !s.check(b, null, false) && s.choose(b, Route.STOCK, null);
        b.record(1, "made", STICK, 4, 0, "minecraft:stick");
        assert !s.check(b, null, false) && s.retry(); // Even automatic crafting cannot refresh the old order.
        b.orderNumber++;
        b.requested = 8;
        b.delivered = 0;
        batch(b);
        assert !s.check(b, null, false) && s.retry();
        b.cancelled = true;
        assert !s.check(b, null, false) && s.failure == Failure.CANCELLED;
        b.cancelled = false;
        b.orderNumber++;
        b.delivered = 0;
        batch(b);
        assert s.retry() && s.pause(b, null);
        batch(b);
        s = reload(s);
        assert s.paused && !s.check(b, null, false) && !s.choose(b, Route.LIGHTS, null);
        assert s.resume(b, null) && !s.check(b, null, false);
        b.orderNumber++;
        b.requested = 4;
        b.delivered = 0;
        batch(b);
        assert s.retry() && s.check(b, null, false) && s.work == b.serial;
        assert s.pause(b, null);
        inspect(b);
        assert s.resume(b, null) && !s.check(b, null, true);
        inspect(b);
        assert s.retry() && s.check(b, null, true);
    }

    private static void resumePartial() {
        var b = shop();
        var s = new StoryBook();
        assert s.start(b) && s.choose(b, Route.STOCK, null);
        b.orderNumber++;
        b.requested = 8;
        batch(b);
        String summary = Story.describe(s, b);
        assert summary.contains("4 / 8") && summary.length() <= 180 && !summary.contains("|")
                && !summary.contains(b.product) && !summary.contains(b.grant.toString());
        assert s.pause(b, null);
        s = reload(s);
        assert s.resume(b, null) && Story.describe(s, b).equals(summary);
        batch(b);
        assert Story.describe(s, b).contains("新回执") && s.check(b, null, false);
        inspect(b);
        assert s.pause(b, null) && s.resume(b, null);
        b.inspected = false;
        assert s.evidence(b, null) == 0;
        inspect(b);
        assert s.check(b, null, true) && s.inspection == b.serial;
    }

    private static void lampsAndPause() {
        var b = shop();
        var s = new StoryBook();
        assert s.start(b) && s.choose(b, Route.LIGHTS, null);
        b.record(1, "lamp", TORCH, 1, 0, "");
        for (int i = 0; i < 32; i++) b.record(1, "torches", TORCH, 4, 0, "minecraft:torch");
        assert !s.check(b, null, false) && s.failure == Failure.GAP;
        assert s.retry() && s.pause(b, null);
        b.record(1, "lamp", TORCH, 1, 0, "");
        assert s.resume(b, null) && !s.check(b, null, false);
        b.record(1, "lamp", TORCH, 1, 0, "");
        long earned = b.serial;
        assert s.retry() && s.pause(b, null);
        b.record(1, "lamp", TORCH, 1, 0, "");
        s = reload(s);
        assert s.resume(b, null) && s.check(b, null, false) && s.work == earned;
        inspect(b);
        assert s.pause(b, null) && s.resume(b, null);
        assert !s.check(b, null, false) && s.retry() && s.check(b, null, true);
    }

    private static CrewBook.Story handoff(CrewBook book, boolean complete) {
        var offer = new CrewRound.Offer(UUID.randomUUID(), "minecraft:fletcher", STICK, 0, 32, 0, 12);
        var round = book.begin(offer, 100);
        assert round.reserve(32, 0, 0, null);
        if (!complete) return book.close(round, CrewRound.End.CANCELLED);
        assert round.sale(32, 0, 32, 1) && round.collected(0, 1) && round.delivered(0, 1, 0);
        return book.close(round, CrewRound.End.COMPLETE);
    }

    private static void crew() {
        var b = shop();
        var team = new CrewBook();
        var old = handoff(team, true);
        var s = new StoryBook();
        assert s.start(b) && s.choose(b, Route.CREW, old);
        assert !s.check(b, old, false) && s.retry();
        assert !s.check(b, handoff(team, false), false) && s.retry();
        assert s.pause(b, team.find(0));
        var paused = handoff(team, true);
        assert s.resume(b, paused) && !s.check(b, paused, false) && s.retry();
        var fresh = handoff(team, true);
        assert s.check(b, fresh, false);
        s = reload(s);
        assert s.act == Act.HOME && s.work == fresh.id() && s.work > b.serial;
        inspect(b);
        assert s.check(b, null, true) && reload(s).act == Act.DONE;
    }

    // Feed the same per-tick observations as FactoryChallengeTest through the real sprint and score book.
    private static FactoryChallengeRound cold(StoryBook s, long start) {
        var round = new FactoryChallengeRound(Subject.SPRINT, start);
        round.furnace(start, new Furnace(3, 0, false, false, false, true, 0, 7));
        assert round.step == Step.LIGHT;
        s.beginKiln(round);
        return round;
    }

    private static void burn(FactoryChallengeRound round, int delay, int from, int through) {
        for (int tick = from; tick <= through; tick++) {
            int cooked = Math.max(0, tick - delay);
            int made = cooked / 200;
            round.furnace(round.start + tick, new Furnace(3 - made, made, false,
                    cooked > 0, false, true, cooked % 200, 7 + made));
        }
        assert round.step != Step.INVALID;
    }

    private static void kiln() {
        var b = shop();
        var s = new StoryBook();
        var factory = new FactoryChallengeBook();
        assert s.start(b);
        var old = cold(s, 0);
        burn(old, 20, 1, 620);
        factory.finish(old, 620);
        assert factory.sprint == 620 && s.choose(b, Route.KILN, null);
        assert !s.finishKiln(old, factory.last) && !s.check(b, null, false) && s.retry();

        var round = cold(s, 620); // A new start can share the tick of the choice and the previous finish.
        burn(round, 40, 1, 440);
        assert round.made == 2 && !s.finishKiln(round, factory.last);
        assert !s.check(b, null, false) && s.failure == Failure.EMPTY && s.retry() && s.watching(round);
        burn(round, 40, 441, 640);
        factory.finish(round, round.start + 640);
        assert round.step == Step.DONE && factory.sprint == 620 && factory.last.ticks() == 640;
        assert s.finishKiln(round, factory.last) && s.evidence(b, null) == 640;
        assert s.work == 0 && b.serial == 0 && Story.describe(s, b).contains("32.00 秒");
        var result = (TranslatableContents)StoryPage.kilnResult(s).getContents();
        assert result.getKey().equals("craftai.command.story.kiln.result") && result.getArgs()[0].equals("32.00");
        var mail = ((Component)result.getArgs()[1]).getStyle().getClickEvent();
        assert mail.getAction() == ClickEvent.Action.SUGGEST_COMMAND && mail.getValue().equals("/ourscraft story check");
        var notice = StoryPage.kilnNotice(s);
        var score = (TranslatableContents)notice.getContents();
        assert score.getKey().equals(result.getKey()) && score.getArgs()[0].equals("32.00");
        var hint = (Component)score.getArgs()[1];
        assert notice.getStyle().getClickEvent() == null && hint.getStyle().getClickEvent() == null;
        var path = (TranslatableContents)hint.getContents();
        assert path.getKey().equals("craftai.journal.action.lights_key");
        assert path.getArgs()[0].equals(Component.keybind("key.craftai.journal"));

        var faster = cold(s, 1400);
        burn(faster, 0, 1, 600);
        factory.finish(faster, 2000);
        assert factory.sprint == 600 && !s.finishKiln(faster, factory.last);
        assert s.pause(b, null);
        s = reload(s);
        assert s.resume(b, null) && s.evidence(b, null) == 640 && s.check(b, null, false);
        s = reload(s);
        assert s.act == Act.HOME && s.work == 0 && s.evidence(b, null) == 0;
        assert Story.describe(s, b).contains("32.00 秒") && !s.check(b, null, true);
        inspect(b);
        assert s.retry() && s.check(b, null, true);
        s = reload(s);
        assert s.act == Act.DONE && s.inspection == 1 && Story.describe(s, null).contains("32.00 秒");
        assert s.start(b) && s.choose(b, Route.KILN, null) && s.evidence(b, null) == 0;
        assert !s.save(new CompoundTag(), null).contains("kilnTicks");
    }

    private static void kilnBoundaries() {
        var b = shop();
        var s = new StoryBook();
        var factory = new FactoryChallengeBook();
        assert s.start(b);
        var early = cold(s, 10);
        assert s.choose(b, Route.KILN, null);
        burn(early, 20, 1, 620);
        factory.finish(early, 630);
        assert !s.finishKiln(early, factory.last); // Finished after selection, but started before.

        var stock = new FactoryChallengeRound(Subject.STOCK, 700);
        stock.stock(700, 6);
        s.beginKiln(stock);
        for (int i = 705; i <= 725; i += 5) stock.stock(i, 3);
        stock.stock(730, 6);
        factory.finish(stock, 730);
        assert stock.step == Step.DONE && !s.finishKiln(stock, factory.last);

        var crossed = cold(s, 800);
        assert s.pause(b, null) && !s.watching(crossed);
        assert s.resume(b, null);
        burn(crossed, 20, 1, 620);
        factory.finish(crossed, 1420);
        assert !s.finishKiln(crossed, factory.last);
        assert s.pause(b, null);
        var paused = cold(s, 1500);
        assert s.resume(b, null) && !s.watching(paused);
        var abandoned = cold(s, 1500);
        assert s.choose(b, Route.TRADE, null) && s.choose(b, Route.KILN, null);
        assert !s.watching(abandoned);
        var unfinished = cold(s, 1500);
        s = reload(s);
        assert !s.watching(unfinished);
        var replacement = cold(s, 1500);
        assert !s.watching(abandoned) && s.watching(replacement) && s.evidence(b, null) == 0;
        burn(replacement, 20, 1, 620);
        factory.finish(replacement, 2120);
        assert s.finishKiln(replacement, factory.last); // A tie with the historical best also counts.
        assert s.choose(b, Route.TRADE, null) && s.choose(b, Route.KILN, null);
        assert !s.finishKiln(replacement, factory.last) && s.evidence(b, null) == 0;
        var malformed = s.save(new CompoundTag(), null);
        malformed.putInt("kilnTicks", 599);
        assert StoryBook.load(malformed, null).act == Act.UNREADABLE;
    }
}
