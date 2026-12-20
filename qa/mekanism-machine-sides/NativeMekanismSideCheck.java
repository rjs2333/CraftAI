package longlong.worksite;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import mekanism.api.RelativeSide;
import mekanism.api.security.IBlockSecurityUtils;
import mekanism.common.lib.transmitter.TransmissionType;
import mekanism.common.tile.component.TileComponentConfig;
import mekanism.common.tile.component.config.ConfigInfo;
import mekanism.common.tile.component.config.DataType;
import mekanism.common.tile.component.config.slot.BaseSlotInfo;
import mekanism.common.tile.component.config.slot.ISlotInfo;
import mekanism.common.tile.interfaces.ISideConfiguration;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class NativeMekanismSideCheck {
    public static void main(String[] args) throws Exception {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.neoforged.fml.loading.LoadingModList.of(java.util.List.of(), java.util.List.of(), java.util.List.of(), java.util.List.of(), Map.of());
        net.minecraft.server.Bootstrap.bootStrap();
        if (ISideConfiguration.class.getMethod("getConfig").getReturnType()!=TileComponentConfig.class
                || IBlockSecurityUtils.class.getMethod("canAccess",java.util.UUID.class,Level.class,BlockPos.class,
                BlockState.class,BlockEntity.class).getReturnType()!=boolean.class) throw new AssertionError("native method ABI");
        for (var front:Direction.values()) {
            var seen=EnumSet.noneOf(Direction.class);
            for (var relative:RelativeSide.values()) {
                var actual=relative.getDirection(front);
                if (!seen.add(actual) || RelativeSide.fromDirections(front,actual)!=relative) {
                    throw new AssertionError("native relative mapping is not reversible");
                }
            }
            if (seen.size()!=6 || RelativeSide.FRONT.getDirection(front)!=front
                    || RelativeSide.BACK.getDirection(front)!=front.getOpposite()) throw new AssertionError("native axes");
        }
        if (RelativeSide.LEFT.getDirection(Direction.SOUTH)!=Direction.WEST
                || RelativeSide.LEFT.getDirection(Direction.WEST)!=Direction.NORTH
                || RelativeSide.TOP.getDirection(Direction.UP)!=Direction.SOUTH) throw new AssertionError("native named axes");
        var modes=new ConfigInfo();
        modes.addSlotInfo(DataType.INPUT_1, port(true,false));
        modes.addSlotInfo(DataType.OUTPUT_2, port(false,true));
        modes.addDisabledSides(RelativeSide.TOP);
        if (!modes.setDataType(DataType.INPUT_1,RelativeSide.FRONT)
                || !modes.setDataType(DataType.OUTPUT_2,RelativeSide.BACK)
                || modes.setDataType(DataType.INPUT_1,RelativeSide.TOP)) throw new AssertionError("native setup");
        var energy=new ConfigInfo();
        energy.addSlotInfo(DataType.INPUT,port(true,false));
        energy.setDataType(DataType.INPUT,RelativeSide.FRONT);
        var facesAt=Map.of("item",modes,"energy",energy);
        var observation=MekanismMachineSidesApi.project("qualification:unlisted_native",new MekanismMachineSidesApi.Matrix() {
            public String facing() { return "up"; }
            public String worldFace(String side) { return relative(side).getDirection(Direction.UP).getSerializedName(); }
            public boolean configurable(String resource) { return facesAt.containsKey(resource); }
            public Set<String> modes(String resource) {
                return facesAt.get(resource).getSupportedDataTypes().stream()
                        .map(Mode::name).collect(Collectors.toSet());
            }
            public MekanismMachineSidesApi.ReadFace read(String resource,String side,String actual)
                    throws ReflectiveOperationException {
                var c=facesAt.get(resource); var r=relative(side);
                if (!actual.equals(r.getDirection(Direction.UP).getSerializedName())) throw new AssertionError("wrong world target");
                return MekanismMachineSidesApi.nativePort(c.isSideEnabled(r),Mode.name(c.getDataType(r)),
                        ISlotInfo.class,c.getSlotInfo(r));
            }
        },17);
        var front=observation.faces().getFirst();
        var item=front.channels().get(0); var power=front.channels().get(1);
        if (!observation.status().equals("observed") || !front.direction().equals("up")
                || !item.mode().equals("input_1") || !item.input().equals("allowed")
                || !power.mode().equals("input") || !power.input().equals("allowed")
                || !observation.faces().get(1).channels().getFirst().output().equals("allowed")
                || !observation.faces().get(4).channels().getFirst().native_side().equals("disabled_by_machine")
                || !observation.faces().get(5).channels().getFirst().native_side().equals("enabled")
                || observation.faces().get(0).channels().get(2).supported_modes().size()!=0) {
            throw new AssertionError("native declaration differs from expected");
        }
        if (!Set.of(TransmissionType.values()).equals(Set.of(TransmissionType.ITEM, TransmissionType.ENERGY,
                TransmissionType.FLUID, TransmissionType.CHEMICAL, TransmissionType.HEAT))) throw new AssertionError("enum ABI");
        System.out.println("PASS Mekanism 10.7.19.85 public ABI, all 36 native direction roundtrips, real ConfigInfo and no contents reads");
    }

    private static RelativeSide relative(String s) { return RelativeSide.valueOf(s.toUpperCase(java.util.Locale.ROOT)); }
    private static BaseSlotInfo port(boolean in,boolean out) {
        return new BaseSlotInfo(in,out) {
            @Override public boolean isEmpty() { throw new AssertionError("contents must not be inspected"); }
        };
    }
    private interface Mode {
        static String name(DataType type) { return type.name().toLowerCase(java.util.Locale.ROOT); }
    }
}
