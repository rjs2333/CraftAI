package longlong.worksite;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import static longlong.worksite.JourneyRoute.*;
import static longlong.worksite.StarVoyages.*;

public final class StarVoyagesTest {
    private static final String WORLD = "minecraft:overworld";
    private static final UUID OWNER = new UUID(0, 12);
    private static final Scene START = site(0, 64, 0);

    private static Scene site(int x, int y, int z) {
        return new Scene(new Pos(WORLD, x, y, z), "minecraft:plains", "minecraft:stone", Light.DAY, false);
    }

    private static Scene wet(int x) {
        return new Scene(site(x, 64, 0).pos(), "minecraft:river", "minecraft:gravel", Light.DAY, true);
    }

    private static JourneyBook book() { return new JourneyBook(OWNER, WORLD); }

    private static int save(JourneyBook book, Scene site) {
        return book.confirm(new JourneyBook.Draft("路标", site, 0, 0), site.pos());
    }

    private static void cards() {
        var pages = new StarDeck.Builder("hunt");
        var trips = new StarDeck.Builder("trip");
        hunt(pages);
        trip(trips);
        var trails = new HashSet<List<StarDeck.Goal>>();
        var early = Set.of("overworld", "survival", "note_space");
        for (var deck : List.of(pages, trips)) {
            assert deck.cards.size() == 16;
            var first = deck.cards.values().stream().filter(c -> c.visible(early::contains)).toList();
            assert first.size() >= 4 && first.stream().anyMatch(StarDeck.Card::quiet)
                    && first.stream().anyMatch(c -> !c.quiet());
            for (var card : deck.cards.values()) {
                assert trails.add(card.goals()) : card.id();
                assert card.goals().stream().allMatch(g -> g.count() == 1);
            }
        }
        var nether = trips.cards.get("trip.nether");
        assert !nether.visible(early::contains) && nether.visible(Set.of("portal")::contains);
        assert !nether.visible(Set.of("portal", "nether")::contains);
        assert nether.goals().equals(List.of(StarDeck.Goal.parse("visit/minecraft:the_nether")));
        assert !trips.cards.get("trip.ember").visible(early::contains);
        assert !pages.cards.get("hunt.mail").visible(Set.of("memory")::contains);
        assert pages.cards.get("hunt.ink").goals().getFirst().matches("note", "water");
        assert !pages.cards.get("hunt.ripple").goals().getFirst().matches("note", "");
    }

    private static void memories() {
        var b = book();
        assert ready((JourneyBook)null, "note_space") && !ready(b, "unsealed") && !ready(b, "keepsake");
        assert save(b, START) == 1 && ready(b, "unsealed");
        assert loft(b, site(12, 72, 0).pos()) && !loft(b, site(13, 72, 0).pos());
        assert !loft(b, site(0, 71, 0).pos());
        var far = site(32, 64, 0).pos();
        var here = START.pos();
        var h = b.hunt(far);
        assert h.coordinates() == null && !h.revealed();
        assert finds(h, site(11, 64, 0).pos(), here, START, null).isEmpty();
        assert finds(h, far, site(4, 64, 0).pos(), START, null).isEmpty();
        assert finds(h, far, here, START, null).equals(List.of("blind", "blank", "far", "exact"));
        h.hint();
        assert finds(h, site(12, 64, 0).pos(), here, START, null).equals(List.of("bearing", "blank", "exact"));
        assert h.coordinates().equals(here) && h.revealed();
        var night = new Scene(site(3, 64, 0).pos(), START.biome(), "minecraft:dirt", Light.NIGHT, false);
        assert finds(h, far, night.pos(), night, null).equals(List.of("pin", "blank", "far", "light", "ground"));

        assert b.seal(1, "信", here, 0) && !ready(b, "unsealed");
        var moved = site(8, 64, 0);
        assert b.confirm(new JourneyBook.Draft("路标", moved, 1, 0), moved.pos()) == 1;
        assert finds(b.hunt(far), far, moved.pos(), moved, null).equals(List.of("blind", "mail", "moved", "exact"));
        assert save(b, START) == 2;
        var skip = new JourneyBook.Hunt(b.pages());
        skip.hint();
        assert skip.coordinates() != null && skip.skip(far) && !skip.hinted() && !skip.revealed();
        assert finds(skip, far, here, START, null).contains("blind");
        for (int i = 2; i < JourneyBook.MAX; i++) assert save(b, site(8 * i, 64, 0)) == i + 1;
        assert !ready(b, "note_space") && ready(b, "unsealed");
        var foreign = JourneyBook.load(b.save(new CompoundTag(), null), new UUID(0, 99), WORLD);
        assert !ready(foreign, "note_space") && !ready(foreign, "unsealed") && !ready(foreign, "keepsake");
    }

