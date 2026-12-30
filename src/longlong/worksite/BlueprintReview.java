package longlong.worksite;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static longlong.worksite.BuildRelayPlan.*;

/** One approval and its surviving receipts. No write-capable board, no saved authority. */
final class BlueprintReview {
    enum Mark {
        CLEAR, OPEN, BLOCKED, WRONG, TEMPORARY, UNKNOWN, RESTRICTED, PRESENT, OTHER, MINE;

        boolean exact() { return this == PRESENT || this == OTHER || this == MINE; }
        boolean unknown() { return this == UNKNOWN || this == RESTRICTED; }
    }

    /** Relative side and a block translation key only. Never include container or entity data. */
    record Obstacle(String side, String blockKey) {}
    record Reading(int stateId, Mark mark, Obstacle obstacle) {
        Reading(int stateId, Mark mark) { this(stateId, mark, null); }
    }

    /** Exact native state IDs, including the negative space. This binding stays server-side. */
    record Capture(BlueprintPlan plan, UUID owner, String dimension, long center, boolean creative,
                   int floorState, Map<Cell, Reading> cells) {
        Capture { cells = Map.copyOf(cells); }

        boolean sameSite(Capture other) {
            return owner.equals(other.owner) && dimension.equals(other.dimension) && center == other.center
                    && creative == other.creative && floorState == other.floorState && plan.equals(other.plan);
        }

        boolean clear() {
            return floorState >= 0 && cells.size() == plan.width() * plan.height() * plan.depth()
                    && cells.values().stream().allMatch(r -> r.mark == Mark.CLEAR || r.mark == Mark.OPEN);
        }
    }

    record Supply(Paint paint, int total, int built, int mine, int stock, int unknown) {
        int need() { return unknown == 0 ? total - built : -1; }
        int shortage() { return unknown == 0 ? Math.max(0, need() - stock) : -1; }
    }

    record Report(Map<Cell, Mark> marks, boolean locked, boolean stale, Map<Cell, Obstacle> obstacles) {
        int count(Mark... select) {
            var set = EnumSet.noneOf(Mark.class);
            java.util.Collections.addAll(set, select);
            return (int) marks.values().stream().filter(set::contains).count();
        }

        boolean clear() {
            return !stale && marks.values().stream().allMatch(m -> m == Mark.CLEAR || m == Mark.OPEN);
        }

        boolean built() { return !stale && marks.values().stream().allMatch(m -> m == Mark.CLEAR || m.exact()); }

        boolean prebuilt() { return !locked && !stale && marks.containsValue(Mark.PRESENT); }

        boolean handBuilt() { return locked && built() && marks.values().stream().allMatch(m -> m == Mark.CLEAR || m == Mark.MINE); }

        List<Supply> supplies(BlueprintPlan plan, Map<Paint, Integer> inventory) {
            var rows = new ArrayList<Supply>();
            for (var paint : plan.blocks().values().stream().distinct().toList()) {
                int total = 0, built = 0, mine = 0, unknown = 0;
                for (var e : plan.blocks().entrySet()) {
                    if (e.getValue() != paint) continue;
                    var mark = marks.get(e.getKey());
                    total++;
                    if (mark.exact()) built++;
                    if (mark == Mark.MINE) mine++;
                    if (mark.unknown()) unknown++;
                }
                rows.add(new Supply(paint, total, built, mine, inventory.getOrDefault(paint, 0), unknown));
            }
            return List.copyOf(rows);
        }
    }

    private final Capture initial;
    private static final Cell FLOOR = new Cell(0, -1, 0);
    private final int selectionHash;
    private final Set<Cell> witnessed = new HashSet<>();
    private boolean locked, stale;
    final int ticket;

    BlueprintReview(Capture initial, int ticket) {
        this.initial = initial;
        this.selectionHash = initial.hashCode();
        this.ticket = ticket;
    }

    boolean locked() { return locked; }
    boolean stale() { return stale; }
    void expire() { stale = true; }

    boolean approve(Capture current, int code) {
        if (code != ticket || initial.creative || locked || stale) return false;
        // Never accept a fingerprint alone. A different file, air cell or site requires a fresh preview.
        if (selectionHash != current.hashCode() || !initial.equals(current)) stale = true;
        if (stale || !initial.clear()) return false;
        locked = true;
        return true;
    }

    /** Only the relay's post-debit, post-cancellation single-block receipt supplies a non-null paint. */
    void edit(Cell cell, Paint receipt) {
        if (FLOOR.equals(cell)) stale = true;
        if (!initial.cells.containsKey(cell)) return;
        if (!locked) stale = true;
        else if (!stale && receipt != null && initial.plan.blocks().get(cell) == receipt) witnessed.add(cell);
        else witnessed.remove(cell);
    }

    void observed(Cell cell, int stateId, Paint actual) {
        if (FLOOR.equals(cell) && stateId != initial.floorState) stale = true;
        var previous = initial.cells.get(cell);
        if (previous == null) return;
        if (!locked && stateId != previous.stateId) stale = true;
        if (actual != initial.plan.blocks().get(cell)) witnessed.remove(cell);
    }

    Report inspect(Capture current) {
        if (!initial.sameSite(current) || current.floorState < 0 || !current.cells.keySet().equals(initial.cells.keySet())
                || current.cells.values().stream().anyMatch(r -> r.mark.unknown()))
            stale = true;
        var marks = new LinkedHashMap<Cell, Mark>();
        var obstacles = new LinkedHashMap<Cell, Obstacle>();
        for (var e : initial.cells.entrySet()) {
            var c = e.getKey();
            var reading = current.cells.get(c);
            var mark = reading == null ? Mark.UNKNOWN : reading.mark;
            if (reading != null && reading.obstacle != null) obstacles.put(c, reading.obstacle);
            if (!locked && (reading == null || reading.stateId != e.getValue().stateId)) stale = true;
            if (!locked && e.getValue().mark == Mark.BLOCKED && mark != Mark.BLOCKED) stale = true;
            // A known temporary obstruction suspends verification, not the whole approval.
            // Any prior receipt at this exact cell is still irrevocably lost.
            if (mark != Mark.PRESENT) witnessed.remove(c);
            else if (witnessed.contains(c) && !stale) mark = Mark.MINE;
            else if (e.getValue().mark != Mark.PRESENT) mark = Mark.OTHER;
            marks.put(c, mark);
        }
        return new Report(Map.copyOf(marks), locked, stale, Map.copyOf(obstacles));
    }

    boolean check(Capture current, int code) {
        if (!locked || code != ticket || !inspect(current).handBuilt()
                || witnessed.size() != initial.plan.blocks().size()) return false;
        locked = false;
        stale = true;
        return true;
    }
}
