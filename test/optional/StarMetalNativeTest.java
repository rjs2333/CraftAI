package longlong.worksite;

import java.util.List;
import mekanism.api.Action;
import mekanism.api.AutomationType;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.recipes.basic.BasicMetallurgicInfuserRecipe;
import mekanism.api.recipes.ingredients.ChemicalStackIngredient;
import mekanism.common.capabilities.energy.BasicEnergyContainer;
import mekanism.common.inventory.slot.InputInventorySlot;
import mekanism.common.inventory.slot.OutputInventorySlot;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/** Direct optional-JAR checks. Recipe matching and completion still require the live starsmek stage. */
public final class StarMetalNativeTest {
    public static void main(String[] args) throws Exception {
        for (var device : StarMetal.Device.values()) {
            var type = Class.forName(device.tile, false, StarMetalNativeTest.class.getClassLoader());
            assert StarMetal.Device.of(device.block, type.getName()) == device;
            assert StarMetal.Device.of(device.block, type.getName() + "Factory") == null;
            type.getMethod("getInventorySlots", Direction.class);
            type.getMethod("getRecipe", int.class);
            type.getMethod("getOperatingTicks");
            type.getMethod("getTicksRequired");
            type.getMethod("getEnergyContainer").getReturnType().getMethod("getEnergyPerTick");
        }
        var infuser = StarMetal.api("common.tile.machine.TileEntityMetallurgicInfuser");
        infuser.getField("infusionTank").getType().getMethod("getStack");
        var recipe = BasicMetallurgicInfuserRecipe.class;
        recipe.getMethod("test", ItemStack.class, ChemicalStack.class);
        recipe.getMethod("getOutput", ItemStack.class, ChemicalStack.class);
        recipe.getMethod("getItemInput").getReturnType().getMethod("getNeededAmount", ItemStack.class);
        assert recipe.getMethod("getChemicalInput").getReturnType() == ChemicalStackIngredient.class;
        ChemicalStackIngredient.class.getMethod("getNeededAmount", ChemicalStack.class);
        ChemicalStackIngredient.class.getMethod("testType", ChemicalStack.class);
        ChemicalStack.class.getMethod("getTypeRegistryName");
        ChemicalStack.class.getMethod("copyWithAmount", long.class);
        StarMetal.api("common.inventory.slot.chemical.ChemicalInventorySlot")
                .getMethod("getPotentialConversion", Level.class, ItemStack.class);
        assert StarMetal.api("common.inventory.slot.EnergyInventorySlot")
                .getMethod("getPotentialConversion", Level.class, ItemStack.class).getReturnType() == long.class;
        StarMetal.api("common.recipe.MekanismRecipeType").getField("ENRICHING").getType().getMethod("getInputCache");
        StarMetal.api("common.recipe.lookup.cache.InputRecipeCache$SingleItem")
                .getMethod("findFirstRecipe", Level.class, Object.class);
        System.out.println("PASS public infuser, chamber, crusher, chemical conversion and native selection APIs");

        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var input = InputInventorySlot.at(null, 0, 0);
        var output = OutputInventorySlot.at(null, 0, 0);
        var ore = new ItemStack(Items.IRON_ORE, 2);
        assert input.insertItem(ore, Action.EXECUTE, AutomationType.MANUAL).isEmpty();
        var copy = StarMetal.slot(List.of(output, input), "InputInventorySlot");
        assert ItemStack.matches(ore, copy) && copy != input.getStack();
        copy.shrink(1);
        assert input.getCount() == 2;
        assert StarMetal.slot(List.of(input, input), "InputInventorySlot") == null;
        assert StarMetal.slot(List.of(output), "InputInventorySlot") == null;
        var moved = input.extractItem(1, Action.EXECUTE, AutomationType.MANUAL);
        assert !output.insertItem(moved, Action.EXECUTE, AutomationType.MANUAL).isEmpty();
        assert output.insertItem(moved, Action.EXECUTE, AutomationType.INTERNAL).isEmpty();
        assert ItemStack.matches(output.extractItem(1, Action.EXECUTE, AutomationType.MANUAL), moved);
        assert input.getCount() == 1 && output.isEmpty();
        var energy = BasicEnergyContainer.input(20_000, null);
        assert energy.insert(1_250, Action.EXECUTE, AutomationType.EXTERNAL) == 0 && energy.getEnergy() == 1_250;
        System.out.println("PASS real slot snapshots, missing/duplicate rejection, native foreign transfer and finite power");
    }
}
