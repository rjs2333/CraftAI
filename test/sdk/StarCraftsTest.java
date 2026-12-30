package longlong.worksite;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static longlong.worksite.BuildRelayPlan.*;
import static longlong.worksite.SkillNotebookData.*;

/** Exercise the real geometry, notebook and evidence transitions without starting a world. */
public final class StarCraftsTest {
    private static final Cell CENTER = new Cell(0, 0, 0);
    private static final String HOME = "minecraft:overworld";

    public static void main(String[] args) {
        deck();
        designs();
        archive();
        notebook();
        cards();
        System.out.println("PASS StarCrafts: 32 distinct trails, geometry, archive, lesson gates and earned evidence");
    }

    private static void deck() {
        var relay = new StarDeck.Builder("relay");
        var skill = new StarDeck.Builder("skill");
        StarCrafts.relay(relay);
        StarCrafts.skill(skill);
        var trails = new HashSet<List<StarDeck.Goal>>();
        var early = Set.of("cooperation", "survival", "machines", "inventory", "overworld");
        for (var group : List.of(relay, skill)) {
            assert group.cards.size() == 16;
            var fresh = new ArrayList<StarDeck.Card>();
            for (var card : group.cards.values()) {
                assert trails.add(card.goals()) && !card.goals().isEmpty() : card.id();
                assert !card.visible(k -> false);
                if (card.visible(k -> early.contains(k) || k.startsWith("skill/")
                        && StarCrafts.available(List.of(), HOME, k.substring(6)))) fresh.add(card);
                for (var goal : card.goals()) {
                    assert goal.matches(goal.kind(), goal.target());
                    if (!goal.target().isEmpty()) assert !goal.matches(goal.kind(), "other");
                }
            }
            assert fresh.size() >= 4 && fresh.stream().anyMatch(StarDeck.Card::quiet)
                    && fresh.stream().anyMatch(c -> !c.quiet());
        }
        assert !relay.cards.get("relay.redraw").visible(early::contains);
        assert !relay.cards.get("relay.cover").visible(k -> early.contains(k) || k.equals("work"));
        assert !skill.cards.get("skill.chamber").visible(k -> !k.equals("mekanism"));
        assert skill.cards.get("skill.foundry").goals().equals(List.of(StarDeck.Goal.parse("master/minecraft:blast_furnace")));
        assert !skill.cards.get("skill.diploma").goals().getFirst().matches("machine", "minecraft:furnace");
    }

    private static Draft plan(Map<Cell, Paint> hand, Mode mode, Idea idea, int variant) {
        return draw(hand, mode, idea, variant, null, c -> true, (c, p) -> false);
    }

    private static void designs() {
        var plank = Map.of(CENTER, Paint.OAK_PLANKS);
        var gate = plan(plank, Mode.FUSION, null, 0);
        assert StarCrafts.built(Mode.FUSION, false, 1, gate.timber()).contains("timber");
        assert !StarCrafts.built(Mode.FUSION, false, 1, gate).contains("timber");
        var tree = plan(Map.of(CENTER, Paint.STONE), Mode.FUSION, null, 0);
        assert StarCrafts.built(Mode.FUSION, false, 1, tree.timber()).contains("bloom");
        var wide = plan(plank, Mode.CLIENT, Idea.GATE, 1);
        assert StarCrafts.built(Mode.CLIENT, false, 1, wide.timber()).contains("wide");
        assert !StarCrafts.built(Mode.CLIENT, false, 1, gate).contains("wide");
        var column = Map.of(CENTER, Paint.STONE, new Cell(0, 1, 0), Paint.STONE, new Cell(0, 2, 0), Paint.STONE);
        var tower = plan(column, Mode.CLIENT, Idea.BEACON, 0);
        assert StarCrafts.built(Mode.CLIENT, true, 1, tower).containsAll(List.of("placed", "peak", "light"));
        assert StarCrafts.built(Mode.CLIENT, false, 1, tower.timber()).equals(List.of("peak"));
        var row = Map.of(CENTER, Paint.STONE, new Cell(1, 0, 0), Paint.STONE, new Cell(-1, 0, 0), Paint.STONE);
        var fish = plan(row, Mode.BLIND, null, 0);
        assert StarCrafts.built(Mode.BLIND, false, 1, fish.timber()).contains("fish");
        var occupied = new HashSet<>(fish.blocks().keySet());
        occupied.addAll(row.keySet());
        for (int turn = 2; turn <= 3; turn++) {
            var seed = new Cell(0, 0, turn == 2 ? -3 : 3);
            var wing = draw(Map.of(seed, Paint.STONE), Mode.CLIENT, Idea.FISH, 0, fish,
                    c -> !occupied.contains(c), (c, p) -> fish.blocks().get(c) == p);
            var goals = StarCrafts.built(Mode.CLIENT, true, turn, wing);
            assert goals.contains("seam") && goals.contains("fin") == (turn == 3);
            occupied.add(seed);
            occupied.addAll(wing.blocks().keySet());
        }
        var detached = draw(plank, Mode.CLIENT, Idea.FISH, 0, fish, c -> true, (c, p) -> false);
        assert !StarCrafts.built(Mode.CLIENT, true, 3, detached).contains("seam");
    }

