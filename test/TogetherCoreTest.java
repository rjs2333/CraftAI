import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import javax.imageio.ImageIO;
import java.util.Collections;
import java.util.List;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import longlong.gamechat.HostSpeech;
import longlong.gamechat.TogetherHud;
import longlong.gamechat.TogetherSession;
import longlong.gamechat.TogetherSession.Limits;
import longlong.gamechat.TogetherFrame;
import longlong.gamechat.TogetherSpeech;
import longlong.gamechat.TogetherVad;
import longlong.gamechat.WavCodec;

public final class TogetherCoreTest {
    public static void main(String[] args) throws Exception {
        for (int rate : new int[]{16000, 44100, 48000}) {
            utterance(rate, 1);
            utterance(rate, 2);
        }
        noisyRoom();
        optIn();
        staleCallbacks();
        budgets();
        personalLimits();
        recognitionLimits();
        hud();
        cancelSpeech();
        pixels();
        System.out.println("PASS together: synthetic PCM / pause VAD / echo gate / consent expiry / budgets / HUD / late results");
    }

    private static byte[] sound(int rate, int channels, int frames, int magnitude) {
        var out = new ByteArrayOutputStream();
        for (int i = 0; i < frames * (rate / 50); i++) {
            int sample = (int)(magnitude * Math.sin(2 * Math.PI * 400 * i / rate));
            for (int channel = 0; channel < channels; channel++) {
                out.write(sample);
                out.write(sample >> 8);
            }
        }
        return out.toByteArray();
    }

    private static byte[] feed(TogetherVad vad, byte[] samples) {
        return vad.accept(samples, samples.length);
    }

    private static void utterance(int rate, int channels) throws Exception {
        var vad = new TogetherVad(rate, channels);
        assert feed(vad, sound(rate,channels,20,80)) == null;
        assert feed(vad, sound(rate,channels,4,4000)) == null;
        assert feed(vad, sound(rate,channels,35,0)) == null;
        assert !vad.speaking();
        // A short gap within a phrase stays one utterance. Input can arrive
        // split anywhere on a PCM sample boundary, including mid VAD frame.
        var phrase = sound(rate, channels, 15, 4300);
        for (int i=0; i<phrase.length; i+=332) {
            byte[] part=java.util.Arrays.copyOfRange(phrase,i,Math.min(phrase.length,i+332));
            assert feed(vad, part) == null;
        }
        assert vad.speaking();
        assert feed(vad, sound(rate,channels,12,0)) == null;
        assert feed(vad, sound(rate,channels,15,3100)) == null;
        assert feed(vad, sound(rate,channels,31,0)) == null;
        var wav = feed(vad, sound(rate,channels,1,0));
        var clip = WavCodec.decodePcm16(wav);
        assert clip.channels() == 1 && clip.sampleRate() == rate;
        assert clip.samples().length >= rate / 50 * 74;
        assert clip.samples().length <= rate / 50 * 82;
        int max = 0;
        for (short sample : clip.samples()) max = Math.max(max, Math.abs(sample));
        assert max > 4100 && max <= 4300;
        assert !vad.tooLong() && !vad.speaking();
    }

    private static void noisyRoom() {
        var vad = new TogetherVad(16000, 1);
        assert feed(vad, sound(16000,1,700,120)) == null;
        assert !vad.tooLong() && !vad.speaking();
        assert feed(vad, sound(16000,1,610,2000)) == null;
        assert vad.tooLong();
    }

    private static void optIn() {
        try {
            new TogetherSession(false,false,false,0);
            assert false : "no default grant";
        } catch (IllegalArgumentException expected) {}
        var voice = new TogetherSession(false,false,true,0);
        assert !voice.inspect(0);
        assert voice.listen(0);
        voice.suppressEcho(1);
        assert voice.beginVoice(1000) == 0;
        int first = voice.beginVoice(1001);
        assert first == 1 && !voice.listen(1002);
        assert !voice.recognized(2,true,1003);
        assert voice.recognized(first,true,1004);
        assert !voice.recognized(first,true,1005);
        assert !voice.listen(1006);
        voice.settled(1007);
        assert voice.listen(1008) && voice.voices() == 23;
        int second = voice.beginVoice(1009);
        assert !voice.recognized(second,false,1010);
        assert !voice.listen(1011) && voice.voices() == 23 && voice.attempts() == 30;
        var watch = new TogetherSession(true,false,false,0);
        assert !watch.listen(0) && watch.inspect(0);
        assert watch.offerView(Collections.nCopies(9,"minecraft:stone"),null,0) == 1;
        assert !watch.spent();
        watch.settled(10);
        assert watch.spent() && !watch.inspect(20);
    }

