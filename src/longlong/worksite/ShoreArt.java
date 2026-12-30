package longlong.worksite;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import longlong.worksite.ShoreData.Art;
import longlong.worksite.ShoreData.Memory;
import longlong.worksite.ShoreData.Scene;

import static java.lang.Math.*;

/** The two shores, in logical pixels. All motion is sampled at six frames per second. */
public final class ShoreArt {
    public record Hit(String id, int x, int y, int w, int h, boolean illustration) {
        public Hit(String id, int x, int y, int w, int h) { this(id, x, y, w, h, false); }
    }

    private static final int W = 384, H = 216, SEA = 125;
    private static final int INK = 0x151d35, WOOD = 0x482b38, GOLD = 0xffb853, CREAM = 0xffefb3;
    private static volatile ShoreArt cached;

    public static BufferedImage render(Scene scene, long day, int frame) {
        return coast(scene, day).paint(frame);
    }

    public static List<Hit> hits(Scene scene, long day) {
        return coast(scene, day).hits;
    }

    // Keep one pair of static layers, not a frame history. A tick update needn't redraw the hills.
    private static ShoreArt coast(Scene scene, long day) {
        ShoreArt a = cached;
        if (a != null && a.day == day && a.scene.day() == scene.day() && a.scene.time() / 120 == scene.time() / 120
                && a.scene.theme().equals(scene.theme()) && a.scene.moon() == scene.moon() && a.scene.weather().equals(scene.weather())
                && a.scene.season().equals(scene.season()) && a.scene.identity().equals(scene.identity())
                && a.scene.memories().equals(scene.memories())) return a;
        a = new ShoreArt(scene, day);
        cached = a;
        return a;
    }

    private final Scene scene;
    private final ShoreWorlds world;
    private final List<String> machines = new ArrayList<>();
    private String idea = "";
    private final long day;
    private final Set<String> kinds = new HashSet<>();
    private final List<Hit> hits;
    private final List<Detail> details = new ArrayList<>();
    private final Canvas sky = new Canvas(), land = new Canvas();
    private final int[] shore = new int[W];
    private final boolean night, winter, clear;
    private final double daylight, dusk;
    private final int sunX, sunY, leaf, grass, rim, water, sparkle;

    private ShoreArt(Scene scene, long day) {
        this.scene = scene;
        this.day = day;
        int time = scene.time() / 120 * 120;
        double elevation = sin(time * PI / 12000);
        night = time >= 12000;
        daylight = clamp(.32 + 1.62 * elevation, 0, 1);
        dusk = max(0, 1 - abs(elevation) * 2.8);
        double transit = time % 12000 / 12000.;
        sunX = 211 + (int) (28 * (transit - .5));
        sunY = 86 - (int) (46 * abs(elevation));
        clear = scene.weather().equals("clear");
        winter = scene.season().equals("winter");
        leaf = switch (scene.season()) {
            case "autumn" -> light(0x833e38, 0xd7582a);
            case "winter" -> light(0x7799b0, 0xd1e6e9);
            case "spring" -> light(0xce717a, 0xff9f98);
            default -> light(0x26745c, 0x77ae40);
        };
        grass = winter ? light(0x819cb8, 0xd5edf1) : scene.season().equals("autumn")
                ? light(0x966238, 0xd79139) : light(0x347151, 0x83aa45);
        rim = winter ? 0xf6ffff : mix(grass, 0xffdf82, .56);
        water = weather(light(0x4a9695, 0x71d8c4), 0x658694);
        sparkle = clear ? (night && scene.moon() == 4 ? 0x83cdd0 : CREAM) : 0x95b8c3;
        world = scene.theme().equals("shore") ? null :
                new ShoreWorlds(scene.theme(), daylight, dusk, scene.identity().hashCode());
        hits = layout();
        if (world == null) {
            horizon();
            landscape();
        } else {
            world.backdrop(sky, land);
        }
        landmarks();
    }

    private int light(int dark, int bright) {
        return mix(dark, bright, daylight);
    }

    private int weather(int normal, int storm) {
        return clear ? normal : mix(normal, storm, scene.weather().equals("thunder") ? .82 : .57);
    }

    private boolean has(String kind) {
        return kinds.contains(kind);
    }

    // Named landmarks have stable targets even when their occupants move. Further memories
    // of a kind share eight accents, with paintings taking precedence over extra lights.
    private record Detail(Hit hit, Art art, int[] palette, int scale) {}

    private List<Hit> layout() {
        List<Hit> boxes = new ArrayList<>();
        List<Hit> occupied = new ArrayList<>();
        List<Memory> floating = new ArrayList<>();
        List<Memory> extras = new ArrayList<>();
        for (Memory m : scene.memories()) if (m.visible(day, scene.day())) kinds.add(m.kind());
        Set<String> placed = new HashSet<>();
        for (Memory m : scene.memories()) {
            if (!m.visible(day, scene.day())) continue;
            if (m.id().startsWith("relay:")) idea = m.id().split(":", 3)[1];
            if (m.id().startsWith("batch:")) machines.add(m.title().split(" · ", 2)[0] + ":" + m.id());
            boolean first = placed.add(m.kind());
            Hit h = landmark(m.id(), m.kind());
            if (first && h != null) {
                occupied.add(h);
                boxes.add(h);
                if (m.art() != null) floating.add(m);
            } else extras.add(m);
        }
        List<Memory> lanterns = new ArrayList<>();
        extras.sort(java.util.Comparator.comparing(m -> m.art() == null));
        for (Memory m : extras.subList(0, min(8, extras.size()))) {
            if (m.art() == null) lanterns.add(m);
            else floating.add(m);
        }
        for (Memory m : floating) {
            Art a = m.art();
            int w = a.at(0).getFirst().length();
            int h = a.at(0).size();
            int scale = clamp(18 / max(w, h), 1, 3);
            Hit anchor = landmark(m.id(), m.kind());
            Hit position = place(occupied, m.id(), anchor, max(9, w * scale), max(9, h * scale));
            Hit box = new Hit(m.id(), position.x, position.y, position.w, position.h, true);
            int[] palette = a.palette().stream().mapToInt(Integer::decode).toArray();
            details.add(new Detail(box, a, palette, scale));
            boxes.add(box);
            occupied.add(box);
        }
        // Scatter smaller lights across open sky and water instead of covering the
        // shop with a stack of badges after a long run of trades.
        int slot = 0;
        for (Memory m : lanterns) {
            Hit box = null;
            while (slot < 31 * 10) {
                int index = slot++ * 113 % 310;
                int x = 7 + index % 31 * 12;
                int row = index / 31;
                int y = row * 11 + 4 + (row >= 5 ? 99 : 0);
                if (x < 242 && x > 170 || x > 113 && x < 185 && y >= 150 && y < 182) continue;
                if (occupied.stream().anyMatch(b -> x < b.x + b.w && x + 9 > b.x
                        && y < b.y + b.h && y + 9 > b.y)) continue;
                box = new Hit(m.id(), x, y, 9, 9);
                break;
            }
            if (box == null) box = place(occupied, m.id(), null, 9, 9);
            occupied.add(box);
            details.add(new Detail(box, null, null, 1));
            boxes.add(box);
        }
        // The two travellers sit inside the sailboat's silhouette. The client hit-tests
        // back to front, so keep their smaller target above the hull.
        boxes.sort(java.util.Comparator.comparingInt((Hit h) -> h.w * h.h).reversed());
        return List.copyOf(boxes);
    }

