package longlong.worksite;

import com.dwinovo.numen.core.act.MenuOrigin;
import com.dwinovo.numen.core.tools.ContainerOps;
import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.permission.Action;
import com.dwinovo.numen.sdk.Pending;
import com.dwinovo.numen.sdk.ServerCall;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;
import static longlong.worksite.ProductionEvidenceApi.ProductionReading;

/** One approved ordinary iron-dust batch in the native, already-open enriching menu. */
final class MineAiDeliveryFeedLane {
    private static final String MACHINE = "mekanism.common.tile.machine.TileEntityEnrichmentChamber";
    private static final String MENU = "mekanism.common.inventory.container.tile.MekanismTileContainer";
    private static final String SLOT = "mekanism.common.inventory.container.slot.InventoryContainerSlot";
    private static final String INPUT = "mekanism.common.inventory.slot.InputInventorySlot";
    private static final String RECIPE = "mekanism.api.recipes.basic.BasicEnrichingRecipe";
    private final NumenPlayer body;
    private final ServerPlayer owner;
    private final ServerLevel level;
    private final BlockEntity machine;
    private final ItemStack input;
    private final ItemStack output;
    private final int targetTotal;
    private final BooleanSupplier permit;
    private final Supplier<ProductionReading> evidence;
    private boolean requested;
    private boolean spent;

    record FeedReceipt(String status, boolean issued, long tick, int quantity,
                       int inputBefore, int inputAfter, int bagBefore, int bagAfter) {}
    private record Plan(int source, int destination, int consume) {}