    private static void staleCallbacks() {
        var session = new TogetherSession(true,true,true,0);
        int ticket = session.beginVoice(10);
        assert !session.inspect(15);
        session.close();
        assert !session.recognized(ticket,true,20);
        assert !session.listen(20) && !session.inspect(20);
        var unpaired = new TogetherSession(false,false,true,0);
        assert unpaired.beginVoice(20) == 1;
        unpaired.checkedWorld(1100);
        unpaired.checkedLocal(1500); // a late successful call must not resurrect the grant
        assert !unpaired.live(1500) && !unpaired.recognized(1,true,1501);
        var stalled = new TogetherSession(true,true,false,0);
        for (int i=1; i<=3; ++i) stalled.checkedLocal(i*1000);
        assert !stalled.live(3500);
        stalled.checkedWorld(3501);
        assert !stalled.inspect(3502);
    }

    private static void budgets() {
        var both = new TogetherSession(true,true,true,0);
        List<String> cells = Collections.nCopies(9,"minecraft:stone");
        assert both.offerView(Collections.nCopies(9,"?"),null,0) == 0;
        int sent = 0;
        for (int t=1000; t<=595000; t+=1000) {
            both.checkedLocal(t);
            both.checkedWorld(t);
            if (t < 31000) assert !both.inspect(t) : "unknown cells still count as a sample";
            if (t == 31000) {
                assert both.offerView(cells,null,t) == 1;
                sent++;
                both.settled(t);
            }
            if (t < 62000) assert !both.inspect(t);
            if (t == 62000) assert both.offerView(cells,null,t) == 0;
            if (t < 93000) assert !both.inspect(t) : "unchanged cells must wait too";
            if (t >= 93000 && both.inspect(t)) {
                assert both.offerView(Collections.nCopies(9,"minecraft:wheat[age="+sent+"]"),null,t) == ++sent;
                both.settled(t);
            }
            if (t == 300000) {
                assert sent == 6 && !both.inspect(t) && both.listen(t);
                for (int i=0; i<24; i++) {
                    int ticket = both.beginVoice(t);
                    assert both.recognized(ticket,true,t);
                    if (i == 23) assert hud(both,t,true).equals(new TogetherHud("waiting",false,0));
                    both.settled(t);
                }
                assert both.beginVoice(t) == 0 && both.spent();
                assert hud(both,t,false).state().equals("complete");
            }
        }
        assert !both.live(595000);
    }

    private static void personalLimits() {
        assert Limits.DEFAULT.equals(new Limits(31,6,10,24,32));
        assert Limits.DEFAULT.durationMillis() == 595000;
        for (int[] values : new int[][]{
                {30,6,10,24,32}, {31,7,10,24,32}, {31,6,11,24,32}, {31,6,10,25,32}, {31,6,10,24,33},
                {31,0,10,24,32}, {31,6,0,24,32}, {31,6,10,0,32}, {31,6,10,24,0}}) {
            try {
                new Limits(values[0],values[1],values[2],values[3],values[4]);
                assert false : "invalid local limit";
            } catch (IllegalArgumentException expected) {}
        }
        var limits = new Limits(45,2,1,1,2);
        assert limits.canRepeat();
        assert !new Limits(60,2,1,1,2).canRepeat();
        assert !new Limits(31,1,10,1,2).canRepeat();
        var once = new TogetherSession(true,false,false,0,limits);
        assert once.views() == 1 && !once.listen(0);
        var voice = new TogetherSession(false,false,true,0,new Limits(31,2,1,4,1));
        assert !voice.inspect(0) && voice.beginVoice(0) == 1;
        assert !voice.recognized(1,false,1) && voice.spent();
        assert voice.voiceLimit() == TogetherSession.VoiceLimit.ATTEMPTS;

        var grant = new TogetherSession(true,true,true,0,limits);
        assert grant.views() == 2 && grant.voices() == 1 && grant.attempts() == 2;
        assert grant.remainingSeconds(0) == 60;
        assert grant.offerView(Collections.nCopies(9,"minecraft:stone"),null,0) == 1;
        grant.settled(1);
        assert grant.beginVoice(2) == 2 && grant.recognized(2,true,3);
        grant.settled(4);
        assert !grant.listen(5) && grant.attempts() == 1 && !grant.spent();
        for (int t=1000; t<60000; t+=1000) {
            grant.checkedLocal(t);
            grant.checkedWorld(t);
            if (t < 45000) assert !grant.inspect(t);
            if (t == 45000) {
                assert grant.offerView(Collections.nCopies(9,"minecraft:glass"),null,t) == 3;
                grant.settled(t);
                assert grant.spent();
            }
        }
        assert grant.live(59999) && grant.remainingSeconds(59999) == 1;
        assert !grant.live(60000) && grant.remainingSeconds(60000) == 0;
    }

