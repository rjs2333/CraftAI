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
        if (!FixtureProfile.awakeningName().equals("AwakeAlloyQA") || FixtureProfile.awakeningName().length() != 12
                || !FixtureProfile.checked("1234567890ABCDEF").equals("1234567890ABCDEF")) {
            throw new AssertionError("valid_game_profile_boundary_rejected");
        }
        try {
            FixtureProfile.checked("AwakenedAlloyLuaQA"); // old 18-ASCII profile
            throw new AssertionError("oversized_18_character_game_profile_accepted");
        } catch (IllegalArgumentException expected) {
            if (!"fixture_profile_name_invalid".equals(expected.getMessage())) throw expected;
        }
        System.out.println("PASS 18-character fixture profile rejected, 12-character new name and 16 boundary accepted");
        System.out.println("PASS startup guide, non-default occupied slot, full hotbar and empty control");
    }
}
