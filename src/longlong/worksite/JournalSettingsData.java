package longlong.worksite;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import longlong.worksite.WorkshopFeatures.Choice;
import longlong.worksite.WorkshopFeatures.Feature;
import longlong.worksite.WorkshopFeatures.Layer;
import longlong.worksite.WorkshopFeatures.Profile;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

/** Only explicit field overrides live here. Looking at a world must not pin its current defaults. */
final class JournalSettingsData extends SavedData {
    private static final String KEY = "craftai_journal_settings";
    private static final Factory<JournalSettingsData> FACTORY = new Factory<>(
            JournalSettingsData::new, JournalSettingsData::load, DataFixTypes.LEVEL);
    private final Map<UUID, Layer> owners = new HashMap<>();

    static Layer read(MinecraftServer server, UUID owner) {
        var data = server.overworld().getDataStorage().get(FACTORY, KEY);
        return data == null ? Layer.INHERIT : data.forOwner(owner);
    }

    static void write(MinecraftServer server, UUID owner, Layer next) {
        server.overworld().getDataStorage().computeIfAbsent(FACTORY, KEY).replace(owner, next);
    }

    Layer forOwner(UUID owner) {
        return owners.getOrDefault(owner, Layer.INHERIT);
    }

    void replace(UUID owner, Layer next) {
        if (next.equals(forOwner(owner))) return;
        if (next.equals(Layer.INHERIT)) owners.remove(owner);
        else owners.put(owner, next);
        setDirty();
    }

    static JournalSettingsData load(CompoundTag tag, HolderLookup.Provider lookup) {
        var data = new JournalSettingsData();
        var owners = tag.getCompound("owners");
        for (String key : owners.getAllKeys()) {
            if (!owners.contains(key, Tag.TAG_COMPOUND)) continue;
            var entry = owners.getCompound(key);
            try {
                var owner = UUID.fromString(key);
                var profile = entry.contains("profile") ? Profile.valueOf(entry.getString("profile")) : null;
                var choices = new EnumMap<Feature, Choice>(Feature.class);
                for (Feature feature : Feature.values()) {
                    if (entry.contains(feature.name())) {
                        choices.put(feature, Choice.valueOf(entry.getString(feature.name())));
                    }
                }
                var layer = new Layer(profile, choices);
                if (!layer.equals(Layer.INHERIT)) data.owners.put(owner, layer);
            } catch (IllegalArgumentException invalid) {
                // A malformed entry cannot supply a profile or switches for this owner.
            }
        }
        return data;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider lookup) {
        var entries = new CompoundTag();
        owners.forEach((id, layer) -> {
            var entry = new CompoundTag();
            if (layer.profile() != null) entry.putString("profile", layer.profile().name());
            layer.choices().forEach((feature, choice) -> entry.putString(feature.name(), choice.name()));
            entries.put(id.toString(), entry);
        });
        tag.put("owners", entries);
        return tag;
    }
}
