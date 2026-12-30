package ourscraft.trial;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import longlong.worksite.Album;
import longlong.worksite.StarJournal;
import longlong.worksite.StarJournal.Request;
import longlong.worksite.StarJournal.Row;
import longlong.worksite.StarJournal.Tab;
import longlong.worksite.StarJournal.View;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import static longlong.worksite.StarJournal.text;
import static ourscraft.trial.Trial.check;
import static ourscraft.trial.Trial.log;

/** Cross-check the visible journal against read-only, live server receipts. No save-file access. */
final class StarGraduateProof {
    static final String MATERIALS = "cross.materials", IGNITE = "cross.ignite", HOME = "cross.home";
    static final String NEXT = "trip.walk", CAPTION = "星灯亮起的那晚";
    private static final List<String> ACTS = List.of(MATERIALS, IGNITE, HOME);
    private final ServerPlayer player;
    private final Set<UUID> tickets = new HashSet<>();
    private UUID ticket;
    private BlockPos start;
    private long revision;
    private int finished;

    StarGraduateProof(ServerPlayer player) { this.player = player; }

    static Object read(Object target, String field) {
        try {
            var member = target.getClass().getDeclaredField(field);
            member.setAccessible(true);
            return member.get(target);
        } catch (ReflectiveOperationException e) { throw new AssertionError(field, e); }
    }

    private Object book(String name) {
        try {
            var get = Class.forName("longlong.worksite." + name).getDeclaredMethod("get", ServerPlayer.class, boolean.class);
            get.setAccessible(true);
            return get.invoke(null, player, false);
        } catch (ReflectiveOperationException e) { throw new AssertionError(name, e); }
    }

    private Object data() { return read(book("StarBook"), "data"); }

    void beforePickup(boolean inHatch) {
        var firsts = (Map<?, ?>) read(data(), "firsts");
        check(!firsts.containsKey("star") && !firsts.containsKey("star_craft")
                && (inHatch || !firsts.containsKey("star_altar")), "premature journal star credit " + firsts.keySet());
    }

    View view(Tab tab) {
        var level = player.serverLevel();
        var v = StarJournal.request(level.getServer(), player.getUUID(), level.dimension(),
                new Request(tab, "cross", "", "", 0, ""));
        check(v.tab() == tab && v.theme().equals("cross"), "journal unavailable " + tab);
        return v;
    }

    static boolean has(View v, String id) { return v.rows().stream().anyMatch(row -> row.id().equals(id)); }

    void gate(boolean open) {
        var history = view(Tab.HISTORY);
        var cross = view(Tab.THEMES);
        log("starsgraduate gate open=" + open + " history=" + history.rows().stream().map(Row::id).toList()
                + " cross=" + cross.rows().stream().map(Row::id).toList());
        check(has(history, "quest:" + StarGraduateFtb.STAR) == open && !has(history, "quest:" + StarGraduateFtb.AUTO)
                && has(cross, MATERIALS) == open && !has(cross, IGNITE) && !has(cross, HOME) && !has(cross, "cross.loop"),
                "FTB → cross mismatch open=" + open);
        history(history, 0);
        check(read(data(), "trip") == null && emptyAlbum(), "graduation needs a fresh journal and album");
    }

    void outputGate(boolean carrying) {
        var history = view(Tab.HISTORY);
        var cross = view(Tab.THEMES);
        log("starsgraduate output gate carrying=" + carrying + " cross=" + cross.rows().stream().map(Row::id).toList());
        check(has(history, "quest:" + StarGraduateFtb.STAR) && !has(history, "quest:" + StarGraduateFtb.AUTO)
                && !has(cross, "cross.loop") && has(cross, HOME) == carrying,
                "team production must neither unlock automation nor replace carrying the real star");
    }

    private static void site(Object site, BlockPos expected) {
        check(Level.OVERWORLD.location().toString().equals(read(site, "world"))
                && (long) read(site, "pos") == expected.asLong(), "expected overworld at " + expected.toShortString());
    }

    void accepted(String id, UUID team) {
        var data = data();
        var trip = read(data, "trip");
        check(trip != null && id.equals(read(trip, "id")) && !(boolean) read(trip, "paused")
                && (int) read(trip, "step") == 0 && !(boolean) read(trip, "away")
                && "".equals(read(trip, "ending")), "no fresh live ticket for " + id);
        start = player.blockPosition().immutable();
        site(read(trip, "start"), start);
        ticket = (UUID) read(trip, "ticket");
        check(ticket != null && tickets.add(ticket), "reused journal ticket: " + id);
        check(id.equals(NEXT) || team.equals(read(trip, "team")), "journal bound to the wrong FTB team");
        long after = (long) read(data, "revision");
        check(after > revision && finished == ((List<?>) read(data, "history")).size(), "accept revision/history " + id);
        log("starsgraduate ACCEPT " + id + " ticket=" + ticket + " revision=" + after
                + " overworld=" + start.toShortString() + " finished=" + finished);
        revision = after;
    }

