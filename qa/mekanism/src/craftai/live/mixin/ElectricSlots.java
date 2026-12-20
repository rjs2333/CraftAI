package craftai.live.mixin;

import mekanism.common.inventory.slot.InputInventorySlot;
import mekanism.common.inventory.slot.OutputInventorySlot;
import mekanism.common.tile.prefab.TileEntityElectricMachine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = TileEntityElectricMachine.class, remap = false)
public interface ElectricSlots {
    @Accessor("inputSlot") InputInventorySlot craftaiInput();
    @Accessor("outputSlot") OutputInventorySlot craftaiOutput();
}
