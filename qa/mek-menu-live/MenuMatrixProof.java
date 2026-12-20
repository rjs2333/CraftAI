package craftai.wave.meksides;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import mekanism.api.RelativeSide;
import mekanism.common.lib.transmitter.TransmissionType;
import mekanism.common.tile.component.config.DataType;
import net.minecraft.core.Direction;

public final class MenuMatrixProof {
    public static void main(String[] args) {
        var item=TransmissionType.ITEM;
        var energy=TransmissionType.ENERGY;
        var enabled=List.of(true,true,true,true,true,true);
        var earth=List.of(DataType.INPUT,DataType.INPUT,DataType.OUTPUT,DataType.ENERGY,DataType.INPUT,DataType.INPUT);
        var energyPorts=List.of(DataType.INPUT,DataType.INPUT,DataType.INPUT,DataType.INPUT,DataType.INPUT,DataType.INPUT);
        var baseline=new MenuMatrix.Matrix(Direction.EAST,Map.of(item,
                new MenuMatrix.Resource(earth,enabled,false),energy,new MenuMatrix.Resource(energyPorts,enabled,false)));
        var expectedRow=List.of(DataType.INPUT,DataType.INPUT,DataType.INPUT_OUTPUT,DataType.ENERGY,DataType.INPUT,DataType.INPUT);
        var expected=new MenuMatrix.Matrix(Direction.EAST,Map.of(item,new MenuMatrix.Resource(expectedRow,enabled,false),
                energy,new MenuMatrix.Resource(energyPorts,enabled,false)));
        check(MenuMatrix.onlyTarget(baseline,DataType.INPUT_OUTPUT).equals(expected));
        check(MenuMatrix.onlyTarget(baseline,DataType.OUTPUT).equals(baseline));
        check(!baseline.equals(expected));
        check(RelativeSide.RIGHT.getDirection(Direction.EAST)==Direction.NORTH);
        var opts=EnumSet.of(DataType.NONE,DataType.INPUT,DataType.OUTPUT,DataType.INPUT_OUTPUT,DataType.ENERGY);
        check(MenuMatrix.next(DataType.values(),opts,DataType.OUTPUT,1)==DataType.INPUT_OUTPUT);
        check(MenuMatrix.next(DataType.values(),opts,DataType.INPUT_OUTPUT,-1)==DataType.OUTPUT);
        for (var changed : List.of(item,energy)) {
            for (int i=0;i<6;i++) {
                var row=expected.resources().get(changed);
                var modes=new ArrayList<>(row.sides()); modes.set(i,DataType.NONE);
                reject(expected,changed,new MenuMatrix.Resource(modes,row.enabled(),row.eject()));
                var status=new ArrayList<>(row.enabled()); status.set(i,false);
                reject(expected,changed,new MenuMatrix.Resource(row.sides(),status,row.eject()));
            }
            var row=expected.resources().get(changed);
            reject(expected,changed,new MenuMatrix.Resource(row.sides(),row.enabled(),true));
        }
        var wrong=new ArrayList<>(earth);
        wrong.set(RelativeSide.RIGHT.ordinal(),DataType.NONE);
        rejects(()->MenuMatrix.onlyTarget(new MenuMatrix.Matrix(Direction.EAST,Map.of(item,
                new MenuMatrix.Resource(wrong,enabled,false))),DataType.INPUT_OUTPUT));
        System.out.println("PASS native-enum exact matrix predicate: one positive; every other mode/topology and eject drift rejected");
    }

    private static void reject(MenuMatrix.Matrix expected,TransmissionType type,MenuMatrix.Resource row) {
        var changed=new EnumMap<TransmissionType,MenuMatrix.Resource>(TransmissionType.class);
        changed.putAll(expected.resources());changed.put(type,row);
        check(!new MenuMatrix.Matrix(expected.direction(),changed).equals(expected));
    }
    private static void rejects(Runnable r) {
        try { r.run(); } catch (IllegalStateException ok) { return; }
        throw new AssertionError("wrong starting mode accepted");
    }
    private static void check(boolean condition) {
        if(!condition) throw new AssertionError("menu matrix contract");
    }
}
