package longlong.worksite;

import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/** Plot-relative geometry only. A draft has no world access or placement authority. */
final class BuildRelayPlan {
    static final int RADIUS = 4, HEIGHT = 7, LIMIT = 30;
    enum Mode { BLIND, FUSION, CLIENT }
    enum Idea { FISH, GATE, BLOOM, BEACON }
    enum Paint {
        STONE, COBBLESTONE, STONE_BRICKS, BRICKS, QUARTZ_BLOCK, GLASS, SEA_LANTERN,
        OAK_PLANKS, BIRCH_PLANKS, SPRUCE_PLANKS, WHITE_WOOL,
        WHITE_CONCRETE, CYAN_CONCRETE, LIGHT_BLUE_CONCRETE, ORANGE_CONCRETE,
        LIME_CONCRETE, PINK_CONCRETE;

        boolean natural() {
            return this == OAK_PLANKS || this == BIRCH_PLANKS || this == SPRUCE_PLANKS || this == WHITE_WOOL;
        }
    }

    record Cell(int x, int y, int z) {
        boolean inside() {
            return x >= -RADIUS && x <= RADIUS && z >= -RADIUS && z <= RADIUS && y >= 0 && y < HEIGHT;
        }

        boolean touches(Cell other) {
            return distance(other) == 1;
        }

        int distance(Cell other) {
            return Math.abs(x - other.x) + Math.abs(y - other.y) + Math.abs(z - other.z);
        }
    }

    record Draft(Idea idea, Paint body, Paint trim, Map<Cell, Paint> blocks, int rotation, Cell joint) {
        Draft timber() {
            var wood = new LinkedHashMap<Cell, Paint>();
            blocks.forEach((c, paint) -> wood.put(c, paint == body ? Paint.OAK_PLANKS : Paint.COBBLESTONE));
            return new Draft(idea, Paint.OAK_PLANKS, Paint.COBBLESTONE, Collections.unmodifiableMap(wood), rotation, joint);
        }

        Draft without(Set<Cell> done) {
            var missing = new LinkedHashMap<>(blocks);
            missing.keySet().removeAll(done);
            return new Draft(idea, body, trim, Collections.unmodifiableMap(missing), rotation, joint);
        }
    }

    private BuildRelayPlan() {}

