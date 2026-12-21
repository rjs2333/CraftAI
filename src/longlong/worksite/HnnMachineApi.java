package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

/** Native, fresh and read-only views of the two optional Hostile Neural Networks 6.6.0 machines. */
public final class HnnMachineApi {
    private static final String MOD = "hostilenetworks";
    private static final String ROOT = "dev.shadowsoffire.hostilenetworks.";
    private static final String SIM = "simulation";
    private static final String FAB = "fabricator";
    private static final long MAX_LUA_TICK = 9_007_199_254_740_991L;
    private static final Set<String> MODES = Set.of("inference", "training");
    private static final Set<String> FAILURES = Set.of("none", "output", "energy", "input", "model",
            "faulty", "energy_mid_cycle", "redstone", "cannot_train");
    private HnnMachineApi() {}

    public record HnnAt(@Doc("Approved HNN machine X.") int x, @Doc("Approved HNN machine Y.") int y,
                     @Doc("Approved HNN machine Z.") int z) {}
    public record HnnSlot(@Doc("Native slot index, starting at zero.") int index,
                       @Doc("Known role of this exact slot for this machine.") String role,
                       @Doc("Exact current held item registry ID.") String item,
                       @Doc("Actual current stack count.") int count) {}
    public record HnnMachineReading(
            @Doc("observed, unavailable, mod_unavailable, version_unsupported, or adapter_unavailable.") String status,
            @Doc("simulation or fabricator.") String machine,
            @Doc("bound, unbound, empty, or unknown. Derived from actual input slot 0.") String model_state,
            @Doc("Current bound dynamic model registry key; empty if not confirmed.") String model,
            @Doc("Simulation Data Model's current data; -1 if not applicable or unknown.") int model_data,
            @Doc("Simulation Data Model's completed iteration counter; -1 if unknown or not applicable.") int model_iterations,
            @Doc("Simulation inference/training; empty for Loot Fabricator or if unavailable.") String mode,
            @Doc("Simulation's native failure flag; empty when not applicable or not observed.") String failure_flag,
            @Doc("Native counter: remaining for simulation; accumulated for fabricator. -1 when unknown.") int runtime_ticks,
            @Doc("remaining, accumulated, or unknown. Counter does not establish movement or completion.") String runtime_semantics,
            @Doc("Current mode's full simulation ticks or 60 for fabricator; -1 if unknown.") int cycle_ticks,
            @Doc("Actual stored Forge Energy; -1 if unknown.") int energy_fe,
            @Doc("Current configured fabricator drop index, or -1 if none or unknown.") int selection_index,
            @Doc("Current configured fabricator drop ID; not actual stock or guaranteed output.") String selected_item,
            @Doc("Configured fabricator drop size; -1 if none or not confirmed.") int selected_count,
            @Doc("Nonempty actual slots only. Observed empty list and unavailable list are distinguished by status.") List<HnnSlot> slots,
            @Doc("Logical server sample tick; -1 if unavailable.") long tick) {}

    @Fn("Read the exact approved HNN Simulation Chamber, its real input model/items, energy and native countdown.")
    @Example("return workshop.hnn.simulation(4, 64, -2)")
    @Note("HNN 6.6.0 and Placebo 9.9.4. No writes and no claim that a prediction has succeeded.")
    public static HnnMachineReading simulation(ServerCall call, HnnAt at) {
        return inspect(call,at,SIM,"sim_chamber","SimChamberTileEntity",4);
    }

    @Fn("Read the exact approved HNN Loot Fabricator, including actual slots and the current configured drop.")
    @Example("return workshop.hnn.fabricator(6, 64, -2)")
    @Note("Configured drop is not output stock; a 60-tick counter can be stalled at the output boundary.")
    public static HnnMachineReading fabricator(ServerCall call, HnnAt at) {
        return inspect(call,at,FAB,"loot_fabricator","LootFabTileEntity",17);
    }

