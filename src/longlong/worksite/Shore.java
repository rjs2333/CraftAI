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
        Map<String, Art> paintings = new LinkedHashMap<>();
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
        for (var page : book.data.shores.values()) {
            boolean painted = page.paintings.remove(id) != null;
            if (page.hidden.remove(id) || painted) book.setDirty();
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
        var facts = ShoreFacts.read(p, book, companion);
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
                case "restore" -> {
                    page.hidden.clear();
                    book.setDirty();
                }
            }
        }
        var visible = new ArrayList<Memory>();
        for (var m : facts) {
            if (page.hidden.contains(m.id())) continue;
            visible.add(new Memory(m.id(), m.kind(), m.day(), m.title(), m.story(), page.paintings.get(m.id())));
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