    private Hit landmark(String id, String kind) {
        return switch (kind) {
            case "meet" -> has("travel") ? new Hit(id, 146, 149, 23, 19) : new Hit(id, 247, 127, 22, 19);
            case "emerald" -> new Hit(id, 87, 90, 15, 16);
            case "shop" -> new Hit(id, 78, 106, 30, 33);
            case "sale" -> new Hit(id, 108, 98, 15, 42);
            case "lights" -> new Hit(id, 235, 119, 12, 35);
            case "nether" -> new Hit(id, 124, 87, 17, 32);
            case "end" -> new Hit(id, 253, 49, 31, 28);
            case "dragon" -> new Hit(id, 123, 22, 48, 27);
            case "steel" -> new Hit(id, 12, 45, 33, 70);
            case "line" -> new Hit(id, 38, 115, 39, 24);
            case "machine" -> new Hit(id, 47, 85, 30, 30);
            case "relay" -> new Hit(id, 61, 33, 23, 52);
            case "travel" -> new Hit(id, 124, 126, 59, has("meet") ? 40 : 52);
            case "dream" -> new Hit(id, 289, 23, 34, 21);
            case "home" -> new Hit(id, 289, 61, 67, 66);
            case "star" -> new Hit(id, 179, 7, 18, 19);
            case "perfect" -> new Hit(id, 215, 5, 33, 19);
            case "photo" -> new Hit(id, 270, 127, 16, 23);
            case "skill" -> new Hit(id, 14, 115, 23, 22);
            case "garden" -> new Hit(id, 356, 106, 27, 29);
            case "story" -> new Hit(id, 211, 178, 17, 20);
            default -> null;
        };
    }

    private Hit place(List<Hit> boxes, String id, Hit anchor, int w, int h) {
        int cx = anchor == null ? 192 : anchor.x + anchor.w / 2;
        int cy = anchor == null ? 186 : anchor.y + anchor.h / 2;
        int best = Integer.MAX_VALUE;
        Hit result = null;
        for (int y = 3; y <= H - h - 3; y += 4) {
            next: for (int x = 3; x <= W - w - 3; x += 4) {
                int dx = x + w / 2 - cx, dy = y + h / 2 - cy;
                int score = dx * dx + dy * dy;
                // Time and weather refresh independently of the screen's hit list.
                if (x < 243 && x + w > 181 && y < 104 && y + h > 21) score += 50000;
                if (score >= best) continue;
                for (Hit b : boxes) {
                    if (x < b.x + b.w + 2 && x + w + 2 > b.x && y < b.y + b.h + 2 && y + h + 2 > b.y)
                        continue next;
                }
                best = score;
                result = new Hit(id, x, y, w, h);
            }
        }
        return result != null ? result : new Hit(id, clamp(cx - w / 2, 0, W - w), clamp(cy - h / 2, 0, H - h), w, h);
    }

    private void horizon() {
        int zenith = weather(mix(light(0x0e1938, 0x2379b7), 0x4a497f, dusk), 0x26354c);
        int middle = weather(mix(light(0x245671, 0x7bd5ee), 0xc06a91, dusk), 0x59748a);
        int gold = weather(mix(light(0xffb370, 0xffedbd), 0xffb552, dusk), 0xbac5c9);
        for (int y = 0; y < SEA; y++) {
            int c = y < 76 ? mix(zenith, middle, y / 76.) : y < 100
                    ? mix(middle, light(0x41838c, 0xb2e6ec), (y - 76) / 24. * (1 - dusk))
                    : mix(mix(light(0x41838c, 0xb2e6ec), middle, dusk), gold, (y - 100) / 24.);
            sky.box(0, y, W, 1, c);
        }
        for (int y = SEA; y < H; y++) {
            double t = (y - SEA) / (double) (H - SEA);
            sky.box(0, y, W, 1, mix(water, weather(light(0x0d1c37, 0x174472), 0x192a42), sqrt(t)));
        }
        sky.glow(sunX, SEA, 112, 37, gold, clear ? .27 : .12);
        sky.glow(sunX, sunY, 61, 61, 0xffdf87, !clear ? .12 : night && scene.moon() == 4 ? .06 : .44);
        Random r = new Random(713 ^ scene.identity().hashCode());
        for (int i = 0; i < 340; i++) {
            int x = r.nextInt(W), y = i < 180 ? r.nextInt(88) : 105 - x / 3 + (int) (r.nextGaussian() * 10);
            if (hypot(x - sunX, y - sunY) < 17) continue;
            sky.tint(x, y, i % 4 == 0 ? CREAM : 0xb2ecff,
                    (1 - daylight) * (clear ? 1 : .23) * (.2 + r.nextDouble() * .8));
        }
        for (int i = 0; i < 36; i++)
            sky.stripe(r.nextInt(W), 93 + r.nextInt(30), 5 + r.nextInt(23), gold, .32);
        int phase = night ? scene.moon() : 0;
        for (int y = -13; y <= 13; y++) {
            int span = (int) sqrt(184 - y * y);
            for (int x = -span; x <= span; x++) {
                boolean lit = phase <= 4 ? x <= span * cos(phase * PI / 4) : x >= -span * cos(phase * PI / 4);
                int c = lit && phase != 4 ? y > 8 || (night && (hypot(x + 6, y + 4) < 2.5
                        || hypot(x - 4, y - 5) < 3 || hypot(x - 7, y + 1) < 2))
                        ? 0xffdc89 : 0xfff6c3 : 0x203451;
                sky.tint(sunX + x, sunY + y, c, clear ? 1 : .42);
            }
        }
    }