    private static HnnMachineReading inspect(ServerCall call, HnnAt at, String kind, String block, String tileType, int size) {
        if(call==null || call.isReplay() || at==null) return unavailable(kind,"unavailable");
        var body=call.her();
        if(body==null) return unavailable(kind,"unavailable");
        var level=body.serverLevel();
        if(!level.getServer().isSameThread()) return unavailable(kind,"unavailable");
        var settings=Observer.authorized(body, Feature.MACHINES);
        if(settings==null) return unavailable(kind,"unavailable");
        var mods=ModList.get();
        var hnn=mods.getModContainerById(MOD);
        var placebo=mods.getModContainerById("placebo");
        if(hnn.isEmpty() || placebo.isEmpty()) return unavailable(kind,"mod_unavailable");
        try {
            if(!"6.6.0".equals(version(hnn.get().getModInfo())) || !"9.9.4".equals(version(placebo.get().getModInfo()))) {
                return unavailable(kind,"version_unsupported");
            }
            if(!Observer.visibleStation(body,settings,new Policy.Cell(at.x,at.y,at.z),MOD+":"+block)) {
                return unavailable(kind,"unavailable");
            }
            var tile=level.getBlockEntity(new BlockPos(at.x,at.y,at.z));
            if(tile==null || tile.isRemoved() || !(ROOT+"tile."+tileType).equals(tile.getClass().getName())) {
                return unavailable(kind,"adapter_unavailable");
            }
            var type=tile.getClass();
            var inv=type.getMethod("getInventory").invoke(tile);
            if(inv==null || !Integer.valueOf(size).equals(inv.getClass().getMethod("getSlots").invoke(inv))) {
                return unavailable(kind,"adapter_unavailable");
            }
            var getSlot=inv.getClass().getMethod("getStackInSlot",int.class);
            ItemStack modelStack=ItemStack.EMPTY;
            var rows=new ArrayList<HnnSlot>(size);
            for(int i=0;i<size;i++){
                if(!(getSlot.invoke(inv,i) instanceof ItemStack live)) return unavailable(kind,"adapter_unavailable");
                if(!live.isEmpty()) rows.add(new HnnSlot(i,role(kind,i),id(live),live.getCount()));
                if(i==0) modelStack=live.copy(); // no live stack reaches the optional mod read helpers
            }
            int runtime=(Integer)type.getMethod("getRuntime").invoke(tile);
            int energy=(Integer)type.getMethod("getEnergyStored").invoke(tile);
            String mode="", failure="";
            int cycle=60;
            if(SIM.equals(kind)){
                var nativeMode=type.getMethod("getSimMode").invoke(tile);
                mode=enumName(nativeMode);
                cycle=(Integer)nativeMode.getClass().getMethod("getRuntime").invoke(nativeMode);
                failure=enumName(type.getMethod("getFailState").invoke(tile));
            }
            String state=modelStack.isEmpty()?"empty":"unbound", model="", selected="";
            int data=-1, iterations=-1, selectedIndex=-1, selectedCount=-1;
            boolean expectedInput=!modelStack.isEmpty()
                    && (MOD+(SIM.equals(kind)?":data_model":":prediction")).equals(id(modelStack));
            if(expectedInput){
                var loader=type.getClassLoader();
                var modelItem=Class.forName(ROOT+"item.DataModelItem",false,loader);
                var holder=modelItem.getMethod("getStoredModel",ItemStack.class).invoke(null,modelStack);
                if(Boolean.TRUE.equals(holder.getClass().getMethod("isBound").invoke(holder))){
                    if(!(holder.getClass().getMethod("getId").invoke(holder) instanceof ResourceLocation key)){
                        return unavailable(kind,"adapter_unavailable");
                    }
                    state="bound";model=key.toString();
                    if(SIM.equals(kind)){
                        data=(Integer)modelItem.getMethod("getData",ItemStack.class).invoke(null,modelStack);
                        iterations=(Integer)modelItem.getMethod("getIters",ItemStack.class).invoke(null,modelStack);
                    }else{
                        var current=holder.getClass().getMethod("get").invoke(holder);
                        var modelType=Class.forName(ROOT+"data.DataModel",false,loader);
                        selectedIndex=(Integer)type.getMethod("getSelectedDrop",modelType).invoke(tile,current);
                        if(selectedIndex>=0){
                            var drops=modelType.getMethod("fabDrops").invoke(current);
                            if(!(drops instanceof List<?> list) || selectedIndex>=list.size()
                                    || !(list.get(selectedIndex) instanceof ItemStack drop) || drop.isEmpty()){
                                return unavailable(kind,"adapter_unavailable");
                            }
                            selected=id(drop);
                            selectedCount=drop.getCount();
                        }
                    }
                }
            }
            return checked(kind,state,model,data,iterations,mode,failure,runtime,cycle,energy,
                    selectedIndex,selected,selectedCount,rows,level.getGameTime());
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){
            if(e instanceof InvocationTargetException w && w.getCause() instanceof Error bug && !(bug instanceof LinkageError)) throw bug;
            return unavailable(kind,"adapter_unavailable");
        }
    }

