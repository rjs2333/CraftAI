package longlong.worksite;

import java.lang.reflect.InvocationTargetException;
import java.util.List;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

/** A momentary reading of the owner's targeted controller, never a production receipt. */
public final class StarAltarMachine {
    private static final String MI = "aztech.modern_industrialization.";
    private static final Observation UNKNOWN = new Observation(false, false, "", -1, -1, -1);

    private StarAltarMachine() {}

    public record Observation(boolean known, boolean inProgress, String route,
                              long usedEnergy, long recipeEnergy, long outputStars) {}

    public static Observation aimed(ServerPlayer p) {
        if (p == null || !ShopCounter.authorized(p) || !WorkshopConfig.enabled(Feature.MACHINES)
                || !WorkshopConfig.enabled(Feature.RECIPES)) return UNKNOWN;
        try {
            var version = RunicAltarApi.version();
            if (version == RunicAltarApi.Version.MISSING || version == RunicAltarApi.Version.UNSUPPORTED) return UNKNOWN;
            var controller = target(p);
            if (controller == null) return UNKNOWN;
            var loader = controller.getClass().getClassLoader();
            var machine = Class.forName(MI + "machines.blockentities.multiblocks.ElectricCraftingMultiblockBlockEntity",
                    false, loader);
            if (!machine.isInstance(controller) || !p.getUUID().equals(machine.getMethod("getOwnerUuid").invoke(controller))
                    || !(Boolean) machine.getMethod("isShapeValid").invoke(controller)) return UNKNOWN;
            var inventory = machine.getMethod("getMultiblockInventoryComponent").invoke(controller);
            long stars = outputStars(inventory, loader);
            var crafter = machine.getMethod("getCrafterComponent").invoke(controller);
            var component = Class.forName(MI + "machines.components.CrafterComponent", false, loader);
            if (!component.isInstance(crafter)) return UNKNOWN;
            if (!(Boolean) component.getMethod("hasActiveRecipe").invoke(crafter)) return idle(stars);

            // Only the public, server-side crafter component is serialized, in memory. MI can retain
            // an active recipe after resetting its usedEnergy to zero, even after the output was taken.
            var data = new CompoundTag();
            var level = p.serverLevel();
            component.getMethod("writeNbt", CompoundTag.class, HolderLookup.Provider.class)
                    .invoke(crafter, data, level.registryAccess());
            if (!data.contains("usedEnergy", Tag.TAG_LONG) || !data.contains("recipeEnergy", Tag.TAG_LONG)) return UNKNOWN;
            var id = ResourceLocation.tryParse(data.getString("activeRecipe"));
            var holder = id == null ? null : level.getRecipeManager().byKey(id).orElse(null);
            if (holder == null) return UNKNOWN;
            var recipe = holder.value();
            if (!StarAltar.producesStar(level, recipe)) return idle(stars);
            long total = (Long) recipe.getClass().getMethod("getTotalEu").invoke(recipe);
            return progress(id.toString(), data.getLong("usedEnergy"), data.getLong("recipeEnergy"), total, stars);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (e instanceof InvocationTargetException wrapped && wrapped.getCause() instanceof Error error
                    && !(error instanceof LinkageError)) throw error;
            return UNKNOWN;
        }
    }

    private static BlockEntity target(ServerPlayer p) {
        var level = p.serverLevel();
        var eye = BlockPos.containing(p.getEyePosition());
        // Both existing crosshair helpers are capped at six blocks. Do not trace into unloaded chunks.
        for (int x = (eye.getX() - 6) >> 4; x <= (eye.getX() + 6) >> 4; x++) {
            for (int z = (eye.getZ() - 6) >> 4; z <= (eye.getZ() + 6) >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) return null;
            }
        }
        var pos = OrdinaryDeliveryApi.aimed(p);
        if (pos == null || !p.canInteractWithBlock(pos, 0) || !p.mayInteract(level, pos)
                || !level.getWorldBorder().isWithinBounds(pos) || Crew.aimed(p) != null) return null;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return null;
        var state = chunk.getBlockState(pos);
        if (!RunicAltarApi.ALTAR.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString())) return null;
        var tile = chunk.getBlockEntities().get(pos);
        return tile != null && !tile.isRemoved() && tile.getLevel() == level && pos.equals(tile.getBlockPos())
                && tile.getBlockState() == state ? tile : null;
    }

    private static long outputStars(Object inventory, ClassLoader loader) throws ReflectiveOperationException {
        var access = Class.forName(MI + "api.machine.component.InventoryAccess", false, loader);
        var item = Class.forName(MI + "api.machine.component.ItemAccess", false, loader);
        var toStack = item.getMethod("toStack");
        long stars = 0;
        for (Object slot : (List<?>) access.getMethod("getItemOutputs").invoke(inventory)) {
            var stack = (ItemStack) toStack.invoke(slot);
            if (StarAltar.isStar(stack)) stars += stack.getCount();
        }
        return stars;
    }

    static Observation progress(String route, long used, long energy, long currentTotal, long stars) {
        if (energy <= 0 || energy != currentTotal || used < 0 || used >= energy) return UNKNOWN;
        return used == 0 ? idle(stars) : new Observation(true, true, route, used, energy, stars);
    }

    private static Observation idle(long stars) {
        return new Observation(true, false, "", 0, 0, stars);
    }
}
