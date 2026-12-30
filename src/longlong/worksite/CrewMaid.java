package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/** Optional, observational TLM role. The player explicitly invites a maid already on native pickup duty. */
final class CrewMaid {
    private static final String MOD = "touhou_little_maid";
    private static final String PACKAGE = "com.github.tartaricacid.touhoulittlemaid.";
    private static Access api;

    private final ServerPlayer owner;
    private final NumenPlayer companion;
    final TamableAnimal maid;
    private final String session;

    private CrewMaid(ServerPlayer owner, NumenPlayer companion, TamableAnimal maid, String session) {
        this.owner = owner;
        this.companion = companion;
        this.maid = maid;
        this.session = session;
    }

    static boolean installed() { return ModList.get().isLoaded(MOD); }

    static CrewMaid select(ServerPlayer owner, Entity target) throws ReflectiveOperationException {
        if (!(target instanceof TamableAnimal maid) || !maid.getClass().getName().equals(PACKAGE + "entity.passive.EntityMaid")
                || !(MOD + ":maid").equals(BuiltInRegistries.ENTITY_TYPE.getKey(maid.getType()).toString())
                || !maid.isTame() || maid.getOwnerUUID() == null) return null;
        var server = owner.serverLevel().getServer();
        var session = DesktopScopeApi.togetherScope(server, owner.getUUID());
        if (session == null || !(server.getPlayerList().getPlayer(maid.getOwnerUUID()) instanceof NumenPlayer body))
            return null;
        var helper = new CrewMaid(owner, body, maid, session);
        if (!helper.current()) return null;
        if (api == null) api = new Access(maid.getClass());
        return helper;
    }

    private boolean current() {
        var level = owner.serverLevel();
        var server = level.getServer();
        var selection = DesktopConnectionPreferences.get(server).selection();
        return selection != null && selection.matches(owner.getUUID(), companion.getUUID(), level.dimension().location().toString())
                && session.equals(DesktopScopeApi.togetherScope(server, owner.getUUID()))
                && server.getPlayerList().getPlayer(companion.getUUID()) == companion
                && companion.resolveOwnerPlayer() == owner && companion.serverLevel() == level
                && companion.isAlive() && !companion.isOnFire() && !companion.isFreezing()
                && companion.getHealth() > companion.getMaxHealth() / 4 && companion.getAirSupply() > 0
                && level.getEntity(maid.getUUID()) == maid && maid.isAlive() && maid.isOwnedBy(companion)
                && maid.isTame() && !maid.isPassenger() && !maid.isVehicle() && !maid.isOrderedToSit()
                && !maid.isSleeping() && !maid.isOnFire() && maid.getTarget() == null
                && owner.distanceToSqr(maid) <= 64 && companion.distanceToSqr(maid) <= 64
                && owner.hasLineOfSight(maid) && companion.hasLineOfSight(maid);
    }

    boolean onDuty() {
        if (!current()) return false;
        try {
            return (boolean) api.enabled.invoke(maid)
                    && (boolean) api.canPick.invoke(api.pickType.invoke(api.config.invoke(maid)))
                    && (MOD + ":idle").equals(api.uid.invoke(api.task.invoke(maid)).toString());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            propagate(failure);
            return false;
        }
    }

    // Count just plain emeralds through the same view that EntityMaid.pickupItem inserts into.
    // -1 is unavailable, never an empty backpack. No simulated pickup or menu control.
    int count(boolean needSpace) throws ReflectiveOperationException {
        if (!onDuty()) return -1;
        var emerald = new ItemStack(Items.EMERALD);
        if (!(boolean) api.canInsert.invoke(null, emerald)) return -1;
        var inventory = (IItemHandler) api.inventory.invoke(maid, false);
        int count = 0;
        boolean space = false;
        for (int i = 0; i < inventory.getSlots(); i++) {
            var stack = inventory.getStackInSlot(i);
            if (!stack.isEmpty() && !BaseStock.plain(stack, Items.EMERALD)) continue;
            count += stack.getCount();
            if (stack.getCount() < Math.min(inventory.getSlotLimit(i), emerald.getMaxStackSize())
                    && inventory.isItemValid(i, emerald)) space = true;
        }
        return !needSpace || space ? count : -1;
    }

    static void propagate(Throwable failure) {
        if (failure instanceof InvocationTargetException call && call.getCause() instanceof Error error
                && !(error instanceof LinkageError)) throw error;
    }

    /** Resolve public signatures once, and only after an actual MineAI household has been selected. */
    private static final class Access {
        final Method enabled, config, pickType, canPick, task, uid, canInsert, inventory;
        final Method actor, simulate, item;

        Access(Class<?> entity) throws ReflectiveOperationException {
            enabled = entity.getMethod("isPickup");
            config = entity.getMethod("getConfigManager");
            pickType = config.getReturnType().getMethod("getPickupType");
            canPick = pickType.getReturnType().getMethod("canPickItem");
            task = entity.getMethod("getTask");
            uid = task.getReturnType().getMethod("getUid");
            canInsert = entity.getMethod("canInsertItem", ItemStack.class);
            inventory = entity.getMethod("getAvailableInv", boolean.class);
            var event = PACKAGE + "api.event.MaidPickupEvent";
            var loader = entity.getClassLoader();
            var root = Class.forName(event, false, loader);
            var pre = Class.forName(event + "$ItemResultPre", false, loader).asSubclass(Event.class);
            var post = Class.forName(event + "$ItemResultPost", false, loader).asSubclass(Event.class);
            actor = root.getMethod("getMaid");
            simulate = root.getMethod("isSimulate");
            item = pre.getMethod("getEntityItem");
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, pre, e -> pickup(e, true));
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, post, e -> pickup(e, false));
        }

        private void pickup(Event event, boolean before) {
            var server = ServerLifecycleHooks.getCurrentServer();
            if (server == null || !server.isSameThread()) return;
            var order = Crew.awaitingPickup(server);
            if (order == null) return;
            try {
                if (actor.invoke(event) != order.helper.maid || (boolean) simulate.invoke(event)) return;
                order.pickup(before ? (ItemEntity) item.invoke(event) : null);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                propagate(failure);
                Crew.close(order, CrewRound.End.PICKUP);
            }
        }
    }
}
