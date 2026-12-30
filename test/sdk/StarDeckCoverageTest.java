package longlong.worksite;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import longlong.worksite.StarDeck.Card;
import longlong.worksite.StarDeck.Goal;
import longlong.worksite.StarDeck.Mood;
import static longlong.worksite.SkillNotebookData.*;
import static longlong.worksite.StarTrail.DECK;
import static longlong.worksite.StarTrail.ENDINGS;

/** SDK audit of the shipped presets. Profiles supply facts, never cards, draws or accepted endings. */
public final class StarDeckCoverageTest {
    private static final String HOME = "minecraft:overworld";
    private static final List<String> THEMES = List.of("shop", "wish", "relay", "skill", "hunt", "trip", "factory", "cross");
    private static final Set<String> EXTRAS = Set.of("photo", "return", "eat", "fish", "sapling", "sleep", "dawn", "boat", "sunset");
    private static final StarBook.Site START = new StarBook.Site(HOME, 0);
    private static final int ROLLS = 16_000;

    public static void main(String[] args) {
        if (!StarDeckCoverageTest.class.desiredAssertionStatus()) throw new IllegalStateException("Run with -ea");
        int independent = catalogue();
        choices();
        coverage();
        smallPools();
        weights();
        assert independent == DECK.size() : "distinct base actions: " + independent + "/" + DECK.size();
        System.out.println("PASS StarDeckCoverage: production trails, facts, endings and draws");
    }

    private static int catalogue() {
        assert StarDeck.THEMES.equals(THEMES) && ENDINGS.keySet().equals(EXTRAS);
        ENDINGS.forEach((key, goal) -> { assert goal.equals(new Goal(key, "", 1)) : key; });
        var lengths = new TreeMap<Integer, Integer>();
        var amounts = new TreeMap<String, Integer>();
        var paths = new LinkedHashMap<List<Goal>, String>();
        for (String theme : THEMES) {
            var group = DECK.values().stream().filter(c -> c.theme().equals(theme)).toList();
            assert group.size() == 16 && group.stream().anyMatch(Card::quiet)
                    && group.stream().anyMatch(c -> !c.quiet()) : theme;
        }
        assert DECK.size() == 128;
        for (var entry : DECK.entrySet()) {
            var c = entry.getValue();
            assert entry.getKey().equals(c.id()) && c.id().startsWith(c.theme() + ".") : entry;
            var path = c.goals();
            assert !path.isEmpty() && path.size() <= 5 : c;
            String other = paths.put(path, c.id());
            assert other == null : other + " = " + c.id() + ": " + path;
            lengths.merge(path.size(), 1, Integer::sum);
            for (var g : path) {
                assert validTarget(g) : c.id() + ": " + g;
                assert g.count() > 0 && Goal.parse(g.key() + "*" + g.count()).equals(g) : g;
                assert g.matches(g.kind(), g.target()) && !g.matches("unknown", g.target()) : g;
                assert g.matches(g.kind(), "other") == g.target().isEmpty() : g;
                if (g.count() != 1) amounts.put(c.id() + ":" + g.key(), g.count());
            }
        }
        assert amounts.equals(Map.of("wish.planter:smelt/minecraft:brick", 3, "wish.library:hold/minecraft:diamond", 2,
                "wish.glow:obtain/minecraft:glowstone_dust", 4, "wish.birthday:hold/minecraft:milk_bucket", 3,
                "cross.loop:star_forged", 2, "cross.loop:hold/allthetweaks:atm_star", 2)) : amounts;
        expectTrail("shop.emerald", "shop/opening");
        expectTrail("shop.new_goods", "shop/new_goods");
        expectTrail("shop.shift", "shop/managed");
        expectTrail("factory.two", "machine/minecraft:furnace", "master/minecraft:furnace");
        expectTrail("cross.loop", "star_forged*2", "hold/allthetweaks:atm_star*2", "photo");
        expectTrail("cross.raw", "obtain/alltheores:raw_osmium", "return");
        expectTrail("cross.machine", "craft/mekanism:metallurgic_infuser", "station/mekanism:metallurgic_infuser",
                "machine/mekanism:metallurgic_infuser");
        expectTrail("cross.steelhome", "obtain/alltheores:steel_ingot", "photo", "return");
        int steps = paths.keySet().stream().mapToInt(List::size).sum();
        int units = paths.keySet().stream().flatMap(List::stream).mapToInt(Goal::count).sum();
        System.out.println("base steps=" + steps + " units=" + units + " lengths=" + lengths + " multi=" + amounts);
        return summarize("base", paths);
    }

