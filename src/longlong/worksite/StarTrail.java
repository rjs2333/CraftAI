package longlong.worksite;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Predicate;
import longlong.worksite.StarBook.Data;
import longlong.worksite.StarBook.Trip;
import longlong.worksite.StarDeck.Card;
import longlong.worksite.StarDeck.Goal;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.Level;

/** Recommendations, proposals and player choices all converge on the same event trail. */
final class StarTrail {
    static final Map<String, Card> DECK = deck();
    static final Map<String, Goal> ENDINGS = endings();

    private static Map<String, Card> deck() {
        var all = new LinkedHashMap<String, Card>();
        for (var theme : StarDeck.THEMES) {
            var b = new StarDeck.Builder(theme);
            switch (theme) {
                case "shop" -> StarTown.shop(b);
                case "wish" -> StarTown.wish(b);
                case "relay" -> StarCrafts.relay(b);
                case "skill" -> StarCrafts.skill(b);
                case "hunt" -> StarVoyages.hunt(b);
                case "trip" -> StarVoyages.trip(b);
                case "factory" -> StarIndustry.factory(b);
                case "cross" -> StarIndustry.cross(b);
                default -> throw new IllegalStateException(theme);
            }
            all.putAll(b.cards);
        }
        return Collections.unmodifiableMap(all);
    }

    private static Map<String, Goal> endings() {
        var all = new LinkedHashMap<String, Goal>();
        for (String key : List.of("photo", "return", "eat", "fish", "sapling", "sleep", "dawn", "boat", "sunset"))
            all.put(key, Goal.parse(key));
        return Collections.unmodifiableMap(all);
    }

    static Card card(Data data, String id) {
        var preset = DECK.get(id);
        if (preset != null) return preset;
        var draft = data.drafts.get(id);
        return draft == null ? null : new Card(id, "ink", false, List.of(), List.of(draft.goal()));
    }

    static List<Goal> steps(Data data, Trip trip) {
        var card = card(data, trip.id);
        return card == null ? List.of() : card.withEnding(ENDINGS.get(trip.ending));
    }

    static boolean ending(Card card, String id, StarProgress progress) {
        return ending(card, id, progress::fact);
    }

    static boolean ending(Card card, String id, Predicate<String> fact) {
        if (id.isEmpty()) return true;
        var goal = ENDINGS.get(id);
        if (goal == null || card.goals().stream().anyMatch(g -> g.kind().equals(id))) return false;
        return switch (id) {
            case "sleep", "dawn", "sunset" -> fact.test("overworld");
            case "fish" -> fact.test("has/minecraft:fishing_rod") || fact.test("iron");
            case "boat" -> fact.test("wood") || fact.test("table");
            default -> true;
        };
    }

    static boolean eligible(Data data, Card card, StarProgress progress) {
        if (card == null || data.declined.contains(card.id()) || data.resting.containsKey(card.id())
                || data.trip != null && data.trip.id.equals(card.id())) return false;
        if (card.theme().equals("ink") && (StarSerial.anotherHeld(data, card.id())
                || data.history.stream().anyMatch(row -> row.id().equals(card.id())))) return false;
        if (!card.visible(progress::fact) || !card.goals().stream().allMatch(progress::supports)) return false;
        return card.goals().stream().noneMatch(progress::alreadyDone);
    }

    static List<Card> options(Data data, StarProgress progress) {
        var cards = new ArrayList<Card>();
        for (var id : data.drafts.keySet()) {
            var card = card(data, id);
            if (eligible(data, card, progress)) cards.add(card);
        }
        for (var card : DECK.values()) if (eligible(data, card, progress)) cards.add(card);
        return List.copyOf(cards);
    }

    static List<String> draw(ServerPlayer p, StarBook book, List<Card> choices, boolean refresh) {
        var data = book.data;
        long now = p.level().getGameTime();
        var ready = choices.stream().filter(c -> data.later.getOrDefault(c.id(), 0L) <= now).toList();
        var visible = ready.stream().map(Card::id).toList();
        if (!refresh && !data.hand.isEmpty() && visible.containsAll(data.hand)) return List.copyOf(data.hand);
        var recent = data.history.reversed().stream().limit(6).map(StarBook.Finish::id).toList();
        long seed = p.serverLevel().getSeed() ^ p.getUUID().getLeastSignificantBits() ^ (long)data.shuffle * 0x9E3779B9L;
        var results = StarDeck.pick(ready, data.mood, data.favourite, recent, Set.copyOf(data.hand), new Random(seed));
        var hand = results.stream().map(Card::id).toList();
        if (!hand.equals(data.hand) || refresh) {
            data.hand = hand;
            data.shuffle++;
            book.changed();
        }
        return hand;
    }

