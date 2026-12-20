package longlong.worksite;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import java.util.Set;
import java.util.UUID;

final class GuardRecovery {
    private static final Set<String> FIELDS=Set.of("schema","world","dimension","owner","body","maid","task","shift","lease");
    private static final Set<String> SHIFTS=Set.of("DAY","NIGHT","ALL");
    record Snapshot(String world,String dimension,UUID owner,UUID body,UUID maid,UUID lease,String task,String shift) {
        CompoundTag encode(){
            var tag=new CompoundTag();tag.putInt("schema",3);tag.putString("world",world);tag.putString("dimension",dimension);
            tag.putString("owner",owner.toString());tag.putString("body",body.toString());tag.putString("maid",maid.toString());
            tag.putString("lease",lease.toString());tag.putString("task",task);tag.putString("shift",shift);return tag;
        }
        boolean matches(String root,String dim,UUID ownerId,UUID bodyId,UUID maidId){
            return world.equals(root)&&dimension.equals(dim)&&owner.equals(ownerId)&&body.equals(bodyId)&&maid.equals(maidId);
        }
    }
    static Snapshot parse(CompoundTag n){
        if(!n.getAllKeys().equals(FIELDS)||!n.contains("schema",Tag.TAG_INT)||n.getInt("schema")!=3)
            throw new IllegalArgumentException("bad recovery schema");
        for(var key:FIELDS)if(!key.equals("schema")&&!n.contains(key,Tag.TAG_STRING))
            throw new IllegalArgumentException("bad recovery type");
        var world=n.getString("world");var dim=n.getString("dimension");var task=n.getString("task");var shift=n.getString("shift");
        if(!world.matches("[0-9a-f]{64}")||!id(dim)||!id(task)||!SHIFTS.contains(shift))
            throw new IllegalArgumentException("bad recovery value");
        var owner=uuid(n.getString("owner"));var body=uuid(n.getString("body"));var maid=uuid(n.getString("maid"));
        if(owner.equals(body)||body.equals(maid)||owner.equals(maid))throw new IllegalArgumentException("bad recovery identities");
        return new Snapshot(world,dim,owner,body,maid,uuid(n.getString("lease")),task,shift);
    }
    static boolean exactActive(Snapshot captured, CompoundTag marker){
        return captured!=null&&captured.equals(parse(marker)); // canonical typed tuple + unique per-lease nonce
    }
    private static boolean id(String s){return s.length()<=128&&s.matches("[a-z0-9_.-]+:[a-z0-9_./-]+");}
    static UUID uuid(String value){
        if(value.length()!=36)throw new IllegalArgumentException("invalid identifier");
        var u=UUID.fromString(value);
        if(!u.toString().equals(value))throw new IllegalArgumentException("noncanonical identifier");
        return u;
    }
    @FunctionalInterface interface Step { boolean run() throws ReflectiveOperationException; }
    static boolean safeStep(Step s){
        try{return s.run();}catch(ReflectiveOperationException|RuntimeException|LinkageError e){return false;}
    }
    static boolean both(Step task,Step shift){
        boolean taskOk=safeStep(task);
        boolean shiftOk=safeStep(shift);
        return taskOk&&shiftOk;
    }
}