    private static void expectTrail(String id, String... steps) {
        var card = DECK.get(id);
        assert card != null && card.goals().equals(Arrays.stream(steps).map(Goal::parse).toList()) : id + ": " + card;
    }

    // The event vocabulary is independent of the builders: catch an unknown issuer or a mistyped target.
    private static boolean validTarget(Goal g) {
        String t = g.target();
        return switch (g.kind()) {
            case "factory" -> Arrays.stream(FactoryChallengeRound.Subject.values()).anyMatch(s -> s.key().equals(t));
            case "wish" -> Arrays.stream(WishBook.Idea.values()).anyMatch(i -> i.key().equals(t));
            case "note" -> t.isEmpty() || t.equals("water");
            case "shop" -> Set.of("opening", "new_goods", "new_face", "regular", "served", "managed").contains(t);
            case "shop_stock" -> Set.of("", "pantry", "salvage").contains(t);
            case "shop_order" -> Set.of("hand", "note").contains(t);
            case "relay" -> Set.of("timber", "bloom", "fish", "book", "peak", "wide", "seam", "twist", "both",
                    "outpost", "porch", "light", "undo", "placed", "fin", "spectrum", "encore").contains(t);
            case "skill" -> Set.of("chest", "trim", "input", "output", "turn", "label", "inverted", "shift", "aside",
                    "port", "demo", "exam", "chamber", "smoker").contains(t);
            case "hunt" -> Set.of("quiz", "far", "blind", "bearing", "pin", "blank", "seal", "move", "moved",
                    "open", "mail", "light", "keep", "logged", "loft", "ground", "exact").contains(t);
            case "trip" -> Set.of("home", "high", "water", "edge", "valley", "ford", "ridge", "rose", "range",
                    "memory", "dusk", "table", "relay", "ember").contains(t);
            case "hold" -> Set.of("#minecraft:logs", "minecraft:diamond", "minecraft:milk_bucket", "minecraft:dragon_egg",
                    StarProgress.STAR_ITEM).contains(t);
            case "obtain" -> Set.of("minecraft:dandelion", "minecraft:glowstone_dust", "alltheores:raw_osmium",
                    StarProgress.STEEL_ITEM, StarProgress.STAR_ITEM).contains(t);
            case "visit" -> Set.of(HOME, "minecraft:the_nether").contains(t);
            case "defeat" -> Set.of("minecraft:zombie", "minecraft:skeleton", "minecraft:spider", "minecraft:ender_dragon").contains(t);
            case "machine", "master" -> Set.of("minecraft:furnace", "minecraft:blast_furnace", "minecraft:smoker",
                    StarProgress.INJECTOR).contains(t);
            case "smelt" -> Set.of("minecraft:brick", "minecraft:cooked_cod", "minecraft:stone", "alltheores:osmium_ingot").contains(t);
            case "craft" -> Set.of("minecraft:chest", "minecraft:bread", "minecraft:flower_pot", "minecraft:bone_meal",
                    "minecraft:compass", "minecraft:map", "minecraft:enchanting_table", "minecraft:glowstone", "minecraft:cake",
                    "minecraft:furnace", "minecraft:bucket", "minecraft:crafting_table", "minecraft:torch", StarProgress.INJECTOR).contains(t);
            case "station" -> Set.of("minecraft:chest", "minecraft:torch", "minecraft:flower_pot", "minecraft:dandelion",
                    "minecraft:bookshelf", "minecraft:enchanting_table", "minecraft:glowstone", "minecraft:cake",
                    "minecraft:furnace", "minecraft:crafting_table", StarProgress.INJECTOR).contains(t);
            case "shop_visit", "line", "blocked", "steel", "materials", "star_forged", "carry_star" -> t.isEmpty();
            default -> EXTRAS.contains(g.kind()) && t.isEmpty();
        };
    }

