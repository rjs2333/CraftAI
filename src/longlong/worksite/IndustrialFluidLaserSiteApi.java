package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.ServerCall;
import java.lang.reflect.InvocationTargetException;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforgespi.language.IModInfo;

/** An observation of two explicitly approved live blocks, not a recipe or work request. */
public final class IndustrialFluidLaserSiteApi {
    static final String BASE_BLOCK="industrialforegoing:fluid_laser_base";
    static final String HEAD_BLOCK="industrialforegoing:laser_drill";
    private static final String TILE="com.buuz135.industrial.block.resourceproduction.tile.";
    private static final String COMPONENT="com.hrznstudio.titanium.component.";
    private static final String CONFIG="com.buuz135.industrial.config.machine.resourceproduction.LaserDrillConfig";
    private static final long MAX_LUA_TICK=9_007_199_254_740_991L;
    private static final Set<String> FACES=Set.of("up","down","north","south","east","west");
    private static final Set<String> LINK=Set.of("latched_to_this_base","no_target","not_this_base");
    private IndustrialFluidLaserSiteApi(){}

    public record FluidLaserPair(@Doc("Approved base X.") int baseX, @Doc("Approved base Y.") int baseY,
                                 @Doc("Approved base Z.") int baseZ, @Doc("Approved head X.") int headX,
                                 @Doc("Approved head Y.") int headY, @Doc("Approved head Z.") int headZ) {}
    public record FluidLaserSite(
            @Doc("observed, unavailable, mod_unavailable, version_unsupported or adapter_unavailable.") String status,
            @Doc("Native cached head target: latched_to_this_base, no_target, not_this_base, or unknown.") String connection,
            @Doc("Current native head facing; empty if unknown.") String head_facing,
            @Doc("Actual head energy; -1 if unknown.") int head_energy_fe,
            @Doc("Current native FE per head operation; -1 if unknown.") int head_operation_fe,
            @Doc("enough, insufficient, or unknown. Energy alone is not readiness.") String head_energy_for_operation,
            @Doc("Item ID actually in the base lens slot, or empty if none or unknown.") String lens_item,
            @Doc("Current lens stack count: zero if observed empty, -1 if unknown.") int lens_count,
            @Doc("Current base bar counter; -1 if unknown.") int progress,
            @Doc("Current configured base bar maximum; -1 if unknown.") int progress_max,
            @Doc("Fluid ID actually in the output tank; empty if no fluid or unavailable.") String output_fluid,
            @Doc("Actual current output tank quantity, not declared recipe output. -1 if unknown.") int output_mb,
            @Doc("Actual output tank capacity; -1 if unknown.") int output_capacity_mb,
            @Doc("Logical server sample tick; -1 if unknown.") long tick) {}

