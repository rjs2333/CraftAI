package longlong.worksite;

import java.util.ArrayList;
import java.util.List;

/** Only measured stops, in order. A bearing is guidance, never a pathfinding claim. */
final class JourneyRoute {
    static final int LIMIT = 24;
    static final int ARRIVAL = 3;

    record Pos(String dimension, int x, int y, int z) {
        long distance2(Pos other) {
            if (!dimension.equals(other.dimension)) return Long.MAX_VALUE;
            long dx = (long) other.x - x, dy = (long) other.y - y, dz = (long) other.z - z;
            return dx * dx + dy * dy + dz * dz;
        }

        boolean near(Pos other) { return distance2(other) <= ARRIVAL * ARRIVAL; }

        int distance(Pos other) { return (int) Math.round(Math.sqrt(distance2(other))); }

        String bearing(Pos to) {
            if (x == to.x && z == to.z) return y < to.y ? "up" : y > to.y ? "down" : "here";
            double angle = Math.atan2(to.z - z, to.x - x);
            return switch (Math.floorMod((int) Math.round(angle * 4 / Math.PI), 8)) {
                case 0 -> "east";
                case 1 -> "southeast";
                case 2 -> "south";
                case 3 -> "southwest";
                case 4 -> "west";
                case 5 -> "northwest";
                case 6 -> "north";
                default -> "northeast";
            };
        }
    }

    enum Light {
        DAY, DUSK, NIGHT, DAWN, FIXED;

        static Light at(long dayTime, boolean fixed) {
            if (fixed) return FIXED;
            int t = Math.floorMod(dayTime, 24000);
            return t < 12000 ? DAY : t < 13000 ? DUSK : t < 23000 ? NIGHT : DAWN;
        }
    }

    record Scene(Pos pos, String biome, String block, Light light, boolean inWater) {}

    enum Theme {
        HIGH, WATER, EDGE;

        Theme next() { return values()[(ordinal() + 1) % values().length]; }

        boolean found(Scene start, Scene stop) {
            return switch (this) {
                case HIGH -> stop.pos.y - start.pos.y >= 8;
                case WATER -> stop.inWater;
                case EDGE -> !stop.biome.equals(start.biome);
            };
        }
    }

    record Journal(Theme theme, Scene start, List<Scene> stops, Scene home) {
        Journal { stops = List.copyOf(stops); }

        Scene stop(int number) {
            return number > 0 && number <= stops.size() ? stops.get(number - 1) : null;
        }

        int firstMatch() {
            for (int i = 0; i < stops.size(); i++)
                if (theme.found(start, stops.get(i))) return i + 1;
            return 0;
        }

        int farthest() {
            return stops.stream().mapToInt(s -> start.pos.distance(s.pos)).max().orElse(0);
        }
    }

    enum Step { NONE, FOOTPRINT, BORDER, FIRST_MATCH, GAP }

    final Theme theme;
    final Scene start;
    private final List<Scene> stops = new ArrayList<>();
    private int match;
    private int next = -1;
    private boolean reachedHome;

    JourneyRoute(Theme theme, Scene start) {
        this.theme = theme;
        this.start = start;
    }

    int size() { return stops.size(); }
    int match() { return match; }
    boolean returning() { return next >= 0; }
    int next() { return next; }
    Scene last() { return stops.isEmpty() ? start : stops.getLast(); }

    Step record(Scene here, boolean manual) {
        if (returning()) return Step.NONE;
        var previous = last();
        long jump = previous.pos.distance2(here.pos);
        if (jump > 32 * 32) return Step.GAP;
        if (start.pos.distance2(here.pos) < 6 * 6) return Step.NONE;
        boolean hit = match == 0 && theme.found(start, here);
        if (!hit && jump < (manual ? 4 * 4 : 8 * 8)) return Step.NONE;
        stops.add(here);
        if (hit) match = size();
        if (size() == LIMIT) turn(here.pos);
        if (hit) return Step.FIRST_MATCH;
        return previous.biome.equals(here.biome) ? Step.FOOTPRINT : Step.BORDER;
    }

    boolean turn(Pos here) {
        if (returning() || stops.isEmpty() || !start.pos.dimension.equals(here.dimension)) return false;
        next = size();
        advance(here);
        return true;
    }

    Scene landmark() { return next == 0 ? start : stops.get(next - 1); }
    Pos target() { return landmark().pos; }

    boolean advance(Pos here) {
        if (!returning()) return false;
        if (!reachedHome && here.near(start.pos)) {
            reachedHome = true;
            next = 0;
            return true;
        }
        int before = next;
        while (next > 0 && here.near(target())) next--;
        return next != before;
    }

    Journal finish(Scene home) {
        return returning() && home.pos.near(start.pos) ? new Journal(theme, start, stops, home) : null;
    }
}
