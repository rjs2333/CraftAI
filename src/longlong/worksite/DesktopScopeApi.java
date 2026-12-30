package longlong.worksite;

import com.dwinovo.numen.core.task.move.FollowTaskRecord;
import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.pathing.spec.RouteSpec;
import com.dwinovo.numen.task.CompanionTickDispatcher;
import com.dwinovo.numen.task.TaskDispatch;
import com.dwinovo.numen.task.TaskRecord;
import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Pending;
import com.dwinovo.numen.sdk.ServerCall;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import longlong.ledger.BagTarget;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Per-session desktop bridge restored from the same singleplayer save's owner-selected preferences. */
@EventBusSubscriber(modid = WorkshopConfig.MOD_ID)
public final class DesktopScopeApi {
    // All access goes through the matching logical server thread.
    private static final Map<MinecraftServer, Scope> ACTIVE = new IdentityHashMap<>();
    private static final int FOLLOW_TICKS = 40;
    private DesktopScopeApi() {}

    private record Scope(UUID generation, UUID owner, UUID companion, String dimension, Follow follow, DeliveryConsent delivery) {
        String tuple() { return generation + "|" + owner + "|" + companion + "|" + dimension; }
        boolean matches(String world, String ownerId, String dim) {
            return generation.toString().equals(world) && owner.toString().equals(ownerId) && dimension.equals(dim);
        }
    }

    private static final class DeliveryConsent { boolean enabled; int latestSubmit; }

    // The notebook follows the save; a live game session belongs to just this pairing.
    private static final Map<MinecraftServer, UUID> STUDIOS = new IdentityHashMap<>();

    static boolean studio(ServerPlayer player) {
        var server = player.serverLevel().getServer();
        var scope = ACTIVE.get(server);
        return scope != null && scope.generation.equals(STUDIOS.get(server))
                && togetherScope(server, player.getUUID()) != null;
    }

    static boolean setStudio(ServerPlayer player, boolean active) {
        var server = player.serverLevel().getServer();
        if (togetherScope(server, player.getUUID()) == null) return false;
        if (active) STUDIOS.put(server, ACTIVE.get(server).generation);
        else STUDIOS.remove(server);
        return true;
    }

    static ServerPlayer studioOwner(ServerCall call) {
        var scope = scopeFor(call);
        if (scope == null) return null;
        var server = call.her().serverLevel().getServer();
        return scope.generation.equals(STUDIOS.get(server)) ? server.getPlayerList().getPlayer(scope.owner) : null;
    }

    private static final class Follow {
        private UUID epoch;
        private Active moving;

        boolean permits(String supplied) { return epoch != null && epoch.toString().equals(supplied); }

        void allow() { if (epoch == null) epoch = UUID.randomUUID(); }

        void invalidate(boolean keepPermission) {
            epoch = keepPermission ? UUID.randomUUID() : null;
            if (moving == null) return;
            moving.stop();
        }
    }

    private static final class Active {
        private final FollowTaskRecord record;
        private final Pending<String> pending = Pending.create();
        private final long endTick;
        private boolean replied;

        Active(FollowTaskRecord record, long endTick) { this.record = record; this.endTick = endTick; }

        void complete(String value) {
            if (replied) return;
            replied = true;
            pending.complete(value);
        }

        void stop() {
            // Do not use stopActive(), cancelFor() or send StopProgram; those can stop other controllers.
            if (!record.getState().isTerminal()) record.stop(TaskRecord.StopCause.OWNER);
            complete("");
        }
    }

    static boolean bind(ServerPlayer owner, NumenPlayer companion) {
        if (!WorkshopConfig.enabled(Feature.COOPERATION) || !matches(owner, companion)) return false;
        var server = owner.serverLevel().getServer();
        var preferences = DesktopConnectionPreferences.get(server);
        if (preferences.selection() == null || !preferences.selection().companion().equals(companion.getUUID())) {
            BaseReport.disconnect(owner);
            var book = StarEvents.local(owner) ? StarBook.get(owner, true) : null;
            if (book != null && book.data.firstPairing.putIfAbsent(companion.getUUID(), StarBook.day(owner)) == null)
                book.setDirty();
        }
        preferences.select(owner.getUUID(), companion.getUUID(), owner.serverLevel().dimension().location().toString());
        deactivate(server);
        activate(server, preferences.selection());
        return true;
    }

