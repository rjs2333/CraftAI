package longlong.worksite;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.VillagerPanicTrigger;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static longlong.worksite.WorkshopCommands.message;

/** One owner-initiated appointment per integrated server. Only arrivals survive a reload. */
@EventBusSubscriber(modid = WorkshopConfig.MOD_ID)
public final class ShopVisits {
    static final int MAX_WALK = 30 * 20;
    static final int MAX_WAIT = 15 * 20;
    private static final Map<MinecraftServer, ShopVisits> ACTIVE = new IdentityHashMap<>();
    private final ServerPlayer owner;
    private final ServerLevel level;
    private final ShopBook book;
    private final ShopVisitsPath route;
    private final Ticket ticket;

    enum Phase { WALKING, WAITING, TRADING }

    static final class Ticket {
        final UUID buyer;
        Phase phase = Phase.WALKING;
        long deadline;

        Ticket(UUID buyer, long now) {
            this.buyer = buyer;
            deadline = now + MAX_WALK;
        }

        boolean arrive(ShopBook book, long now) {
            if (phase != Phase.WALKING || now >= deadline || !book.totals(buyer).returning()) return false;
            book.recordVisit(buyer);
            phase = Phase.WAITING;
            deadline = now + MAX_WAIT;
            return true;
        }

        long seconds(long now) { return Math.max(0, deadline - now + 19) / 20; }
    }

    private ShopVisits(ServerPlayer owner, ShopBook book, ShopVisitsPath route) {
        this.owner = owner;
        this.level = owner.serverLevel();
        this.book = book;
        this.route = route;
        ticket = new Ticket(route.guest.getUUID(), level.getGameTime());
    }

    private static ShopVisits current(ServerPlayer player) {
        var visit = ACTIVE.get(player.serverLevel().getServer());
        return visit != null && visit.owner == player ? visit : null;
    }

    static boolean inProgress(ServerPlayer owner) { return current(owner) != null; }

    private static boolean allowed(ServerPlayer player) {
        return ShopCounter.authorized(player) && WorkshopConfig.enabled(Feature.COOPERATION);
    }

    private static String unavailable(Villager guest) {
        var brain = guest.getBrain();
        if (guest.hurtTime > 0 || guest.isOnFire() || guest.isInLava() || guest.isInWaterOrBubble()
                || guest.isFreezing() || guest.isInPowderSnow || VillagerPanicTrigger.isHurt(guest)
                || VillagerPanicTrigger.hasHostile(guest) || brain.isActive(Activity.PANIC)
                || brain.isActive(Activity.HIDE) || brain.isActive(Activity.RAID) || brain.isActive(Activity.PRE_RAID)
                || brain.hasMemoryValue(MemoryModuleType.HEARD_BELL_TIME)) return "visit.danger";
        if (guest.isTrading() || guest.isSleeping() || !brain.isActive(Activity.IDLE) || guest.isNoAi()
                || guest.isPassenger() || guest.isVehicle() || guest.isLeashed()
                || brain.hasMemoryValue(MemoryModuleType.BREED_TARGET)) return "visit.busy";
        return null;
    }

