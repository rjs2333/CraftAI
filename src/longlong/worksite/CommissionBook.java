package longlong.worksite;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

/** One invitation or agreement per owner. Closing it leaves no resident identity or meeting coordinates. */
final class CommissionBook extends SavedData {
    static final int LIMIT = 8;
    static final long INVITE = 2 * 1200L, TERM = 3 * 24000L;
    private final UUID owner;
    private final ArrayDeque<Note> notes = new ArrayDeque<>();
    private int serial;
    private Order current;
    private boolean readable = true;

    enum Place { HOME, WORK, MEETING }
    record Spot(Place place, BlockPos pos, String block) {}
    record Resident(String profession, boolean regular, Place place) {}
    record Road(UUID grant, long siteVersion, String dimension, BlockPos goods, BlockPos till, BlockPos start, Direction along) {
        static Road of(BaseBook b) {
            return new Road(b.grant, b.siteVersion, b.dimension, b.goods, b.till, b.road, b.along);
        }

        boolean matches(BaseBook b) {
            return b != null && equals(of(b));
        }
    }

    record Order(int id, UUID villager, Resident resident, Spot spot, Road road, long start, long after, int dark) {
        boolean accepted() { return after >= 0; }
        long left(long now) {
            return now < start ? 0 : Math.max(0, (accepted() ? TERM : INVITE) - (now - start));
        }
    }

    record Proof(List<Long> lamps, long inspection) {
        Proof { lamps = List.copyOf(lamps); }
        boolean inspected() { return inspection > 0; }
    }

    record Note(int id, Resident resident, long day, boolean byHand, int dark, int light, Proof proof) {}

    CommissionBook(UUID owner) { this.owner = owner; }

    static CommissionBook get(ServerPlayer player, boolean create) {
        var store = player.serverLevel().getServer().overworld().getDataStorage();
        UUID owner = player.getUUID();
        var factory = new Factory<>(() -> new CommissionBook(owner), (n, lookup) -> load(n, owner), DataFixTypes.LEVEL);
        String key = "ourscraft_commission_" + owner;
        return create ? store.computeIfAbsent(factory, key) : store.get(factory, key);
    }

    boolean readable() { return readable; }
    boolean firstVisit() { return serial == 0; }
    Order current() { return current; }
    List<Note> notes() { return List.copyOf(notes); }
    Note latest() { return notes.peekFirst(); }

    Order offer(UUID villager, Resident resident, Spot spot, BaseBook b, long now, int dark) {
        if (current != null && current.left(now) > 0 || latest() != null && latest().proof.inspection > b.serial)
            return null;
        current = new Order(++serial, villager, resident, spot, Road.of(b), now, -1, dark);
        setDirty();
        return current;
    }

    void accept(BaseBook b, long now, int dark) {
        var r = current;
        current = new Order(r.id, r.villager, r.resident, r.spot, r.road, now, b.serial, dark);
        setDirty();
    }

    void close() {
        current = null;
        setDirty();
    }

    Note finish(long day, boolean byHand, int light, Proof proof) {
        var note = new Note(current.id, current.resident, day, byHand, current.dark, light, proof);
        notes.addFirst(note);
        if (notes.size() > LIMIT) notes.removeLast();
        close();
        return note;
    }

    boolean awaitingLamps(BaseBook b, long now) {
        if (!readable || current == null || !current.accepted() || current.left(now) == 0
                || !current.road.matches(b)) return false;
        var progress = proof(current, b);
        return progress == null || progress.lamps.size() < 3;
    }

    // Only the current road owns these rows. Sales and production can use any number of intervening
    // serials, including enough to roll the entire ordinary journal out of memory.
    static Proof proof(Order order, BaseBook b) {
        if (!order.accepted() || !order.road.matches(b) || b.serial < order.after) return null;
        long seen = order.after, inspected = 0;
        var lamps = new ArrayList<Long>(3);
        for (var r : b.roadReceipts) {
            if (r.number() <= seen || r.number() > b.serial) return null;
            seen = r.number();
            boolean lamp = r.action().equals("lamp");
            if (!lamp && !r.action().equals("inspect")) return null;
            if (inspected != 0 || r.day() < 1 || r.earned() != 0 || !r.item().equals("minecraft:torch")
                    || r.quantity() != (lamp ? 1 : 3)) return null;
            if (lamp) {
                if (lamps.size() == 3) return null;
                lamps.add(seen);
            } else {
                if (lamps.size() != 3) return null;
                inspected = seen;
            }
        }
        if (b.lampMask != (1 << lamps.size()) - 1 || b.inspected != (inspected > 0)) return null;
        return new Proof(lamps, inspected);
    }

    private static CompoundTag header(int id, Resident resident, int dark) {
        var n = new CompoundTag();
        n.putInt("id", id);
        n.putString("profession", resident.profession);
        n.putBoolean("regular", resident.regular);
        n.putString("place", resident.place.name());
        n.putInt("dark", dark);
        return n;
    }

