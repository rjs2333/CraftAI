package longlong.worksite;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CookingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;

/** Real vanilla block entity and counters, without running a level or simulating a live smelt. */
public final class FactoryChallengeNativeTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var mo = FactoryChallenge.command().build();
        assert mo.getLiteral().equals("factory");
        assert mo.getChild("here") == null;
        for (var subject : FactoryChallengeRound.Subject.values()) {
            var node = mo.getChild(subject.key());
            assert node != null && node.getCommand() != null;
            var here = node.getChild("here");
            assert (here != null) == subject.electric();
            if (here != null) assert here.getCommand() != null && here.getChildren().isEmpty();
        }
        assert mo.getChild("status") != null && mo.getChild("cancel") != null && mo.getChild("next") != null;
        for (var key : new String[]{"status", "cancel", "next"}) assert mo.getChild(key).getChild("here") == null;
        var furnace = new FurnaceBlockEntity(BlockPos.ZERO, Blocks.FURNACE.defaultBlockState());
        var id = ResourceLocation.parse("minecraft:stone");
        var gauge = new FactoryChallengeStation.Gauge(furnace, id);
        assert Observer.LockMetadata.unlocked(furnace);
        assert gauge.read().used() == 0 && gauge.read().emptyFuel() && !gauge.read().lit();
        furnace.setItem(2, new ItemStack(Items.GLASS));
        assert gauge.read().glass() && gauge.read().stone() == 0;
        furnace.setItem(2, new ItemStack(Items.STONE));
        assert gauge.read().stone() == 1 && gauge.read().used() == 0;
        var recipe = new SmeltingRecipe("", CookingBookCategory.BLOCKS, Ingredient.of(Items.COBBLESTONE),
                new ItemStack(Items.STONE), 0.1F, 200);
        furnace.setRecipeUsed(new RecipeHolder<>(id, recipe));
        assert gauge.read().used() == 1;
        assert new FactoryChallengeStation.Gauge(furnace, ResourceLocation.parse("minecraft:glass")).read().used() == 0;
        System.out.println("PASS factory native: Brigadier choices, vanilla unlocked furnace, output vs recipe counter");
    }
}
