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

/** Scenery moves every three game ticks. Independent illustration clocks run at game tick resolution. */
public final class ShoreArt {
    public record Hit(String id, int x, int y, int w, int h, boolean illustration) {
        public Hit(String id, int x, int y, int w, int h) { this(id, x, y, w, h, false); }
    }

    private static final int W = 384, H = 216, SEA = 125;
    private static final int INK = 0x151d35, WOOD = 0x482b38, GOLD = 0xffb853, CREAM = 0xffefb3;
    private static volatile ShoreArt cached;

    public static BufferedImage render(Scene scene, long day, int tick) {
        return render(scene, day, tick, "");
    }

    public static BufferedImage render(Scene scene, long day, int tick, String focus) {
        return coast(scene, day, focus).paint(tick);
    }

    public static List<Hit> hits(Scene scene, long day) {
        return hits(scene, day, "");
    }

    public static List<Hit> hits(Scene scene, long day, String focus) {
        return coast(scene, day, focus).hits;
    }

    // Keep one pair of static layers, not a frame history. A tick update needn't redraw the hills.
    private static ShoreArt coast(Scene scene, long day, String focus) {
        ShoreArt a = cached;
        if (a != null && a.focus.equals(focus) && a.day == day && a.scene.day() == scene.day() && a.scene.time() / 120 == scene.time() / 120
                && a.scene.theme().equals(scene.theme()) && a.scene.moon() == scene.moon() && a.scene.weather().equals(scene.weather())
                && a.scene.season().equals(scene.season()) && a.scene.identity().equals(scene.identity())
                && a.scene.memories().equals(scene.memories())) return a;
        a = new ShoreArt(scene, day, focus);
        cached = a;
        return a;
    }

    private final Scene scene;
    private final String focus;
    private int backdropFrame = -1;
    private int paintedTick = -1;
    private BufferedImage backdrop, composite;
    private final ShoreWorlds world;
    private final BayScene bay;
    private final List<String> machines = new ArrayList<>();
    private String idea = "";
    private final long day;
    private final Set<String> kinds = new HashSet<>();
    private final List<Hit> hits;
    private final List<Detail> details = new ArrayList<>();
    private final Canvas sky = new Canvas(), land;
    private final boolean winter, clear;
    private final double daylight;

    private ShoreArt(Scene scene, long day, String focus) {
        this.scene = scene;
        this.focus = focus;
        this.day = day;
        int time = scene.time() / 120 * 120;
        double elevation = sin(time * PI / 12000);
        daylight = clamp(.32 + 1.62 * elevation, 0, 1);
        double dusk = max(0, 1 - abs(elevation) * 2.8);
        clear = scene.weather().equals("clear");
        winter = scene.season().equals("winter");
        world = scene.theme().equals("shore") ? null :
                new ShoreWorlds(scene.theme(), daylight, dusk, scene.identity().hashCode());
        hits = layout();
        if (world == null) {
            land = null;
            bay = new BayScene(sky, scene, kinds, machines, idea, time);
        } else {
            bay = null;
            land = new Canvas();
            world.backdrop(sky);
            landmarks();
        }
    }

    private int light(int dark, int bright) {
        return mix(dark, bright, daylight);
    }

    private boolean has(String kind) {
        return kinds.contains(kind);
    }

    // Named landmarks have stable targets even when their occupants move. Further memories
    // of a kind share eight accents, with paintings taking precedence over extra lights.
    private record Detail(Hit hit, Art art, int[] palette, int scale, int stride) {}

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
        if (world == null) BayMemories.reserve(occupied, kinds);
        List<Memory> lanterns = new ArrayList<>();
        extras.sort(java.util.Comparator.comparingInt(m -> m.id().equals(focus) ? 0 : m.art() != null ? 1 : 2));
        for (Memory m : extras.subList(0, min(8, extras.size()))) {
            if (m.art() == null) lanterns.add(m);
            else floating.add(m);
        }
        if (world == null) floating.sort(java.util.Comparator.comparing(m -> !m.id().equals(focus)));
        for (Memory m : floating) {
            Art a = m.art();
            int w = a.at(0).getFirst().length();
            int h = a.at(0).size();
            int scale = clamp(18 / max(w, h), 1, 3);
            Hit anchor = landmark(m.id(), m.kind());
            Hit position = place(occupied, m.id(), anchor, max(9, w * scale), max(9, h * scale));
            // Fit only overflow on pages with many full-size projects. Never fall
            // back to covering the original, the two faces or the centre star.
            int stride = 1;
            if (position == null && scale > 1) {
                scale = 1;
                position = place(occupied, m.id(), anchor, max(9, w), max(9, h));
            }
            while (position == null && max(w, h) > 9 * stride) {
                stride *= 2;
                position = place(occupied, m.id(), anchor, max(9, ceilDiv(w, stride)), max(9, ceilDiv(h, stride)));
            }
            if (position == null) continue;
            Hit box = new Hit(m.id(), position.x, position.y, position.w, position.h, true);
            int[] palette = a.palette().stream().mapToInt(Integer::decode).toArray();
            details.add(new Detail(box, a, palette, scale, stride));
            boxes.add(box);
            occupied.add(box);
        }
        // Scatter smaller lights across open sky and water instead of covering the
        // shop with a stack of badges after a long run of trades.
        int slot = 0;
        for (Memory m : lanterns) {
            Hit box = null;
            if (world == null) box = BayMemories.lantern(occupied, m.id());
            while (world != null && slot < 31 * 10) {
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
            if (box == null) continue;
            occupied.add(box);
            details.add(new Detail(box, null, null, 1, 1));
            boxes.add(box);
        }
        // Some worlds seat the two travellers inside the sailboat's silhouette. The client hit-tests
        // back to front, so keep their smaller target above the hull.
        boxes.sort(java.util.Comparator.comparingInt((Hit h) -> h.w * h.h).reversed());
        return List.copyOf(boxes);
    }