    private static void choices() {
        var card = DECK.get("trip.walk");
        var data = new StarBook.Data();
        // These three exclusions must short-circuit before requesting any live player facts.
        data.declined.add(card.id());
        assert !StarTrail.eligible(data, card, null);
        data.declined.clear();
        var trip = new StarBook.Trip(card.id(), "", START, 0);
        data.resting.put(card.id(), trip);
        assert !StarTrail.eligible(data, card, null);
        data.trip = data.resting.remove(card.id());
        assert !StarTrail.eligible(data, card, null);

        assert !StarTrail.ending(card, "unknown", k -> true);
        for (String id : EXTRAS) {
            assert StarTrail.ending(card, id, k -> false) == Set.of("photo", "return", "eat", "sapling").contains(id) : id;
            for (String fact : List.of("wood", "table", "overworld", "iron", "has/minecraft:fishing_rod")) {
                boolean allowed = switch (id) {
                    case "boat" -> fact.equals("wood") || fact.equals("table");
                    case "fish" -> fact.equals("iron") || fact.equals("has/minecraft:fishing_rod");
                    case "sleep", "sunset", "dawn" -> fact.equals("overworld");
                    default -> true;
                };
                assert StarTrail.ending(card, id, fact::equals) == allowed : id + " " + fact;
            }
        }
        assert !StarTrail.ending(DECK.get("wish.morning"), "sleep", k -> true);
        assert !StarTrail.ending(DECK.get("wish.morning"), "dawn", k -> true);
        assert !StarTrail.ending(DECK.get("wish.morning"), "photo", k -> true);
        assert StarTrail.ending(DECK.get("relay.secret"), "fish", k -> true); // relay/fish isn't a fishing event
    }

    private record Profile(String name, Set<String> facts) {
        List<Card> visible() {
            return DECK.values().stream().filter(c -> c.visible(facts::contains)).toList();
        }

        Profile check(String... tests) {
            for (String test : tests) {
                boolean yes = !test.startsWith("!");
                var c = DECK.get(yes ? test : test.substring(1));
                assert c != null && c.visible(facts::contains) == yes : name + ": " + test;
            }
            return this;
        }
    }

    private static Profile profile(String name, String facts, SkillNotebookData lessons) {
        var keys = new HashSet<>(List.of(facts.split(" ")));
        if (!keys.remove("wishes_closed")) {
            for (var idea : WishBook.Idea.values())
                if (idea.available(keys.contains("sale"), keys.contains("memory"))) keys.add("wish/" + idea.key());
        }
        if (keys.contains("machines")) {
            if (!lessons.pages().isEmpty()) keys.add("lesson");
            keys.add("skill/practice"); // recipes enabled; ordinary furnace recipe available
            for (var c : DECK.values()) for (var key : c.needs())
                if (key.startsWith("skill/") && StarCrafts.available(lessons.pages(), HOME, key.substring(6)))
                    keys.add(key);
        }
        return new Profile(name, Set.copyOf(keys));
    }

    private static Reading reading(String block, int pos, String mode) {
        String side = switch (mode) {
            case "ingredient" -> "top";
            case "upright" -> "front";
            default -> "left";
        };
        String face = side.equals("top") ? "up" : side.equals("front") ? "north" : "east";
        return new Reading(new Face("minecraft:" + block, new Site(HOME, pos), "north", side, face, mode), Access.READY);
    }

