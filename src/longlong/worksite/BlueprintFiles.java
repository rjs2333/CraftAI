package longlong.worksite;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

import static longlong.worksite.BuildRelayPlan.*;

/** The interchange format has no text, positions, file references, commands or block data. */
final class BlueprintFiles {
    static final String DIRECTORY = "ourscraft-blueprints";
    private static final String FORMAT = "ourscraft:blueprint/1";
    private static final int MAX_BYTES = 8192;

    private BlueprintFiles() {}

    private static Path path(Path game, String name, boolean create) throws IOException {
        if (!name.matches("[a-z0-9][a-z0-9_-]{0,31}") || name.matches("con|prn|aux|nul|com[0-9]|lpt[0-9]"))
            throw new IllegalArgumentException("name");
        var dir = game.resolve(DIRECTORY);
        if (create && Files.notExists(dir, LinkOption.NOFOLLOW_LINKS)) Files.createDirectory(dir);
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)
                || !dir.toRealPath().equals(game.toRealPath().resolve(DIRECTORY))) throw new IOException("directory");
        return dir.resolve(name + ".json");
    }

    static void write(Path game, String name, BlueprintPlan plan) throws IOException {
        Files.writeString(path(game, name, true), encode(plan), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
    }

    static BlueprintPlan read(Path game, String name) throws IOException {
        var file = path(game, name, false);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("file");
        try (var in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            var bytes = in.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("size");
            return decode(new String(bytes, StandardCharsets.UTF_8));
        }
    }

    private static String id(Paint paint) { return "minecraft:" + paint.name().toLowerCase(Locale.ROOT); }

    static String encode(BlueprintPlan plan) {
        var result = new JsonObject();
        result.addProperty("format", FORMAT);
        var paints = plan.blocks().values().stream().distinct().toList();
        var palette = new JsonArray();
        paints.forEach(p -> palette.add(id(p)));
        result.add("palette", palette);
        var layers = new JsonArray();
        for (int y = 0; y < plan.height(); y++) {
            var layer = new JsonArray();
            for (int z = 0; z < plan.depth(); z++) {
                var row = new StringBuilder();
                for (int x = 0; x < plan.width(); x++) {
                    var paint = plan.blocks().get(new Cell(x - plan.width() / 2, y, z - plan.depth() / 2));
                    row.append(paint == null ? '.' : (char) ('A' + paints.indexOf(paint)));
                }
                layer.add(row.toString());
            }
            layers.add(layer);
        }
        result.add("layers", layers);
        return new GsonBuilder().setPrettyPrinting().create().toJson(result) + "\n";
    }

    // Parse only the three known fields at fixed nesting depth. Do not flatten duplicate keys.
    static BlueprintPlan decode(String json) throws IOException {
        if (json.length() > MAX_BYTES || json.indexOf('\\') >= 0) throw new IllegalArgumentException("format");
        List<Paint> paints = new ArrayList<>();
        List<List<String>> layers = new ArrayList<>();
        boolean format = false;
        try (var reader = new JsonReader(new StringReader(json))) {
            reader.beginObject();
            while (reader.hasNext()) {
                switch (reader.nextName()) {
                    case "format" -> {
                        if (format || !FORMAT.equals(reader.nextString())) throw new IllegalArgumentException("format");
                        format = true;
                    }
                    case "palette" -> {
                        if (!paints.isEmpty()) throw new IllegalArgumentException("duplicate");
                        reader.beginArray();
                        while (reader.hasNext()) {
                            var name = reader.nextString();
                            var paint = java.util.Arrays.stream(Paint.values()).filter(p -> id(p).equals(name))
                                    .findFirst().orElseThrow(IllegalArgumentException::new);
                            if (paints.contains(paint)) throw new IllegalArgumentException("duplicate");
                            paints.add(paint);
                        }
                        reader.endArray();
                        if (paints.isEmpty()) throw new IllegalArgumentException("palette");
                    }
                    case "layers" -> {
                        if (!layers.isEmpty()) throw new IllegalArgumentException("duplicate");
                        reader.beginArray();
                        while (reader.hasNext()) {
                            if (layers.size() == HEIGHT) throw new IllegalArgumentException("height");
                            reader.beginArray();
                            List<String> layer = new ArrayList<>();
                            while (reader.hasNext()) {
                                var row = reader.nextString();
                                if (layer.size() == BlueprintPlan.SPAN || row.isEmpty() || row.length() > BlueprintPlan.SPAN)
                                    throw new IllegalArgumentException("row");
                                layer.add(row);
                            }
                            reader.endArray();
                            if (layer.isEmpty()) throw new IllegalArgumentException("layer");
                            layers.add(layer);
                        }
                        reader.endArray();
                        if (layers.isEmpty()) throw new IllegalArgumentException("layers");
                    }
                    default -> throw new IllegalArgumentException("field");
                }
            }
            reader.endObject();
            if (!format || paints.isEmpty() || layers.isEmpty() || reader.peek() != JsonToken.END_DOCUMENT)
                throw new IllegalArgumentException("incomplete");
        } catch (IllegalStateException malformed) {
            throw new IllegalArgumentException("format", malformed);
        }
        var blocks = new HashMap<Cell, Paint>();
        int width = layers.getFirst().getFirst().length(), depth = layers.getFirst().size();
        for (int y = 0; y < layers.size(); y++) {
            var layer = layers.get(y);
            if (layer.size() != depth) throw new IllegalArgumentException("depth");
            for (int z = 0; z < depth; z++) {
                var row = layer.get(z);
                if (row.length() != width) throw new IllegalArgumentException("width");
                for (int x = 0; x < width; x++) {
                    if (row.charAt(x) == '.') continue;
                    int index = row.charAt(x) - 'A';
                    if (index < 0 || index >= paints.size()) throw new IllegalArgumentException("palette index");
                    blocks.put(new Cell(x - width / 2, y, z - depth / 2), paints.get(index));
                }
            }
        }
        if (!blocks.values().containsAll(paints)) throw new IllegalArgumentException("unused paint");
        return new BlueprintPlan(width, layers.size(), depth, blocks);
    }
}
