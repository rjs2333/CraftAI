package longlong.worksite.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import longlong.worksite.JournalAccess;
import longlong.worksite.JournalAccess.Presence;
import longlong.worksite.JournalAccess.Right;
import longlong.worksite.JournalAccess.Station;
import longlong.worksite.JournalBusiness;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/** Keep observations, saved decisions and instructions distinct, including when no save is open. */
final class JournalAccessNotes {
    static final int INK = 0xFF392F27, GREEN = 0xFF125C56, MUTED = 0xFF715541, RUST = 0xFF943E27;

    record Note(Component text, int color) {}

    private final List<Note> lines = new ArrayList<>();

    static Component text(String key, Object... args) {
        return Component.translatableEscape("craftai.journal.connections." + key, args);
    }

    static String id(Enum<?> value) { return value.name().toLowerCase(Locale.ROOT); }

    private void add(int color, String key, Object... args) {
        lines.add(new Note(text(key, args), color));
    }

    static List<Note> page(JournalAccessScreen.Tab tab, JournalAccess view, String notice) {
        var notes = new JournalAccessNotes();
        if (view == null) notes.add(RUST, notice);
        if (tab == JournalAccessScreen.Tab.WORLD) {
            notes.world(view);
        } else if (tab == JournalAccessScreen.Tab.CHAT) {
            notes.chat(view);
        } else if (view != null) {
            switch (tab) {
                case PEER -> notes.peer(view);
                case SHOP -> notes.shop(view);
                case SITES -> notes.sites(view.station());
                case ADVICE -> notes.advice(view);
            }
        }
        return notes.lines;
    }

    private void peer(JournalAccess view) {
        var peer = view.peer();
        if (peer.selected()) {
            if (peer.name().isEmpty()) add(INK, "peer.saved", peer.tag());
            else add(INK, "peer.name", peer.name(), peer.tag());
            add(INK, "peer.dimension", peer.dimension());
            add(peer.presence() == Presence.HERE ? GREEN : RUST, "presence." + id(peer.presence()));
        } else {
            add(INK, "peer.none");
        }
        if (!view.cooperation()) add(RUST, "peer.disabled");
        else if (peer.selected()) add(peer.live() ? GREEN : RUST, peer.live() ? "peer.live" : "peer.idle");
        add(INK, "peer.grants", text("right." + id(peer.follow())), text("right." + id(peer.delivery())));
        if (peer.moving()) add(GREEN, "peer.moving");
        if (peer.follow() == Right.SAVED || peer.delivery() == Right.SAVED) add(MUTED, "peer.resume");
        add(MUTED, "peer.delivery");
        if (peer.selected()) {
            add(RUST, "peer.reselect");
            add(MUTED, "peer.forget");
        } else {
            add(MUTED, "peer.aim");
        }
    }

    private void world(JournalAccess view) {
        if (view != null) {
            add(view.peer().live() ? GREEN : RUST, view.peer().live() ? "world.ready" : "world.wait");
            if (view.peer().live() && view.station() != null)
                add(INK, view.shopEnabled() ? "world.local" : "world.no_read");
        }
        add(INK, "world.unknown");
        add(MUTED, "world.game");
        add(MUTED, "world.panel");
        add(MUTED, "world.import");
        add(MUTED, "world.confirm");
    }

    private void remote(JournalAccess view) {
        var site = view.station();
        if (site == null) {
            add(RUST, "remote.none");
        } else if (site.remote()) {
            if (!view.peer().live()) add(RUST, "remote.saved");
            else add(GREEN, view.shopEnabled() ? "remote.enabled" : "remote.no_read");
        } else {
            add(INK, "remote.disabled");
        }
        if (site != null && !view.baseEnabled()) add(RUST, "base.disabled");
        else if (site != null && !view.peer().live()) add(RUST, "remote.need_peer");
    }

    private void chat(JournalAccess view) {
        if (view != null) remote(view);
        add(INK, "chat.unknown");
        add(MUTED, "chat.limit");
        add(MUTED, "chat.game");
        add(MUTED, "chat.media");
    }

