package longlong.worksite;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import longlong.worksite.ShoreData.Animation;
import longlong.worksite.ShoreData.Art;

/** Compile a bounded recipe once, at edit time. No path, network or executable input. */
public final class ShoreRecipe {
    private ShoreRecipe() {}
    public static final int MAX_CHARS = 32768;

    public static Art compile(String title, String story, String source) {
        if (source == null || source.length() > MAX_CHARS) throw new IllegalArgumentException("size");
        try {
            var tree = JsonParser.parseString(source);
            if (!tree.isJsonObject()) throw new IllegalArgumentException("object");
            return compile(title, story, tree.getAsJsonObject());
        } catch (JsonParseException malformed) {
            throw new IllegalArgumentException("recipe", malformed);
        }
    }

    static Art compile(String title, String story, JsonObject recipe) {
        var animation = Pixelbolt.compile(recipe);
        String source = recipe.toString();
        if (source.length() > MAX_CHARS) throw new IllegalArgumentException("size");
        return poster(title, story, animation, source);
    }

    /** A v1 display receives a small, opaque still. The original recipe and all frames stay in the save. */
    private static Art poster(String title, String story, Animation animation, String source) {
        for (var frame : animation.frames()) {
            var pixels = frame.rows();
            int width = pixels.getFirst().length(), height = pixels.size();
            double scale = Math.max(1, Math.max(width, height) / 32.0);
            int w = (int)Math.ceil(width / scale), h = (int)Math.ceil(height / scale);
            var rows = new ArrayList<String>();
            var colors = new ArrayList<String>();
            for (int y = 0; y < h; y++) {
                var row = new StringBuilder();
                for (int x = 0; x < w; x++) {
                    char c = '.';
                    for (int v = (int)(y * scale); c == '.' && v < Math.min(height, (int)((y+1)*scale)); v++) {
                        for (int u = (int)(x * scale); u < Math.min(width, (int)((x+1)*scale)); u++) {
                            c = pixels.get(v).charAt(u);
                            if (c != '.') break;
                        }
                    }
                    if (c == '.') row.append('.');
                    else row.append(index(colors, animation.colors().get(ShoreData.DIGITS.indexOf(c))));
                }
                rows.add(row.toString());
            }
            if (!colors.isEmpty()) return new Art(title, story, List.copyOf(rows), List.copyOf(colors), animation, source);
        }
        throw new IllegalArgumentException("empty drawing");
    }

    private static int index(List<String> colors, String color) {
        int exact = colors.indexOf(color);
        if (exact >= 0) return exact;
        if (colors.size() < 10) {
            colors.add(color);
            return colors.size() - 1;
        }
        int best = 0, min = Integer.MAX_VALUE, rgb = Integer.decode(color);
        for (int i = 0; i < colors.size(); i++) {
            int candidate = Integer.decode(colors.get(i)), distance = 0;
            for (int shift = 0; shift <= 16; shift += 8) {
                int diff = (rgb >> shift & 255) - (candidate >> shift & 255);
                distance += diff * diff;
            }
            if (distance < min) { best = i; min = distance; }
        }
        return best;
    }
}
