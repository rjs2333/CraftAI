package longlong.worksite;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import longlong.worksite.ShoreData.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;

/** The journal owns facts. Only annotations, not a second history, live in the cover. */
public final class Shore {
    private Shore() {}

    static final class Page {
        String identity = UUID.randomUUID().toString();
        String theme = "shore";
        Map<String, String> notes = new LinkedHashMap<>();
        Map<String, Art> paintings = new LinkedHashMap<>();
        Map<String, Long> prints = new LinkedHashMap<>();
        Set<String> hidden = new LinkedHashSet<>();
        Set<Long> favorites = new LinkedHashSet<>();
    }

    private static final Gson JSON = new Gson();
    private record Painting(String identity, String id, String title, String story, List<String> rows, List<String> colors) {}
    private static final List<String> SEASONS = List.of("spring", "summer", "autumn", "winter");

    private static String season(Level level, long day) {
        if (net.neoforged.fml.ModList.get().isLoaded("sereneseasons")) {
            try {
                Class<?> helper = Class.forName("sereneseasons.api.season.SeasonHelper");
                var state = helper.getMethod("getSeasonState", Level.class).invoke(null, level);
                var season = Class.forName("sereneseasons.api.season.ISeasonState").getMethod("getSeason").invoke(state);
                var name = season.toString().toLowerCase(Locale.ROOT);
                if (SEASONS.contains(name)) return name;
            } catch (ReflectiveOperationException incompatibleApi) {
                // Different API generation: use the same calendar as vanilla saves.
            }
        }
        return SEASONS.get((int)((day - 1) / 24 % 4));
    }

    private static Page page(StarBook book, UUID companion) {
        return book.data.shores.computeIfAbsent(companion == null ? "solo" : companion.toString(), key -> {
            book.setDirty();
            return new Page();
        });
    }

    public static Scene request(MinecraftServer server, UUID owner, ResourceKey<Level> dimension,
                                String identity, String action, long day, String id) {
        var player = JournalCare.owner(server, owner, dimension);
        if (player == null || !StarEvents.local(player)) return null;
        var selection = DesktopConnectionPreferences.find(server, owner);
        UUID companion = selection != null && selection.matches(owner, selection.companion(), dimension.location().toString())
                ? selection.companion() : null;
        return scene(player, companion, identity, action, day, id);
    }

    static Scene read(ServerPlayer p, UUID companion) {
        return scene(p, companion, "", "", 0, "");
    }

    static void forget(StarBook book, String id) {
        if (book == null) return;
        if (book.negatives.contains(id)) {
            book.negatives.remove(id);
            book.setDirty();
        }
        for (var page : book.data.shores.values()) {
            page.prints.remove(id);
            boolean painted = page.paintings.remove(id) != null;
            boolean inscribed = page.notes.remove(id) != null;
            if (page.hidden.remove(id) || painted || inscribed) book.setDirty();
        }
    }

    /** Only the local owner can open a photograph. Never serialize pixels into the studio response. */
    public static Album.Photo photo(MinecraftServer server, UUID owner, ResourceKey<Level> dimension,
                                    String identity, String id) {
        var scene = request(server, owner, dimension, identity, "", 0, "");
        if (scene == null || !scene.identity().equals(identity)
                || scene.memories().stream().noneMatch(m -> m.id().equals(id) && m.kind().equals("photo"))) return null;
        var album = AlbumBook.get(server.getPlayerList().getPlayer(owner), false);
        if (album == null) return null;
        for (var entry : album.entries()) {
            if (id.equals(ShoreFacts.revision("album", List.of(dimension.location().toString(), entry.id()))))
                return entry.photo();
        }
        return null;
    }

