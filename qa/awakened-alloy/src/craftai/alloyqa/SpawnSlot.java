package craftai.alloyqa;

import java.util.function.IntPredicate;

/** Optional QA hotbar selection. Occupied slots do not veto native companion binding. */
final class SpawnSlot {
    private SpawnSlot() {}

    static int poll(int selected, IntPredicate empty) {
        for (int slot = 8; slot >= 0; --slot) {
            if (empty.test(slot)) return slot;
        }
        return selected;
    }
}
