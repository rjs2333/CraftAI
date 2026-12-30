package longlong.worksite;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import static longlong.worksite.JourneyRoute.*;

/** One player's pages and most recent completed trip in this ServerLevel's storage. */
final class JourneyBook extends SavedData {
    static final int MAX = 32;
    static final int WAIT = 1200;

    record Letter(String text, long due) {}
    record Page(int id, String story, Scene original, Scene site, Letter letter) {
        boolean moved() { return !original.equals(site); }
        boolean at(Pos here) { return site.pos().near(here); }
        String open(Pos here, long now) {
            return letter != null && at(here) && now >= letter.due ? letter.text : null;
        }
    }

    // A journal stop is the only location the owner may confirm from a distance.
    record Draft(String story, Scene site, int move, int stop) {}
    enum Issue { MOVED_AWAY, SAME_SITE, DUPLICATE, FULL, MISSING }

    private final UUID owner;
    private final String dimension;
    private final TreeMap<Integer, Page> pages = new TreeMap<>();
    private Journal journal;
    private boolean readable = true;

    JourneyBook(UUID owner, String dimension) {
        this.owner = owner;
        this.dimension = dimension;
    }

    static JourneyBook get(ServerPlayer player, boolean create) {
        var level = player.serverLevel();
        var storage = level.getDataStorage();
        var owner = player.getUUID();
        var dimension = level.dimension().location().toString();
        String key = "craftai_journey_" + owner;
        var factory = new Factory<>(() -> new JourneyBook(owner, dimension),
                (tag, registries) -> load(tag, owner, dimension), DataFixTypes.LEVEL);
        return create ? storage.computeIfAbsent(factory, key) : storage.get(factory, key);
    }

    boolean readable() { return readable; }
    int size() { return pages.size(); }
    Page page(int id) { return pages.get(id); }
    List<Page> pages() { return List.copyOf(pages.values()); }
    Journal journal() { return journal; }

    static boolean validText(String text) {
        return !text.isBlank() && text.codePointCount(0, text.length()) <= 80
                && text.codePoints().noneMatch(c -> Character.isISOControl(c) || c == '§'
                        || Character.getType(c) == Character.FORMAT
                        || Character.getType(c) == Character.LINE_SEPARATOR
                        || Character.getType(c) == Character.PARAGRAPH_SEPARATOR);
    }

    Issue check(Draft draft, Pos here) {
        if (!readable || !dimension.equals(here.dimension()) || !dimension.equals(draft.site.pos().dimension())
                || !validText(draft.story) || draft.move != 0 && !pages.containsKey(draft.move)) return Issue.MISSING;
        if (draft.stop != 0) {
            if (journal == null || !draft.site.equals(journal.stop(draft.stop))) return Issue.MISSING;
        } else if (!draft.site.pos().near(here)) return Issue.MOVED_AWAY;
        if (draft.move != 0 && page(draft.move).site.pos().equals(draft.site.pos())) return Issue.SAME_SITE;
        if (draft.move == 0 && size() == MAX) return Issue.FULL;
        return nearPage(draft.site.pos(), draft.move) ? Issue.DUPLICATE : null;
    }

    boolean nearPage(Pos pos, int except) {
        for (var page : pages.values())
            if (page.id != except && page.site.pos().distance2(pos) <= 36) return true;
        return false;
    }

    int confirm(Draft draft, Pos here) {
        if (check(draft, here) != null) return 0;
        int id = draft.move;
        if (id == 0) {
            id = 1;
            while (pages.containsKey(id)) id++;
            pages.put(id, new Page(id, draft.story, draft.site, draft.site, null));
        } else {
            var old = page(id);
            pages.put(id, new Page(id, old.story, old.original, draft.site, old.letter));
        }
        setDirty();
        return id;
    }

    boolean forget(int id) {
        if (pages.remove(id) == null) return false;
        setDirty();
        return true;
    }

    boolean seal(int id, String text, Pos here, long now) {
        var page = page(id);
        if (page == null || !page.at(here) || page.letter != null || !validText(text)) return false;
        pages.put(id, new Page(id, page.story, page.original, page.site, new Letter(text, now + WAIT)));
        setDirty();
        return true;
    }

    boolean complete(JourneyRoute route, Scene home) {
        var result = route.finish(home);
        if (!readable || result == null || !dimension.equals(home.pos().dimension())) return false;
        journal = result;
        setDirty();
        return true;
    }

    enum Answer { RIGHT, WRONG, MANY, NONE }

    // Only the verdict leaves the book. Neither the answer key nor the letters participate in matching.
    Answer quiz(int answer, String clue) {
        int guess = guess(clue);
        if (guess < 0) return Answer.MANY;
        if (guess == 0) return Answer.NONE;
        return guess == answer ? Answer.RIGHT : Answer.WRONG;
    }

    private int guess(String clue) {
        String fragment = clue.toLowerCase(Locale.ROOT);
        int found = 0;
        for (var page : pages.values()) {
            if (!page.story.toLowerCase(Locale.ROOT).contains(fragment)) continue;
            if (found != 0) return -1;
            found = page.id;
        }
        return found;
    }

    Hunt hunt(Pos here) {
        var choices = new ArrayList<Page>();
        for (var page : pages.values())
            if (dimension.equals(here.dimension()) && !page.at(here)) choices.add(page);
        Collections.shuffle(choices);
        return choices.isEmpty() ? null : new Hunt(choices.subList(0, Math.min(3, choices.size())));
    }