    private void landscape() {
        Random r = new Random(206);
        for (int i = 0; i < 3; i++) {
            int color = switch (i) {
                case 0 -> light(0x375973, 0x739aba);
                case 1 -> light(0x214460, 0x467c9a);
                default -> light(0x123348, 0x276071);
            };
            color = mix(color, 0xbc7392, dusk * .44);
            for (int x = 0; x < W; x++) {
                double p = x * .039 + i * 3.2;
                double ridge = 26 + 10 * sin(p) + 6 * sin(p * 2.4) + 2 * sin(p * 5) + r.nextDouble() * 2;
                int h = (int) (ridge * (1 - .24 * i) * min(1, .08 + abs(x - 216) / 67.));
                land.box(x, SEA - h, 1, h, color);
                if (i == 0 && h > 31) land.box(x, SEA - h, 1, (h - 30) / 2 + r.nextInt(3),
                        mix(color, 0xffeadb, winter ? .72 : .33));
                if (i == 2 && h > 5 && r.nextInt(3) == 0)
                    pine(x, SEA - h + 3, 5 + r.nextInt(9), color, color);
            }
        }
        land.box(0, SEA, W, 1, mix(water, CREAM, .48));
        for (int x = 0; x < W; x++) {
            int d = min(x, W - x);
            shore[x] = SEA + 1;
            if (d > (x < W / 2 ? 118 : 112)) continue;
            boolean left = x < W / 2;
            int base = (left ? 157 : 160) - d / 24 + (int) (sin(x * .18) * 2) - max(0, d - 106) / 2;
            int top = left ? 137 : 122 + max(0, d - 84) / 2;
            int stone = (x / 6 * 13) % 5;
            land.box(x, top, 1, base - top, mix(light(0x112738, 0x284456), 0x658379, stone * .08));
            land.box(x, base - 3, 1, 3, 0x12293b);
            land.box(x, top, 1, 5 + stone, mix(grass, 0x103437, .59));
            land.box(x, top, 1, 4, grass);
            land.box(x, top, 1, 1, rim);
            shore[x] = base;
            if (x % 4 == 1) land.box(x - 1, base - 2, 4, 2, 0x234658);
        }
        for (int i = 0; i < 19; i++) {
            int x = i < 8 ? r.nextInt(100) : 280 + r.nextInt(105);
            pine(x, x < 100 ? 137 : 123, 27 + r.nextInt(45), light(0x143447, 0x206257), light(0x255659, 0x549050));
        }
        pine(374, 124, 89, light(0x0b2436, 0x153f48), light(0x154143, 0x237467));
        pine(6, 137, 74, 0x0c2838, light(0x174149, 0x307059));
        tree(359, 124, r);
        tree(285, 129, r);
        tree(94, 137, r);
    }

    private void landmarks() {
        Random r = new Random(407);
        if (has("relay")) relay();
        if (has("steel") || has("machine") || has("line")) factory();
        if (has("skill")) desk();
        if (has("home")) cottage();
        if (world == null || has("meet") || has("photo") || has("lights") || has("home")) pier();
        if (has("emerald")) {
            land.box(92, 95, 4, 43, WOOD);
            land.box(92, 96, 1, 41, 0xce8141);
            land.box(86, 92, 16, 14, 0x67363a);
            land.box(85, 91, 18, 2, 0xde8e46);
            land.box(86, 106, 16, 1, 0xeeb161);
        }
        if (has("shop")) shop();
        if (has("garden")) garden(r);
        if (has("travel") && world == null) lighthouse();
        if (has("nether")) portal();
        if (has("end")) island();
    }

    private void pine(int x, int y, int h, int shade, int side) {
        land.box(x, y - h, 2, h, shade);
        for (int i = 1; i < h * .89; i++) {
            int w = 1 + (int) (i * .17) - i % max(4, h / 6) / 3;
            land.box(x - w, y - h + i, w, 1, winter && i % 7 < 2 ? grass : side);
            land.box(x, y - h + i, w + (i & 1), 1, shade);
        }
    }

    private void tree(int x, int y, Random r) {
        land.box(x - 2, y - 29, 4, 29, WOOD);
        for (int i = 0; i < 23; i++) {
            int dx = r.nextInt(19) - 9, dy = r.nextInt(16) - 8;
            int c = mix(leaf, 0x192338, .27 + dy * .033);
            land.oval(x + dx, y - 28 + dy, 6, 5, c);
            land.box(x + dx - 3, y - 32 + dy, 4, 1, mix(c, CREAM, .38));
        }
    }

    private void factory() {
        boolean hot = has("steel");
        int brick = light(0x78403d, 0xb25339);
        for (int x : new int[]{17, 33}) {
            int top = x == 17 ? 49 : 64;
            land.box(x, top, 9, 95 - top, INK);
            land.box(x + 1, top, 5, 95 - top, brick);
            for (int y = top + 3; y < 93; y += 6) {
                land.box(x + 1, y, 7, 2, y == top + 9 ? 0xe49762 : WOOD);
                land.box(x + 1, y, 2, 1, 0xdc8251);
            }
            land.box(x - 1, top - 2, 11, 4, INK);
            land.box(x - 1, top - 2, 11, 1, winter ? CREAM : 0xbb7050);
        }
        land.box(8, 89, 67, 48, INK);
        land.box(11, 91, 61, 43, brick);
        for (int y = 93; y < 133; y += 4) {
            land.box(11, y, 61, 1, WOOD);
            for (int x = 13 + y % 8; x < 72; x += 9) land.box(x, y - 2, 1, 2, WOOD);
        }
        for (int x : new int[]{9, 31, 53}) {
            for (int i = 0; i < 22; i++) {
                int h = i * 2 / 3;
                land.box(x + i, 89 - h, 1, h + 3, INK);
                land.box(x + i, 91 - h, 1, h - 2, light(0x36626a, 0x418e8b));
                land.box(x + i, 88 - h, 1, 1, winter ? CREAM : 0x90c6b2);
            }
            land.box(x, 91, 3, 44, INK);
            window(x + 6, 96, 12, 11, hot || has("machine"));
        }
        land.box(10, 112, 63, 3, INK);
        land.box(10, 112, 63, 1, 0xdb7346);
        if (hot) {
            land.oval(27, 101, 10, 9, INK);
            land.oval(27, 103, 7, 6, 0xd44122);
            land.oval(27, 105, 5, 5, GOLD);
            land.oval(27, 107, 3, 4, CREAM);
            for (int i = 21; i < 35; i += 4) land.box(i, 101, 1, 9, WOOD);
        }
        if (has("line")) {
            land.box(39, 124, 37, 12, INK);
            for (int x = 42; x < 77; x += 8) land.oval(x, 129, 3, 3, 0x52767c);
            land.box(39, 124, 37, 2, 0xd18b54);
        }
    }

