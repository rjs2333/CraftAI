package longlong.worksite;

import java.util.EnumSet;
import java.util.UUID;
import longlong.worksite.JournalMemory.Rules;
import longlong.worksite.JournalMemory.Topic;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

/** Only the eight display rules live here. Albums and travel notebooks remain dimension-local. */
final class JournalMemoryData extends SavedData {
    private static final String PREFIX = "ourscraft_journal_memory_";
    private final UUID owner;
    private Rules rules;

    JournalMemoryData(UUID owner, Rules rules) {
        this.owner = owner;
        this.rules = rules;
    }

    private static Factory<JournalMemoryData> factory(UUID owner) {
        return new Factory<>(() -> new JournalMemoryData(owner, Rules.DEFAULT),
                (tag, registries) -> new JournalMemoryData(owner, decode(tag, owner)), DataFixTypes.LEVEL);
    }

    static Rules read(ServerPlayer owner) {
        var id = owner.getUUID();
        var data = owner.serverLevel().getServer().overworld().getDataStorage().get(factory(id), PREFIX + id);
        return data == null ? Rules.DEFAULT : data.rules;
    }

    static void write(MinecraftServer server, UUID owner, Rules next) {
        var data = server.overworld().getDataStorage().computeIfAbsent(factory(owner), PREFIX + owner);
        data.rules = next;
        data.setDirty();
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("version", 1);
        tag.putUUID("owner", owner);
        for (var topic : Topic.values()) {
            var row = new CompoundTag();
            row.putBoolean("suggest", rules.automatic().contains(topic));
            row.putBoolean("show", rules.shown().contains(topic));
            row.putBoolean("mention", rules.mentioned().contains(topic));
            tag.put(topic.name(), row);
        }
        return tag;
    }

    static Rules decode(CompoundTag tag, UUID owner) {
        if (tag.getInt("version") != 1 || !tag.hasUUID("owner") || !owner.equals(tag.getUUID("owner")))
            return null;
        var automatic = EnumSet.noneOf(Topic.class);
        var shown = EnumSet.noneOf(Topic.class);
        var mentioned = EnumSet.noneOf(Topic.class);
        for (var topic : Topic.values()) {
            var row = tag.getCompound(topic.name());
            if (!flag(row, "suggest") || !flag(row, "show") || !flag(row, "mention")) return null;
            if (row.getBoolean("suggest")) automatic.add(topic);
            if (row.getBoolean("show")) shown.add(topic);
            if (row.getBoolean("mention")) mentioned.add(topic);
        }
        if (automatic.contains(Topic.HERE) || !shown.containsAll(mentioned)) return null;
        return new Rules(automatic, shown, mentioned);
    }

    private static boolean flag(CompoundTag row, String key) {
        return row.contains(key, Tag.TAG_BYTE) && (row.getByte(key) == 0 || row.getByte(key) == 1);
    }
}
