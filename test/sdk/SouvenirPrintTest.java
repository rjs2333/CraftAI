package longlong.worksite;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import javax.imageio.ImageIO;
import longlong.worksite.SouvenirDesign.Motif;
import longlong.worksite.SouvenirDesign.Ticket;
import static longlong.worksite.SouvenirPrint.*;

/** Pass the path of an empty QA game directory to retain the three examples for visual inspection. */
public final class SouvenirPrintTest {
    public static void main(String[] args) throws Exception {
        var game = args.length == 0 ? Files.createTempDirectory("souvenir-") : Path.of(args[0]);
        var folder = game.resolve(SouvenirFiles.DIRECTORY);
        assert Files.notExists(folder);
        var opening = new Ticket(1, 4, 1);
        var lamps = new Ticket(12, 3, 0);
        var design = new SouvenirDesign(true);
        var original = new SouvenirPrint(opening, design);
        var night = new SouvenirPrint(lamps, new SouvenirDesign(false));
        design.nextPalette();
        design.nextPalette();
        design.nextFirst();
        design.nextSecond();
        design.nextShop();
        design.nextNote();
        design.carve(Motif.HEART);
        var rose = new SouvenirPrint(new Ticket(78, 24, 2), design);
        assert original.argb(65, 9) != rose.argb(65, 9);
        assert original.argb(0, 0) == 0 && original.argb(100, 100) >>> 24 == 255;
        assert design.name().equals("星灯小屋") && design.note().equals("一路有光");
        for (int i = 0; i < 12; i++) {
            design.nextFirst();
            design.nextSecond();
            design.nextShop();
            design.nextNote();
            new SouvenirPrint(lamps, design);
        }
        design.carve(Motif.CLEAR);
        var blank = new SouvenirPrint(lamps, design);
        design.toggle(5, 5);
        var marked = new SouvenirPrint(lamps, design);
        int changed = 0;
        for (int i = 0; i < marked.pixels.length; i++) if (blank.pixels[i] != marked.pixels[i]) changed++;
        assert changed == 4 : "Each carved cell covers 2×2 pixels";
        assert Files.notExists(folder) : "Preview must not write";
        Files.createFile(folder);
        try {
            SouvenirFiles.save(game, night);
            throw new AssertionError("plain file in place of directory");
        } catch (IOException expected) {
            assert Files.size(folder) == 0;
        }
        Files.delete(folder);
        var a = folder.resolve(SouvenirFiles.save(game, original));
        var b = folder.resolve(SouvenirFiles.save(game, night));
        var c = folder.resolve(SouvenirFiles.save(game, rose));
        assert !a.equals(b) && !a.equals(c) && !b.equals(c);
        verify(a, original);
        verify(b, night);
        verify(c, rose);
        if (args.length == 0) {
            Files.delete(a);
            Files.delete(b);
            Files.delete(c);
            Files.delete(folder);
            Files.delete(game);
        }
        System.out.println("PASS souvenir: drafts in memory, three distinct PNGs, all pixels, no ancillary chunks");
    }

    private static void verify(Path path, SouvenirPrint preview) throws Exception {
        var image = ImageIO.read(path.toFile());
        assert image.getWidth() == WIDTH * SCALE && image.getHeight() == HEIGHT * SCALE;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                assert image.getRGB(x, y) == preview.argb(x / SCALE, y / SCALE) : x + "," + y;
            }
        }
        try (var in = new DataInputStream(Files.newInputStream(path))) {
            in.skipNBytes(8);
            while (true) {
                int length = in.readInt();
                String chunk = new String(in.readNBytes(4), StandardCharsets.US_ASCII);
                assert Set.of("IHDR", "IDAT", "IEND").contains(chunk) : chunk;
                in.skipNBytes(length + 4L);
                if (chunk.equals("IEND")) break;
            }
            assert in.read() == -1;
        }
    }
}