    private Hit landmark(String id, String kind) {
        if (kind.equals("village")) return new Hit(id, 25, 144, 25, 28);
        if (kind.equals("log")) return campLogs() ? new Hit(id, 258, 81, 34, 21) : new Hit(id, 338, 174, 32, 19);
        if (world == null) return BayMemories.landmark(id, kind);
        return switch (kind) {
            case "meet" -> has("travel") ? new Hit(id, 146, 149, 23, 19) : new Hit(id, 247, 127, 22, 19);
            case "emerald" -> new Hit(id, 53, 157, 15, 16);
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
                if (world == null) score += BayMemories.penalty(x, y, w, h);
                else if (x < 243 && x + w > 181 && y < 104 && y + h > 21) score += 50000;
                if (score >= best) continue;
                for (Hit b : boxes) {
                    if (x < b.x + b.w + 2 && x + w + 2 > b.x && y < b.y + b.h + 2 && y + h + 2 > b.y)
                        continue next;
                }
                best = score;
                result = new Hit(id, x, y, w, h);
            }
        }
        if (world == null) return result;
        return result != null ? result : new Hit(id, clamp(cx - w / 2, 0, W - w), clamp(cy - h / 2, 0, H - h), w, h);
    }

    // Two small keepsakes in the near foreground, never baked into a landscape.
    private boolean campLogs() {
        return world == null && !has("home");
    }

    private void trail(Canvas c, int frame) {
        if (has("village")) {
            // Set the post in a small cairn rather than leaving it suspended over open water.
            c.oval(37, 175, 12, 4, 0x292338);
            c.oval(34, 173, 7, 4, 0x59455a);
            c.oval(41, 174, 6, 3, 0x826254);
            c.stripe(29, 171, 8, 0xffce87, .72);
            c.stripe(39, 172, 6, 0xffce87, .72);
            c.box(35, 144, 5, 27, INK);
            c.box(36, 145, 2, 24, 0xaf6134);
            c.box(26, 149, 20, 10, WOOD);
            c.box(27, 150, 18, 7, 0xc16b36);
            c.box(27, 150, 18, 1, GOLD);
            for (int j = 0; j < 5; j++) c.box(45 + j, 149 + j, 1, 10 - 2 * j, 0x8d422b);
            c.box(33, 153, 5, 3, CREAM);
            c.box(35, 154, 1, 2, WOOD);
            c.line(32, 153, 35, 151, WOOD);
            c.line(35, 151, 39, 153, WOOD);
            c.box(30, 159, 1, 3, INK);
            lamp(c, 30, 164, frame);
        }
        if (has("log") && !campLogs()) {
            c.oval(354, 191, 16, 2, WOOD);
            c.box(342, 180, 20, 12, INK);
            for (int j = 0; j < 5; j++) {
                int x = 342 + j * 4, y = 180 - j;
                c.box(x, y, 6, 12, WOOD);
                c.box(x, y, 6, 2, 0xeca250);
                c.box(x, y + 2, 6, 3, 0x9e4d29);
                c.box(x + 1, y + 6, 5, 2, 0x763830);
            }
            c.box(357, 175, 12, 13, INK);
            c.box(358, 176, 10, 11, 0xffdc8a);
            c.box(359, 178, 8, 8, 0xbe6731);
            c.box(360, 179, 6, 6, GOLD);
            c.box(362, 181, 2, 2, 0x98442b);
        }
    }

    private void landmarks() {
        Random r = new Random(407);
        if (has("relay")) relay();
        if (has("steel") || has("machine") || has("line")) factory();
        if (has("skill")) desk();
        if (has("home")) cottage();
        if (has("meet") || has("photo") || has("lights") || has("home")) pier();
        if (has("shop")) shop();
        if (has("garden")) garden(r);
        if (has("nether")) portal();
        if (has("end")) island();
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

    private BufferedImage paint(int tick) {
        int frame = tick / 3;
        if (backdrop == null || backdropFrame != frame) {
            backdrop = background(frame);
            backdropFrame = frame;
        } else if (composite != null && !changedInk(tick)) {
            return composite;
        }
        paintedTick = tick;
        if (details.isEmpty()) return composite = backdrop;
        // Export may still own the last image. Do not mutate a published frame.
        composite = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Canvas c = new Canvas(((DataBufferInt) composite.getRaster().getDataBuffer()).getData());
        System.arraycopy(((DataBufferInt) backdrop.getRaster().getDataBuffer()).getData(), 0, c.pixels, 0, W * H);
        ink(c, frame, tick * 50L);
        return composite;
    }

    private boolean changedInk(int tick) {
        for (Detail d : details) {
            if (d.art != null && d.art.animation() != null
                    && d.art.at(tick * 50L) != d.art.at(paintedTick * 50L)) return true;
        }
        return false;
    }

    private BufferedImage background(int frame) {
        BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Canvas c = new Canvas(((DataBufferInt) image.getRaster().getDataBuffer()).getData());
        System.arraycopy(sky.pixels, 0, c.pixels, 0, W * H);
        if (bay != null) {
            bay.animate(c, frame);
            trail(c, frame);
            if (has("star")) mainStar(c);
            return image;
        }
        world.animate(c, frame);
        chimneys(c, frame);
        for (int i = 0; i < c.pixels.length; i++) {
            if (land.pixels[i] != 0) c.pixels[i] = land.pixels[i];
        }
        life(c, frame);
        trail(c, frame);
        if (has("travel")) boat(c, frame);
        if (has("story")) {
            int y = 181 + wave(frame, 2);
            c.oval(218, y + 15, 8, 1, 0x205467);
            c.box(217, y, 4, 5, 0xd27946);
            c.box(215, y + 4, 8, 10, 0x319891);
            c.box(217, y + 6, 4, 6, CREAM);
            c.box(215, y + 5, 1, 6, 0x92ffda);
        }
        if (!clear) foreground(c, frame);
        return image;
    }

    private void ink(Canvas c, int frame, long millis) {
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
            List<String> rows = d.art.at(millis);
            int x = b.x + (b.w - ceilDiv(rows.getFirst().length(), d.stride) * d.scale) / 2;
            int y = b.y + (b.h - ceilDiv(rows.size(), d.stride) * d.scale) / 2;
            for (int j = 0; j < rows.size(); j += d.stride) {
                String row = rows.get(j);
                for (int i = 0; i < row.length(); i += d.stride) {
                    char index = d.stride == 1 ? row.charAt(i) : sample(rows, i, j, d.stride);
                    if (index != '.') c.box(x + i / d.stride * d.scale, y, d.scale, d.scale, d.palette[ShoreData.DIGITS.indexOf(index)]);
                }
                y += d.scale;
            }
        }
    }

    // A single lit pixel may be the entire animation. Sample the first ink
    // in each block, as the recipe poster does, instead of skipping thin lines.
    private static char sample(List<String> rows, int x, int y, int stride) {
        int right = min(x + stride, rows.getFirst().length());
        int bottom = min(y + stride, rows.size());
        for (int j = y; j < bottom; j++) {
            String row = rows.get(j);
            for (int i = x; i < right; i++) {
                char value = row.charAt(i);
                if (value != '.') return value;
            }
        }
        return '.';
    }

    static int wave(int frame, int amplitude) {
        return (int) round(amplitude * sin(frame * .28));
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
            c.oval(60, 174, 10, 3, INK);
            c.box(52, 171, 17, 3, WOOD);
            c.box(53, 171, 15, 1, GOLD);
            c.glow(60, 165, 12, 12, 0x44ff99, .46);
            for (int i = -5; i <= 5; i++) {
                int w = 5 - abs(i) * 2 / 3;
                c.box(60 - w, 165 + i, 2 * w, 1, 0x0c4e46);
                c.box(61 - w, 165 + i, w, 1, 0x41ed87);
                c.box(61, 165 + i, w - 2, 1, 0x17a774);
            }
            c.star(58, 162, 1 + wave(f, 1), 0xdbffad);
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
        if (has("star")) mainStar(c);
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

    private static void mainStar(Canvas c) {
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
        if (world.clouds()) {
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

    private static void glowPath(Canvas c, int x, int y, int length, int f) {
        for (int i = 0; i < length; i += 2) {
            int dx = wave(f + i * 7 + x, 2 + i / 6);
            c.stripe(x + dx - 2, y + i, 5 + wave(i + x, 3), i % 4 == 0 ? GOLD : 0xff8a42, .92 - .65 * i / length);
        }
    }

    private void foreground(Canvas c, int f) {
        Random r = new Random(427);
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
                if (y > 0 && i % 3 == 0) c.stripe(x - 3, y, 5, 0xddffff, .5);
            }
        }
    }

    static int mix(int a, int b, double amount) {
        int t = (int) (amount * 256), s = 256 - t;
        return (((a & 0xff00ff) * s + (b & 0xff00ff) * t) >>> 8 & 0xff00ff)
                | (((a & 0xff00) * s + (b & 0xff00) * t) >>> 8 & 0xff00);
    }

    static final class Canvas {
        final int[] pixels;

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
