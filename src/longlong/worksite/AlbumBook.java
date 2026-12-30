package longlong.worksite;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

import static longlong.worksite.Album.*;

/** Only confirmed captions, local photographs and references live here. The original books own the evidence. */
final class AlbumBook extends SavedData {
    static final int LIMIT = 32;
    static final long WEEK = 7 * 24000L;
    private final UUID owner;
    private final String dimension;
    private final List<Entry> entries = new ArrayList<>();
    private boolean readable = true;
    private int serial;

    record Entry(int id, Ref ref, String title, long day, long tick, long until, BlockPos place, Photo photo) {}

    AlbumBook(UUID owner, String dimension) {
        this.owner = owner;
        this.dimension = dimension;
    }

    static AlbumBook get(ServerPlayer player, boolean create) {
        var level = player.serverLevel();
        var store = level.getDataStorage();
        var id = player.getUUID();
        String key = "ourscraft_album_" + id;
        String dimension = level.dimension().location().toString();
        var factory = new Factory<>(() -> new AlbumBook(id, dimension),
                (data, lookup) -> load(data, id, dimension), DataFixTypes.LEVEL);
        return create ? store.computeIfAbsent(factory, key) : store.get(factory, key);
    }

    boolean readable() { return readable; }
    List<Entry> entries() { return List.copyOf(entries); }
    Entry find(int id) {
        for (var entry : entries) if (entry.id == id) return entry;
        return null;
    }

    static boolean validTitle(String text) {
        return JourneyBook.validText(text) && text.codePointCount(0, text.length()) <= 24
                && text.codePoints().noneMatch(c -> Character.getType(c) == Character.SURROGATE);
    }

    static Ref here(BlockPos pos) {
        return Ref.of("H", pos.asLong());
    }

    // Invalidating a page never changes a receipt, wish, journey or block in the world.
    boolean retire(long now, Predicate<Ref> missing) {
        if (!readable) return false;
        boolean changed = entries.removeIf(e -> e.until > 0 && now >= e.until
                || e.place == null && missing.test(e.ref));
        if (changed) setDirty();
        return changed;
    }

    int add(Ref ref, String title, long day, long tick, boolean temporary, BlockPos place, Photo photo) {
        if (!readable || entries.size() >= LIMIT || serial == Integer.MAX_VALUE || !validTitle(title)
                || day < 1 || tick < 0 || tick > Long.MAX_VALUE - WEEK
                || !validSite(ref, place, photo) || entries.stream().anyMatch(e -> e.ref.equals(ref))) return 0;
        entries.add(new Entry(++serial, ref, title, day, tick, temporary ? tick + WEEK : 0,
                place == null ? null : place.immutable(), photo));
        setDirty();
        return serial;
    }

    private static boolean validSite(Ref ref, BlockPos place, Photo photo) {
        return place == null ? !ref.code().equals("H") && photo == null : ref.equals(here(place));
    }

    boolean rename(int id, String title) {
        var e = find(id);
        if (e == null || !validTitle(title)) return false;
        entries.set(entries.indexOf(e), new Entry(id, e.ref, title, e.day, e.tick, e.until, e.place, e.photo));
        setDirty();
        return true;
    }

    boolean remove(int id) {
        if (!entries.removeIf(e -> e.id == id)) return false;
        setDirty();
        return true;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putUUID("owner", owner);
        tag.putString("dimension", dimension);
        tag.putInt("version", 1);
        tag.putInt("serial", serial);
        var list = new ListTag();
        for (var e : entries) {
            var n = new CompoundTag();
            n.putInt("id", e.id);
            n.putString("source", e.ref.code());
            n.putUUID("revision", e.ref.revision());
            n.putString("title", e.title);
            n.putLong("day", e.day);
            n.putLong("tick", e.tick);
            n.putLong("until", e.until);
            if (e.place != null) n.putLong("place", e.place.asLong());
            if (e.photo != null) n.putByteArray("rgb", e.photo.rgb());
            list.add(n);
        }
        tag.put("pages", list);
        return tag;
    }

    static AlbumBook load(CompoundTag tag, UUID owner, String dimension) {
        var book = new AlbumBook(owner, dimension);
        if (!book.read(tag)) {
            book.entries.clear();
            book.readable = false;
        }
        return book;
    }

    private boolean read(CompoundTag tag) {
        if (tag.getInt("version") != 1 || !tag.hasUUID("owner") || !tag.getUUID("owner").equals(owner)
                || !dimension.equals(tag.getString("dimension")) || !tag.contains("serial", Tag.TAG_INT)
                || !(tag.get("pages") instanceof ListTag pages) || pages.size() > LIMIT) return false;
        serial = tag.getInt("serial");
        int last = 0;
        for (Tag row : pages) {
            if (!(row instanceof CompoundTag n) || !n.hasUUID("revision")
                    || !n.contains("id", Tag.TAG_INT) || !n.contains("tick", Tag.TAG_LONG)
                    || !n.contains("until", Tag.TAG_LONG) || !n.contains("day", Tag.TAG_LONG)
                    || n.contains("place") && !n.contains("place", Tag.TAG_LONG)) return false;
            int id = n.getInt("id");
            String title = n.getString("title"), code = n.getString("source");
            long tick = n.getLong("tick"), day = n.getLong("day"), until = n.getLong("until");
            if (id <= last || id > serial || day < 1 || tick < 0 || tick > Long.MAX_VALUE - WEEK
                    || until != 0 && until != tick + WEEK || !validTitle(title)
                    || !code.matches("H|[SBJRFW][1-9][0-9]{0,18}")) return false;
            var ref = new Ref(code, n.getUUID("revision"));
            var place = n.contains("place") ? BlockPos.of(n.getLong("place")) : null;
            Photo photo = null;
            if (n.contains("rgb")) {
                byte[] rgb = n.getByteArray("rgb");
                if (rgb.length != Photo.BYTES) return false;
                photo = new Photo(rgb);
            }
            if (!validSite(ref, place, photo) || entries.stream().anyMatch(e -> e.ref.equals(ref))) return false;
            entries.add(new Entry(id, ref, title, day, tick, until, place, photo));
            last = id;
        }
        return serial >= last;
    }
}
