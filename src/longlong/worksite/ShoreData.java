package longlong.worksite;

import java.util.List;

/** Immutable value objects shared by the logical server, the pixel renderer and the studio. */
public final class ShoreData {
    private ShoreData() {}

    public static final List<String> THEMES = List.of("shore", "nether", "end", "city", "reef", "village", "cave", "aurora");

    public record Art(String title, String story, List<String> rows, List<String> colors) {}
    public record Memory(String id, String kind, long day, String title, String story, Art art) {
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
    }
}