    private static void recognitionLimits() {
        var grant = new TogetherSession(true,true,true,0);
        long time = 0;
        for (int delay : new int[]{1,4,0}) {
            int seq = grant.beginVoice(time);
            assert seq > 0 && !grant.recognized(seq,false,time);
            if (delay != 0) {
                assert grant.retrySeconds(time) == delay && grant.beginVoice(time+1) == 0;
                assert hud(grant,time,false).equals(new TogetherHud("voice_backoff",true,delay));
                grant.suppressEcho(time);
                for (int i=0;i<delay;i++) {
                    assert !grant.listen(time+999);
                    time+=1000;
                    grant.checkedLocal(time);
                    grant.checkedWorld(time);
                }
            }
        }
        assert grant.attempts() == 29 && grant.voiceLimit() == TogetherSession.VoiceLimit.NO_SPEECH;
        assert hud(grant,time,false).equals(new TogetherHud("noise_limit",false,0));
        assert grant.beginVoice(time) == 0 && !grant.spent();
        assert grant.offerView(Collections.nCopies(9,"minecraft:stone"),null,time) == 4;
        assert hud(grant,time,true).equals(new TogetherHud("waiting",false,0));

        grant = new TogetherSession(false,false,true,0);
        for (int i=1;i<=32;i++) {
            time = i*1000L;
            grant.checkedLocal(time);
            grant.checkedWorld(time);
            assert grant.beginVoice(time) == i;
            if (i == 32) assert hud(grant,time,false).equals(new TogetherHud("last_transcription",false,0));
            boolean heard = i%2 == 0;
            assert grant.recognized(i,heard,time) == heard;
            if (heard) grant.settled(time);
        }
        assert grant.voices() == 8 && grant.attempts() == 0 && grant.spent();
        assert grant.voiceLimit() == TogetherSession.VoiceLimit.ATTEMPTS && grant.beginVoice(time) == 0;
        assert hud(grant,time,false).equals(new TogetherHud("attempt_limit",false,0));
    }

    private static TogetherHud hud(TogetherSession grant, long time, boolean busy) {
        return TogetherHud.describe(grant,time,busy,false,false);
    }

    private static void hud() {
        var voice = new TogetherSession(false,false,true,0);
        assert hud(voice,0,false).equals(new TogetherHud("opening",true,0));
        assert TogetherHud.describe(voice,1,false,true,false).state().equals("listening");
        assert TogetherHud.describe(voice,2,false,true,true).state().equals("speaking");
        int ticket = voice.beginVoice(3);
        assert hud(voice,4,false).equals(new TogetherHud("transcribing",true,0));
        assert voice.recognized(ticket,true,5);
        assert hud(voice,6,true).equals(new TogetherHud("waiting_resume",true,0));
        voice.settled(7);
        voice.suppressEcho(7);
        assert hud(voice,8,false).equals(new TogetherHud("muted",true,0));
        assert hud(voice,1007,false).state().equals("opening");

        var cells = Collections.nCopies(9,"minecraft:stone");
        var once = new TogetherSession(true,false,true,0);
        assert once.offerView(cells,null,1) == 1 && once.views() == 0;
        assert hud(once,2,true).state().equals("waiting_resume");
        once.settled(3);
        assert hud(once,4,false).equals(new TogetherHud("opening",true,0));

        var watch = new TogetherSession(true,true,false,0);
        assert watch.offerView(cells,null,1) == 1;
        assert hud(watch,2,true).equals(new TogetherHud("waiting",false,0));
        watch.settled(3);
        assert hud(watch,4,true).equals(new TogetherHud("finishing",false,0));
        assert hud(watch,5,false).equals(new TogetherHud("watching",false,0));
    }

