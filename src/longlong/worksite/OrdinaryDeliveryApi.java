package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Pending;
import com.dwinovo.numen.sdk.ServerCall;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import longlong.learning.DeliveryHandoff.Scope;
import longlong.worksite.OrdinaryDeliveryLedger.Row;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.HitResult;

public final class OrdinaryDeliveryApi {
    private static final Map<MinecraftServer, Live> ACTIVE = new IdentityHashMap<>();
    private OrdinaryDeliveryApi(){}

    public record DesktopDeliveryBound(@Doc("Current world generation.") String world, @Doc("Owner UUID.") String owner,
                        @Doc("Current dimension id.") String dimension) {}
    public record DesktopDeliverySubmit(@Doc("Current world generation.") String world, @Doc("Owner UUID.") String owner,
                         @Doc("Current dimension id.") String dimension,
                         @Doc("Stable desktop request id.") String id,
                         @Doc("Increasing desktop request cursor in this connection.") int cursor,
                         @Doc("Exact item registry id, or supported display alias.") String item,
                         @Doc("total or additional.") String mode, @Doc("Requested quantity.") int amount) {}
    public record DesktopDeliveryAt(@Doc("Current world generation.") String world, @Doc("Owner UUID.") String owner,
                         @Doc("Current dimension id.") String dimension, @Doc("Stable desktop request id.") String id,
                         @Doc("Increasing desktop request cursor in this connection.") int cursor,
                         @Doc("Exact item registry id, or supported display alias.") String item,
                         @Doc("total or additional.") String mode, @Doc("Requested quantity.") int amount,
                         @Doc("Captured client crosshair X.") int x, @Doc("Y.") int y, @Doc("Z.") int z,
                         @Doc("Captured block registry id.") String block) {}
    public record DesktopDeliveryPut(@Doc("Current world generation.") String world, @Doc("Owner UUID.") String owner,
                      @Doc("Current dimension id.") String dimension,
                      @Doc("Previously accepted delivery id.") String id,
                      @Doc("Stable one-move action id.") String action) {}
    public record DesktopDeliveryResult(@Doc("State, not a sent-message receipt.") String state,
                         @Doc("Accepted id only, otherwise empty.") String id,
                         @Doc("Verified box coordinate X.") int x, @Doc("Y.") int y, @Doc("Z.") int z,
                         @Doc("Native registry id.") String item,
                         @Doc("Actual stock when the order was first accepted.") int initial,
                         @Doc("Fixed total, including starting stock for additional requests.") int target,
                         @Doc("Actual verified stock, -1 if unavailable.") int stock,
                         @Doc("Exact matching inventory available to the companion now, -1 if unavailable.") int bag,
                         @Doc("Positive credited companion stock, -1 when unverified.") long delivered) {}
    private record Live(Row row, BlockEntity chest, MineAiDeliveryChestLane lane, long priorCredit) {}

    static void retire(MinecraftServer server){
        var live=ACTIVE.remove(server);
        if(live!=null) live.lane.retire();
    }

    @Fn("Accept a fixed total in the actual vanilla single chest or barrel the bound owner is looking at.")
    @Example("return workshop.desktop_delivery.submit('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002','minecraft:overworld','aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',1,'minecraft:iron_ingot','additional',8)")
    public static DesktopDeliveryResult submit(ServerCall call,DesktopDeliverySubmit query){
        return submit(call,query,null);
    }

    @Fn("Accept a new fixed delivery only if the bound owner's current actual single chest or barrel matches the captured game-chat crosshair.")
    @Example("return workshop.desktop_delivery.submit_at('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002','minecraft:overworld','aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',1,'minecraft:iron_ingot','additional',8,3,64,2,'minecraft:chest')")
    public static DesktopDeliveryResult submit_at(ServerCall call,DesktopDeliveryAt query){
        if(query==null) return state("unavailable");
        return submit(call,new DesktopDeliverySubmit(query.world(),query.owner(),query.dimension(),query.id(),
                query.cursor(),query.item(),query.mode(),query.amount()),query);
    }

