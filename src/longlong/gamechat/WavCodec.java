package longlong.gamechat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;

/** The same PCM WAV representation accepted by the existing World voice prototype. */
public final class WavCodec {
    // The existing voice/asr endpoint accepts a maximum of 8 MiB, including the WAV header.
    public static final int MAX_WAV_BYTES = 8 * 1024 * 1024;
    public static final int HEADER_BYTES = 44;

    private WavCodec() {}

    public record Decoded(short[] samples, int sampleRate, int channels) {}

    /** Decode only existing PCM audio; text-to-speech was already done by the desktop-pet engine. */
    public static Decoded decodePcm16(byte[] wave) throws IOException {
        try (var stream = AudioSystem.getAudioInputStream(new ByteArrayInputStream(wave))) {
            AudioFormat format = stream.getFormat();
            int channels = format.getChannels();
            if (!AudioFormat.Encoding.PCM_SIGNED.equals(format.getEncoding()) || format.getSampleSizeInBits() != 16
                    || channels <= 0 || format.getFrameSize() != channels * 2 || format.getSampleRate() <= 0)
                throw new IOException("Expected a signed 16-bit PCM host voice bank: " + format);
            byte[] pcm = stream.readAllBytes();
            if (pcm.length % format.getFrameSize() != 0)
                throw new IOException("Unaligned host voice bank PCM");
            var shorts = ByteBuffer.wrap(pcm)
                    .order(format.isBigEndian() ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            short[] samples = new short[shorts.remaining()];
            shorts.get(samples);
            return new Decoded(samples, Math.round(format.getSampleRate()), channels);
        } catch (UnsupportedAudioFileException failure) {
            throw new IOException("The host did not provide a PCM WAV voice bank", failure);
        }
    }

    public static byte[] encodePcm16(byte[] pcm, int sampleRate, int channels) {
        if (sampleRate < 8000 || sampleRate > 192000 || channels <= 0 || pcm.length % (channels * 2) != 0)
            throw new IllegalArgumentException("Unaligned or unsupported PCM16 format");
        if (pcm.length > MAX_WAV_BYTES - HEADER_BYTES)
            throw new IllegalArgumentException("WAV exceeds the World voice endpoint's 8 MiB limit");
        var buffer = ByteBuffer.allocate(HEADER_BYTES + pcm.length).order(ByteOrder.LITTLE_ENDIAN);
        ascii(buffer, "RIFF");
        buffer.putInt(36 + pcm.length);
        ascii(buffer, "WAVE");
        ascii(buffer, "fmt ");
        buffer.putInt(16).putShort((short) 1).putShort((short) channels).putInt(sampleRate);
        buffer.putInt(sampleRate * channels * 2).putShort((short) (channels * 2)).putShort((short) 16);
        ascii(buffer, "data");
        buffer.putInt(pcm.length).put(pcm);
        return buffer.array();
    }

    private static void ascii(ByteBuffer buffer, String text) {
        buffer.put(text.getBytes(StandardCharsets.US_ASCII));
    }
}
