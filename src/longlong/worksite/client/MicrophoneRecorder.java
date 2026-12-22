package longlong.worksite.client;

import java.io.ByteArrayOutputStream;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.TargetDataLine;
import longlong.gamechat.WavCodec;

/** Captures only while the user is holding the explicitly bound key or mouse button. */
final class MicrophoneRecorder {
    record Capture(byte[] wav, boolean reachedHostLimit) {}

    private final AtomicBoolean holding = new AtomicBoolean(true);
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private final CompletableFuture<Capture> result;

    MicrophoneRecorder(Executor worker) {
        result = CompletableFuture.supplyAsync(this::record, worker);
    }

    CompletableFuture<Capture> result() { return result; }

    void release() { holding.set(false); }
    void cancel() { cancelled.set(true); holding.set(false); }

    private Capture record() {
        if (cancelled.get()) throw new CancellationException();
        TargetDataLine line = null;
        try {
            line = open();
            if (cancelled.get()) throw new CancellationException();
            AudioFormat format = line.getFormat();
            int frame = format.getFrameSize();
            int max = (WavCodec.MAX_WAV_BYTES - WavCodec.HEADER_BYTES) / frame * frame;
            ByteArrayOutputStream pcm = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192 / frame * frame];
            boolean limit = false;
            if (holding.get()) line.start();
            // Do not wait indefinitely on a blocking native read when a key is released.
            // One worker owns and closes the device; the render/input thread only sets flags.
            while (holding.get() && !cancelled.get()) {
                int remaining = max - pcm.size();
                if (remaining == 0) { limit = true; break; }
                int available = Math.min(Math.min(line.available(), buffer.length), remaining);
                available = available / frame * frame;
                if (available == 0) {
                    LockSupport.parkNanos(10_000_000L);
                    continue;
                }
                int count = line.read(buffer, 0, available);
                if (count > 0) pcm.write(buffer, 0, count);
            }
            if (cancelled.get()) throw new CancellationException();
            byte[] samples = pcm.toByteArray();
            if (samples.length == 0) throw new IllegalStateException("No microphone samples captured; hold the voice key while speaking");
            return new Capture(WavCodec.encodePcm16(samples, (int) format.getSampleRate(), format.getChannels()), limit);
        } catch (LineUnavailableException error) {
            throw new IllegalStateException("Microphone unavailable: " + error.getMessage(), error);
        } finally {
            if (line != null) {
                try { line.stop(); } finally { line.close(); }
            }
        }
    }

    private static TargetDataLine open() throws LineUnavailableException {
        Exception last = null;
        // 16k mono matches SenseVoice. Common physical devices may instead expose 48k or 44.1k.
        for (int channels : new int[]{1, 2}) for (int rate : new int[]{16000, 48000, 44100}) {
            AudioFormat format = new AudioFormat(rate, 16, channels, true, false);
            DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);
            TargetDataLine line = null;
            try {
                line = (TargetDataLine) AudioSystem.getLine(info);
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
