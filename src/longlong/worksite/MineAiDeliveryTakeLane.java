package longlong.worksite;

import com.dwinovo.numen.core.act.MenuOrigin;
import com.dwinovo.numen.core.tools.ContainerOps;
import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.permission.Action;
import com.dwinovo.numen.sdk.Authorization;
import com.dwinovo.numen.sdk.Pending;
import com.dwinovo.numen.sdk.ServerCall;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

/** One native approved TAKE from the already open exact enrichment chamber into the same companion's bag. */
final class MineAiDeliveryTakeLane {
    private static final String MENU = "mekanism.common.inventory.container.tile.MekanismTileContainer";
    private static final String MENU_SLOT = "mekanism.common.inventory.container.slot.InventoryContainerSlot";
    private static final String NATIVE_OUTPUT = "mekanism.common.inventory.slot.OutputInventorySlot";
    private static final String CHAMBER = "mekanism:enrichment_chamber";
    private static final int BAG_SLOTS = 36;
    private static final int MAX_PER_STEP = 64;

    private final NumenPlayer body;
    private final ServerPlayer owner;
    private final ServerLevel level;
    private final BlockEntity machine;
    private final BlockPos at;
    private final ItemStack sku;
    private final BooleanSupplier currentOrderLease;
    private final IntSupplier freshShortage;
    private boolean requested;
    private boolean issued;
    private volatile boolean retired;

    /** One instance per approved take step. Host retires it on cancel, revoke, or task/owner change. */
    MineAiDeliveryTakeLane(NumenPlayer body, ServerPlayer owner, BlockEntity expectedMachine, String exactItemId,
                          BooleanSupplier currentOrderLease, IntSupplier freshShortage) {
        if (body == null || owner == null || expectedMachine == null || !Policy.registryId(exactItemId)
                || currentOrderLease == null || freshShortage == null) throw new IllegalArgumentException("invalid_take_binding");
        var id = ResourceLocation.parse(exactItemId);
        var stack = new ItemStack(BuiltInRegistries.ITEM.get(id));
        if (stack.isEmpty() || !id.equals(BuiltInRegistries.ITEM.getKey(stack.getItem())))
            throw new IllegalArgumentException("unknown_take_item");
        this.body = body;
        this.owner = owner;
        this.level = body.serverLevel();
        this.machine = expectedMachine;
        this.at = expectedMachine.getBlockPos().immutable();
        this.sku = stack;
        this.currentOrderLease = currentOrderLease;
        this.freshShortage = freshShortage;
    }

    /** Only TAKEN carries exact counts. It is never evidence that this item was newly produced or delivered. */
    record TakeReceipt(String status, boolean issued, long tick, int quantity,
                       int outputBefore, int outputAfter, int bagBefore, int bagAfter) {}
    private record Source(AbstractContainerMenu menu, int containerId, Slot slot, int menuIndex, Object nativeSlot) {}
    private record Plan(Source source, Slot destination, int destinationIndex, int quantity) {}
    record Counts(int output, int destination, int bag) {}

    synchronized void retire() { retired = true; }

    Pending<TakeReceipt> takeFromCurrentMenu(ServerCall call, int upperBound) {
        if (call == null || call.isReplay() || call.her() != body || upperBound <= 0)
            return Pending.of(unavailable("unavailable", false));
        try {
            if (!active()) return Pending.of(unavailable("unavailable", false));
            if (requested) return Pending.of(unavailable("attempt_spent", issued));
            var source = source();
            if (source == null) return Pending.of(unavailable("unavailable", false));
            var plan = plan(source, upperBound);
            if (plan == null) return Pending.of(unavailable(noMoveReason(source), false));
            var action = exactTakeAction(plan);
            if (action == null) return Pending.of(unavailable("unavailable", false));
            // At most one real native request for this bound step, even if the consent is denied,
            // cancelled, expires, or the original callback is lost.
            requested = true;
            return call.authorize(List.of(action)).then(grant -> execute(grant, action, plan));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            fatalCause(failure);
            return Pending.of(unavailable("unavailable", false));
        }
    }