    private Object active(String id) {
        var trip = read(data(), "trip");
        check(trip != null && id.equals(read(trip, "id")) && ticket.equals(read(trip, "ticket"))
                && !(boolean) read(trip, "paused"), "lost ticket " + id);
        site(read(trip, "start"), start);
        return trip;
    }

    void pending(String id) {
        check((int) read(active(id), "step") == 0, "premature progress on " + id);
    }

    boolean journey(int step, boolean away) {
        var trip = active(HOME);
        int actual = (int) read(trip, "step");
        check(actual <= step, "missed real homecoming step " + step + ", observed " + actual);
        if (actual != step || (boolean) read(trip, "away") != away) return false;
        double distance = Math.sqrt(start.distSqr(player.blockPosition()));
        check(player.level().dimension() == Level.OVERWORLD && (step == 0 ? distance >= 32 : distance < 6)
                && emptyAlbum(), "wrong trip position or premature photograph");
        log("starsgraduate HOME ticket=" + ticket + " step=" + actual + " away=" + away
                + " distance=" + distance + " star=1 album=empty");
        return true;
    }

    static void history(View v, int count) {
        var rows = v.rows().stream().filter(r -> r.id().startsWith("act:")).toList();
        check(rows.size() == count, "expected " + count + " acts, got " + rows);
        for (int n = 1; n <= count; n++) {
            var r = rows.get(count - n);
            check(r.id().equals("act:" + n) && r.title().equals(text("act", n,
                    text("card." + ACTS.get(n - 1) + ".title"))), "wrong history receipt " + r.id());
        }
    }

    boolean finish(String id) {
        var data = data();
        if (read(data, "trip") != null) {
            active(id);
            return false;
        }
        var receipts = (List<?>) read(data, "history");
        int n = finished + 1;
        check(ACTS.get(finished).equals(id) && receipts.size() == n && (int) read(data, "number") == n,
                "expected one new receipt for " + id);
        var receipt = receipts.getLast();
        check((int) read(receipt, "number") == n && id.equals(read(receipt, "id"))
                && "".equals(read(receipt, "ending")), "incorrect receipt " + id);
        check(start.equals(player.blockPosition()), "receipt not at the accepted site");
        site(read(receipt, "place"), start);
        var v = view(Tab.HISTORY);
        history(v, n);
        check(v.revision() > revision && has(v, "quest:" + StarGraduateFtb.STAR), "no updated star history " + id);
        log("starsgraduate FINISH act:" + n + " " + id + " ticket=" + ticket + " revision=" + v.revision()
                + " day=" + read(receipt, "day") + " overworld=" + start.toShortString());
        revision = v.revision();
        finished = n;
        return true;
    }

    private boolean emptyAlbum() {
        var album = book("AlbumBook");
        return album == null || ((List<?>) read(album, "entries")).isEmpty();
    }

    void album(BlockPos location) {
        var album = book("AlbumBook");
        check(album != null && player.getUUID().equals(read(album, "owner"))
                && "minecraft:overworld".equals(read(album, "dimension")), "album owner or dimension");
        var pages = (List<?>) read(album, "entries");
        check(pages.size() == 1, "expected one album entry, got " + pages.size());
        var e = pages.getFirst();
        check((int) read(e, "id") == 1 && ((Album.Ref) read(e, "ref")).code().equals("H")
                && CAPTION.equals(read(e, "title")) && (long) read(e, "until") == 0
                && location.equals(read(e, "place")) && location.equals(player.blockPosition()), "wrong place page H1");
        var photo = (Album.Photo) read(e, "photo");
        check(photo != null, "missing album photograph");
        var rgb = photo.rgb();
        int different = 0;
        for (int i = 3; i < rgb.length; i += 3) {
            if (rgb[i] != rgb[0] || rgb[i + 1] != rgb[1] || rgb[i + 2] != rgb[2]) different++;
        }
        check(rgb.length == 112 * 72 * 3 && different > 0, "blank album photograph");
        log("starsgraduate ALBUM H1 title=" + CAPTION + " overworld=" + location.toShortString()
                + " until=0 photo=112x72 rgb=" + rgb.length + " variedPixels=" + different);
    }
}
