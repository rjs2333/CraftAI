package longlong.worksite;

import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import static longlong.worksite.MekanismMachineSidesApi.*;
import static longlong.worksite.SkillNotebookData.*;

/** Locked SDK classpath, no native game bootstrap. Drive the actual read-only projection with explicit channel inputs. */
public final class SkillNotebookTest {
    private static final Site A = new Site("minecraft:overworld", 1);
    private static final Site B = new Site("minecraft:overworld", 2);
    private static final Site OTHER = new Site("minecraft:the_nether", 2);
    private static final String MACHINE = "mekanism:enrichment_chamber";
    private static final String PRIVATE = "检修位 00000000-0000-0000-0000-000000000042";
    private static final Map<String, String> SOUTH = Map.of("front", "south", "left", "west",
            "right", "east", "back", "north", "top", "up", "bottom", "down");
    private static final Map<String, String> WEST = Map.of("front", "west", "left", "north",
            "right", "south", "back", "east", "top", "up", "bottom", "down");

    private static MekanismMachineSidesObservation seen(String model, Map<String, String> directions,
                                                        String resource, ReadFace left) throws Exception {
        return project(model, new Matrix() {
            public String facing() { return directions.get("front"); }
            public String worldFace(String relative) { return directions.get(relative); }
            public boolean configurable(String channel) { return channel.equals(resource); }
            public Set<String> modes(String channel) {
                return Set.of("none", "input_1", "input_2", "output", "input_output", "extra", "energy");
            }
            public ReadFace read(String channel, String relative, String world) {
                return switch (relative) {
                    case "left" -> left;
                    case "back" -> new ReadFace(true, "output", false, true);
                    case "right" -> new ReadFace(true, "input_output", true, true);
                    default -> new ReadFace(true, "none", null, null);
                };
            }
        }, 3);
    }

    private static Reading input(Site site, ReadFace left) throws Exception {
        return SkillNotebookTarget.mekanism(site, seen(MACHINE, WEST, "item", left), "east", "left", Task.INPUT);
    }