    static int invite(CommandSourceStack source) {
        if (!WorkshopCommands.localOwner(source)) return 0;
        var player = source.getPlayer();
        if (!allowed(player)) return fail(source, "visit.disabled");
        var book = ShopBook.active(player);
        if (book == null) return fail(source, "visit.open");
        if (ACTIVE.containsKey(source.getServer())) return fail(source, "visit.pending");
        if (book.totals(null).sales() == 0) return fail(source, "visit.first");
        var ground = OrdinaryDeliveryApi.aimed(player);
        if (ground == null || !book.counter().near(ground.above())) return fail(source, "visit.aim");
        var stop = ground.above();
        var level = player.serverLevel();
        if (!ShopVisitsPath.standingRoom(player, stop)) return fail(source, "visit.space");
        if (!level.getEntities((Entity) null, new AABB(stop).expandTowards(0, 1, 0),
                e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator()).isEmpty())
            return fail(source, "visit.occupied");
        if (level.isRaided(stop)) return fail(source, "visit.danger");
        int stock = book.counter().stock(player, book.itemId());
        if (stock < 0) return fail(source, "visit.chest");
        int available = stock - book.counter().minimum(player, book.itemId(), book.reserve());
        if (available <= 0) return fail(source, "visit.stock");

        // Only this explicit command searches. A busy village cannot cause a path search per resident.
        var candidates = new ArrayList<Villager>();
        level.getEntities(EntityType.VILLAGER, new AABB(stop).inflate(16),
                v -> v.getType() == EntityType.VILLAGER && v.isAlive() && !v.isBaby()
                        && stop.closerToCenterThan(v.position(), 16) && book.totals(v.getUUID()).returning(),
                candidates, 16);
        candidates.sort(Comparator.comparingDouble(v -> v.distanceToSqr(stop.getCenter())));
        String reason = "visit.absent";
        int attempts = 0;
        for (var guest : candidates) {
            var busy = unavailable(guest);
            if (busy != null || !ShopVisitsPath.idle(guest)) {
                if (reason.equals("visit.absent")) reason = busy == null ? "visit.busy" : busy;
                continue;
            }
            var demand = ShopTrades.demand(guest.getUUID(), guest.getOffers(), book.itemId());
            if (demand == null) { reason = "visit.changed"; continue; }
            if (demand.remaining() == 0) { reason = "visit.sold_out"; continue; }
            if (demand.cost() > available) { reason = "visit.stock"; continue; }
            var route = ShopVisitsPath.start(guest, stop);
            if (route != null) {
                ACTIVE.put(source.getServer(), new ShopVisits(player, book, route));
                source.sendSuccess(() -> progress(player, book), false);
                return 1;
            }
            if (++attempts == 3) break;
        }
        return fail(source, attempts > 0 ? "visit.blocked" : reason);
    }

    private static int fail(CommandSourceStack source, String key) {
        source.sendFailure(message(key));
        return 0;
    }

    static int cancel(CommandSourceStack source) {
        if (!WorkshopCommands.localOwner(source)) return 0;
        return end(source.getPlayer(), "visit.cancelled") ? 1 : fail(source, "visit.none");
    }

    static int status(CommandSourceStack source) {
        if (!WorkshopCommands.localOwner(source)) return 0;
        var player = source.getPlayer();
        if (!allowed(player)) return fail(source, "visit.disabled");
        var book = ShopBook.active(player);
        if (book == null) return fail(source, "visit.open");
        source.sendSuccess(() -> progress(player, book), false);
        return 1;
    }

    static Component progress(ServerPlayer player, ShopBook book) {
        if (!allowed(player)) return message("visit.disabled");
        if (book.totals(null).sales() == 0) return message("visit.first");
        var visit = current(player);
        if (visit == null) return message("visit.ready", book.visits());
        var stop = visit.route.stop;
        long seconds = visit.ticket.seconds(visit.level.getGameTime());
        return switch (visit.ticket.phase) {
            case WALKING -> message("visit.walking", stop.getX(), stop.getY(), stop.getZ(), seconds);
            case WAITING -> message("visit.waiting", book.visits(), seconds);
            case TRADING -> message("visit.trading", book.visits());
        };
    }

