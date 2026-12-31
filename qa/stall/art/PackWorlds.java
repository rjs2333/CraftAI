import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** java PackWorlds.java plate-directory worlds.rgb565; ordered like ShoreData.THEMES after bay. */
class PackWorlds {
    public static void main(String[] args) throws Exception {
        var sheets = new BufferedImage[4];
        for (int i = 0; i < sheets.length; i++)
            sheets[i] = ImageIO.read(Path.of(args[0], "plate" + i + ".png").toFile());
        try (var out = new DataOutputStream(Files.newOutputStream(Path.of(args[1])))) {
            // Tens: sheet; units: quadrant in reading order. Trim the shared edge before sampling.
            for (int panel : new int[]{10, 30, 31, 2, 13, 22, 20}) {
                var sheet = sheets[panel / 10];
                int w = sheet.getWidth() / 2, h = sheet.getHeight() / 2;
                var tile = sheet.getSubimage(panel % 2 * w + 3, panel % 10 / 2 * h + 3, w - 6, h - 6);
                var target = new BufferedImage(384, 216, BufferedImage.TYPE_INT_RGB);
                var g = target.createGraphics();
                try { g.drawImage(tile.getScaledInstance(384, 216, Image.SCALE_AREA_AVERAGING), 0, 0, null); }
                finally { g.dispose(); }
                for (int y = 0; y < 216; y++) for (int x = 0; x < 384; x++) {
                    int c = target.getRGB(x, y);
                    out.writeShort(c >> 8 & 0xf800 | c >> 5 & 0x7e0 | c >> 3 & 31);
                }
            }
        }
    }
}
