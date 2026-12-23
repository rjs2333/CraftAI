import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import longlong.gamechat.Conversation;
import longlong.gamechat.Conversation.State;
import longlong.gamechat.HostSpeech;
import longlong.gamechat.WavCodec;

public final class GameChatCoreTest {
    private static Conversation.Receipt receipt(String id, long cursor, State state, String reply, String... progress) {
        return new Conversation.Receipt(id, cursor, state, reply, List.of(progress), null);
    }

    public static void main(String[] args) {
        conversation();
        wav();
        speech();
        System.out.println("PASS game chat authoritative receipts / stop tracking / voice playback dedup / PCM WAV / host bank slices");
    }

    private static void conversation() {
        var history = new Conversation();
        var context = new Conversation.Context("minecraft:overworld", 3, 64, 2, "minecraft:chest");
        history.begin("one", "put iron in this chest", context, false);
        assert history.latestActive().orElseThrow().equals("one");
        assert history.get("one").orElseThrow().context().equals(context);
        assert history.apply(receipt("one", 10, State.RUNNING, "", "craftai_delivery"));
        assert !history.apply(receipt("foreign", 11, State.COMPLETED, "not this conversation"));
        assert !history.apply(receipt("one", 11, State.COMPLETED, "wrong cursor"));
        assert !history.apply(receipt("one", 10, State.QUEUED, "stale state"));
        assert history.get("one").orElseThrow().progress().equals(List.of("craftai_delivery"));

        history.begin("stop", "stop", null, true);
        assert history.latestActive().orElseThrow().equals("stop");
        assert history.apply(receipt("one", 10, State.STOPPED, ""));
        assert history.consumeSpeech("one", true).isEmpty();
        assert history.apply(receipt("stop", 12, State.COMPLETED, "Stopped"));
        assert history.latestActive().isEmpty();
        assert history.consumeSpeech("stop", true).orElseThrow().equals("Stopped");
        assert !history.apply(receipt("stop", 12, State.COMPLETED, "Duplicate"));
        assert history.consumeSpeech("stop", true).isEmpty();

        history.begin("muted", "hello", null, false);
        assert history.apply(receipt("muted", 13, State.COMPLETED, "Hello"));
        assert history.consumeSpeech("muted", false).isEmpty();
        assert history.consumeSpeech("muted", true).isEmpty();

        history.begin("uncertain", "do not duplicate", null, false);
        history.transportNote("uncertain", "timeout");
        assert history.get("uncertain").orElseThrow().state() == State.QUEUED;
        assert history.apply(receipt("uncertain", 14, State.RUNNING, ""));
        assert history.get("uncertain").orElseThrow().transportNote() == null;
        history.fail("uncertain", "unknown request after lookup");
        assert history.get("uncertain").orElseThrow().state() == State.ERROR;
        history.begin("native", "use original API", null, false);
        history.handoff("native");
        assert history.get("native").orElseThrow().state() == State.HANDED_OFF;
        assert history.latestActive().isEmpty();
        assert history.consumeSpeech("native", true).isEmpty();
        assert !history.apply(receipt("native", 15, State.COMPLETED, "not a desktop reply"));
        history.clear();
        assert history.history().isEmpty();
    }

    private static void wav() {
        byte[] pcm = {1, 0, -1, 127, 0, -128};
        byte[] wave = WavCodec.encodePcm16(pcm, 16000, 1);
        assert wave.length == 44 + pcm.length;
        ByteBuffer b = ByteBuffer.wrap(wave).order(ByteOrder.LITTLE_ENDIAN);
        assert new String(wave, 0, 4, StandardCharsets.US_ASCII).equals("RIFF");
        assert b.getInt(4) == wave.length - 8;
        assert new String(wave, 8, 4, StandardCharsets.US_ASCII).equals("WAVE");
        assert b.getShort(20) == 1 && b.getShort(22) == 1 && b.getInt(24) == 16000;
        assert b.getInt(28) == 32000 && b.getShort(32) == 2 && b.getShort(34) == 16;
        assert b.getInt(40) == pcm.length;
        for (int i = 0; i < pcm.length; i++) assert wave[44+i] == pcm[i];
        assert WavCodec.encodePcm16(new byte[8], 48000, 2).length == 52;
        try {
            var decoded = WavCodec.decodePcm16(wave);
            assert decoded.sampleRate() == 16000 && decoded.channels() == 1;
            assert java.util.Arrays.equals(decoded.samples(), new short[]{1, 32767, -32768});
        } catch (java.io.IOException failure) { throw new AssertionError(failure); }
        try { WavCodec.encodePcm16(new byte[3], 16000, 1); throw new AssertionError("misaligned PCM"); }
        catch (IllegalArgumentException expected) {}
        try { WavCodec.encodePcm16(new byte[WavCodec.MAX_WAV_BYTES], 16000, 1); throw new AssertionError("host limit"); }
        catch (IllegalArgumentException expected) {}
    }

    private static HostSpeech.Unit unit(String key, int pos, int of, String end) {
        return new HostSpeech.Unit(pos, key, 0, false, false, pos, of, end);
    }

    private static void speech() {
        short[] source = {1000, 2000, 3000, 4000, 5000, 6000};
        var slices = Map.of("a", new HostSpeech.Slice(0, .2), "b", new HostSpeech.Slice(.2, .2));
        var plan = new HostSpeech.Plan(List.of(unit("a", 0, 2, ""), unit("b", 1, 2, "")), 364, slices, 364, 2);
        var timeline = HostSpeech.timeline(source, 10, 1, plan);
        assert timeline.scheduledUnits() == 2 && timeline.totalFrames() == 7;
        ByteBuffer first = ByteBuffer.wrap(timeline.next(3, 1)).order(ByteOrder.LITTLE_ENDIAN);
        assert first.getShort() == 450 && first.getShort() == 900 && first.getShort() == 0;
        ByteBuffer more = ByteBuffer.wrap(timeline.next(9, 1)).order(ByteOrder.LITTLE_ENDIAN);
        assert more.getShort() == 0 && more.getShort() == 0 && more.getShort() == 1350 && more.getShort() == 1800;
        assert timeline.done();

        var overlap = HostSpeech.timeline(source, 10, 1,
                new HostSpeech.Plan(List.of(unit("a", 0, 2, ""), unit("b", 1, 2, "")), 364, slices, 364, 10));
        var mixed = ByteBuffer.wrap(overlap.next(3, .5f)).order(ByteOrder.LITTLE_ENDIAN);
        assert mixed.getShort() == 225 && mixed.getShort() == 1125 && mixed.getShort() == 900;

        var phrase = HostSpeech.timeline(source, 10, 1,
                new HostSpeech.Plan(List.of(unit("a", 0, 1, "。"), unit("b", 0, 1, "")), 364, slices, 364, 10));
        assert phrase.totalFrames() == 9; // 2-frame first unit, existing 0.45s pause (5 frames), 2-frame last unit
        var noReplacement = HostSpeech.timeline(source, 10, 1,
                new HostSpeech.Plan(List.of(unit("not in official bank", 0, 1, "")), 364, slices, 364, 10));
        assert noReplacement.done() && noReplacement.scheduledUnits() == 0;
    }
}
