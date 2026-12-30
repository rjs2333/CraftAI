package longlong.worksite;

import java.io.IOException;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static longlong.worksite.BlueprintReview.*;
import static longlong.worksite.BuildRelayPlan.*;

public final class BlueprintTest {
    private static final BlueprintPlan PORCH = BlueprintPlan.porch();
    private static final UUID OWNER = UUID.randomUUID();
    private static final Cell FOOT = new Cell(-2, 0, 0);
    private static final Cell DOOR = new Cell(0, 0, 0);

    public static void main(String[] args) throws Exception {
        portable();
        approvedSelection();
        handReceipts();
        temporaryStorage();
        System.out.println("PASS blueprints: portable plan, bounded JSON, immutable selection, stock, conflicts, hand-only completion");
    }

    private static void portable() throws Exception {
        assert PORCH.blocks().size() == 16 && PORCH.volume().size() == 40;
        assert PORCH.volume().stream().allMatch(PORCH::contains) && !PORCH.contains(new Cell(0, 0, 1));
        assert PORCH.blocks().get(new Cell(0, 3, 0)) == Paint.SEA_LANTERN && !PORCH.blocks().containsKey(DOOR);
        var json = BlueprintFiles.encode(PORCH);
        assert PORCH.equals(BlueprintFiles.decode(json));
        assert !json.contains("owner") && !json.contains("dimension") && !json.contains("center");
        var root = Files.createTempDirectory("relay-sheet");
        var folder = root.resolve(BlueprintFiles.DIRECTORY);
        var file = folder.resolve("porch-1.json");
        try {
            BlueprintFiles.write(root, "porch-1", PORCH);
            assert Files.readString(file).equals(json);
            reject(() -> BlueprintFiles.write(root, "porch-1", PORCH));
            assert BlueprintFiles.read(root, "porch-1").equals(PORCH);
            for (var name : new String[]{"../elsewhere", "..", "NUL", "con", "prn", "lpt1", "a:b", "a/b", "a.b", "a".repeat(33)})
                reject(() -> BlueprintFiles.write(root, name, PORCH));
            Files.writeString(file, json + " ".repeat(8192));
            reject(() -> BlueprintFiles.read(root, "porch-1"));
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(folder);
            Files.deleteIfExists(root);
        }
        String small = """
                {"format":"ourscraft:blueprint/1","palette":["minecraft:stone"],"layers":[["A"]]}
                """;
        assert BlueprintFiles.decode(small).blocks().equals(Map.of(DOOR, Paint.STONE));
        for (var bad : new String[]{"{}", small + small, small.replace("/1", "/2"), small.replace("stone", "stone[axis=y]"),
                small.replace("stone", "tnt"), small.replace("stone", "chest"), small.replace("minecraft:stone", "m:stone"),
                small.replace("stone", "stone\",\"minecraft:stone"), small.replace("stone", "stone\",\"minecraft:glass"),
                small.replace("\"format\"", "\"format\":\"ourscraft:blueprint/1\",\"format\""),
                small.replace("\"layers\"", "\"command\":\"fill\",\"layers\""),
                small.replace("\"layers\"", "\"origin\":[0,0,0],\"layers\""),
                small.replace("\"A\"", "\"B\""), small.replace("\"A\"", "\".\""),
                small.replace("\"A\"", "\"A\",\"AA\""), small.replace("\"A\"", "\"AAAAAAAAAA\""),
                small.replace("[\"A\"]", "[\"A\"],".repeat(7) + "[\"A\"]"),
                small.replace("[\"A\"]", "[\"A\"," + "\"A\",".repeat(8) + "\"A\"]"),
                small.replace("[\"A\"]", "[\"A\"],[\"A\",\"A\"]"),
                small.replace("[\"A\"]", ("[\"AAAAAAAAA\"," + "\"AAAAAAAAA\",".repeat(7) + "\"AAAAAAAAA\"],").repeat(3) + "[\"AAAAAAAAA\"]"),
                small.replace("\"A\"", "{}"), small.replace("\"A\"", "true"), small.replace("\"A\"", "null")})
            reject(() -> BlueprintFiles.decode(bad));
        // A reviewed .6 draft exports its opening as well as its additions, without consuming the turn.
        var game = new BuildRelayGame(Mode.BLIND, "unpublished prompt", null, false);
        assert game.sketch() == null && game.edit(DOOR, Paint.STONE);
        var view = new BuildRelayGame.View() {
            public boolean same(Cell cell, Paint paint) { return cell.equals(DOOR) && paint == Paint.STONE; }
            public boolean free(Cell cell) { return !cell.equals(DOOR); }
        };
        var draft = game.preview(view, BuildRelayGame.Preview.SIMPLE, 401);
        var exported = BlueprintFiles.encode(game.sketch());
        assert !exported.contains("unpublished") && !exported.contains("401");
        var restored = BlueprintFiles.decode(exported);
        assert restored.blocks().size() == 13 && restored.blocks().get(DOOR) == Paint.STONE;
        assert restored.blocks().entrySet().containsAll(draft.blocks().entrySet());
        assert game.ticket() == 401 && game.follow(view, 401) && game.rounds() == 0;
    }

