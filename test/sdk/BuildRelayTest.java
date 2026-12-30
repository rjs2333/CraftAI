package longlong.worksite;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import static longlong.worksite.BuildRelayGame.*;
import static longlong.worksite.BuildRelayPlan.*;

public final class BuildRelayTest {
    private static final Cell CENTER = new Cell(0, 0, 0);

    /** State-machine tests only. No server, events or vanilla registries are initialized here. */
    private static final class Plot implements Board {
        final Map<Cell, Paint> blocks = new HashMap<>();
        final Set<Cell> blocked = new HashSet<>();
        Runnable duringPlacement, duringRemoval;
        int writes, rejectAt = 1000;

        void seed(BuildRelayGame game, Cell cell, Paint paint) {
            assert blocks.putIfAbsent(cell, paint) == null;
            assert game.edit(cell, paint);
        }

        public boolean free(Cell c) {
            assert c.inside();
            return !blocked.contains(c) && !blocks.containsKey(c);
        }
        public boolean same(Cell c, Paint paint) { return blocks.get(c) == paint; }
        public boolean place(Cell c, Paint paint) {
            assert free(c);
            if (writes == rejectAt) return false;
            if (duringPlacement != null) duringPlacement.run();
            writes++;
            blocks.put(c, paint);
            return true;
        }
        public boolean erase(Cell c, Paint paint) {
            if (duringRemoval != null) duringRemoval.run();
            return !blocked.contains(c) && blocks.remove(c, paint);
        }
    }

    public static void main(String[] args) {
        threeTurns();
        joinedWings();
        handBuilt();
        conflictsAndUndo();
        limitsAndModes();
        System.out.println("PASS relay: three turns + NBT, privacy, shapes, stale/reentrant commands, conflicts, undo and survival hand building");
    }