    static Draft draw(Map<Cell, Paint> hand, Mode mode, Idea brief, int variant, Draft first,
                      Predicate<Cell> free, BiPredicate<Cell, Paint> intact) {
        var xs = hand.keySet().stream().mapToInt(Cell::x).summaryStatistics();
        var zs = hand.keySet().stream().mapToInt(Cell::z).summaryStatistics();
        var ys = hand.keySet().stream().mapToInt(Cell::y).summaryStatistics();
        int dx = xs.getMax() - xs.getMin(), dz = zs.getMax() - zs.getMin();
        boolean tall = ys.getMax() - ys.getMin() > Math.max(dx, dz);
        boolean wood = hand.values().stream().filter(Paint::natural).count() * 2 >= hand.size();
        var anchor = hand.keySet().stream().min(Comparator.comparingInt(Cell::y).reversed()
                .thenComparingDouble(c -> Math.abs(c.x - xs.getAverage()) + Math.abs(c.z - zs.getAverage())))
                .orElseThrow();

        // In fusion a timber start gets machinery; masonry gets something living.
        Idea idea = switch (mode) {
            case CLIENT -> brief;
            case FUSION -> wood ? (tall ? Idea.BEACON : Idea.GATE) : (dx == dz ? Idea.BLOOM : Idea.FISH);
            case BLIND -> tall ? Idea.BEACON : dx != dz ? Idea.FISH : wood ? Idea.BLOOM : Idea.GATE;
        };
        var tested = new HashMap<Cell, Boolean>();
        Predicate<Cell> open = c -> tested.computeIfAbsent(c, free::test);
        // Follow the first accepted design, never the player's sealed answer or a discarded guess.
        // Fusion still switches between engineered and living shapes when the player switches palette.
        if (first != null && variant == 0 && (mode != Mode.FUSION || first.idea == idea)) {
            var joined = extend(hand, anchor, first, open, intact);
            if (joined != null) return joined;
        }
        if (mode == Mode.BLIND) {
            if (first != null) idea = first.idea;
            idea = Idea.values()[(idea.ordinal() + variant) % Idea.values().length];
        }
        if (mode == Mode.FUSION && variant % 2 == 1) {
            idea = switch (idea) {
                case FISH -> Idea.BLOOM;
                case BLOOM -> Idea.FISH;
                case GATE -> Idea.BEACON;
                case BEACON -> Idea.GATE;
            };
        }
        boolean alternate = variant % 2 == 1;
        Paint body = switch (idea) {
            case FISH -> alternate ? Paint.ORANGE_CONCRETE : Paint.LIGHT_BLUE_CONCRETE;
            case BLOOM -> alternate ? Paint.BIRCH_PLANKS : Paint.OAK_PLANKS;
            case GATE -> alternate ? Paint.STONE_BRICKS : Paint.QUARTZ_BLOCK;
            case BEACON -> alternate ? Paint.WHITE_CONCRETE : Paint.CYAN_CONCRETE;
        };
        Paint trim = switch (idea) {
            case FISH -> Paint.WHITE_CONCRETE;
            case BLOOM -> alternate ? Paint.PINK_CONCRETE : Paint.LIME_CONCRETE;
            case GATE -> Paint.CYAN_CONCRETE;
            case BEACON -> Paint.SEA_LANTERN;
        };

        Map<Cell, Paint> best = Map.of();
        int facing = 0;
        for (int side = 0; side < 4; side++) {
            int rotation = (side + variant + (dz > dx ? 1 : 0)) % 4;
            var shape = new Shape(anchor, rotation, body, trim);
            shape.sketch(idea, Math.max(dx, dz) >= 3 || alternate);
            var fit = shape.connected(hand, open);
            if (fit.size() > best.size()) {
                best = fit;
                facing = rotation;
            }
            if (best.size() == LIMIT - hand.size()) break;
        }
        return new Draft(idea, body, trim, Collections.unmodifiableMap(best), facing, null);
    }

    /** A short stepped seam from this hand to a surviving block of the first build. */
    private static Draft extend(Map<Cell, Paint> hand, Cell root, Draft first,
                                Predicate<Cell> free, BiPredicate<Cell, Paint> intact) {
        var joint = first.blocks.keySet().stream().filter(c -> intact.test(c, first.blocks.get(c)))
                .min(Comparator.comparingInt(root::distance)).orElse(null);
        if (joint == null) return null;
        int dx = joint.x - root.x, dz = joint.z - root.z;
        // Local +across points back toward the original work.
        int facing = Math.abs(dx) > Math.abs(dz) ? (dx < 0 ? 1 : 3) : (dz < 0 ? 2 : 0);
        var shape = new Shape(root, facing, first.body, first.trim);
        var p = root;
        while (p.distance(joint) > 1) {
            if (p.y != joint.y) p = new Cell(p.x, p.y + Integer.signum(joint.y - p.y), p.z);
            else if (p.x != joint.x) p = new Cell(p.x + Integer.signum(joint.x - p.x), p.y, p.z);
            else p = new Cell(p.x, p.y, p.z + Integer.signum(joint.z - p.z));
            if (!free.test(p)) return null;
            shape.sketch.put(p, first.body);
        }
        int y = joint.y - root.y;
        switch (first.idea) {
            case FISH -> {
                // Sweep both wings back toward the same tail, even on opposite sides.
                int back = (facing + 2) % 4 == first.rotation ? 1 : -1;
                for (int side : new int[]{-1, 1}) {
                    shape.put(side, y, 2, first.body);
                    shape.put(side, y, 1, side == back ? first.body : first.trim);
                }
                shape.put(2 * back, y, 1, first.trim);
                for (int k = 1; k <= 2; k++) {
                    shape.put(k * back, y, 0, first.body);
                    shape.put(k * back, y, -1, first.trim);
                }
            }
            case GATE -> {
                for (int side : new int[]{-1, 1}) {
                    for (int h = 0; h < 3; h++) shape.put(side, h, 0, h == 1 ? first.trim : first.body);
                    shape.put(side, 3, 0, first.body);
                }
                shape.put(0, 3, 0, first.trim);
            }
            case BLOOM, BEACON -> {
                shape.put(0, 1, 0, first.body);
                shape.put(0, 2, 0, first.trim);
                for (int side : new int[]{-1, 1}) {
                    shape.put(side, 2, 0, first.trim);
                    if (first.idea == Idea.BLOOM) shape.put(0, 2, side, first.trim);
                }
            }
        }
        var fit = shape.connected(hand, free);
        if (fit.isEmpty() || !root.touches(joint) && fit.keySet().stream().noneMatch(joint::touches)) return null;
        return new Draft(first.idea, first.body, first.trim, Collections.unmodifiableMap(fit), facing, joint);
    }