    private static Capture capture(Map<Cell, Reading> changes) {
        var cells = new HashMap<Cell, Reading>();
        for (var c : PORCH.volume())
            cells.put(c, new Reading(0, PORCH.blocks().containsKey(c) ? Mark.OPEN : Mark.CLEAR));
        cells.putAll(changes);
        return new Capture(PORCH, OWNER, "test", 123, false, 12, cells);
    }

    private static void approvedSelection() {
        var clear = capture(Map.of());
        var first = new BlueprintReview(clear, 700);
        assert !first.approve(clear, 701) && !first.locked();
        assert !first.check(clear, 700);
        first.expire();
        assert !first.approve(clear, 700);
        var creative = new Capture(PORCH, OWNER, "test", 123, true, 12, clear.cells());
        assert !new BlueprintReview(creative, 1).approve(creative, 1);
        var otherDesign = new HashMap<>(PORCH.blocks());
        otherDesign.put(FOOT, Paint.STONE_BRICKS);
        var altered = new BlueprintPlan(5, 4, 2, otherDesign);
        for (var changed : new Capture[]{
                new Capture(PORCH, OWNER, "test", 124, false, 12, clear.cells()),
                new Capture(PORCH, OWNER, "elsewhere", 123, false, 12, clear.cells()),
                new Capture(PORCH, UUID.randomUUID(), "test", 123, false, 12, clear.cells()),
                new Capture(altered, OWNER, "test", 123, false, 12, clear.cells()),
                new Capture(PORCH, OWNER, "test", 123, false, 13, clear.cells()), creative,
                capture(Map.of(DOOR, new Reading(1, Mark.WRONG))),
                capture(Map.of(FOOT, new Reading(0, Mark.BLOCKED))),
                capture(Map.of(FOOT, new Reading(1, Mark.PRESENT))),
                capture(Map.of(FOOT, new Reading(2, Mark.OPEN)))}) {
            var review = new BlueprintReview(clear, 1);
            assert !review.approve(changed, 1) && !review.approve(clear, 1) && review.stale();
        }
        for (var mark : new Mark[]{Mark.UNKNOWN, Mark.RESTRICTED, Mark.BLOCKED, Mark.WRONG, Mark.PRESENT, Mark.TEMPORARY}) {
            var obstructed = capture(Map.of(FOOT, new Reading(2, mark)));
            var review = new BlueprintReview(obstructed, 1);
            var report = review.inspect(obstructed);
            assert !review.approve(obstructed, 1) && !report.clear() && report.count(mark) == 1;
            assert report.prebuilt() == (mark == Mark.PRESENT);
            var stone = report.supplies(PORCH, Map.of(Paint.COBBLESTONE, 1)).getFirst();
            assert stone.paint() == Paint.COBBLESTONE && stone.total() == 2 && stone.stock() == 1;
            assert stone.shortage() == (mark.unknown() ? -1 : mark.exact() ? 0 : 1);
        }
        var once = new BlueprintReview(clear, 1);
        once.observed(FOOT, 17, Paint.COBBLESTONE);
        once.observed(FOOT, 0, null);
        assert !once.approve(clear, 1);
        var grounded = new BlueprintReview(clear, 2);
        assert grounded.approve(clear, 2);
        grounded.observed(new Cell(0, -1, 0), 0, null);
        assert grounded.stale() && !grounded.check(clear, 2);
    }

