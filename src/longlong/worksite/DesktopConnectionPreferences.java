package longlong.worksite;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

/** Owner-selected connection preferences for this particular singleplayer save. */
final class DesktopConnectionPreferences extends SavedData {
    private static final Factory<DesktopConnectionPreferences> FACTORY = new Factory<>(
            DesktopConnectionPreferences::new, DesktopConnectionPreferences::load, DataFixTypes.LEVEL);

    record Selection(UUID owner, UUID companion, String dimension, boolean follow, boolean delivery) {
        Selection {
            Objects.requireNonNull(owner);
            Objects.requireNonNull(companion);
            Objects.requireNonNull(dimension);
        }

        boolean matches(UUID ownerId, UUID companionId, String dim) {
            return owner.equals(ownerId) && companion.equals(companionId) && dimension.equals(dim);
        }

        Selection withFollow(boolean enabled) { return new Selection(owner, companion, dimension, enabled, delivery); }
        Selection withDelivery(boolean enabled) { return new Selection(owner, companion, dimension, follow, enabled); }
    }

    private Selection selection;

    static DesktopConnectionPreferences get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "craftai_desktop_connection");
    }

    /** A journal read must not create a connection record in a new save. */
    static Selection find(MinecraftServer server, UUID owner) {
        var stored = server.overworld().getDataStorage().get(FACTORY, "craftai_desktop_connection");
        return stored == null || stored.selection == null || !stored.selection.owner.equals(owner)
                ? null : stored.selection;
    }

    Selection selection() { return selection; }

    void select(UUID owner, UUID companion, String dimension) {
        update(new Selection(owner, companion, dimension, false, false));
    }

    boolean follow(UUID owner, boolean enabled) {
        if (selection == null || !selection.owner.equals(owner)) return false;
        update(selection.withFollow(enabled));
        return true;
    }

    boolean delivery(UUID owner, boolean enabled) {
        if (selection == null || !selection.owner.equals(owner)) return false;
        update(selection.withDelivery(enabled));
        return true;
    }

    void disconnect(UUID owner) {
        if (selection != null && selection.owner.equals(owner)) update(null);
    }

    private void update(Selection next) {
        if (!Objects.equals(selection, next)) {
            selection = next;
            setDirty();
        }
    }

    static DesktopConnectionPreferences load(CompoundTag tag, HolderLookup.Provider lookup) {
        var result = new DesktopConnectionPreferences();
        if (!tag.contains("selection", Tag.TAG_COMPOUND)) return result;
        var data = tag.getCompound("selection");
        try {
            if (!data.contains("dimension", Tag.TAG_STRING) || !data.contains("follow", Tag.TAG_BYTE)
                    || !data.contains("delivery", Tag.TAG_BYTE)) return result;
            result.selection = new Selection(data.getUUID("owner"), data.getUUID("companion"),
                    data.getString("dimension"), data.getBoolean("follow"), data.getBoolean("delivery"));
        } catch (RuntimeException ignored) { /* A save without a readable selection has no connection to restore. */ }
        return result;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider lookup) {
        if (selection == null) {
            tag.remove("selection");
            return tag;
        }
        var data = new CompoundTag();
        data.putUUID("owner", selection.owner);
        data.putUUID("companion", selection.companion);
        data.putString("dimension", selection.dimension);
        data.putBoolean("follow", selection.follow);
        data.putBoolean("delivery", selection.delivery);
        tag.put("selection", data);
        return tag;
    }
}
