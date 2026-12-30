package longlong.worksite;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import longlong.worksite.CrewRound.End;
import longlong.worksite.CrewRound.Offer;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

/** A short, owner-local account of observed actions. No living actor, location or permission can be restored. */
final class CrewBook extends SavedData {
    private static final Factory<CrewBook> FACTORY = new Factory<>(CrewBook::new, CrewBook::load, DataFixTypes.LEVEL);
    private static final int KEEP = 8;
    private final ArrayDeque<Story> recent = new ArrayDeque<>();
    // At most two partners per retained story plus two in the open order. A nickname is
    // only a local display label; trade and pickup checks always use the actual entities.
    private final Map<UUID, Integer> nicknames = new HashMap<>();
    private long serial;

    record Story(long id, Offer offer, UUID maid, int stock, int purse, int vault, int paid, boolean collected, End end) {}

    static CrewBook of(ServerPlayer owner) {
        return owner.serverLevel().getServer().overworld().getDataStorage()
                .computeIfAbsent(FACTORY, "ourscraft_crew_" + owner.getUUID());
    }

    static Story latest(ServerPlayer owner) {
        var book = owner.serverLevel().getServer().overworld().getDataStorage()
                .get(FACTORY, "ourscraft_crew_" + owner.getUUID());
        return book == null ? null : book.find(0);
    }

    CrewRound begin(Offer offer, long now) {
        nickname(offer.buyer());
        setDirty();
        return new CrewRound(++serial, offer, now);
    }

    int nickname(UUID actor) {
        return remember(actor, 0);
    }

    private int remember(UUID actor, int preferred) {
        var known = nicknames.get(actor);
        if (known != null) return known;
        if (preferred <= 0 || preferred > 2 * (KEEP + 1) || nicknames.containsValue(preferred)) {
            preferred = 1;
            while (nicknames.containsValue(preferred)) preferred++;
        }
        nicknames.put(actor, preferred);
        return preferred;
    }

    Story close(CrewRound round, End end) {
        if ((end == End.COMPLETE) != (round.step == CrewRound.Step.DELIVERED))
            throw new IllegalStateException("crew receipt disagrees with the handoff");
        var story = new Story(round.id, round.offer, round.maid, round.stock, round.purse,
                round.vault, round.paid, round.hasBagProof(), end);
        if (round.maid != null) nickname(round.maid);
        recent.addFirst(story);
        if (recent.size() > KEEP) {
            recent.removeLast();
            nicknames.keySet().removeIf(id -> recent.stream().noneMatch(s ->
                    id.equals(s.offer().buyer()) || id.equals(s.maid())));
        }
        setDirty();
        return story;
    }

    Story find(long id) {
        if (id == 0) return recent.peekFirst();
        for (var story : recent) if (story.id() == id) return story;
        return null;
    }

    java.util.List<Long> otherOrders(long current) {
        return recent.stream().map(Story::id).filter(id -> id != current).toList();
    }

    Story together(UUID partner) {
        for (var story : recent) {
            if (story.end() == End.COMPLETE
                    && (partner.equals(story.offer().buyer()) || partner.equals(story.maid()))) return story;
        }
        return null;
    }

    @Override public CompoundTag save(CompoundTag data, HolderLookup.Provider lookup) {
        data.putLong("serial", serial);
        var rows = new ListTag();
        for (var s : recent) {
            var n = new CompoundTag();
            var offer = s.offer();
            n.putLong("id", s.id());
            n.putUUID("buyer", offer.buyer());
            n.putInt("buyerName", nicknames.get(offer.buyer()));
            n.putString("job", offer.job());
            n.putString("item", offer.item());
            n.putInt("row", offer.row());
            n.putInt("price", offer.price());
            n.putInt("uses", offer.uses());
            n.putInt("remaining", offer.remaining());
            if (s.maid() != null) {
                n.putUUID("maid", s.maid());
                n.putInt("maidName", nicknames.get(s.maid()));
            }
            n.putInt("stock", s.stock());
            n.putInt("purse", s.purse());
            n.putInt("vault", s.vault());
            n.putInt("paid", s.paid());
            n.putBoolean("collected", s.collected());
            n.putString("end", s.end().name());
            rows.add(n);
        }
        data.put("stories", rows);
        return data;
    }

    static CrewBook load(CompoundTag data, HolderLookup.Provider lookup) {
        var book = new CrewBook();
        book.serial = Math.max(0, data.getLong("serial"));
        var rows = data.getList("stories", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(KEEP, rows.size()); i++) {
            var n = rows.getCompound(i);
            if (!n.hasUUID("buyer") || n.getLong("id") <= 0 || n.getLong("id") > book.serial
                    || !Policy.registryId(n.getString("job")) || !Policy.registryId(n.getString("item"))
                    || n.getInt("row") <= 0 || n.getInt("price") <= 0 || n.getInt("remaining") <= 0
                    || !n.contains("uses", Tag.TAG_INT) || n.getInt("uses") < 0
                    || !n.contains("stock", Tag.TAG_INT) || !n.contains("purse", Tag.TAG_INT)
                    || !n.contains("vault", Tag.TAG_INT) || !n.contains("paid", Tag.TAG_INT)
                    || n.contains("maid") && !n.hasUUID("maid")) continue;
            End end;
            try { end = End.valueOf(n.getString("end")); }
            catch (IllegalArgumentException unknown) { continue; }
            var offer = new Offer(n.getUUID("buyer"), n.getString("job"), n.getString("item"),
                    n.getInt("row"), n.getInt("price"), n.getInt("uses"), n.getInt("remaining"));
            if (n.getBoolean("collected") && (n.getInt("paid") <= 0 || n.getInt("paid") > offer.price()
                    || n.getInt("stock") < offer.price() || n.getInt("purse") < 0 || n.getInt("vault") < 0)) continue;
            if (end == End.COMPLETE && !n.getBoolean("collected")) continue;
            UUID maid = n.hasUUID("maid") ? n.getUUID("maid") : null;
            book.remember(offer.buyer(), n.getInt("buyerName"));
            if (maid != null) book.remember(maid, n.getInt("maidName"));
            book.recent.addLast(new Story(n.getLong("id"), offer, maid,
                    n.getInt("stock"), n.getInt("purse"), n.getInt("vault"),
                    n.getInt("paid"), n.getBoolean("collected"), end));
        }
        return book;
    }
}
