package longlong.worksite;

public final class GuardRestoreTest {
    public static void main(String[] args) {
        assert GuardRestore.ownChange("attack","attack","idle");
        assert GuardRestore.ownChange("ALL","ALL","DAY");
        assert !GuardRestore.ownChange("farm","attack","idle");
        assert !GuardRestore.ownChange("NIGHT","ALL","DAY");
        assert !GuardRestore.ownChange("ALL","ALL","ALL");
        System.out.println("PASS guard rollback restores lease-owned state without clobbering later owner edits");
    }
}
