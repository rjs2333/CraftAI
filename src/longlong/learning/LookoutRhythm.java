package longlong.learning;

import java.util.ArrayDeque;
import java.util.Set;
import java.util.UUID;

/** One owner's live play session. Times are server ticks; no backlog survives a break. */
public final class LookoutRhythm {
    public enum Kind { CARE, WORK, MATERIAL }
    /** Both quieter settings keep the last place for danger. They never increase the old budget. */
    public enum Pace {
        NORMAL(3, 3), LESS(3, 2), RARE(6, 2);

        public final int minutes, limit;

        Pace(int minutes, int limit) {
            this.minutes = minutes;
            this.limit = limit;
        }
    }

    public record Notice(Kind kind, String key) {}
    public record Blockage(UUID revision, long receipt, String reason, long observed) {}

    private static final int SECOND = 20;
    private final ArrayDeque<Long> recent = new ArrayDeque<>();
    private long clearAt;
    private String risk;
    private long riskSince;
    private long warnAgainAt;
    private boolean warned;
    private Blockage work;
    private long stalledSince;
    private boolean mentioned;
    private String material;
    private long discovered;

    /** Drop unsent observations, not the rate limit. */
    public void clear() {
        risk = null;
        warned = false;
        work = null;
        material = null;
    }

    public void vitals(long now, double healthFraction, boolean shortOfAir, boolean burning, boolean fighting) {
        String current = shortOfAir ? "air" : burning ? "fire" : healthFraction <= 0.30 ? "low" : null;
        if (current != null || fighting) clearAt = now + 4 * SECOND;
        if (current == null && healthFraction >= 0.50) warned = false;
        if (current != null && risk == null) riskSince = now;
        risk = current;
    }

    /** A repeated read is not a second measurement. Never infer empty stock from a missing observation. */
    public void station(long now, Blockage next) {
        if (next == null || next.observed < 0 || next.observed > now || now - next.observed > 2 * SECOND) {
            work = null;
            return;
        }
        if (work == null || !work.revision.equals(next.revision) || work.receipt != next.receipt
                || !work.reason.equals(next.reason)) {
            stalledSince = now;
            mentioned = false;
        }
        work = next;
    }

    public void forgetMaterial() { material = null; }

    public void bag(long now, String newKind, Set<String> held) {
        if (material != null && !held.contains(material)) material = null;
        if (newKind != null) {
            material = newKind;
            discovered = now;
        }
    }

    public Notice next(long now, boolean busy) {
        return next(now, busy, Pace.NORMAL, true);
    }

    private Notice sent(long now, Kind kind, String key) {
        // Keep the last three even outside today's window: switching to a longer window
        // must still count them, and changing preferences must not buy another turn.
        if (recent.size() == Pace.NORMAL.limit) recent.removeFirst();
        recent.addLast(now);
        return new Notice(kind, key);
    }

    public Notice next(long now, boolean busy, Pace pace, boolean warn) {
        if (busy) return null;
        int used = 0;
        for (long at : recent) if (now - at < pace.minutes * 60 * SECOND) used++;
        if (used >= pace.limit) return null;
        long silence = recent.isEmpty() ? Long.MAX_VALUE : now - recent.getLast();
        if (risk != null) {
            // Muting warnings still keeps unrelated news out of a fight.
            if (!warn || warned || now < warnAgainAt || silence < 4 * SECOND
                    || now - riskSince < SECOND || now - riskSince >= 10 * SECOND)
                return null;
            warned = true;
            warnAgainAt = now + 30 * SECOND;
            return sent(now, Kind.CARE, risk);
        }
        if (now < clearAt || silence < 20 * SECOND || used >= pace.limit - 1) return null;
        if (work != null && !mentioned && now - work.observed <= 2 * SECOND && work.observed - stalledSince >= 4 * SECOND
                && now - stalledSince < 45 * SECOND) {
            mentioned = true;
            return sent(now, Kind.WORK, work.reason);
        }
        if (material == null || now - discovered >= 20 * SECOND) return null;
        var notice = sent(now, Kind.MATERIAL, material);
        material = null;
        return notice;
    }
}
