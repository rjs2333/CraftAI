package longlong.worksite;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

/** One private serial per owner and save. Pairing state and unfinished machine operations never go to disk. */
final class StarBook extends SavedData {
    private static final Factory<StarBook> FACTORY = new Factory<>(StarBook::new, StarBook::load, DataFixTypes.LEVEL);
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().create();

    record Draft(String id, String title, String body, StarDeck.Goal goal, UUID author) {}
    record Skill(String name, String description, String content, String method, String module, UUID author, long day) {
        Skill {
            // Older notes have one continuous page.
            if (method == null) method = "";
        }
    }
    record Site(String world, long pos) {
        static Site here(ServerPlayer p) { return of(p, p.blockPosition()); }
        static Site of(ServerPlayer p, net.minecraft.core.BlockPos pos) {
            return new Site(p.level().dimension().location().toString(), pos.asLong());
        }
        net.minecraft.core.BlockPos block() { return net.minecraft.core.BlockPos.of(pos); }
        boolean near(ServerPlayer p, double distance) {
            return p.level().dimension().location().toString().equals(world) && block().closerThan(p.blockPosition(), distance);
        }
    }
    record Finish(int number, String id, String ending, long day, Site place) {}
    record Footprint(String key, String item, long day) {}
    record Exercise(String recipe, String signature, Site at, String facing) {}
    record Lesson(String block, String version, String recipe, String signature,
                  String input, String output, int yield, int ticks, Site first, String front,
                  int batches, boolean rotated, String actor, long day) {}

    static final class Trip {
        String id;
        String ending;
        int step, count, baseline;
        Exercise firstBatch;
        Site start;
        UUID team;
        boolean away, paused;
        long accepted;
        UUID ticket = UUID.randomUUID();

        Trip(String id, String ending, Site start, long accepted) {
            this.id = id;
            this.ending = ending;
            this.start = start;
            this.accepted = accepted;
        }
    }

    static final class Dream {
        String idea = "";
        String name = "";
        String state = "new";
        Site site;
        long introduced;
        int stage;
        boolean hidden;
        long fulfilled;
        int page;
    }

    static final class Data {
        Map<String, Shore.Page> shores = new LinkedHashMap<>();
        Map<UUID, Long> firstPairing = new LinkedHashMap<>();
        long revision;
        int number;
        int shuffle;
        String favourite = "";
        String callMe = "";
        StarDeck.Mood mood = StarDeck.Mood.ANY;
        List<String> hand = List.of();
        boolean autoPhotography;
        Map<String, Footprint> firsts = new LinkedHashMap<>();
        // Only a category stays retired. A second pickup must not recreate a deleted first.
        Set<String> retired = new LinkedHashSet<>();
        List<Finish> history = new ArrayList<>();
        Map<String, Draft> drafts = new LinkedHashMap<>();
        Map<String, StarSerial.Edition> serials = new LinkedHashMap<>();
        Map<String, Skill> skills = new LinkedHashMap<>();
        Map<UUID, String> shelves = new LinkedHashMap<>();
        Map<String, Lesson> lessons = new LinkedHashMap<>();
        Set<String> declined = new LinkedHashSet<>();
        Map<String, Long> later = new LinkedHashMap<>();
        Map<String, Trip> resting = new LinkedHashMap<>();
        Trip trip;
        Dream dream = new Dream();
        boolean silent;
    }

    final PhotoSession camera = new PhotoSession();
    CompoundTag negatives = new CompoundTag();
    Data data = new Data();
    boolean readable = true;

    static StarBook get(ServerPlayer player, boolean create) {
        var storage = player.serverLevel().getServer().overworld().getDataStorage();
        String key = "ourscraft_stars_" + player.getUUID();
        var book = create ? storage.computeIfAbsent(FACTORY, key) : storage.get(FACTORY, key);
        return book != null && book.readable ? book : null;
    }

    void changed() {
        data.revision++;
        setDirty();
    }

    /** MineAI's library belongs to the owner. Give each save and companion its own module prefix. */
    String shelf(UUID companion) {
        return data.shelves.computeIfAbsent(companion, key -> {
            setDirty();
            return "oc" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        });
    }

    static long day(ServerPlayer p) { return Math.max(1, p.serverLevel().getDayTime() / 24000L + 1); }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        if (!readable) throw new IllegalStateException("Cannot rewrite an unknown star journal");
        tag.putInt("format", 1);
        tag.put("negatives", negatives.copy());
        // Long bilingual Skill pages can exceed the NBT string size.
        tag.putByteArray("journal", JSON.toJson(data).getBytes(StandardCharsets.UTF_8));
        return tag;
    }

    static StarBook load(CompoundTag tag, HolderLookup.Provider registries) {
        var book = new StarBook();
        book.readable = false;
        if (tag.getInt("format") != 1) return book;
        try {
            var data = JSON.fromJson(new String(tag.getByteArray("journal"), StandardCharsets.UTF_8), Data.class);
            if (data == null || data.dream == null || data.mood == null || data.hand == null
                    || data.firsts == null || data.retired == null || data.history == null || data.drafts == null || data.skills == null
                    || data.declined == null || data.later == null || data.resting == null || data.serials == null
                    || data.lessons == null || data.shelves == null || data.number < 0) return book;
            if (data.trip != null && (data.trip.start == null || data.trip.ticket == null
                    || data.trip.step < 0 || data.trip.count < 0)) return book;
            book.negatives = tag.getCompound("negatives");
            book.data = data;
            book.readable = true;
        } catch (JsonParseException invalid) {
            // Keep the original bytes on disk; a malformed page is not an empty notebook.
        }
        return book;
    }
}