    private TakeReceipt execute(Authorization grant, Action action, Plan original) {
        try (grant) {
            if (issued || !active()) return unavailable("unavailable", issued);
            var source = source();
            if (!same(original.source(), source)) return unavailable("unavailable", false);
            // Reuse only the original bag slot. The entire exact remaining stack must
            // fit the earlier consent bound, the fresh shortage and that one slot.
            if (source.menu().slots.size() <= original.destinationIndex()
                    || source.menu().slots.get(original.destinationIndex()) != original.destination())
                return unavailable("unavailable", false);
            int n = limit(source, original.destination(), original.quantity(), freshShortage.getAsInt(), bagCount());
            if (n <= 0) return unavailable(noMoveReason(source), false);
            var finalPlan = new Plan(source, original.destination(), original.destinationIndex(), n);
            if (!action.equals(exactTakeAction(finalPlan))) return unavailable("unavailable", false);
            grant.verify(List.of(action));
            if (body.containerMenu != source.menu() || !source.menu().getCarried().isEmpty())
                return unavailable("unavailable", false);
            long tick = level.getGameTime();
            var before = counts(finalPlan);
            if (before == null || tick < 0 || n != before.output() || !issueIfStillBound())
                return unavailable("unavailable", false);
            // The same locked single-step implementation used by MineAI's native Transfer task.
            // Not a direct slot write, packet, synthetic click input, or unbound asynchronous transfer.
            new ContainerOps().step(move(finalPlan), body);
            if (!active() || level.getGameTime() != tick || !same(source, source())
                    || source.menu().slots.size() <= finalPlan.destinationIndex()
                    || source.menu().slots.get(finalPlan.destinationIndex()) != finalPlan.destination())
                return unavailable("take_unconfirmed", true);
            var after = counts(finalPlan);
            if (!consistent(n, before, after)) return unavailable("take_unconfirmed", true);
            return new TakeReceipt("taken", true, tick, n, before.output(), after.output(), before.bag(), after.bag());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            fatalCause(failure);
            return unavailable(issued ? "take_unconfirmed" : "unavailable", issued);
        }
    }

    private synchronized boolean issueIfStillBound() {
        if (retired || issued || !currentOrderLease.getAsBoolean()) return false;
        issued = true;
        return true;
    }

    /** Native owner and actual installed companion plus the host order/consent lease, every time. */
    private boolean active() {
        var game = level.getServer();
        return !retired && game.isSameThread() && !game.isDedicatedServer() && !game.isPublished()
                && currentOrderLease.getAsBoolean() && body.isAlive() && owner.isAlive()
                && body.serverLevel() == level && owner.serverLevel() == level && body.resolveOwnerPlayer() == owner
                && game.getPlayerList().getPlayer(owner.getUUID()) == owner && game.isSingleplayerOwner(owner.getGameProfile())
                && owner.getUUID().equals(body.getOwnerUuid()) && !machine.isRemoved() && machine.getLevel() == level
                && at.equals(machine.getBlockPos()) && body.canInteractWithBlock(at, 0.0)
                && level.mayInteract(body, at) && level.mayInteract(owner, at);
    }

    private Source source() throws ReflectiveOperationException {
        var menu = body.containerMenu;
        if (!active() || menu == null || menu == body.inventoryMenu || !menu.getClass().getName().equals(MENU)
                || !menu.getCarried().isEmpty() || !MenuOrigin.known(body) || !at.equals(MenuOrigin.block(body))) return null;
        // Same no-load, visible, exact native tile and owner/body ACL as the read-only observation bridge.
        var settings = Observer.authorized(body, WorkshopFeatures.Feature.COOPERATION);
        if (settings == null) return null;
        var nativeTarget = ProductionEvidenceApi.approvedNative(body, settings,
                new Policy.Cell(at.getX(), at.getY(), at.getZ()));
        if (!"observed".equals(nativeTarget.status()) || nativeTarget.tile() != machine || !menu.stillValid(body)) return null;
        var menuType = BuiltInRegistries.MENU.getKey(menu.getType());
        if (menuType == null || !CHAMBER.equals(menuType.toString())) return null;
        var contract = menu.getClass();
        if (contract.getMethod("getTileEntity").invoke(menu) != machine
                || contract.getMethod("getLevel").invoke(menu) != level
                || !body.getUUID().equals(contract.getMethod("getPlayerUUID").invoke(menu))) return null;
        var raw = machine.getClass().getMethod("getInventorySlots", Direction.class).invoke(machine, (Object)null);
        if (!(raw instanceof List<?> slots) || slots.size() != 3) return null;
        Object nativeOutput = null;
        for (var slot : slots) {
            if (slot != null && slot.getClass().getName().equals(NATIVE_OUTPUT)) {
                if (nativeOutput != null) return null;
                nativeOutput = slot;
            }
        }
        if (nativeOutput == null) return null;
        Source match = null;
        for (int i = 0; i < menu.slots.size(); i++) {
            var slot = menu.slots.get(i);
            if (slot.getClass().getName().equals(MENU_SLOT)
                    && slot.getClass().getMethod("getInventorySlot").invoke(slot) == nativeOutput) {
                if (match != null || slot.container == body.getInventory()) return null;
                match = new Source(menu, menu.containerId, slot, i, nativeOutput);
            }
        }
        return match;
    }