    private static void activate(MinecraftServer server, DesktopConnectionPreferences.Selection selection) {
        var scope = new Scope(UUID.randomUUID(), selection.owner(), selection.companion(),
                selection.dimension(), new Follow(), new DeliveryConsent());
        if (selection.follow()) scope.follow.allow();
        scope.delivery.enabled = selection.delivery();
        ACTIVE.put(server, scope);
    }

    private static void restore(MinecraftServer server) {
        if (ACTIVE.containsKey(server) || !WorkshopConfig.enabled(Feature.COOPERATION)
                || server.isDedicatedServer() || server.isPublished()) return;
        var selection = DesktopConnectionPreferences.get(server).selection();
        if (selection == null) return;
        var owner = server.getPlayerList().getPlayer(selection.owner());
        if (server.getPlayerList().getPlayer(selection.companion()) instanceof NumenPlayer companion
                && matches(owner, companion)
                && selection.matches(owner.getUUID(), companion.getUUID(), owner.serverLevel().dimension().location().toString()))
            activate(server, selection);
    }

    private static void deactivate(MinecraftServer server) {
        STUDIOS.remove(server);
        var scope = ACTIVE.remove(server);
        if (scope != null) { scope.follow.invalidate(false); scope.delivery.enabled = false; }
        OrdinaryDeliveryApi.retire(server);
    }

    private static boolean matches(ServerPlayer owner, NumenPlayer companion) {
        if (owner == null || companion == null || !owner.isAlive() || !companion.isAlive()
                || companion.serverLevel() != owner.serverLevel() || companion.resolveOwnerPlayer() != owner
                || !owner.getUUID().equals(companion.getOwnerUuid())) return false;
        var server = owner.serverLevel().getServer();
        return server.isSameThread() && !server.isDedicatedServer() && !server.isPublished()
                && server.isSingleplayerOwner(owner.getGameProfile())
                && server.getPlayerList().getPlayer(owner.getUUID()) == owner
                && server.getPlayerList().getPlayer(companion.getUUID()) == companion;
    }

    static void unbind(ServerPlayer owner) {
        var server = owner.serverLevel().getServer();
        if (!server.isSameThread()) return;
        DesktopConnectionPreferences.get(server).disconnect(owner.getUUID());
        BaseReport.disconnect(owner);
        suspend(owner);
    }

    // Logout/dimension changes stop the active session, but do not withdraw the owner's saved decisions.
    private static void suspend(ServerPlayer player) {
        var server = player.serverLevel().getServer();
        if (!server.isSameThread()) return;
        var scope = ACTIVE.get(server);
        if (scope != null && (scope.owner.equals(player.getUUID()) || scope.companion.equals(player.getUUID())))
            deactivate(server);
    }

    static boolean setFollow(ServerPlayer owner, boolean enabled) {
        var server = owner.serverLevel().getServer();
        if (!server.isSameThread()) return false;
        var scope = ACTIVE.get(server);
        var preferences = DesktopConnectionPreferences.get(server);
        if (!enabled) {
            boolean saved = preferences.follow(owner.getUUID(), false);
            if (scope != null && scope.owner.equals(owner.getUUID())) { scope.follow.invalidate(false); return true; }
            return saved;
        }
        if (scope == null || !scope.owner.equals(owner.getUUID())) return false;
        if (!WorkshopConfig.enabled(Feature.COOPERATION) || !live(server, scope)) return false;
        preferences.follow(owner.getUUID(), true);
        scope.follow.allow();
        return true;
    }

    static boolean setDelivery(ServerPlayer owner, boolean enabled) {
        var server=owner.serverLevel().getServer();
        if(!server.isSameThread()) return false;
        var scope=ACTIVE.get(server);
        var preferences = DesktopConnectionPreferences.get(server);
        if(!enabled) {
            boolean saved = preferences.delivery(owner.getUUID(), false);
            if(scope != null && scope.owner.equals(owner.getUUID())) {
                scope.delivery.enabled=false;
                OrdinaryDeliveryApi.retire(server);
                return true;
            }
            return saved;
        }
        if(scope==null || !scope.owner.equals(owner.getUUID()) || !live(server,scope)
                || !WorkshopConfig.enabled(Feature.COOPERATION)) return false;
        preferences.delivery(owner.getUUID(), true);
        scope.delivery.enabled=true;
        return true;
    }

