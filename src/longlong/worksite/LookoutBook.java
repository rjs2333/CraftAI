package longlong.worksite;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import longlong.learning.LookoutRhythm;
import longlong.learning.LookoutRhythm.Pace;
import longlong.worksite.JournalCare.Preferences;
import longlong.worksite.JournalCare.Topic;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

/** The per-owner opt-in, bounded material history and optional local filters survive this visit. */
final class LookoutBook extends SavedData {
    private static final Factory<LookoutBook> FACTORY =
            new Factory<>(LookoutBook::new, LookoutBook::load, DataFixTypes.LEVEL);
    static final List<String> MATERIALS = List.of("diamond", "ancient_debris", "obsidian", "emerald",
            "iron_ingot", "raw_iron", "gold_ingot", "raw_gold", "redstone", "lapis_lazuli",
            "amethyst_shard", "quartz", "raw_copper", "coal");
    private final Set<String> seen = new HashSet<>();
    private Preferences preferences = Preferences.DEFAULTS;
    boolean enabled;
    boolean quiet;
    boolean sampled;
    ResourceKey<Level> dimension;
    final LookoutRhythm rhythm = new LookoutRhythm();

    static LookoutBook find(ServerPlayer owner, boolean create) {
        var storage = owner.serverLevel().getServer().overworld().getDataStorage();
        String key = "ourscraft_lookout_" + owner.getUUID();
        return create ? storage.computeIfAbsent(FACTORY, key) : storage.get(FACTORY, key);
    }

    Preferences preferences() { return preferences; }

    void configure(Preferences next) {
        if (preferences.equals(next)) return;
        if (!next.on(Topic.MATERIAL)) ignoreBag();
        preferences = next;
        setDirty();
    }

    void ignoreBag() {
        sampled = false;
        rhythm.forgetMaterial();
    }

    void reset() {
        sampled = false;
        dimension = null;
        rhythm.clear();
    }

    void start() {
        if (!enabled || quiet) reset();
        enabled = true;
        quiet = false;
        setDirty();
    }

    void silence(boolean permanently) {
        reset();
        if (permanently) {
            enabled = false;
            seen.clear();
            setDirty();
        }
        quiet = enabled;
    }

    void observeBag(long now, Set<String> held) {
        String first = null;
        for (String id : MATERIALS) {
            if (!held.contains(id) || !seen.add(id)) continue;
            if (sampled && first == null) first = id;
            setDirty();
        }
        sampled = true;
        rhythm.bag(now, first, held);
    }

    static LookoutBook load(CompoundTag tag, HolderLookup.Provider provider) {
        var book = new LookoutBook();
        if (tag.getInt("version") != 1) return book;
        if (tag.contains("care")) {
            var care = tag.getCompound("care");
            var muted = EnumSet.noneOf(Topic.class);
            for (Topic topic : Topic.values()) if (care.getBoolean(topic.name())) muted.add(topic);
            var name = care.getString("name");
            var pace = Pace.NORMAL;
            for (Pace choice : Pace.values()) if (choice.name().equals(care.getString("pace"))) pace = choice;
            book.preferences = new Preferences(JournalCare.validName(name) ? name : "", pace, muted);
        }
        if (!tag.getBoolean("enabled")) return book;
        book.enabled = true;
        var stored = tag.getCompound("seen");
        for (String id : MATERIALS) if (stored.getBoolean(id)) book.seen.add(id);
        return book;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        tag.putInt("version", 1);
        tag.putBoolean("enabled", enabled);
        var stored = new CompoundTag();
        for (String id : seen) stored.putBoolean(id, true);
        tag.put("seen", stored);
        // An old save with untouched preferences keeps its exact version-1 shape.
        if (preferences.equals(Preferences.DEFAULTS)) tag.remove("care");
        else {
            var care = new CompoundTag();
            care.putString("name", preferences.name());
            care.putString("pace", preferences.pace().name());
            for (Topic topic : preferences.muted()) care.putBoolean(topic.name(), true);
            tag.put("care", care);
        }
        return tag;
    }
}