    private static List<Profile> profiles() {
        var blank = new SkillNotebookData();
        var lessons = new SkillNotebookData();
        lessons.teach(Task.LABEL, reading("chest", 1, "space"), "sort");
        lessons.teach(Task.TRIM, reading("oak_stairs", 2, "upright"), "style");
        lessons.teach(Task.INPUT, reading("furnace", 3, "ingredient"), "service");
        var fuel = lessons.teach(Task.FUEL, reading("furnace", 4, "fuel"), "service");
        String start = "overworld survival inventory note_space ";
        String village = "table iron wood villager base sale active_shop regular memory unsealed letter route keepsake ";
        String workshop = "machines cooperation furnace station/minecraft:smoker station/minecraft:blast_furnace ";
        String mek = "mekanism station/mekanism:enrichment_chamber station/mekanism:metallurgic_infuser ";
        String metal = "raw osmium infuser steel has/alltheores:raw_osmium has/alltheores:osmium_ingot ";
        var mid = profile("middle", start + village + workshop + "no_quests portal work has/minecraft:fishing_rod", lessons)
                .check("trip.nether", "!trip.ember", "shop.appointment", "wish.frame", "wish.cottage", "trip.picnic",
                        "skill.coal", "!skill.diploma", "skill.ports", "!skill.hopper", "!cross.wood", "!cross.star");
        lessons.completed(fuel, fuel.demo().face());
        return List.of(
                profile("early", start + "no_quests machines cooperation", blank)
                        .check("cross.wood", "!cross.table", "relay.cover", "!relay.redraw", "!wish.frame", "!wish.cottage",
                                "!trip.nether", "!factory.power", "!cross.steel", "!cross.dragon", "!cross.star", "!cross.loop"),
                profile("wood", start + "wood iron no_quests villager", blank)
                        .check("cross.table", "shop.emerald", "!shop.market", "!wish.frame"),
                profile("quests-unreadable", start + "wood iron", blank)
                        .check("wish.angler", "!cross.wood", "!cross.table", "!cross.raw", "!cross.star"),
                profile("quests-log", start + "wood quest/" + StarProgress.LOGS, blank)
                        .check("cross.wood", "!cross.table"),
                profile("quests-table", start + "wood quest/" + StarProgress.TABLE, blank)
                        .check("!cross.wood", "cross.table"),
                mid,
                profile("mek-only", start + workshop + mek + "no_quests table iron", blank)
                        .check("factory.power", "skill.chamber", "!factory.infuse", "!cross.steel", "!cross.star"),
                profile("industry", start + workshop + mek + metal + "table iron", lessons)
                        .check("factory.infuse", "skill.chamber", "factory.power", "cross.steel", "cross.machine",
                                "skill.diploma", "!skill.coal", "!trip.ember", "!cross.dragon", "!cross.star"),
                profile("exploration", start + "iron table portal nether end diamonds no_quests memory", blank)
                        .check("trip.ember", "!trip.nether", "cross.dragon", "!cross.back", "!factory.power", "!cross.steel"),
                profile("village", start + village + "cooperation has/minecraft:sea_lantern no_quests", blank)
                        .check("shop.welcome", "relay.porch", "!shop.shift", "!cross.ignite", "!factory.power"),
                profile("creative", "overworld creative inventory cooperation table iron work no_quests note_space", blank)
                        .check("relay.redraw", "relay.encore", "!relay.cover", "!relay.timber"),
                profile("altar", start + "iron table machines star altar", blank)
                        .check("cross.materials", "cross.star", "!cross.ignite", "!cross.loop", "!cross.home"),
                profile("late", start + village + workshop + mek + metal + "nether end dragon diamonds work star altar prepared "
                        + "seen/steel_made seen/infuser_craft seen/star graduation wishes_closed quest/" + StarProgress.AUTOMATION, lessons)
                        .check("cross.back", "!cross.dragon", "!cross.machine", "!cross.steel", "!cross.star", "!cross.materials",
                                "cross.ignite", "cross.loop", "cross.home", "!wish.frame", "wish.angler", "wish.planter", "wish.watch"),
                profile("nether", "survival inventory table nether no_quests note_space", blank)
                        .check("trip.ember", "!trip.dusk", "!wish.morning", "!trip.nether"),
                profile("features-off", "overworld survival no_quests", blank)
                        .check("trip.walk", "wish.planter", "!cross.wood", "!shop.counter", "!skill.hopper", "!relay.timber",
                                "!factory.restock", "!factory.power", "!cross.loop"));
    }

