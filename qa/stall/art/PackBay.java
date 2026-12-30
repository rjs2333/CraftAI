import java.awt.image.BufferedImage;
import java.awt.Image;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;

/** Offline art import. Usage: java PackBay.java original-art-directory bay.rgb565 */
class PackBay {
    public static void main(String[] args) throws Exception {
        final int w = 384, h = 216;
        Path dest = Path.of(args[1]);
        Files.createDirectories(dest.toAbsolutePath().getParent());
        try (var out = new DataOutputStream(Files.newOutputStream(dest))) {
            for (String file : List.of("first.png", "first-day.png", "home.png", "home-day.png")) {
                var source = ImageIO.read(Path.of(args[0], file).toFile());
                var image = new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
                var g = image.createGraphics();
                try { g.drawImage(source.getScaledInstance(w,h, Image.SCALE_AREA_AVERAGING), 0,0,null); }
                finally { g.dispose(); }
                for (int y=0; y<h; y++) for (int x=0; x<w; x++) {
                    int c = image.getRGB(x,y);
                    out.writeShort(c >> 8 & 0xf800 | c >> 5 & 0x7e0 | c >> 3 & 31);
                }
            }
        }
    }
}