    private Plan plan(Source source, int cap) {
        var output = source.slot().getItem();
        if (!matches(output) || !source.slot().mayPickup(body)) return null;
        int shortage = freshShortage.getAsInt(), alreadyHeld = bagCount();
        for (int i = 0; i < source.menu().slots.size(); i++) {
            var destination = source.menu().slots.get(i);
            int take = limit(source, destination, cap, shortage, alreadyHeld);
            if (take > 0) return new Plan(source, destination, i, take);
        }
        return null;
    }

    private String noMoveReason(Source source) {
        return matches(source.slot().getItem()) ? "take_requires_whole_stack" : "nothing_to_take";
    }

    private int limit(Source source, Slot destination, int cap, int shortage, int alreadyHeld) {
        var output = source.slot().getItem();
        if (!matches(output) || !source.slot().mayPickup(body) || !bagSlot(destination) || !destination.mayPlace(output))
            return 0;
        int atDestination = exactCount(destination.getItem());
        if (atDestination < 0 || !exactBagBinding(destination, atDestination)) return 0;
        return wholeWithin(cap, shortage, alreadyHeld, output.getCount(),
                destination.getMaxStackSize(output) - atDestination);
    }

    private Action exactTakeAction(Plan plan) {
        var nativeAction = ContainerOps.taking(move(plan), body);
        var expected = Action.take(at, machine.getBlockState(), sku.getItem());
        return expected.equals(nativeAction) ? nativeAction : null;
    }

    private static ContainerOps.Move move(Plan plan) {
        // Deliberately use MineAI's whole-stack pickup/place path. Its counted drip path
        // would first lift the whole stack and attempt to put the surplus into the output-only slot.
        return new ContainerOps.Move(plan.source().menuIndex(), plan.destinationIndex(), null);
    }

    private Counts counts(Plan plan) {
        int source = exactCount(plan.source().slot().getItem()), slot = exactCount(plan.destination().getItem());
        return source < 0 || slot < 0 || !exactBagBinding(plan.destination(), slot) ? null : new Counts(source, slot, bagCount());
    }

    private boolean exactBagBinding(Slot slot, int count) {
        return bagSlot(slot) && count == exactCount(body.getInventory().getItem(slot.getContainerSlot()));
    }

    private boolean bagSlot(Slot slot) {
        return slot.container == body.getInventory() && slot.getContainerSlot() >= 0 && slot.getContainerSlot() < BAG_SLOTS;
    }

    private int bagCount() {
        int result = 0;
        for (int i = 0; i < BAG_SLOTS; i++) {
            var stack = body.getInventory().getItem(i);
            if (matches(stack)) {
                if (stack.getCount() <= 0 || stack.getCount() > MAX_PER_STEP) return -1;
                result += stack.getCount();
            }
        }
        return result;
    }

    private int exactCount(ItemStack stack) {
        return stack.isEmpty() ? 0 : matches(stack) && stack.getCount() <= MAX_PER_STEP ? stack.getCount() : -1;
    }
    private boolean matches(ItemStack stack) { return !stack.isEmpty() && ItemStack.isSameItemSameComponents(sku, stack); }

    static int wholeWithin(int cap, int shortage, int alreadyHeld, int source, int room) {
        return cap > 0 && shortage > alreadyHeld && alreadyHeld >= 0 && source > 0 && source <= MAX_PER_STEP
                && source <= cap && source <= shortage-alreadyHeld && source <= room ? source : 0;
    }

    static boolean consistent(int n, Counts before, Counts after) {
        return n > 0 && n <= MAX_PER_STEP && before != null && after != null
                && before.output() >= n && after.output() >= 0 && before.destination() >= 0 && before.bag() >= before.destination()
                && after.bag() >= after.destination() && (long)before.output()-after.output() == n
                && (long)after.destination()-before.destination() == n && (long)after.bag()-before.bag() == n;
    }

    private static boolean same(Source first, Source second) {
        return second != null && first.menu() == second.menu() && first.containerId() == second.containerId()
                && first.slot() == second.slot() && first.menuIndex() == second.menuIndex()
                && first.nativeSlot() == second.nativeSlot();
    }

    private static TakeReceipt unavailable(String reason, boolean issued) {
        return new TakeReceipt(reason, issued, -1, 0, -1, -1, -1, -1);
    }

    private static void fatalCause(Throwable failure) {
        if (failure instanceof InvocationTargetException invoked && invoked.getCause() instanceof Error error
                && !(error instanceof LinkageError)) throw error;
    }
}