    static boolean accept(ServerPlayer p, StarBook b, String id, String ending, StarProgress progress) {
        var data = b.data;
        var card = card(data, id);
        if (data.trip != null || !eligible(data, card, progress) || !ending(card, ending, progress)) return false;
        var trip = new Trip(id, ending, StarBook.Site.here(p), p.level().getGameTime());
        if (teamRoute(card)) trip.team = progress.quests.team();
        data.trip = trip;
        data.hand = List.of();
        data.later.remove(id);
        reset(p, trip, card.goals().getFirst());
        b.changed();
        return true;
    }

    private static boolean teamRoute(Card card) {
        return card.goals().stream().anyMatch(g -> g.kind().equals("quest") ||
                Set.of("materials", "star_forged", "carry_star", "steel").contains(g.kind()) ||
                Set.of(StarProgress.STAR_ITEM, StarProgress.STEEL_ITEM, StarProgress.INJECTOR).contains(g.target()))
                || card.needs().stream().anyMatch(n -> n.contains("quest/") || Set.of("raw", "osmium", "infuser",
                        "steel", "star", "prepared", "altar", "graduation").contains(n));
    }

    static boolean current(ServerPlayer p, Data data, Trip trip, StarProgress progress) {
        var card = card(data, trip.id);
        if (card == null) return false;
        if (trip.team != null && !trip.team.equals(progress.quests.team())) return false;
        var steps = steps(data, trip);
        if (trip.step >= steps.size()) return false;
        var current = steps.get(trip.step);
        if (trip.paused && current.matches("shop", "opening") && progress.fact("sale")) return false;
        if (current.kind().equals("wish") && !progress.fact("wish/" + current.target())) return false;
        if (teamRoute(card) && !card.needs().stream().filter(n -> n.contains("quest/") || Set.of("raw",
                "osmium", "infuser", "steel", "star", "altar", "graduation", "prepared").contains(n))
                .allMatch(n -> switch (n) {
                    case "prepared" -> progress.fact("altar"); // resources may be inside the altar now
                    case "graduation" -> progress.fact("star"); // the star can travel in a pack
                    default -> new Card("", "", false, List.of(n), List.of()).visible(progress::fact);
                })) return false;
        return progress.supports(steps.get(trip.step));
    }

    private static void reset(ServerPlayer p, Trip trip, Goal goal) {
        trip.count = 0;
        trip.baseline = goal.kind().equals("obtain") ? StarProgress.amount(p, goal.target()) : 0;
    }

    /** The exam belongs to this act. A previous lesson cannot turn one batch into both steps. */
    static void batch(ServerPlayer p, StarBook b, StarBook.Lesson result, StarBook.Site place,
                      String front, boolean repeated) {
        var trip = b.data.trip;
        if (trip == null || trip.paused) return;
        var path = steps(b.data, trip);
        if (trip.step >= path.size()) return;
        int before = trip.step;
        var goal = path.get(before);
        if (goal.matches("machine", result.block())) {
            event(p, b, "machine", result.block(), 1);
            if (b.data.trip == trip && trip.step > before && path.get(trip.step).matches("master", result.block()))
                trip.firstBatch = new StarBook.Exercise(result.recipe(), result.signature(), place, front);
        } else if (goal.matches("master", result.block())) {
            var first = trip.firstBatch;
            boolean passed = first == null ? before == 0 && repeated
                    : first.recipe().equals(result.recipe()) && first.signature().equals(result.signature())
                    && !place.equals(first.at()) && !front.equals(first.facing());
            if (passed) event(p, b, "master", result.block(), 1);
        }
    }

