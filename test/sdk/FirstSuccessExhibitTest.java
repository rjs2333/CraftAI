package longlong.worksite;

import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import longlong.learning.DeliveryHandoff.Phase;
import longlong.learning.DeliveryHandoff.Scope;
import static longlong.worksite.DeliveryOrderService.*;

public final class FirstSuccessExhibitTest {
    private static final String ORDER="a".repeat(64), PUT="b".repeat(64), SECOND="c".repeat(64);
    private static final String DUST="mekanism:dust_iron";
    private static final UUID OWNER=new UUID(0,1), PET=new UUID(0,2);
    private static final Order WANTED=new Order(ORDER,new Policy.Cell(0,64,0),DUST,8);
    private static final Scope SCOPE=new Scope("launch","world","minecraft:overworld","lease",ORDER,PET.toString(),
            "bound chest","bound machine",DUST);

    private static final class LaneFixture implements Lane {
        Frame now=new Frame(20,6,0,Phase.IDLE);
        Move result;
        boolean active=true, observerBroken;
        final ArrayList<Completion> evidence=new ArrayList<>();
        @Override public boolean current(){return active;}
        @Override public Frame read(){return now;}
        @Override public Move depositAtMost(int cap){
            if(result!=null)now=result.after();
            return result;
        }
        @Override public void completed(Completion row){
            if(observerBroken)throw new IllegalStateException("optional display disabled");
            evidence.add(row);
        }
    }

    private static Completion crossing() {
        var lane=new LaneFixture();
        var service=new DeliveryOrderService(WANTED,SCOPE,lane);
        service.submit(WANTED);
        // Partial and subsequent read-only reports are not milestone events.
        lane.result=new Move(lane.now,new Frame(20,7,0,Phase.IDLE),0);
        assert service.advance(WANTED,PUT).quantity()==7;
        assert service.status(WANTED).quantity()==7 && lane.evidence.isEmpty();
        lane.result=new Move(lane.now,new Frame(20,8,0,Phase.IDLE),0);
        assert service.advance(WANTED,SECOND).quantity()==8;
        assert service.advance(WANTED,SECOND).quantity()==8;
        assert service.status(WANTED).quantity()==8 && lane.evidence.size()==1;
        return lane.evidence.getFirst();
    }

    public static void main(String[] args) {
        var e=crossing();
        assert FirstSuccessExhibit.valid(e);
        assert FirstSuccessExhibit.inscription(e).get(1).equals("玩家、桌宠各自补了多少：未独立证实。");
        assert FirstSuccessExhibit.inscription(e).getLast().equals("谁新生产了多少：未独立证实。");

        var lane=new LaneFixture();
        var service=new DeliveryOrderService(WANTED,SCOPE,lane);
        service.submit(WANTED);
        lane.result=new Move(lane.now,new Frame(20,8,0,Phase.IDLE),2);
        assert service.advance(WANTED,PUT).companionDeposited()==2 && lane.evidence.size()==1;
        assert FirstSuccessExhibit.inscription(lane.evidence.getFirst()).get(1).contains("桌宠本单放入 2 个");

        // Already-full submissions, external completions, lost or cross-tick callbacks never award.
        lane=new LaneFixture();
        lane.now=new Frame(20,8,0,Phase.IDLE);
        service=new DeliveryOrderService(WANTED,SCOPE,lane);
        assert service.submit(WANTED).quantity()==8 && service.status(WANTED).quantity()==8 && lane.evidence.isEmpty();
        lane=new LaneFixture();
        service=new DeliveryOrderService(WANTED,SCOPE,lane);
        service.submit(WANTED);
        lane.now=new Frame(21,8,0,Phase.IDLE);
        assert service.advance(WANTED,PUT).quantity()==8 && lane.evidence.isEmpty();
        lane=new LaneFixture();
        service=new DeliveryOrderService(WANTED,SCOPE,lane);
        service.submit(WANTED);
        lane.result=new Move(lane.now,new Frame(21,8,0,Phase.IDLE),2);
        assert service.advance(WANTED,PUT).quantity()==null && lane.evidence.isEmpty();

        lane=new LaneFixture();
        lane.observerBroken=true;
        service=new DeliveryOrderService(WANTED,SCOPE,lane);
        service.submit(WANTED);
        lane.result=new Move(lane.now,new Frame(20,8,0,Phase.IDLE),0);
        assert "completed".equals(service.advance(WANTED,PUT).state());

        var saved=new FirstSuccessExhibit();
        var key=FirstSuccessExhibit.key(OWNER,PET,DUST);
        var elsewhere=FirstSuccessExhibit.key(OWNER,new UUID(0,3),DUST);
        assert !key.equals(elsewhere);
        assert !saved.storeOnce(key,ORDER,()->false) && !saved.isDirty();
        assert saved.storeOnce(key,ORDER,()->true) && saved.isDirty();
        assert !saved.storeOnce(key,ORDER,()->{throw new AssertionError("replay rewrote shelf");});
        var reloaded=FirstSuccessExhibit.load(saved.save(new CompoundTag(),null),null);
        assert !reloaded.storeOnce(key,SECOND,()->{throw new AssertionError("later order redelivered exhibit");});
        assert reloaded.storeOnce(elsewhere,ORDER,()->true);
        var corrupted=FirstSuccessExhibit.load(new CompoundTag(),null);
        assert !corrupted.storeOnce(key,ORDER,()->{throw new AssertionError("bad data resurrected display");});
        System.out.println("PASS first native goal crossing only, replays/later orders/reload idempotent, contribution never invented");
    }
}
