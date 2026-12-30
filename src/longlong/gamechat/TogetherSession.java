package longlong.gamechat;

import java.util.List;

/** One explicit, non-persistent grant. Times are monotonic milliseconds.
 * The audio worker only reads live(); client callbacks own all transitions. */
public final class TogetherSession {
    public enum Stage { IDLE, TRANSCRIBING, WAITING }
    public enum VoiceLimit { NONE, NO_SPEECH, ATTEMPTS, SENT }

    /** Local ceilings only. Neither a device nor permission to share belongs here. */
    public record Limits(int intervalSeconds, int views, int minutes, int voices, int attempts) {
        public static final int MIN_INTERVAL = 31, MAX_MINUTES = 10, MAX_INTERVAL = MAX_MINUTES * 60;
        public static final int MAX_VIEWS = 6, MAX_VOICES = 24, MAX_ATTEMPTS = 32;
        public static final Limits DEFAULT = new Limits(MIN_INTERVAL, MAX_VIEWS, MAX_MINUTES, MAX_VOICES, MAX_ATTEMPTS);

        public Limits {
            if (intervalSeconds < MIN_INTERVAL || intervalSeconds > MAX_INTERVAL
                    || views < 1 || views > MAX_VIEWS || minutes < 1 || minutes > MAX_MINUTES
                    || voices < 1 || voices > MAX_VOICES || attempts < 1 || attempts > MAX_ATTEMPTS)
                throw new IllegalArgumentException("Sharing limits out of range");
        }

        // Preserve the original five-second margin before World expires the session.
        public long durationMillis() { return Math.min(595_000L, minutes * 60_000L); }
        public boolean canRepeat() { return views > 1 && intervalSeconds * 1000L < durationMillis(); }
    }

    private final long intervalMillis;
    private final long expires;
    private volatile long localDeadline, worldDeadline;
    private volatile boolean closed;
    private int views, voices, attempts, misses, sequence;
    private long sampleAt, listenAt, retryAt;
    private List<String> lastView;
    private TogetherFrame lastFrame;
    private Stage stage = Stage.IDLE;

    public TogetherSession(boolean watch, boolean continuous, boolean voice, long now) {
        this(watch, continuous, voice, now, Limits.DEFAULT);
    }

    public TogetherSession(boolean watch, boolean continuous, boolean voice, long now, Limits limits) {
        if ((!watch && !voice) || (continuous && !watch)) throw new IllegalArgumentException("Select a mode first");
        views = watch ? (continuous ? limits.views() : 1) : 0;
        voices = voice ? limits.voices() : 0;
        attempts = voice ? limits.attempts() : 0;
        intervalMillis = limits.intervalSeconds() * 1000L;
        expires = now + limits.durationMillis();
        sampleAt = listenAt = retryAt = now;
        localDeadline = now + 1500;
        worldDeadline = now + 3500;
    }

    public boolean live(long now) {
        return !closed && now < expires && now < localDeadline && now < worldDeadline;
    }
    public void checkedLocal(long now) { if (live(now)) localDeadline = now + 1500; }
    public void checkedWorld(long now) { if (live(now)) worldDeadline = now + 3500; }
    public void close() { closed = true; lastView = null; lastFrame = null; }
    public Stage stage() { return stage; }
    public int views() { return views; }
    public int voices() { return voices; }
    public int attempts() { return attempts; }
    public int remainingSeconds(long now) { return (int)Math.max(0, (expires - now + 999) / 1000); }
    public VoiceLimit voiceLimit() {
        if (voices == 0) return VoiceLimit.SENT;
        if (misses >= 3) return VoiceLimit.NO_SPEECH;
        return attempts == 0 ? VoiceLimit.ATTEMPTS : VoiceLimit.NONE;
    }
    public boolean spent() { return views == 0 && voiceLimit() != VoiceLimit.NONE && stage == Stage.IDLE; }

    public boolean inspect(long now) {
        return views > 0 && stage == Stage.IDLE && live(now) && now >= sampleAt;
    }

    /** No send slot is consumed for an unchanged or entirely unknown view. */
    public int offerView(List<String> cells, TogetherFrame frame, long now) {
        if (!inspect(now)) return 0;
        // Even an unchanged or unreadable block sample must respect the chosen interval.
        sampleAt = now + intervalMillis;
        if (cells.size() != 9 || cells.stream().allMatch("?"::equals)) return 0;
        if (cells.equals(lastView) && (frame == null || !frame.changedFrom(lastFrame))) return 0;
        lastView = List.copyOf(cells);
        lastFrame = frame;
        views--;
        stage = Stage.WAITING;
        return ++sequence;
    }

    public void suppressEcho(long now) { listenAt = now + 1000; }
    public int retrySeconds(long now) { return (int)Math.max(0, (retryAt - now + 999) / 1000); }
    public boolean listen(long now) {
        return voiceLimit() == VoiceLimit.NONE && stage == Stage.IDLE && live(now) && now >= listenAt && now >= retryAt;
    }
    public int beginVoice(long now) {
        if (!listen(now)) return 0;
        attempts--;
        stage = Stage.TRANSCRIBING;
        return ++sequence;
    }
    public boolean recognized(int ticket, boolean hasText, long now) {
        if (!live(now) || stage != Stage.TRANSCRIBING || sequence != ticket) return false;
        if (!hasText) {
            // World returns blank for both silence and a short-term repeat.
            // Backoff is independent of the playback echo guard.
            retryAt = now + (++misses == 1 ? 1000 : 4000);
            stage = Stage.IDLE;
            return false;
        }
        misses = 0;
        voices--;
        stage = Stage.WAITING;
        return true;
    }
    public void settled(long now) {
        if (live(now) && stage == Stage.WAITING) stage = Stage.IDLE;
    }
}
