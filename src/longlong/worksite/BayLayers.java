package longlong.worksite;

import java.io.DataInputStream;
import java.io.IOException;

/** Four 384 × 216 RGB565 plates. The sky, tide, celebrations and active memories are animated separately. */
final class BayLayers {
    static final int CAMP_NIGHT = 0, CAMP_DAY = 1, HOME_NIGHT = 2, HOME_DAY = 3;
    private static final int[][] LAYERS = read("bay", 4);

    private BayLayers() {}

    /** Shared read-only, packed 0xRRGGBB. */
    static int[] pixels(int layer) { return LAYERS[layer]; }

    static int[][] read(String name, int count) {
        var resource = BayLayers.class.getResourceAsStream("/assets/longlong_worksite_observer/shore/" + name + ".rgb565");
        if (resource == null) throw new IllegalStateException("Missing shore atlas");
        try (var input = new DataInputStream(resource)) {
            int[][] plates = new int[count][384 * 216];
            for (int[] plate : plates) {
                for (int i = 0; i < plate.length; i++) {
                    int c = input.readUnsignedShort();
                    int r = c >>> 11, g = c >>> 5 & 63, b = c & 31;
                    plate[i] = ((r << 3 | r >> 2) << 16) | ((g << 2 | g >> 4) << 8) | b << 3 | b >> 2;
                }
            }
            if (input.read() != -1) throw new IOException("Unexpected atlas size");
            return plates;
        } catch (IOException failure) {
            throw new IllegalStateException("Invalid shore atlas", failure);
        }
    }
}