    private static void cancelSpeech() {
        var client = new ArrayDeque<Runnable>();
        var plan = new HostSpeech.Plan(List.of(new HostSpeech.Unit(0,"ni",1,false,false,0,1,"")),
                360,Map.of("ni",new HostSpeech.Slice(0,1)),400,13);
        var loads = new AtomicInteger();
        var bank = new CompletableFuture<byte[]>();
        java.util.function.Supplier<CompletableFuture<byte[]>> load = () -> { loads.incrementAndGet(); return bank; };
        var speech = new TogetherSpeech();
        var slowPlan = new CompletableFuture<HostSpeech.Plan>();
        speech.prepare(slowPlan,load,client::add,()->true);
        speech.cancel();
        assert slowPlan.isCancelled();
        while (!client.isEmpty()) client.remove().run();

        // End between the network reply and delivery on the game thread.
        var ready = CompletableFuture.completedFuture(plan);
        var queued = speech.prepare(ready,load,client::add,()->true);
        speech.cancel();
        client.remove().run();
        assert queued.isCompletedExceptionally() && loads.get() == 0;
        var disabled = speech.prepare(ready,load,client::add,()->false);
        client.remove().run();
        assert disabled.isCompletedExceptionally() && loads.get() == 0;
        var downloading = speech.prepare(ready,load,client::add,()->true);
        client.remove().run();
        assert loads.get() == 1;
        speech.cancel();
        assert bank.isCancelled() && downloading.isCompletedExceptionally();
        var fresh = new TogetherSpeech().prepare(ready,
                () -> CompletableFuture.completedFuture(new byte[]{42}),client::add,()->true);
        client.remove().run();
        assert fresh.join().wav()[0] == 42;
    }

    private static void pixels() throws Exception {
        for (float offset : new float[]{-.46f,0,.46f}) {
            var region = TogetherFrame.crop(3840,2160,offset);
            assert region.x() > 0 && region.x()+region.width() < 3840;
            assert region.y() > 0 && region.y()+region.height() < 2160;
            assert region.width() == 1152 && region.height() == 691;
        }
        var area = TogetherFrame.crop(1100,650,0);
        assert area.x()==385 && area.y()==221;
        assert Math.abs(area.xAt(-1,1100)+.2f)<.0001 && Math.abs(area.xAt(1,1100)-.2f)<.0001;
        assert Math.abs(area.yAt(1,650)-.213333f)<.0001 && area.yAt(0,650)==0;
        var buffer = ByteBuffer.allocateDirect(area.width()*area.height()*4);
        for (int i=0;i<buffer.capacity()/4;i++)
            buffer.putInt(i<buffer.capacity()/8 ? 0x0011FFFF : 0xFF4400FF);
        buffer.flip();
        var image = TogetherFrame.sample(area,buffer);
        assert image.height()==180 && image.width()<=320;
        assert image.rgb(0,0)==0xFF4400 && image.rgb(0,179)==0x0011FF;
        var png=image.png();
        assert png.length<=192*1024;
        var decoded=ImageIO.read(new ByteArrayInputStream(png));
        assert (decoded.getRGB(0,0)&0xFFFFFF)==image.rgb(0,0);
        var same=TogetherFrame.sample(area,buffer);
        assert !same.changedFrom(image);
        buffer.clear();
        while (buffer.hasRemaining()) buffer.putInt(0x33BB44FF);
        var changed=TogetherFrame.sample(area,buffer.flip());
        assert changed.changedFrom(image);
        var grant = new TogetherSession(true,true,false,0);
        var cells = Collections.nCopies(9,"minecraft:oak_planks");
        assert grant.offerView(cells,image,0)==1;
        grant.settled(1);
        for (long t=1000;t<=62000;t+=1000) {
            grant.checkedLocal(t);
            grant.checkedWorld(t);
            if (t==31000) assert grant.offerView(cells,same,t)==0;
            if (t==62000) assert grant.offerView(cells,changed,t)==2;
        }
    }
}
