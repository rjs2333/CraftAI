import java.util.Set;
import java.util.UUID;
import longlong.learning.LookoutRhythm;
import longlong.learning.LookoutRhythm.Blockage;
import longlong.learning.LookoutRhythm.Kind;
import longlong.learning.LookoutRhythm.Notice;
import longlong.learning.LookoutRhythm.Pace;

public final class LookoutRhythmTest {
    private static final UUID SHIFT = new UUID(0, 1);

    public static void main(String[] args) {
        stableWork();
        attentionAndExpiry();
        urgentOnly();
        budget();
        quieterBudgets();
        dangerOff();
    }

    private static Blockage measured(long at) {
        return new Blockage(SHIFT, 2, "tillfull", at);
    }

    private static void stableWork() {
        var r = new LookoutRhythm();
        for (int t = 0; t <= 4000; t += 5) {
            r.station(t, measured(t / 40 * 40));
            if (t == 80) r.bag(t, "coal", Set.of("coal"));
            assert java.util.Objects.equals(r.next(t, false), t == 80 ? new Notice(Kind.WORK, "tillfull") : null);
        }
        r.station(4005, null);
        r.station(4040, measured(4040));
        r.station(4120, measured(4040)); // stale, no live confirmation
        assert r.next(4120, false) == null;
        r.station(4160, measured(4160));
        r.station(4240, new Blockage(SHIFT, 3, "tillfull", 4240));
        assert r.next(4240, false) == null;
        var replacement = new UUID(0, 2);
        r.station(4320, new Blockage(replacement, 3, "tillfull", 4320));
        assert r.next(4320, false) == null;
        r.station(4400, new Blockage(replacement, 3, "tillfull", 4400));
        assert r.next(4400, true) == null;
        r.station(4405, null); // cancelled while chatting
        assert r.next(4405, false) == null;
        r.station(4440, measured(4440));
        r.station(4520, measured(4520));
        assert r.next(4520, false).kind() == Kind.WORK;
    }

    private static void attentionAndExpiry() {
        var r = new LookoutRhythm();
        r.bag(0, "coal", Set.of("coal"));
        assert r.next(1, true) == null;
        r.bag(5, null, Set.of()); // no longer held
        assert r.next(5, false) == null;
        r.bag(10, "diamond", Set.of("diamond"));
        for (int t = 10; t < 1000; t += 5) {
            r.station(t, measured(t));
            assert r.next(t, t < 910) == null; // no backlog after a long chat
        }
        r.bag(1000, "iron_ingot", Set.of("iron_ingot"));
        r.vitals(1000, 0.9, false, false, true);
        assert r.next(1079, false) == null;
        assert r.next(1080, false).equals(new Notice(Kind.MATERIAL, "iron_ingot"));
        r.bag(1180, "coal", Set.of("coal"));
        r.clear(); // quiet, sleep, permission loss or dimension change
        assert r.next(1480, false) == null;
    }

    private static void urgentOnly() {
        var r = new LookoutRhythm();
        r.station(0, measured(0));
        r.station(80, measured(80));
        r.vitals(80, 0.30, false, false, false);
        assert r.next(80, false) == null; // suppress lower priorities even before warning
        r.vitals(100, 0.20, false, false, false);
        assert r.next(100, true) == null;
        assert r.next(110, false).equals(new Notice(Kind.CARE, "low"));
        r.vitals(130, 0.35, false, false, false);
        r.vitals(160, 0.20, true, false, true);
        assert r.next(200, false) == null; // same incident; health never recovered
        r.vitals(215, 0.50, false, false, false);
        r.vitals(230, 0.20, true, true, true);
        assert r.next(250, false) == null; // a new incident, but still in the safety cooldown
        assert r.next(710, false) == null; // too late to interrupt
        r.vitals(720, 1, false, false, false);
        r.vitals(730, 0.20, true, true, false);
        assert r.next(750, false).equals(new Notice(Kind.CARE, "air"));
    }

    private static void budget() {
        var r = new LookoutRhythm();
        r.bag(0, "coal", Set.of("coal"));
        assert r.next(0, false).kind() == Kind.MATERIAL;
        r.bag(50, "iron_ingot", Set.of("iron_ingot"));
        assert r.next(399, false) == null;
        assert r.next(400, false).kind() == Kind.MATERIAL;
        r.bag(800, "diamond", Set.of("diamond"));
        assert r.next(800, false) == null;
        r.vitals(810, 1, false, true, false);
        assert r.next(830, false).equals(new Notice(Kind.CARE, "fire"));
        r.vitals(840, 1, false, false, false);
        r.vitals(950, 0.3, false, false, false);
        assert r.next(975, false) == null;
        r.vitals(1000, 1, false, false, false);
        r.bag(3900, "quartz", Set.of("quartz"));
        assert r.next(3999, false) == null;
        assert r.next(4000, false).kind() == Kind.MATERIAL;
    }

    private static void quieterBudgets() {
        var r = new LookoutRhythm();
        r.bag(0, "coal", Set.of("coal"));
        assert r.next(0, false, Pace.NORMAL, true).kind() == Kind.MATERIAL;
        r.bag(400, "quartz", Set.of("quartz"));
        assert r.next(400, false, Pace.LESS, true) == null; // only the danger slot remains
        r.vitals(420, .2, false, false, false);
        assert r.next(440, false, Pace.LESS, true).kind() == Kind.CARE;
        r.clear();
        assert r.next(4050, false, Pace.NORMAL, true) == null;
        r.bag(4055, "diamond", Set.of("diamond"));
        assert r.next(4055, false, Pace.RARE, true) == null; // earlier tips still count in six minutes
        r.bag(7635, "redstone", Set.of("redstone"));
        assert r.next(7635, false, Pace.RARE, true) == null;
        assert r.next(7640, false, Pace.RARE, true).key().equals("redstone");
    }

    private static void dangerOff() {
        var r = new LookoutRhythm();
        r.bag(0, "diamond", Set.of("diamond"));
        r.vitals(0, 1, true, false, false);
        assert r.next(25, false, Pace.LESS, false) == null;
        r.vitals(30, 1, false, false, false);
        assert r.next(79, false, Pace.LESS, false) == null;
        assert r.next(80, false, Pace.LESS, false).kind() == Kind.MATERIAL; // muted risk spent no slot
    }
}
