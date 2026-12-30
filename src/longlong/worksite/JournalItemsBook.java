package longlong.worksite;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import longlong.worksite.JournalItems.Kind;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;

/** A bounded index of issued papers. No text, locations, stock or permissions are copied to the item. */
final class JournalItemsBook extends SavedData {
    record Ref(Kind kind, long number, String evidence) {}

    private final UUID owner;
    private final UUID world;
    private final Map<UUID, Ref> seals = new HashMap<>();
    private boolean readable;

    JournalItemsBook(UUID owner) {
        this(owner, UUID.randomUUID());
        readable = true;
    }

    private JournalItemsBook(UUID owner, UUID world) {
        this.owner = owner;
        this.world = world;
    }

    static JournalItemsBook get(ServerPlayer owner, boolean create) {
        var server = owner.serverLevel().getServer();
        var storage = server.overworld().getDataStorage();
        UUID id = owner.getUUID();
        String key = "ourscraft_papers_" + id;
        var factory = new Factory<>(() -> new JournalItemsBook(id), (n, lookup) -> load(n, id), DataFixTypes.LEVEL);
        var book = storage.get(factory, key);
        if (book != null) return book;
        // DimensionDataStorage can also return null for a file that failed to decode.
        var file = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(key + ".dat");
        if (!Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return new JournalItemsBook(id, null);
        return create ? storage.computeIfAbsent(factory, key) : null;
    }

    boolean readable() { return readable; }
    boolean issued(Ref ref) { return seals.containsValue(ref); }

    boolean conflicts(Ref ref) {
        // Story routes have separate sequences: a crew handoff and a shop receipt can share a number.
        if (ref.kind == Kind.STORY) return false;
        for (var old : seals.values()) {
            if (old.kind != ref.kind) continue;
            if (old.number == ref.number && !old.equals(ref)) return true;
            if (ref.kind == Kind.ORDER && old.number > ref.number) return true;
        }
        return false;
    }

    CompoundTag issue(Ref ref) {
        if (!readable || issued(ref) || conflicts(ref)) return null;
        if (ref.kind == Kind.COMMISSION) {
            // A player can request the eight retained notes in any order.
            var notes = seals.values().stream().filter(r -> r.kind == Kind.COMMISSION).toList();
            if (notes.size() == CommissionBook.LIMIT) {
                long oldest = notes.stream().mapToLong(Ref::number).min().orElseThrow();
                seals.values().removeIf(r -> r.kind == Kind.COMMISSION && r.number == oldest);
            }
        } else {
            seals.values().removeIf(r -> r.kind == ref.kind);
        }
        UUID seal = UUID.randomUUID();
        seals.put(seal, ref);
        setDirty();
        var paper = header();
        paper.putUUID("seal", seal);
        return paper;
    }

    static boolean valid(CompoundTag paper) {
        return paper.contains("version", Tag.TAG_INT) && paper.getInt("version") == 1
                && paper.hasUUID("owner") && paper.hasUUID("world") && paper.hasUUID("seal");
    }

    boolean sameWorld(CompoundTag paper) {
        return readable && world.equals(paper.getUUID("world"));
    }

    Ref resolve(CompoundTag paper) {
        if (!valid(paper) || !owner.equals(paper.getUUID("owner")) || !sameWorld(paper)) return null;
        return seals.get(paper.getUUID("seal"));
    }

    private CompoundTag header() {
        var n = new CompoundTag();
        n.putInt("version", 1);
        n.putUUID("owner", owner);
        n.putUUID("world", world);
        return n;
    }

    @Override public CompoundTag save(CompoundTag n, HolderLookup.Provider provider) {
        n.merge(header());
        var rows = new ListTag();
        seals.forEach((seal, ref) -> {
            var row = new CompoundTag();
            row.putUUID("seal", seal);
            row.putString("kind", ref.kind.name());
            row.putLong("number", ref.number);
            row.putString("evidence", ref.evidence);
            rows.add(row);
        });
        n.put("papers", rows);
        return n;
    }

    static JournalItemsBook load(CompoundTag n, UUID owner) {
        var book = new JournalItemsBook(owner, n.hasUUID("world") ? n.getUUID("world") : null);
        if (book.world == null || !n.contains("version", Tag.TAG_INT) || n.getInt("version") != 1
                || !n.hasUUID("owner") || !owner.equals(n.getUUID("owner"))
                || !n.contains("papers", Tag.TAG_LIST)) return book;
        var rows = n.getList("papers", Tag.TAG_COMPOUND);
        if (rows.isEmpty() || rows.size() > CommissionBook.LIMIT + 2) return book;
        int notes = 0;
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.getCompound(i);
            Kind kind;
            try {
                kind = Kind.valueOf(row.getString("kind"));
            } catch (IllegalArgumentException unknown) {
                return book;
            }
            long number = row.getLong("number");
            var evidence = row.getString("evidence");
            if (!row.hasUUID("seal") || !row.contains("number", Tag.TAG_LONG) || number < 1
                    || evidence.isBlank() || evidence.length() > 256
                    || kind == Kind.COMMISSION && (number > Integer.MAX_VALUE || ++notes > CommissionBook.LIMIT))
                return book;
            for (var old : book.seals.values())
                if (old.kind == kind && (kind != Kind.COMMISSION || old.number == number)) return book;
            if (book.seals.put(row.getUUID("seal"), new Ref(kind, number, evidence)) != null) return book;
        }
        book.readable = true;
        return book;
    }
}
