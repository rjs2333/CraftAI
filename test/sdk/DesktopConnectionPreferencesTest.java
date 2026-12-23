package longlong.worksite;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Actual SavedData NBT round trips; no simulated game connection is reported as live. */
public final class DesktopConnectionPreferencesTest {
    static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final UUID COMPANION = UUID.fromString("00000000-0000-0000-0000-000000000002");
    static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000003");
    static final String DIM = "minecraft:overworld";

    private static DesktopConnectionPreferences restart(DesktopConnectionPreferences before) {
        return DesktopConnectionPreferences.load(before.save(new CompoundTag(), null), null);
    }

    public static void main(String[] args) {
        var store = new DesktopConnectionPreferences();
        assert restart(store).selection() == null;
        assert !store.follow(OWNER, true) && !store.delivery(OWNER, true);
        store.select(OWNER, COMPANION, DIM);
        assert !store.selection().follow() && !store.selection().delivery();
        assert store.follow(OWNER, true) && store.delivery(OWNER, true);

        store = restart(store);
        var selected = store.selection();
        assert selected.matches(OWNER, COMPANION, DIM);
        assert selected.follow() && selected.delivery();
        assert !selected.matches(OTHER, COMPANION, DIM);
        assert !selected.matches(OWNER, OTHER, DIM);
        assert !selected.matches(OWNER, COMPANION, "minecraft:the_nether");
        assert new DesktopConnectionPreferences().selection() == null;

        // Only the selected owner's decisions are updated, even without a live pair.
        assert !store.follow(OTHER, false) && !store.delivery(OTHER, false);
        store.disconnect(OTHER);
        assert store.selection().equals(selected);
        assert store.follow(OWNER, false);
        store = restart(store);
        assert !store.selection().follow() && store.selection().delivery();
        assert store.delivery(OWNER, false);
        store = restart(store);
        assert !store.selection().follow() && !store.selection().delivery();
        assert store.selection().matches(OWNER, COMPANION, DIM);

        // An explicit new pairing remains read-only until separately enabled as before.
        store.follow(OWNER, true);
        store.delivery(OWNER, true);
        store.select(OWNER, OTHER, DIM);
        store = restart(store);
        assert store.selection().matches(OWNER, OTHER, DIM);
        assert !store.selection().follow() && !store.selection().delivery();
        var data = store.save(new CompoundTag(), null);
        data.getCompound("selection").remove("owner");
        assert DesktopConnectionPreferences.load(data, null).selection() == null;
        var reusable = store.save(new CompoundTag(), null);
        store.disconnect(OWNER);
        assert DesktopConnectionPreferences.load(store.save(reusable, null), null).selection() == null;
        System.out.println("PASS desktop connection saved selection, explicit permissions, exact pair, reselect and revoke across reload");
    }
}