    static final class Hunt {
        private final List<Page> choices;
        private int index;
        private boolean hinted;
        private boolean revealed;

        Hunt(List<Page> choices) { this.choices = List.copyOf(choices); }

        Page current() { return choices.get(index); }
        boolean hinted() { return hinted; }
        boolean revealed() { return revealed; }
        Scene hint() { hinted = true; return current().site; }
        Pos coordinates() {
            if (!hinted) return null;
            revealed = true;
            return current().site.pos();
        }
        boolean skip(Pos here) {
            hinted = false;
            revealed = false;
            while (++index < choices.size())
                if (!current().at(here)) return true;
            return false;
        }
    }

    @Override public CompoundTag save(CompoundTag data, HolderLookup.Provider registries) {
        data.putUUID("owner", owner);
        data.putString("dimension", dimension);
        var rows = new ListTag();
        for (var page : pages.values()) {
            var row = new CompoundTag();
            row.putInt("id", page.id);
            row.putString("story", page.story);
            row.put("site", write(page.site));
            if (page.moved()) row.put("original", write(page.original));
            if (page.letter != null) {
                row.putString("letter", page.letter.text);
                row.putLong("due", page.letter.due);
            }
            rows.add(row);
        }
        data.put("pages", rows);
        if (journal != null) {
            var trip = new CompoundTag();
            trip.putString("theme", journal.theme().name());
            trip.put("start", write(journal.start()));
            trip.put("home", write(journal.home()));
            var stops = new ListTag();
            for (var stop : journal.stops()) stops.add(write(stop));
            trip.put("stops", stops);
            data.put("journal", trip);
        }
        return data;
    }

    private static CompoundTag write(Scene scene) {
        var tag = new CompoundTag();
        tag.putInt("x", scene.pos().x());
        tag.putInt("y", scene.pos().y());
        tag.putInt("z", scene.pos().z());
        tag.putString("biome", scene.biome());
        tag.putString("block", scene.block());
        tag.putString("light", scene.light().name());
        tag.putBoolean("water", scene.inWater());
        return tag;
    }

    private Scene read(CompoundTag tag) {
        var pos = new Pos(dimension, tag.getInt("x"), tag.getInt("y"), tag.getInt("z"));
        String biome = tag.getString("biome"), block = tag.getString("block");
        if (!tag.contains("x", Tag.TAG_INT) || !tag.contains("y", Tag.TAG_INT) || !tag.contains("z", Tag.TAG_INT)
                || Math.abs((long) pos.x()) > 30000000 || Math.abs((long) pos.z()) > 30000000
                || Math.abs((long) pos.y()) > 4096 || !Policy.registryId(biome) || !Policy.registryId(block)
                || !tag.contains("water", Tag.TAG_BYTE)) throw new IllegalArgumentException("scene");
        return new Scene(pos, biome, block, Light.valueOf(tag.getString("light")), tag.getBoolean("water"));
    }

    static JourneyBook load(CompoundTag data, UUID owner, String dimension) {
        var book = new JourneyBook(owner, dimension);
        try {
            if (!data.hasUUID("owner") || !owner.equals(data.getUUID("owner"))
                    || !dimension.equals(data.getString("dimension")))
                throw new IllegalArgumentException("scope");
            if (!(data.get("pages") instanceof ListTag rows) || rows.size() > MAX
                    || !rows.isEmpty() && rows.getElementType() != Tag.TAG_COMPOUND)
                throw new IllegalArgumentException("pages");
            for (int i = 0; i < rows.size(); i++) {
                var row = rows.getCompound(i);
                int id = row.getInt("id");
                String story = row.getString("story");
                if (id < 1 || id > MAX || book.pages.containsKey(id) || !validText(story))
                    throw new IllegalArgumentException("page");
                var site = book.read(row.getCompound("site"));
                var original = row.contains("original") ? book.read(row.getCompound("original")) : site;
                Letter letter = null;
                if (row.contains("letter")) {
                    if (!validText(row.getString("letter")) || !row.contains("due", Tag.TAG_LONG))
                        throw new IllegalArgumentException("letter");
                    letter = new Letter(row.getString("letter"), row.getLong("due"));
                }
                book.pages.put(id, new Page(id, story, original, site, letter));
            }
            if (data.contains("journal")) {
                var trip = data.getCompound("journal");
                var start = book.read(trip.getCompound("start"));
                var home = book.read(trip.getCompound("home"));
                var stops = trip.getList("stops", Tag.TAG_COMPOUND);
                if (!home.pos().near(start.pos()) || stops.isEmpty() || stops.size() > LIMIT)
                    throw new IllegalArgumentException("route");
                var scenes = new ArrayList<Scene>();
                for (int i = 0; i < stops.size(); i++) scenes.add(book.read(stops.getCompound(i)));
                book.journal = new Journal(Theme.valueOf(trip.getString("theme")), start, scenes, home);
            }
            return book;
        } catch (IllegalArgumentException invalid) {
            // Never overwrite a foreign or incomplete notebook with an empty one.
            var blocked = new JourneyBook(owner, dimension);
            blocked.readable = false;
            return blocked;
        }
    }
}
