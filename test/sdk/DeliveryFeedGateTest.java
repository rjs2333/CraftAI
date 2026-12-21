package longlong.worksite;

public final class DeliveryFeedGateTest {
    public static void main(String[] argv) {
        assert MineAiDeliveryFeedLane.canPlan(6,8,0,0,0,150,20,true);
        // Uncertain stock, a satisfied target, a queued/in-progress input, ready output, power or warning.
        assert !MineAiDeliveryFeedLane.canPlan(-1,8,0,0,0,150,20,true);
        assert !MineAiDeliveryFeedLane.canPlan(8,8,0,0,0,150,20,true);
        assert !MineAiDeliveryFeedLane.canPlan(6,8,1,0,0,150,20,true);
        assert !MineAiDeliveryFeedLane.canPlan(6,8,0,1,0,150,20,true);
        assert !MineAiDeliveryFeedLane.canPlan(6,8,0,0,1,150,20,true);
        assert !MineAiDeliveryFeedLane.canPlan(6,8,0,0,-1,150,20,true);
        assert !MineAiDeliveryFeedLane.canPlan(6,8,0,0,0,10,20,true);
        assert !MineAiDeliveryFeedLane.canPlan(6,8,0,0,0,150,-1,true);
        assert !MineAiDeliveryFeedLane.canPlan(6,8,0,0,0,150,20,false);
        System.out.println("PASS P0 feed preflight: fresh idle supported; queued, ready, stall, unknown and already-full all have no feed");
    }
}
