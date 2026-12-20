package longlong.worksite;

import java.util.UUID;

public final class GuardRecoveryTest {
    public static void main(String[] args) {
        var owner=UUID.randomUUID();var body=UUID.randomUUID();var maid=UUID.randomUUID();
        var world="a".repeat(64);var dim="minecraft:overworld";
        var s=new GuardRecovery.Snapshot(world,dim,owner,body,maid,UUID.randomUUID(),"touhou_little_maid:idle","DAY");
        assert GuardRecovery.parse(s.encode()).matches(world,dim,owner,body,maid);
        assert !s.matches("b".repeat(64),dim,owner,body,maid);
        assert !s.matches(world,dim,owner,body,UUID.randomUUID());
        assert GuardRecovery.exactActive(s,s.encode());
        var otherLease=s.encode();otherLease.putString("lease",UUID.randomUUID().toString());
        assert !GuardRecovery.exactActive(s,otherLease);
        var otherTask=s.encode();otherTask.putString("task","touhou_little_maid:farm");
        assert !GuardRecovery.exactActive(s,otherTask);
        var invalid=s.encode();invalid.putInt("owner",2);
        try{GuardRecovery.parse(invalid);throw new AssertionError("wrong type accepted");}
        catch(IllegalArgumentException expected){}
        var swapped=s.encode();swapped.putString("body",owner.toString());
        try{GuardRecovery.parse(swapped);throw new AssertionError("identity collision accepted");}
        catch(IllegalArgumentException expected){}
        var unknown=s.encode();unknown.putString("extra","field");
        try{GuardRecovery.parse(unknown);throw new AssertionError("unknown schema accepted");}
        catch(IllegalArgumentException expected){}
        var attempts=new int[2];
        assert !GuardRecovery.both(()->{attempts[0]++;throw new ReflectiveOperationException();},
            ()->{attempts[1]++;return true;});
        assert attempts[0]==1&&attempts[1]==1;
        System.out.println("PASS strict recovery identity schema and independently attempted task and shift restoration");
    }
}
