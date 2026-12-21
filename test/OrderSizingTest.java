import java.util.List;
import longlong.learning.DeliveryHandoff;
import longlong.learning.MachineTrialEvidence;
import longlong.learning.OrderSizing;
import longlong.worksite.Policy;
import static longlong.learning.DeliveryHandoff.Phase;
import static longlong.learning.OrderSizing.*;

public final class OrderSizingTest {
    private static final long NOW=800;
    private static final String IN="minecraft:iron_ore", OUT="mekanism:dust_iron",
                                RECIPE_ID="mekanism:processing/iron/dust/from_ore";
    private static final MachineTrialEvidence.Definition DEF = new MachineTrialEvidence.Definition(
            RECIPE_ID,"mekanism:enriching",IN,1,OUT,2);
    private static final DeliveryHandoff.Scope A=scope("a","current","world"), B=scope("b","measured","world");
    private static final List<Batch> EXISTING=List.of(batch(scope("a","older-order","world"),"old1",20,100,3),
                                                     batch(A,"old2",125,90,3));
    private static final List<Batch> CORRECTED=List.of(batch(A,"corrected",400,60,3));
    private static final List<Batch> SECOND=List.of(batch(B,"next",480,100,3));
    private static final Repair REPAIR=new Repair(Bottleneck.OUTPUT_PATH,120,CORRECTED);
    private static final Rate ROOMY=new Rate(4,30);
    private static final SharedLimits LIMITS=new SharedLimits(ROOMY,ROOMY,ROOMY);
    private static final Expansion EXPAND=new Expansion(300,true,SECOND,LIMITS);

    public static void main(String[] unused) {
        var small=decide(current(4,2,0,Phase.IDLE),EXISTING,REPAIR,EXPAND);
        assert small.choice()==Choice.KEEP_EXISTING && small.remaining()==2;
        assert eta(small,Choice.KEEP_EXISTING)==100;
        var large=decide(current(42,2,0,Phase.IDLE),EXISTING,REPAIR,EXPAND);
        assert large.choice()==Choice.ADD_MACHINE && eta(large,Choice.ADD_MACHINE)==1300;
        assert eta(large,Choice.REPAIR_BOTTLENECK)==1320;
        var largeLowShared=decide(current(42,2,0,Phase.IDLE),EXISTING,REPAIR,
                new Expansion(300,true,SECOND,new SharedLimits(ROOMY,ROOMY,new Rate(1,50))));
        assert largeLowShared.choice()==Choice.REPAIR_BOTTLENECK && eta(largeLowShared,Choice.ADD_MACHINE)==2300;
        var variedLane=decide(current(9,2,0,Phase.IDLE),EXISTING,null,
                new Expansion(1,true,List.of(batch(B,"faster",480,70,3)),LIMITS));
        assert eta(variedLane,Choice.ADD_MACHINE)==201; // Four whole batches: 2x at t=200 and 2x at t=140.
        assert decide(current(2,2,2,Phase.IN_FLIGHT),null,null,null).choice()==Choice.GOAL_MET;
        assert decide(current(5,2,8,Phase.BLOCKED),EXISTING,REPAIR,EXPAND).collectAtMost()==3;
        assert decide(current(8,2,0,Phase.IN_FLIGHT),EXISTING,REPAIR,EXPAND).choice()==Choice.FINISH_IN_FLIGHT;
        assert decide(current(8,2,0,Phase.UNKNOWN),EXISTING,REPAIR,EXPAND).choice()==Choice.RECHECK;
        assert decide(current(8,-1,0,Phase.IDLE),EXISTING,REPAIR,EXPAND).remaining()==-1;
        assert decide(current(8,0,0,Phase.IDLE),null,null,null).choice()==Choice.MEASURE_SMALL_BATCH;
        assert decide(current(42,2,0,Phase.BLOCKED),EXISTING,null,EXPAND).choice()==Choice.DIAGNOSE_STALL;
        assert decide(current(42,2,0,Phase.BLOCKED),EXISTING,REPAIR,EXPAND).choice()==Choice.REPAIR_BOTTLENECK;
        assert decide(current(42,2,0,Phase.IDLE),EXISTING,REPAIR,
                new Expansion(1,true,EXISTING,LIMITS)).estimates().size()==2; // never clone the same equipment
        assert decide(current(42,2,0,Phase.IDLE),EXISTING,REPAIR,
                new Expansion(1,true,SECOND,new SharedLimits(null,ROOMY,ROOMY))).estimates().size()==2;
        assert decide(current(42,2,0,Phase.IDLE),EXISTING,REPAIR,
                new Expansion(1,false,SECOND,LIMITS)).estimates().size()==2;
        assert decide(current(42,2,0,Phase.IDLE),EXISTING,
                new Repair(Bottleneck.POWER,1,List.of(EXISTING.get(0))),null).estimates().size()==1;
        assert decide(current(42,2,0,Phase.IDLE),List.of(EXISTING.getFirst(), EXISTING.getFirst()),null,null)
                .choice()==Choice.MEASURE_SMALL_BATCH;
        assert decide(current(42,2,0,Phase.IDLE),List.of(batch(A,"obsolete",20,100,2)),null,null)
                .choice()==Choice.MEASURE_SMALL_BATCH;
        assert decide(current(42,2,0,Phase.IDLE),
                List.of(batch(scope("a","old","other"),"wrong-world",20,100,3)),null,null)
                .choice()==Choice.MEASURE_SMALL_BATCH;
        var noAttribution=new Batch(EXISTING.getFirst().trial(),EXISTING.getFirst().beforeDeposit(),
                EXISTING.getFirst().afterDeposit(),null);
        assert decide(current(42,2,0,Phase.IDLE),List.of(noAttribution),null,null).choice()==Choice.MEASURE_SMALL_BATCH;
        var noCurrent=decide(new Current(A,42,NOW+1,3,DEF,obs(A,8,NOW,2,0,Phase.IDLE)),EXISTING,REPAIR,EXPAND);
        assert noCurrent.choice()==Choice.RECHECK;
        var changed=new MachineTrialEvidence.Definition(RECIPE_ID,DEF.operation(),IN,1,OUT,3);
        assert decide(new Current(A,42,NOW,3,changed,obs(A,8,NOW,2,0,Phase.IDLE)),EXISTING,null,null)
                .choice()==Choice.MEASURE_SMALL_BATCH;
        assert decide(new Current(A,Integer.MAX_VALUE,NOW,3,DEF,obs(A,8,NOW,0,0,Phase.IDLE)),EXISTING,REPAIR,EXPAND)
                .estimates().stream().allMatch(e->e.ticks()>0);
        System.out.println("PASS P1 order sizing: same material 4/42 chooses existing/expanded; shared output makes repair win");
    }