    private static void handBuilt() {
        var game = new BuildRelayGame(Mode.BLIND, "月台", null, false);
        var plot = new Plot();
        plot.seed(game, CENTER, Paint.STONE);
        var initial = game.preview(plot, Preview.PREVIEW, 41);
        assert initial.idea() == Idea.GATE && !game.check(plot, 41);
        game.preview(plot, Preview.SIMPLE, 42);
        var plan = game.draft();
        assert plan.blocks().keySet().equals(initial.blocks().keySet());
        assert plan.blocks().size() == 12 && plan.blocks().values().stream().filter(p -> p == Paint.OAK_PLANKS).count() == 7;
        assert !game.follow(plot, 41);
        var cell = plan.blocks().keySet().iterator().next();
        plot.blocks.put(cell, plan.body());
        assert !game.follow(plot, 42) && !game.following(); // Already occupied at lock.
        plot.blocks.remove(cell);
        game.preview(plot, Preview.SIMPLE, 43);
        game.expire();
        assert !game.follow(plot, 43);
        game.preview(plot, Preview.SIMPLE, 44);
        assert game.follow(plot, 44) && !game.follow(plot, 44);
        assert game.preview(plot, Preview.AGAIN, 45) == null && game.draft().equals(plan);
        assert game.confirm(plot, 44) == Result.PREVIEW_ONLY && game.undo(plot) == null;
        assert game.finish("未完成") == null && !game.check(plot, 44);
        plot.blocks.putAll(plan.blocks());
        plan.blocks().forEach(game::observed);
        assert !game.check(plot, 44) && game.outline().blocks().equals(plan.blocks()); // A fill isn't a hand use.
        plot.blocks.keySet().removeAll(plan.blocks().keySet());
        for (var e : plan.blocks().entrySet()) {
            if (e.getKey().equals(cell)) continue;
            plot.seed(game, e.getKey(), e.getValue());
            game.observed(e.getKey(), e.getValue());
            game.audit(plot);
        }
        assert game.outline().blocks().equals(Map.of(cell, plan.body()));
        assert game.summary().contains("看这轮") && !game.summary().contains("/craftai") && !game.summary().contains("/ourscraft");
        assert game.summary().contains("还差 1 格") && !game.summary().matches("(?s).*[|\\r\\n].*")
                && !game.summary().contains("月台") && !game.summary().contains("拱门") && game.summary().length() <= 180;
        plot.seed(game, cell, plan.trim());
        assert !game.check(plot, 44);
        plot.blocks.remove(cell);
        game.edit(cell, null);
        plot.seed(game, cell, plan.body());
        assert game.outline().blocks().isEmpty() && game.summary().contains("核对本轮");
        assert game.finish("齐了但未核对") == null && !game.check(plot, 43);
        plot.blocks.remove(cell); // A disappearing block must lose credit even without an event.
        assert !game.check(plot, 44) && game.outline().blocks().size() == 1;
        plot.blocks.put(cell, plan.body());
        assert !game.check(plot, 44);
        plot.blocks.remove(cell);
        game.edit(cell, null);
        plot.seed(game, cell, plan.body());
        assert game.check(plot, 44) && !game.check(plot, 44) && !game.follow(plot, 44);
        assert game.rounds() == 1 && game.last().equals(new Turn(1, Idea.GATE, 0, 0, 12));
        assert game.undo(plot) == null && plot.blocks.size() == 13 && plot.writes == 0;
        var seed = new Cell(0, 0, -3);
        plot.seed(game, seed, Paint.OAK_PLANKS);
        var next = game.preview(plot, Preview.PREVIEW, 50);
        assert next.joint() != null && game.follow(plot, 50);
        var original = plot.blocks.put(next.joint(), Paint.GLASS);
        game.observed(next.joint(), Paint.GLASS);
        plot.blocks.put(next.joint(), original);
        assert !game.following() && !game.check(plot, 50) && game.rounds() == 1;
        assert game.preview(plot, Preview.PREVIEW, 51).equals(next) && game.follow(plot, 51);
        next.blocks().forEach((c, paint) -> plot.seed(game, c, paint));
        assert !game.check(plot, 50) && game.check(plot, 51) && game.rounds() == 2;
        var work = game.finish("木石门");
        var book = new BuildRelayBook();
        var entry = new BuildRelayBook.Entry(work, "minecraft:overworld", 0, 2, 0);
        book.add(entry);
        var data = book.save(new CompoundTag(), null);
        assert BuildRelayBook.load(data, null).entry(1).equals(entry);
        assert work.guess() == Idea.GATE && work.goal().equals("月台") && work.turns().stream()
                .allMatch(t -> t.placed() == 0 && t.undone() == 0 && t.followed() > 0);
        var savedTurn = data.getList("works", Tag.TAG_COMPOUND).getCompound(0)
                .getList("turns", Tag.TAG_COMPOUND).getCompound(0);
        savedTurn.putInt("placed", 1); // A hand-built block cannot also be credited to the partner.
        assert BuildRelayBook.load(data, null).entry(1) == null;

        var other = new BuildRelayGame(Mode.FUSION, "", null, false);
        var site = new Plot();
        site.seed(other, CENTER, Paint.OAK_PLANKS);
        other.preview(site, Preview.PREVIEW, 55);
        assert other.follow(site, 55);
        other.pass();
        assert !other.following() && !other.check(site, 55) && other.finish("放弃") == null;
        var last = new Cell(0, 0, 1);
        site.seed(other, last, Paint.STONE);
        other.preview(site, Preview.PREVIEW, 56);
        assert other.follow(site, 56);
        site.blocks.remove(last);
        assert !other.check(site, 56) && !other.following() && other.rounds() == 0;
    }

