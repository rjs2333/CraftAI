package longlong.worksite;

import com.mojang.serialization.JsonOps;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CookingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlastFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;

/** Native vanilla slots, recipe results and GUI counters, without starting a level. */
public final class CheckupNativeTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var tree = Checkup.command().build();
        assert tree.getLiteral().equals("checkup") && tree.getCommand() != null;
        assert tree.getChild("detail").getCommand() != null && tree.getChild("cancel").getCommand() != null;
        assert tree.getChild("quote").getChild("item").getChild("count").getCommand() != null;

        var furnace = new FurnaceBlockEntity(BlockPos.ZERO, Blocks.FURNACE.defaultBlockState());
        var registry = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var recipe = new RecipeHolder<>(ResourceLocation.parse("minecraft:stone"), new SmeltingRecipe("",
                CookingBookCategory.BLOCKS, Ingredient.of(Items.COBBLESTONE), new ItemStack(Items.STONE), .1F, 200));
        assert CheckupMachine.furnace(furnace, null, registry).result().equals("input");
        // setItem(0, ...) also looks up the cook time in a live level. Seed the native input directly.
        var slots = AbstractFurnaceBlockEntity.class.getDeclaredField("items");
        slots.setAccessible(true);
        @SuppressWarnings("unchecked")
        var items = (NonNullList<ItemStack>)slots.get(furnace);
        items.set(0, new ItemStack(Items.COBBLESTONE, 8));
        assert CheckupMachine.furnace(furnace, null, registry).result().equals("unknown");
        assert CheckupMachine.furnace(furnace, recipe, registry).result().equals("fuel");
        furnace.setItem(2, new ItemStack(Items.STONE, 64));
        assert CheckupMachine.furnace(furnace, recipe, registry).result().equals("output");
        furnace.setItem(2, new ItemStack(Items.GLASS));
        assert CheckupMachine.furnace(furnace, recipe, registry).result().equals("output");
        var named = new ItemStack(Items.STONE);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("named"));
        furnace.setItem(2, named);
        assert CheckupMachine.furnace(furnace, recipe, registry).result().equals("output");
        furnace.setItem(2, new ItemStack(Items.STONE, 63));
        furnace.setItem(1, new ItemStack(Items.COAL));
        var ready = CheckupMachine.furnace(furnace, recipe, registry);
        assert ready.result().equals("ready") && ready.cost() == 1600 && ready.remaining() == 0;
        var encoded = ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, ready.evidence()).getOrThrow();
        var decoded = ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        assert decoded.getContents() instanceof TranslatableContents t
                && t.getKey().equals("craftai.command.checkup.furnace");
        furnace.setItem(1, ItemStack.EMPTY);
        var dataField = AbstractFurnaceBlockEntity.class.getDeclaredField("dataAccess");
        dataField.setAccessible(true);
        var counters = (ContainerData)dataField.get(furnace);
        counters.set(AbstractFurnaceBlockEntity.DATA_LIT_TIME, 1);
        assert CheckupMachine.furnace(furnace, recipe, registry).result().equals("ready");
        counters.set(AbstractFurnaceBlockEntity.DATA_LIT_TIME, 0);
        assert CheckupMachine.furnace(furnace, recipe, registry).result().equals("fuel");
        assert furnace.getItem(0).getCount() == 8 && furnace.getItem(2).getCount() == 63;

        var blast = new BlastFurnaceBlockEntity(BlockPos.ZERO, Blocks.BLAST_FURNACE.defaultBlockState());
        var smoker = new SmokerBlockEntity(BlockPos.ZERO, Blocks.SMOKER.defaultBlockState());
        for (var fast : new AbstractFurnaceBlockEntity[]{blast, smoker}) {
            fast.setItem(1, new ItemStack(Items.COAL));
            assert CheckupMachine.furnace(fast, null, registry).cost() == 800;
        }
        System.out.println("PASS checkup: command tree, native furnace slots, components, evidence codec and fuel counters");
    }
}