    private void relay() {
        land.box(69, 79, 6, 59, WOOD);
        land.box(69, 79, 2, 59, 0x98624a);
        for (int i = 0; i < 46; i++) {
            int w = 1 + i / 7;
            land.box(72 - w, 40 + i, 2, 1, INK);
            land.box(71 + w, 40 + i, 2, 1, INK);
            if (i % 8 == 0) land.box(71 - w, 40 + i, 2 * w + 2, 2, INK);
            land.dot(72 - w + i % 8 * w / 4, 40 + i, WOOD);
            if (has("steel") || has("machine") || has("line")) land.dot(71 - i, 48 + i / 7 + (int) (sin(i / 15.) * 12), INK);
        }
        land.box(64, 47, 17, 2, INK);
    }

    private void desk() {
        land.box(16, 130, 19, 7, WOOD);
        for (int i = 0; i < 2; i++) {
            int x = 16 + 10 * i;
            land.box(x, 120, 9, 10, CREAM);
            for (int y = 122; y < 129; y += 3) land.box(x + 2, y, 5, 1, 0x946148);
        }
        land.box(25, 121, 1, 12, 0xe64c33);
    }

    private void window(int x, int y, int w, int h, boolean lit) {
        land.box(x - 2, y - 2, w + 4, h + 4, WOOD);
        land.box(x, y, w, h, lit ? 0xff9231 : 0x24354a);
        land.box(x, y, w, h - 3, lit ? CREAM : 0x416377);
        land.box(x + w / 2, y, 1, h, WOOD);
        land.box(x, y + h / 2, w, 1, WOOD);
        land.box(x - 2, y + h, w + 4, 1, lit ? GOLD : 0xa57153);
    }

    private void cottage() {
        land.box(294, 91, 58, 33, INK);
        land.box(296, 94, 26, 27, light(0x994834, 0xd97742));
        land.box(324, 94, 26, 27, light(0x673238, 0xa74d32));
        for (int y = 95; y < 122; y += 4) land.box(296, y, 54, 1, WOOD);
        land.box(335, 62, 8, 26, WOOD);
        land.box(335, 62, 4, 20, 0x86514a);
        land.box(334, 60, 10, 3, INK);
        land.box(334, 60, 10, 1, 0xbb966f);
        for (int i = 0; i < 24; i++) {
            land.box(310 - i, 69 + i, 2 * i + 1, 1, 0x803933);
            land.box(308 - i, 69 + i, 4, 3, WOOD);
            land.box(309 - i, 69 + i, 2, 2, winter ? CREAM : 0xff994d);
            land.box(310 + i, 69 + i, 27, 3, INK);
            land.box(313 + i, 69 + i, 23, 1, i % 5 == 0 ? 0xd56a39 : i % 5 == 4 ? 0x692938 : 0x9c4234);
            if (winter && i % 5 < 2) land.box(312 + i, 69 + i, 24, 1, 0xe4f4ed);
        }
        if (winter) {
            for (int i = 0; i <= 22; i++) land.box(308 - i, 68 + i, 4, 2, 0xe4eff7);
        }
        land.box(309, 68, 27, 2, winter ? 0xfaffff : GOLD);
        window(306, 82, 8, 8, true);
        window(299, 99, 9, 11, true);
        window(330, 99, 15, 11, true);
        land.box(312, 99, 10, 23, WOOD);
        land.box(314, 101, 6, 20, 0x854539);
        land.box(315, 103, 4, 6, CREAM);
        land.dot(315, 114, GOLD);
        for (int x = 295; x < 352; x += 5) {
            land.box(x, 118, 2, 7, 0xde995e);
            land.box(x, 119, 5, 1, 0xab6246);
        }
        land.box(311, 118, 12, 7, 0x8e4f35);
    }

    private void pier() {
        for (int i = 0; i < 8; i++) {
            land.box(308 - i * 4, 122 + i * 3, 16, 3, 0x814434);
            land.box(308 - i * 4, 122 + i * 3, 16, 1, 0xe6a65c);
        }
        land.box(236, 146, 58, 5, WOOD);
        land.box(236, 146, 58, 1, 0xdf9653);
        for (int x = 237; x < 294; x += 13) {
            land.box(x, 143, 4, 16, INK);
            land.box(x, 143, 4, 1, 0xf49455);
            land.box(x, 144, 1, 9, 0x8a4b36);
        }
        for (int x = 236; x < 272; x++) shore[x] = 159;
        if (has("photo")) {
            land.line(272, 145, 278, 128, WOOD);
            land.line(284, 145, 278, 128, WOOD);
            land.box(271, 130, 14, 11, CREAM);
            land.box(272, 131, 12, 8, 0x43829a);
            land.box(272, 136, 12, 3, 0x204557);
            land.box(279, 132, 3, 3, GOLD);
        }
    }

    private void shop() {
        land.box(79, 111, 28, 27, WOOD);
        land.box(82, 118, 22, 11, INK);
        for (int i = 0; i < 6; i++) {
            int x = 78 + i * 5;
            land.box(x, 108, 5, 10, i % 2 == 0 ? 0xc63636 : 0xffda87);
            land.box(x, 116, 5, 4, i % 2 == 0 ? 0x9d2735 : 0xd58b50);
            land.box(x + 2, 124 + (i & 1), 4, 4, i % 2 == 0 ? GOLD : 0xce4a35);
        }
        land.box(78, 129, 30, 2, 0xeaa14b);
        land.box(88, 132, 10, 4, 0xb66032);
    }

    private void garden(Random r) {
        for (int x = 355; x < 384; x += 3) {
            int y = 114 + r.nextInt(13);
            land.box(x, y, 1, 130 - y, 0x478644);
            land.box(x - 1, y, 3, 3, x % 2 == 0 ? GOLD : 0xe04b60);
            land.dot(x, y + 1, CREAM);
        }
        for (int x = 356; x < W; x += 6) land.box(x, 124, 2, 10, 0xd5a05f);
        land.box(355, 127, 30, 2, 0xf5c177);
    }

    private void lighthouse() {
        land.oval(183, 122, 12, 3, INK);
        land.box(179, 99, 8, 23, 0xe4c99f);
        land.box(184, 99, 3, 23, 0x907572);
        land.box(179, 105, 8, 6, 0xca4431);
        land.box(177, 92, 12, 10, WOOD);
        land.box(179, 94, 8, 5, CREAM);
        land.box(180, 90, 6, 2, 0xcf5135);
        land.box(182, 86, 1, 4, WOOD);
    }

    private void portal() {
        land.oval(132, 118, 15, 6, 0x2e223b);
        land.box(125, 91, 15, 25, 0x1a1230);
        land.box(128, 94, 9, 19, 0xd876ff);
        land.box(129, 95, 7, 17, 0x7533ce);
    }