    private static void threeTurns() {
        var plot = new Plot();
        var game = new BuildRelayGame(Mode.BLIND, "月台", null, true);
        assert game.preview(plot, Preview.PREVIEW, 1) == null && game.finish("空") == null;
        plot.seed(game, CENTER, Paint.OAK_PLANKS);
        plot.seed(game, new Cell(1, 0, 0), Paint.OAK_PLANKS);
        var first = game.preview(plot, Preview.PREVIEW, 10);
        assert !game.follow(plot, 10) && !game.check(plot, 10);
        assert game.preview(plot, Preview.SIMPLE, 12) == null && game.ticket() == 10;
        assert first.idea() == Idea.FISH && plot.writes == 0;
        var second = game.preview(plot, Preview.AGAIN, 11);
        assert second.idea() != first.idea() && !first.blocks().equals(second.blocks());
        assert game.confirm(plot, 10) == Result.EXPIRED;
        assert !game.summary().contains("月台") && !game.summary().contains("鱼");
        assert game.summary().length() <= 180 && !game.summary().matches("(?s).*[|\\n\\r].*");
        plot.duringPlacement = () -> {
            assert game.confirm(plot, 11) == Result.BUSY;
            assert game.undo(plot) == null && game.finish("重入") == null;
            assert game.preview(plot, Preview.AGAIN, 99) == null;
            game.pass();
        };
        assert game.confirm(plot, 11) == Result.PLACED;
        assert game.confirm(plot, 11) == Result.EXPIRED && plot.writes == second.blocks().size();
        assert game.last().mine() == 2 && game.last().idea() == second.idea();
        plot.duringPlacement = null;
        for (int i = 1; i <= 2; i++) {
            int z = i == 1 ? -3 : 3;
            plot.seed(game, new Cell(0, 0, z), Paint.STONE);
            plot.seed(game, new Cell(0, 1, z), Paint.STONE);
            var draft = game.preview(plot, Preview.PREVIEW, 11 + i);
            assert draft.idea() == second.idea() && draft.joint() != null && game.finish("未确认") == null;
            assert draft.body() == second.body() && draft.trim() == second.trim();
            var before = Map.copyOf(plot.blocks);
            assert game.confirm(plot, 11 + i) == Result.PLACED;
            assert plot.blocks.entrySet().containsAll(before.entrySet());
            assert plot.blocks.entrySet().containsAll(draft.blocks().entrySet());
        }
        var work = game.finish("鱼嘴站");
        assert work.turns().size() == 3 && work.guess() == Idea.FISH && work.goal().equals("月台");
        assert work.turns().stream().mapToInt(Turn::placed).sum() == plot.writes;
        var book = new BuildRelayBook();
        var entry = new BuildRelayBook.Entry(work, "minecraft:overworld", 11, 65, 20);
        book.add(entry);
        var saved = book.save(new CompoundTag(), null);
        var oldTurns = saved.getList("works", Tag.TAG_COMPOUND).getCompound(0).getList("turns", Tag.TAG_COMPOUND);
        for (int i = 0; i < oldTurns.size(); i++) assert !oldTurns.getCompound(i).contains("followed");
        var restored = BuildRelayBook.load(saved, null);
        assert restored.entry(1).equals(entry) && new BuildRelayBook().entry(1) == null;
        for (int i = 0; i < 10; i++) restored.add(new BuildRelayBook.Entry(work, entry.dimension(), i, 5, 2));
        restored = BuildRelayBook.load(restored.save(new CompoundTag(), null), null);
        assert restored.entry(1).x() == 9 && restored.entry(8).x() == 2 && restored.entry(9) == null;
        assert BuildRelayBook.validName("鱼嘴站 2") && !BuildRelayBook.validName("竖|线");
        assert !BuildRelayBook.validName("月\n台") && !BuildRelayBook.validName("§k名字");
        assert !BuildRelayBook.validName("鱼".repeat(25)) && !BuildRelayBook.validName(" ");
    }

