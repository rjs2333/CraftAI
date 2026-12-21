package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.saveddata.SavedData;
import static longlong.worksite.DeliveryOrderService.Completion;

/** One existing owner-designated showcase barrel, not a new building or a second memory store. */
final class FirstSuccessExhibit extends SavedData {
    private static final String ID="craftai_first_success_exhibit";
    private static final String CARD_MARK="craftai_first_success";
    private static final String KEYS="first_delivery_by_pair_and_item";
    private static final int MAX=2048;
    private static final Factory<FirstSuccessExhibit> FACTORY=
            new Factory<>(FirstSuccessExhibit::new,FirstSuccessExhibit::load,DataFixTypes.LEVEL);
    private final CompoundTag displayed;
    private final boolean writable;

    FirstSuccessExhibit() { this(new CompoundTag(),true); }
    private FirstSuccessExhibit(CompoundTag displayed,boolean writable) {
        this.displayed=displayed;this.writable=writable;
    }

    static FirstSuccessExhibit load(CompoundTag tag, HolderLookup.Provider registries) {
        if (!tag.contains(KEYS,Tag.TAG_COMPOUND))return new FirstSuccessExhibit(new CompoundTag(),false);
        var rows=tag.getCompound(KEYS);
        boolean valid=rows.size()<=MAX && rows.getAllKeys().stream()
                .allMatch(k->validId(k)&&rows.contains(k,Tag.TAG_STRING)&&validId(rows.getString(k)));
        return new FirstSuccessExhibit(rows.copy(),valid);
    }

    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries) {
        tag.put(KEYS,displayed.copy()); return tag;
    }

    /** Marks only an observed placement or an already-present matching card. Does not retry full shelves. */
    boolean storeOnce(String key,String event,BooleanSupplier placedOrPresent) {
        if (!writable || !validId(key) || !validId(event) || displayed.size()>=MAX || displayed.contains(key))return false;
        if (!placedOrPresent.getAsBoolean())return false;
        displayed.putString(key,event);
        setDirty();
        return true;
    }

    static boolean valid(Completion e) {
        if (e==null || e.order()==null || e.before()==null || e.after()==null || e.receipt()==null)return false;
        var o=e.order();var b=e.before();var a=e.after();var r=e.receipt();
        return validId(o.id()) && o.id().equals(r.id()) && Policy.registryId(o.itemId()) && o.itemId().equals(r.itemId())
                && o.target()>0 && b.stock()>=0 && b.stock()<o.target() && a.stock()>=o.target()
                && b.tick()>=0 && b.tick()==a.tick()
                && "completed".equals(r.state()) && "completion_readback".equals(r.reason())
                && Integer.valueOf(a.stock()).equals(r.quantity()) && Integer.valueOf(0).equals(r.remaining());
    }

    static String key(UUID owner,UUID companion,String item) {
        try {
            var scope="first_delivery|"+owner+"|"+companion+"|"+item;
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(scope.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException absent) { throw new IllegalStateException(absent); }
    }

    static List<String> inscription(Completion e) {
        var o=e.order();var r=e.receipt();
        var source=r.companionDeposited()==null || r.companionDeposited()<=0
                ? "玩家、桌宠各自补了多少：未独立证实。"
                : "已证实桌宠本单放入 "+r.companionDeposited()+" 个；玩家补货未证实。";
        return List.of(o.itemId()+" · 箱内 "+e.before().stock()+" → "+e.after().stock()+"，目标 "+o.target(),
                source,"谁新生产了多少：未独立证实。");
    }

    static void offer(ServerLevel level,NumenPlayer companion,ServerPlayer owner,Policy.Cell exhibit,Completion evidence) {
        if (!valid(evidence) || exhibit.equals(evidence.order().box()) || !level.getServer().isSameThread())return;
        var authorized=Observer.authorized(companion, WorkshopFeatures.Feature.COOPERATION);
        if (authorized==null || authorized.delivery()==null || !exhibit.equals(authorized.delivery().exhibit())
                || !authorized.owner().equals(owner.getUUID())
                || !authorized.delivery().permits(companion.getUUID(),evidence.order())
                || !authorized.scope().approved().contains(new Policy.Site(exhibit,Policy.Kind.STOCK,"minecraft:barrel"))
                || Observer.exactStock(companion,authorized,exhibit)==null)return;
        var pos=new BlockPos(exhibit.x(),exhibit.y(),exhibit.z());
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        var be=chunk==null?null:chunk.getBlockEntities().get(pos);
        if (be==null || be.getClass()!=BarrelBlockEntity.class || be.isRemoved())return;
        var shelf=(BarrelBlockEntity)be;
        var order=evidence.order();
        var key=key(owner.getUUID(),companion.getUUID(),order.itemId());
        var ledger=level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY,ID);
        ledger.storeOnce(key,order.id(),()->place(shelf,key,evidence));
    }

    private static boolean place(BarrelBlockEntity shelf,String key,Completion evidence) {
        int firstEmpty=-1;
        for(int i=0;i<shelf.getContainerSize();i++) {
            var stack=shelf.getItem(i);
            if (isCard(stack,key))return true; // durable recovery if chunk saved before the data file
            if (stack.isEmpty() && firstEmpty<0)firstEmpty=i;
        }
        if (firstEmpty<0)return false;
        var card=new ItemStack(Items.PAPER);
        card.set(DataComponents.CUSTOM_NAME,Component.literal("工坊纪念 · 第一次确认交货"));
        card.set(DataComponents.LORE,new ItemLore(inscription(evidence).stream().<Component>map(Component::literal).toList()));
        var marker=new CompoundTag();marker.putString(CARD_MARK,key);
        card.set(DataComponents.CUSTOM_DATA,CustomData.of(marker));
        if (!shelf.getItem(firstEmpty).isEmpty() || !shelf.canPlaceItem(firstEmpty,card))return false;
        shelf.setItem(firstEmpty,card);
        shelf.setChanged();
        return isCard(shelf.getItem(firstEmpty),key);
    }

    private static boolean isCard(ItemStack stack,String key) {
        var data=stack.get(DataComponents.CUSTOM_DATA);
        return stack.is(Items.PAPER)&&data!=null&&key.equals(data.copyTag().getString(CARD_MARK));
    }

    private static boolean validId(String value) {return value!=null&&value.matches("[0-9a-f]{64}");}
}
