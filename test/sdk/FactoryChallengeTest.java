package longlong.worksite;

import longlong.worksite.FactoryChallengeRound.Chamber;
import longlong.worksite.FactoryChallengeRound.Furnace;
import longlong.worksite.FactoryChallengeRound.Step;
import longlong.worksite.FactoryChallengeRound.Subject;
import net.minecraft.nbt.CompoundTag;

/** Evidence sequences only: these tests do not claim a live machine or player. */
public final class FactoryChallengeTest {
    public static void main(String[] ignored) {
        assert Subject.JAM.next(false) == Subject.STOCK && Subject.JAM.next(true) == Subject.POWER;
        assert Subject.POWER.next(true) == Subject.ENERGY && Subject.ENERGY.next(true) == Subject.STOCK;
        stock();
        jam();
        var book = new FactoryChallengeBook();
        sprint(book);
        power();
        bufferedOutage();
        energy(book);
        var saved = book.save(new CompoundTag(), null);
        var loaded = FactoryChallengeBook.load(saved, null);
        assert loaded.last == null && loaded.sprint == 620 && loaded.energy == 200;
        assert new FactoryChallengeBook().sprint == 0;
        System.out.println("PASS factory: stock, obstruction, cook receipts, outages, metering and personal bests");
    }

    private static void stock() {
        var round = new FactoryChallengeRound(Subject.STOCK, 100);
        round.stock(100, 6);
        var progress = FactoryChallenge.liveSummary(round, 100);
        assert progress.contains("6块圆石") && progress.contains("120秒") && progress.contains("取消本轮")
                && !progress.contains("/craftai") && !progress.contains("/ourscraft");
        assert !round.due(104) && round.due(105);
        round.stock(105, 3);
        round.stock(110, 6);
        assert round.step == Step.TAKE;
        for (int t = 115; t <= 135; t += 5) round.stock(t, 3);
        assert round.step == Step.REFILL;
        round.stock(140, 6);
        assert round.step == Step.DONE && round.made == 0;
        assert round.expired(139) && !round.expired(2500) && round.expired(2501);
        var wrong = new FactoryChallengeRound(Subject.STOCK, 0);
        wrong.stock(0, 3);
        assert wrong.step == Step.INVALID;
    }

    private static Furnace firing(int input, int stone, int progress, int used) {
        return new Furnace(input, stone, false, true, false, true, progress, used);
    }

    private static void jam() {
        var round = new FactoryChallengeRound(Subject.JAM, 0);
        round.furnace(0, new Furnace(0, 0, true, false, false, true, 0, 2));
        for (int t = 1; t <= 30; t++) round.furnace(t, new Furnace(1, 0, true, false, false, true, 0, 2));
        assert round.step == Step.BLOCK; // Starved of fuel too.
        for (int t = 31; t <= 51; t++) round.furnace(t, new Furnace(1, 0, true, false, true, false, 0, 2));
        assert round.step == Step.CLEAR;
        for (int i = 1; i < 200; i++) round.furnace(51 + i, firing(1, 0, i, 0));
        assert round.step == Step.COOK && round.made == 0; // XP cleared the old counts. Still no output.
        round.furnace(251, firing(0, 1, 0, 1));
        assert round.step == Step.DONE && round.made == 1;
        var early = new FactoryChallengeRound(Subject.JAM, 0);
        early.furnace(0, new Furnace(0, 0, true, true, false, true, 0, 0));
        early.furnace(1, firing(1, 0, 1, 0));
        assert early.step == Step.INVALID;
    }

    private static void sprint(FactoryChallengeBook book) {
        var prepared = new Furnace(3, 0, false, false, false, true, 0, 4);
        for (int delay : new int[]{60, 20, 40}) {
            var race = new FactoryChallengeRound(Subject.SPRINT, 0);
            for (int t = 0; t <= delay; t++) race.furnace(t, prepared);
            assert race.step == Step.LIGHT && race.secondsLeft(0) == 45;
            for (int i = 1; i <= 600; i++) {
                int count = i / 200;
                race.furnace(delay + i, firing(3 - count, count, i % 200, 4 + count));
                assert race.made == count;
            }
            assert race.step == Step.DONE;
            book.finish(race, delay + 600);
        }
        assert book.sprint == 620;
        for (var fake : new Furnace[]{firing(2, 1, 0, 4), firing(3, 1, 0, 5), firing(2, 0, 0, 5),
                firing(2, -1, 0, 5), firing(2, 1, 0, 6)}) {
            var race = new FactoryChallengeRound(Subject.SPRINT, 0);
            race.furnace(0, prepared);
            for (int i = 1; i < 200; i++) race.furnace(i, firing(3, 0, i, 4));
            race.furnace(200, fake);
            assert race.step == Step.INVALID && race.made == 0;
        }
        var jump = new FactoryChallengeRound(Subject.SPRINT, 0);
        jump.furnace(0, prepared);
        jump.furnace(200, firing(2, 1, 0, 5));
        assert jump.step == Step.INVALID;
    }