    private static DesktopDeliveryResult submit(ServerCall call,DesktopDeliverySubmit query,DesktopDeliveryAt expected){
        if(query==null || query.cursor<=0 || query.id==null || !query.id.matches("[a-f0-9]{64}")) return state("unavailable");
        var owner=DesktopScopeApi.deliveryOwner(call,query.world,query.owner,query.dimension,true);
        if(owner==null) return state("not_allowed");
        var level=owner.serverLevel();
        var server=level.getServer();
        var ledger=OrdinaryDeliveryLedger.get(server);
        if(!ledger.valid()) return state("unavailable");
        var old=ledger.row();
        var sku=item(query.item);
        if(sku.isEmpty() || OrdinaryDeliveryLedger.resolve(query.mode==null?"":query.mode,query.amount,0)<0)
            return state("unknown_item_or_amount");
        var itemId=BuiltInRegistries.ITEM.getKey(sku.getItem()).toString();
        if(owned(old,owner,call.her()) && query.id.equals(old.id())){
            if(!old.item().equals(itemId) || !old.mode().equals(query.mode) || old.amount()!=query.amount) return state("unavailable");
            return read(owner,call.her(),ledger,old,false);
        }
        // An existing accepted ID above keeps its original fixed target. For a NEW game-chat
        // order compare the captured client hit with the real server ray before claiming a
        // request cursor or updating/retiring any order. The dispatcher calls this on the
        // server thread; the check and the original submit share this same transaction.
        BlockPos pos=null;
        BlockEntity box=null;
        if(expected!=null){
            pos=aimed(owner);
            box=pos==null?null:chestAt(level,pos);
            if(box==null || !capturedTargetMatches(expected,level.dimension().location().toString(),pos,block(box))
                    || !level.mayInteract(owner,pos) || !level.mayInteract(call.her(),pos))
                return state("needs_chest_target");
        }
        if(ledger.retired(query.id) || !DesktopScopeApi.claimDeliveryRequest(call,query.cursor))
            return state("retired_request");
        if(old!=null && old.unfinished()) {
            // Another order cannot silently replace a paused or unfinished target.
            return owned(old,owner,call.her()) ? read(owner,call.her(),ledger,old,true) : state("order_in_progress");
        }
        if(expected==null){
            pos=aimed(owner);
            box=pos==null?null:chestAt(level,pos);
        }
        if(box==null || !level.mayInteract(owner,pos) || !level.mayInteract(call.her(),pos)) return state("needs_chest_target");
        var container=(net.minecraft.world.Container)box;
        int initial=0;
        for(int i=0;i<container.getContainerSize();i++){
            var stack=container.getItem(i);
            if(ItemStack.isSameItemSameComponents(sku,stack)) initial+=stack.getCount();
        }
        int total=OrdinaryDeliveryLedger.resolve(query.mode,query.amount,initial);
        if(total<=0) return state("unknown_item_or_amount");
        var next=new Row(query.id,owner.getUUID(),call.her().getUUID(),query.dimension,pos,block(box),
                itemId,query.mode,query.amount,initial,total,false,initial>=total?initial:-1,0);
        retire(server);
        ledger.update(next);
        if(next.completed()<0 && lane(owner,call.her(),ledger,next)==null)return state("unavailable");
        return read(owner,call.her(),ledger,next,false);
    }

    @Fn("Read the current or completed game-owned delivery without starting a move.")
    @Example("return workshop.desktop_delivery.status('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002','minecraft:overworld')")
    public static DesktopDeliveryResult status(ServerCall call,DesktopDeliveryBound query){
        var owner=owner(call,query,false);
        if(owner==null) return state("not_allowed");
        var ledger=OrdinaryDeliveryLedger.get(owner.serverLevel().getServer());
        return read(owner,call.her(),ledger,ledger.row(),false);
    }

    @Fn("Pause the current order without clearing its starting stock or fixed target.")
    @Example("return workshop.desktop_delivery.pause('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002','minecraft:overworld')")
    public static DesktopDeliveryResult pause(ServerCall call,DesktopDeliveryBound query){
        var owner=owner(call,query,false);
        if(owner==null) return state("not_allowed");
        var server=owner.serverLevel().getServer();
        var ledger=OrdinaryDeliveryLedger.get(server);
        var row=ledger.row();
        if(!owned(row,owner,call.her())) return state("no_order");
        if(row.unfinished()) ledger.update(row=row.snapshot(true,-1,row.credited()));
        retire(server);
        return read(owner,call.her(),ledger,row,false);
    }

    @Fn("Cancel the current unfinished order. Never moves items or undoes past transfers.")
    @Example("return workshop.desktop_delivery.cancel('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002','minecraft:overworld')")
    public static DesktopDeliveryResult cancel(ServerCall call,DesktopDeliveryBound query){
        var owner=owner(call,query,false);
        if(owner==null)return state("not_allowed");
        var server=owner.serverLevel().getServer();
        var ledger=OrdinaryDeliveryLedger.get(server);
        var row=ledger.row();
        if(!owned(row,owner,call.her()))return state("no_order");
        if(row.unfinished())ledger.update(row=row.snapshot(false,-2,row.credited()));
        retire(server);
        return read(owner,call.her(),ledger,row,false);
    }

