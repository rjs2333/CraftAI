package craftai.wave.meksides;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import mekanism.api.RelativeSide;
import mekanism.common.lib.transmitter.TransmissionType;
import mekanism.common.tile.component.config.DataType;
import net.minecraft.core.Direction;

/** Pure native-enum matrix comparison used by server witness; no world, UI or writes. */
final class MenuMatrix {
    static final TransmissionType RESOURCE=TransmissionType.ITEM;
    static final RelativeSide SIDE=RelativeSide.RIGHT;
    static final DataType BEFORE=DataType.OUTPUT, DURING=DataType.INPUT_OUTPUT;
    record Resource(List<DataType> sides,List<Boolean> enabled,boolean eject) {
        Resource { sides=List.copyOf(sides); enabled=List.copyOf(enabled); }
    }
    record Matrix(Direction direction,Map<TransmissionType,Resource> resources) {
        Matrix { resources=Map.copyOf(resources); }
    }
    static Matrix onlyTarget(Matrix before,DataType target) {
        var rows=new EnumMap<TransmissionType,Resource>(TransmissionType.class);
        rows.putAll(before.resources);
        var old=rows.get(RESOURCE);
        need(old!=null&&old.sides.size()==6&&old.enabled.size()==6
                &&old.enabled.get(SIDE.ordinal())&&old.sides.get(SIDE.ordinal())==BEFORE,"menu_wrong_initial_mode");
        var modes=new java.util.ArrayList<>(old.sides);
        modes.set(SIDE.ordinal(),target);
        rows.put(RESOURCE,new Resource(modes,old.enabled,old.eject));
        return new Matrix(before.direction,rows);
    }

    static DataType next(DataType[] ordered,java.util.Set<DataType> allowed,DataType current,int delta) {
        for (int i=1;i<ordered.length;i++) {
            var option=ordered[Math.floorMod(current.ordinal()+delta*i,ordered.length)];
            if (allowed.contains(option)) return option;
        }
        return current;
    }


    private static void need(boolean condition,String code) {
        if (!condition) throw new IllegalStateException(code);
    }
}