    static void event(ServerPlayer p, StarBook b, String event, String value, int count) {
        var trip = b.data.trip;
        if (trip == null || trip.paused) return;
        var path = steps(b.data, trip);
        if (trip.step >= path.size()) return;
        var goal = path.get(trip.step);
        if (!goal.matches(event, value)) return;
        if (!event.equals("wish") && !current(p, b.data, trip, new StarProgress(p, b.data))) return;
        trip.count = (int)Math.min((long)goal.count(), (long)trip.count + count);
        if (trip.count == goal.count()) {
            if (++trip.step == path.size()) {
                var story = StoryBook.get(p, false);
                if (story != null && story.act == StoryBook.Act.DONE) b.data.number = Math.max(3, b.data.number);
                var receipt = new StarBook.Finish(++b.data.number, trip.id, trip.ending, StarBook.day(p), StarBook.Site.here(p));
                b.data.history.add(receipt);
                b.data.trip = null;
                StarSerial.advance(b.data, receipt.id());
                b.data.hand = List.of();
                if (canSpeak(p, b)) p.displayClientMessage(StarJournal.text("finished", receipt.number(),
                        StarJournal.title(b.data, trip.id)), true);
            } else {
                reset(p, trip, path.get(trip.step));
            }
        }
        b.changed();
    }

    static void observe(ServerPlayer p, StarBook b) {
        var trip = b.data.trip;
        var steps = steps(b.data, trip);
        if (trip.step >= steps.size()) return;
        var goal = steps.get(trip.step);
        if (!trip.away && !trip.start.near(p, 32)) {
            trip.away = true;
            b.changed();
        }
        long time = p.level().getDayTime() % 24000;
        int result = switch (goal.kind()) {
            case "obtain", "hold" -> Math.max(0, StarProgress.amount(p, goal.target()) - trip.baseline);
            case "return" -> trip.away && trip.start.near(p, 6) ? 1 : 0;
            case "carry_star" -> trip.away && trip.start.near(p, 6)
                    && StarProgress.amount(p, StarProgress.STAR_ITEM) > 0 ? 1 : 0;
            case "boat" -> p.getVehicle() instanceof Boat ? 1 : 0;
            case "sleep" -> p.isSleeping() ? 1 : 0;
            case "dawn" -> p.level().dimension() == Level.OVERWORLD && time < 1100 && p.level().canSeeSky(p.blockPosition()) ? 1 : 0;
            case "sunset" -> p.level().dimension() == Level.OVERWORLD && time >= 12000 && time <= 13400
                    && p.level().canSeeSky(p.blockPosition()) ? 1 : 0;
            case "quest", "materials" -> p.tickCount % 20 < 10 && settled(p, b, trip, goal) ? 1 : 0;
            default -> 0;
        };
        if (goal.kind().equals("hold") || goal.kind().equals("obtain")) {
            if (goal.count() > result) {
                if (trip.count != result) { trip.count = result; b.changed(); }
                return;
            }
            result = goal.count() - trip.count;
        }
        if (result > 0) {
            // A "return → carry_star" pair is one journey. A standalone custom act still needs a trip out.
            if (goal.kind().equals("return") && trip.step + 1 < steps.size()
                    && steps.get(trip.step + 1).kind().equals("carry_star")) {
                if (StarProgress.amount(p, StarProgress.STAR_ITEM) == 0) return;
            } else if (goal.kind().equals("return") || goal.kind().equals("carry_star")) trip.away = false;
            event(p, b, goal.kind(), goal.target(), result);
        }
    }

    private static boolean settled(ServerPlayer p, StarBook b, Trip trip, Goal goal) {
        if (goal.kind().equals("materials")) return new StarProgress(p, b.data).fact("prepared");
        var quests = GrowthQuests.read(p, Set.of(goal.target()));
        var row = quests.entries().get(goal.target());
        return row != null && trip.team != null && trip.team.equals(quests.team()) && row.status().equals("done");
    }

    static boolean canSpeak(ServerPlayer p, StarBook b) {
        var tips = LookoutBook.find(p, false);
        return !b.data.silent && tips != null && tips.enabled && !tips.quiet && Lookout.readyServer == p.getServer()
                && !p.isSleeping() && p.hurtTime == 0 && !p.isUsingItem() && p.containerMenu == p.inventoryMenu;
    }

    private StarTrail() {}
}