    private static Scene scene(ServerPlayer p, UUID companion, String identity, String action, long day, String id) {
        var book = StarBook.get(p, true);
        if (book == null) return null;
        var page = page(book, companion);
        var facts = new ArrayList<>(ShoreFacts.read(p, book, companion));
        // These pages have their own stable identifiers. Only the negative contains pixels and position.
        if (!book.data.silent && JournalMemory.rules(p).mentioned().contains(JournalMemory.Topic.HERE)) {
            page.prints.forEach((key, date) -> {
                boolean posed = key.startsWith("duo:");
                if (book.negatives.contains(key)) facts.add(new Memory(key, "photo", date,
                        posed ? "一起拍的合影" : "路上的一瞬",
                        posed ? "我们并肩站在了镜头前。" : "旅途中留下的一张抓拍。", null));
            });
        }
        long today = StarBook.day(p);
        if (page.identity.equals(identity)) {
            switch (action) {
                case "theme" -> {
                    if (ShoreData.THEMES.contains(id) && !id.equals(page.theme)) {
                        page.theme = id;
                        book.setDirty();
                    }
                }
                case "favorite" -> {
                    if (day > 0 && day <= today) {
                        if (!page.favorites.add(day)) page.favorites.remove(day);
                        book.setDirty();
                    }
                }
                case "hide" -> {
                    if (facts.stream().anyMatch(m -> m.id().equals(id)) && page.hidden.add(id)) book.setDirty();
                }
                case "remove-print" -> {
                    if (page.prints.containsKey(id) && !page.hidden.contains(id)
                            && facts.removeIf(m -> m.id().equals(id))) {
                        forget(book, id);
                        book.setDirty();
                    }
                }
                case "restore" -> {
                    page.hidden.clear();
                    book.setDirty();
                }
            }
        }
        var visible = new ArrayList<Memory>();
        for (var m : facts) {
            if (page.hidden.contains(m.id())) continue;
            visible.add(new Memory(m.id(), m.kind(), m.day(), m.title(), m.story(), page.paintings.get(m.id()), page.notes.get(m.id())));
        }
        visible.sort(Comparator.comparingLong(Memory::day));
        var level = p.serverLevel();
        String weather = "clear";
        if (level.isRaining()) {
            var precipitation = level.getBiome(p.blockPosition()).value().getPrecipitationAt(p.blockPosition());
            if (precipitation == Biome.Precipitation.SNOW) weather = "snow";
            if (precipitation == Biome.Precipitation.RAIN) weather = level.isThundering() ? "thunder" : "rain";
        }
        return new Scene(1, page.identity, today, Math.floorMod(level.getDayTime(), 24000),
                level.getMoonPhase(), season(level, today), weather, List.copyOf(visible),
                page.favorites.stream().sorted().toList(), page.theme);
    }

    private record Inscription(String identity, String id, String note) {}

    static String inscribe(ServerPlayer p, UUID companion, String payload) {
        if (payload == null || payload.length() > 8192) return "check_json";
        Inscription draft;
        try {
            var json = JSON.fromJson(payload, com.google.gson.JsonObject.class);
            if (json == null || !json.keySet().equals(Set.of("identity", "id", "note"))
                    || json.entrySet().stream().anyMatch(e -> !e.getValue().isJsonPrimitive()
                        || !e.getValue().getAsJsonPrimitive().isString())) return "check_json";
            draft = JSON.fromJson(json, Inscription.class);
        } catch (JsonParseException invalid) {
            return "check_json";
        }
        if (!validText(draft.note(), 400)) return "invalid_note";
        var scene = read(p, companion);
        if (scene == null || !scene.identity().equals(draft.identity())
                || scene.memories().stream().noneMatch(m -> m.id().equals(draft.id()))) return "stale";
        var book = StarBook.get(p, false);
        page(book, companion).notes.put(draft.id(), draft.note());
        book.setDirty();
        return "ok";
    }