    static ServerPlayer deliveryOwner(ServerCall call, String world, String owner, String dim, boolean needsConsent) {
        var active=scopeFor(call);
        if(active==null || !active.matches(world,owner,dim) || needsConsent && !active.delivery.enabled) return null;
        return call.her().serverLevel().getServer().getPlayerList().getPlayer(active.owner);
    }

    static boolean claimDeliveryRequest(ServerCall call, int cursor) {
        var scope=scopeFor(call);
        if(scope==null || !scope.delivery.enabled || cursor<=scope.delivery.latestSubmit)return false;
        scope.delivery.latestSubmit=cursor;
        return true;
    }

    private static boolean live(MinecraftServer server, Scope scope) {
        var owner = server.getPlayerList().getPlayer(scope.owner);
        return server.getPlayerList().getPlayer(scope.companion) instanceof NumenPlayer companion
                && matches(owner, companion) && scope.dimension.equals(companion.serverLevel().dimension().location().toString());
    }

    /** Only the game end of the link. Do not restore, expose session identifiers or probe World. */
    record LocalLink(boolean follow, boolean delivery, boolean moving) {}

    static LocalLink journalLink(MinecraftServer server, DesktopConnectionPreferences.Selection selected) {
        if (!server.isSameThread() || !WorkshopConfig.enabled(Feature.COOPERATION)) return null;
        var scope = ACTIVE.get(server);
        if (scope == null || !selected.matches(scope.owner, scope.companion, scope.dimension)
                || !live(server, scope)) return null;
        var moving = scope.follow.moving;
        return new LocalLink(scope.follow.epoch != null, scope.delivery.enabled,
                moving != null && !moving.record.getState().isTerminal());
    }