    private static void coverage() {
        var upper = new LinkedHashMap<List<Goal>, String>();
        var repeated = new TreeMap<String, Integer>();
        var book = new StarBook.Data();
        var endings = new ArrayList<String>();
        endings.add("");
        endings.addAll(ENDINGS.keySet());
        int duplicates = 0;
        for (var c : DECK.values()) {
            var base = List.copyOf(c.goals());
            for (String id : endings) {
                boolean repeat = base.stream().anyMatch(g -> g.kind().equals(id));
                boolean allowed = StarTrail.ending(c, id, k -> true);
                assert allowed != repeat : c.id() + "+" + id;
                if (!allowed) {
                    repeated.merge(id, 1, Integer::sum);
                    continue;
                }
                var path = c.withEnding(ENDINGS.get(id));
                assert path.subList(0, base.size()).equals(base) && c.goals().equals(base) : c;
                assert id.isEmpty() ? path.equals(base)
                        : path.size() == base.size() + 1 && path.getLast().equals(ENDINGS.get(id)) : path;
                var trip = new StarBook.Trip(c.id(), id, START, 0);
                assert StarTrail.steps(book, trip).equals(path) : trip.id;
                String label = c.id() + (id.isEmpty() ? "" : "+" + id);
                String previous = upper.putIfAbsent(path, label);
                if (previous != null) {
                    duplicates++;
                    System.out.println("identical path: " + previous + " = " + label);
                }
            }
        }
        System.out.println("repeated endings=" + repeated + " exact duplicates=" + duplicates + " upper=" + upper.size());
        var visible = new LinkedHashMap<List<Goal>, String>();
        for (var p : profiles()) {
            var cards = p.visible();
            var paths = new HashSet<List<Goal>>();
            int gated = 0;
            for (var c : cards) for (String id : endings) {
                if (StarTrail.ending(c, id, p.facts()::contains)) {
                    paths.add(c.withEnding(ENDINGS.get(id)));
                } else if (StarTrail.ending(c, id, k -> true)) {
                    gated++;
                }
            }
            verifyDraws(cards);
            long quiet = cards.stream().filter(Card::quiet).count();
            System.out.printf("%-17s base=%2d quiet=%2d explore=%2d paths=%3d fact-gated extras=%3d%n",
                    p.name(), cards.size(), quiet, cards.size() - quiet, paths.size(), gated);
            for (var path : paths) visible.put(path, upper.get(path));
        }
        var missing = new LinkedHashMap<>(upper);
        missing.keySet().removeAll(visible.keySet());
        System.out.println("not witnessed in profiles=" + missing.values());
        assert upper.equals(visible) : missing.values();
        summarize("profile union", visible);
    }

    private static int summarize(String label, Map<List<Goal>, String> paths) {
        // Compare ordered results, never titles or the number of profiles that offered them.
        var keyed = new HashSet<List<String>>();
        var actions = new LinkedHashMap<List<Goal>, String>();
        var byKind = new LinkedHashMap<List<String>, List<List<Goal>>>();
        for (var path : paths.keySet()) {
            keyed.add(path.stream().map(Goal::key).toList());
            var action = path.stream().map(g -> new Goal(g.kind(), g.target().contains(":") ? "" : g.target(), 1)).toList();
            String other = actions.putIfAbsent(action, paths.get(path));
            if (other == null) {
                var kinds = path.stream().map(Goal::kind).toList();
                byKind.computeIfAbsent(kinds, k -> new ArrayList<>()).add(action);
            } else {
                System.out.println(label + " same actions ignoring resource and count: " + other + " / " + paths.get(path));
            }
        }
        // When a generic step would also accept a specific result, count only the latter.
        int broad = 0;
        for (var group : byKind.values()) for (var path : group) {
            if (group.stream().anyMatch(other -> !path.equals(other) && accepts(path, other))) {
                System.out.println(label + " overlapping wildcard: " + actions.get(path));
                broad++;
            }
        }
        System.out.printf("%s: exact=%d ignore-count=%d ignore-resource-and-count=%d without-wildcards=%d kinds-only=%d%n",
                label, paths.size(), keyed.size(), actions.size(), actions.size() - broad, byKind.size());
        return actions.size() - broad;
    }

    private static boolean accepts(List<Goal> path, List<Goal> other) {
        for (int i = 0; i < path.size(); i++) {
            var event = other.get(i);
            if (!path.get(i).matches(event.kind(), event.target())) return false;
        }
        return true;
    }

    private static void verifyDraws(List<Card> cards) {
        for (Mood mood : Mood.values()) {
            var eligible = cards.stream().filter(c -> mood == Mood.ANY || c.quiet() == (mood == Mood.QUIET)).toList();
            var random = new Random(12345);
            Set<String> last = Set.of();
            var seen = new HashSet<Card>();
            for (int i = 0; i < 512; i++) {
                var hand = StarDeck.pick(cards, mood, "", List.of(), last, random);
                assert hand.size() == Math.min(3, eligible.size()) && eligible.containsAll(hand) : hand;
                var ids = new HashSet<String>();
                for (var c : hand) assert ids.add(c.id()) : hand;
                if (eligible.size() - last.size() >= 3) assert java.util.Collections.disjoint(ids, last) : hand;
                last = ids;
                seen.addAll(hand);
            }
            assert seen.equals(Set.copyOf(eligible)) : mood + " unreachable: " + eligible.stream().filter(c -> !seen.contains(c)).toList();
        }
    }

