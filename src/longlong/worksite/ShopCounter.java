package longlong.worksite;

import java.lang.ref.WeakReference;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

/** An explicit, read-only grant for this chest instance, never for its replacement. */
final class ShopCounter {
    private final String dimension;
    private final BlockPos pos;
    private final WeakReference<ChestBlockEntity> original;

    private ShopCounter(ServerPlayer owner, ChestBlockEntity chest) {
        dimension = owner.serverLevel().dimension().location().toString();
        pos = chest.getBlockPos();
        original = new WeakReference<>(chest);
    }

    static boolean authorized(ServerPlayer owner) {
        var server = owner.serverLevel().getServer();
        return server.isSameThread() && !server.isDedicatedServer() && !server.isPublished()
                && server.isSingleplayerOwner(owner.getGameProfile())
                && server.getPlayerList().getPlayer(owner.getUUID()) == owner
                && owner.isAlive() && !owner.isSpectator()
                && WorkshopConfig.enabled(Feature.INVENTORY) && WorkshopConfig.enabled(Feature.LEARNING);
    }

    static ShopCounter aimed(ServerPlayer owner) {
        var pos = OrdinaryDeliveryApi.aimed(owner);
        var chest = pos == null ? null : readable(owner, pos);
        return chest == null ? null : new ShopCounter(owner, chest);
    }

    private static ChestBlockEntity readable(ServerPlayer owner, BlockPos pos) {
        var level = owner.serverLevel();
        if (!(OrdinaryDeliveryApi.chestAt(level, pos) instanceof ChestBlockEntity chest)
                || !level.mayInteract(owner, pos) || !Observer.LockMetadata.unlocked(chest)
                || ChestBlock.isChestBlockedAt(level, pos)) return null;
        return chest;
    }

    boolean inDimension(ServerPlayer owner) {
        return dimension.equals(owner.serverLevel().dimension().location().toString());
    }

    boolean owns(ServerPlayer owner, ChestBlockEntity chest) {
        return inDimension(owner) && owns(chest);
    }

    boolean owns(ChestBlockEntity chest) { return original.get() == chest; }

    int minimum(ServerPlayer owner, String id, int reserve) {
        var item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
        return Math.max(reserve, BaseOperations.reserve(owner, pos, item));
    }

    boolean near(BlockPos stop) { return pos.distSqr(stop) <= 16; }

    private ChestBlockEntity current(ServerPlayer owner) {
        var chest = original.get();
        return chest != null && !chest.isRemoved() && chest == readable(owner, pos) ? chest : null;
    }

    boolean available(ServerPlayer owner) { return current(owner) != null; }

    int stock(ServerPlayer owner, String item) {
        var chest = current(owner);
        if (chest == null) return -1;
        var sku = BuiltInRegistries.ITEM.get(ResourceLocation.parse(item)).getDefaultInstance();
        int count = 0;
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            var stack = chest.getItem(slot);
            if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, sku)) count += stack.getCount();
        }
        return count;
    }
}
