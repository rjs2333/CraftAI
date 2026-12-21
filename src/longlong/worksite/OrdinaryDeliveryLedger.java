package longlong.worksite;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

/** Last committed order per singleplayer save. Target is resolved once, never from a later resume. */
final class OrdinaryDeliveryLedger extends SavedData {
    private static final Factory<OrdinaryDeliveryLedger> FACTORY =
            new Factory<>(OrdinaryDeliveryLedger::new, OrdinaryDeliveryLedger::load, DataFixTypes.LEVEL);
    static final int CAP=36_000_000;
    record Row(String id, UUID owner, UUID companion, String dimension, BlockPos box,
               String block, String item, String mode, int amount, int initial, int target,
               boolean paused, int completed, long credited) {
        Row snapshot(boolean pause, int total, long credit) {
            return new Row(id,owner,companion,dimension,box,block,item,mode,amount,initial,target,pause,total,credit);
        }
        boolean unfinished() {return completed==-1;}
        boolean same(UUID ownerId, UUID companionId, String dim) {
            return owner.equals(ownerId) && companion.equals(companionId) && dimension.equals(dim);
        }
        boolean valid() {
            return id.matches("[a-f0-9]{64}") && Policy.registryId(item) && Policy.registryId(dimension)
                    && (block.equals("minecraft:chest") || block.equals("minecraft:barrel"))
                    && Math.abs((long)box.getX())<=29_999_984 && Math.abs((long)box.getZ())<=29_999_984
                    && box.getY()>=-2048 && box.getY()<=2047
                    && target==resolve(mode,amount,initial)
                    && target>0 && (completed==-2 || completed==-1 || completed>=target && completed<=CAP)
                    && credited>=0 && credited<=CAP;
        }
    }
    static int resolve(String mode,int amount,int initial) {
        if(amount<=0 || amount>CAP || initial<0 || initial>CAP) return -1;
        return switch(mode) {
            case "total" -> amount;
            case "additional" -> initial <= CAP-amount ? initial+amount : -1;
            default -> -1;
        };
    }
    private static final int RECENT=256;
    private final java.util.LinkedHashSet<String> retired=new java.util.LinkedHashSet<>();
    private Row row;
    private boolean valid=true;
    static OrdinaryDeliveryLedger get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY,"craftai_desktop_delivery");
    }
    boolean valid(){return valid;}
    Row row(){return row;}
    boolean retired(String id){return retired.contains(id);}
    void update(Row next) {
        if(!valid || !next.valid())throw new IllegalArgumentException("invalid delivery ledger");
        if(row!=null && !next.id().equals(row.id())) {
            if(row.unfinished() || retired(next.id()))throw new IllegalArgumentException("delivery already handled");
            retired.add(row.id());
            if(retired.size()>RECENT)retired.removeFirst();
        }
        if(!next.equals(row)){row=next;setDirty();}
    }
    static OrdinaryDeliveryLedger load(CompoundTag tag,HolderLookup.Provider lookup) {
        var result=new OrdinaryDeliveryLedger();
        try {
            if(!tag.contains("order",Tag.TAG_COMPOUND)) {result.valid=false;return result;}
            var data=tag.getCompound("order");
            for(String k:new String[]{"amount","initial","target","completed"})
                if(!data.contains(k,Tag.TAG_INT)) throw new IllegalArgumentException("quantity");
            var row=new Row(data.getString("id"),data.getUUID("owner"),data.getUUID("companion"),data.getString("dimension"),
                    BlockPos.of(data.getLong("box")),data.getString("block"),data.getString("item"),
                    data.getString("mode"),data.getInt("amount"),data.getInt("initial"),data.getInt("target"),
                    data.getBoolean("paused"),data.getInt("completed"),data.getLong("credited"));
            if(!data.contains("box",Tag.TAG_LONG) || !data.contains("paused",Tag.TAG_BYTE)
                    || !data.contains("credited",Tag.TAG_LONG) || !row.valid()) throw new IllegalArgumentException("order");
            if(tag.contains("retired",Tag.TAG_LIST)) {
                var ids=tag.getList("retired",Tag.TAG_STRING);
                if(ids.size()>RECENT)throw new IllegalArgumentException("delivery history");
                for(int i=0;i<ids.size();i++){
                    var id=ids.getString(i);
                    if(!id.matches("[a-f0-9]{64}") || id.equals(row.id()) || !result.retired.add(id))
                        throw new IllegalArgumentException("delivery history");
                }
            }
            result.row=row;
        } catch(RuntimeException invalid) {result.valid=false;}
        return result;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider lookup) {
        var r=row;
        if(r==null) return tag;
        var data=new CompoundTag();
        data.putString("id",r.id());data.putUUID("owner",r.owner());data.putUUID("companion",r.companion());
        data.putString("dimension",r.dimension());data.putLong("box",r.box().asLong());data.putString("block",r.block());
        data.putString("item",r.item());data.putString("mode",r.mode());data.putInt("amount",r.amount());
        data.putInt("initial",r.initial());data.putInt("target",r.target());data.putBoolean("paused",r.paused());
        data.putInt("completed",r.completed());data.putLong("credited",r.credited());
        var ids=new net.minecraft.nbt.ListTag();
        retired.forEach(id->ids.add(net.minecraft.nbt.StringTag.valueOf(id)));
        tag.put("retired",ids);tag.put("order",data);return tag;
    }
}
