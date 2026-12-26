package longlong.gamechat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Playback adapter for the desktop pet's existing engine result and its real voice bank.
 * There is deliberately no text-to-phoneme algorithm, voice model, or generated voice here. */
public final class HostSpeech {
    private HostSpeech() {}

    public record Unit(int at, String key, int tone, boolean stress, boolean weak, int pos, int of, String end) {}
    public record Slice(double offsetSeconds, double durationSeconds) {}
    public record Plan(List<Unit> units, double bankHz, Map<String, Slice> bank, double pitchHz, double unitsPerSecond) {
        public Plan {
            units = List.copyOf(Objects.requireNonNull(units));
            bank = Map.copyOf(Objects.requireNonNull(bank));
            if (!positive(bankHz) || !positive(pitchHz) || !positive(unitsPerSecond))
                throw new IllegalArgumentException("Invalid desktop-pet playback settings");
        }
    }

    private static boolean positive(double number) { return Double.isFinite(number) && number > 0; }

    private record Clip(long start, long end, int sourceStart, int sourceFrames, double rate, double gain) {}

    /** These are the existing pet player's phrase pause durations, in seconds. */
    private static double pause(String marks) {
        double result = 0;
        if (marks != null) for (int i = 0; i < marks.length(); ++i) {
            result += switch (marks.charAt(i)) {
                case ',', '，', '、' -> .14;
                case ':', '：', ';', '；' -> .2;
                case '.', '。' -> .45;
                case '!', '！', '?', '？' -> .5;
                case '…' -> .3;
                case '~', '～' -> .1;
                default -> 0;
            };
        }
        return result;
    }

    public static Timeline timeline(short[] bankPcm, int rate, int channels, Plan plan) {
        if (rate <= 0 || channels <= 0 || bankPcm.length % channels != 0)
            throw new IllegalArgumentException("Invalid decoded voice bank PCM");
        List<Clip> clips = new ArrayList<>();
        int bankFrames = bankPcm.length / channels;
        long previousStart = 0, previousEnd = 0, earliest = 0, totalEnd = 0;
        boolean first = true;
        double baseRate = plan.pitchHz() / plan.bankHz();
        long interval = Math.max(1, Math.round(rate / plan.unitsPerSecond()));
        for (Unit unit : plan.units()) {
            Slice slice = plan.bank().get(unit.key());
            // The original pet also skips absent unit keys. It does not synthesize replacements.
            if (slice == null) continue;
            if (!Double.isFinite(slice.offsetSeconds()) || slice.offsetSeconds() < 0 || !positive(slice.durationSeconds()))
                throw new IllegalArgumentException("Invalid host voice bank slice: " + unit.key());
            long sourceAt = Math.round(slice.offsetSeconds() * rate);
            long sourceLength = Math.round(slice.durationSeconds() * rate);
            if (sourceAt >= bankFrames || sourceLength <= 0 || sourceAt < 0)
                throw new IllegalArgumentException("Host unit falls outside the installed voice bank: " + unit.key());
            int frames = (int) Math.min(sourceLength, bankFrames - sourceAt);

            // Playback-rate adjustment of the original recorded syllables, not synthesis.
            double playbackRate = baseRate * Math.pow(2, (unit.stress() ? 1.0 : 0.0) / 12.0);
            if (!positive(playbackRate)) throw new IllegalArgumentException("Invalid speech playback rate");
            long duration = Math.max(1, (long) Math.ceil(frames / playbackRate));
            long start = first ? 0 : Math.max(previousStart + interval, earliest);
            long end = Math.addExact(start, duration);
            double gain = unit.end() != null && (unit.end().contains("!") || unit.end().contains("！")) ? .567 : .45;
            clips.add(new Clip(start, end, (int) sourceAt, frames, playbackRate, gain));
            previousStart = start;
            previousEnd = Math.max(previousEnd, end);
            totalEnd = Math.max(totalEnd, end);
            if (unit.pos() == unit.of() - 1) earliest = previousEnd + Math.round(pause(unit.end()) * rate);
            first = false;
        }
        return new Timeline(bankPcm, channels, clips, totalEnd);
    }

    /** A streaming PCM mixer. It keeps only one output packet in memory even for long replies. */
    public static final class Timeline {
        private final short[] source;
        private final int channels;
        private final List<Clip> clips;
        private final long totalFrames;
        private final List<Clip> active = new ArrayList<>();
        private int nextClip;
        private long position;

        private Timeline(short[] source, int channels, List<Clip> clips, long totalFrames) {
            this.source = source;
            this.channels = channels;
            this.clips = clips;
            this.totalFrames = totalFrames;
        }

        public long totalFrames() { return totalFrames; }
        public int scheduledUnits() { return clips.size(); }
        public boolean done() { return position >= totalFrames; }

        /** Little endian signed 16-bit PCM; overlapping units are mixed and saturated. */
        public byte[] next(int maximumFrames, float volume) {
            if (maximumFrames <= 0) throw new IllegalArgumentException("Expected a positive packet length");
            int frames = (int) Math.min(maximumFrames, totalFrames - position);
            float[] mixed = new float[frames * channels];
            long end = position + frames;
            while (nextClip < clips.size() && clips.get(nextClip).start() < end) active.add(clips.get(nextClip++));
            active.removeIf(clip -> clip.end() <= position);
            for (Clip clip : active) {
                long from = Math.max(position, clip.start()), to = Math.min(end, clip.end());
                for (long t = from; t < to; t++) {
                    double offset = (t - clip.start()) * clip.rate();
                    int local = Math.min(clip.sourceFrames() - 1, (int) offset);
                    int a = (clip.sourceStart() + local) * channels;
                    int b = (clip.sourceStart() + Math.min(local + 1, clip.sourceFrames() - 1)) * channels;
                    int target = (int) (t - position) * channels;
                    double fraction = offset - Math.floor(offset);
                    for (int c = 0; c < channels; c++) {
                        mixed[target + c] += (float) ((source[a + c] * (1 - fraction) + source[b + c] * fraction) * clip.gain());
                    }
                }
            }
            byte[] bytes = new byte[mixed.length * 2];
            for (int i = 0; i < mixed.length; ++i) {
                int value = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(mixed[i] * volume)));
                bytes[i * 2] = (byte) value;
                bytes[i * 2 + 1] = (byte) (value >>> 8);
            }
            position = end;
            return bytes;
        }
    }
}
