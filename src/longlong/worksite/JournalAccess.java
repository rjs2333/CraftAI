package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import java.util.UUID;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/** A read-only, owner-scoped view. No player, entity, container, session secret or grant crosses to the UI. */
public record JournalAccess(Peer peer, boolean cooperation, boolean shopEnabled, boolean baseEnabled,
                            Station station, Stall stall, int sales, int limit) {
    public enum Presence { NONE, MISSING, LOST, DOWN, AWAY, ELSEWHERE, HERE }
    public enum Right { OFF, SAVED, ON }
    public enum Counter { DISABLED, AWAY, UNAVAILABLE, READY }

    public record Peer(String tag, String name, String dimension, Presence presence, boolean live,
                       Right follow, Right delivery, boolean moving) {
        public boolean selected() { return presence != Presence.NONE; }
    }

    public record Stall(Component item, int reserve, Counter state) {}

    public record Station(JournalBusiness.Shop shop, JournalBusiness.Preferences preferences,
                          boolean remote, boolean ideas, int remaining) {}

    public static JournalAccess read(MinecraftServer server, UUID ownerId, ResourceKey<Level> dimension) {
        // Use the same owner/thread/dimension check and station terms as the business page.
        // Its read is available even when the switches required to issue a new grant are off.
        var business = JournalBusiness.read(server, ownerId, dimension).view();
        if (business == null) return null;
        var owner = server.getPlayerList().getPlayer(ownerId);
        boolean shopEnabled = ShopCounter.authorized(owner);
        Station station = null;
        if (business.shop() != null) {
            var book = BaseBook.find(owner);
            station = new Station(business.shop(), business.preferences(), book.qq, book.ideas != null,
                    BaseIdeas.remaining(book));
        }
        return new JournalAccess(peer(owner), WorkshopConfig.enabled(Feature.COOPERATION), shopEnabled,
                business.enabled(), station, stall(owner, shopEnabled), business.trades(), business.limit());
    }

    private static Peer peer(ServerPlayer owner) {
        var server = owner.serverLevel().getServer();
        var selected = DesktopConnectionPreferences.find(server, owner.getUUID());
        if (selected == null) return new Peer("", "", "", Presence.NONE, false, Right.OFF, Right.OFF, false);
        var entity = server.getPlayerList().getPlayer(selected.companion());
        String name = "";
        Presence presence;
        if (entity == null) {
            presence = Presence.MISSING;
        } else if (!(entity instanceof NumenPlayer body) || !owner.getUUID().equals(body.getOwnerUuid())) {
            presence = Presence.LOST;
        } else {
            name = body.getName().getString();
            if (!body.isAlive()) presence = Presence.DOWN;
            else if (body.serverLevel() != owner.serverLevel()) presence = Presence.AWAY;
            else if (body.resolveOwnerPlayer() != owner) presence = Presence.LOST;
            else if (!selected.dimension().equals(BaseOperations.dimension(owner))) presence = Presence.ELSEWHERE;
            else presence = Presence.HERE;
        }
        var link = DesktopScopeApi.journalLink(server, selected);
        return describe(selected, name, presence, link);
    }

    static Peer describe(DesktopConnectionPreferences.Selection selected, String name, Presence presence,
                         DesktopScopeApi.LocalLink link) {
        return new Peer(selected.companion().toString().substring(0, 8), name, selected.dimension(), presence,
                link != null, right(selected.follow(), link != null && link.follow()),
                right(selected.delivery(), link != null && link.delivery()), link != null && link.moving());
    }

    private static Right right(boolean saved, boolean active) {
        return active ? Right.ON : saved ? Right.SAVED : Right.OFF;
    }

    private static Stall stall(ServerPlayer owner, boolean enabled) {
        var book = ShopBook.existing(owner);
        // A saved product / reopening draft is not a chest grant.
        if (book == null || book.counter() == null) return null;
        var counter = book.counter();
        Counter state = !enabled ? Counter.DISABLED : !counter.inDimension(owner) ? Counter.AWAY
                : counter.available(owner) ? Counter.READY : Counter.UNAVAILABLE;
        return new Stall(ShopCommands.itemName(book.itemId()), book.reserve(), state);
    }

    /** Fixed routes only. The journal's confirmation and server handlers still own authorization. */
    public enum Action {
        SELECT("connect"), DISCONNECT("disconnect"),
        FOLLOW("allow-follow"), NO_FOLLOW("disallow-follow"),
        DELIVERY("allow-delivery"), NO_DELIVERY("disallow-delivery"),
        STOP("base stop"), CLOSE("shop close"), REVOKE("base revoke"),
        NO_ANNEX("base noannex"), CANCEL("base cancel"),
        REMOTE("base remote on"), NO_REMOTE("base remote off"),
        ONE("base ideas allow 1"), TWO("base ideas allow 2"), THREE("base ideas allow 3"),
        NO_IDEAS("base ideas off"),
        MEDIA("@media"), GAME_CHAT("@chat"), BUSINESS("@business"), CONNECT("@connect"),
        PERMISSIONS("@permissions"), HELP("@help/settings");

        public final String route;

        Action(String route) { this.route = route; }

        public boolean available(JournalAccess view) {
            if (this == HELP || this == MEDIA) return true;
            if (view == null) return false;
            var peer = view.peer;
            var site = view.station;
            return switch (this) {
                case SELECT -> view.cooperation;
                case DISCONNECT -> peer.selected();
                case FOLLOW -> peer.live && peer.follow == Right.OFF;
                case NO_FOLLOW -> peer.follow != Right.OFF;
                case DELIVERY -> peer.live && peer.delivery == Right.OFF;
                case NO_DELIVERY -> peer.delivery != Right.OFF;
                case STOP -> site != null && site.shop.open();
                case CLOSE -> view.stall != null || site != null && site.shop.open();
                case REVOKE -> site != null;
                case NO_ANNEX -> site != null && site.shop.plot() != null;
                case CANCEL -> site != null && site.shop.order().pending();
                case REMOTE -> site != null && !site.remote && view.baseEnabled && peer.live;
                case NO_REMOTE -> site != null && site.remote;
                case ONE, TWO, THREE -> site != null && site.shop.open() && !site.ideas && view.baseEnabled && peer.live;
                case NO_IDEAS -> site != null && site.ideas;
                case CONNECT, PERMISSIONS, BUSINESS, GAME_CHAT, MEDIA, HELP -> true;
            };
        }
    }
}