    private void island() {
        for (int i = 0; i < 10; i++) land.box(254 + i * 2, 65 + i, 29 - i * 3, 1, i < 3 ? 0xe1d799 : 0x61446c);
        for (int x = 257; x < 282; x += 10) {
            int y = x == 267 ? 52 : 59;
            land.box(x, y, 4, 65 - y, 0x211735);
            land.box(x, y - 3, 4, 3, 0xec95ff);
        }
    }

    private BufferedImage paint(int frame) {
        BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Canvas c = new Canvas(((DataBufferInt) image.getRaster().getDataBuffer()).getData());
        System.arraycopy(sky.pixels, 0, c.pixels, 0, W * H);
        if (world == null) air(c, frame);
        else world.animate(c, frame);
        chimneys(c, frame);
        for (int i = 0; i < c.pixels.length; i++) {
            if (land.pixels[i] != 0) c.pixels[i] = land.pixels[i];
        }
        life(c, frame);
        if (world == null) sea(c, frame);
        if (has("travel")) boat(c, frame);
        if (has("story")) {
            int y = 181 + wave(frame, 2);
            c.oval(218, y + 15, 8, 1, 0x205467);
            c.box(217, y, 4, 5, 0xd27946);
            c.box(215, y + 4, 8, 10, 0x319891);
            c.box(217, y + 6, 4, 6, CREAM);
            c.box(215, y + 5, 1, 6, 0x92ffda);
        }
        if (world == null || !clear) foreground(c, frame);
        for (Detail d : details) {
            Hit b = d.hit;
            if (d.art == null) {
                int x = b.x + 4, y = b.y + 4 + wave(frame + b.x, 1);
                c.glow(x, y, 7, 7, GOLD, .31);
                if (y < SEA) c.star(x, y, 2 + wave(frame + b.y, 1), CREAM);
                else {
                    c.box(x - 3, y, 7, 2, 0xba593a);
                    c.box(x - 1, y - 3, 3, 3, GOLD);
                    c.box(x, y - 2, 1, 2, CREAM);
                    c.stripe(x - 2, y + 3, 5, GOLD, .65);
                }
                continue;
            }
            List<String> rows = d.art.at(frame * 150L);
            int x = b.x + (b.w - rows.getFirst().length() * d.scale) / 2;
            int y = b.y + (b.h - rows.size() * d.scale) / 2;
            for (String row : rows) {
                for (int i = 0; i < row.length(); i++) {
                    char index = row.charAt(i);
                    if (index != '.') c.box(x + i * d.scale, y, d.scale, d.scale, d.palette[ShoreData.DIGITS.indexOf(index)]);
                }
                y += d.scale;
            }
        }
        return image;
    }

    private static int wave(int frame, int amplitude) {
        return (int) round(amplitude * sin(frame * .28));
    }

    private void air(Canvas c, int f) {
        Random r = new Random(817 ^ scene.identity().hashCode());
        if (clear && daylight < .64) {
            for (int i = 0; i < 22; i++) {
                int x = r.nextInt(W), y = 5 + r.nextInt(74);
                if (hypot(x - sunX, y - sunY) > 23) c.star(x, y, 1 + wave(f + i * 7, 1), CREAM);
            }
            int t = floorMod(f, 101);
            if (t < 15) {
                for (int i = 0; i < 33; i++) c.tint(142 - t * 4 + i, 10 + 2 * t - i / 2, 0xffebb1, (33 - i) / 42.);
                c.star(142 - t * 4, 10 + 2 * t, 2, CREAM);
            }
        }
        for (int i = 0; i < (clear ? 8 : 17); i++) {
            int x = floorMod(i * 189 + floorDiv(f, i % 3 + 2), 490) - 82;
            int y = 14 + i * 43 % 81;
            int color = weather(light(0xa7a0b2, 0xfff7db), 0x617282);
            int size = clear ? 8 : 17;
            for (int j = 0; j < 14; j++) {
                int left = r.nextInt(48);
                int high = r.nextInt(1, size) * (35 - abs(left - 24)) / 35;
                for (int k = 0; k <= high; k++) c.stripe(x + left, y - k, 16, color, clear ? .11 : .2);
            }
            c.stripe(x - 4, y + 1, 61, 0xffd7ae, .38);
        }
        if (scene.weather().equals("thunder") && floorMod(f, 57) < 2) {
            int x = 277;
            for (int y = 0; y < SEA; y++) {
                int nx = x - 2 + r.nextInt(4) + (y % 19 == 0 ? 9 : 0);
                c.line(x, y, nx, y + 1, 0xedffff);
                x = nx;
            }
            c.glow(270, 45, 130, 90, 0xc9ecff, .43);
        }
        if (clear) {
            for (int i = 0; i < 4; i++) {
                int x = floorMod(f + 140 + 11 * i, W + 45) - 20, y = 74 + i * 3 % 7 + wave(f / 3 + i, 2);
                int wing = wave(f * 2 + i, 2);
                c.line(x - 3, y - wing, x, y, INK);
                c.line(x, y, x + 3, y - wing, INK);
            }
        }
    }

    private void chimneys(Canvas c, int f) {
        if (has("home")) smoke(c, 338, 59, f);
        if (has("steel")) {
            smoke(c, 21, 47, f);
            smoke(c, 37, 62, f + 9);
        }
    }

    private void smoke(Canvas c, int x, int y, int f) {
        for (int j = 0; j < 7; j++) {
            int age = floorMod(f + j * 5, 35);
            int dx = age * age / 38 + wave(f - age / 2, 2);
            int w = 2 + age / 5;
            for (int i = -2; i <= 2; i++)
                c.stripe(x + dx - w + abs(i), y - age + i, 2 * w - abs(i) * 2, 0xd1dad2, (35 - age) / 88.);
        }
    }

