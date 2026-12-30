package longlong.gamechat;

import java.io.ByteArrayOutputStream;

/** Streaming 20 ms PCM gate. Only one complete utterance leaves a capture;
 * an unbroken sound over the limit is discarded, never sent as a command. */
public final class TogetherVad {
    private static final int ATTACK = 3, MIN_VOICE = 11, PAUSE = 32, PRE_ROLL = 8;
    private final int rate, channels, limit;
    private final byte[] frame, ring;
    private final ByteArrayOutputStream clip = new ByteArrayOutputStream();
    private int offset, head, buffered, attack, voiced, quiet;
    private double energy, floor = 100;
    private volatile boolean speaking;
    private boolean tooLong;

    public TogetherVad(int rate, int channels) {
        if (rate < 8000 || rate > 48000 || rate % 50 != 0 || channels < 1 || channels > 2)
            throw new IllegalArgumentException("Expected 16-bit microphone PCM");
        this.rate = rate;
        this.channels = channels;
        limit = rate * 2 * 12;
        frame = new byte[rate / 50 * 2];
        ring = new byte[frame.length * PRE_ROLL];
    }

    public boolean speaking() { return speaking; }
    public boolean tooLong() { return tooLong; }

    /** Signed little-endian PCM16, interleaved. null until a real pause. */
    public byte[] accept(byte[] pcm, int length) {
        if (length < 0 || length > pcm.length || length % (2 * channels) != 0)
            throw new IllegalArgumentException("Unaligned microphone data");
        for (int i = 0; i < length;) {
            int sample = 0;
            for (int ch = 0; ch < channels; ch++, i += 2)
                sample += (pcm[i] & 255) | (pcm[i + 1] << 8);
            sample /= channels;
            frame[offset++] = (byte)sample;
            frame[offset++] = (byte)(sample >> 8);
            energy += (double)sample * sample;
            if (offset < frame.length) continue;
            double rms = Math.sqrt(energy / (frame.length / 2));
            energy = offset = 0;
            if (step(rms)) return WavCodec.encodePcm16(clip.toByteArray(), rate, 1);
            if (tooLong) return null;
        }
        return null;
    }

    private boolean step(double rms) {
        if (clip.size() == 0) {
            System.arraycopy(frame, 0, ring, head, frame.length);
            head = (head + frame.length) % ring.length;
            buffered = Math.min(ring.length, buffered + frame.length);
            if (rms < Math.max(520, floor * 3.2)) {
                floor = floor * .96 + rms * .04;
                attack = 0;
                speaking = false;
                return false;
            }
            speaking = true;
            if (++attack < ATTACK) return false;
            voiced = attack;
            if (buffered == ring.length) clip.write(ring, head, ring.length - head);
            clip.write(ring, 0, head);
            return false;
        }

        clip.writeBytes(frame);
        if (rms >= Math.max(320, floor * 1.8)) {
            voiced++;
            quiet = 0;
        } else if (++quiet >= PAUSE) {
            speaking = false;
            if (voiced >= MIN_VOICE) return true;
            // A click or a short burst is not an utterance.
            clip.reset();
            head = buffered = attack = quiet = voiced = 0;
        }
        if (clip.size() >= limit) tooLong = true;
        return false;
    }
}
