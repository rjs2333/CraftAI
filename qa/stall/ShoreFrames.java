package ourscraft.trial;

import java.util.Arrays;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.ScreenEvent;
import static ourscraft.trial.Trial.*;

/** Consecutive client frames, not a benchmark of the pixel loop. No screenshots in a sample window. */
final class ShoreFrames {
    private static final long[] intervals = new long[100];
    private static String label;
    private static long last;
    private static int count;

    static void begin(String name) {
        label = name;
        last = 0;
        count = 0;
    }

    static void frame(ScreenEvent.Render.Post event) {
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
