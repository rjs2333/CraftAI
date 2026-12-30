package longlong.worksite;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import longlong.worksite.ShoreData.Frame;

public final class PixelboltTest {
    public static void main(String[] args) {
        raster();
        playbackAndSelection();
        limits();
        invalidRecipes();
    }

    private static void playbackAndSelection() {
        var art = ShoreRecipe.compile("Blink", "Two empty frames", """
                {"version":1,"name":"Blink","width":1,"height":1,"frames":[
                {"name":"one"},{"name":"two"},
                {"name":"three","ops":[{"op":"pixel","color":"#FF0000"}]}]}
                """);
        var memories = new java.util.ArrayList<ShoreData.Memory>();
        for (int i = 0; i < 10; i++)
            memories.add(new ShoreData.Memory("page" + i, "story", 1, "Test", "Story", art));
        var scene = new ShoreData.Scene(1, "test", 1, 0, 0, "spring", "clear", memories, List.of());
        String focus = "page9";
        assert ShoreArt.hits(scene, 1).stream().noneMatch(h -> h.id().equals(focus));
        var hit = ShoreArt.hits(scene, 1, focus).stream()
                .filter(h -> h.id().equals(focus) && h.illustration()).findFirst().orElseThrow();
        for (int tick = 0; tick < 12; tick++) {
            var image = ShoreArt.render(scene, 1, tick, focus);
            boolean lit = (image.getRGB(hit.x()+4, hit.y()+4) & 0xffffff) == 0xff0000;
            assert lit == (tick % 6 >= 4) : tick;
        }
        assert ShoreArt.hits(scene, 0, focus).isEmpty();
    }

    private static JsonObject parse(String source) {
        return JsonParser.parseString(source).getAsJsonObject();
    }

    private static void raster() {
        // Expected pixels from Pixelbolt 0.27.0 renderProject, indexed in palette order.
        var recipe = parse("""
                {
                  "version":1,"name":"test","width":6,"height":5,
                  "palette":{"a":"#aa0000","b":"#00bb00","c":"#0000cc","z":"transparent"},
                  "symbols":{"dot":["a. ","zbc"]},
                  "frames":[
                    {"name":"still","duration":10000,
                     "ops":[{"op":"rect","w":6,"h":5,"color":"b","filled":false},
                            {"op":"line","x":5,"y":3,"x2":1,"y2":1,"color":"a"},
                            {"op":"grid","x":1,"y":0,"rows":[".c z"]}],
                     "layers":[{"x":1,"y":-1,"ops":[
                        {"op":"pixel","x":-1,"y":1,"color":"c"},
                        {"op":"stamp","symbol":"dot","y":1,"flipX":true,"rotate":90,"remap":{"c":"a","a":"c"}},
                        {"op":"rect","x":3,"y":1,"w":2,"h":2,"color":"c"},
                        {"op":"clear","x":3,"y":1,"w":1,"h":1}]},
                        {"visible":false,"ops":[{"op":"fill","color":"c"}]}],
                     "pixels":[{"x":5,"y":1,"color":"transparent"},{"x":1,"y":1,"color":"c"}]},
                    {"name":"moved","from":"still","translate":[-1,1],"wrap":true,"flipX":true,
                     "ops":[{"op":"pixel","color":"a"},{"op":"pixel","color":"transparent"}]},
                    {"name":"flash","ops":[{"op":"ellipse","w":6,"h":5,"color":"a","filled":false},
                          {"op":"fill","x":2,"y":2,"color":"b"},{"op":"replace","from":"a","to":"c"}]},
                    {"name":"large","ops":[{"op":"stamp","symbol":"dot","scale":2,"flipY":true,"rotate":270}]}
                  ],
                  "animations":{"play":{"frames":["still","moved","flash","large"],"direction":"pingpong"}}
                }
                """);
        var animation = Pixelbolt.compile(recipe);
        assert animation.colors().equals(List.of("#aa0000", "#00bb00", "#0000cc"));
        var still = new Frame(10000, List.of("102112", "120.2.", "1.2001", "1....0", "111111"));
        var moved = new Frame(100, List.of("011111", "112012", "2.021.", "002.11", "....10"));
        var flash = new Frame(100, List.of(".2222.", "211112", "211112", "211112", ".2222."));
        var large = new Frame(100, List.of("22....", "22....", "11....", "11....", "..00.."));
        assert animation.frames().equals(List.of(still, moved, flash, large, flash, moved)) : animation;
        var clip = recipe.getAsJsonObject("animations").getAsJsonObject("play");
        clip.addProperty("direction", "reverse");
        assert Pixelbolt.compile(recipe).frames().equals(List.of(large, flash, moved, still));
        clip.addProperty("loop", false);
        reject(recipe);
    }

