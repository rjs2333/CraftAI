package longlong.worksite;

import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CookingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlastFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;

/** Native fuel slots, inventory reservations and journal components. The server ticks run in starslab. */
public final class StarCookMinecraftTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        assert StarCook.type(Blocks.FURNACE) == RecipeType.SMELTING;
        assert StarCook.type(Blocks.SMOKER) == RecipeType.SMOKING;
        assert StarCook.type(Blocks.BLAST_FURNACE) == RecipeType.BLASTING;
        assert StarCook.type(Blocks.CAMPFIRE) == null;
        var kiln = new FurnaceBlockEntity(BlockPos.ZERO, Blocks.FURNACE.defaultBlockState());
        var smoker = new SmokerBlockEntity(BlockPos.ZERO, Blocks.SMOKER.defaultBlockState());
        var blast = new BlastFurnaceBlockEntity(BlockPos.ZERO, Blocks.BLAST_FURNACE.defaultBlockState());
        for (var tile : List.of(kiln, smoker, blast)) {
            var coal = new ItemStack(Items.COAL, 2);
            assert StarCook.insert(tile, coal, Direction.NORTH);
            assert coal.getCount() == 1 && tile.getItem(1).getCount() == 1;
            assert StarCook.heat(tile, 0) == (tile == kiln ? 1600 : 800);
            tile.removeItem(1, 1);
        }
        var ore = new ItemStack(Items.COBBLESTONE);
        var coal = new ItemStack(Items.COAL);
        var bag = List.of(ore, coal);
        var stone = recipe(ore, 200);
        assert StarCook.prepare(kiln, stone, bag, StarCook.heat(kiln, 201)).fuel().isEmpty();
        assert StarCook.prepare(kiln, stone, bag, StarCook.heat(kiln, 200)).fuel() == coal;
        assert StarCook.insert(kiln, new ItemStack(Items.BUCKET), Direction.NORTH);
        assert StarCook.heat(kiln, 0) == 0;
        assert StarCook.prepare(kiln, stone, bag, 0).problem().equals("fuel");
        assert kiln.getItem(0).isEmpty() && kiln.getItem(1).is(Items.BUCKET) && ore.getCount() == 1;
        kiln.setItem(1, new ItemStack(Items.STICK));
        assert StarCook.prepare(kiln, stone, bag, StarCook.heat(kiln, 0)).problem().equals("fuel");
        kiln.setItem(1, new ItemStack(Items.STICK, 2));
        var ready = StarCook.prepare(kiln, stone, bag, StarCook.heat(kiln, 0));
        assert ready.raw() == ore && ready.fuel().isEmpty() && ready.problem().isEmpty();
        kiln.setItem(1, ItemStack.EMPTY);
        var slow = recipe(ore, 1800);
        assert StarCook.prepare(kiln, slow, bag, 0).problem().equals("fuel");
        kiln.setItem(1, new ItemStack(Items.COAL));
        assert StarCook.prepare(kiln, slow, bag, StarCook.heat(kiln, 0)).fuel() == coal;
        kiln.setItem(1, ItemStack.EMPTY);

        // Packs can smelt coal itself. Reserve that piece, even when the next stack is also coal.
        var graphite = recipe(coal, 100);
        assert StarCook.prepare(kiln, graphite, bag, 0).problem().equals("fuel");
        var spare = new ItemStack(Items.COAL);
        assert StarCook.prepare(kiln, graphite, List.of(coal, spare), 0).fuel() == spare;
        spare.set(DataComponents.CUSTOM_NAME, Component.literal("Keep"));
        var charcoal = new ItemStack(Items.CHARCOAL);
        assert StarCook.prepare(kiln, graphite, List.of(coal, spare, charcoal), 0).fuel() == charcoal;
        coal.grow(1);
        var shared = StarCook.prepare(kiln, graphite, bag, 0);
        assert shared.raw() == coal && shared.fuel() == coal && coal.getCount() == 2 && kiln.isEmpty();
        assert StarCook.insert(kiln, shared.fuel(), Direction.NORTH) && shared.raw().getCount() == 1;
        kiln.setItem(2, new ItemStack(Items.STONE, 64));
        assert StarCook.prepare(kiln, stone, bag, StarCook.heat(kiln, 0)).problem().equals("full");

        var plan = new StarMachine.Plan(stone.recipe(), ore.copyWithCount(3), stone.output().copyWithCount(2), 200);
        var formula = (TranslatableContents)StarWorkPage.formula(plan).getContents();
        var input = (TranslatableContents)((Component)formula.getArgs()[0]).getContents();
        assert input.getArgs()[0].toString().equals("3") && formula.getArgs()[1].toString().equals("2");
        for (var supply : List.of("灌注槽：mekanism:carbon ×20；辅料槽：minecraft:coal ×2",
                "Infusion tank: mekanism:carbon ×20; extra slot: minecraft:coal ×2")) {
            var line = StarWorkPage.supply(supply).getString();
            assert line.contains("chemical.mekanism.carbon ×20") && line.contains(Items.COAL.getDescription().getString() + " ×2")
                    && !line.contains("minecraft:") && !line.contains("mekanism:") : line;
        }
        System.out.println("PASS StarCook: native kiln family, heat, bucket, one-batch cost, shared fuel, journal quantities");
    }

    private static StarMachine.Plan recipe(ItemStack input, int ticks) {
        var output = new ItemStack(Items.STONE);
        var recipe = new SmeltingRecipe("", CookingBookCategory.BLOCKS, Ingredient.of(input), output, 0, ticks);
        return new StarMachine.Plan(new RecipeHolder<>(ResourceLocation.parse("test:kiln"), recipe),
                input.copyWithCount(1), output, ticks);
    }
}
