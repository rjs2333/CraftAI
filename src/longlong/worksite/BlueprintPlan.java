package longlong.worksite;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static longlong.worksite.BuildRelayPlan.*;

/** A complete, oriented selection. Unpainted cells inside the rectangle must stay air. */
record BlueprintPlan(int width, int height, int depth, Map<Cell, Paint> blocks) {
    static final int SPAN = 2 * RADIUS + 1;
    static final int MAX_BLOCKS = LIMIT * BuildRelayGame.MAX_ROUNDS;

    BlueprintPlan {
        if (width < 1 || width > SPAN || depth < 1 || depth > SPAN || height < 1 || height > HEIGHT
                || blocks.isEmpty() || blocks.size() > MAX_BLOCKS) throw new IllegalArgumentException("size");
        var ordered = new LinkedHashMap<Cell, Paint>();
        for (var cell : volume(width, height, depth)) {
            var paint = blocks.get(cell);
            if (paint != null) ordered.put(cell, paint);
        }
        if (ordered.size() != blocks.size()) throw new IllegalArgumentException("outside");
        blocks = Collections.unmodifiableMap(ordered);
    }

    private static List<Cell> volume(int width, int height, int depth) {
        var result = new java.util.ArrayList<Cell>(width * height * depth);
        for (int y = 0; y < height; y++)
            for (int z = 0; z < depth; z++)
                for (int x = 0; x < width; x++)
                    result.add(new Cell(x - width / 2, y, z - depth / 2));
        return List.copyOf(result);
    }

    List<Cell> volume() { return volume(width, height, depth); }

    boolean contains(Cell c) {
        int x = c.x() + width / 2, z = c.z() + depth / 2;
        return x >= 0 && x < width && z >= 0 && z < depth && c.y() >= 0 && c.y() < height;
    }

    // Keep the original relay's centre, but never include the rest of the plot.
    static BlueprintPlan fromRelay(Map<Cell, Paint> sketch) {
        int x = 0, y = 0, z = 0;
        for (var c : sketch.keySet()) {
            x = Math.max(x, Math.abs(c.x()));
            y = Math.max(y, c.y());
            z = Math.max(z, Math.abs(c.z()));
        }
        return new BlueprintPlan(2 * x + 1, y + 1, 2 * z + 1, sketch);
    }

    /** Three clear blocks between the posts, a wool awning and a light over the threshold. */
    static BlueprintPlan porch() {
        var blocks = new LinkedHashMap<Cell, Paint>();
        for (int x : new int[]{-2, 2}) {
            blocks.put(new Cell(x, 0, 0), Paint.COBBLESTONE);
            blocks.put(new Cell(x, 1, 0), Paint.OAK_PLANKS);
            blocks.put(new Cell(x, 2, 0), Paint.OAK_PLANKS);
        }
        for (int x = -2; x <= 2; x++) {
            blocks.put(new Cell(x, 3, 0), x == 0 ? Paint.SEA_LANTERN : Paint.OAK_PLANKS);
            blocks.put(new Cell(x, 3, -1), Paint.WHITE_WOOL);
        }
        return new BlueprintPlan(5, 4, 2, blocks);
    }
}
