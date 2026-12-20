package craftai.alloyqa;

import java.util.Arrays;

/** No Minecraft fixture is needed to test selecting an optional empty hand. */
public final class SpawnSlotCheck {
    public static void main(String[] args) {
        var firstJoin = new String[9];
        firstJoin[0] = "modern_industrialization:guidebook";
        firstJoin[8] = "other_mod:starter_item";
        var before = firstJoin.clone();
        if (SpawnSlot.poll(0, i -> firstJoin[i] == null) != 7 || !Arrays.equals(firstJoin, before)) {
            throw new AssertionError("startup_items_blocked_binding_or_mutated");
        }
        Arrays.fill(firstJoin, "test:occupied");
        if (SpawnSlot.poll(4, i -> firstJoin[i] == null) != 4) {
            throw new AssertionError("full_hotbar_should_not_veto_binding");
        }
        if (SpawnSlot.poll(0, i -> true) != 8) {
            throw new AssertionError("old_empty_start_path_not_preserved");
        }
        System.out.println("PASS startup guide, non-default occupied slot, full hotbar and empty control");
    }
}
