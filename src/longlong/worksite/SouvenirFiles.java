package longlong.worksite;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import static longlong.worksite.SouvenirPrint.*;

/** One fixed child of the current game directory. No filenames, paths or metadata from the draft. */
public final class SouvenirFiles {
    public static final String DIRECTORY = "ourscraft-souvenirs";

    private SouvenirFiles() {}

    public static String save(Path game, SouvenirPrint print) throws IOException {
        byte[] bytes = encode(print);
        var folder = game.toRealPath().resolve(DIRECTORY);
        if (Files.notExists(folder, LinkOption.NOFOLLOW_LINKS)) Files.createDirectory(folder);
        var a = Files.readAttributes(folder, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!a.isDirectory() || a.isOther() || a.isSymbolicLink() || !folder.toRealPath().equals(folder)) {
            throw new IOException("Not a local souvenir directory");
        }
        for (int i = 1; i <= 9999; i++) {
            String name = String.format(Locale.ROOT, "ticket-%04d.png", i);
            try {
                Files.write(folder.resolve(name), bytes, StandardOpenOption.CREATE_NEW,
                        StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
                return name;
            } catch (FileAlreadyExistsException taken) {
                // Even an existing link is never opened or replaced.
            }
        }
        throw new IOException("Souvenir directory full");
    }

    // Integer scaling keeps all edges crisp. No text chunks, temporary files or disk cache.
    private static byte[] encode(SouvenirPrint print) throws IOException {
        var image = new BufferedImage(WIDTH * SCALE, HEIGHT * SCALE, BufferedImage.TYPE_INT_ARGB);
        int[] row = new int[WIDTH * SCALE];
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < row.length; x++) row[x] = print.argb(x / SCALE, y);
            for (int i = 0; i < SCALE; i++) image.setRGB(0, y * SCALE + i, row.length, 1, row, 0, row.length);
        }
        var bytes = new ByteArrayOutputStream();
        try (var output = new MemoryCacheImageOutputStream(bytes)) {
            if (!ImageIO.write(image, "png", output)) throw new IOException("PNG writer unavailable");
        }
        return bytes.toByteArray();
    }
}