    private static final class Shape {
        final Cell root;
        final int rotation;
        final Paint body, trim;
        final Map<Cell, Paint> sketch = new LinkedHashMap<>();

        Shape(Cell root, int rotation, Paint body, Paint trim) {
            this.root = root;
            this.rotation = rotation;
            this.body = body;
            this.trim = trim;
        }

        void put(int along, int up, int across, Paint paint) {
            int dx = rotation % 2 == 0 ? along : -across;
            int dz = rotation % 2 == 0 ? across : along;
            int sign = rotation < 2 ? 1 : -1;
            var c = new Cell(root.x + sign * dx, root.y + up, root.z + sign * dz);
            if (c.inside()) sketch.put(c, paint);
        }

        void sketch(Idea idea, boolean wide) {
            switch (idea) {
                case FISH -> {
                    // A narrow tail joint, forked tips, white eye and a raised dorsal point.
                    for (int x = -3; x <= 3; x++) put(x, 2, 0, x == 2 ? trim : body);
                    for (int y : new int[]{1, 3}) {
                        for (int x = -1; x <= 2; x++) put(x, y, 0, body);
                        put(-3, y, 0, body);
                        put(-4, y, 0, trim);
                    }
                    put(0, 4, 0, trim);
                    if (wide) put(-1, 4, 0, body);
                    for (int z : new int[]{-1, 1}) put(0, 1, z, body);
                }
                case GATE -> {
                    int span = wide ? 2 : 1;
                    for (int sign : new int[]{-1, 1}) {
                        for (int x = 1; x <= span; x++) put(sign * x, 0, 0, body);
                        for (int y = 1; y <= 3; y++) put(sign * span, y, 0, y == 2 ? trim : body);
                        put(sign * span, 3, 1, trim);
                    }
                    for (int x = 1 - span; x < span; x++) put(x, 3, 0, body);
                    put(0, 4, 0, trim);
                }
                case BLOOM -> {
                    put(0, 1, 0, body);
                    put(0, 2, 0, body);
                    put(0, 3, 0, trim);
                    for (int sign : new int[]{-1, 1}) {
                        put(sign, 2, 0, trim);
                        put(0, 2, sign, trim);
                        put(sign, 3, 0, trim);
                        if (wide) put(2 * sign, 2, 0, trim);
                    }
                }
                case BEACON -> {
                    for (int y = 1; y <= 4; y++) put(0, y, 0, y == 3 ? trim : body);
                    for (int sign : new int[]{-1, 1}) {
                        put(sign, 2, 0, body);
                        put(sign, 3, 0, trim);
                        put(0, 2, sign, body);
                        if (wide) put(0, 3, sign, trim);
                    }
                }
            }
        }

        // Clipping a design at a wall must not leave a detached roof or fins.
        Map<Cell, Paint> connected(Map<Cell, Paint> hand, Predicate<Cell> free) {
            var result = new LinkedHashMap<Cell, Paint>();
            int before;
            do {
                before = result.size();
                for (var entry : sketch.entrySet()) {
                    var cell = entry.getKey();
                    if (result.size() >= LIMIT - hand.size()) return result;
                    if (result.containsKey(cell) || hand.containsKey(cell)) continue;
                    if ((hand.keySet().stream().anyMatch(cell::touches)
                            || result.keySet().stream().anyMatch(cell::touches)) && free.test(cell)) {
                        result.put(cell, entry.getValue());
                    }
                }
            } while (result.size() > before);
            return result;
        }
    }
}
