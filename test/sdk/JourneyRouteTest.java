package longlong.worksite;

import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import static longlong.worksite.JourneyBook.*;
import static longlong.worksite.JourneyRoute.*;

public final class JourneyRouteTest {
    private static final UUID OWNER = new UUID(0, 11);
    private static final String DIM = "minecraft:overworld";
    private static final Scene START = dry(0, 64);

    private static Scene dry(int x, int y) {
        return new Scene(new Pos(DIM, x, y, 0), "minecraft:plains", "minecraft:stone", Light.DAY, false);
    }

    public static void main(String[] args) {
        assert Light.at(12000, false) == Light.DUSK && Light.at(13000, false) == Light.NIGHT;
        assert Light.at(23999, false) == Light.DAWN && Light.at(24000, false) == Light.DAY;
        assert Light.at(18000, true) == Light.FIXED;
        assert Theme.HIGH.next() == Theme.WATER && Theme.WATER.next() == Theme.EDGE && Theme.EDGE.next() == Theme.HIGH;
        var book = new JourneyBook(OWNER, DIM);
        var route = new JourneyRoute(Theme.HIGH, START);
        var first = dry(8, 64);
        var slope = dry(14, 70);
        var peak = dry(16, 72);
        var foreign = new Scene(new Pos("minecraft:the_nether", 0, 64, 0),
                "minecraft:nether_wastes", "minecraft:netherrack", Light.FIXED, false);
        assert !route.turn(START.pos()) && !book.complete(route, START) && !book.isDirty();
        assert route.record(dry(5, 64), true) == Step.NONE && route.record(dry(7, 64), false) == Step.NONE;
        assert route.record(first, false) == Step.FOOTPRINT && route.record(first, true) == Step.NONE;
        assert route.record(slope, false) == Step.FOOTPRINT && route.match() == 0;
        // The first actual match is worth keeping even just before the next 8-block interval.
        assert route.record(peak, false) == Step.FIRST_MATCH && route.match() == 3;
        assert !book.complete(route, START) && !route.turn(foreign.pos()) && route.turn(peak.pos());
        assert !route.turn(peak.pos()) && route.record(dry(32, 72), false) == Step.NONE;
        assert route.landmark().equals(first) && peak.pos().bearing(route.target()).equals("west");
        assert !route.advance(peak.pos()) && route.advance(first.pos()) && route.target().equals(START.pos());
        assert route.landmark().equals(START);
        assert !book.complete(route, dry(0, 68)) && !book.complete(route, foreign) && book.journal() == null;
        assert route.advance(START.pos()) && !route.advance(START.pos());
        var home = new Scene(START.pos(), START.biome(), START.block(), Light.DUSK, false);
        assert book.complete(route, home) && book.size() == 0;
        var saved = book.journal();
        assert saved.stops().equals(List.of(first, slope, peak)) && saved.home().equals(home);
        assert saved.firstMatch() == 3 && saved.farthest() == 18 && saved.stop(4) == null;
        assert book.confirm(new Draft("不是这站", peak, 0, 1), START.pos()) == 0;
        assert book.confirm(new Draft("跨维度", peak, 0, 3), foreign.pos()) == 0;
        var kept = new Draft("最后一级石阶", saved.stop(3), 0, 3);
        assert book.check(kept, START.pos()) == null && book.size() == 0;
        assert book.confirm(kept, START.pos()) == 1 && book.confirm(kept, START.pos()) == 0;
        var restored = JourneyBook.load(book.save(new CompoundTag(), null), OWNER, DIM);
        assert restored.journal().equals(saved) && restored.hunt(START.pos()).hint().equals(peak);
        assert !restored.page(1).at(START.pos()) && restored.page(1).at(peak.pos());
        assert !JourneyPlay.idleSummary(restored).contains("石阶");

        var wet = new Scene(dry(6, 64).pos(), "minecraft:river", "minecraft:sand", Light.DAY, true);
        assert new JourneyRoute(Theme.EDGE, START).record(wet, false) == Step.FIRST_MATCH;
        assert new JourneyRoute(Theme.WATER, START).record(wet, false) == Step.FIRST_MATCH;
        var waterTrail = new JourneyRoute(Theme.WATER, START);
        assert waterTrail.record(wet, false) == Step.FIRST_MATCH;
        assert waterTrail.record(slope, false) == Step.BORDER && waterTrail.turn(slope.pos());
        assert waterTrail.landmark().equals(wet) && waterTrail.advance(wet.pos()) && waterTrail.landmark().equals(START);
        var missed = new JourneyRoute(Theme.WATER, START);
        assert missed.record(dry(6, 64), true) == Step.FOOTPRINT && missed.turn(dry(6, 64).pos());
        assert !restored.complete(missed, dry(4, 64)) && restored.journal().equals(saved);
        assert restored.complete(missed, START) && restored.journal().firstMatch() == 0;
        assert restored.page(1).original().equals(peak);

        var capped = new JourneyRoute(Theme.EDGE, START);
        assert capped.record(foreign, true) == Step.GAP && capped.record(dry(33, 64), false) == Step.GAP;
        assert capped.size() == 0 && !capped.returning();
        for (int i = 1; i <= LIMIT; i++) assert capped.record(dry(i * 8, 64), false) == Step.FOOTPRINT;
        assert capped.size() == LIMIT && capped.returning() && capped.next() == LIMIT - 1;
        assert capped.record(dry(200, 64), true) == Step.NONE;
        for (int i = LIMIT - 1; i >= 0; i--) {
            assert capped.target().equals(dry(i * 8, 64).pos());
            assert capped.advance(capped.target());
        }
        assert capped.finish(START).stops().size() == LIMIT;
        System.out.println("PASS Journey: 3 themes, gap/limit, reverse breadcrumbs, real return check, journal and confirmed stop");
    }
}
