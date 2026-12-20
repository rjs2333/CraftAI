package longlong.worksite;

import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicInteger;

public final class OwnerLuaEpochGateTest {
    public static void main(String[] args) {
        var count=new AtomicInteger();
        var gate=new Object();
        java.util.function.Supplier<Object> refs=()->{count.incrementAndGet(); return gate;};
        for (OptionalLong bad:new OptionalLong[]{null,OptionalLong.empty(),OptionalLong.of(-1),OptionalLong.of(4)})
            if (MekanismEnrichmentHostBridge.Gate.afterEpoch(bad,5,refs).isPresent()) throw new AssertionError();
        if (count.get()!=0) throw new AssertionError("invalid epoch acquired native references");
        if (MekanismEnrichmentHostBridge.Gate.afterEpoch(OptionalLong.of(5),5,refs).orElseThrow()!=gate
                || MekanismEnrichmentHostBridge.Gate.afterEpoch(OptionalLong.of(6),5,refs).orElseThrow()!=gate
                || count.get()!=2) throw new AssertionError("current/new epoch missing");
        System.out.println("PASS invalid reload epochs never fetch resource/recipe references");
    }
}