    /** Session identity for local sharing controls. Never a credential or an operation grant. */
    public static String togetherScope(MinecraftServer server, UUID owner) {
        if (!server.isSameThread() || !WorkshopConfig.enabled(Feature.COOPERATION)) return null;
        var scope = ACTIVE.get(server);
        return scope != null && scope.owner().equals(owner) && live(server, scope) ? scope.tuple() : null;
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Pre event) {
        var server = event.getServer();
        var scope = ACTIVE.get(server);
        if (scope == null) { restore(server); return; }
        if (!WorkshopConfig.enabled(Feature.COOPERATION) || !live(server, scope)) {
            deactivate(server);
            return;
        }
        var moving = scope.follow.moving;
        if (moving != null && !moving.record.getState().isTerminal()
                && server.getTickCount() > moving.endTick) moving.stop();
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) suspend(owner);
    }

    @SubscribeEvent
    public static void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) suspend(owner);
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        deactivate(event.getServer());
    }

    private static Scope scopeFor(ServerCall call) {
        if (call == null || call.isReplay() || call.her() == null || !WorkshopConfig.enabled(Feature.COOPERATION))
            return null;
        var companion = call.her();
        var server = companion.serverLevel().getServer();
        if (!server.isSameThread()) return null;
        restore(server);
        var active = ACTIVE.get(server);
        if (active == null || !active.companion().equals(companion.getUUID())) return null;
        var owner = server.getPlayerList().getPlayer(active.owner());
        return matches(owner, companion) && active.dimension().equals(companion.serverLevel().dimension().location().toString())
                ? active : null;
    }

    @Fn("Read the current self-selected local desktop connection scope. Does not grant actions.")
    @Example("return workshop.desktop.scope()")
    public static String scope(ServerCall call) {
        var active = scopeFor(call);
        return active == null ? "" : "CWDS1|" + active.tuple();
    }

    public record Gap(@Doc("Current world generation returned by scope()") String world,
                      @Doc("Current owner UUID returned by scope()") String owner,
                      @Doc("Current dimension ID returned by scope()") String dimension,
                      @Doc("Exact registry ID") String item,
                      @Doc("Target quantity, 1 to 36000000") int target) {}

    @Fn("Read the enrolled companion's own current main inventory and hotbar; no history or writes.")
    @Example("return workshop.desktop.bag_gap('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002','minecraft:overworld','minecraft:iron_ingot',32)")
    public static String bag_gap(ServerCall call, Gap query) {
        var active = scopeFor(call);
        if (active == null || !WorkshopConfig.enabled(Feature.INVENTORY)
                || query == null || !active.matches(query.world(), query.owner(), query.dimension())
                || !BagTarget.valid(query.target()) || !Policy.registryId(query.item())) return "";
        var item = ResourceLocation.parse(query.item());
        if (!BuiltInRegistries.ITEM.containsKey(item)) return "";
        var companion = call.her();
        long quantity = WorkshopCommands.count(companion, item);
        return "CWDSB1|" + active.tuple() + "|" + quantity + "|" + query.target() + "|"
                + BagTarget.shortfall(quantity, query.target()) + "|" + companion.serverLevel().getGameTime();
    }

    public record Bound(@Doc("World generation") String world,
                        @Doc("Owner UUID") String owner, @Doc("Bound dimension") String dimension) {}

    public record Activity(@Doc("World generation") String world,
                           @Doc("Owner UUID") String owner,
                           @Doc("Bound dimension") String dimension,
                           @Doc("One activity, e.g. tonight, story, crew, album, machine, coach, recipe:minecraft:torch or plan:12:minecraft:torch") String topic) {}

    @Fn("Read one local activity or the first sale receipt, never journal text, solutions or authority to act.")
    @Example("return workshop.desktop.activity('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002','minecraft:overworld','wish')")
    public static String activity(ServerCall call, Activity query) {
        var active = scopeFor(call);
        if (active == null || query == null || query.topic() == null
                || !active.matches(query.world(), query.owner(), query.dimension())) return "";
        var player = call.her().serverLevel().getServer().getPlayerList().getPlayer(active.owner());
        String progress = switch (query.topic()) {
            case "tonight" -> Playbook.tonight(player);
            case "opening" -> ShopBook.openingReceipt(player);
            case "visit" -> ShopVisits.summary(player);
            case "wish" -> Wishes.summary(player);
            case "relay" -> BuildRelay.summary(player);
            case "skill" -> SkillNotebook.summary(player);
            case "journey" -> Journey.summary(player);
            case "factory" -> FactoryChallenge.summary(player);
            case "album" -> Album.summary(player);
            case "story" -> Story.summary(player);
            case "crew" -> Crew.summary(player);
            case "commission" -> Commission.summary(player);
            default -> DeskAdvice.read(player, query.topic());
        };
        if (progress.isEmpty()) return "";
        return "CWACT1|" + active.tuple() + "|" + query.topic() + "|" + progress;
    }

    public record Station(@Doc("World generation") String world,
                          @Doc("Paired owner UUID") String owner,
                          @Doc("Paired dimension ID") String dimension,
                          @Doc("Trusted source: local or qq") String source) {}

    public record Idea(@Doc("World generation") String world, @Doc("Owner UUID") String owner,
                       @Doc("Dimension ID") String dimension, @Doc("One-use receipt ticket") String ticket) {}

    @Fn("Claim one in-game suggestion explicitly budgeted for this visit. Never enables the service or permits action.")
    @Example("return workshop.desktop.idea('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002','minecraft:overworld','00000000-0000-0000-0000-000000000003')")
    public static String idea(ServerCall call, Idea q) {
        var scope = scopeFor(call);
        if (scope == null || q == null || !scope.matches(q.world, q.owner, q.dimension)) return "";
        var owner = call.her().serverLevel().getServer().getPlayerList().getPlayer(scope.owner);
        String note = BaseIdeas.claim(owner, q.ticket);
        return note.isEmpty() ? "" : "CWDI1|" + scope.tuple() + "|" + note;
    }

    public record StationStop(@Doc("World generation") String world,
                              @Doc("Paired owner UUID") String owner,
                              @Doc("Paired dimension ID") String dimension,
                              @Doc("Trusted source: local or qq") String source,
                              @Doc("Current shift revision, obtained by reading the station") String revision) {}

    @Fn("Read the owner's local base progress, without private notes or locations.")
    @Example("return workshop.desktop.base('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002','minecraft:overworld','local')")
    public static String base(ServerCall call, Station q) {
        var scope = scopeFor(call);
        if (scope == null || q == null || !scope.matches(q.world, q.owner, q.dimension)) return "";
        var owner = call.her().serverLevel().getServer().getPlayerList().getPlayer(scope.owner);
        if (!ShopCounter.authorized(owner)) return "";
        return "CWBA1|" + scope.tuple() + "|" + BaseReport.read(owner, q.source);
    }

    @Fn("Pause only the shift in the owner's latest read. Never starts or expands a grant.")
    @Example("return workshop.desktop.base_stop('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002','minecraft:overworld','local','00000000-0000-0000-0000-000000000003')")
    public static String base_stop(ServerCall call, StationStop q) {
        var scope = scopeFor(call);
        if (scope == null || q == null || !scope.matches(q.world, q.owner, q.dimension)) return "";
        var owner = call.her().serverLevel().getServer().getPlayerList().getPlayer(scope.owner);
        return "CWBP1|" + scope.tuple() + "|" + BaseReport.pause(owner, q.source, q.revision);
    }

    @Fn("Read the local owner's open stall: current villager offer, registered stock and actual sales. Never trades.")
    @Example("return workshop.desktop.shop('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002','minecraft:overworld')")
    public static String shop(ServerCall call, Bound query) {
        var active = scopeFor(call);
        if (active == null || query == null || !active.matches(query.world(), query.owner(), query.dimension())) return "";
        var player = call.her().serverLevel().getServer().getPlayerList().getPlayer(active.owner());
        if (!ShopCounter.authorized(player)) return "";
        var book = ShopBook.active(player);
        return book == null ? "CWSH1|" + active.tuple() + "|closed" : book.snapshot(player).wire(active.tuple());
    }

    @Fn("Report the follow epoch only when the current game owner separately allowed following.")
    @Example("return workshop.desktop.follow_allowed('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002','minecraft:overworld')")
    public static String follow_allowed(ServerCall call, Bound query) {
        var scope = scopeFor(call);
        if (scope == null || query == null || scope.follow.epoch == null
                || !scope.matches(query.world, query.owner, query.dimension)) return "";
        return "CWDFP1|" + scope.follow.epoch;
    }

    public record Segment(@Doc("World generation") String world,
                          @Doc("Owner UUID") String owner, @Doc("Bound dimension") String dimension,
                          @Doc("Keep 2 to 6 blocks from the owner") int distance,
                          @Doc("Current follow epoch") String epoch) {}

    @Fn("With explicit game consent, follow only the current bound owner for one two-game-second segment.")
    @Example("return workshop.desktop.follow('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002','minecraft:overworld',3,'00000000-0000-0000-0000-000000000003')")
    public static Pending<String> follow(ServerCall call, Segment query) {
        var scope = scopeFor(call);
        if (scope == null || query == null || !scope.matches(query.world, query.owner, query.dimension)
                || !scope.follow.permits(query.epoch) || query.distance < 2 || query.distance > 6) return Pending.of("");
        var companion = call.her();
        // The stock follow task uses the default non-altering RouteSpec in the pinned MineAI version.
        if (RouteSpec.defaults().changes() || scope.follow.moving != null || companion.isPassenger()
                || companion.containerMenu != companion.inventoryMenu
                || CompanionTickDispatcher.currentTaskFor(companion.getUUID()) != null) {
            return Pending.of("CWDF1|blocked");
        }
        var record = new FollowTaskRecord(call, query.distance, null, null, FOLLOW_TICKS);
        // Synchronous native task slot: no persisted replay and no delayed asynchronous path acceptance.
        var moving = new Active(record, companion.serverLevel().getServer().getTickCount() + FOLLOW_TICKS + 1L);
        scope.follow.moving = moving;
        try {
            TaskDispatch.runSync(companion, record, result -> {
                if (scope.follow.moving == moving) scope.follow.moving = null;
                moving.complete(!scope.follow.permits(query.epoch) ? "" : result.success() ? "CWDF1|done" : "CWDF1|blocked");
            });
        } catch (RuntimeException failure) {
            if (scope.follow.moving == moving) scope.follow.moving = null;
            moving.stop();
        }
        return moving.pending;
    }

    public record Halt(@Doc("World generation") String world,
                       @Doc("Owner UUID") String owner, @Doc("Bound dimension") String dimension,
                       @Doc("Follow epoch to stop and retire") String epoch) {}

    @Fn("Cancel only the current ourscraft follow segment and reject any later segment from its old epoch.")
    @Example("return workshop.desktop.stop('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002','minecraft:overworld','00000000-0000-0000-0000-000000000003')")
    public static String stop(ServerCall call, Halt query) {
        var scope = scopeFor(call);
        if (scope == null || query == null || !scope.matches(query.world, query.owner, query.dimension)
                || !scope.follow.permits(query.epoch)) return "";
        scope.follow.invalidate(true);
        return "CWDF1|stopped";
    }
}