    private void life(Canvas c, int f) {

        if (has("home")) {
            c.glow(310, 100, 32, 29, 0xff942f, .38);
            c.glow(337, 105, 21, 20, GOLD, .43);
            lamp(c, 351, 103, f);
        }
        if (has("steel")) c.glow(27, 103, 24, 21, 0xff8121, .46 + wave(f, 6) * .01);
        if (has("machine")) {
            c.oval(61, 100, 14, 14, INK);
            c.oval(61, 100, 12, 12, 0xb46235);
            c.oval(61, 100, 9, 9, 0x243947);
            for (int i = 0; i < 8; i++) {
                double a = f * .075 + i * PI / 4;
                int x = (int) round(12 * cos(a)), y = (int) round(12 * sin(a));
                c.line(61, 100, 61 + x, 100 + y, 0xe39342);
                c.box(59 + x, 98 + y, 4, 4, 0xeda24f);
            }
            c.oval(61, 100, 4, 4, GOLD);
            c.oval(61, 100, 2, 2, INK);
            equipment(c, f);
        }
        if (has("relay")) {
            c.glow(72, 39, 11, 11, 0x61e8ff, .49 + wave(f, 3) * .1);
            c.star(72, 39, 2, 0xadffff);
            miniature(c);
        }
        if (has("line")) {
            for (int i = 0; i < 3; i++) {
                int x = 39 + floorMod(f + 10 * i, 30);
                c.box(x, 119, 7, 5, 0x658393);
                c.box(x + 1, 118, 5, 2, 0xceece1);
            }
        }
        if (has("emerald")) {
            c.glow(94, 99, 12, 12, 0x44ff99, .46);
            for (int i = -5; i <= 5; i++) {
                int w = 5 - abs(i) * 2 / 3;
                c.box(94 - w, 99 + i, 2 * w, 1, 0x0c4e46);
                c.box(95 - w, 99 + i, w, 1, 0x41ed87);
                c.box(95, 99 + i, w - 2, 1, 0x17a774);
            }
            c.star(92, 96, 1 + wave(f, 1), 0xdbffad);
        }
        if (has("meet") && !has("travel")) {
            person(c, 252, 146, false, f, 1);
            person(c, 263, 146, true, f + 5, -1);
        }
        if (has("meet")) {
            for (int i = 0; i < 8; i++) {
                int x = 301 + i * 7, y = 128 + (int)(sin(i * .64) * 2);
                for (int row = 0; row < 2; row++) {
                    c.box(x + row * 2, y + row * 5 + i % 2, 3, 2, row == 0 ? 0xeeb584 : 0x73d8ce);
                    c.dot(x - 1 + row * 2, y + row * 5 + i % 2, WOOD);
                }
            }
        }
        if (has("sale")) {
            c.box(117, 104, 2, 34, WOOD);
            lamp(c, 117, 105, f);
            person(c, 113, 137, false, f, -1);
        }
        if (has("lights")) {
            for (int x : new int[]{240, 269, 294}) {
                int y = x == 294 ? 134 : 146;
                c.box(x - 1, y - 17, 2, 18, WOOD);
                lamp(c, x, y - 18, f + x);
            }
        }
        if (has("travel") && world == null) {
            int direction = wave(f / 2, 48);
            for (int i = 1; i < 48; i++) {
                int x = 183 + direction * i / 48;
                for (int j = -i / 10; j <= i / 10; j++) c.tint(x, 96 + j, CREAM, (48 - i) * .008);
            }
            c.glow(183, 96, 14, 11, GOLD, .55);
        }
        if (has("nether")) {
            c.glow(132, 104, 14, 19, 0xbc50ff, .4);
            for (int i = 0; i < 18; i++) c.dot(126 + i * 5 % 13, 113 - floorMod(f + i * 9, 23), 0xffa2f9);
        }
        if (has("end")) c.star(268, 50, 2 + wave(f, 1), 0xff99fc);
        if (has("dragon")) {
            int y = 39 + wave(f, 2);
            c.line(124, y - 4, 142, y, INK);
            c.box(139, y - 2, 17, 5, INK);
            c.box(154, y - 5, 9, 5, INK);
            c.box(160, y - 2, 6, 3, INK);
            c.box(159, y - 4, 2, 1, 0xff76ff);
            int lift = 10 + wave(f * 2, 5);
            for (int i = 0; i < 17; i++) {
                int rib = lift - abs(10 - i) / 2 - i % 5 / 2;
                c.line(145 + i / 3, y, 128 + i, y - rib, i % 5 == 0 ? 0x684371 : INK);
            }
            c.line(146, y, 142, y + 5, INK);
            c.line(153, y, 151, y + 5, INK);
            c.line(154, y - 4, 152, y - 8, INK);
        }
        if (has("dream")) {
            int y = 34 + wave(f, 2);
            for (int i = 0; i < 24; i++) {
                c.box(293 + i, y - i / 4, 1, 1 + (23 - i) / 4, CREAM);
                c.box(301 + i * 2 / 3, y + 1 - i / 4, 1, 1 + (23 - i) / 3, 0xe6a16d);
            }
            c.star(291, y + 5, 1, CREAM);
        }
        if (has("star")) {
            c.glow(188, 16, 18, 18, GOLD, .52);
            // Five-point enamel medallion for the portable artwork, also the backing for the live item.
            for (int j = 0; j < 15; j++) {
                int w = switch (j) {
                    case 0, 1 -> 0;
                    case 2, 3 -> 1;
                    case 4 -> 2;
                    case 5 -> 7;
                    case 6 -> 6;
                    case 7 -> 5;
                    case 8, 11, 12 -> 4;
                    case 9, 10 -> 3;
                    default -> 5;
                };
                for (int i = -w; i <= w; i++) {
                    if (j >= 11 && abs(i) < j - 10) continue;
                    c.dot(188 + i, 9 + j, i == -w || j == 5 ? CREAM : i < 0 ? 0xffdf69 : 0xffa32a);
                }
            }
        }
        if (has("perfect")) {
            int y = 10;
            for (int i = 0; i < 5; i++) {
                int x = 219 + 6 * i, next = (i % 2 == 0 ? 17 : 9) + i;
                if (i < 4) c.line(x, y, x + 6, next, 0x88c6c9);
                c.star(x, y, 2 + wave(f + i, 1), CREAM);
                y = next;
            }
        }
    }

    private void miniature(Canvas c) {
        int cyan = 0x2bc6c5;
        switch (idea) {
            case "FISH" -> {
                c.oval(72, 56, 9, 6, 0x52b5ee);
                c.box(67, 58, 12, 3, 0xf4ffff);
                c.box(76, 54, 2, 2, INK);
                for (int i = -5; i <= 5; i++) c.box(59, 56 + i, 7 - abs(i), 1, cyan);
            }
            case "GATE" -> {
                c.box(63, 48, 5, 17, CREAM);
                c.box(77, 48, 5, 17, CREAM);
                c.box(62, 46, 21, 5, 0xfff8e0);
                c.box(70, 46, 5, 5, cyan);
                c.box(63, 56, 5, 4, cyan);
                c.box(77, 56, 5, 4, cyan);
            }
            case "BLOOM" -> {
                c.box(70, 54, 5, 16, 0x97653a);
                c.box(61, 50, 23, 8, 0x9ed758);
                c.box(68, 43, 9, 22, 0xa7eb62);
                c.box(69, 50, 7, 7, 0xff929c);
            }
            case "BEACON" -> {
                c.box(68, 49, 9, 20, cyan);
                c.box(63, 45, 19, 6, cyan);
                c.box(68, 38, 9, 9, 0xdbfff8);
                c.glow(72, 41, 19, 18, 0x71fff7, .63);
                for (int y = 0; y < 38; y++) c.stripe(70, y, 5, 0x99ffff, .46);
            }
        }
    }