    private static void power() {
        var round = new FactoryChallengeRound(Subject.POWER, 0);
        round.chamber(0, new Chamber(2, 0, 10, 100, 100, 10));
        round.chamber(5, new Chamber(2, 0, 15, 100, 50, 10));
        assert round.step == Step.CUT;
        round.chamber(10, new Chamber(2, 0, 20, 100, 0, 10));
        round.chamber(15, new Chamber(2, 0, 20, 100, 100, 10));
        assert round.step == Step.CUT; // A brief low reading is not a stall.
        for (int t = 20; t <= 40; t += 5) round.chamber(t, new Chamber(2, 0, 20, 100, 0, 10));
        assert round.step == Step.RESTART;
        round.chamber(45, new Chamber(2, 0, 20, 100, 80, 10));
        assert round.step == Step.RESTART;
        round.chamber(50, new Chamber(2, 0, 25, 100, 80, 10));
        assert round.step == Step.DONE && round.made == 0 && round.energy == 0;
    }

    // Default unupgraded chamber: removing the third redstone still leaves two whole
    // batches of buffered power. Neither rollover is evidence of a restart.
    private static void bufferedOutage() {
        var round = new FactoryChallengeRound(Subject.POWER, 20);
        for (int tick = 20; tick <= 400; tick += 5) {
            int batches = tick / 200;
            round.chamber(tick, new Chamber(3 - batches, 2 * batches, tick % 200, 200, 20_000 - 50L * tick, 50));
            assert round.step == (tick == 20 ? Step.WARM : Step.CUT);
        }
        for (int tick = 405; tick <= 425; tick += 5)
            round.chamber(tick, new Chamber(1, 4, 0, 200, 0, 50));
        assert round.step == Step.RESTART;
        round.chamber(430, new Chamber(1, 4, 5, 200, 9_750, 50));
        assert round.step == Step.DONE && round.made == 0;
    }

    private static void energy(FactoryChallengeBook book) {
        var old = new FactoryChallengeRound(Subject.ENERGY, 0);
        old.chamber(0, new Chamber(0, 6, 0, 200, 10_000, 50));
        assert old.step == Step.INVALID;
        var exact = new FactoryChallengeRound(Subject.ENERGY, 0);
        exact.chamber(0, new Chamber(0, 0, 0, 200, 10_000, 50));
        for (int tick = 5; tick < 200; tick += 5)
            exact.chamber(tick, new Chamber(1, 0, tick, 200, 10_000 - 50L * tick, 50));
        exact.chamber(200, new Chamber(0, 2, 0, 200, 0, 50));
        assert exact.step == Step.DONE && exact.energy == 10_000 && exact.made == 2;
        book.finish(exact, 200);
        assert book.energy == 10_000;

        var base = new Chamber(0, 0, 0, 20, 400, 10);
        var metered = new FactoryChallengeRound(Subject.ENERGY, 100);
        metered.chamber(100, base);
        for (int i = 3; i < 20; i += 5)
            metered.chamber(102 + i, new Chamber(1, 0, i, 20, 400 - 10 * i, 10));
        assert metered.step == Step.METER && metered.made == 0;
        metered.chamber(125, new Chamber(0, 2, 0, 20, 200, 10));
        assert metered.step == Step.DONE && metered.energy == 200 && metered.made == 2;
        book.finish(metered, 125);
        for (var wrong : new Chamber[]{new Chamber(0, 2, 0, 20, 200, 10),
                new Chamber(1, 0, 5, 20, 351, 10), new Chamber(1, 0, 5, 20, 350, 9),
                new Chamber(1, 0, 5, 20, -1, 10), new Chamber(1, 0, 5, 21, 350, 10)}) {
            var round = new FactoryChallengeRound(Subject.ENERGY, 0);
            round.chamber(0, base);
            round.chamber(5, wrong);
            assert round.step == Step.INVALID && round.energy == 0;
        }
    }
}