    private static JsonObject basic() {
        return parse("""
                {"version":1,"name":"icon","width":1,"height":1,"background":"#123456","frames":[{"name":"one"}]}
                """);
    }

    private static void limits() {
        var recipe = basic();
        assert Pixelbolt.compile(recipe).frames().equals(List.of(new Frame(100, List.of("0"))));
        recipe.addProperty("width", 64);
        recipe.addProperty("height", 64);
        recipe.remove("background");
        var palette = new JsonObject();
        for (int i = 0; i < 64; i++) palette.addProperty(ShoreData.DIGITS.substring(i, i + 1), "#%06x".formatted(i));
        recipe.add("palette", palette);
        var frames = new JsonArray();
        recipe.add("frames", frames);
        for (int i = 0; i < 16; i++) {
            var frame = parse("""
                    {"ops":[{"op":"grid","rows":["%s"]}]}
                    """.formatted(ShoreData.DIGITS));
            frame.addProperty("name", "f" + i);
            frames.add(frame);
        }
        var animation = Pixelbolt.compile(recipe);
        assert animation.colors().size() == 64 && animation.frames().size() == 16;
        for (var frame : animation.frames()) {
            assert frame.rows().size() == 64 && frame.rows().getFirst().equals(ShoreData.DIGITS);
            assert frame.rows().getLast().equals(".".repeat(64));
        }
        recipe.addProperty("background", "#ffffff");
        reject(recipe);
        recipe.remove("background");
        palette.addProperty("extra", "#ffffff");
        reject(recipe);
        palette.remove("extra");
        frames.add(parse("{\"name\":\"extra\"}"));
        reject(recipe);
    }

    private static void reject(JsonObject recipe) {
        try {
            Pixelbolt.compile(recipe);
            throw new AssertionError("invalid recipe accepted");
        } catch (IllegalArgumentException expected) {
            // Malformed input must not escape as a Gson, indexing or arithmetic error.
        }
    }

    private static void invalidRecipes() {
        reject(null);
        String projects = """
                {"version":2}
                {"name":"../a"}
                {"width":0}
                {"height":65}
                {"width":4294967297}
                {"width":1e2147483647}
                {"width":"1"}
                {"frames":[]}
                {"frames":[null]}
                {"frames":[{"name":"a"},{"name":"A"}]}
                {"palette":{"$ref":"shared.json"}}
                {"symbols":{"unused":["x"]}}
                {"symbols":{"bad":[".",".."]}}
                {"background":"#abcdef80"}
                {"background":null}
                {"script":"run()"}
                {"animations":{"a":{"frames":["missing"]}}}
                """;
        projects.lines().forEach(patch -> {
            var recipe = basic();
            parse(patch).entrySet().forEach(e -> recipe.add(e.getKey(), e.getValue()));
            reject(recipe);
        });
        String frames = """
                {"duration":99}
                {"duration":10001}
                {"duration":100.5}
                {"from":"one"}
                {"pixels":[{"x":1,"y":0,"color":"#ffffff"}]}
                {"layers":[{"opacity":0.5}]}
                {"layers":[{"visible":false,"ops":[{"op":"script"}]}]}
                {"ops":[{"op":"stamp","symbol":"missing"}]}
                {"ops":[{"op":"grid","rows":["."],"rotate":45}]}
                {"ops":[{"op":"pixel","color":"#ffffff","url":"file:///a"}]}
                {"ops":[{"op":"line","x2":1000000000,"y2":2,"color":"#123456"}]}
                """;
        frames.lines().forEach(patch -> {
            var recipe = basic();
            var frame = recipe.getAsJsonArray("frames").get(0).getAsJsonObject();
            parse(patch).entrySet().forEach(e -> frame.add(e.getKey(), e.getValue()));
            reject(recipe);
        });

        // A small input can request over a million samples, even entirely off screen.
        var recipe = basic();
        var ops = new JsonArray();
        recipe.getAsJsonArray("frames").get(0).getAsJsonObject().add("ops", ops);
        var stamp = parse("""
                {"op":"grid","x":100,"scale":16,"rows":["%s"]}
                """.formatted(".".repeat(64)));
        for (int i = 0; i < 63; i++) ops.add(stamp);
        Pixelbolt.compile(recipe);
        ops.add(stamp);
        reject(recipe);

        var cyclic = basic();
        cyclic.getAsJsonArray("frames").set(0, cyclic);
        reject(cyclic);
    }
}