    private static void handReceipts() {
        var clear = capture(Map.of());
        var complete = new HashMap<Cell, Reading>();
        PORCH.blocks().forEach((c, p) -> complete.put(c, new Reading(p.ordinal() + 1, Mark.PRESENT)));
        var existing = capture(complete);
        var prebuilt = new BlueprintReview(existing, 5);
        var before = prebuilt.inspect(existing);
        assert before.built() && before.count(Mark.PRESENT) == 16 && !before.handBuilt() && !prebuilt.approve(existing, 5);
        var task = new BlueprintReview(clear, 6);
        assert task.approve(clear, 6) && !task.approve(clear, 6);
        var after = task.inspect(existing);
        assert after.built() && after.count(Mark.OTHER) == 16 && !after.handBuilt() && !task.check(existing, 6);
        assert after.supplies(PORCH, Map.of()).stream().allMatch(s -> s.shortage() == 0 && s.mine() == 0);
        PORCH.blocks().forEach(task::edit);
        assert task.inspect(existing).handBuilt() && !task.check(existing, 5);
        task.edit(FOOT, null);
        assert !task.check(existing, 6); // same paint, replaced by someone else
        task.edit(FOOT, Paint.OAK_PLANKS);
        assert !task.check(existing, 6);
        task.edit(FOOT, Paint.COBBLESTONE);
        complete.put(DOOR, new Reading(41, Mark.WRONG));
        assert !task.check(capture(complete), 6); // required air is part of the drawing
        complete.remove(DOOR);
        complete.put(FOOT, new Reading(43, Mark.WRONG));
        assert !task.check(capture(complete), 6);
        assert !task.check(existing, 6); // restored without a witnessed debit
        task.edit(FOOT, Paint.COBBLESTONE);
        assert task.check(existing, 6) && !task.check(existing, 6);
        var interrupted = new BlueprintReview(clear, 8);
        assert interrupted.approve(clear, 8);
        PORCH.blocks().forEach(interrupted::edit);
        complete.put(FOOT, new Reading(-1, Mark.UNKNOWN));
        assert !interrupted.check(capture(complete), 8) && !interrupted.check(existing, 8);
    }

    private static void temporaryStorage() {
        var clear = capture(Map.of());
        var occupied = new Reading(-1, Mark.TEMPORARY);
        var built = new HashMap<Cell, Reading>();
        PORCH.blocks().forEach((c, p) -> built.put(c, new Reading(p.ordinal() + 1, Mark.PRESENT)));
        var ready = capture(built);
        var review = new BlueprintReview(clear, 51);
        assert review.approve(clear, 51);
        PORCH.blocks().forEach(review::edit);
        review.edit(DOOR, null);
        built.put(DOOR, occupied);
        var snapshot = capture(built);
        assert !review.check(snapshot, 51);
        var waiting = review.inspect(snapshot);
        assert waiting.locked() && !waiting.stale() && !waiting.built() && waiting.count(Mark.MINE) == 16;
        review.edit(DOOR, null);
        assert review.check(ready, 51) && !review.check(ready, 51);

        // Occupying a credited target revokes only that cell. Replacing it without a debit is not a repair.
        built.remove(DOOR);
        built.put(FOOT, occupied);
        var replaced = new BlueprintReview(clear, 52);
        assert replaced.approve(clear, 52);
        PORCH.blocks().forEach(replaced::edit);
        assert replaced.inspect(capture(built)).count(Mark.MINE) == 15;
        assert !replaced.check(ready, 52) && replaced.inspect(ready).count(Mark.OTHER) == 1;
        replaced.edit(FOOT, Paint.COBBLESTONE);
        assert replaced.check(ready, 52);

        for (var reason : new Mark[]{Mark.UNKNOWN, Mark.RESTRICTED}) {
            var denied = new BlueprintReview(clear, 53);
            assert denied.approve(clear, 53);
            PORCH.blocks().forEach(denied::edit);
            assert !denied.check(snapshot, 53) && !denied.stale();
            assert !denied.check(capture(Map.of(DOOR, new Reading(-1, reason))), 53);
            assert denied.stale() && !denied.check(ready, 53);
        }
        var changed = new BlueprintReview(clear, 54);
        assert changed.approve(clear, 54);
        PORCH.blocks().forEach(changed::edit);
        var stranger = new Capture(PORCH, UUID.randomUUID(), "test", 123, false, 12, snapshot.cells());
        assert !changed.check(stranger, 54) && changed.stale() && !changed.check(ready, 54);
    }

    private interface Operation { void run() throws IOException; }

    private static void reject(Operation operation) {
        try {
            operation.run();
            throw new AssertionError("invalid input accepted");
        } catch (IOException | IllegalArgumentException expected) {}
    }
}