    @Fn("Resume the same paused order and same fixed target; reopen only the original aimed container.")
    @Example("return workshop.desktop_delivery.resume('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002','minecraft:overworld')")
    public static DesktopDeliveryResult resume(ServerCall call,DesktopDeliveryBound query){
        var owner=owner(call,query,true);
        if(owner==null) return state("not_allowed");
        var ledger=OrdinaryDeliveryLedger.get(owner.serverLevel().getServer());
        var row=ledger.row();
        if(!owned(row,owner,call.her()) || !row.unfinished()) return read(owner,call.her(),ledger,row,false);
        if(!row.box().equals(aimed(owner)) || !matches(row,chestAt(owner.serverLevel(),row.box())))
            return state("point_at_original_chest");
        if(row.paused()) ledger.update(row=row.snapshot(false,-1,row.credited()));
        if(lane(owner,call.her(),ledger,row)==null)return state("unavailable");
        return read(owner,call.her(),ledger,row,false);
    }

    @Fn("Deposit at most the current shortage once through the verified ordinary chest menu.")
    @Example("return workshop.desktop_delivery.put('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002','minecraft:overworld','aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa','bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb')")
    public static Pending<DesktopDeliveryResult> put(ServerCall call,DesktopDeliveryPut query){
        if(query==null || query.action==null || !query.action.matches("[a-f0-9]{64}")) return Pending.of(state("unavailable"));
        var owner=DesktopScopeApi.deliveryOwner(call,query.world,query.owner,query.dimension,true);
        if(owner==null) return Pending.of(state("not_allowed"));
        var body=call.her();
        var ledger=OrdinaryDeliveryLedger.get(owner.serverLevel().getServer());
        var row=ledger.row();
        if(!owned(row,owner,body) || !row.id().equals(query.id)) return Pending.of(state("no_order"));
        if(row.paused() || !row.unfinished()) return Pending.of(read(owner,body,ledger,row,false));
        var live=ACTIVE.get(owner.serverLevel().getServer());
        if(live==null || !live.row.id().equals(row.id()) || !live.lane.current())
            return Pending.of(state("point_at_original_chest"));
        return live.lane.deliverFromCurrentMenu(call,order(row),query.action).then(receipt -> {
            if(!live.lane.current() || !sameOrder(ledger.row(),row)) return state("unavailable");
            return apply(ledger,row,live,receipt);
        });
    }

    private static ServerPlayer owner(ServerCall call,DesktopDeliveryBound query,boolean consent){
        return query==null?null:DesktopScopeApi.deliveryOwner(call,query.world,query.owner,query.dimension,consent);
    }
    private static boolean owned(Row row,ServerPlayer owner,NumenPlayer body){
        return row!=null && row.same(owner.getUUID(),body.getUUID(),owner.serverLevel().dimension().location().toString());
    }
    private static boolean sameOrder(Row current,Row row){
        return current!=null && current.unfinished() && !current.paused() && current.id().equals(row.id());
    }
    private static ItemStack item(String supplied){
        if("铁粉".equals(supplied)) supplied="mekanism:dust_iron";
        if("铁锭".equals(supplied)) supplied="minecraft:iron_ingot";
        if(supplied==null || !Policy.registryId(supplied)) return ItemStack.EMPTY;
        var key=ResourceLocation.parse(supplied);
        return BuiltInRegistries.ITEM.containsKey(key)?new ItemStack(BuiltInRegistries.ITEM.get(key)):ItemStack.EMPTY;
    }
    static BlockPos aimed(Player owner){
        var eyes=owner.getEyePosition();
        var ray=owner.getViewVector(1).scale(Math.min(6,owner.blockInteractionRange()));
        var hit=owner.level().clip(new ClipContext(eyes,eyes.add(ray),ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,owner));
        return hit.getType()==HitResult.Type.BLOCK?hit.getBlockPos():null;
    }
    static boolean capturedTargetMatches(DesktopDeliveryAt expected,String dimension,BlockPos actual,String actualBlock){
        return expected!=null && actual!=null && expected.dimension()!=null && expected.dimension().equals(dimension)
                && expected.x()==actual.getX() && expected.y()==actual.getY() && expected.z()==actual.getZ()
                && expected.block()!=null && expected.block().equals(actualBlock);
    }
    private static String block(BlockEntity box){
        return BuiltInRegistries.BLOCK.getKey(box.getBlockState().getBlock()).toString();
    }
    private static boolean matches(Row row,BlockEntity box){
        return box!=null && row.box().equals(box.getBlockPos()) && row.block().equals(block(box));
    }
    private static BlockEntity chestAt(ServerLevel level,BlockPos at){
        var chunk=level.getChunkSource().getChunkNow(at.getX()>>4,at.getZ()>>4);
        var box=chunk==null?null:chunk.getBlockEntities().get(at);
        if(box==null || box.isRemoved() || !(box instanceof RandomizableContainerBlockEntity storage)
                || storage.getLootTable()!=null) return null;
        var state=box.getBlockState();
        if(state.is(Blocks.BARREL) && box.getClass()==BarrelBlockEntity.class) return box;
        return state.is(Blocks.CHEST) && box.getClass()==ChestBlockEntity.class
                && state.getValue(ChestBlock.TYPE)==ChestType.SINGLE?box:null;
    }

