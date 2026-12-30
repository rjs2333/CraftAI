package longlong.worksite;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.ToIntFunction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import static longlong.worksite.PantryRecipes.Key;

/** A one-shot read. No container reference or position is kept by the plan. */
record PantryStock(Map<Key, Integer> available, Map<Key, Integer> reserved) {
    static PantryStock bag(ServerPlayer owner) {
        return count(owner.getInventory().items, null, 0, item -> 0);
    }

    static PantryStock chest(ServerPlayer owner) {
        var level = owner.serverLevel();
        // Don't let the outline ray step into an unloaded chunk, even at a chunk boundary.
        var start = owner.getEyePosition();
        var end = start.add(owner.getViewVector(1).scale(Math.min(6, owner.blockInteractionRange())));
        int minX = ((int)Math.floor(Math.min(start.x, end.x)) - 1) >> 4;
        int maxX = ((int)Math.floor(Math.max(start.x, end.x)) + 1) >> 4;
        int minZ = ((int)Math.floor(Math.min(start.z, end.z)) - 1) >> 4;
        int maxZ = ((int)Math.floor(Math.max(start.z, end.z)) + 1) >> 4;
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++)
            if (level.getChunkSource().getChunkNow(x, z) == null) return null;
        var pos = OrdinaryDeliveryApi.aimed(owner);
        if (!(BaseOperations.box(level, owner, pos, null) instanceof ChestBlockEntity chest)) return null;
        var shop = ShopBook.existing(owner);
        Key sku = null;
        int floor = 0;
        if (shop != null && shop.counter() != null && shop.counter().owns(owner, chest)) {
            var item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(shop.itemId()));
            sku = new Key(item.getDefaultInstance());
            floor = shop.reserve();
        }
        var stacks = new ArrayList<ItemStack>();
        for (int slot = 0; slot < chest.getContainerSize(); slot++) stacks.add(chest.getItem(slot));
        return count(stacks, sku, floor, item -> BaseOperations.reserve(owner, pos, item));
    }

    static PantryStock count(Iterable<ItemStack> stacks, Key sku, int shopFloor, ToIntFunction<Item> baseFloor) {
        var available = new LinkedHashMap<Key, Integer>();
        var reserved = new LinkedHashMap<Key, Integer>();
        for (var stack : stacks) {
            if (!stack.isEmpty()) available.merge(new Key(stack), stack.getCount(), Math::addExact);
        }
        available.replaceAll((key, count) -> {
            int shop = key.equals(sku) ? shopFloor : 0;
            int base = key.stack().getComponentsPatch().isEmpty() ? baseFloor.applyAsInt(key.stack().getItem()) : 0;
            int keep = Math.min(count, Math.max(shop, base));
            if (keep > 0) reserved.put(key, keep);
            return count - keep;
        });
        available.values().removeIf(n -> n == 0);
        return new PantryStock(available, reserved);
    }
}
