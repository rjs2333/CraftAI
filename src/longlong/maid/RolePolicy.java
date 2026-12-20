package longlong.maid;

/** Capability and division of labour only. No task change, target selection or actor control. */
public final class RolePolicy {
    private RolePolicy() {}

    public record Division(String companion, String maid, boolean protectionVerified) {}

    public static Division describe(boolean enabled, boolean hasHouseholdApi, boolean immediateDanger) {
        if (!enabled) return new Division("unavailable", "unavailable", false);
        String companion = immediateDanger ? "local_self_preservation" : "investigate_and_verify";
        String maid = hasHouseholdApi ? "retain_existing_local_task" : "no_maid_api";
        return new Division(companion, maid, false);
    }
}