    private static Live lane(ServerPlayer owner,NumenPlayer body,OrdinaryDeliveryLedger ledger,Row r){
        var level=owner.serverLevel();
        var server=level.getServer();
        var box=chestAt(level,r.box());
        if(!matches(r,box))return null;
        var current=ACTIVE.get(server);
        if(current!=null) {
            // A replacement tile entity is not the already accepted chest in this open world.
            if(current.row.id().equals(r.id())) return current.chest==box && current.lane.current()?current:null;
            retire(server);
        }
        var nonce=UUID.randomUUID().toString();
        var scope=new Scope(nonce,owner.getUUID().toString(),r.dimension(),nonce,r.id(),body.getUUID().toString(),
                nonce,nonce,r.item());
        var order=order(r);
        var lane=MineAiDeliveryChestLane.ordinary(body,owner,box,order,scope,
                () -> sameOrder(ledger.row(),r) && matches(r,chestAt(level,r.box())));
        if(!lane.current() || lane.submit(order).quantity()==null) return null;
        var live=new Live(r,box,lane,r.credited());
        ACTIVE.put(server,live);
        return live;
    }

    private static DeliveryOrderService.Order order(Row r){
        var p=r.box();
        return new DeliveryOrderService.Order(r.id(),new Policy.Cell(p.getX(),p.getY(),p.getZ()),r.item(),r.target());
    }
    private static DesktopDeliveryResult read(ServerPlayer owner,NumenPlayer body,OrdinaryDeliveryLedger ledger,Row row,boolean conflicting){
        if(!ledger.valid()) return state("unavailable");
        if(!owned(row,owner,body))return state("no_order");
        if(row.completed()==-2)return view("cancelled",row,-1,-1,row.credited());
        if(row.completed()>=0) return view("completed",row,row.completed(),-1,row.credited());
        if(row.paused()) return view(conflicting?"order_in_progress":"paused",row,-1,-1,row.credited());
        var live=ACTIVE.get(owner.serverLevel().getServer());
        if(live==null || !live.row.id().equals(row.id()))return view("paused",row,-1,-1,row.credited());
        if(!live.lane.current())return state("unavailable");
        var receipt=live.lane.status(order(row));
        if(conflicting && receipt.quantity()!=null)
            return view("order_in_progress",row,receipt.quantity(),live.lane.companionStock(),row.credited());
        return apply(ledger,row,live,receipt);
    }
    private static DesktopDeliveryResult apply(OrdinaryDeliveryLedger ledger,Row row,Live live,DeliveryOrderService.Receipt receipt){
        if(receipt.quantity()==null)return state("unavailable");
        var total=live.priorCredit()+(receipt.companionDeposited()==null?0:receipt.companionDeposited());
        int bag=live.lane.companionStock();
        if("completed".equals(receipt.state())){
            ledger.update(row=row.snapshot(false,receipt.quantity(),total));
            return view("completed",row,receipt.quantity(),bag,total);
        }
        if(total!=row.credited())ledger.update(row=row.snapshot(false,-1,total));
        var state="deposit_unconfirmed".equals(receipt.reason())?"needs_readback" :
                "no_confirmed_deposit".equals(receipt.reason())?"blocked" : bag==0?"needs_stock":"working";
        return view(state,row,receipt.quantity(),bag,total);
    }
    private static DesktopDeliveryResult view(String state,Row row,int stock,int bag,long amount){
        var box=row.box();
        return new DesktopDeliveryResult(state,row.id(),box.getX(),box.getY(),box.getZ(),row.item(),row.initial(),row.target(),stock,bag,amount==0?-1:amount);
    }
    private static DesktopDeliveryResult state(String state){
        return new DesktopDeliveryResult(state,"",0,0,0,"",-1,-1,-1,-1,-1);
    }
}