    private static List<String> finish(JourneyBook book, Theme theme, Scene start, Scene end, Scene... stops) {
        var previous = book.journal();
        var route = new JourneyRoute(theme, start);
        for (var stop : stops) {
            var step = route.record(stop, true);
            assert step != Step.NONE && step != Step.GAP;
        }
        assert route.turn(route.last().pos()) && book.complete(route, end);
        return home(book, previous);
    }

    private static void itineraries() {
        var b = book();
        var east = site(8, 64, 0);
        var west = site(-8, 64, 0);
        var north = site(0, 64, -8);
        var south = site(0, 64, 8);
        assert finish(b, Theme.WATER, START, START, east).equals(List.of("home"));
        assert ready(b, "keepsake");
        assert save(b, site(2, 64, 0)) == 1 && !ready(b, "keepsake"); // Exactly six blocks from a page.
        assert finish(b, Theme.EDGE, east, east, START).containsAll(List.of("relay", "memory"));
        assert !finish(b, Theme.HIGH, east, east, west).contains("relay");
        var peak = new Scene(site(0, 72, 0).pos(), "minecraft:forest", "minecraft:crafting_table", Light.DAY, false);
        var dusk = new Scene(START.pos(), START.biome(), START.block(), Light.DUSK, false);
        var climb = finish(book(), Theme.HIGH, START, dusk, peak);
        assert climb.containsAll(List.of("home", "high", "dusk", "ridge", "table")) && !climb.contains("edge");
        var low = site(0, 56, 0);
        assert finish(book(), Theme.HIGH, START, START, low, east).contains("valley");
        assert !finish(book(), Theme.HIGH, START, START, east, low).contains("valley");
        assert finish(book(), Theme.EDGE, START, START, east, south, west, north).contains("rose");
        assert !finish(book(), Theme.EDGE, START, START, east, south, west, east).contains("rose");
        var halfway = site(32, 64, 0);
        var far = site(64, 64, 0);
        assert finish(book(), Theme.HIGH, START, START, halfway, far).contains("range");
        assert !finish(book(), Theme.HIGH, START, site(1, 64, 0), halfway, far).contains("range");
        assert !finish(book(), Theme.HIGH, START, START, halfway, site(63, 65, 0)).contains("range");
        var nether = new Scene(new Pos("minecraft:the_nether", 0, 64, 0), "minecraft:nether_wastes",
                "minecraft:netherrack", Light.FIXED, false);
        var stop = new Scene(new Pos("minecraft:the_nether", 8, 64, 0), nether.biome(), nether.block(), Light.FIXED, false);
        assert finish(new JourneyBook(OWNER, nether.pos().dimension()), Theme.HIGH, nether, nether, stop)
                .equals(List.of("home", "ember"));
    }

    private static void crossing() {
        var b = book();
        var middle = wet(8);
        var shore = site(16, 64, 0);
        assert finish(b, Theme.WATER, START, START, middle, shore).containsAll(List.of("water", "ford"));
        assert ready(b, "keepsake");
        assert b.confirm(new JourneyBook.Draft("渡口", middle, 0, 1), START.pos()) == 1;
        var from = site(-8, 64, 0).pos();
        assert finds(b.hunt(from), from, middle.pos(), middle, b.journal()).contains("logged");
        assert !finish(b, Theme.EDGE, START, START, middle, site(-8, 64, 0)).contains("ford");
        assert !finish(b, Theme.EDGE, START, START, middle, site(15, 64, 0)).contains("ford");
        assert finish(b, Theme.EDGE, START, START, middle).contains("edge");
        assert !finish(b, Theme.EDGE, START, START, middle).contains("water");
    }

    public static void main(String[] args) {
        cards();
        memories();
        itineraries();
        crossing();
        System.out.println("PASS StarVoyages: 32 trails, early moods, page capacity, hints, arrivals and round trips");
    }
}