    static String paint(ServerPlayer p, UUID companion, String payload) {
        if (payload == null || payload.length() > 8192) return "check_json";
        Painting draft;
        try {
            draft = JSON.fromJson(payload, Painting.class);
        } catch (JsonParseException invalid) {
            return "check_json";
        }
        if (draft == null || !validText(draft.title, 48) || !validText(draft.story, 400)
                || !validPixels(draft.rows, draft.colors)) return "invalid_art";
        var scene = read(p, companion);
        if (scene == null || !scene.identity().equals(draft.identity)
                || scene.memories().stream().noneMatch(m -> m.id().equals(draft.id))) return "stale";
        var book = StarBook.get(p, false);
        page(book, companion).paintings.put(draft.id, new Art(draft.title, draft.story,
                List.copyOf(draft.rows), List.copyOf(draft.colors)));
        book.setDirty();
        return "ok";
    }

    private record Project(String identity, String id, String title, String story, com.google.gson.JsonObject recipe) {}

    static String project(ServerPlayer p, UUID companion, String payload) {
        if (payload == null || payload.length() > ShoreRecipe.MAX_CHARS + 2048) return "check_json";
        try {
            var draft = JSON.fromJson(payload, Project.class);
            if (draft == null || draft.id == null || draft.identity == null) return "check_json";
            var scene = read(p, companion);
            if (scene == null || !scene.identity().equals(draft.identity)) return "stale";
            var memory = scene.memories().stream().filter(m -> m.id().equals(draft.id)).findFirst().orElse(null);
            if (memory == null) return "stale";
            if (draft.recipe == null) {
                if (draft.title != null || draft.story != null) return "missing_recipe";
                return memory.art() == null || memory.art().recipe() == null ? "no_recipe" : memory.art().recipe();
            }
            if (!validText(draft.title, 48) || !validText(draft.story, 400)) return "invalid_art";
            var art = ShoreRecipe.compile(draft.title, draft.story, draft.recipe);
            return store(p, companion, draft.id, art);
        } catch (JsonParseException invalid) { return "check_json"; }
        catch (IllegalArgumentException invalid) { return "invalid_recipe"; }
    }

    private static String store(ServerPlayer p, UUID companion, String id, Art art) {
        var book = StarBook.get(p, false);
        var page = page(book, companion);
        int used = 0;
        for (var e : page.paintings.entrySet()) {
            if (!e.getKey().equals(id) && e.getValue().recipe() != null) used += e.getValue().recipe().length();
        }
        if (used + art.recipe().length() > 512 * 1024) return "full";
        page.paintings.put(id, art);
        book.setDirty();
        return "ok";
    }

    public static String illustrate(MinecraftServer server, UUID owner, ResourceKey<Level> dimension,
                                    String identity, Memory original, String title, String story, String source) {
        var p = JournalCare.owner(server, owner, dimension);
        if (p == null || !StarEvents.local(p)) return "stale";
        var selected = DesktopConnectionPreferences.find(server, owner);
        var companion = selected != null && selected.dimension().equals(dimension.location().toString())
                ? selected.companion() : null;
        var scene = read(p, companion);
        if (scene == null || !scene.identity().equals(identity) || !scene.memories().contains(original)) return "stale";
        if (!validText(title, 48) || !validText(story, 400)) return "invalid_art";
        try {
            return store(p, companion, original.id(), ShoreRecipe.compile(title, story, source));
        } catch (IllegalArgumentException invalid) { return "invalid_recipe"; }
    }

    private static boolean validText(String s, int limit) {
        return s != null && !s.isBlank() && s.length() <= limit && s.indexOf('§') < 0
                && s.chars().noneMatch(c -> Character.isISOControl(c) && c != '\n');
    }

    static boolean validPixels(List<String> rows, List<String> colors) {
        if (rows == null || rows.isEmpty() || rows.size() > 32 || rows.getFirst() == null
                || colors == null || colors.isEmpty() || colors.size() > 10) return false;
        int width = rows.getFirst().length();
        return width > 0 && width <= 32 && colors.stream().allMatch(c -> c != null && c.matches("#[0-9a-fA-F]{6}"))
                && rows.stream().allMatch(row -> row != null && row.length() == width
                && row.chars().allMatch(c -> c == '.' || c >= '0' && c < '0' + colors.size()))
                && rows.stream().anyMatch(row -> row.chars().anyMatch(c -> c != '.'));
    }
}
