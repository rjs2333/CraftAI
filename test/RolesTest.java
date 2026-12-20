import longlong.maid.RolePolicy;
import static longlong.maid.RolePolicy.describe;

public final class RolesTest {
    public static void main(String[] args) {
        assert describe(false, true, true).equals(new RolePolicy.Division("unavailable", "unavailable", false));
        assert describe(true, false, false).maid().equals("no_maid_api");
        assert describe(true, true, false).companion().equals("investigate_and_verify");
        assert describe(true, true, true).maid().equals("retain_existing_local_task");
        for (boolean present : new boolean[] {true, false}) {
            assert describe(true, present, true).companion().equals("local_self_preservation");
            for (boolean danger : new boolean[] {true, false}) {
                assert !describe(true, present, danger).protectionVerified();
            }
        }
        System.out.println("PASS no add-on, optional role reporting, local self-preservation and no protection claim");
    }
}
