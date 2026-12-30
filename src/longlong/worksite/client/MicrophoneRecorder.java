package longlong.worksite.client;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;
import longlong.gamechat.TogetherVad;
import longlong.gamechat.WavCodec;

/** Manual holds keep their full draft. An opted-in local input yields at most
 * one VAD segment before the device is closed and consent is checked again. */
final class MicrophoneRecorder {
    record Capture(byte[] wav, boolean reachedHostLimit) {}

    private final AtomicBoolean holding = new AtomicBoolean(true);
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private final CompletableFuture<Capture> result;
    private volatile TogetherVad vad;
    private volatile boolean capturing;

    MicrophoneRecorder(Executor worker) {
        result = CompletableFuture.supplyAsync(() -> record(null, () -> true), worker);
    }

    MicrophoneRecorder(Executor worker, Mixer.Info input, BooleanSupplier permitted) {
        java.util.Objects.requireNonNull(input);
        result = CompletableFuture.supplyAsync(() -> record(input, permitted), worker);
    }

    // Enumerate only on the device picker's explicit request, without opening a line.
    static List<Mixer.Info> inputs() {
        return Arrays.stream(AudioSystem.getMixerInfo()).filter(info -> {
            String name = info.getName().toLowerCase(Locale.ROOT);
            if (name.matches(".*(loopback|stereo mix|what u hear|monitor of|sound capture driver|立体声混音|立體聲混音|回环录音|主声音捕获驱动程序).*")) return false;
            return Arrays.stream(AudioSystem.getMixer(info).getTargetLineInfo())
                    .anyMatch(line -> TargetDataLine.class.isAssignableFrom(line.getLineClass()));
        }).toList();
    }

    boolean speaking() { return vad != null && vad.speaking(); }
    boolean capturing() { return capturing; }
    CompletableFuture<Capture> result() { return result; }

    void release() { holding.set(false); }
    void cancel() { cancelled.set(true); holding.set(false); }

    private Capture record(Mixer.Info input, BooleanSupplier permitted) {
        if (cancelled.get() || !permitted.getAsBoolean()) throw new CancellationException();
        TargetDataLine line = null;
        try {
            line = open(input);
            if (cancelled.get() || !permitted.getAsBoolean()) throw new CancellationException();
            AudioFormat format = line.getFormat();
            if (input != null) vad = new TogetherVad((int)format.getSampleRate(), format.getChannels());
            int frame = format.getFrameSize();
            int max = (WavCodec.MAX_WAV_BYTES - WavCodec.HEADER_BYTES) / frame * frame;
            ByteArrayOutputStream pcm = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192 / frame * frame];
            boolean limit = false;
            if (holding.get()) {
                line.start();
                capturing = true;
            }
            // Do not wait indefinitely on a blocking native read when a key is released.
            // One worker owns and closes the device; the render/input thread only sets flags.
            while (holding.get() && !cancelled.get()) {
                if (!permitted.getAsBoolean()) throw new CancellationException();
                int remaining = max - pcm.size();
                if (remaining == 0) { limit = true; break; }
                int available = Math.min(Math.min(line.available(), buffer.length), remaining);
                available = available / frame * frame;
                if (available == 0) {
                    LockSupport.parkNanos(10_000_000L);
                    continue;
                }
                int count = line.read(buffer, 0, available);
                if (count <= 0) continue;
                if (vad == null) pcm.write(buffer, 0, count);
                else {
                    byte[] segment = vad.accept(buffer, count);
                    if (segment != null) return new Capture(segment, false);
                    if (vad.tooLong()) return new Capture(new byte[0], true);
                }
            }
            if (cancelled.get()) throw new CancellationException();
            byte[] samples = pcm.toByteArray();
            if (samples.length == 0) throw new IllegalStateException("No microphone samples captured; hold the voice key while speaking");
            return new Capture(WavCodec.encodePcm16(samples, (int) format.getSampleRate(), format.getChannels()), limit);
        } catch (LineUnavailableException error) {
            throw new IllegalStateException("Microphone unavailable: " + error.getMessage(), error);
        } finally {
            capturing = false;
            if (line != null) {
                try { line.stop(); } finally { line.close(); }
            }
        }
    }

    private static TargetDataLine open(Mixer.Info input) throws LineUnavailableException {
        Exception last = null;
        // 16k mono matches SenseVoice. Common physical devices may instead expose 48k or 44.1k.
        for (int channels : new int[]{1, 2}) for (int rate : new int[]{16000, 48000, 44100}) {
            AudioFormat format = new AudioFormat(rate, 16, channels, true, false);
            DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);
            TargetDataLine line = null;
            try {
                line = (TargetDataLine) (input == null ? AudioSystem.getLine(info) : AudioSystem.getMixer(input).getLine(info));
                line.open(format);
                return line;
            } catch (IllegalArgumentException | LineUnavailableException failure) {
                last = failure;
                if (line != null) line.close();
            }
        }
        throw new LineUnavailableException(last == null ? "No input device" : last.getMessage());
    }
}
