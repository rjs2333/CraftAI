package longlong.worksite;

import net.minecraft.core.BlockPos;

final class StationProbeTest {
    private static void need(boolean yes) { if(!yes) throw new AssertionError("station_probe_test"); }
    public static void main(String[] args) throws Exception {
        var a=new BlockPos(1,2,3);
        var b=new BlockPos(1,2,4);
        need(!StationProbe.no(StationProbe.Code.companion_sight) && StationProbe.consume()==null);
        StationProbe.begin(a,new BlockPos(1,2,3));
        Thread extra=new Thread(()->StationProbe.no(StationProbe.Code.wrong_native_type));
        extra.start();extra.join();
        need(!StationProbe.no(StationProbe.Code.owner_range));
        need(!StationProbe.no(StationProbe.Code.companion_native_acl));
        StationProbe.finish(false);
        StationProbe.abort();
        var denied=StationProbe.consume();
        need(denied.first()==StationProbe.Code.owner_range && denied.expected() && StationProbe.consume()==null);
        StationProbe.begin(a,b);
        StationProbe.finish(true);
        var passed=StationProbe.consume();
        need(passed.first()==StationProbe.Code.available && !passed.expected());
        StationProbe.begin(a,b);
        StationProbe.finish(false);
        var notReached=StationProbe.consume();
        need(notReached.first()==StationProbe.Code.not_reached && !notReached.expected());
        StationProbe.begin(a,a);
        StationProbe.abort();
        StationProbe.finish(true);
        need(StationProbe.consume()==null);
        System.out.println("PASS isolated predicate, first wins, captured Boolean, unset and producer thread");
    }
}
