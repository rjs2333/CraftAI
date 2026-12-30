package longlong.worksite;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import static longlong.worksite.BuildRelayGame.*;
import static longlong.worksite.BuildRelayPlan.*;

/** The owner's recent finished works, never a stored grant to build or remove blocks. */
final class BuildRelayBook extends SavedData {
    static final int KEEP = 8;
    private static final Factory<BuildRelayBook> FACTORY =
            new Factory<>(BuildRelayBook::new, BuildRelayBook::load, DataFixTypes.LEVEL);
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N} ·_-]{1,24}");

    record Entry(Work work, String dimension, int x, int y, int z) {}
    private final List<Entry> entries = new ArrayList<>();

    static boolean validName(String s) { return !s.isBlank() && NAME.matcher(s).matches(); }

    private static String key(ServerPlayer owner) { return "craftai_relay_" + owner.getUUID(); }

    static Entry read(ServerPlayer owner, int number) {
        var book = owner.serverLevel().getServer().overworld().getDataStorage().get(FACTORY, key(owner));
        return book == null ? null : book.entry(number);
    }

    static void record(ServerPlayer owner, Entry entry) {
        owner.serverLevel().getServer().overworld().getDataStorage()
                .computeIfAbsent(FACTORY, key(owner)).add(entry);
    }

    Entry entry(int number) {
        return number >= 1 && number <= entries.size() ? entries.get(number - 1) : null;
    }

    void add(Entry entry) {
        entries.addFirst(entry);
        if (entries.size() > KEEP) entries.removeLast();
        setDirty();
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var works = new ListTag();
        for (var entry : entries) {
            var work = entry.work();
            var row = new CompoundTag();
            row.putString("title", work.title());
            row.putString("mode", work.mode().name());
            row.putString("goal", work.goal());
            row.putString("guess", work.guess().name());
            row.putString("dimension", entry.dimension());
            row.putInt("x", entry.x());
            row.putInt("y", entry.y());
            row.putInt("z", entry.z());
            var turns = new ListTag();
            for (var turn : work.turns()) {
                var t = new CompoundTag();
                t.putInt("mine", turn.mine());
                t.putString("idea", turn.idea().name());
                t.putInt("placed", turn.placed());
                t.putInt("undone", turn.undone());
                if (turn.followed() > 0) t.putInt("followed", turn.followed());
                turns.add(t);
            }
            row.put("turns", turns);
            works.add(row);
        }
        tag.put("works", works);
        return tag;
    }

    static BuildRelayBook load(CompoundTag tag, HolderLookup.Provider registries) {
        var book = new BuildRelayBook();
        var works = tag.getList("works", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(KEEP, works.size()); i++) {
            var row = works.getCompound(i);
            try {
                var title = row.getString("title");
                var mode = Mode.valueOf(row.getString("mode"));
                var goal = row.getString("goal");
                var dimension = row.getString("dimension");
                if (!validName(title) || (mode == Mode.BLIND ? !validName(goal) : !goal.isEmpty())
                        || !Policy.registryId(dimension)) continue;
                var guess = Idea.valueOf(row.getString("guess"));
                var list = row.getList("turns", Tag.TAG_COMPOUND);
                if (list.isEmpty() || list.size() > MAX_ROUNDS) continue;
                var turns = new ArrayList<Turn>();
                for (int j = 0; j < list.size(); j++) {
                    var t = list.getCompound(j);
                    int mine = t.getInt("mine"), placed = t.getInt("placed"), undone = t.getInt("undone");
                    int followed = t.getInt("followed"); // Absent in existing Creative albums.
                    boolean partner = placed > 0 && placed <= LIMIT - mine && undone >= 0 && undone < placed && followed == 0;
                    boolean manual = placed == 0 && undone == 0 && followed > 0 && followed <= LIMIT - mine;
                    if (mine < 1 || mine >= LIMIT || !(partner || manual)) throw new IllegalArgumentException("turn size");
                    turns.add(new Turn(mine, Idea.valueOf(t.getString("idea")), placed, undone, followed));
                }
                var work = new Work(title, mode, goal, guess, List.copyOf(turns));
                book.entries.add(new Entry(work, dimension, row.getInt("x"), row.getInt("y"), row.getInt("z")));
            } catch (IllegalArgumentException invalidEntry) {
                // An unreadable entry must not prevent opening the rest of the album.
            }
        }
        return book;
    }
}
