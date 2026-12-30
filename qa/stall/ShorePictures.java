package ourscraft.trial;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import longlong.worksite.ShoreArt;
import longlong.worksite.ShoreData.Memory;
import net.minecraft.client.gui.screens.Screen;
import static ourscraft.trial.StarGraduateProof.read;
import static ourscraft.trial.Trial.*;

/** Inspect only pixels that the live screen drew, including the exact frame frozen by E. */
final class ShorePictures {
    private BufferedImage saved;
    private long day;

    static BufferedImage image(Screen screen) {
        var frame = (BufferedImage)read(screen, "image");
        check(frame != null && frame.getWidth() == 384 && frame.getHeight() == 216, "384 × 216 canvas");
        return frame;
    }

    static void clickMemory(Screen screen) {
        var hits = (List<?>)read(screen, "hits");
        check(!hits.isEmpty(), "missing picture hotspots");
        var hit = (ShoreArt.Hit)hits.getLast();
        var base = screen.getClass().getSuperclass();
        try {
            var x = base.getDeclaredField("x");
            var y = base.getDeclaredField("y");
            var w = base.getDeclaredField("panel");
            var bottom = base.getDeclaredField("bottom");
            x.setAccessible(true);
            y.setAccessible(true);
            w.setAccessible(true);
            bottom.setAccessible(true);
            double mx = x.getInt(screen) + (hit.x() + hit.w() / 2.) * w.getInt(screen) / 384;
            double my = y.getInt(screen) + (hit.y() + hit.h() / 2.) * (bottom.getInt(screen) - y.getInt(screen)) / 216;
            check(screen.mouseClicked(mx, my, 0), "click painted landmark");
            var selected = (Memory)read(screen, "selected");
            check(selected != null && selected.id().equals(hit.id()), "landmark opened wrong memory");
            log("shore clicked " + selected.kind() + " at " + mx + "," + my);
        } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }

    void snapshot(Screen screen) {
        saved = image(screen);
        day = (long)read(screen, "day");
    }

    void verify() {
        Path directory = Path.of("screenshots", "ourscraft");
        try (var exports = Files.list(directory)) {
            var files = exports.toList();
            check(files.size() == 1 && files.getFirst().getFileName().toString().startsWith("shore-day-" + day + "-"),
                    "single wallpaper for selected day: " + files);
            var print = ImageIO.read(files.getFirst().toFile());
            check(print != null && print.getWidth() == 3840 && print.getHeight() == 2160, "4K PNG export");
            int[] row = new int[3840];
            for (int y = 0; y < print.getHeight(); y++) {
                print.getRGB(0, y, row.length, 1, row, 0, row.length);
                for (int x = 0; x < row.length; x++)
                    if (row[x] != saved.getRGB(x / 10, y / 10))
                        throw new AssertionError("wallpaper differs from canvas at " + x + "," + y);
            }
            saved = null;
            log("PASS exported " + files.getFirst() + " matches canvas ×10, no UI");
        } catch (IOException failure) { throw new AssertionError(failure); }
    }
}