    public static void main(String[] args) throws Exception {
        var inlet = new ReadFace(true, "input_1", true, false);
        var original = seen(MACHINE, SOUTH, "item", inlet);
        var demo = SkillNotebookTarget.mekanism(A, original, "west", null, Task.INPUT);
        assert demo.access() == Access.READY && demo.face().side().equals("left");
        assert SkillNotebookTarget.mekanism(A, original, "north", null, Task.OUTPUT).access() == Access.READY;
        assert SkillNotebookTarget.mekanism(A, original, "west", null, Task.OUTPUT).access() == Access.BLOCKED;
        assert SkillNotebookTarget.mekanism(A, original, "north", null, Task.FUEL) == null;
        assert SkillNotebookTarget.mekanism(A, withheld("unavailable"), "west", null, Task.INPUT) == null;
        assert SkillNotebookTarget.mekanism(A, seen(MACHINE, WEST, "energy", inlet), "west", "left", Task.INPUT) == null;
        assert input(B, new ReadFace(true, "input_1", null, null)) == null;
        assert SkillNotebook.summary(null).isEmpty();
        var book = new SkillNotebookData();
        assert book.teach(Task.INPUT, null, "service") == null;
        for (var bad : List.of("", " ", "x".repeat(49), "line\nbreak", "x|y", "x§k", "\u202etest"))
            assert !validReason(bad);
        var page = book.teach(Task.INPUT, demo, PRIVATE);
        assert page.number() == 1 && !page.rotated() && book.teach(Task.INPUT, demo, "sort") == null;
        var moved = input(B, inlet);
        assert moved.face().direction().equals("north");
        assert page.compare(input(A, inlet)) == Result.MATCH; // Turning the original machine does not count.
        assert page.compare(demo) == Result.MATCH;
        assert page.compare(null) == Result.UNKNOWN && !book.counter(page, null, "unknown");
        var wrong = SkillNotebookTarget.mekanism(B, seen("mekanism:crusher", WEST, "item", inlet),
                "south", "left", Task.INPUT);
        assert page.compare(wrong) == Result.UNKNOWN && book.revise(page, wrong, "wrong") == null;
        assert !book.counter(page, wrong, "wrong");
        for (var left : List.of(new ReadFace(false, "input_1", true, false), new ReadFace(true, "none", null, null),
                new ReadFace(true, "extra", true, false), new ReadFace(true, "energy", true, false),
                new ReadFace(true, "input_1", false, false), new ReadFace(true, "output", false, true))) {
            var blocked = input(B, left);
            assert blocked.access() == Access.BLOCKED && page.compare(blocked) == Result.CONFLICT;
            assert book.revise(page, blocked, "wrong") == null;
            assert new SkillNotebookData().teach(Task.INPUT, blocked, "wrong") == null;
        }
        var differentSlot = input(B, new ReadFace(true, "input_2", true, false));
        assert differentSlot.access() == Access.READY && book.review(page, differentSlot) == Result.CONFLICT;
        assert book.summary().contains("冲突") && !book.get(1).rotated();
        assert book.counter(page, differentSlot, "sort");
        assert book.get(1).exceptions().getFirst().conflict();
        assert book.restore(book.get(1), 1);
        page = book.get(1);
        assert book.review(page, moved) == Result.ROTATED && book.get(1).rotated();
        assert book.summary().contains("正面朝西，习惯面朝北") && !book.summary().contains("00000000");
        assert book.counter(book.get(1), moved, PRIVATE);
        assert book.review(book.get(1), moved) == Result.EXCEPTION;
        assert book.get(1).compare(input(OTHER, inlet)) == Result.ROTATED;
        assert book.get(1).compare(differentSlot) == Result.CONFLICT; // Current machine rules come first.
        assert book.revise(book.get(1), moved, "service") == null;
        assert book.counter(book.get(1), moved, "aisle") && book.get(1).exceptions().size() == 1;
        var saved = book.save(new CompoundTag(), null);
        var restored = SkillNotebookData.load(saved, null);
        assert restored.get(1).rotated() && restored.get(1).demo().reason().equals(PRIVATE);
        assert restored.get(1).compare(moved) == Result.EXCEPTION;
        assert new SkillNotebookData().get(1) == null;
        var text = restored.summary();
        assert text.contains("换一台复习") && text.contains("第 1 页") && !text.contains("/craftai") && !text.contains("/ourscraft");
        assert text.length() <= 180 && !text.contains("|") && text.lines().count() == 1
                && !text.contains("00000000") && !text.contains("检修位") && !text.contains(MACHINE);
        assert !restored.restore(restored.get(1), 2) && restored.restore(restored.get(1), 1);
        assert restored.get(1).compare(moved) == Result.ROTATED;
        var revised = restored.revise(restored.get(1), differentSlot, "service");
        assert revised != null && !revised.rotated() && revised.compare(moved) == Result.CONFLICT;
        assert revised.compare(differentSlot) == Result.MATCH && restored.summary().contains("检修");
        restored.forget(revised);
        assert SkillNotebookData.load(restored.save(new CompoundTag(), null), null).pages().isEmpty();
        assert book.get(1).exceptions().size() == 1; // Other save unaffected.
        saved.getList("pages", Tag.TAG_COMPOUND).getCompound(0).getList("exceptions", Tag.TAG_COMPOUND)
                .getCompound(0).remove("pos");
        assert SkillNotebookData.load(saved, null).get(1) == null;
        var bounded = new SkillNotebookData();
        for (int i = 0; i < LIMIT; i++) {
            var sample = seen("mekanism:fixture_" + i, SOUTH, "item", inlet);
            var example = SkillNotebookTarget.mekanism(A, sample, "west", null, Task.INPUT);
            assert bounded.teach(Task.INPUT, example, "style").number() == i + 1;
        }
        assert bounded.teach(Task.INPUT, demo, "style") == null;
        bounded.forget(bounded.get(3));
        assert bounded.teach(Task.INPUT, demo, "style").number() == 3;
        for (int i = 1; i <= MAX_EXCEPTIONS; i++)
            assert bounded.counter(bounded.get(3), input(new Site(A.dimension(), i), inlet), "aisle");
        assert !bounded.counter(bounded.get(3), input(OTHER, inlet), "service");
        assert bounded.counter(bounded.get(3), moved, "service");
        assert bounded.get(3).exceptions().size() == MAX_EXCEPTIONS;
        bounded.select(bounded.get(1));
        assert bounded.summary().contains("#1 ") && bounded.summary().length() <= 180;
        System.out.println("PASS skill: rotation, native ITEM mode conflicts, unknown/denied, exceptions, revision, NBT and private summary");
    }
}