    private static String version(IModInfo info)throws ReflectiveOperationException {
        var value=IModInfo.class.getMethod("getVersion").invoke(info);
        return value==null?"":value.toString();
    }
    private static String enumName(Object value){
        return value instanceof Enum<?> e?e.name().toLowerCase(Locale.ROOT):"";
    }
    private static String id(ItemStack s){return BuiltInRegistries.ITEM.getKey(s.getItem()).toString();}
    static String role(String kind,int i){
        if(FAB.equals(kind))return i==0?"prediction":"loot_output";
        return switch(i){case 0->"data_model";case 1->"simulation_input";case 2->"generalized_output";default->"prediction_output";};
    }
    static HnnMachineReading unavailable(String kind,String status) {
        return new HnnMachineReading(status,kind,"unknown","",-1,-1,"","",-1,"unknown",-1,-1,-1,"",-1,List.of(),-1);
    }
    static HnnMachineReading checked(String kind,String state,String model,int data,int iterations,String mode,String failure,
                           int runtime,int cycle,int energy,int selectedIndex,String selected,int selectedCount,
                           List<HnnSlot> rows,long tick) {
        boolean sim=SIM.equals(kind);
        int limit=sim?4:17;
        if(!(sim||FAB.equals(kind)) || !Set.of("bound","unbound","empty").contains(state)
                || ("bound".equals(state)?!Policy.registryId(model):!model.isEmpty())
                || (sim && "bound".equals(state)?data<0||iterations<0:data!=-1||iterations!=-1)
                || (sim?(!MODES.contains(mode)||!FAILURES.contains(failure)||cycle<1||cycle>300)
                       :(!mode.isEmpty()||!failure.isEmpty()||cycle!=60))
                || runtime<0 || runtime>(sim?300:60) || energy<0 || tick<0 || tick>MAX_LUA_TICK || rows.size()>limit
                || (selectedIndex==-1?(!selected.isEmpty()||selectedCount!=-1)
                   : (selectedIndex<0||sim||!"bound".equals(state)||!Policy.registryId(selected)||selectedCount<1||selectedCount>99))) {
            return unavailable(kind,"adapter_unavailable");
        }
        var seen=new boolean[limit];
        for(var row:rows){
            if(row==null || row.index<0 || row.index>=limit || seen[row.index] || !role(kind,row.index).equals(row.role)
                    || !Policy.registryId(row.item) || row.count<1 || row.count>99
                    || ("bound".equals(state)&&row.index==0 && !(MOD+(sim?":data_model":":prediction")).equals(row.item))){
                return unavailable(kind,"adapter_unavailable");
            }
            seen[row.index]=true;
        }
        if(seen[0]=="empty".equals(state))return unavailable(kind,"adapter_unavailable");
        return new HnnMachineReading("observed",kind,state,model,data,iterations,mode,failure,runtime,
                sim?"remaining":"accumulated",cycle,energy,selectedIndex,selected,selectedCount,List.copyOf(rows),tick);
    }
}
