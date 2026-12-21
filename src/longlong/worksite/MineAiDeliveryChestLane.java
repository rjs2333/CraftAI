package longlong.worksite;

import com.dwinovo.numen.core.act.MenuOrigin;
import com.dwinovo.numen.core.tools.ContainerOps;
import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.permission.Action;
import com.dwinovo.numen.sdk.Authorization;
import com.dwinovo.numen.sdk.Pending;
import com.dwinovo.numen.sdk.ServerCall;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import longlong.learning.DeliveryHandoff.Phase;
import longlong.learning.DeliveryHandoff.Scope;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import static longlong.worksite.DeliveryOrderService.*;

/**
 * First native lane: a known vanilla single chest/barrel already opened by the companion.
 * Package-private; only a trusted host may bind a real owner permit. No listener or API grants it here.
 */
final class MineAiDeliveryChestLane implements Lane {
    private final ServerLevel level;
    private final ServerPlayer owner;
    private final NumenPlayer body;
    private final BlockEntity chest;
    private final BlockEntity machine;
    private final BlockPos machineAt;
    private final Container slots;
    private final BlockPos at;
    private final ItemStack sku;
    private final Order order;
    private final ProductionEvidenceApi.ProductionTarget target;
    private final BooleanSupplier lease;
    private final DeliveryOrderService service;
    private final Policy.Cell exhibit;
    private final boolean chestOnly;

    private volatile boolean retired;
    private ChestMenu authorizedMenu;
    private Authorization authorization;
    private final Set<String> requestedPut = new HashSet<>();
    private MineAiDeliveryFeedLane feed;
    private MineAiDeliveryTakeLane takeInherited;
    private MineAiDeliveryTakeLane takeFresh;
    private boolean fed;
    private boolean machineNeedsReadback;

    MineAiDeliveryChestLane(NumenPlayer body, ServerPlayer owner, BlockEntity chest, BlockEntity machine, Order order,
                            Scope scope, ProductionEvidenceApi.ProductionTarget target, BooleanSupplier lease) {
        this(body,owner,chest,machine,order,scope,target,lease,null);
    }

    MineAiDeliveryChestLane(NumenPlayer body, ServerPlayer owner, BlockEntity chest, BlockEntity machine, Order order,
                            Scope scope, ProductionEvidenceApi.ProductionTarget target, BooleanSupplier lease,
                            Policy.Cell exhibit) {
        this(body,owner,chest,machine,order,scope,target,lease,exhibit,false);
    }

    static MineAiDeliveryChestLane ordinary(NumenPlayer body, ServerPlayer owner, BlockEntity chest, Order order,
                                          Scope scope, BooleanSupplier lease) {
        return new MineAiDeliveryChestLane(body,owner,chest,null,order,scope,null,lease,null,true);
    }

