package longlong.worksite;

import longlong.learning.MachineStallExperiment.Finding;
import mekanism.api.RelativeSide;
import mekanism.common.capabilities.energy.BasicEnergyContainer;
import mekanism.common.inventory.slot.InputInventorySlot;
import mekanism.common.inventory.slot.OutputInventorySlot;
import mekanism.common.tile.component.config.slot.ISlotInfo;
import mekanism.common.tile.component.config.slot.InventorySlotInfo;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Real slot and energy container types, with a chosen batch and rate; not a running chamber. */
public final class CheckupMekanismTest {
    public static void main(String[] args) throws ReflectiveOperationException {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var input = InputInventorySlot.at(null, 0, 0);
        var output = OutputInventorySlot.at(null, 0, 0);
        assert RelativeSide.LEFT.getDirection(Direction.SOUTH) == Direction.WEST;
        assert RelativeSide.LEFT.getDirection(Direction.WEST) == Direction.NORTH;
        for (var front : Direction.values()) {
            var faces = java.util.EnumSet.noneOf(Direction.class);
            for (var side : RelativeSide.values()) {
                var actual = side.getDirection(front);
                assert faces.add(actual) && RelativeSide.fromDirections(front, actual) == side;
            }
            assert faces.size() == 6 && RelativeSide.FRONT.getDirection(front) == front;
        }
        // ConfigInfo itself needs an active NeoForge mod list. The in-game mekskill stage exercises it.
        var inlet = MekanismMachineSidesApi.nativePort(true, "input", ISlotInfo.class,
                new InventorySlotInfo(true, false, input));
        var outlet = MekanismMachineSidesApi.nativePort(true, "output", ISlotInfo.class,
                new InventorySlotInfo(false, true, output));
        assert inlet.input() && !inlet.output() && !outlet.input() && outlet.output();
        System.out.println("PASS native Mekanism: all six orientations, rotated LEFT and slot permissions");
        var energy = BasicEnergyContainer.input(100, null);
        var batch = new ItemStack(Items.IRON_INGOT, 2);
        var recipe = ResourceLocation.parse("ourscraft:checkup_test_batch");
        input.setStack(new ItemStack(Items.IRON_ORE));
        var fit = ProductionDiagnosisApi.outputFit(output.getStack(), batch, output.getLimit(batch));
        assert fit == Finding.CLEAR;
        for (long stored : new long[]{0, 49, 50}) {
            energy.setEnergy(stored);
            var reading = new CheckupMachine.Reading(input.getStack(), output.getStack(), recipe, batch, fit,
                    0, 200, null, energy.getEnergy(), 50);
            assert reading.result().equals(stored < 50 ? "energy" : "ready");
        }
        output.setStack(new ItemStack(Items.IRON_INGOT, 63));
        fit = ProductionDiagnosisApi.outputFit(output.getStack(), batch, output.getLimit(batch));
        assert fit == Finding.BLOCKING;
        assert new CheckupMachine.Reading(input.getStack(), output.getStack(), recipe, batch, fit,
                0, 200, null, energy.getEnergy(), 50).result().equals("output");
        assert output.getStack().getCount() == 63 && energy.getEnergy() == 50;
        System.out.println("PASS Mekanism: input/output slots, two-item batch fit, native energy at 0/49/50 J");
    }
}