    private static void joinedWings() {
        var plot = new Plot();
        var game = new BuildRelayGame(Mode.BLIND, "车站", null, true);
        for (int x = -1; x <= 1; x++) plot.seed(game, new Cell(x, 0, 0), Paint.OAK_PLANKS);
        var fish = game.preview(plot, Preview.PREVIEW, 1);
        assert fish.idea() == Idea.FISH && fish.blocks().size() == 22 && fish.joint() == null;
        assert fish.blocks().get(new Cell(2, 2, 0)) == Paint.WHITE_CONCRETE;
        assert !fish.blocks().containsKey(new Cell(-4, 2, 0)); // fork, not a solid tail
        assert game.confirm(plot, 1) == Result.PLACED;
        for (int side : new int[]{-1, 1}) {
            var seed = new Cell(0, 0, 3 * side);
            plot.seed(game, seed, side == -1 ? Paint.STONE : Paint.OAK_PLANKS);
            if (side == -1) plot.seed(game, new Cell(0, 1, -3), Paint.STONE);
            var wing = game.preview(plot, Preview.PREVIEW, 2);
            assert wing.idea() == Idea.FISH && wing.blocks().size() == (side == -1 ? 10 : 11);
            assert wing.joint().equals(new Cell(0, 1, side)) && fish.blocks().containsKey(wing.joint());
            assert wing.blocks().get(new Cell(-2, 1, 4 * side)) == fish.trim();
            assert wing.blocks().get(new Cell(0, 1, 2 * side)) == fish.body();
            assert wing.blocks().values().stream().allMatch(p -> p == fish.body() || p == fish.trim());
            if (side == -1) {
                var other = game.preview(plot, Preview.AGAIN, 3);
                assert other.idea() != fish.idea() && !other.blocks().equals(wing.blocks());
                assert game.confirm(plot, 2) == Result.EXPIRED;
                for (int n = 4; n <= 6; n++) game.preview(plot, Preview.AGAIN, n);
                assert game.draft().equals(wing);
                plot.blocks.put(wing.joint(), Paint.STONE);
                assert game.confirm(plot, 6) == Result.CONFLICT && plot.writes == 22;
                plot.blocks.put(wing.joint(), fish.blocks().get(wing.joint()));
                game.preview(plot, Preview.PREVIEW, 7);
                assert game.confirm(plot, 7) == Result.PLACED;
                assert game.undo(plot).removed() == 10 && game.rounds() == 1;
                assert game.preview(plot, Preview.PREVIEW, 8).equals(wing);
            }
            assert game.confirm(plot, game.ticket()) == Result.PLACED;
        }
        assert plot.blocks.size() == 49;
        var joined = new HashSet<Cell>();
        joined.add(CENTER);
        while (joined.addAll(plot.blocks.keySet().stream()
                .filter(c -> joined.stream().anyMatch(c::touches)).toList())) {}
        assert joined.equals(plot.blocks.keySet()) : "all three turns must form one build";
        var work = game.finish("鱼嘴站");
        assert work.turns().stream().allMatch(t -> t.idea() == Idea.FISH);
        assert work.goal().equals("车站") && work.guess() == Idea.FISH;
    }

