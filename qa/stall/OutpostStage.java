package ourscraft.trial;

import java.util.UUID;
import longlong.worksite.CampPage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import static ourscraft.trial.Trial.*;

/** A remote outpost outside spawn chunks. No chunk tickets or test-only grant shortcuts. */
final class OutpostStage implements Stage {
    private int phase, next, before, cost;
    private UUID buyer;
    private boolean reload;

    boolean reload() {
        boolean result = reload;
        reload = false;
        return result;
    }

    private void step(int tick, int wait) {
        log("outpost phase " + phase + " passed at " + tick);
        phase++;
        next = tick + wait;
    }

    private static void travel(ServerPlayer p, BlockPos pos) {
        p.teleportTo(pos.getX()+.5, pos.getY(), pos.getZ()+.5);
    }

    private static boolean present(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    private static Container box(ServerLevel level, BlockPos pos) {
        check(present(level,pos), "test must not fetch an unloaded container");
        return (Container)level.getBlockEntity(pos);
    }

    private static int count(Container box, Item item) {
        int n = 0;
        for (int s=0;s<box.getContainerSize();s++) {
            var stack=box.getItem(s);
            if(stack.is(item) && stack.getComponentsPatch().isEmpty())n+=stack.getCount();
        }
        return n;
    }

    private void customer(ServerLevel level, BlockPos goods) {
        for (int i=0;i<16;i++) {
            var v=EntityType.VILLAGER.create(level);
            v.moveTo(goods.getX()+1.8,goods.getY(),goods.getZ()+.5,0,0);
            v.setVillagerData(v.getVillagerData().setProfession(VillagerProfession.CARTOGRAPHER));
            var bid=v.getOffers().stream().filter(o->o.getCostA().is(Items.PAPER)
                    && o.getCostB().isEmpty() && o.getResult().is(Items.EMERALD)).findFirst().orElse(null);
            if(bid==null)continue;
            v.setNoAi(true);
            v.setPersistenceRequired();
            check(level.addFreshEntity(v),"cartographer");
            buyer=v.getUUID();
            cost=bid.getCostA().getCount();
            check(cost==24, "native 24 paper bid");
            return;
        }
        throw new AssertionError("no native paper bid");
    }

    @Override public boolean tick(ServerPlayer p, BlockPos origin, Villager unused, int tick) throws Exception {
        if (tick<next) return false;
        var level=p.serverLevel();
        var home=origin.east(512);
        var goods=home.north(2);
        var till=home.west(2);
        var bench=home.east(2);
        var arch=home.south(2).below();
        var counter=home.east(6).south(2).below();
        var road=home.west(4).south(2).below();
        var facts=CampPage.current(level.getServer(),p.getUUID());
        switch (phase) {
            case 0 -> {
                check(!p.isCreative() && !p.hasPermissions(2),"survival without cheats");
                for(int dx=-7;dx<=9;dx++)for(int dz=-6;dz<=10;dz++)
                    level.setBlockAndUpdate(home.offset(dx,-1,dz),Blocks.SMOOTH_STONE.defaultBlockState());
                level.setBlockAndUpdate(goods,Blocks.CHEST.defaultBlockState());
                level.setBlockAndUpdate(till,Blocks.BARREL.defaultBlockState());
                level.setBlockAndUpdate(bench,Blocks.CRAFTING_TABLE.defaultBlockState());
                travel(p,home);
                step(tick,50);
            }
            case 1 -> {
                if(!level.isPositionEntityTicking(goods)||!level.isPositionEntityTicking(till))return false;
                customer(level,goods);
                var stock=box(level,goods);
                stock.setItem(0,new ItemStack(Items.PAPER,cost+3));
                stock.setItem(1,new ItemStack(Items.SUGAR_CANE,9));
                stock.setChanged();
                p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.PAPER));
                aim(p,goods);
                command(p,"shop hand 10");
                command(p,"base goods 24 3");
                aim(p,till);
                command(p,"base till");
                command(p,"base open 2");
                step(tick,90);
            }
            case 2 -> {
                check(facts.sales()==0 && box(level,till).isEmpty(),"manual reserve beats standing stock grant");
                p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.SUGAR_CANE));
                aim(p,goods);
                command(p,"shop hand 9");
                aim(p,bench);
                command(p,"base bench");
                command(p,"base open 2");
                step(tick,92);
            }
            case 3 -> {
                check(facts.sales()==1 && count(box(level,till),Items.EMERALD)==1,"one real sale");
                var stock=box(level,goods);
                check(count(stock,Items.SUGAR_CANE)==9 && count(stock,Items.PAPER)==3,"raw material reserve");
                level.getEntity(buyer).discard();
                stock.setItem(1,new ItemStack(Items.SUGAR_CANE,cost+9));
                stock.setChanged();
                step(tick,395);
            }
            case 4 -> {
                var stock=box(level,goods);
                check(facts.sales()==1 && count(stock,Items.SUGAR_CANE)==9 && count(stock,Items.PAPER)==cost+3
                        && facts.crafted()==24, "autonomous stock without a second buyer");
                log("PASS max reserve for goods and ingredients; prepared one sale of paper from prior demand");
                command(p,"base order 180");
                travel(p,origin);
                step(tick,50);
            }
            case 5 -> {
                if(present(level,goods) || !facts.reason().equals("asleep"))return false;
                before=facts.made();
                check(facts.stock()==-1 && before<180,"no stale inventory in unloaded base");
                command(p,"base status");
                step(tick,130);
            }
            case 6 -> {
                check(!present(level,goods) && before==facts.made() && facts.stock()==-1,
                        "the station must not wake the chunk or accrue offline units");
                command(p,"base stop");
                travel(p,home);
                step(tick,65);
            }
            case 7 -> {
                check(count(box(level,goods),Items.PAPER)==cost+3+before,"exact production on first reload");
                check(!facts.working(),"remote stop persists");
                log("PASS 512 blocks away, chunk genuinely absent, stock unknown, no offline production; verified "+before+"/180");
                command(p,"base open 2");
                step(tick,90);
            }
            case 8 -> {
                check(facts.made()==0 && count(box(level,goods),Items.SUGAR_CANE)==9,
                        "new chest instance retains the raw material floor after a real unload");
                reload=true;
                step(tick,90);
            }
            case 9 -> {
                check(facts.working() && facts.made()==0 && count(box(level,goods),Items.SUGAR_CANE)==9,
                        "the manual floor must outlive the transient counter, even on world reload");
                command(p,"base status");
                p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.SUGAR_CANE));
                aim(p,goods);
                command(p,"shop hand 6");
                step(tick,88);
            }
            case 10 -> {
                check(facts.made()==3 && count(box(level,goods),Items.SUGAR_CANE)==6,
                        "explicitly lowering the floor permits exactly one recipe");
                log("PASS shared reserve: 9 after chunk unload, 9 after quit, exactly 6 after owner reviews floor");
                command(p,"base cancel");
                var stock=box(level,goods);
                stock.setItem(11,new ItemStack(Items.OAK_PLANKS,7));
                var named=new ItemStack(Items.OAK_PLANKS,12);
                named.set(DataComponents.CUSTOM_NAME,Component.literal("Other project"));
                stock.setItem(12,named);
                stock.setChanged();
                aim(p,arch);
                command(p,"base annex");
                check(attempt(p,"base road")==0,"an approved path cannot cross the build footprint");
                level.setBlockAndUpdate(arch.above(3),Blocks.GLASS.defaultBlockState());
                command(p,"base open");
                step(tick,85);
            }
            case 11 -> {
                check(facts.built()==0 && count(box(level,goods),Items.OAK_PLANKS)==7
                        && level.getBlockState(arch.above(3)).is(Blocks.GLASS),"whole plot preflight");
                level.setBlockAndUpdate(arch.above(3),Blocks.AIR.defaultBlockState());
                step(tick,1);
            }
            case 12 -> {
                if (facts.built()<2)return false;
                check(facts.built()==2 && facts.annex().equals("arch"),"automatic arch selected");
                reload=true;
                step(tick,15);
            }
            case 13 -> {
                if (facts.built()<7)return false;
                check(facts.annex().equals("arch") && count(box(level,goods),Items.OAK_PLANKS)==0
                        && box(level,goods).getItem(12).getCount()==12,"exact debit and named planks retained");
                for(int y=1;y<=3;y++)for(int x=-1;x<=1;x++) {
                    var state=level.getBlockState(arch.offset(x,y,0));
                    check(x==0&&y<3?state.isAir():state.is(Blocks.OAK_PLANKS),"true doorway");
                }
                travel(p,home.south(8));
                aim(p,arch.above(2));
                freshChat();
                step(tick,18);
            }
            case 14 -> {
                photo("outpost-arch");
                step(tick,10);
            }
            case 15 -> {
                level.setBlockAndUpdate(arch.above(3),Blocks.AIR.defaultBlockState());
                box(level,goods).setItem(11,new ItemStack(Items.OAK_PLANKS,7));
                travel(p,home.east(6));
                step(tick,69);
            }
            case 16 -> {
                check(level.getBlockState(arch.above(3)).isAir() && count(box(level,goods),Items.OAK_PLANKS)==7,
                        "spent cell is not a recurring repair grant");
                command(p,"base noannex");
                command(p,"base focus sales");
                aim(p,counter);
                command(p,"base annex");
                command(p,"base open");
                step(tick,157);
            }
            case 17 -> {
                check(facts.built()==3 && facts.needed()==3 && facts.annex().equals("counter")
                        && count(box(level,goods),Items.OAK_PLANKS)==4,"sales first chooses the smaller counter");
                for(int x=-1;x<=1;x++)check(level.getBlockState(counter.offset(x,1,0)).is(Blocks.OAK_PLANKS),"true counter");
                travel(p,home.east(6).south(6));
                aim(p,counter.above());
                command(p,"base status");
                command(p,"base ledger");
                step(tick,15);
            }
            case 18 -> {
                photo("outpost-counter");
                log("PASS 7-plank arch across reload, no repairs, 3-plank sales counter, no overwrites");
                travel(p,home.west(4));
                step(tick,12);
            }
            case 19 -> {
                var stock=box(level,goods);
                stock.setItem(14,new ItemStack(Items.COAL,5));
                stock.setItem(15,new ItemStack(Items.STICK,5));
                stock.setChanged();
                aim(p,road);
                command(p,"base road");
                command(p,"base focus road");
                command(p,"base open");
                step(tick,1);
            }
            case 20 -> {
                var stock=box(level,goods);
                if(count(stock,Items.TORCH)==0)return false;
                check(count(stock,Items.TORCH)==4 && facts.lit()==0,"one batch before placement");
                for(int slot=0;slot<stock.getContainerSize();slot++) {
                    if(stock.getItem(slot).is(Items.TORCH))
                        p.setItemInHand(InteractionHand.MAIN_HAND,stock.removeItem(slot,4));
                }
                stock.setChanged();
                step(tick,91);
            }
            case 21 -> {
                check(facts.reason().equals("torchstock") && facts.lit()==0,"no refill loop");
                reload=true;
                step(tick,91);
            }
            case 22 -> {
                var stock=box(level,goods);
                check(facts.reason().equals("torchstock") && facts.lit()==0 && count(stock,Items.TORCH)==0
                        && count(stock,Items.COAL)==4 && count(stock,Items.STICK)==4,
                        "torch budget must survive quit and reopen");
                check(p.getMainHandItem().is(Items.TORCH) && p.getMainHandItem().getCount()==4,"kept removed batch");
                check(stock.getItem(17).isEmpty(),"free slot to return torches");
                stock.setItem(17,p.getMainHandItem().split(4));
                stock.setChanged();
                step(tick,145);
            }
            case 23 -> {
                var stock=box(level,goods);
                check(facts.lit()==3 && count(stock,Items.TORCH)==1 && count(stock,Items.COAL)==4
                        && count(stock,Items.STICK)==4,"returned stock completed the road");
                command(p,"base inspect");
                level.setBlockAndUpdate(road.south(3).above(),Blocks.AIR.defaultBlockState());
                command(p,"base ledger");
                step(tick,12);
            }
            case 24 -> {
                freshChat();
                check(attempt(p,"base inspect")==0,"old receipt cannot certify a broken path");
                step(tick,10);
            }
            case 25 -> {
                check(heard("三支火把都在"),"reinspection reports the current missing torch");
                log("PASS removed torches: one batch across reload, returned 4, placed 3, broken road refused");
                command(p,"base revoke");
                return true;
            }
        }
        return false;
    }
}
