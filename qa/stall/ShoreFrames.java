package ourscraft.trial;

import java.util.Arrays;
import java.util.Locale;
import java.util.List;
import longlong.worksite.ShoreArt;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.ScreenEvent;
import static ourscraft.trial.Trial.*;

/** Consecutive client frames, not a benchmark of the pixel loop. No screenshots in a sample window. */
final class ShoreFrames {
    private static final long[] intervals = new long[100];
    private static String label;
    private static long last;
    private static int count;
    private static String blinking;
    private static long firstSample, lastSample;
    private static int redSamples, clearSamples;

    static void watchBlink(String id) {
        blinking = id;
        firstSample = lastSample = -1;
        redSamples = clearSamples = 0;
    }

    static boolean blinkComplete() { return blinking == null; }

    private static void sampleBlink(net.minecraft.client.gui.screens.Screen screen) {
        long t = (long)StarGraduateProof.read(screen, "frame");
        if (t < 0 || t == lastSample) return;
        if (firstSample < 0) firstSample = t;
        lastSample = t;
        var hit = ((List<?>)StarGraduateProof.read(screen, "hits")).stream().map(ShoreArt.Hit.class::cast)
                .filter(h -> h.illustration() && h.id().equals(blinking)).findFirst().orElseThrow();
        boolean red = (ShorePictures.image(screen).getRGB(hit.x()+4, hit.y()+4) & 0xffffff) == 0xff0000;
        check(red == (t % 6 >= 4), "100ms third frame at tick " + t);
        if (red) redSamples++; else clearSamples++;
        if (t - firstSample >= 11 && redSamples >= 4 && clearSamples >= 8) {
            log("PASS 100ms blink: " + redSamples + " red, " + clearSamples + " clear, ticks " + firstSample + ".." + t);
            blinking = null;
        }
    }

    static void begin(String name) {
        label = name;
        last = 0;
        count = 0;
    }

    static void frame(ScreenEvent.Render.Post event) {
        if (blinking != null && event.getScreen().getClass().getSimpleName().equals("ShoreScreen"))
            sampleBlink(event.getScreen());
        if (label == null || count == intervals.length) return;
        if (!event.getScreen().getClass().getSimpleName().equals(label)) return;
        long now = System.nanoTime();
        if (last != 0) intervals[count++] = now - last;
        last = now;
    }

    static boolean report(Minecraft mc) {
        if (count < intervals.length) return false;
        Arrays.sort(intervals);
        log(String.format(Locale.ROOT,
                "PERF %s n=%d fps=%.1f median=%.2fms p95=%.2fms max=%.2fms window=%dx%d cap=%d focused=%s",
                label, count, count * 1e9 / Arrays.stream(intervals).sum(), intervals[49] / 1e6,
                intervals[94] / 1e6, intervals[99] / 1e6, mc.getWindow().getWidth(), mc.getWindow().getHeight(),
                mc.options.framerateLimit().get(), mc.isWindowActive()));
        label = null;
        return true;
    }
}
