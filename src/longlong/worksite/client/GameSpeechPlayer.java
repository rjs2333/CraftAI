package longlong.worksite.client;

import java.io.IOException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import longlong.gamechat.HostSpeech;
import longlong.gamechat.WavCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The installed Coopanion voice bank is Ogg Opus, not Minecraft's Vorbis format.
 * World decodes that original bank to PCM WAV; this adapter plays its slices from the game
 * process. There is no local text-to-speech model, bank copy, or independent service. */
final class GameSpeechPlayer {
    private static final Logger LOG = LoggerFactory.getLogger("ourscraft/GameChat");
    record Playback(int units, long frames, long pcmBytes, String device, boolean audible) {}
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "ourscraft game speech");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicLong generation = new AtomicLong();

    void stop() { generation.incrementAndGet(); }

    CompletableFuture<Playback> play(String id, HostSpeech.Plan plan, byte[] wav, float volume) {
        long ticket = generation.get();
        return CompletableFuture.supplyAsync(() -> {
            try { return playOnWorker(id, ticket, plan, wav, volume); }
            catch (CancellationException stopped) {
                LOG.info("ourscraft game speech playback stopped id={}", id);
                throw stopped;
            }
        }, worker);
    }

    private Playback playOnWorker(String id, long ticket, HostSpeech.Plan plan, byte[] wav, float volume) {
        check(ticket);
        WavCodec.Decoded decoded;
        try { decoded = WavCodec.decodePcm16(wav); }
        catch (IOException ex) { throw new IllegalStateException("Could not read PCM from the official voice bank: " + ex.getMessage(), ex); }
        var timeline = HostSpeech.timeline(decoded.samples(), decoded.sampleRate(), decoded.channels(), plan);
        if (timeline.done() || volume <= 0)
            return new Playback(timeline.scheduledUnits(), timeline.totalFrames(), 0,
                    volume <= 0 ? "game master volume is zero" : "no host speech units", false);
        AudioFormat format = new AudioFormat(decoded.sampleRate(), 16, decoded.channels(), true, false);
        DataLine.Info lineInfo = new DataLine.Info(SourceDataLine.class, format);
        long bytes = 0;
        check(ticket);
        try (SourceDataLine line = (SourceDataLine) AudioSystem.getLine(lineInfo)) {
            // A short buffer keeps toggle-off and world-exit cancellation responsive.
            line.open(format, format.getFrameSize() * decoded.sampleRate() / 10);
            line.start();
            LOG.info("ourscraft game speech playback started id={} hostUnits={} frames={} sampleRate={} channels={}",
                    id, timeline.scheduledUnits(), timeline.totalFrames(), decoded.sampleRate(), decoded.channels());
            try {
                while (!timeline.done()) {
                    check(ticket);
                    byte[] packet = timeline.next(1024, volume);
                    int offset = 0;
                    while (offset < packet.length) {
                        check(ticket);
                        int available = Math.min(line.available(), packet.length - offset);
                        available -= available % format.getFrameSize();
                        if (available == 0) { LockSupport.parkNanos(5_000_000L); continue; }
                        int count = line.write(packet, offset, available);
                        offset += count;
                        bytes += count;
                    }
                }
                // Wait for the already queued frames without blocking cancellation.
                long expected = bytes / format.getFrameSize();
                while (line.getLongFramePosition() < expected) {
                    check(ticket);
                    if (!line.isRunning()) throw new IllegalStateException("Game audio device stopped before all frames were played");
                    LockSupport.parkNanos(10_000_000L);
                }
                check(ticket);
                return new Playback(timeline.scheduledUnits(), timeline.totalFrames(), bytes, line.getLineInfo().toString(), true);
            } finally {
                line.stop();
                line.flush();
            }
        } catch (LineUnavailableException | IllegalArgumentException ex) {
            throw new IllegalStateException("Game voice audio output unavailable: " + ex.getMessage(), ex);
        }
    }

    private void check(long ticket) {
        if (generation.get() != ticket) throw new CancellationException("Game reply playback stopped");
    }

}
