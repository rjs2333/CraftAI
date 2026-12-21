package longlong.worksite;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

public final class OrdinaryDeliveryLedgerTest {
    static final UUID OWNER=UUID.fromString("00000000-0000-0000-0000-000000000001"), BODY=UUID.fromString("00000000-0000-0000-0000-000000000002");
    static OrdinaryDeliveryLedger.Row row(String token,int x,int initial,String mode,int amount){
        return new OrdinaryDeliveryLedger.Row(token.repeat(64),OWNER,BODY,"minecraft:overworld",new BlockPos(x,64,2),
                "minecraft:chest","minecraft:iron_ingot",mode,amount,initial,
                OrdinaryDeliveryLedger.resolve(mode,amount,initial),false,-1,0);
    }
    public static void main(String[] args){
        assert OrdinaryDeliveryLedger.resolve("total",8,3)==8;
        assert OrdinaryDeliveryLedger.resolve("additional",8,3)==11;
        assert OrdinaryDeliveryLedger.resolve("additional",36_000_000,1)==-1;
        assert OrdinaryDeliveryLedger.resolve("other",8,3)==-1;
        var a=row("a",1,3,"additional",8);
        var b=row("b",3,3,"total",8);
        var store=new OrdinaryDeliveryLedger();
        store.update(a);
        assert store.row().target()==11;
        store.update(a.snapshot(true,-1,2));
        store=OrdinaryDeliveryLedger.load(store.save(new CompoundTag(),null),null);
        assert store.valid() && store.row().paused() && store.row().initial()==3 && store.row().target()==11 && store.row().credited()==2;
        try {store.update(b);throw new AssertionError("replaced active order");}catch(IllegalArgumentException expected){}
        store.update(a.snapshot(false,11,8));store.update(b);store.update(b.snapshot(false,8,5));
        store=OrdinaryDeliveryLedger.load(store.save(new CompoundTag(),null),null);
        assert store.retired(a.id()) && !store.retired(b.id()) && store.row().completed()==8;
        try {store.update(a);throw new AssertionError("old additional request replayed");}catch(IllegalArgumentException expected){}
        var c=row("c",5,3,"additional",8);
        store.update(c);store.update(c.snapshot(false,-2,1));
        var d=row("d",5,4,"total",8);
        store.update(d);
        assert store.retired(c.id()) && store.row().initial()==4;
        var tag=store.save(new CompoundTag(),null);
        tag.getCompound("order").putInt("target",200);
        assert !OrdinaryDeliveryLedger.load(tag,null).valid();
        System.out.println("PASS ordinary delivery fixed total vs additional, paused SavedData, stale order replay, cancel and invalid save");
    }
}
