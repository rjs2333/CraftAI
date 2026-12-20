package longlong.worksite;

import com.buuz135.industrial.recipe.LaserDrillFluidRecipe;
import com.mojang.serialization.JsonOps;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforge.fluids.crafting.SizedFluidIngredient;
import com.buuz135.industrial.recipe.LaserDrillRarity;
import com.buuz135.industrial.recipe.data.EntityData;
import java.util.Optional;

public final class NativeFluidLaserCodecCheck {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
        var ops = VanillaRegistries.createLookup().createSerializationContext(JsonOps.INSTANCE);
        var dim = net.minecraft.resources.ResourceKey.create(Registries.DIMENSION_TYPE, ResourceLocation.parse("minecraft:the_nether"));
        var ordered = List.of(new LaserDrillRarity(
                new LaserDrillRarity.BiomeRarity(List.of(), List.of()),
                new LaserDrillRarity.DimensionRarity(List.of(dim), List.of()), -64, 255, 3),
                new LaserDrillRarity(new LaserDrillRarity.BiomeRarity(List.of(), List.of()),
                        new LaserDrillRarity.DimensionRarity(List.of(), List.of()), 0, 42, 8));
        var entity = EntityData.of(EntityType.WITHER);
        var recipe = new LaserDrillFluidRecipe(SizedFluidIngredient.of(Fluids.LAVA, 40),
                Ingredient.of(Items.AMETHYST_SHARD), Optional.of(entity), ordered);
        var id = "fixture:fluid_laser";
        var actual = IndustrialFluidLaserApi.readNative(id, recipe, ops, 42);
        var listed = new IndustrialFluidLaserApi.IndustrialFluidLaserCondition(-64, 255, 3, List.of(), List.of(),
                List.of("minecraft:the_nether"), List.of());
        var fallback = new IndustrialFluidLaserApi.IndustrialFluidLaserCondition(0, 42, 8, List.of(), List.of(), List.of(), List.of());
        var expected = new IndustrialFluidLaserApi.IndustrialFluidLaserResult("effective_exact", id, "minecraft:lava", 40, "item",
                "minecraft:amethyst_shard", "type", "minecraft:wither", List.of(listed, fallback), 42);
        if (!actual.equals(expected)) throw new AssertionError(actual);
        var revised = new LaserDrillFluidRecipe(SizedFluidIngredient.of(Fluids.LAVA, 51),
                Ingredient.of(Items.BLAZE_ROD), Optional.empty(), ordered);
        var after = IndustrialFluidLaserApi.readNative(id, revised, ops, 57);
        if (!after.status().equals("effective_exact") || after.amount_mb() != 51 || after.tick() != 57
                || !after.lens().equals("minecraft:blaze_rod") || !after.entity_kind().equals("none")) {
            throw new AssertionError(after);
        }
        var customTag = SizedFluidIngredient.of(net.minecraft.tags.TagKey.create(Registries.FLUID,
                ResourceLocation.parse("minecraft:lava")), 40);
        var unsupported = new LaserDrillFluidRecipe(customTag, Ingredient.of(Items.AMETHYST_SHARD),
                Optional.empty(), ordered);
        if (!IndustrialFluidLaserApi.readNative(id, unsupported, ops, 58).status().equals("unsupported_recipe")) {
            throw new AssertionError("not one exact fluid");
        }
        var conditionalEntity = EntityData.builder().putBoolean("powered", true).build(
                net.minecraft.network.chat.Component.empty(), com.buuz135.industrial.recipe.data.EntityIngredient.of(EntityType.WITHER));
        var predicate = new LaserDrillFluidRecipe(SizedFluidIngredient.of(Fluids.LAVA, 10),
                Ingredient.of(Items.AMETHYST_SHARD), Optional.of(conditionalEntity), ordered);
        if (!IndustrialFluidLaserApi.readNative(id, predicate, ops, 59).status().equals("unsupported_recipe")) {
            throw new AssertionError("opaque entity condition exposed as proof");
        }
        System.out.println("PASS locked Industrial Foregoing native codec instances: positive, same-ID replacement, tagged output, entity predicate (no world)");
    }
}