    private MineAiDeliveryChestLane(NumenPlayer body, ServerPlayer owner, BlockEntity chest, BlockEntity machine, Order order,
                                    Scope scope, ProductionEvidenceApi.ProductionTarget target, BooleanSupplier lease,
                                    Policy.Cell exhibit, boolean chestOnly) {
        if (!(chest instanceof ChestBlockEntity || chest instanceof BarrelBlockEntity) || order == null
                || body == null || owner == null || lease == null || scope == null
                || !body.getUUID().toString().equals(scope.companion())
                || !body.serverLevel().dimension().location().toString().equals(scope.dimension())
                || (!chestOnly && (machine == null || target == null || target.cx() != order.box().x()
                    || target.cy() != order.box().y() || target.cz() != order.box().z()
                    || !order.itemId().equals(target.item()))))
            throw new IllegalArgumentException("invalid native delivery binding");
        this.body = body;
        this.owner = owner;
        this.chest = chest;
        this.machine = machine;
        this.chestOnly=chestOnly;
        this.machineAt = chestOnly ? null : new BlockPos(target.mx(), target.my(), target.mz());
        this.slots = (Container) chest;
        this.at = new BlockPos(order.box().x(), order.box().y(), order.box().z());
        this.level = body.serverLevel();
        var location = net.minecraft.resources.ResourceLocation.tryParse(order.itemId());
        this.sku = location == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(location));
        if (sku.isEmpty() || !BuiltInRegistries.ITEM.getKey(sku.getItem()).toString().equals(order.itemId()))
            throw new IllegalArgumentException("unknown native item");
        this.order = order;
        this.target = target;
        this.lease = lease;
        this.exhibit = exhibit;
        this.service = new DeliveryOrderService(order, scope, this);
    }

    boolean boundTo(NumenPlayer candidate) { return body == candidate; }
    void retire() {
        retired = true;
        if (takeInherited != null) takeInherited.retire();
        if (takeFresh != null) takeFresh.retire();
    }

    boolean configureFeed(String exactInput) {
        if (chestOnly || feed != null || !current() || exactInput == null) return false;
        try {
            feed = new MineAiDeliveryFeedLane(body, owner, machine, exactInput, order.itemId(),
                    order.target(), this::machineActionAllowed, this::freshProduction);
            return true;
        } catch (IllegalArgumentException unavailable) {
            return false;
        }
    }

    private boolean machineActionAllowed() {
        return !machineNeedsReadback && current() && service.canContinue(order);
    }

    private int freshShortage() {
        var frame = read();
        return frame == null || !machineActionAllowed() ? -1 : Math.max(0, order.target() - frame.stock());
    }

    Pending<MineAiDeliveryTakeLane.TakeReceipt> takeFromCurrentMenu(ServerCall call, Order requested) {
        var status = service.status(requested);
        if (chestOnly || !order.equals(requested) || !machineActionAllowed() || status.quantity() == null || status.remaining() <= 0)
            return Pending.of(new MineAiDeliveryTakeLane.TakeReceipt("unavailable", false, -1, 0, -1, -1, -1, -1));
        if (takeInherited == null)
            takeInherited = new MineAiDeliveryTakeLane(body, owner, machine, order.itemId(),
                    this::machineActionAllowed, this::freshShortage);
        if (fed && takeFresh == null)
            takeFresh = new MineAiDeliveryTakeLane(body, owner, machine, order.itemId(),
                    this::machineActionAllowed, this::freshShortage);
        var lane = fed ? takeFresh : takeInherited;
        return lane.takeFromCurrentMenu(call, status.remaining()).then(receipt -> {
            if ("take_unconfirmed".equals(receipt.status())) machineNeedsReadback = true;
            return receipt;
        });
    }

    Pending<MineAiDeliveryFeedLane.FeedReceipt> feedFromCurrentMenu(ServerCall call, Order requested) {
        var status = service.status(requested);
        if (!order.equals(requested) || feed == null || !machineActionAllowed() || status.quantity() == null || status.remaining() <= 0)
            return Pending.of(new MineAiDeliveryFeedLane.FeedReceipt("unavailable", false, -1, 0, -1, -1, -1, -1));
        return feed.feedFromCurrentMenu(call).then(receipt -> {
            if ("fed".equals(receipt.status())) fed = true;
            else if ("feed_unconfirmed".equals(receipt.status())) machineNeedsReadback = true;
            return receipt;
        });
    }

    Receipt submit(Order requested) { return service.submit(requested); }
    Receipt status(Order requested) { return service.status(requested); }

    /**
     * Consent and actual native move come from the same SDK invocation. The open menu is captured
     * before the consent wait and must still be the exact same live instance afterwards.
     */
    Pending<Receipt> deliverFromCurrentMenu(ServerCall call, Order requested, String actionId) {
        if (call == null || call.isReplay() || call.her() != body || !order.equals(requested) || !current())
            return Pending.of(new Receipt(order.id(), "unavailable", null, null, null, null, null, ""));
        if (!service.canAdvance(requested, actionId)) return Pending.of(status(requested));
        var menu = menu();
        if (menu == null || requestedPut.size() >= 16 || !requestedPut.add(actionId)) return Pending.of(status(requested));
        var action = List.of(chestAction());
        return call.authorize(action).then(grant -> {
            try (grant) {
                if (!current() || menu() != menu) return status(requested);
                grant.verify(action);
                authorization = grant;
                authorizedMenu = menu;
                return service.advance(requested, actionId);
            } finally {
                authorization = null;
                authorizedMenu = null;
            }
        });
    }

    @Override public boolean current() {
        var game = level.getServer();
        if (retired || !game.isSameThread() || game.isDedicatedServer() || game.isPublished()
                || !lease.getAsBoolean() || !body.isAlive() || !owner.isAlive() || body.serverLevel() != level
                || owner.serverLevel() != level || body.resolveOwnerPlayer() != owner
                || game.getPlayerList().getPlayer(owner.getUUID()) != owner
                || !game.isSingleplayerOwner(owner.getGameProfile())
                || !owner.getUUID().equals(body.getOwnerUuid())
                || !level.mayInteract(owner, at) || !level.mayInteract(body, at)) return false;
        var chunk = level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4);
        if (chunk == null || chest.isRemoved() || chest.getLevel() != level || chunk.getBlockEntities().get(at) != chest
                || slots.getContainerSize() != 27 || !chest.getBlockPos().equals(at)) return false;
        if (chestOnly) {
            if (chest instanceof net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity random
                    && random.getLootTable() != null) return false;
        } else {
            var machineChunk = level.getChunkSource().getChunkNow(machineAt.getX() >> 4, machineAt.getZ() >> 4);
            if (machineChunk == null || machine.isRemoved() || machine.getLevel() != level
                    || !machine.getBlockPos().equals(machineAt) || machineChunk.getBlockEntities().get(machineAt) != machine)
                return false;
        }
        var state = chest.getBlockState();
        return !(chest instanceof ChestBlockEntity)
                || (state.hasProperty(ChestBlock.TYPE) && state.getValue(ChestBlock.TYPE) == ChestType.SINGLE);
    }

    private ChestMenu menu() {
        if (!(body.containerMenu instanceof ChestMenu current) || current.getClass() != ChestMenu.class
                || current.getContainer() != slots || current.getRowCount() != 3
                || !current.stillValid(body) || !current.getCarried().isEmpty()
                || !MenuOrigin.known(body) || !at.equals(MenuOrigin.block(body))) return null;
        return current;
    }

    private Action chestAction() { return Action.useBlock(at, chest.getBlockState()); }

    private ProductionEvidenceApi.ProductionReading freshProduction() {
        if (!current()) return null;
        var actual = ProductionEvidenceApi.observeAuthorized(body, target);
        if (!"observed".equals(actual.delivery_status()) || actual.tick() != level.getGameTime()
                || !order.itemId().equals(actual.item())
                || !level.dimension().location().toString().equals(actual.dimension())) return null;
        // Observer has already approved and read this exact case. Check the default
        // components independently rather than treating registry-ID matches as exact.
        int stock = 0;
        for (int i = 0; i < slots.getContainerSize(); i++) {
            var stack = slots.getItem(i);
            if (matches(stack)) stock += stack.getCount();
        }
        return new ProductionEvidenceApi.ProductionReading(actual.status(), actual.dimension(), actual.tick(),
                actual.item(), actual.delivery_status(), stock, actual.machine_status(), actual.block(),
                actual.input(), actual.output(), actual.progress_ticks(), actual.required_ticks(), actual.batch_state(),
                actual.native_output_warning(), actual.native_input_warning(), actual.energy(), actual.energy_per_tick());
    }

    @Override public Frame read() {
        if (chestOnly) return !current() ? null : new Frame(level.getGameTime(), stock(slots), 0, Phase.IDLE);
        var actual = freshProduction();
        if (actual == null) return null;
        var phase = switch (actual.batch_state()) {
            case "progress_recorded" -> Phase.IN_FLIGHT;
            case "no_progress_recorded" -> actual.input().quantity() == 0 && actual.output().quantity() == 0
                    ? Phase.IDLE : Phase.UNKNOWN;
            default -> Phase.UNKNOWN;
        };
        if ("reported".equals(actual.native_input_warning()) || "reported".equals(actual.native_output_warning())
                || actual.energy_per_tick() > 0 && actual.energy() >= 0 && actual.energy() < actual.energy_per_tick())
            phase = Phase.BLOCKED;
        // No extraction lies in this first lane, and the bridge projects registry ID, not components.
        return new Frame(actual.tick(), (int) actual.delivery_quantity(), 0, phase);
    }

    @Override public Move depositAtMost(int limit) {
        if (authorization == null || authorizedMenu == null || !current() || menu() != authorizedMenu) return null;
        authorization.verify(List.of(chestAction()));
        var before = read();
        if (before == null || before.tick() != level.getGameTime() || menu() != authorizedMenu) return null;
        int bound = Math.min(limit, order.target() - before.stock());
        if (bound <= 0) return new Move(before, before, 0);
        var menu = authorizedMenu;
        for (int from = 0; from < menu.slots.size(); from++) {
            var source = menu.slots.get(from);
            if (source.container != body.getInventory() || source.getContainerSlot() >= 36
                    || !source.mayPickup(body) || !matches(source.getItem())) continue;
            var carried = source.getItem();
            for (int to = 0; to < menu.slots.size(); to++) {
                var dest = menu.slots.get(to);
                if (dest.container != slots || !dest.mayPlace(carried)) continue;
                var existing = dest.getItem();
                if (!existing.isEmpty() && !matches(existing)) continue;
                int capacity = dest.getMaxStackSize(carried) - existing.getCount();
                int count = Math.min(bound, Math.min(capacity, carried.getCount()));
                if (count <= 0) continue;
                // Same locked MineAI operation that the normal transfer task invokes
                // after native authorization; no raw setter, packet, or simulated input.
                int bagBefore = chestOnly ? companionStock() : 0;
                new ContainerOps().step(new ContainerOps.Move(from, to, count), body);
                var after = read();
                // For the ordinary lane this is a single native move with both slot owners
                // checked; credit only when both whole-inventory deltas also agree.
                int amount = chestOnly && after != null && after.tick() == before.tick()
                        && after.stock() - before.stock() == count && bagBefore - companionStock() == count ? count : 0;
                // First lane claims current stock only. Hooks may have made other writes
                // during the move; identical inventory deltas are not exclusive provenance.
                return after == null || menu() != menu ? null : new Move(before, after, amount);
            }
        }
        return new Move(before, before, 0);
    }

    @Override public void completed(Completion evidence) {
        if (exhibit!=null && current()) FirstSuccessExhibit.offer(level,body,owner,exhibit,evidence);
    }

    int companionStock() {
        return stock(body.getInventory());
    }

    private int stock(Container container) {
        int sum=0, limit=container == slots ? slots.getContainerSize() : Math.min(36,container.getContainerSize());
        for (int i=0; i<limit; i++) {
            var item=container.getItem(i);
            if (matches(item)) sum += item.getCount();
        }
        return sum;
    }

    private boolean matches(ItemStack stack) {
        return !stack.isEmpty() && ItemStack.isSameItemSameComponents(sku, stack);
    }
}