    static String summary(ServerPlayer player) {
        if (player == null || !allowed(player)) return "";
        var book = ShopBook.active(player);
        if (book == null) return "这里还没开摊。对准备货单箱，在手账「守店安排」点「更多」里的「选样品开摊」。从背包挑件样品，定好留几件，再确认。";
        if (book.totals(null).sales() == 0) return "这件商品还没有熟客。先带货去找愿意收购的成年村民，亲手成交一单。";
        String count = "这件商品的熟客累计到店" + book.visits() + "次。";
        var visit = current(player);
        if (visit == null) return count + "现在没有预约。备好货，对准货箱 4 格内的空地，在「合伙开店」点「邀熟客」。";
        long seconds = visit.ticket.seconds(visit.level.getGameTime());
        return count + switch (visit.ticket.phase) {
            case WALKING -> "熟客正走来，请留出通道。想取消的话，在「守店安排」点「更多」里的「结束邀约」。";
            case WAITING -> "熟客已经到了，还等约" + seconds + "秒。请拿货右键交易。";
            case TRADING -> "正在当面看价。请在原版交易界面亲自确认。";
        };
    }

    // The native trade UI takes over the villager. Never steer it or force the menu closed.
    static void trading(ServerPlayer player, Villager guest) {
        var visit = current(player);
        if (visit == null || visit.route.guest != guest) return;
        if (visit.ticket.phase == Phase.WALKING) {
            visit.finish("visit.early");
        } else if (visit.ticket.phase == Phase.WAITING) {
            visit.route.release();
            visit.ticket.phase = Phase.TRADING;
            visit.ticket.deadline = visit.level.getGameTime() + 60 * 20;
        }
    }

    static boolean sold(ServerPlayer player, Villager guest) {
        var visit = current(player);
        if (visit == null || visit.route.guest != guest || visit.ticket.phase != Phase.TRADING) return false;
        visit.finish("visit.served");
        return true;
    }

    private String step() {
        if (!allowed(owner)) return "visit.disabled";
        if (owner.serverLevel() != level || book.counter() == null || !route.stop.closerToCenterThan(owner.position(), 16))
            return "visit.away";
        var guest = route.guest;
        if (guest.level() != level || !guest.isAlive() || guest.isBaby() || level.getEntity(ticket.buyer) != guest
                || !level.isPositionEntityTicking(guest.blockPosition())) return "visit.left";
        long now = level.getGameTime();
        if (now >= ticket.deadline) return "visit.timeout";
        if (ticket.phase == Phase.TRADING) return guest.getTradingPlayer() == owner ? null : "visit.finished";
        var busy = unavailable(guest);
        if (busy != null) return busy;
        if (!ShopVisitsPath.standingRoom(owner, route.stop) || !route.intact()) return "visit.blocked";
        boolean atCounter = route.atCounter();
        if (now % 10 == 0 || atCounter && ticket.phase == Phase.WALKING) {
            if (!book.counter().available(owner)) return "visit.chest";
            if (level.isRaided(route.stop)) return "visit.danger";
            var demand = ShopTrades.demand(ticket.buyer, guest.getOffers(), book.itemId());
            if (demand == null) return "visit.changed";
            if (demand.remaining() == 0) return "visit.sold_out";
        }
        if (atCounter && ticket.arrive(book, now)) {
            StarEvents.emit(owner, "shop_visit", "", 1);
            level.sendParticles(owner, ParticleTypes.HAPPY_VILLAGER, false, guest.getX(), guest.getEyeY() + 0.35,
                    guest.getZ(), 6, 0.25, 0.1, 0.25, 0);
            owner.sendSystemMessage(progress(owner, book));
        }
        return null;
    }

    static boolean end(ServerPlayer owner, String reason) {
        var visit = current(owner);
        if (visit == null) return false;
        visit.finish(reason);
        return true;
    }

    private void finish(String reason) {
        ACTIVE.remove(level.getServer());
        if (ticket.phase != Phase.TRADING) route.release();
        if (reason != null && level.getServer().getPlayerList().getPlayer(owner.getUUID()) == owner)
            owner.sendSystemMessage(message(reason));
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var visit = ACTIVE.get(event.getServer());
        if (visit == null) return;
        var reason = visit.step();
        if (reason != null) visit.finish(reason);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) end(owner, null);
    }

    @SubscribeEvent
    public static void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) end(owner, "visit.away");
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        var visit = ACTIVE.get(event.getServer());
        if (visit != null) visit.finish(null);
    }
}
