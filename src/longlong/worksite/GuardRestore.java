package longlong.worksite;

final class GuardRestore {
    private GuardRestore() {}
    /** Undo only a field still at the value applied by our lease. Never clobber a later owner edit. */
    static boolean ownChange(String current, String applied, String prior) {
        return current.equals(applied)&&!applied.equals(prior);
    }
}
