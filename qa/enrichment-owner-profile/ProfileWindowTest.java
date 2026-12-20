package craftai.ownerprofile;

final class ProfileWindowTest {
    private static void need(boolean yes){ if (!yes) throw new AssertionError("profile_witness_short_window"); }
    public static void main(String[] args) {
        long t=123L;
        need(!OwnerLuaProfileWitness.beforeWindow(0,1));
        need(!OwnerLuaProfileWitness.beforeWindow(t,t-1));
        need(OwnerLuaProfileWitness.beforeWindow(t,t));
        need(OwnerLuaProfileWitness.beforeWindow(t,t+19_999_999_999L));
        need(!OwnerLuaProfileWitness.beforeWindow(t,t+20_000_000_000L));
        need(!OwnerLuaProfileWitness.beforeWindow(t,t+30_000_000_000L));
        need(OwnerLuaProfileWitness.beforeWindow(-500,-499));
        System.out.println("PASS monotonic test boundary excludes a natural 30-second expiry from the F7 case");
    }
}
