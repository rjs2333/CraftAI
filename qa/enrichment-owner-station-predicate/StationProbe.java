package longlong.worksite;

import net.minecraft.core.BlockPos;

/** Isolated fixture only. Position comparisons are not authorization and never serialized. */
final class StationProbe {
    enum Code {
        not_reached, available, not_loaded, world_border, owner_interact, companion_interact,
        owner_range, owner_sight, companion_range, companion_sight,
        no_block_entity, removed_block_entity, other_level, wrong_block_entity_position,
        mekanism_version, wrong_native_type, native_entity_replaced, wrong_registry_block,
        duplicate_identity, owner_native_acl, companion_native_acl
    }
    record Outcome(Code first,boolean expected) {}
    private static final ThreadLocal<Outcome> candidate=new ThreadLocal<>();
    private static volatile Outcome observed;

    private StationProbe(){}
    static void begin(BlockPos captured,BlockPos expected) {
        candidate.set(new Outcome(Code.not_reached,captured.equals(expected)));
    }
    static boolean no(Code first) {
        Outcome underway=candidate.get();
        if (underway!=null && underway.first()==Code.not_reached)
            candidate.set(new Outcome(first,underway.expected()));
        return false;
    }
    static void finish(boolean accepted) {
        Outcome underway=candidate.get();
        candidate.remove();
        if (underway!=null)
            observed=accepted?new Outcome(Code.available,underway.expected()):underway;
    }
    static void abort(){ candidate.remove(); }
    static synchronized Outcome consume() {
        var just=observed;
        observed=null;
        return just;
    }
}
