package longlong.worksite;

import java.util.UUID;
import longlong.worksite.JournalAccess.Action;
import longlong.worksite.JournalAccess.Counter;
import longlong.worksite.JournalAccess.Peer;
import longlong.worksite.JournalAccess.Presence;
import longlong.worksite.JournalAccess.Right;
import longlong.worksite.JournalAccess.Stall;
import longlong.worksite.JournalAccess.Station;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/** Pure permission-page decisions; no World client, game session, account or network is opened. */
public final class JournalAccessTest {
    private static final UUID OWNER = new UUID(0, 1);
    private static final UUID COMPANION = UUID.fromString("12345678-0000-0000-0000-000000000002");
    private static final String DIM = "minecraft:overworld";

    private static Station station(boolean open, boolean remote, boolean checking) {
        var product = new JournalBusiness.Product(Component.literal("paper"), 24, 3, 3,
                null, 0, -1, 0, null);
        var plot = new JournalBusiness.Plot(new BlockPos(2, 65, 0), new BlockPos(4, 67, 0), "auto", 0, 0);
        var order = new JournalBusiness.Order(1, 8, 4, false);
        var shop = new JournalBusiness.Shop(DIM, new BlockPos(0, 64, 0), new BlockPos(1, 64, 0),
                new BlockPos(0, 64, 1), null, plot, open, false, Component.empty(), "balance",
                product, order, 0, 0);
        return new Station(shop, JournalBusiness.Preferences.DEFAULT, remote, checking, 0);
    }

    private static void savedIsNotLive(DesktopConnectionPreferences store) {
        for (var presence : new Presence[]{Presence.MISSING, Presence.LOST, Presence.DOWN,
                Presence.AWAY, Presence.ELSEWHERE, Presence.HERE}) {
            var peer = JournalAccess.describe(store.selection(), "", presence, null);
            assert peer.selected() && peer.tag().equals("12345678") && peer.dimension().equals(DIM);
            assert !peer.live() && !peer.moving();
            assert peer.follow() == Right.SAVED && peer.delivery() == Right.SAVED;
            var view = new JournalAccess(peer, false, false, false, station(true, true, true), null, 1, 2);
            for (var action : new Action[]{Action.NO_FOLLOW, Action.NO_DELIVERY, Action.DISCONNECT,
                    Action.STOP, Action.CLOSE, Action.NO_ANNEX, Action.CANCEL, Action.REVOKE,
                    Action.NO_IDEAS, Action.NO_REMOTE}) assert action.available(view) : action;
            for (var action : new Action[]{Action.SELECT, Action.FOLLOW, Action.DELIVERY,
                    Action.REMOTE, Action.ONE, Action.TWO, Action.THREE}) assert !action.available(view) : action;
        }
    }

    private static void liveDecisions(Peer peer) {
        var open = new JournalAccess(peer, true, true, true, station(true, false, false), null, 1, 2);
        assert Action.REMOTE.available(open) && !Action.NO_REMOTE.available(open);
        assert Action.ONE.available(open) && Action.TWO.available(open) && Action.THREE.available(open);
        assert !Action.NO_IDEAS.available(open);
        // Pending pairing and a final request in flight both report zero; neither may hide the off switch.
        var pending = new JournalAccess(peer, true, true, true, station(true, false, true), null, 1, 2);
        assert pending.station().remaining() == 0 && Action.NO_IDEAS.available(pending);
        assert !Action.ONE.available(pending);
        var closed = new JournalAccess(peer, true, true, true, station(false, true, false), null, 1, 2);
        assert !Action.ONE.available(closed) && Action.NO_REMOTE.available(closed);
        assert !Action.STOP.available(closed) && Action.REVOKE.available(closed);
        var disabled = new JournalAccess(peer, true, false, false, station(true, false, false), null, 1, 2);
        assert !Action.REMOTE.available(disabled) && !Action.ONE.available(disabled);
        assert Action.STOP.available(disabled) && Action.REVOKE.available(disabled);
        var stall = new Stall(Component.literal("paper"), 3, Counter.DISABLED);
        var manual = new JournalAccess(peer, true, false, false, null, stall, 1, 2);
        assert Action.CLOSE.available(manual) && !Action.STOP.available(manual) && !Action.REVOKE.available(manual);
    }

    public static void main(String[] args) {
        var store = new DesktopConnectionPreferences();
        store.select(OWNER, COMPANION, DIM);
        store.follow(OWNER, true);
        store.delivery(OWNER, true);
        savedIsNotLive(store);
        var live = JournalAccess.describe(store.selection(), "Fish", Presence.HERE,
                new DesktopScopeApi.LocalLink(true, true, true));
        assert live.live() && live.moving() && live.follow() == Right.ON && live.delivery() == Right.ON;
        liveDecisions(live);

        store.select(OWNER, COMPANION, DIM);
        var readOnly = JournalAccess.describe(store.selection(), "Fish", Presence.HERE,
                new DesktopScopeApi.LocalLink(false, false, false));
        var fresh = new JournalAccess(readOnly, true, true, true, null, null, 0, 2);
        assert Action.FOLLOW.available(fresh) && Action.DELIVERY.available(fresh);
        assert !Action.NO_FOLLOW.available(fresh) && !Action.NO_DELIVERY.available(fresh);
        assert !Action.CLOSE.available(fresh) && !Action.REMOTE.available(fresh);
        assert Action.HELP.available(null) && Action.MEDIA.available(null);
        for (var action : Action.values()) {
            if (!action.route.startsWith("@")) assert !action.available(null) : action;
        }
    }
}
