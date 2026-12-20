package longlong.worksite;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.util.List;
import java.util.Map;
import net.neoforged.fml.loading.LoadingModList;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.Enchantments;

/** Native .267 component codec test: bootstraps registries, not a client, server, or world. */
public final class NativeAlloyCodecCheck {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
        var registries = VanillaRegistries.createLookup();
        var ops = registries.createSerializationContext(JsonOps.INSTANCE);
        var constant = AtmAlloyApi.class.getDeclaredField("SIGNATURE");
        constant.setAccessible(true);
        var signature = JsonParser.parseString((String) constant.get(null)).getAsJsonObject();
        // No modloader or Allthemodium in this process; only the item ID is substituted.
        signature.addProperty("id", "minecraft:netherite_block");
        var old = signature.deepCopy();
        var components = old.getAsJsonObject("components");
        components.add("minecraft:custom_name", JsonParser.parseString(components.get("minecraft:custom_name").getAsString()));
        if (ItemStack.SINGLE_ITEM_CODEC.parse(ops, old).result().isPresent()) {
            throw new AssertionError("stock_object_name_should_not_decode");
        }
        var decoded = ItemStack.SINGLE_ITEM_CODEC.parse(ops, signature).getOrThrow();
        var unbreaking = registries.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.UNBREAKING);
        var description = Component.empty().append(Component.literal("Awakened Unobtainium-Vibranium Alloy Block")
                .withStyle(Style.EMPTY.withItalic(false)));
        var nativeEnchantments = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        nativeEnchantments.set(unbreaking, 1);
        var expected = new ItemStack(Items.NETHERITE_BLOCK);
        expected.set(DataComponents.CUSTOM_NAME, description);
        expected.set(DataComponents.ENCHANTMENTS, nativeEnchantments.toImmutable());
        if (!ItemStack.isSameItemSameComponents(decoded, expected)) throw new AssertionError("native_signature_identity");
        var plain = new ItemStack(Items.NETHERITE_BLOCK, 7);
        var nameOnly = expected.copyWithCount(2);
        nameOnly.remove(DataComponents.ENCHANTMENTS);
        var enchantOnly = expected.copyWithCount(3);
        enchantOnly.remove(DataComponents.CUSTOM_NAME);
        var withLore = expected.copyWithCount(4);
        withLore.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("separate control"))));
        for (var negative : List.of(plain, nameOnly, enchantOnly, withLore)) {
            if (ItemStack.isSameItemSameComponents(decoded, negative)) throw new AssertionError("matched_negative_components");
        }
        var counts = AtmAlloyApi.group(List.of(plain, expected, nameOnly, enchantOnly, withLore, new ItemStack(Items.COBBLESTONE, 32)),
                s -> s.is(Items.NETHERITE_BLOCK), ItemStack::isSameItemSameComponents, ItemStack::getCount,
                new ItemStack(Items.NETHERITE_BLOCK), decoded);
        if (!counts.equals(new AtmAlloyApi.Counts(7, 1, 9))) throw new AssertionError("native_counts_differ");
        System.out.println("PASS native .267 ItemStack codec, old object rejection, exact components and four distinct controls (vanilla stand-in item)");
    }
}