    private void equipment(Canvas c, int f) {
        int n = min(4, machines.size());
        for (int i = 0; i < n; i++) {
            String key = machines.get(i).toLowerCase(java.util.Locale.ROOT);
            int x = 48 + i % 2 * 14, y = 99 - i / 2 * 14;
            int type = key.contains("infus") || key.contains("灌注") ? 0 :
                    key.contains("furnace") || key.contains("炉") ? 1 :
                    key.contains("crush") || key.contains("粉碎") ? 2 : 3;
            int tone = switch (type) {
                case 0 -> 0x29deb6;
                case 1 -> 0xff792d;
                case 2 -> 0xc9e6ec;
                default -> 0x80a7ff;
            };
            c.box(x, y, 13, 14, INK);
            c.box(x + 1, y + 1, 11, 2, 0x98aeb1);
            if (type == 0) c.box(x + 4, y + 5, 5, 7, tone);
            if (type == 1) c.oval(x + 6, y + 8, 4, 3, tone);
            if (type == 2) for (int j = 0; j < 3; j++) c.box(x + 2 + j * 3, y + 5, 2, 5 + wave(f + j, 1), tone);
            if (type == 3) c.box(x + 2, y + 5, 9, 5, tone);
            c.dot(x + 3 + floorMod(f + i, 7), y + 11, CREAM);
        }
    }

    private static void lamp(Canvas c, int x, int y, int f) {
        c.box(x - 3, y - 4, 7, 8, WOOD);
        c.glow(x, y, 15, 15, 0xff982b, .54 + wave(f, 5) * .01);
        c.box(x - 2, y - 3, 5, 6, GOLD);
        c.box(x - 1, y - 2, 3, 4, 0xfffcc3);
        c.box(x - 4, y - 5, 9, 2, WOOD);
        c.box(x - 1, y - 6, 3, 1, GOLD);
    }

    private static void person(Canvas c, int x, int y, boolean friend, int f, int dir) {
        int coat = friend ? 0x28baa8 : 0xd55034;
        c.box(x - 3, y - 5, 2, 5, INK);
        c.box(x + 1, y - 5, 2, 5, INK);
        int top = y - 15 - (wave(f, 1) == 1 ? 1 : 0);
        c.box(x - 4, top, 8, 7, friend ? 0x23314b : WOOD);
        c.box(x - 3 + dir, top + 2, 6, 5, 0xffc08a);
        c.dot(x + 2 * dir, top + 4, INK);
        c.box(x - 3, top + 7, 6, y - top - 3, coat);
        c.box(x - 3, top + 7, 6, 1, CREAM);
        c.line(x + 3 * dir, top + 9, x + 5 * dir, top + 9 + wave(f, 2), 0xffcb89);
        if (friend) {
            c.box(x - 4, top - 1, 8, 3, 0x247476);
            c.box(x - 6, top + 1, 3, 3, coat);
            c.dot(x + 2, top, GOLD);
        }
    }

    private void boat(Canvas c, int f) {
        int x = 143 + wave(f / 2, 2), y = 166 + wave(f, 1);
        c.box(x, y - 37, 2, 38, WOOD);
        for (int i = 0; i < 12; i++) c.box(x - i, y - 37 + wave(f * 2 + i, 1), 1, 4, 0xe15f38);
        for (int i = 0; i < 28; i++) {
            int w = i + (int) (sin(i * PI / 28) * 3);
            c.box(x + 3, y - 33 + i, w, 1, i > 24 ? 0xda8b56 : 0xffedb6);
            c.box(x + 3, y - 33 + i, w / 4, 1, i > 24 ? 0xaa553d : 0xf7ca8b);
            if (i > 5) c.box(x - i / 2, y - 33 + i, i / 2 - 1, 1, 0xcd804b);
        }
        person(c, x + 8, y + 2, false, f, 1);
        if (has("meet")) person(c, x + 19, y + 2, true, f + 5, -1);
        c.box(x + 30, y - 10, 1, 11, INK);
        lamp(c, x + 30, y - 10, f);
        for (int i = 0; i <= 8; i++) {
            c.box(x - 19 + i, y + i, 55 - i * 2, 1, i < 2 || i > 6 ? INK : i < 4 ? 0xc76b41 : 0x703341);
        }
        c.line(x + 20, y - 4, x + 31 + wave(f, 3), y + 9, WOOD);
        c.box(x + 29 + wave(f, 3), y + 8, 6, 2, WOOD);
        if (world != null && world.clouds()) {
            c.glow(x + 8, y + 10, 24, 6, 0xffbb79, .43);
            return;
        }
        for (int i = 1; i <= 35; i++) {
            int dx = wave(f + i * 7, 2 + i / 8);
            int width = 20 - i / 6;
            for (int u = -width; u < width; u++) {
                int color = c.pixels[(y + 8 - i) * W + x + 8 + u];
                c.tint(x + 8 + u + dx, y + 9 + i, color, (.59 - i * .012) * (i % 3 == 0 ? .52 : 1));
            }
        }
        c.stripe(x - 20, y + 9, 44, CREAM, .52);
        c.stripe(x - 28, y + 11, 18, 0x86ddd1, .62);
        c.stripe(x - 37, y + 13, 14, 0x86ddd1, .51);
        glowPath(c, x + 30, y + 10, 20, f);
    }

