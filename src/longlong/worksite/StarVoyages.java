package longlong.worksite;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.server.level.ServerPlayer;
import static longlong.worksite.JourneyRoute.*;

/** Read only the places and outcomes of this player's own journey. No story or letter text leaves the book. */
final class StarVoyages {
    private StarVoyages() {}

    static void hunt(StarDeck.Builder b) {
        b.add("ink", true, "note_space", "note");
        b.add("ripple", true, "overworld note_space", "note/water hunt/quiz");
        b.add("away", false, "note_space", "note hunt/far");
        b.add("afterglow", true, "overworld note_space", "sunset note");
        b.add("blind", false, "memory", "hunt/blind");
        b.add("bearing", true, "memory", "hunt/bearing");
        b.add("beacon", true, "memory table|has/minecraft:torch", "hunt/pin station/minecraft:torch");
        b.add("post", true, "unsealed", "hunt/blank hunt/seal");
        b.add("address", false, "memory", "hunt/move hunt/moved");
        b.add("capsule", false, "unsealed", "hunt/seal return hunt/open");
        b.add("mail", true, "letter", "hunt/mail hunt/open");
        b.add("light", true, "overworld memory", "hunt/light");
        b.add("souvenir", false, "route keepsake", "hunt/keep hunt/logged");
        b.add("loft", false, "memory note_space", "hunt/loft");
        b.add("ground", true, "memory", "hunt/ground");
        b.add("roots", false, "overworld memory", "hunt/exact sapling");
    }

    static void trip(StarDeck.Builder b) {
        b.add("walk", true, "", "trip/home");
        b.add("high", true, "", "trip/high");
        b.add("water", true, "overworld", "trip/water");
        b.add("edge", false, "overworld", "trip/edge");
        b.add("valley", false, "", "trip/valley");
        b.add("ford", false, "overworld", "trip/ford");
        b.add("ridge", false, "overworld", "trip/ridge");
        b.add("rose", false, "route", "trip/rose");
        b.add("range", false, "route", "trip/range");
        b.add("reunion", true, "memory", "trip/memory");
        b.add("dusk", true, "overworld", "trip/dusk");
        b.add("camp", true, "table|has/minecraft:crafting_table", "station/minecraft:crafting_table trip/table");
        b.add("picnic", true, "overworld survival has/minecraft:fishing_rod", "fish trip/water eat");
        b.add("relay", false, "route", "trip/relay");
        b.add("nether", false, "portal !nether", "visit/minecraft:the_nether");
        b.add("ember", false, "nether", "trip/ember visit/minecraft:overworld");
    }

    static boolean ready(ServerPlayer player, String key) {
        return ready(JourneyBook.get(player, false), key);
    }

    static boolean ready(JourneyBook book, String key) {
        if (book == null) return key.equals("note_space");
        if (!book.readable()) return false;
        return switch (key) {
            case "note_space" -> book.size() < JourneyBook.MAX;
            case "unsealed" -> book.pages().stream().anyMatch(page -> page.letter() == null);
            case "keepsake" -> book.size() < JourneyBook.MAX && book.journal() != null
                    && book.journal().stops().stream().anyMatch(stop -> !book.nearPage(stop.pos(), 0));
            default -> false;
        };
    }

    static boolean loft(JourneyBook book, Pos here) {
        for (var page : book.pages()) {
            var base = page.site().pos();
            if (here.y() - base.y() >= 8 && horizontal(here, base) <= 12 * 12) return true;
        }
        return false;
    }

    // Count the distance at the draw, not after shortcuts, hints or reopening the same question.
    static List<String> finds(JourneyBook.Hunt hunt, Pos drawn, Pos here, Scene scene, Journal journal) {
        var page = hunt.current();
        var site = page.site();
        long distance = site.pos().distance2(drawn);
        if (!page.at(here) || distance < 12 * 12 || distance == Long.MAX_VALUE) return List.of();
        var results = new ArrayList<String>();
        results.add(!hunt.hinted() ? "blind" : hunt.revealed() ? "pin" : "bearing");
        results.add(page.letter() == null ? "blank" : "mail");
        if (distance >= 32 * 32) results.add("far");
        if (page.moved()) results.add("moved");
        if (here.equals(site.pos())) results.add("exact");
        if (journal != null && journal.stops().contains(site)) results.add("logged");
        if (scene != null) {
            if (scene.light() != site.light()) results.add("light");
            if (!scene.inWater() && !scene.block().equals(site.block())) results.add("ground");
        }
        return results;
    }

    /** Only run after complete() accepted the return. Each card asks at most one question of a given arrival. */
    static List<String> home(JourneyBook book, Journal previous) {
        var trip = book.journal();
        var start = trip.start();
        var origin = start.pos();
        var results = new ArrayList<String>();
        results.add("home");
        if (trip.firstMatch() != 0) results.add(trip.theme().name().toLowerCase(Locale.ROOT));
        if (origin.dimension().equals("minecraft:the_nether")) results.add("ember");
        if (start.light() == Light.DAY && (trip.home().light() == Light.DUSK || trip.home().light() == Light.NIGHT))
            results.add("dusk");
        if (previous != null && origin.near(previous.stops().getLast().pos())) results.add("relay");

        boolean low = false, valley = false, ridge = false, table = false, far = false;
        boolean east = false, west = false, north = false, south = false;
        for (var stop : trip.stops()) {
            var pos = stop.pos();
            int dx = pos.x() - origin.x(), dz = pos.z() - origin.z();
            int height = pos.y() - origin.y();
            if (height <= -8) low = true;
            if (low && height >= 0) valley = true;
            if (height >= 8 && !stop.biome().equals(start.biome())) ridge = true;
            if (stop.block().equals("minecraft:crafting_table")) table = true;
            if (horizontal(pos, origin) >= 64 * 64) far = true;
            if (dx >= 8 && dx > Math.abs(dz)) east = true;
            if (dx <= -8 && -dx > Math.abs(dz)) west = true;
            if (dz >= 8 && dz > Math.abs(dx)) south = true;
            if (dz <= -8 && -dz > Math.abs(dx)) north = true;
        }
        if (valley) results.add("valley");
        if (ridge) results.add("ridge");
        if (table) results.add("table");
        if (far && trip.home().pos().equals(origin)) results.add("range");
        if (east && west && north && south) results.add("rose");
        if (crossed(trip)) results.add("ford");
        if (book.pages().stream().anyMatch(page -> trip.stops().stream().anyMatch(stop -> page.at(stop.pos()))))
            results.add("memory");
        return results;
    }

    // Dry land must lie further along the approach to the wet stop, not back on the starting bank.
    private static boolean crossed(Journal trip) {
        if (trip.start().inWater()) return false;
        var origin = trip.start().pos();
        for (int i = 0; i < trip.stops().size(); i++) {
            var wet = trip.stops().get(i);
            if (!wet.inWater()) continue;
            var middle = wet.pos();
            for (int j = i + 1; j < trip.stops().size(); j++) {
                var bank = trip.stops().get(j);
                if (bank.inWater() || horizontal(middle, bank.pos()) < 8 * 8) continue;
                long dx = middle.x() - origin.x(), dz = middle.z() - origin.z();
                if (dx * (bank.pos().x() - middle.x()) + dz * (bank.pos().z() - middle.z()) > 0) return true;
            }
        }
        return false;
    }

    private static long horizontal(Pos a, Pos b) {
        long dx = (long)a.x() - b.x(), dz = (long)a.z() - b.z();
        return dx * dx + dz * dz;
    }
}
