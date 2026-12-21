package longlong.worksite;

import longlong.learning.DeliveryHandoff.Phase;
import longlong.learning.DeliveryHandoff.Scope;
import static longlong.worksite.DeliveryOrderService.*;

public final class DeliveryOrderServiceTest {
    private static final String ID = "a".repeat(64);
    private static final String A = "b".repeat(64), B = "c".repeat(64);
    private static final String DUST = "mekanism:dust_iron";
    private static final Order GOAL = new Order(ID, new Policy.Cell(5, 64, 2), DUST, 8);
    private static final Scope SCOPE = new Scope("launch", "save", "minecraft:overworld", "issued-lease",
            ID, "companion", "exact-chest", "exact-machine", DUST);

    private static final class LocalLane implements Lane {
        int calls, cap, reads;
        boolean lease = true;
        Move next;
        Frame sample = new Frame(100, 2, 0, Phase.IN_FLIGHT);
        @Override public boolean current() { return lease; }
        @Override public Frame read() { reads++; return sample; }
        @Override public Move depositAtMost(int count) {
            calls++;
            cap = count;
            if (next != null) sample = next.after();
            return next;
        }
    }

    public static void main(String[] args) {
        var lane = new LocalLane();
        var service = new DeliveryOrderService(GOAL, SCOPE, lane);
        var wrongBox = new Order(ID, new Policy.Cell(6, 64, 2), DUST, 8);
        assert service.status(GOAL).state().equals("not_found") && lane.reads == 0;
        assert service.submit(wrongBox).state().equals("unavailable") && lane.reads == 0;
        assert service.submit(GOAL).state().equals("waiting_in_flight") && lane.calls == 0;
        assert service.submit(GOAL).quantity() == 2 && lane.calls == 0;
        lane.sample = new Frame(101, 4, 0, Phase.IDLE);
        assert service.status(GOAL).remaining() == 4 && lane.calls == 0;
        lane.next = new Move(lane.sample, new Frame(101, 8, 0, Phase.IDLE), 0);
        var moved = service.advance(GOAL, A);
        assert moved.state().equals("completed") && moved.quantity() == 8 && moved.remaining() == 0;
        assert moved.companionDeposited() == null && moved.unattributedDelta() == 6;
        assert service.advance(GOAL, A).quantity() == 8 && lane.calls == 1 && lane.cap == 4;
        assert service.submit(GOAL).state().equals("completed") && lane.calls == 1;
        lane.lease = false;
        assert service.status(GOAL).quantity() == null && service.advance(GOAL, A).quantity() == null && lane.calls == 1;
        System.out.println("PASS P0 adapter fixture: physical 2-4-8, player delta recomputed; no attribution from quantity only, exact one deposit");

        lane = new LocalLane();
        service = new DeliveryOrderService(GOAL, SCOPE, lane);
        service.submit(GOAL);
        assert service.advance(GOAL, A).state().equals("unavailable") && lane.calls == 1;
        assert service.advance(GOAL, A).state().equals("blocked") && lane.calls == 1;
        assert service.advance(GOAL, B).state().equals("blocked") && lane.calls == 1;
        lane.sample = new Frame(102, 8, 0, Phase.IDLE);
        assert service.status(GOAL).state().equals("completed") && lane.calls == 1;

        lane = new LocalLane();
        service = new DeliveryOrderService(GOAL, SCOPE, lane);
        lane.sample = new Frame(101, 8, 0, Phase.UNKNOWN);
        assert service.submit(GOAL).state().equals("completed") && service.advance(GOAL, A).quantity() == 8 && lane.calls == 0;

        lane = new LocalLane();
        service = new DeliveryOrderService(GOAL, SCOPE, lane);
        lane.next = new Move(lane.sample, new Frame(101, 8, 0, Phase.IDLE), 6);
        service.submit(GOAL);
        assert service.advance(GOAL, A).state().equals("unavailable") && lane.calls == 1;
        assert service.status(GOAL).companionDeposited() == null;
        System.out.println("PASS P0 adapter fixture: lost/late receipts cannot replay or grant credits; already-full submits never move");

        lane = new LocalLane();
        service = new DeliveryOrderService(GOAL, SCOPE, lane);
        lane.next = new Move(lane.sample, new Frame(100, 5, 0, Phase.IDLE), 3);
        service.submit(GOAL);
        var partial = service.advance(GOAL, A);
        assert partial.state().equals("blocked") && partial.quantity() == 5 && partial.remaining() == 3;
        assert partial.companionDeposited() == 3 && partial.unattributedDelta() == null;
        assert service.advance(GOAL, A).companionDeposited() == 3 && lane.calls == 1;
        lane.sample = new Frame(101, 6, 0, Phase.IDLE);
        lane.next = new Move(lane.sample, new Frame(101, 8, 0, Phase.IDLE), 2);
        var second = service.advance(GOAL, B);
        assert second.state().equals("completed") && second.quantity() == 8 && lane.calls == 2;
        assert second.companionDeposited() == 5 && second.unattributedDelta() == 1;
        assert service.advance(GOAL, A).quantity() == 8 && service.advance(GOAL, B).quantity() == 8 && lane.calls == 2;
        System.out.println("PASS P0 adapter fixture: bounded partial accepted; only explicit exclusive receipt is attributable");
    }
}
