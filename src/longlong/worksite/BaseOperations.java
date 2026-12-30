package longlong.worksite;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.extensions.IBlockEntityExtension;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import static longlong.worksite.WorkshopFeatures.Feature;

/** One bounded decision per game interval. Only loaded, explicitly marked stations can act. */
@EventBusSubscriber(modid = WorkshopConfig.MOD_ID)
public final class BaseOperations {
    private static final String STAMP = "ourscraft_station";
    private static final int INTERVAL = 40;

    private BaseOperations() {}

    static long day(ServerLevel level) { return Math.max(1L, level.getDayTime() / 24000L + 1L); }
    static String dimension(ServerPlayer owner) { return owner.serverLevel().dimension().location().toString(); }

    static ServerLevel siteLevel(ServerPlayer owner, BaseBook b) {
        var key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(b.dimension));
        return owner.serverLevel().getServer().getLevel(key);
    }

    static boolean allowed(ServerPlayer owner) {
        return ShopCounter.authorized(owner) && owner.mayBuild() && WorkshopConfig.enabled(Feature.COOPERATION);
    }

    static boolean inYard(BaseBook b, BlockPos pos) {
        return b.goods != null && b.goods.distSqr(pos) <= 144;
    }

    static boolean ticking(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null
                && level.isPositionEntityTicking(pos);
    }

    static BaseContainerBlockEntity box(ServerLevel level, ServerPlayer owner, BlockPos pos, UUID expected) {
        if (pos == null || !ticking(level, pos) || !level.getWorldBorder().isWithinBounds(pos)
                || !level.mayInteract(owner, pos)
                || !(OrdinaryDeliveryApi.chestAt(level, pos) instanceof BaseContainerBlockEntity box)
                || !Observer.LockMetadata.unlocked(box)
                || box instanceof ChestBlockEntity && ChestBlock.isChestBlockedAt(level, pos)) return null;
        if (expected == null) return box;
        var data = ((IBlockEntityExtension) box).getPersistentData();
        return data.hasUUID(STAMP) && expected.equals(data.getUUID(STAMP)) ? box : null;
    }

    static void mark(BaseContainerBlockEntity box, UUID grant) {
        ((IBlockEntityExtension) box).getPersistentData().putUUID(STAMP, grant);
        box.setChanged();
    }

    static boolean sameTill(ServerPlayer owner, BaseBook b, BlockPos pos) {
        return b != null && b.grant != null && pos.equals(b.till) && b.dimension.equals(dimension(owner))
                && box(owner.serverLevel(), owner, pos, b.grant) != null;
    }

    static int reserve(ServerPlayer owner, BlockPos pos, Item item) {
        var b = BaseBook.find(owner);
        return b != null && pos.equals(b.goods) && b.dimension.equals(dimension(owner)) ? b.keep(item) : 0;
    }

    static BaseBook sharedBase(ServerPlayer owner, ShopCounter counter) {
        var b = BaseBook.find(owner);
        if (b == null || b.grant == null || counter == null || !b.dimension.equals(dimension(owner))) return null;
        var box = box(owner.serverLevel(), owner, b.goods, b.grant);
        return box instanceof ChestBlockEntity chest && counter.owns(owner, chest) ? b : null;
    }

    /** Only a fresh shop or base selection in front of this marked chest changes the shared floor. */
    static boolean syncStall(ServerPlayer owner) {
        var book = ShopBook.active(owner);
        if (book == null) return false;
        var b = sharedBase(owner, book.counter());
        if (b == null) return false;
        var reduction = b.reducedFloor(book.itemId(), book.reserve());
        b.stallItem = book.itemId();
        b.stallReserve = book.reserve();
        if (reduction != null && reduction.pause()) {
            b.pause();
            return true;
        }
        b.setDirty();
        return false;
    }

    static boolean stop(ServerPlayer owner) {
        BaseBook b = BaseBook.find(owner);
        if (b == null || !b.open) return false;
        b.pause();
        return true;
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (server.isDedicatedServer() || server.getTickCount() % INTERVAL != 0) return;
        for (ServerPlayer owner : server.getPlayerList().getPlayers()) {
            if (!server.isSingleplayerOwner(owner.getGameProfile())) continue;
            BaseBook b = BaseBook.find(owner);
            if (b == null || !b.open) return;
            if (!allowed(owner) || !WorkshopConfig.enabled(Feature.MACHINES)) {
                b.pause();
                return;
            }
            ServerLevel level = siteLevel(owner, b);
            if (b.departure != null && !LanternWalk.depart(owner, b)) return;
            String old = b.reason;
            b.stock = -1;
            b.observed = -1;
            if (level == null || !ticking(level, b.goods) || !ticking(level, b.till)) {
                b.reason = "asleep";
                if (b.ideas != null) b.ideas.tick(owner, b);
                return;
            }
            Container goods = box(level, owner, b.goods, b.grant);
            Container till = box(level, owner, b.till, b.grant);
            if (goods == null || till == null || !inYard(b, b.till) || b.item() == Items.AIR) {
                b.reason = "recheck";
            } else {
                long shift = BaseBook.currentShift(owner);
                if (b.shift != shift) {
                    b.shift = shift;
                    b.trades = 0;
                    b.autoMade = 0;
                    b.setDirty();
                }
                b.reason = decide(owner, level, b, goods, till);
                b.stock = BaseStock.count(goods, b.item());
                b.observed = server.getTickCount();
            }
            if (b.reason.equals("audit")) {
                b.pause();
                b.reason = "audit";
            }
            if (!b.reason.equals(old) && (b.reason.equals("inspect") || b.reason.equals("audit")))
                owner.sendSystemMessage(activity(owner, b));
            if (b.ideas != null) b.ideas.tick(owner, b);
            return;
        }
    }

    static Component activity(ServerPlayer owner, BaseBook b) {
        if (b.reason.equals("inspect") && LanternWalk.needsLetter(owner, b))
            return StoryPage.letterReminder();
        return WorkshopCommands.message("base.reason." + b.reason);
    }

    private static String decide(ServerPlayer owner, ServerLevel level, BaseBook b, Container goods, Container till) {
        if (b.pending()) return BaseWorkshop.craft(owner, b, level, goods, b.item(), false);
        boolean light = b.road != null && !b.inspected && b.lampMask != 7;
        boolean firstLights = light && (b.focus.equals("road") || b.focus.equals("balance") && b.trades > 0);
        String road = null;
        if (firstLights) {
            road = VillageRoad.work(owner, level, b, goods);
            if (acted(road)) return road;
        }
        String market = BaseMarket.work(owner, level, b, goods, till);
        if (acted(market)) return market;
        if (light && road == null) road = VillageRoad.work(owner, level, b, goods);
        if (road != null && acted(road)) return road;
        String expansion = null;
        if (b.annex != null && b.annex.canBuild(b.preferences)) {
            expansion = b.annex.work(owner, level, b, goods);
            if (acted(expansion)) return expansion;
        }
        // After a verified sale, keep just one normal order ready, even with no
        // customer in sight. Blocked construction must not stall an independent workbench.
        if (b.preferences.autoStock() && market.equals("waiting") && b.bench != null
                && b.lastCost > 0 && BaseWorkshop.supported(b.item())
                && BaseStock.count(goods, b.item()) - b.keep(b.item()) < b.lastCost) {
            String buffer = BaseWorkshop.craft(owner, b, level, goods, b.item(), false);
            if (acted(buffer)) return buffer;
            market = buffer;
        }
        if (road != null) return road;
        return expansion != null ? expansion : market;
    }

    private static boolean acted(String state) {
        return switch (state) {
            case "traded", "made", "lit", "inspect", "building", "built", "audit" -> true;
            default -> false;
        };
    }
}