    private static BuildRelayBook.Entry entry(Mode mode, boolean manual, int x, Idea... shapes) {
        var turns = new ArrayList<BuildRelayGame.Turn>();
        for (var idea : shapes) turns.add(new BuildRelayGame.Turn(1, idea, manual ? 0 : 5, 0, manual ? 5 : 0));
        var work = new BuildRelayGame.Work("test", mode, "", Idea.FISH, turns);
        return new BuildRelayBook.Entry(work, HOME, x, 0, 0);
    }

    private static void archive() {
        var old = entry(Mode.BLIND, true, 0, Idea.GATE);
        assert StarCrafts.recorded(old, null).equals(List.of("book", "twist"));
        var replica = entry(Mode.CLIENT, false, 31, Idea.GATE);
        assert StarCrafts.recorded(replica, old).equals(List.of("book", "encore"));
        var pair = entry(Mode.FUSION, true, 32, Idea.GATE, Idea.BLOOM);
        assert StarCrafts.recorded(pair, old).containsAll(List.of("outpost", "both"));
        var across = new BuildRelayBook.Entry(old.work(), "minecraft:the_nether", 0, 0, 0);
        assert !StarCrafts.recorded(pair, across).contains("outpost");
        var mixed = entry(Mode.FUSION, false, 0, Idea.GATE, Idea.BEACON, Idea.BLOOM);
        assert StarCrafts.recorded(mixed, null).equals(List.of("book", "spectrum"));
        var repeats = entry(Mode.FUSION, false, 0, Idea.GATE, Idea.BEACON, Idea.GATE);
        assert StarCrafts.recorded(repeats, null).equals(List.of("book"));
    }

    private static Reading face(String block, long pos, String front, String side, String direction, String mode) {
        return new Reading(new Face("minecraft:" + block, new Site(HOME, pos), front, side, direction, mode), Access.READY);
    }

    private static void notebook() {
        var book = new SkillNotebookData();
        var a = face("chest", 1, "south", "left", "west", "space");
        var b = face("chest", 2, "west", "left", "north", "space");
        var label = book.teach(Task.LABEL, a, "sort");
        assert StarCrafts.taught(label).equals("chest");
        assert !StarCrafts.available(book.pages(), HOME, "chest");
        assert StarCrafts.available(book.pages(), HOME, "label");
        assert book.review(label, a) == Result.MATCH && StarCrafts.reviewed(label, book.get(1)) == null;
        assert book.review(label, b) == Result.ROTATED && StarCrafts.reviewed(label, book.get(1)).equals("label");
        label = book.get(1);
        assert !StarCrafts.available(book.pages(), HOME, "label");
        assert book.review(label, b) == Result.ROTATED && StarCrafts.reviewed(label, book.get(1)) == null;
        assert StarCrafts.counter(label, a) == null;
        assert book.counter(label, b, "aisle") && StarCrafts.counter(label, b).equals("aside");
        assert StarCrafts.counter(book.get(1), b) == null;
        var up = face("oak_stairs", 3, "north", "front", "north", "upright");
        var down = face("oak_stairs", 4, "north", "front", "north", "inverted");
        var trim = book.teach(Task.TRIM, up, "style");
        assert StarCrafts.taught(trim).equals("trim");
        assert book.counter(trim, down, "style") && StarCrafts.counter(trim, down).equals("inverted");
        assert StarCrafts.counter(book.get(2), down) == null;
        assert !StarCrafts.available(java.util.Collections.nCopies(SkillNotebookData.LIMIT, trim), HOME, "input");
    }

    private static void cards() {
        var book = new SkillNotebookData();
        var input = book.teach(Task.INPUT, face("furnace", 1, "north", "top", "up", "ingredient"), "service");
        assert StarCrafts.taught(input).equals("input") && StarCrafts.available(book.pages(), HOME, "port");
        assert !StarCrafts.available(book.pages(), "minecraft:the_end", "port");
        var second = face("furnace", 2, "south", "top", "up", "ingredient");
        book.review(input, second);
        var one = book.get(1);
        assert StarCrafts.reviewed(input, one) == null;
        book.review(one, second);
        assert StarCrafts.reviewed(one, book.get(1)) == null;
        book.review(one, face("furnace", 3, "north", "top", "up", "ingredient"));
        assert StarCrafts.reviewed(one, book.get(1)).equals("port");
        assert !StarCrafts.available(book.pages(), HOME, "port");
        var a = face("furnace", 4, "south", "left", "west", "fuel");
        var b = face("furnace", 5, "west", "left", "north", "fuel");
        var c = face("furnace", 6, "south", "left", "west", "fuel");
        var fuel = book.teach(Task.FUEL, a, "service");
        assert StarCrafts.taught(fuel) == null;
        book.review(fuel, b);
        assert StarCrafts.reviewed(fuel, book.get(2)).equals("turn");
        assert StarCrafts.available(book.pages(), HOME, "demo") && !StarCrafts.available(book.pages(), HOME, "exam");
        var shown = book.completed(book.get(2), a.face());
        assert !StarCrafts.available(book.pages(), HOME, "demo") && StarCrafts.available(book.pages(), HOME, "exam");
        var passed = book.completed(shown, b.face());
        assert !passed.verified() && !book.completed(passed, b.face()).verified();
        var diploma = book.completed(passed, c.face());
        assert diploma.verified() && StarCrafts.reviewed(passed, diploma) == null;
        assert !StarCrafts.available(book.pages(), HOME, "exam");
    }
}