    MineAiDeliveryFeedLane(NumenPlayer body, ServerPlayer owner, BlockEntity machine, String approvedInput,
                           String approvedOutput, int targetTotal, BooleanSupplier permit,
                           Supplier<ProductionReading> evidence) {
        if (body == null || owner == null || machine == null || permit == null || evidence == null
                || targetTotal <= 0 || targetTotal > 36_000_000
                || !("minecraft:iron_ore".equals(approvedInput) || "minecraft:raw_iron".equals(approvedInput))
                || !"mekanism:dust_iron".equals(approvedOutput))
            throw new IllegalArgumentException("unsupported feed lane");
        this.body = body;
        this.owner = owner;
        this.level = body.serverLevel();
        this.machine = machine;
        this.input = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(approvedInput)));
        this.output = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(approvedOutput)));
        if (input.isEmpty() || output.isEmpty()) throw new IllegalArgumentException("unknown feed item");
        this.targetTotal = targetTotal;
        this.permit = permit;
        this.evidence = evidence;
    }

    Pending<FeedReceipt> feedFromCurrentMenu(ServerCall call) {
        if (call == null || call.isReplay() || call.her() != body || !current()) return Pending.of(denied("unavailable"));
        if (requested) return Pending.of(denied("attempt_spent"));
        var menu = menu();
        if (menu == null || plan(menu) == null) return Pending.of(denied("not_ready_to_feed"));
        var actions = List.of(action());
        requested = true;
        return call.authorize(actions).then(auth -> {
            try (auth) {
                if (spent || !current() || menu() != menu) return denied("unavailable");
                auth.verify(actions);
                var plan = plan(menu); // Current live recipe, slots, power and shortage, never the prior estimate.
                if (plan == null || !current() || menu() != menu) return denied("not_ready_to_feed");
                var source = menu.getSlot(plan.source);
                var dest = menu.getSlot(plan.destination);
                int bagBefore = source.getItem().getCount();
                long tick = level.getGameTime();
                spent = true;
                new ContainerOps().step(new ContainerOps.Move(plan.source, plan.destination, plan.consume), body);
                if (!current() || menu() != menu || level.getGameTime() != tick) return uncertain();
                int bagAfter = source.getItem().getCount();
                var placed = dest.getItem();
                if (!same(input, placed) || placed.getCount() != plan.consume || bagBefore - bagAfter != plan.consume)
                    return uncertain();
                return new FeedReceipt("fed", true, tick, plan.consume, 0, placed.getCount(), bagBefore, bagAfter);
            }
        });
    }

    private boolean current() {
        var game = level.getServer();
        var at = machine.getBlockPos();
        if (!game.isSameThread() || game.isDedicatedServer() || game.isPublished() || !permit.getAsBoolean()
                || !body.isAlive() || !owner.isAlive() || body.serverLevel() != level || owner.serverLevel() != level
                || body.resolveOwnerPlayer() != owner || !owner.getUUID().equals(body.getOwnerUuid())
                || game.getPlayerList().getPlayer(owner.getUUID()) != owner || !game.isSingleplayerOwner(owner.getGameProfile())
                || !level.mayInteract(owner, at) || !level.mayInteract(body, at) || !body.canInteractWithBlock(at, 0.0)
                || machine.isRemoved() || machine.getLevel() != level || !machine.getClass().getName().equals(MACHINE)
                || !supportedMekanism())
            return false;
        var chunk = level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4);
        return chunk != null && chunk.getBlockEntities().get(at) == machine;
    }

    private static boolean supportedMekanism() {
        var mod = ModList.get().getModContainerById("mekanism");
        if (mod.isEmpty()) return false;
        try {
            var version = IModInfo.class.getMethod("getVersion").invoke(mod.get().getModInfo());
            return version != null && "10.7.19".equals(version.toString());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    private AbstractContainerMenu menu() {
        var menu = body.containerMenu;
        if (!menu.getClass().getName().equals(MENU) || !menu.stillValid(body) || !menu.getCarried().isEmpty()
                || !MenuOrigin.known(body) || !machine.getBlockPos().equals(MenuOrigin.block(body))) return null;
        try {
            return menu.getClass().getMethod("getTileEntity").invoke(menu) == machine ? menu : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    private Action action() { return Action.useBlock(machine.getBlockPos(), machine.getBlockState()); }

    private Plan plan(AbstractContainerMenu menu) {
        var sample = evidence.get(); // Trusted reader also checks exact station native UUID permissions.
        if (sample == null || sample.tick() != level.getGameTime() || !level.dimension().location().toString().equals(sample.dimension())
                || !"observed".equals(sample.delivery_status()) || !"observed".equals(sample.machine_status())
                || !BuiltInRegistries.ITEM.getKey(output.getItem()).toString().equals(sample.item())
                || !canPlan(sample.delivery_quantity(), targetTotal, sample.input().quantity(), sample.output().quantity(),
                    sample.progress_ticks(), sample.energy(), sample.energy_per_tick(),
                    "not_reported".equals(sample.native_input_warning()) && "not_reported".equals(sample.native_output_warning())))
            return null;
        try {
            int to = inputSlot(menu);
            if (to < 0 || !menu.getSlot(to).getItem().isEmpty()) return null;
            long deficit = targetTotal - sample.delivery_quantity();
            for (int i = 0; i < 36; i++) {
                var owned = body.getInventory().getItem(i);
                if (same(output, owned)) deficit -= owned.getCount();
            }
            if (deficit <= 0) return null; // Put what is already available before arranging more.

            for (int from = 0; from < menu.slots.size(); from++) {
                var source = menu.getSlot(from);
                if (source.container != body.getInventory() || source.getContainerSlot() >= 36 || !source.mayPickup(body)
                        || !same(input, source.getItem()) || !source.mayPlace(source.getItem())) continue;
                var stack = source.getItem();
                int n = exactBatch(stack, deficit);
                var dest = menu.getSlot(to);
                if (n > 0 && n <= stack.getCount() && n <= dest.getMaxStackSize(stack) && dest.mayPlace(stack))
                    return new Plan(from, to, n);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
        return null;
    }

    private int inputSlot(AbstractContainerMenu menu) throws ReflectiveOperationException {
        var loader = machine.getClass().getClassLoader();
        var nativeInput = Class.forName(INPUT, false, loader);
        var wrapper = Class.forName(SLOT, false, loader);
        var unwrap = wrapper.getMethod("getInventorySlot");
        var nativeSlots = (List<?>) machine.getClass().getMethod("getInventorySlots", Direction.class).invoke(machine, (Object) null);
        var candidates = nativeSlots.stream().filter(nativeInput::isInstance).toList();
        if (candidates.size() != 1) return -1;
        int result = -1;
        for (int i = 0; i < menu.slots.size(); i++) {
            var slot = menu.getSlot(i);
            if (wrapper.isInstance(slot) && unwrap.invoke(slot) == candidates.getFirst()) {
                if (result >= 0) return -1;
                result = i;
            }
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private int exactBatch(ItemStack current, long shortage) throws ReflectiveOperationException {
        var loader = machine.getClass().getClassLoader();
        var recipeKind = Class.forName("mekanism.common.recipe.MekanismRecipeType", false, loader)
                .getField("ENRICHING").get(null);
        var type = (RecipeType<Recipe<SingleRecipeInput>>) recipeKind.getClass().getMethod("getRecipeType").invoke(recipeKind);
        var recipes = level.getRecipeManager();
        var matches = recipes.getRecipesFor(type, new SingleRecipeInput(current.copy()), level);
        if (matches.size() != 1) return -1;
        var holder = matches.getFirst();
        var resolved = recipes.byKey(holder.id()).orElse(null);
        var recipe = holder.value();
        if (resolved == null || resolved.value() != recipe || !recipe.getClass().getName().equals(RECIPE)) return -1;
        var result = (ItemStack) recipe.getClass().getMethod("getOutput", ItemStack.class).invoke(recipe, current.copy());
        var ingredient = recipe.getClass().getMethod("getInput").invoke(recipe);
        long n = (long) ingredient.getClass().getMethod("getNeededAmount", ItemStack.class).invoke(ingredient, current.copy());
        return same(output, result) && result.getCount() > 0 && result.getCount() <= shortage
                && n > 0 && n <= Integer.MAX_VALUE ? (int) n : -1;
    }

    static boolean canPlan(long stock, int target, int in, int out, int progress, long energy, long rate, boolean noWarnings) {
        return stock >= 0 && stock < target && in == 0 && out == 0 && progress == 0
                && rate > 0 && energy >= rate && noWarnings;
    }

    private static boolean same(ItemStack a, ItemStack b) {
        return !a.isEmpty() && !b.isEmpty() && ItemStack.isSameItemSameComponents(a, b);
    }

    private static FeedReceipt denied(String reason) { return new FeedReceipt(reason, false, -1, 0, -1, -1, -1, -1); }
    private static FeedReceipt uncertain() { return new FeedReceipt("feed_unconfirmed", true, -1, -1, -1, -1, -1, -1); }
}
