package longlong.worksite;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import longlong.worksite.ShoreData.Animation;
import longlong.worksite.ShoreData.Frame;

/**
 * Bounded, opaque RGB subset of Pixelbolt 0.27.0 recipe v1.
 * Rasterization adapted from src/recipe.js and src/craft.js (traceLine).
 * Copyright (c) 2026 PixelForge contributors, MIT license.
 */
public final class Pixelbolt {
    private static final Pattern NAME = Pattern.compile("[a-zA-Z][a-zA-Z0-9_-]{0,63}");
    private static final Pattern RESERVED = Pattern.compile("(?i)con|prn|aux|nul|com[1-9]|lpt[1-9]");
    private static final Pattern RGB = Pattern.compile("#[a-fA-F0-9]{6}");
    private static final int SIDE = 64;
    private static final char EMPTY = '.';

    private final int width, height;
    private final List<String> colors = new ArrayList<>();
    private final Map<String, Character> palette = new HashMap<>();
    private final Map<Character, Character> cells = new HashMap<>();
    private final Map<String, String[]> symbols = new HashMap<>();
    private int work = 1 << 20;
    private int operations = 4096;

    private Pixelbolt(int width, int height) {
        this.width = width;
        this.height = height;
    }

    public static Animation compile(JsonObject recipe) {
        fields(recipe, "version", "name", "width", "height", "palette", "background", "symbols", "frames", "animations");
        number(recipe, "version", 1, 1);
        name(string(recipe.get("name")));
        return new Pixelbolt(number(recipe, "width", 1, SIDE), number(recipe, "height", 1, SIDE)).render(recipe);
    }

    private Animation render(JsonObject recipe) {
        var frames = array(recipe.get("frames"), 1, 16);
        if (recipe.has("palette")) {
            for (var e : dictionary(recipe.get("palette"), 64).entrySet()) {
                String key = e.getKey();
                if (key.isEmpty() || key.length() > 64 || key.equals("$ref") || key.equals("transparent")
                        || key.equals(".") || key.equals(" ")) throw new IllegalArgumentException("palette key");
                char index = literal(string(e.getValue()));
                palette.put(key, index);
                if (key.length() == 1) cells.put(key.charAt(0), index);
            }
        }
        char background = recipe.has("background") ? color(recipe, "background") : EMPTY;
        if (recipe.has("symbols")) {
            for (var e : dictionary(recipe.get("symbols"), 64).entrySet()) {
                symbols.put(name(e.getKey()), rows(e.getValue()));
            }
        }

        var names = new HashSet<String>();
        var rendered = new LinkedHashMap<String, Frame>();
        for (var value : frames) {
            var frame = object(value);
            fields(frame, "name", "duration", "from", "translate", "flipX", "flipY", "wrap", "ops", "layers", "pixels");
            String id = name(string(frame.get("name")));
            if (!names.add(id.toLowerCase(Locale.ROOT))) throw new IllegalArgumentException("duplicate frame");
            int duration = frame.has("duration") ? number(frame, "duration", 100, 10000) : 100;
            Frame source = null;
            if (frame.has("from")) {
                source = rendered.get(string(frame.get("from")));
                if (source == null) throw new IllegalArgumentException("from must name an earlier frame");
            }
            char[] canvas = base(frame, source, background);
            draw(canvas, frame);
            if (frame.has("layers")) {
                for (var layer : array(frame.get("layers"), 0, 64)) composite(canvas, object(layer));
            }
            if (frame.has("pixels")) {
                var pixels = array(frame.get("pixels"), 0, 4096);
                count(pixels.size());
                for (var item : pixels) {
                    var pixel = object(item);
                    fields(pixel, "x", "y", "color");
                    int x = number(pixel, "x", 0, width - 1), y = number(pixel, "y", 0, height - 1);
                    canvas[y * width + x] = color(pixel, "color");
                }
            }
            var rows = new ArrayList<String>(height);
            for (int y = 0; y < height; y++) rows.add(new String(canvas, y * width, width));
            rendered.put(id, new Frame(duration, List.copyOf(rows)));
        }
        if (colors.isEmpty()) throw new IllegalArgumentException("no RGB colors");
        var sequence = recipe.has("animations") ? playback(recipe.get("animations"), rendered) : List.copyOf(rendered.values());
        return new Animation(List.copyOf(colors), sequence);
    }