    private void shop(JournalAccess view) {
        var site = view.station();
        if (site == null) {
            add(INK, "base.none");
            add(view.baseEnabled() ? MUTED : RUST, view.baseEnabled() ? "sites.start" : "base.disabled");
        } else {
            var shop = site.shop();
            var product = shop.product();
            if (!shop.open()) add(RUST, "phase.paused");
            else if (!view.baseEnabled()) add(RUST, "phase.disabled");
            else add(GREEN, shop.departing() ? "phase.departure" : "phase.open");
            lines.add(new Note(shop.activity(), MUTED));
            add(INK, "base.price", product.name(), product.price(), product.keep());
            if (product.shared() != null)
                add(MUTED, "base.shared", product.shared(), product.sharedReserve());
            if (shop.order().pending()) add(INK, "base.order", shop.order().delivered(), shop.order().requested());
            if (!view.baseEnabled()) add(RUST, "base.disabled");
        }
        if (site != null || view.sales() > 0) add(INK, "base.limit", view.sales(), view.limit());
        if (site != null)
            lines.add(new Note(JournalBusiness.stockTerms(site.shop(), site.preferences(), view.limit()), MUTED));
        var stall = view.stall();
        if (stall == null) add(MUTED, "stall.none");
        else add(INK, "stall.grant", stall.item(), stall.reserve(), text("counter." + id(stall.state())));
        if (site != null || stall != null) add(MUTED, "base.stop");
        if (site != null) add(RUST, "base.revoke");
    }

    private static Component position(BlockPos pos) {
        return pos == null ? text("sites.unset") : Component.literal(pos.toShortString());
    }

    private void sites(Station site) {
        if (site == null) {
            add(INK, "base.none");
            add(MUTED, "sites.start");
            return;
        }
        var shop = site.shop();
        add(GREEN, "sites.dimension", shop.dimension());
        add(INK, "sites.goods", position(shop.goods()));
        add(INK, "sites.till", position(shop.till()));
        add(INK, "sites.bench", position(shop.bench()));
        var road = shop.road();
        if (road == null) add(INK, "sites.no_road");
        else {
            add(INK, "sites.road", position(road.start()), position(road.end()));
            add(MUTED, road.inspected() ? "sites.inspected" : "sites.lamps", road.lamps());
            lines.add(new Note(JournalBusiness.torchTerms(shop, site.preferences()), MUTED));
        }
        var annex = shop.plot();
        if (annex == null) add(INK, "sites.no_annex");
        else {
            add(INK, "sites.annex", position(annex.from()), position(annex.to()));
            var choice = site.preferences().annex();
            if (annex.built() > 0)
                add(MUTED, "sites.built", Component.translatable("craftai.command.base.annex." + annex.design()),
                        annex.built(), annex.count());
            if (annex.built() == 0 || choice.equals("off"))
                lines.add(new Note(JournalBusiness.text("build." + choice), MUTED));
            else if (annex.built() < annex.count() && !choice.equals("auto") && !choice.equals(annex.design()))
                lines.add(new Note(JournalBusiness.annexTerms(annex, site.preferences()), RUST));
        }
        if (shop.order().pending())
            add(RUST, "sites.order", shop.product().name(), shop.order().delivered(), shop.order().requested());
        add(MUTED, "sites.note");
    }

    private void advice(JournalAccess view) {
        remote(view);
        add(MUTED, "chat.limit");
        var site = view.station();
        if (site == null || !site.shop().open()) add(INK, "ideas.closed");
        else if (!site.ideas()) add(INK, "ideas.off");
        else if (!view.peer().live() || !view.baseEnabled()) add(RUST, "ideas.inactive");
        else if (site.remaining() == 0) add(INK, "ideas.pending");
        else add(GREEN, "ideas.remaining", site.remaining());
        add(RUST, "ideas.cost");
        add(MUTED, "ideas.expiry");
    }
}