    static FluidLaserSite inspect(ServerCall call,FluidLaserPair pair){
        if(call==null || call.isReplay() || pair==null) return unavailable("unavailable");
        var body=call.her();
        if(body==null || !body.serverLevel().getServer().isSameThread()) return unavailable("unavailable");
        var settings=Observer.authorized(body, Feature.MACHINES);
        if(settings==null) return unavailable("unavailable");
        var b=new Policy.Cell(pair.baseX,pair.baseY,pair.baseZ);
        var h=new Policy.Cell(pair.headX,pair.headY,pair.headZ);
        if(b.equals(h)) return unavailable("unavailable");
        var mods=ModList.get();
        var industrial=mods.getModContainerById("industrialforegoing");
        var titanium=mods.getModContainerById("titanium");
        if(industrial.isEmpty() || titanium.isEmpty()) return unavailable("mod_unavailable");
        try{
            if(!"1.21-3.6.40".equals(version(industrial.get().getModInfo())) || !"4.0.57".equals(version(titanium.get().getModInfo())))
                return unavailable("version_unsupported");
            // Both checks are above the first live inventory, energy or target getter.
            if(!Observer.visibleStation(body,settings,b,BASE_BLOCK) || !Observer.visibleStation(body,settings,h,HEAD_BLOCK))
                return unavailable("unavailable");
            var level=body.serverLevel();
            var baseAt=new BlockPos(pair.baseX,pair.baseY,pair.baseZ);
            var headAt=new BlockPos(pair.headX,pair.headY,pair.headZ);
            var base=level.getBlockEntity(baseAt);
            var head=level.getBlockEntity(headAt);
            if(base==null || head==null || base.isRemoved() || head.isRemoved()
                    || !(TILE+"FluidLaserBaseTile").equals(base.getClass().getName())
                    || !(TILE+"LaserDrillTile").equals(head.getClass().getName())) return unavailable("adapter_unavailable");

            var headType=head.getClass();
            var nativeTarget=headType.getMethod("getTarget").invoke(head);
            if(!(nativeTarget instanceof BlockPos target) || !(headType.getMethod("getFacingDirection").invoke(head) instanceof Direction facing))
                return unavailable("adapter_unavailable");
            String connection=targetState(target,baseAt);
            if(!(headType.getMethod("getEnergyStorage").invoke(head) instanceof IEnergyStorage battery))
                return unavailable("adapter_unavailable");
            var config=Class.forName(CONFIG,false,headType.getClassLoader());
            int cost=config.getField("powerPerOperation").getInt(null);
            int energy=battery.getEnergyStored();
            if(!Boolean.valueOf(energy>=cost).equals(headType.getMethod("hasEnergy",int.class).invoke(head,cost)))
                return unavailable("adapter_unavailable");

            var type=base.getClass();
            var handler=type.getMethod("getHandlerFromName",String.class);
            var nativeLens=handler.invoke(base,"lens");
            var nativeTank=handler.invoke(base,"output");
            if(!(nativeLens instanceof IItemHandler lens) || lens.getSlots()!=1
                    || !(COMPONENT+"inventory.SidedInventoryComponent").equals(nativeLens.getClass().getName())
                    || !(nativeTank instanceof IFluidHandler tank) || tank.getTanks()!=1
                    || !(COMPONENT+"fluid.SidedFluidTankComponent").equals(nativeTank.getClass().getName()))
                return unavailable("adapter_unavailable");
            // IF's output component can be an anonymous subclass in another release; do not accept it here.
            var stack=lens.getStackInSlot(0);
            var fluid=tank.getFluidInTank(0);
            var bar=type.getMethod("getBar").invoke(base);
            int progress=(Integer)bar.getClass().getMethod("getProgress").invoke(bar);
            int max=(Integer)bar.getClass().getMethod("getMaxProgress").invoke(bar);
            return checked(connection,facing.getName(),energy,cost,stack.isEmpty()?"":BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),
                    stack.isEmpty()?0:stack.getCount(),progress,max,
                    fluid.isEmpty()?"":BuiltInRegistries.FLUID.getKey(fluid.getFluid()).toString(),
                    fluid.isEmpty()?0:fluid.getAmount(),tank.getTankCapacity(0),level.getGameTime());
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){
            if(e instanceof InvocationTargetException w && w.getCause() instanceof Error bug && !(bug instanceof LinkageError))throw bug;
            return unavailable("adapter_unavailable");
        }
    }

    private static String version(IModInfo info)throws ReflectiveOperationException{
        var value=IModInfo.class.getMethod("getVersion").invoke(info);
        return value==null?"":value.toString();
    }
    static String targetState(BlockPos target,BlockPos base){
        return BlockPos.ZERO.equals(target)?"no_target":base.equals(target)?"latched_to_this_base":"not_this_base";
    }
    static FluidLaserSite unavailable(String status){
        return new FluidLaserSite(status,"unknown","",-1,-1,"unknown","",-1,-1,-1,"",-1,-1,-1);
    }
    static FluidLaserSite checked(String connection,String facing,int energy,int cost,String lens,int lensCount,
                                  int progress,int max,String fluid,int amount,int capacity,long tick){
        if(!LINK.contains(connection) || !FACES.contains(facing) || energy<0 || cost<0
                || (lensCount==0?!lens.isEmpty():lensCount!=1||!Policy.registryId(lens))
                || progress<0 || max<1 || progress>max || capacity<1 || amount<0 || amount>capacity
                || (amount==0?!fluid.isEmpty():!Policy.registryId(fluid))
                || tick<0 || tick>MAX_LUA_TICK) return unavailable("adapter_unavailable");
        return new FluidLaserSite("observed",connection,facing,energy,cost,energy>=cost?"enough":"insufficient",
                lens,lensCount,progress,max,fluid,amount,capacity,tick);
    }
}