    // Shore has exactly one looping timeline. Do not silently select a clip or turn stills into an animation.
    private static List<Frame> playback(JsonElement value, Map<String, Frame> frames) {
        var clips = dictionary(value, 1);
        if (clips.size() != 1) throw new IllegalArgumentException("expected one animation");
        var entry = clips.entrySet().iterator().next();
        name(entry.getKey());
        var clip = object(entry.getValue());
        fields(clip, "frames", "direction", "loop");
        if (!flag(clip, "loop", true)) throw new IllegalArgumentException("non-looping animation");
        var result = new ArrayList<Frame>();
        for (var ref : array(clip.get("frames"), 1, 16)) {
            var frame = frames.get(string(ref));
            if (frame == null) throw new IllegalArgumentException("unknown frame");
            result.add(frame);
        }
        switch (clip.has("direction") ? string(clip.get("direction")) : "forward") {
            case "forward" -> {}
            case "reverse" -> Collections.reverse(result);
            case "pingpong" -> {
                if (result.size() > 9) throw new IllegalArgumentException("pingpong exceeds 16 frames");
                for (int i = result.size() - 2; i > 0; i--) result.add(result.get(i));
            }
            default -> throw new IllegalArgumentException("direction");
        }
        return List.copyOf(result);
    }

    // Frame transforms apply only to the inherited image or background, before any new ops.
    private char[] base(JsonObject frame, Frame source, char background) {
        int dx = 0, dy = 0;
        if (frame.has("translate")) {
            var pair = array(frame.get("translate"), 2, 2);
            dx = integer(pair.get(0), -4096, 4096);
            dy = integer(pair.get(1), -4096, 4096);
        }
        boolean flipX = flag(frame, "flipX", false), flipY = flag(frame, "flipY", false);
        boolean wrap = flag(frame, "wrap", false);
        spend(width * height);
        char[] canvas = new char[width * height];
        Arrays.fill(canvas, EMPTY);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int px = (flipX ? width - 1 - x : x) + dx, py = (flipY ? height - 1 - y : y) + dy;
                if (wrap) {
                    px = Math.floorMod(px, width);
                    py = Math.floorMod(py, height);
                }
                put(canvas, px, py, source == null ? background : source.rows().get(y).charAt(x));
            }
        }
        return canvas;
    }

    private void composite(char[] canvas, JsonObject layer) {
        fields(layer, "name", "visible", "x", "y", "ops");
        if (layer.has("name")) name(string(layer.get("name")));
        boolean visible = flag(layer, "visible", true);
        int dx = offset(layer, "x"), dy = offset(layer, "y");
        // Clip and erase locally first. Even hidden layers must pass validation and the work budget.
        spend(2 * canvas.length);
        char[] local = new char[canvas.length];
        Arrays.fill(local, EMPTY);
        draw(local, layer);
        if (!visible) return;
        for (int i = 0; i < local.length; i++) put(canvas, i % width + dx, i / width + dy, local[i]);
    }

    private void draw(char[] canvas, JsonObject owner) {
        if (!owner.has("ops")) return;
        var ops = array(owner.get("ops"), 0, 2048);
        count(ops.size());
        for (var value : ops) {
            var op = object(value);
            String kind = string(op.get("op"));
            int x = offset(op, "x"), y = offset(op, "y");
            switch (kind) {
                case "pixel" -> {
                    fields(op, "op", "x", "y", "color");
                    spend(1);
                    put(canvas, x, y, color(op, "color"));
                }
                case "line" -> {
                    fields(op, "op", "x", "y", "x2", "y2", "color");
                    line(canvas, x, y, number(op, "x2", -4096, 4096), number(op, "y2", -4096, 4096), color(op, "color"));
                }
                case "rect", "ellipse", "clear" -> box(canvas, op, kind, x, y);
                case "grid", "stamp" -> stamp(canvas, op, kind.equals("grid"), x, y);
                case "replace" -> {
                    fields(op, "op", "from", "to");
                    char from = color(op, "from"), to = color(op, "to");
                    spend(canvas.length);
                    for (int i = 0; i < canvas.length; i++) if (canvas[i] == from) canvas[i] = to;
                }
                case "fill" -> {
                    fields(op, "op", "x", "y", "color");
                    fill(canvas, x, y, color(op, "color"));
                }
                default -> throw new IllegalArgumentException("unsupported operation: " + kind);
            }
        }
    }

    private void put(char[] canvas, int x, int y, char c) {
        if (c != EMPTY && x >= 0 && y >= 0 && x < width && y < height) canvas[y * width + x] = c;
    }

    private void line(char[] canvas, int x, int y, int x2, int y2, char c) {
        int dx = Math.abs(x2 - x), dy = -Math.abs(y2 - y);
        int sx = x < x2 ? 1 : -1, sy = y < y2 ? 1 : -1;
        spend(Math.max(dx, -dy) + 1);
        int error = dx + dy;
        while (true) {
            put(canvas, x, y, c);
            if (x == x2 && y == y2) return;
            int twice = 2 * error;
            if (twice >= dy) { error += dy; x += sx; }
            if (twice <= dx) { error += dx; y += sy; }
        }
    }

    private void box(char[] canvas, JsonObject op, String kind, int x, int y) {
        boolean clear = kind.equals("clear"), ellipse = kind.equals("ellipse");
        if (clear) fields(op, "op", "x", "y", "w", "h");
        else fields(op, "op", "x", "y", "w", "h", "color", "filled");
        int w = number(op, "w", 1, 512), h = number(op, "h", 1, 512);
        char c = clear ? EMPTY : color(op, "color");
        boolean filled = flag(op, "filled", true);
        spend(w * h);
        for (int j = Math.max(0, -y); j < Math.min(h, height - y); j++) {
            for (int i = Math.max(0, -x); i < Math.min(w, width - x); i++) {
                if (ellipse) {
                    if (!inside(i, j, w, h)) continue;
                    if (!filled && inside(i - 1, j, w, h) && inside(i + 1, j, w, h)
                            && inside(i, j - 1, w, h) && inside(i, j + 1, w, h)) continue;
                } else if (!filled && i != 0 && i != w - 1 && j != 0 && j != h - 1) continue;
                if (clear || c != EMPTY) canvas[(y + j) * width + x + i] = c;
            }
        }
    }

    private static boolean inside(int x, int y, int w, int h) {
        double u = (2.0 * x + 1 - w) / w, v = (2.0 * y + 1 - h) / h;
        return u * u + v * v <= 1;
    }

    private void fill(char[] canvas, int x, int y, char c) {
        if (x < 0 || y < 0 || x >= width || y >= height) throw new IllegalArgumentException("fill seed");
        spend(canvas.length);
        int seed = y * width + x;
        char target = canvas[seed];
        if (target == c) return;
        // Mark on enqueue so each cell occupies at most one slot.
        int[] queue = new int[canvas.length];
        queue[0] = seed;
        canvas[seed] = c;
        int end = 1;
        for (int start = 0; start < end; start++) {
            int i = queue[start];
            if (i % width > 0 && canvas[i - 1] == target) { canvas[i - 1] = c; queue[end++] = i - 1; }
            if (i % width + 1 < width && canvas[i + 1] == target) { canvas[i + 1] = c; queue[end++] = i + 1; }
            if (i >= width && canvas[i - width] == target) { canvas[i - width] = c; queue[end++] = i - width; }
            if (i + width < canvas.length && canvas[i + width] == target) { canvas[i + width] = c; queue[end++] = i + width; }
        }
    }

    private String[] rows(JsonElement value) {
        var input = array(value, 1, SIDE);
        String[] rows = new String[input.size()];
        for (int y = 0; y < rows.length; y++) {
            String row = string(input.get(y));
            if (row.isEmpty() || (y > 0 && row.length() != rows[0].length())) {
                throw new IllegalArgumentException("empty or uneven grid");
            }
            spend(row.length());
            for (int x = 0; x < row.length(); x++) {
                char key = row.charAt(x);
                if (key != '.' && key != ' ' && (Character.isSurrogate(key) || !cells.containsKey(key))) {
                    throw new IllegalArgumentException("unknown grid character");
                }
            }
            rows[y] = row;
        }
        return rows;
    }

    private void stamp(char[] canvas, JsonObject op, boolean inline, int x, int y) {
        fields(op, "op", "x", "y", inline ? "rows" : "symbol", "flipX", "flipY", "rotate", "scale", "remap");
        String[] grid = inline ? rows(op.get("rows")) : symbols.get(string(op.get("symbol")));
        if (grid == null) throw new IllegalArgumentException("unknown symbol");
        int w = grid[0].length(), h = grid.length;
        int scale = op.has("scale") ? number(op, "scale", 1, 16) : 1;
        int rotate = op.has("rotate") ? number(op, "rotate", 0, 270) : 0;
        if (rotate % 90 != 0) throw new IllegalArgumentException("rotate");
        boolean flipX = flag(op, "flipX", false), flipY = flag(op, "flipY", false);
        spend(w * h * scale * scale);
        var ink = cells;
        if (op.has("remap")) {
            ink = new HashMap<>(cells);
            for (var e : dictionary(op.get("remap"), 64).entrySet()) {
                String key = e.getKey();
                if (key.length() != 1 || key.equals(".") || key.equals(" ")) throw new IllegalArgumentException("remap key");
                ink.put(key.charAt(0), resolve(string(e.getValue())));
            }
        }
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) {
                char c = ink.getOrDefault(grid[j].charAt(i), EMPTY);
                if (c == EMPTY) continue;
                int u = flipX ? w - 1 - i : i, v = flipY ? h - 1 - j : j;
                int px = u, py = v;
                switch (rotate) {
                    case 90 -> { px = h - 1 - v; py = u; }
                    case 180 -> { px = w - 1 - u; py = h - 1 - v; }
                    case 270 -> { px = v; py = w - 1 - u; }
                }
                for (int sy = 0; sy < scale; sy++) {
                    for (int sx = 0; sx < scale; sx++) put(canvas, x + px * scale + sx, y + py * scale + sy, c);
                }
            }
        }
    }

    private char color(JsonObject op, String key) {
        return resolve(string(op.get(key)));
    }

    private char resolve(String value) {
        Character index = palette.get(value);
        return index != null ? index : literal(value);
    }

    private char literal(String value) {
        if (value.equals("transparent")) return EMPTY;
        if (!RGB.matcher(value).matches()) throw new IllegalArgumentException("expected palette key or #RRGGBB");
        for (int i = 0; i < colors.size(); i++) {
            if (colors.get(i).equalsIgnoreCase(value)) return ShoreData.DIGITS.charAt(i);
        }
        if (colors.size() >= 64) throw new IllegalArgumentException("too many colors");
        colors.add(value);
        return ShoreData.DIGITS.charAt(colors.size() - 1);
    }

    private void spend(int amount) {
        work -= amount;
        if (work < 0) throw new IllegalArgumentException("pixel budget");
    }

    private void count(int amount) {
        operations -= amount;
        if (operations < 0) throw new IllegalArgumentException("operation budget");
    }

    private static JsonObject object(JsonElement value) {
        if (value == null || !value.isJsonObject()) throw new IllegalArgumentException("expected object");
        return value.getAsJsonObject();
    }

    private static JsonObject dictionary(JsonElement value, int max) {
        var map = object(value);
        if (map.size() > max) throw new IllegalArgumentException("too many entries");
        return map;
    }

    private static void fields(JsonObject obj, String... allowed) {
        if (obj == null || obj.size() > allowed.length) throw new IllegalArgumentException("invalid object");
        var keys = List.of(allowed);
        for (var e : obj.entrySet()) {
            if (!keys.contains(e.getKey()) || e.getValue().isJsonNull()) throw new IllegalArgumentException("unknown or null field");
        }
    }

    private static JsonArray array(JsonElement value, int min, int max) {
        if (value == null || !value.isJsonArray()) throw new IllegalArgumentException("expected array");
        var items = value.getAsJsonArray();
        if (items.size() < min || items.size() > max) throw new IllegalArgumentException("array size");
        return items;
    }

    private static String string(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                || value.getAsString().length() > 64) throw new IllegalArgumentException("expected short string");
        return value.getAsString();
    }

    private static String name(String value) {
        if (value.length() > 64 || !NAME.matcher(value).matches() || RESERVED.matcher(value).matches()) {
            throw new IllegalArgumentException("invalid name");
        }
        return value;
    }

    private static boolean flag(JsonObject obj, String key, boolean fallback) {
        if (!obj.has(key)) return fallback;
        var value = obj.get(key);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException(key);
        return value.getAsBoolean();
    }

    private static int offset(JsonObject obj, String key) {
        return obj.has(key) ? number(obj, key, -4096, 4096) : 0;
    }

    private static int number(JsonObject obj, String key, int min, int max) {
        return integer(obj.get(key), min, max);
    }

    private static int integer(JsonElement value, int min, int max) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("expected integer");
        }
        // Do not let Gson truncate fractions or wrap a long to an in-range int.
        String text = value.getAsString();
        if (text.length() > 32) throw new IllegalArgumentException("number too long");
        try {
            BigDecimal decimal = new BigDecimal(text);
            if (decimal.scale() < -32 || decimal.scale() > 32) throw new IllegalArgumentException("exponent");
            int n = decimal.intValueExact();
            if (n < min || n > max) throw new IllegalArgumentException("integer out of range");
            return n;
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException("expected integer", ex);
        }
    }
}