    private static long eta(Decision d,Choice c) {
        return d.estimates().stream().filter(e->e.choice()==c).findFirst().orElseThrow().ticks();
    }
    private static DeliveryHandoff.Scope scope(String machine,String order,String world) {
        return new DeliveryHandoff.Scope("launch",world,"minecraft:overworld","lease",order,
                "actor","chest",machine,OUT);
    }
    private static DeliveryHandoff.Observation obs(DeliveryHandoff.Scope s,long seq,long tick,int box,int ready,Phase p) {
        return new DeliveryHandoff.Observation(s,seq,tick,true,box,ready,p);
    }
    private static Current current(int target,int box,int ready,Phase phase) {
        return new Current(A,target,NOW,3,DEF,obs(A,8,NOW,box,ready,phase));
    }
    private static Batch batch(DeliveryHandoff.Scope order,String id,long start,int duration,long epoch) {
        var at=new Policy.Cell(order.machine().equals("a")?1:2,64,1);
        var scope=new MachineTrialEvidence.Scope(order.launch(),order.world(),order.dimension(),id,at,
                "mekanism:enrichment_chamber",order.machine(),order.companion());
        var empty=new MachineTrialEvidence.Slot(null,0);
        var ore=new MachineTrialEvidence.Slot(IN,1);
        var dust=new MachineTrialEvidence.Slot(OUT,2);
        var power=MachineTrialEvidence.Power.ON;
        var exclusive=MachineTrialEvidence.Access.EXCLUSIVE;
        long deposited=start+2+duration;
        var trial=new MachineTrialEvidence.Trial(new MachineTrialEvidence.Recipe(stamp(scope,epoch,start),
                MachineTrialEvidence.RecipeSource.EFFECTIVE_EXACT,DEF),
                new MachineTrialEvidence.Before(stamp(scope,epoch,start+1),empty,empty,power,exclusive),
                new MachineTrialEvidence.Insert(stamp(scope,epoch,start+2),ore,exclusive,true),
                new MachineTrialEvidence.After(stamp(scope,epoch,deposited-3),empty,dust,power,exclusive,
                        MachineTrialEvidence.Cycle.NATIVE_COMPLETION,RECIPE_ID,0),
                new MachineTrialEvidence.Delivery(stamp(scope,epoch,deposited-2),empty,dust,exclusive,true,2));
        var from=obs(order,10,deposited-1,2,0,Phase.IDLE);
        var to=obs(order,11,deposited,4,0,Phase.IDLE);
        return new Batch(trial,from,to,new DeliveryHandoff.Transfer(order,10,11,2,true,trial));
    }
    private static MachineTrialEvidence.Stamp stamp(MachineTrialEvidence.Scope s,long e,long t) {
        return new MachineTrialEvidence.Stamp(s,e,t);
    }
}