    private static void conflictsAndUndo() {
        var plot = new Plot();
        var game = new BuildRelayGame(Mode.CLIENT, "", Idea.BLOOM, true);
        plot.seed(game, CENTER, Paint.STONE);
        var draft = game.preview(plot, Preview.PREVIEW, 1);
        var cells = draft.blocks().keySet().stream().toList();
        plot.blocked.add(cells.getLast());
        assert game.confirm(plot, 1) == Result.CONFLICT && plot.writes == 0;
        plot.blocked.clear();
        assert game.confirm(plot, 1) == Result.EXPIRED;
        game.preview(plot, Preview.PREVIEW, 2);
        plot.blocks.put(cells.getLast(), Paint.BRICKS);
        assert game.confirm(plot, 2) == Result.CONFLICT && plot.writes == 0;
        assert plot.blocks.get(cells.getLast()) == Paint.BRICKS;
        plot.blocks.remove(cells.getLast());
        game.preview(plot, Preview.PREVIEW, 3);
        plot.blocks.put(CENTER, Paint.BRICKS);
        assert game.confirm(plot, 3) == Result.CONFLICT && plot.writes == 0;
        game.audit(plot);
        assert game.mine() == 0 && !game.edit(CENTER, Paint.STONE);

        var seed = new Cell(1, 0, -1);
        plot.seed(game, seed, Paint.OAK_PLANKS);
        var accepted = game.preview(plot, Preview.PREVIEW, 4);
        assert game.confirm(plot, 4) == Result.PLACED;
        var added = accepted.blocks().keySet().stream().toList();
        var same = added.getFirst();
        var replaced = added.get(1);
        var unsafe = added.get(2);
        game.edit(same, null);
        assert !game.edit(same, plot.blocks.get(same)); // same-material replacement belongs to the player
        plot.blocks.put(replaced, Paint.GLASS);
        plot.blocked.add(unsafe);
        plot.duringRemoval = () -> {
            assert game.undo(plot) == null;
            assert game.confirm(plot, 4) == Result.BUSY;
        };
        var removed = game.undo(plot);
        assert removed.removed() == added.size() - 3 && removed.skipped() == 3;
        assert game.last().undone() == removed.removed();
        assert plot.blocks.containsKey(same) && plot.blocks.containsKey(unsafe);
        assert plot.blocks.get(replaced) == Paint.GLASS && plot.blocks.containsKey(seed);
        assert game.undo(plot) == null;
        plot.duringRemoval = null;
        plot.seed(game, new Cell(-2, 0, 0), Paint.GLASS);
        game.preview(plot, Preview.AGAIN, 5);
        plot.rejectAt = plot.writes + 2;
        assert game.confirm(plot, 5) == Result.PARTIAL && game.last().placed() == 2;
        assert game.undo(plot).removed() == 2 && game.mine() == 1 && game.rounds() == 1;
        assert game.undo(plot) == null;
        game.preview(plot, Preview.PREVIEW, 6);
        game.pass();
        assert game.confirm(plot, 6) == Result.EXPIRED && game.mine() == 0;
    }

    private static void limitsAndModes() {
        var plot = new Plot();
        var game = new BuildRelayGame(Mode.FUSION, "", null, false);
        assert !game.edit(new Cell(5, 0, 0), Paint.GLASS);
        assert !game.edit(new Cell(1, 0, 1), null);
        assert !game.edit(new Cell(1, 0, 1), Paint.GLASS);
        plot.seed(game, CENTER, Paint.OAK_PLANKS);
        var draft = game.preview(plot, Preview.PREVIEW, 1);
        assert draft.idea() == Idea.GATE && game.confirm(plot, 1) == Result.PREVIEW_ONLY;
        assert game.undo(plot) == null && plot.writes == 0;
        assert game.preview(plot, Preview.AGAIN, 2).idea() == Idea.BEACON;
        plot.seed(game, new Cell(0, 0, 2), Paint.GLASS);
        assert game.draft() == null;
        game.pass();
        plot.seed(game, new Cell(0, 0, -2), Paint.STONE);
        assert game.preview(plot, Preview.PREVIEW, 3).idea() == Idea.BLOOM;

        var full = new BuildRelayGame(Mode.CLIENT, "", Idea.FISH, true);
        var field = new Plot();
        for (int i = 0; i < LIMIT - 1; i++)
            field.seed(full, new Cell(i % 9 - 4, 0, i / 9 - 4), Paint.STONE);
        assert !full.edit(CENTER, Paint.STONE);
        var last = full.preview(field, Preview.PREVIEW, 4);
        assert last.blocks().size() == 1 && full.confirm(field, 4) == Result.PLACED;
        assert full.last().placed() + full.last().mine() == LIMIT;

        for (var idea : Idea.values()) {
            var hand = new LinkedHashMap<Cell, Paint>();
            hand.put(new Cell(-4, 0, 4), Paint.GLASS);
            var normal = draw(hand, Mode.CLIENT, idea, 0, null, c -> true, plot::same);
            var other = draw(hand, Mode.CLIENT, idea, 1, null, c -> true, plot::same);
            assert normal.idea() == other.idea() && !normal.blocks().equals(other.blocks());
            var connected = new HashSet<>(hand.keySet());
            for (var cell : normal.blocks().keySet()) {
                assert cell.inside() && connected.stream().anyMatch(cell::touches) && connected.add(cell);
            }
            assert draw(hand, Mode.CLIENT, idea, 0, null, c -> false, plot::same).blocks().isEmpty();
        }
    }
}