    private static void smallPools() {
        var cards = List.of(DECK.get("shop.counter"), DECK.get("shop.pantry"), DECK.get("trip.walk"),
                DECK.get("wish.wool"), DECK.get("trip.high"), DECK.get("factory.restock"));
        for (int size = 0; size <= cards.size(); size++) verifyDraws(cards.subList(0, size));
        var previous = Set.of("shop.counter", "shop.pantry", "trip.walk");
        var hand = StarDeck.pick(cards, Mood.QUIET, "wish", List.copyOf(previous), previous, new Random(9));
        assert hand.size() == 3 && hand.stream().allMatch(Card::quiet)
                && hand.stream().anyMatch(c -> previous.contains(c.id())) : hand;
        assert hand.equals(StarDeck.pick(cards, Mood.QUIET, "wish", List.copyOf(previous), previous, new Random(9)));
        var hidden = Set.of("cross.star", "cross.loop", "cross.dragon");
        var filtered = StarDeck.pick(cards, Mood.EXPLORE, "cross", List.copyOf(hidden), hidden, new Random(9));
        assert filtered.equals(List.of(DECK.get("wish.wool"))) : filtered;
    }

    private static double first(Card a, Card b, String favourite, List<String> recent, Set<String> last) {
        var pair = List.of(a, b);
        var random = new Random(83014);
        int count = 0;
        for (int i = 0; i < ROLLS; i++)
            if (StarDeck.pick(pair, Mood.ANY, favourite, recent, last, random).getFirst().equals(a)) count++;
        return (double) count / ROLLS;
    }

    private static void weights() {
        var a = DECK.get("shop.counter");
        var b = DECK.get("trip.walk");
        double plain = first(a, b, "", List.of(), Set.of());
        double favourite = first(a, b, a.theme(), List.of(), Set.of());
        double recent = first(a, b, "", List.of(a.id()), Set.of());
        double previous = first(a, b, "", List.of(), Set.of(a.id()));
        double both = first(a, b, a.theme(), List.of(a.id()), Set.of(a.id()));
        assert Math.abs(plain - .5) < .02 && Math.abs(favourite - .75) < .02;
        assert Math.abs(recent - .08 / 1.08) < .01 && Math.abs(previous - .03 / 1.03) < .01;
        assert Math.abs(both - .0072 / 1.0072) < .004;

        var trio = List.of(a, DECK.get("shop.pantry"), b);
        var random = new Random(83014);
        int shopFirst = 0, shopTwice = 0;
        for (int i = 0; i < ROLLS; i++) {
            var hand = StarDeck.pick(trio, Mood.ANY, "", List.of(), Set.of(), random);
            if (!hand.getFirst().theme().equals("shop")) continue;
            shopFirst++;
            if (hand.get(1).theme().equals("shop")) shopTwice++;
        }
        double same = (double) shopTwice / shopFirst;
        assert Math.abs(same - .12 / 1.12) < .015 : same;
        System.out.printf(Locale.ROOT, "n=%d plain=%.4f favourite=%.4f recent=%.4f previous=%.4f combined=%.4f same-theme=%d/%d%n",
                ROLLS, plain, favourite, recent, previous, both, shopTwice, shopFirst);

        var loop = DECK.get("cross.loop");
        var other = DECK.get("cross.home");
        double baseline = first(loop, other, "", List.of(), Set.of());
        double repeated = first(loop, other, "", List.of(loop.id()), Set.of());
        double related = first(loop, other, "", List.of("cross.ignite"), Set.of());
        System.out.printf(Locale.ROOT, "cross.loop vs cross.home neutral=%.4f after loop=%.4f after ignite=%.4f%n",
                baseline, repeated, related);
        assert repeated < related && related < baseline;
        assert Math.abs(related - .35 / 1.35) < .012 && Math.abs(repeated - .08 / 1.08) < .01;
        assert first(loop, other, "", List.of("cross.ignite", loop.id()), Set.of()) == repeated : "ID takes priority";
        // Same first event across themes, same kind with a different target, and a match only later in the trail.
        assert first(a, b, "", List.of("skill.shelf"), Set.of()) == related : "craft/chest";
        assert first(a, b, "", List.of("shop.pantry"), Set.of()) == plain : "craft/bread";
        assert first(DECK.get("factory.rush"), b, "", List.of("factory.night"), Set.of()) == plain : "sprint is second";
    }
}