    @Override public CompoundTag save(CompoundTag n, HolderLookup.Provider provider) {
        n.putInt("version", 2);
        n.putUUID("owner", owner);
        n.putInt("serial", serial);
        if (current != null) {
            var r = current;
            var row = header(r.id, r.resident, r.dark);
            row.putUUID("villager", r.villager);
            row.putLong("pos", r.spot.pos.asLong());
            row.putString("block", r.spot.block);
            row.putUUID("grant", r.road.grant);
            row.putLong("siteVersion", r.road.siteVersion);
            row.putString("dimension", r.road.dimension);
            row.putLong("goods", r.road.goods.asLong());
            row.putLong("till", r.road.till.asLong());
            row.putLong("road", r.road.start.asLong());
            row.putString("along", r.road.along.getName());
            row.putLong("start", r.start);
            row.putLong("after", r.after);
            n.put("current", row);
        }
        var rows = new ListTag();
        for (var note : notes) {
            var row = header(note.id, note.resident, note.dark);
            row.putLong("day", note.day);
            row.putBoolean("byHand", note.byHand);
            row.putInt("light", note.light);
            row.putLongArray("lamps", note.proof.lamps);
            row.putLong("inspection", note.proof.inspection);
            rows.add(row);
        }
        n.put("notes", rows);
        return n;
    }

    static CommissionBook load(CompoundTag n, UUID owner) {
        var book = new CommissionBook(owner);
        book.readable = false;
        int version = n.getInt("version");
        if ((version != 1 && version != 2) || !n.hasUUID("owner") || !n.getUUID("owner").equals(owner)
                || !n.contains("serial", Tag.TAG_INT) || !n.contains("notes", Tag.TAG_LIST)) return book;
        book.serial = n.getInt("serial");
        if (book.serial < 0 || book.serial == Integer.MAX_VALUE) return book;
        long previous = (long) book.serial + 1;
        if (n.contains("current")) {
            var row = n.getCompound("current");
            var resident = resident(row);
            var along = Direction.byName(row.getString("along"));
            if (resident == null || row.getInt("id") != book.serial || !row.hasUUID("villager")
                    || !row.hasUUID("grant") || !Policy.registryId(row.getString("block"))
                    || !Policy.registryId(row.getString("dimension")) || along == null || !along.getAxis().isHorizontal()
                    || row.getLong("start") < 0 || row.getLong("after") < -1) return book;
            for (String key : List.of("start", "after", "pos", "goods", "till", "road"))
                if (!row.contains(key, Tag.TAG_LONG)) return book;
            // Pre-versioned sites in an old BaseBook start at zero, never at the current site's generation.
            if (version == 2 && (!row.contains("siteVersion", Tag.TAG_LONG) || row.getLong("siteVersion") < 0)) return book;
            long siteVersion = version == 1 ? 0 : row.getLong("siteVersion");
            var road = new Road(row.getUUID("grant"), siteVersion, row.getString("dimension"), BlockPos.of(row.getLong("goods")),
                    BlockPos.of(row.getLong("till")), BlockPos.of(row.getLong("road")), along);
            var spot = new Spot(resident.place, BlockPos.of(row.getLong("pos")), row.getString("block"));
            book.current = new Order(book.serial, row.getUUID("villager"), resident, spot, road,
                    row.getLong("start"), row.getLong("after"), row.getInt("dark"));
            previous = book.serial;
        }
        var rows = n.getList("notes", Tag.TAG_COMPOUND);
        if (rows.size() > LIMIT) return book;
        long newer = Long.MAX_VALUE;
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.getCompound(i);
            var resident = resident(row);
            long[] lamps = row.getLongArray("lamps");
            long inspection = row.getLong("inspection");
            int light = row.getInt("light"), id = row.getInt("id");
            if (resident == null || id >= previous || row.getLong("day") < 1 || light < 8 || light > 15
                    || lamps.length != 3 || lamps[0] < 1 || lamps[0] >= lamps[1] || lamps[1] >= lamps[2]
                    || lamps[2] >= inspection || inspection >= newer) return book;
            var proof = new Proof(List.of(lamps[0], lamps[1], lamps[2]), inspection);
            book.notes.addLast(new Note(id, resident, row.getLong("day"), row.getBoolean("byHand"),
                    row.getInt("dark"), light, proof));
            previous = id;
            newer = lamps[0];
        }
        if (book.current != null && book.current.accepted() && book.latest() != null
                && book.current.after < book.latest().proof.inspection) return book;
        book.readable = true;
        return book;
    }

    private static Resident resident(CompoundTag row) {
        if (row.getInt("id") < 1 || !row.contains("dark", Tag.TAG_INT) || row.getInt("dark") < 0
                || row.getInt("dark") >= 8 || !Policy.registryId(row.getString("profession"))) return null;
        for (var place : Place.values()) {
            if (place.name().equals(row.getString("place")))
                return new Resident(row.getString("profession"), row.getBoolean("regular"), place);
        }
        return null;
    }
}
