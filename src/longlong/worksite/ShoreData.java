package longlong.worksite;

import java.util.List;

/** Immutable value objects shared by the logical server, the pixel renderer and the studio. */
public final class ShoreData {
    private ShoreData() {}

    public static final List<String> THEMES = List.of("shore", "nether", "end", "city", "reef", "village", "cave", "aurora");

    /** Static jacket shared by the in-game book, gallery and World. Never use as a session id. */
    public static Scene cover(String theme) {
        return new Scene(1, "", 1, 12000, 0, "spring", "clear", List.of(), List.of(), theme);
    }

    public static final String DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz-_";
    public record Frame(int duration, List<String> rows) {}
    public record Animation(List<String> colors, List<Frame> frames) {
        public List<String> at(long millis) {
            int total = 0;
            for (var frame : frames) total += frame.duration;
            int time = Math.floorMod(millis, total);
            for (var frame : frames) {
                if (time < frame.duration) return frame.rows;
                time -= frame.duration;
            }
            throw new IllegalStateException("empty animation");
        }
    }
    public record Art(String title, String story, List<String> rows, List<String> colors,
                      Animation animation, String recipe) {
        public Art(String title, String story, List<String> rows, List<String> colors) {
            this(title, story, rows, colors, null, null);
        }
        public List<String> at(long millis) { return animation == null ? rows : animation.at(millis); }
        public List<String> palette() { return animation == null ? colors : animation.colors; }
    }
    public record Memory(String id, String kind, long day, String title, String story, Art art, String note) {
        public Memory(String id, String kind, long day, String title, String story, Art art) {
            this(id, kind, day, title, story, art, null);
        }

        /** Undated legacy evidence belongs on today's cover, not on an invented historical date. */
        public boolean visible(long date, long today) { return day == 0 ? date == today : day <= date; }
    }
    public record Scene(int version, String identity, long day, int time, int moon, String season, String weather,
                        List<Memory> memories, List<Long> favorites, String theme) {
        public Scene(int version, String identity, long day, int time, int moon, String season, String weather,
                     List<Memory> memories, List<Long> favorites) {
            this(version, identity, day, time, moon, season, weather, memories, favorites, "shore");
        }

        public Scene withTheme(String choice) {
            return new Scene(version, identity, day, time, moon, season, weather, memories, favorites, choice);
        }

        // Retain v1 posters; only small animations travel over the polling channel, never source recipes.
        Scene posters() {
            var items = memories.stream().map(m -> {
                var art = m.art;
                if (art == null || art.animation == null) return m;
                var frames = art.animation.frames;
                var rows = frames.getFirst().rows;
                var motion = rows.size() * rows.getFirst().length() * frames.size() <= 4096 ? art.animation : null;
                return new Memory(m.id, m.kind, m.day, m.title, m.story,
                        new Art(art.title, art.story, art.rows, art.colors, motion, null), m.note);
            }).toList();
            return new Scene(version, identity, day, time, moon, season, weather, items, favorites, theme);
        }
    }
}