    private void sea(Canvas c, int f) {
        Random r = new Random(257);
        for (int y = SEA + 1; y < H; y++) {
            int shimmer = (int) round(sin(.32 * f + y * .67) * 2);
            for (int x = 0; x < W; x++) {
                if (land.pixels[y * W + x] != 0) continue;
                int depth = y - SEA;
                int sx = clamp(x + shimmer + r.nextInt(3) - 1, 0, W - 1);
                // One continuous horizon. A second, shorter reflection of the banks
                // fades into it; never change the mirror plane at a pier or cliff.
                int sy = SEA - 1 - depth;
                double ripple = y % 3 == 0 ? .63 : 1;
                c.tint(x, y, c.pixels[sy * W + sx], ripple * .37 * exp(-depth / 34.));
                if (y >= 147) {
                    int distance = y - 155;
                    int sample = min(153, 154 - (int)(distance * 1.36));
                    int lateral = clamp(sx + wave(f + y * 5, 2 + max(0, distance) / 6), 0, W - 1);
                    double weight = clamp(max(143. - lateral, lateral - 214.) / 49., 0., 1.);
                    double fade = clamp((y - 147) / 10., 0., 1.) * exp(-max(0, distance) / 47.);
                    if (land.pixels[sample * W + lateral] != 0)
                        c.tint(x, y, c.pixels[sample * W + lateral], .47 * weight * ripple * fade);
                }
            }
            if (y % 2 == 1) {
                int spread = 3 + (y - SEA) / 7;
                for (int i = 0; i < 3; i++) {
                    int offset = wave(f + y * 9 + i * 17, spread);
                    c.stripe(sunX + offset - spread / 3, y, r.nextInt(2, spread + 3), i == 1 ? water : sparkle,
                            clear ? .79 : .39);
                }
            }
        }
        for (int j = 0; j < 300; j++) {
            int x = r.nextInt(W), y = SEA + r.nextInt(2, H - SEA);
            if (land.pixels[y * W + x] != 0) continue;
            c.stripe(x + wave(f + j, 3), y, r.nextInt(2, 14), j % 3 == 0 ? INK : water, .27 + .14 * sin(f * .27 + j));
        }
        if (has("lights")) for (int x : new int[]{240, 269, 294}) glowPath(c, x, 161, 24, f);
        if (has("home")) {
            glowPath(c, 309, 161, 29, f);
            glowPath(c, 337, 160, 33, f);
        }
        if (has("steel")) glowPath(c, 27, 161, 35, f);
        if (has("travel")) glowPath(c, 183, 126, 19, f);
    }

    private static void glowPath(Canvas c, int x, int y, int length, int f) {
        for (int i = 0; i < length; i += 2) {
            int dx = wave(f + i * 7 + x, 2 + i / 6);
            c.stripe(x + dx - 2, y + i, 5 + wave(i + x, 3), i % 4 == 0 ? GOLD : 0xff8a42, .92 - .65 * i / length);
        }
    }

    private void foreground(Canvas c, int f) {
        Random r = new Random(427);
        for (int side : new int[]{0, 1}) {
            for (int i = 0; i < 35; i++) {
                int d = r.nextInt(58), x = side == 0 ? d : W - d;
                int y = 190 + d / 2 + r.nextInt(8);
                c.oval(x, y + 6, 12, 11, 0x0a2030);
                c.line(x, y, x + wave(f + d, 2), y - 9, 0x133d41);
                if (i % 3 == 0) c.box(x + wave(f + d, 2), y - 10, 2, 3, winter ? grass : 0xb47247);
            }
        }
        if (clear) {
            for (int i = 0; i < 26; i++) {
                int x = (i % 2 == 0 ? 260 : 0) + r.nextInt(118);
                int y = 83 + r.nextInt(96);
                if (night) {
                    int dx = x + wave(f / 2 + i, 4);
                    int dy = y + wave(f + i, 3);
                    c.glow(dx, dy, 4, 4, GOLD, .39);
                    c.dot(dx, dy, CREAM);
                } else if (scene.season().equals("spring") || scene.season().equals("autumn")) {
                    c.box(x + wave(f + i, 6), 81 + floorMod(y + f, 79), 2, 1, leaf);
                }
            }
            return;
        }
        boolean snow = scene.weather().equals("snow");
        for (int i = 0; i < (snow ? 157 : 246); i++) {
            int speed = snow ? 1 + i % 2 : 5 + i % 4;
            int y = floorMod(r.nextInt(H) + f * speed, H);
            int x = floorMod(r.nextInt(W) - f + (snow ? wave(f + i, 4) : 0), W);
            if (snow) {
                c.tint(x, y, 0xffffff, .82);
                if (i % 6 == 0) c.stripe(x, y + 1, 2, 0xffffff, .69);
            } else {
                for (int j = 0; j < speed; j++) c.tint(x - j / 4, y + j, 0xbcdff4, .12 + j * .028);
                if (y > shore[x] && i % 3 == 0) c.stripe(x - 3, y, 5, 0xddffff, .5);
            }
        }
    }

    static int mix(int a, int b, double amount) {
        int t = (int) (amount * 256), s = 256 - t;
        return (((a & 0xff00ff) * s + (b & 0xff00ff) * t) >>> 8 & 0xff00ff)
                | (((a & 0xff00) * s + (b & 0xff00) * t) >>> 8 & 0xff00);
    }

    static final class Canvas {
        private final int[] pixels;

        Canvas() { this(new int[W * H]); }
        Canvas(int[] pixels) { this.pixels = pixels; }

        void dot(int x, int y, int color) {
            if (x >= 0 && y >= 0 && x < W && y < H) pixels[y * W + x] = 0xff000000 | color;
        }

        void tint(int x, int y, int color, double alpha) {
            if (x >= 0 && y >= 0 && x < W && y < H) {
                int index = y * W + x;
                pixels[index] = 0xff000000 | mix(pixels[index], color, alpha);
            }
        }

        void box(int x, int y, int w, int h, int color) {
            int left = max(0, x), right = min(W, x + w);
            if (left >= right) return;
            for (int row = max(0, y); row < min(H, y + h); row++)
                java.util.Arrays.fill(pixels, row * W + left, row * W + right, 0xff000000 | color);
        }

        void stripe(int x, int y, int w, int color, double alpha) {
            for (int i = x; i < x + w; i++) tint(i, y, color, alpha);
        }

        void line(int x, int y, int tx, int ty, int color) {
            int n = max(1, max(abs(tx - x), abs(ty - y)));
            for (int i = 0; i <= n; i++) dot(x + (tx - x) * i / n, y + (ty - y) * i / n, color);
        }

        void oval(int x, int y, int rx, int ry, int color) {
            for (int j = -ry; j <= ry; j++) {
                int w = (int) round(rx * sqrt(1 - (double) j * j / (ry * ry)));
                box(x - w, y + j, 2 * w + 1, 1, color);
            }
        }

        void star(int x, int y, int size, int color) {
            box(x - size, y, 2 * size + 1, 1, color);
            box(x, y - size, 1, 2 * size + 1, color);
            dot(x, y, 0xffffff);
        }

        void glow(int x, int y, int rx, int ry, int color, double alpha) {
            for (int j = -ry; j <= ry; j++) {
                double v = 1 - (double) j * j / (ry * ry);
                for (int i = -rx; i <= rx; i++) {
                    double t = v - (double) i * i / (rx * rx);
                    if (t > 0) tint(x + i, y + j, color, t * t * alpha);
                }
            }
        }
    }
}
